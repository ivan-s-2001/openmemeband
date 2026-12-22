package club.touchtech.openmemeband.family

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishDraft
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.ui.nutrition.NutritionShareCodec
import club.touchtech.openmemeband.ui.nutrition.NutritionSharePayload
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface FamilyRole {
    data object None : FamilyRole
    data class Owner(val group: UUID) : FamilyRole
    data class Guest(val invite: FamilyInvite) : FamilyRole
}
internal enum class FamilyConnection { OFFLINE, WAITING, AVAILABLE, CONNECTED }
internal data class FamilyUi(
    val role: FamilyRole = FamilyRole.None,
    val connection: FamilyConnection = FamilyConnection.OFFLINE,
    val snapshot: FamilySnapshot = FamilySnapshot(),
    val pending: Boolean = false,
    val pendingStored: Boolean = false,
    val rejectedDish: String? = null,
    val recoveryBusy: Boolean = false,
    val receipt: FamilyReceipt = FamilyReceipt.NONE,
    val problem: Boolean = false,
)

internal class FamilyManager private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("local_family", Context.MODE_PRIVATE)
    private val familyStore = FamilyStore(HealthStore.get(context))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val mutable = MutableStateFlow(FamilyUi(role()))
    val state = mutable.asStateFlow()
    private var foreground = false
    private var job: Job? = null
    private var server: ServerSocket? = null

    @Volatile private var generation = 0

    @Volatile private var submitting = false

    private fun role(): FamilyRole = runCatching {
        prefs.getString("owner", null)?.let { FamilyRole.Owner(UUID.fromString(it)) }
            ?: prefs.getString("guest", null)?.let { FamilyRole.Guest(FamilyInvite.parse(it)) }
            ?: FamilyRole.None
    }.getOrDefault(FamilyRole.None)

    @Synchronized fun start() {
        foreground = true
        restart()
    }

    @Synchronized fun stop() {
        foreground = false
        generation++
        server?.closeQuietly()
        server = null
        job?.cancel(); job = null
        mutable.update { it.copy(connection = FamilyConnection.OFFLINE) }
    }

    @Synchronized private fun restart() {
        generation++
        server?.closeQuietly(); server = null
        job?.cancel()
        val role = role()
        val epoch = generation
        val previous = mutable.value
        mutable.value = FamilyUi(role, snapshot = if (previous.role == role) previous.snapshot else FamilySnapshot(),
            pending = role is FamilyRole.Guest)
        if (!foreground || role == FamilyRole.None) return
        job = scope.launch {
            val multicast = if (Build.VERSION.SDK_INT <= 32) runCatching {
                context.getSystemService(WifiManager::class.java).createMulticastLock("omb-family").apply { setReferenceCounted(false); acquire() }
            }.getOrNull() else null
            try {
                if (role is FamilyRole.Guest) {
                    val pending = familyStore.pending(role.invite) != null
                    change(epoch) { it.copy(pending = pending || submitting, pendingStored = pending, rejectedDish = rejectedName(role.invite)) }
                }
                while (isActive && epoch == generation) {
                    try {
                        val wifi = currentWifi()
                        if (wifi == null) {
                            change(epoch) { it.copy(connection = FamilyConnection.OFFLINE) }
                            delay(3000)
                            continue
                        }
                        when (role) {
                            is FamilyRole.Owner -> host(epoch, role, wifi)
                            is FamilyRole.Guest -> guest(epoch, role.invite, wifi)
                            else -> return@launch
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        change(epoch) { it.copy(connection = FamilyConnection.WAITING) }
                        delay(3000)
                    }
                }
            } finally { multicast?.let { runCatching { it.release() } } }
        }
    }

    private fun change(epoch: Int, update: (FamilyUi) -> FamilyUi) {
        mutable.update { if (epoch == generation) update(it) else it }
    }

    @Synchronized fun create() {
        check(role() == FamilyRole.None)
        check(prefs.edit().clear().putString("owner", UUID.randomUUID().toString()).commit())
        restart()
    }

    @Synchronized fun join(text: String): Boolean {
        if (role() != FamilyRole.None) return false
        val invite = runCatching { FamilyInvite.parse(text) }.getOrNull() ?: return false
        if (!prefs.edit().clear().putString("guest", invite.text()).commit()) return false
        restart()
        return true
    }

    suspend fun leave(abandonPending: Boolean = false): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        synchronized(this@FamilyManager) {
            // Never silently abandon an unknown committed deduction.
            val guest = role() as? FamilyRole.Guest
            if (submitting || mutable.value.recoveryBusy) return@synchronized false
            if (guest != null && familyStore.rejectedDish(guest.invite) != null) return@synchronized false
            if (guest != null && familyStore.pending(guest.invite) != null) {
                if (!abandonPending) return@synchronized false
                familyStore.abandonPending(guest.invite)
            }
            if (!prefs.edit().clear().commit()) return@synchronized false
            restart()
            true
        }
    }

    @Synchronized fun invite(): FamilyInvite? {
        val owner = role() as? FamilyRole.Owner ?: return null
        if (members().size >= 12) return null
        val invite = FamilyInvite(owner.group, UUID.randomUUID(), FamilyWire.key())
        if (!prefs.edit().putString("peer_${invite.peer}", invite.secret).commit()) return null
        return invite
    }

    fun members(): List<UUID> = prefs.all.keys.filter { it.startsWith("peer_") }.mapNotNull {
        runCatching { UUID.fromString(it.removePrefix("peer_")) }.getOrNull()
    }.sorted()

    @Synchronized fun revoke(id: UUID) {
        if (role() is FamilyRole.Owner) prefs.edit().remove("peer_$id").commit()
    }

    suspend fun selection(): FamilySelection = kotlinx.coroutines.withContext(Dispatchers.IO) {
        (role() as? FamilyRole.Owner)?.let { familyStore.selection(it.group) } ?: FamilySelection()
    }

    suspend fun share(kind: String, localId: Long, shared: Boolean): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val owner = role() as? FamilyRole.Owner ?: return@withContext false
        runCatching { familyStore.setShared(owner.group, kind, localId, shared) }.isSuccess
    }

    /** Caller shows pending until a signed receipt. New operations cannot be submitted offline. */
    fun consume(batch: FamilyBatch, units: Long, diary: FamilyDiaryDraft? = null) =
        queue { FamilyRequest.Consume(UUID.randomUUID(), batch.id, units) to diary }

    fun publish(recipe: RecipeTemplate) = queue {
        val guest = role() as FamilyRole.Guest
        FamilyRequest.PublishRecipe(UUID.randomUUID(), familyStore.guestRecipeId(guest.invite.group, recipe.id), recipe.copy(id = 0)) to null
    }

    fun publishDish(draft: PreparedDishDraft): Boolean {
        if (state.value.rejectedDish != null) return false
        return queue {
            val guest = role() as FamilyRole.Guest
            require(familyStore.rejectedDish(guest.invite) == null)
            FamilyRequest.PublishDish(UUID.randomUUID(), NutritionShareCodec.encode(NutritionSharePayload.Dish(draft))) to null
        }
    }

    private fun rejectedName(invite: FamilyInvite): String? =
        familyStore.rejectedDish(invite)?.let { (NutritionShareCodec.decode(it.encoded) as NutritionSharePayload.Dish).draft.name }

    @Synchronized fun recoverDish(saveLocal: Boolean): Boolean {
        val ui = state.value
        val guest = ui.role as? FamilyRole.Guest ?: return false
        if (ui.rejectedDish == null || ui.recoveryBusy || ui.pending || submitting ||
            (!saveLocal && ui.connection != FamilyConnection.CONNECTED)) return false
        mutable.update { it.copy(recoveryBusy = true, problem = false, pending = !saveLocal, receipt = FamilyReceipt.NONE) }
        scope.launch {
            val success = runCatching {
                if (saveLocal) familyStore.saveRejectedDishLocally(guest.invite)
                else familyStore.retryRejectedDish(guest.invite)
            }.getOrDefault(false)
            val name = runCatching { rejectedName(guest.invite) }.getOrDefault(ui.rejectedDish)
            mutable.update {
                if (it.role != guest) it else it.copy(recoveryBusy = false, rejectedDish = name,
                    problem = !success, pending = if (saveLocal || !success) false else it.pending, pendingStored = !saveLocal && success && it.pending)
            }
        }
        return true
    }

    @Synchronized private fun queue(build: () -> Pair<FamilyRequest, FamilyDiaryDraft?>): Boolean {
        val ui = mutable.value
        val guest = ui.role as? FamilyRole.Guest ?: return false
        if (submitting || ui.recoveryBusy || ui.pending || ui.connection != FamilyConnection.CONNECTED) return false
        submitting = true
        mutable.update { it.copy(pending = true, pendingStored = false, receipt = FamilyReceipt.NONE, problem = false) }
        scope.launch {
            try {
                require(familyStore.pending(guest.invite) == null)
                val (request, diary) = build()
                familyStore.queue(guest.invite, request, diary)
                mutable.update { if (it.role == guest && it.pending) it.copy(pendingStored = true) else it }
            } catch (_: Exception) {
                val stillPending = runCatching { familyStore.pending(guest.invite) != null }.getOrDefault(true)
                mutable.update { if (it.role == guest) it.copy(pending = stillPending, pendingStored = stillPending, problem = true) else it }
            } finally { synchronized(this@FamilyManager) { submitting = false } }
        }
        return true
    }

    fun autoShareEnabled(): Boolean = role() is FamilyRole.Owner && prefs.getBoolean("auto_share", false)

    @Synchronized fun setAutoShare(enabled: Boolean) {
        if (role() is FamilyRole.Owner) prefs.edit().putBoolean("auto_share", enabled).commit()
    }

    /** Called after new owner objects are saved on IO. Existing private items remain private. */
    fun autoShareNew(kind: String, localId: Long) {
        val owner = role() as? FamilyRole.Owner ?: return
        if (!autoShareEnabled()) return
        if (runCatching { familyStore.setShared(owner.group, kind, localId, true) }.isFailure) {
            mutable.update { it.copy(problem = true) }
        }
    }

    fun clearReceipt() { mutable.update { it.copy(receipt = FamilyReceipt.NONE, problem = false) } }

    private data class Wifi(val network: Network, val address: Inet4Address, val prefix: Int) {
        fun permits(remote: InetAddress): Boolean {
            if (!FamilyWire.isLocal(remote) || prefix !in 1..32) return false
            val a = address.address; val b = remote.address
            val full = prefix / 8; val tail = prefix % 8
            return (0 until full).all { a[it] == b[it] } &&
                (tail == 0 || (a[full].toInt() and (255 shl (8 - tail))) == (b[full].toInt() and (255 shl (8 - tail))))
        }
    }

    fun permissionGranted(): Boolean = Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(LOCAL_PERMISSION) == PackageManager.PERMISSION_GRANTED

    private fun currentWifi(): Wifi? {
        if (!permissionGranted()) return null
        for (network in cm.allNetworks) {
            val cap = cm.getNetworkCapabilities(network) ?: continue
            if (!cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val link = cm.getLinkProperties(network)?.linkAddresses?.firstOrNull { FamilyWire.isLocal(it.address) } ?: continue
            return Wifi(network, link.address as Inet4Address, link.prefixLength)
        }
        return null
    }

    private fun serviceName(group: UUID) = "omb-family-$group"

    private suspend fun host(epoch: Int, owner: FamilyRole.Owner, wifi: Wifi) {
        val listener = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(wifi.address, 0), 8)
            soTimeout = 1500
        }
        synchronized(this) {
            if (epoch != generation) { listener.closeQuietly(); return }
            server = listener
        }
        val registration = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { listener.closeQuietly() }
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
            override fun onServiceRegistered(info: NsdServiceInfo) { change(epoch) { it.copy(connection = FamilyConnection.AVAILABLE) } }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
        }
        var registered = false
        try {
            nsd.registerService(NsdServiceInfo().apply {
                serviceName = this@FamilyManager.serviceName(owner.group); serviceType = TYPE; port = listener.localPort
            }, NsdManager.PROTOCOL_DNS_SD, registration)
            registered = true
            while (epoch == generation && currentWifi() == wifi && !listener.isClosed) {
                try {
                    listener.accept().use { socket ->
                        if (wifi.permits(socket.inetAddress)) serve(socket, owner, epoch)
                    }
                } catch (_: SocketTimeoutException) {
                    // no client yet; check Wi-Fi/lifecycle again
                } catch (_: Exception) {
                    // drop invalid/authentication-failed requests; never send private details
                }
            }
        } finally {
            listener.closeQuietly()
            if (registered) runCatching { nsd.unregisterService(registration) }
            change(epoch) { it.copy(connection = FamilyConnection.WAITING) }
        }
        delay(1000)
    }

    private fun serve(socket: Socket, owner: FamilyRole.Owner, epoch: Int) {
        socket.soTimeout = 4000
        val input = DataInputStream(socket.getInputStream())
        val out = DataOutputStream(socket.getOutputStream())
        val challenge = FamilyWire.randomBytes(32)
        out.writeInt(FamilyWire.VERSION); out.writeUTF(owner.group.toString()); out.write(challenge); out.flush()
        val peer = UUID.fromString(input.readUTF().also { require(it.length == 36) })
        val secret = prefs.getString("peer_$peer", null) ?: return
        val invite = FamilyInvite(owner.group, peer, secret)
        val request = FamilyWire.request(FamilyWire.open(invite, challenge, false, FamilyWire.readFrame(input)))
        // Revoke/leave and process command are mutually exclusive.
        val response = synchronized(this) {
            if (epoch != generation || role() != owner || !permissionGranted() || prefs.getString("peer_$peer", null) != secret) return
            val receipt = familyStore.apply(owner.group, peer, request)
            runCatching { FamilyResponse(receipt, familyStore.snapshot(owner.group)) }
                .getOrElse { FamilyResponse(receipt, FamilySnapshot(), snapshotValid = false) }
        }
        // A shared item may have become too large after a local edit. Never lose a committed receipt
        // just because the snapshot cannot fit the bounded frame.
        val encoded = runCatching { FamilyWire.encode(response) }
            .getOrElse { FamilyWire.encode(FamilyResponse(response.receipt, FamilySnapshot(), snapshotValid = false)) }
        FamilyWire.writeFrame(out, FamilyWire.seal(invite, challenge, true, encoded))
    }

    private suspend fun guest(epoch: Int, invite: FamilyInvite, wifi: Wifi) {
        change(epoch) { it.copy(connection = FamilyConnection.WAITING, pending = familyStore.pending(invite) != null || it.pending) }
        val endpoint = discover(invite.group, wifi) ?: return
        while (epoch == generation && currentWifi() == wifi) {
            val pending = familyStore.pending(invite)
            val request = pending?.request ?: FamilyRequest.Snapshot
            val response = exchange(wifi, endpoint, invite, request)
            if (pending != null) {
                require(response.receipt != FamilyReceipt.NONE)
                familyStore.finish(invite, response.receipt)
            } else require(response.receipt == FamilyReceipt.NONE)
            change(epoch) {
                it.copy(connection = if (response.snapshotValid) FamilyConnection.CONNECTED else FamilyConnection.WAITING,
                    snapshot = if (response.snapshotValid) response.snapshot else it.snapshot,
                    pending = if (pending != null) false else it.pending, pendingStored = if (pending != null) false else it.pendingStored,
                    rejectedDish = rejectedName(invite), receipt = if (pending != null) response.receipt else it.receipt,
                    problem = !response.snapshotValid || it.problem)
            }
            delay(if (state.value.pending) 500 else 4000)
        }
    }

    private fun exchange(wifi: Wifi, endpoint: InetSocketAddress, invite: FamilyInvite, request: FamilyRequest): FamilyResponse {
        require(wifi.permits(endpoint.address))
        wifi.network.socketFactory.createSocket().use { socket ->
            socket.soTimeout = 4000; socket.connect(endpoint, 3000)
            val input = DataInputStream(socket.getInputStream()); val out = DataOutputStream(socket.getOutputStream())
            require(input.readInt() == FamilyWire.VERSION && input.readUTF() == invite.group.toString())
            val challenge = ByteArray(32).also(input::readFully)
            out.writeUTF(invite.peer.toString())
            FamilyWire.writeFrame(out, FamilyWire.seal(invite, challenge, false, FamilyWire.encode(request)))
            return FamilyWire.response(FamilyWire.open(invite, challenge, true, FamilyWire.readFrame(input)))
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun discover(group: UUID, wifi: Wifi): InetSocketAddress? = withTimeoutOrNull(7000) {
        suspendCancellableCoroutine { continuation ->
            val resolving = AtomicBoolean(false)
            val finished = AtomicBoolean(false)
            lateinit var listener: NsdManager.DiscoveryListener
            fun end(result: InetSocketAddress?) {
                if (finished.compareAndSet(false, true)) {
                    runCatching { nsd.stopServiceDiscovery(listener) }
                    if (continuation.isActive) continuation.resume(result)
                }
            }
            listener = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(type: String, error: Int) = end(null)
                override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
                override fun onDiscoveryStarted(type: String) = Unit
                override fun onDiscoveryStopped(type: String) = Unit
                override fun onServiceLost(info: NsdServiceInfo) = Unit
                override fun onServiceFound(info: NsdServiceInfo) {
                    if (finished.get() || !info.serviceName.startsWith(serviceName(group)) || !resolving.compareAndSet(false, true)) return
                    try {
                        nsd.resolveService(info, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, error: Int) { resolving.set(false) }
                            override fun onServiceResolved(info: NsdServiceInfo) {
                                val ip = info.host
                                if (ip != null && wifi.permits(ip) && info.port in 1..65535) end(InetSocketAddress(ip, info.port))
                                else resolving.set(false)
                            }
                        })
                    } catch (_: Exception) { resolving.set(false) }
                }
            }
            continuation.invokeOnCancellation { end(null) }
            try { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listener) } catch (_: Exception) { end(null) }
        }
    }

    private fun ServerSocket.closeQuietly() { runCatching { close() } }

    companion object {
        const val LOCAL_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
        private const val TYPE = "_ombfamily._tcp."

        @Volatile private var instance: FamilyManager? = null
        fun get(context: Context): FamilyManager = instance ?: synchronized(this) {
            instance ?: FamilyManager(context.applicationContext).also { instance = it }
        }
    }
}
