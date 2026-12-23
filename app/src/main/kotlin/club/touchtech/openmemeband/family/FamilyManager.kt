package club.touchtech.openmemeband.family

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.channels.Channel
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
    val backgroundEnabled: Boolean = false,
    val backgroundService: Boolean = false,
    val connection: FamilyConnection = FamilyConnection.OFFLINE,
    val snapshot: FamilySnapshot = FamilySnapshot(),
    val pending: Boolean = false,
    val pendingStored: Boolean = false,
    val pendingCount: Int = 0,
    val pendingOperations: Set<UUID> = emptySet(),
    val conflicts: List<FamilyStockConflict> = emptyList(),
    val deductions: List<FamilyDeduction> = emptyList(),
    val productConflicts: List<FamilyProduct> = emptyList(),
    val legacyProducts: Boolean = false,
    val legacyRecipeNotes: Boolean = false,
    val legacyDishNames: Boolean = false,
    val pendingNamedDish: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val viaBluetooth: Boolean = false,
    val bluetoothListening: Boolean = false,
    val revision: Long = -1,
    val lastSync: Long = 0,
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
    private val bluetooth = FamilyBluetooth(context)
    private val mutable = MutableStateFlow(FamilyUi(role(), backgroundEnabled = backgroundEnabled()))
    val state = mutable.asStateFlow()
    private var foreground = false

    @Volatile private var serviceActive = false
    private var workerLeases = 0
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null
    private var server: ServerSocket? = null
    private val tcpSessions = FamilyTransportSessions()
    private var bluetoothServer: android.bluetooth.BluetoothServerSocket? = null
    private val bluetoothSockets = mutableSetOf<android.bluetooth.BluetoothSocket>()

    @Volatile private var generation = 0

    @Volatile private var submitting = false

    @Volatile private var notesSyncedGroup: UUID? = null

    @Volatile private var notesUnavailable: Pair<UUID, Long>? = null
    private fun canQueueRecipeNotes(invite: FamilyInvite): Boolean =
        notesUnavailable?.let { it.first != invite.group || System.currentTimeMillis() > it.second } ?: true

    @Volatile private var dishNamesUnavailable: Pair<UUID, Long>? = null
    private fun canQueueDishNames(invite: FamilyInvite): Boolean =
        dishNamesUnavailable?.let { it.first != invite.group || System.currentTimeMillis() > it.second } ?: true

    private fun observeNoteSupport(invite: FamilyInvite, result: FamilyWire.SyncResponse, cache: FamilyCached?) {
        if (cache == null) return
        dishNamesUnavailable = if (result.dishNamesSupported == true) null else invite.group to (System.currentTimeMillis() + 60_000)
        if (result.notesSupported == true) {
            notesSyncedGroup = invite.group
            notesUnavailable = null
        } else {
            notesSyncedGroup = null
            notesUnavailable = invite.group to (System.currentTimeMillis() + 60_000)
        }
    }

    private fun role(): FamilyRole = runCatching {
        prefs.getString("owner", null)?.let { FamilyRole.Owner(UUID.fromString(it)) }
            ?: prefs.getString("guest", null)?.let { FamilyRole.Guest(FamilyInvite.parse(it)) }
            ?: FamilyRole.None
    }.getOrDefault(FamilyRole.None)

    fun bluetoothPermissionGranted(): Boolean = bluetooth.permissionGranted()
    fun bluetoothPhones(): List<FamilyBluetoothPhone> = bluetooth.phones()
    fun bluetoothPeers(): Set<String> = prefs.getStringSet("bt_peers", emptySet()).orEmpty().toSet()
    fun bluetoothEnabled(): Boolean = role() != FamilyRole.None && bluetoothPeers().isNotEmpty()
    fun connectionAllowed(): Boolean = permissionGranted() || (bluetoothEnabled() && bluetoothPermissionGranted())

    @Synchronized fun setBluetoothPeer(address: String, selected: Boolean): Boolean {
        val role = role()
        if (role == FamilyRole.None) return false
        if (selected && bluetooth.available(address) == null) return false
        val peers = if (selected && role is FamilyRole.Guest) setOf(address)
        else if (selected) bluetoothPeers() + address else bluetoothPeers() - address
        if (!prefs.edit().putStringSet("bt_peers", peers).commit()) return false
        restart()
        if (backgroundEnabled()) resumeBackgroundIfEnabled()
        return true
    }

    @Synchronized fun disableBluetooth() {
        prefs.edit().remove("bt_peers").commit()
        restart()
    }

    @Synchronized private fun closeBluetooth() {
        runCatching { bluetoothServer?.close() }; bluetoothServer = null
        bluetoothSockets.forEach { runCatching { it.close() } }
        bluetoothSockets.clear()
    }

    fun backgroundEnabled(): Boolean = prefs.getBoolean("background_sync", false) && role() != FamilyRole.None

    /** Called only by the visible activity (or a user action there). No background FGS launches. */
    @Synchronized fun enableBackground(enabled: Boolean): Boolean {
        if (enabled && (role() == FamilyRole.None || !connectionAllowed() || !FamilySyncService.canNotify(context))) return false
        if (!prefs.edit().putBoolean("background_sync", enabled).commit()) return false
        mutable.update { it.copy(backgroundEnabled = enabled) }
        if (enabled) {
            FamilyWork.schedule(context)
            if (foreground) resumeBackgroundIfEnabled()
        } else {
            FamilyWork.cancel(context)
            context.stopService(Intent(context, FamilySyncService::class.java))
            serviceActive = false
            mutable.update { it.copy(backgroundService = false) }
            ensureRuntime()
        }
        return true
    }

    /** Android permits the explicit service start while MainActivity is resumed. */
    @Synchronized fun resumeBackgroundIfEnabled() {
        if (!backgroundEnabled()) {
            FamilyWork.cancel(context)
            return
        }
        if (!foreground || serviceActive || !connectionAllowed() || !FamilySyncService.canNotify(context)) return
        FamilyWork.schedule(context)
        runCatching { ContextCompat.startForegroundService(context, Intent(context, FamilySyncService::class.java)) }
            .onFailure { mutable.update { ui -> ui.copy(problem = true) } }
    }

    @Synchronized fun start() {
        foreground = true
        ensureRuntime()
    }

    @Synchronized fun stop() {
        foreground = false
        ensureRuntime()
    }

    @Synchronized fun serviceStarted() {
        serviceActive = true
        mutable.update { it.copy(backgroundService = true) }
        ensureRuntime()
    }

    @Synchronized fun serviceStopped() {
        serviceActive = false
        mutable.update { it.copy(backgroundService = false) }
        ensureRuntime()
    }

    /** Bounded WorkManager wake: lets an owner advertise briefly and a guest discover/retry.
     * It never starts a foreground service and never keeps work alive on cellular. */
    @Synchronized fun beginWorker(): Boolean {
        if (!backgroundEnabled() || !permissionGranted() || currentWifi() == null || foreground || serviceActive) return false
        workerLeases++
        ensureRuntime()
        return true
    }

    @Synchronized fun endWorker() {
        workerLeases = (workerLeases - 1).coerceAtLeast(0)
        ensureRuntime()
    }

    @Synchronized private fun ensureRuntime() {
        val wanted = role() != FamilyRole.None && (foreground || (backgroundEnabled() && (serviceActive || workerLeases > 0)))
        if (wanted && job?.isActive != true) restart()
        else if (!wanted && job != null) {
            generation++
            server?.closeQuietly(); server = null
            tcpSessions.closeAll()
            closeBluetooth()
            job?.cancel(); job = null
            mutable.update { it.copy(connection = FamilyConnection.OFFLINE, viaBluetooth = false, bluetoothListening = false) }
        }
    }

    @Synchronized private fun restart() {
        generation++
        server?.closeQuietly(); server = null
        tcpSessions.closeAll()
        closeBluetooth()
        job?.cancel(); job = null
        val role = role()
        val epoch = generation
        val previous = mutable.value
        mutable.value = FamilyUi(role, backgroundEnabled = backgroundEnabled(), backgroundService = serviceActive, bluetoothEnabled = bluetoothEnabled(),
            snapshot = if (previous.role == role) previous.snapshot else FamilySnapshot(), pending = role is FamilyRole.Guest)
        if (role == FamilyRole.None || (!foreground && !(backgroundEnabled() && (serviceActive || workerLeases > 0)))) return
        job = scope.launch {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { wake.trySend(Unit) }
                override fun onLost(network: Network) { wake.trySend(Unit) }
                override fun onLinkPropertiesChanged(network: Network, properties: android.net.LinkProperties) { wake.trySend(Unit) }
            }
            val watching = runCatching {
                cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), callback)
            }.isSuccess
            val btHost = if (role is FamilyRole.Owner && bluetoothEnabled()) launch {
                bluetoothHost(epoch, role)
            } else null
            try {
                if (role is FamilyRole.Guest) {
                    change(epoch) { readGuest(role.invite, it) }
                } else if (role is FamilyRole.Owner) {
                    change(epoch) { it.copy(snapshot = it.snapshot.copy(products = familyStore.remotePublishedProducts(role.group))) }
                }
                while (isActive && epoch == generation) {
                    try {
                        if (serviceActive && (!connectionAllowed() || !FamilySyncService.canNotify(context))) {
                            enableBackground(false)
                            if (epoch != generation) break
                        }
                        val wifi = currentWifi()
                        if (wifi == null) {
                            val synced = role is FamilyRole.Guest && bluetoothGuest(epoch, role.invite)
                            if (!synced) change(epoch) { it.copy(connection = if (it.bluetoothListening) FamilyConnection.AVAILABLE else FamilyConnection.OFFLINE, viaBluetooth = false) }
                            withTimeoutOrNull(if (synced) 8_000 else 15_000) { wake.receive() }
                            continue
                        }
                        // Old Android versions need multicast lock for discovery. Release it off Wi-Fi.
                        val multicast = if (Build.VERSION.SDK_INT <= 32) runCatching {
                            context.getSystemService(WifiManager::class.java).createMulticastLock("omb-family").apply { setReferenceCounted(false); acquire() }
                        }.getOrNull() else null
                        try {
                            when (role) {
                                is FamilyRole.Owner -> host(epoch, role, wifi)
                                is FamilyRole.Guest -> guest(epoch, role.invite, wifi)
                                else -> return@launch
                            }
                        } finally { multicast?.let { runCatching { it.release() } } }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        val synced = role is FamilyRole.Guest && bluetoothGuest(epoch, role.invite)
                        if (!synced) change(epoch) { it.copy(connection = FamilyConnection.WAITING, viaBluetooth = false) }
                        withTimeoutOrNull(8_000) { wake.receive() }
                    }
                }
            } finally {
                btHost?.cancel()
                synchronized(this@FamilyManager) { if (epoch == generation) closeBluetooth() }
                if (watching) runCatching { cm.unregisterNetworkCallback(callback) }
            }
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
            enableBackground(false)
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
        if (role() is FamilyRole.Owner && prefs.edit().remove("peer_$id").commit()) {
            // Abort any in-flight response that might contain the revoked peer's authorized data.
            // Other peers reconnect and replay the same immutable receipt if necessary.
            tcpSessions.closeAll()
            bluetoothSockets.forEach { runCatching { it.close() } }
            bluetoothSockets.clear()
        }
    }

    /** Current persisted role, not the potentially delayed UI snapshot. */
    internal fun deletionRole(): FamilyRole = role()

    suspend fun selection(): FamilySelection = kotlinx.coroutines.withContext(Dispatchers.IO) {
        (role() as? FamilyRole.Owner)?.let { familyStore.selection(it.group) } ?: FamilySelection()
    }

    suspend fun share(kind: String, localId: Long, shared: Boolean): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val owner = role() as? FamilyRole.Owner ?: return@withContext false
        runCatching {
            familyStore.setShared(owner.group, kind, localId, shared)
            if (kind == "product") mutable.update { if (it.role == owner) it.copy(snapshot = it.snapshot.copy(products = familyStore.remotePublishedProducts(owner.group))) else it }
        }.isSuccess
    }

    /** Caller shows pending until a signed receipt. New operations cannot be submitted offline. */
    fun consume(batch: FamilyBatch, units: Long, diary: FamilyDiaryDraft? = null) =
        queue(offline = true) { FamilyRequest.Consume(UUID.randomUUID(), batch.id, units) to diary }

    fun publishProduct(food: club.touchtech.openmemeband.protocol.nutrition.FoodProduct): Boolean {
        if (!food.customForFamily()) return false
        return queue(offline = true) {
            val guest = role() as FamilyRole.Guest
            FamilyRequest.PublishProduct(UUID.randomUUID(), FamilyProduct(familyStore.guestRecipeId(guest.invite.group, food.id, "guestproduct"), food.familyContent())) to null
        }
    }

    suspend fun editPublishedProduct(expected: FamilyProduct, updated: FamilyProduct?): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val owner = role() as? FamilyRole.Owner ?: return@withContext false
        val success = runCatching { familyStore.editPublishedProduct(owner.group, expected, updated) }.getOrDefault(false)
        if (success) mutable.update { if (it.role == owner) it.copy(snapshot = it.snapshot.copy(products = familyStore.remotePublishedProducts(owner.group))) else it }
        success
    }

    fun productSharingEnabled(): Boolean = role() != FamilyRole.None && prefs.getBoolean("auto_products", false)
    fun setProductSharing(enabled: Boolean) { prefs.edit().putBoolean("auto_products", enabled).apply() }

    fun autoShareProduct(food: club.touchtech.openmemeband.protocol.nutrition.FoodProduct) {
        if (!productSharingEnabled() || !food.customForFamily()) return
        val owner = role() as? FamilyRole.Owner
        if (owner != null) {
            if (runCatching { familyStore.setShared(owner.group, "product", food.id, true) }.isFailure)
                mutable.update { it.copy(problem = true) }
        } else {
            val guest = role() as? FamilyRole.Guest ?: return
            // Already executing on the mutation IO thread; enqueue durably before returning.
            runCatching {
                val id = familyStore.guestRecipeId(guest.invite.group, food.id, "guestproduct")
                familyStore.queue(guest.invite, FamilyRequest.PublishProduct(UUID.randomUUID(), FamilyProduct(id, food.familyContent())))
                mutable.update { if (it.role == guest) readGuest(guest.invite, it) else it }
                wake.trySend(Unit)
                if (backgroundEnabled()) FamilyWork.nudge(context)
            }.onFailure { mutable.update { it.copy(problem = true) } }
        }
    }

    fun publish(recipe: RecipeTemplate) = queue {
        val guest = role() as FamilyRole.Guest
        FamilyRequest.PublishRecipe(UUID.randomUUID(), familyStore.guestRecipeId(guest.invite.group, recipe.id), recipe.copy(id = 0)) to null
    }

    fun publishDish(draft: PreparedDishDraft): Boolean {
        if (state.value.rejectedDish != null) return false
        return queue {
            val guest = role() as FamilyRole.Guest
            require(familyStore.rejectedDish(guest.invite) == null)
            FamilyRequest.PublishDish(UUID.randomUUID(), NutritionShareCodec.encode(NutritionSharePayload.Dish(draft), includeExtras = false)) to null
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

    @Synchronized private fun queue(offline: Boolean = false, build: () -> Pair<FamilyRequest, FamilyDiaryDraft?>): Boolean {
        val ui = mutable.value
        val guest = ui.role as? FamilyRole.Guest ?: return false
        if (submitting || ui.recoveryBusy || (!offline && (ui.pending || ui.connection != FamilyConnection.CONNECTED))) return false
        submitting = true
        mutable.update { it.copy(pending = true, pendingStored = false, receipt = FamilyReceipt.NONE, problem = false) }
        scope.launch {
            try {
                if (!offline) require(familyStore.pending(guest.invite) == null)
                val (request, diary) = build()
                familyStore.queue(guest.invite, request, diary)
                wake.trySend(Unit)
                if (backgroundEnabled()) FamilyWork.nudge(context)
                mutable.update { if (it.role == guest) readGuest(guest.invite, it).copy(pending = familyStore.pendingCount(guest.invite) > 0) else it }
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
                    val socket = listener.accept()
                    val admitted = synchronized(this) {
                        if (epoch != generation || !wifi.permits(socket.inetAddress)) {
                            runCatching { socket.close() }; false
                        } else tcpSessions.admit(socket, epoch, socket.inetAddress.hostAddress.orEmpty())
                    }
                    if (admitted) {
                        // Bounded concurrent handlers; the listener never waits on an unauthenticated peer.
                        scope.launch {
                            runCatching {
                                FamilyTransportDeadline.bounded(socket, 12_000) { serve(socket, owner, epoch, wifi) }
                            }
                        }.invokeOnCompletion { tcpSessions.release(socket) }
                    }
                } catch (_: SocketTimeoutException) {
                    // no client yet; check Wi-Fi/lifecycle again
                } catch (_: Exception) {
                    // drop invalid/authentication-failed requests; never send private details
                }
            }
        } finally {
            listener.closeQuietly()
            tcpSessions.closeEpoch(epoch)
            if (registered) runCatching { nsd.unregisterService(registration) }
            change(epoch) { it.copy(connection = FamilyConnection.WAITING) }
        }
        delay(1000)
    }

    private fun serve(socket: Socket, owner: FamilyRole.Owner, epoch: Int, wifi: Wifi) {
        socket.soTimeout = 4000
        serveStreams(DataInputStream(socket.getInputStream()), DataOutputStream(socket.getOutputStream()), owner, epoch) { !socket.isClosed && currentWifi() == wifi }
    }

    private fun serveStreams(input: DataInputStream, out: DataOutputStream, owner: FamilyRole.Owner, epoch: Int, permitted: () -> Boolean) {
        val challenge = FamilyWire.notesChallenge()
        out.writeInt(FamilyWire.VERSION); out.writeUTF(owner.group.toString()); out.write(challenge); out.flush()
        val peer = UUID.fromString(input.readUTF().also { require(it.length == 36) })
        val secret = prefs.getString("peer_$peer", null) ?: return
        val invite = FamilyInvite(owner.group, peer, secret)
        val envelope = FamilyWire.syncRequest(FamilyWire.open(invite, challenge, false, FamilyWire.readFrame(input)))
        // Revoke/leave and process command are mutually exclusive.
        val encoded = synchronized(this) {
            if (epoch != generation || role() != owner || !permitted() || prefs.getString("peer_$peer", null) != secret) return
            val receipt = familyStore.apply(owner.group, peer, envelope.request)
            val invalid = FamilyResponse(receipt, FamilySnapshot(), snapshotValid = false)
            runCatching {
                val known = envelope.knownRevision
                if (known == null) FamilyWire.encode(FamilyResponse(receipt, familyStore.snapshot(owner.group)))
                else {
                    val view = familyStore.revisionView(owner.group, known)
                    FamilyWire.encodeSync(FamilyResponse(receipt, view.snapshot), view.revision, envelope.products, envelope.notes)
                }
            }.getOrElse {
                if (envelope.knownRevision == null) FamilyWire.encode(invalid)
                else FamilyWire.encodeSync(invalid, FamilyRevision(0, false, emptyList()), envelope.products, envelope.notes)
            }
        }
        FamilyWire.writeFrame(out, FamilyWire.seal(invite, challenge, true, encoded))
        if (envelope.request is FamilyRequest.PublishProduct) change(epoch) {
            it.copy(snapshot = it.snapshot.copy(products = familyStore.remotePublishedProducts(owner.group)))
        }
    }

    private fun readGuest(invite: FamilyInvite, ui: FamilyUi): FamilyUi {
        val cached = familyStore.cached(invite)
        val count = familyStore.pendingCount(invite)
        return ui.copy(snapshot = cached?.snapshot ?: ui.snapshot, revision = cached?.revision ?: ui.revision,
            lastSync = cached?.lastSync ?: ui.lastSync, pending = count > 0, pendingStored = count > 0,
            pendingCount = count, pendingOperations = familyStore.pendingOperations(invite), pendingNamedDish = familyStore.hasPendingNamedDish(invite),
            conflicts = familyStore.conflicts(invite), deductions = familyStore.deductions(invite), productConflicts = familyStore.productConflicts(invite),
            rejectedDish = rejectedName(invite))
    }

    fun resolveConflict(operation: UUID, units: Long?) {
        val guest = role() as? FamilyRole.Guest ?: return
        scope.launch {
            val success = runCatching { familyStore.resolveConflict(guest.invite, operation, units) }.getOrDefault(false)
            mutable.update { if (it.role == guest) readGuest(guest.invite, it).copy(problem = !success) else it }
            wake.trySend(Unit)
            if (backgroundEnabled()) FamilyWork.nudge(context)
        }
    }

    fun returnStock(deduction: FamilyDeduction, units: Long): Boolean {
        if (state.value.revision < 0 || units <= 0 || units > deduction.units - deduction.returned) return false
        return queue(offline = true) { FamilyRequest.Return(UUID.randomUUID(), deduction.operation, units) to null }
    }

    suspend fun correctYield(localId: Long, grams: Double): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val owner = role() as? FamilyRole.Owner ?: return@withContext false
        runCatching { familyStore.correctYield(owner.group, localId, grams) }.getOrDefault(false)
    }

    private suspend fun guest(epoch: Int, invite: FamilyInvite, wifi: Wifi) {
        change(epoch) { readGuest(invite, it).copy(connection = FamilyConnection.WAITING) }
        val endpoint = discover(invite.group, wifi) ?: run {
            bluetoothGuest(epoch, invite)
            withTimeoutOrNull(8_000) { wake.receive() }
            return
        }
        var legacy = false
        var legacyUntil = 0L
        while (epoch == generation && currentWifi() == wifi) {
            if (legacy && System.currentTimeMillis() > legacyUntil) legacy = false
            var pending = familyStore.pending(invite, includeProducts = !legacy, includeNotes = canQueueRecipeNotes(invite), includeDishNames = canQueueDishNames(invite))
            var request = pending?.request ?: FamilyRequest.Snapshot
            val known = familyStore.cached(invite)?.revision ?: -1
            val v3Known = if (familyStore.productCacheSupported(invite)) known else -1
            var products = !legacy
            val result = try {
                if (legacy) exchange(epoch, wifi, endpoint, invite, request, known.takeIf { it >= 0 }, false)
                else exchange(epoch, wifi, endpoint, invite, request, v3Known, true)
            } catch (e: Exception) {
                if (e is CancellationException || familyStore.productCacheSupported(invite)) throw e
                products = false
                legacy = true
                legacyUntil = System.currentTimeMillis() + 60_000
                // An old peer cannot decode product commands. Keep them pending and continue its stock queue.
                // A failed v3 request may have committed; never mutate it with another operation ID.
                if (request is FamilyRequest.PublishProduct) {
                    pending = null
                    request = FamilyRequest.Snapshot
                }
                try { exchange(epoch, wifi, endpoint, invite, request, known, false) } catch (legacyError: Exception) {
                    if (legacyError is CancellationException || known >= 0 || request is FamilyRequest.Return) throw legacyError
                    exchange(epoch, wifi, endpoint, invite, request, null, false)
                }
            }
            synchronized(this) {
                if (epoch != generation || role() != FamilyRole.Guest(invite)) return
                val response = result.response
                val cache = familyStore.acceptSync(invite, response, result.revision, products, result.notesSupported == true)
                observeNoteSupport(invite, result, cache)
                if (result.deferredRecipe) pending = null
                if (pending != null) {
                    require(response.receipt != FamilyReceipt.NONE)
                    val available = (request as? FamilyRequest.Consume)?.let { r ->
                        cache?.snapshot?.let { snap -> snap.batches.find { it.id == r.batch }?.remaining ?: 0L }
                    }
                    familyStore.finish(invite, request.operationId(), response.receipt, available)
                } else require(response.receipt == FamilyReceipt.NONE)
                change(epoch) {
                    readGuest(invite, it).copy(connection = if (cache != null) FamilyConnection.CONNECTED else FamilyConnection.WAITING,
                        receipt = if (pending != null) response.receipt else it.receipt, problem = cache == null, legacyProducts = !products, legacyRecipeNotes = result.notesSupported != true, legacyDishNames = result.dishNamesSupported != true, viaBluetooth = false)
                }
            }
            FamilyConflictNotifications.post(context, familyStore, invite)
            withTimeoutOrNull(if (state.value.pending && pending != null) 500 else 4000) { wake.receive() }
        }
    }

    private fun exchange(epoch: Int, wifi: Wifi, endpoint: InetSocketAddress, invite: FamilyInvite, request: FamilyRequest, known: Long?, products: Boolean): FamilyWire.SyncResponse {
        require(wifi.permits(endpoint.address))
        val socket = wifi.network.socketFactory.createSocket()
        synchronized(this) {
            if (epoch != generation || role() != FamilyRole.Guest(invite) || currentWifi() != wifi) {
                socket.close()
                error("Family connection cancelled")
            }
            check(tcpSessions.admit(socket, epoch, endpoint.address.hostAddress.orEmpty()))
        }
        return try {
            FamilyTransportDeadline.bounded(socket, 12_000) {
                socket.soTimeout = 4000; socket.connect(endpoint, 3000)
                exchangeStreams(DataInputStream(socket.getInputStream()), DataOutputStream(socket.getOutputStream()), invite, request, known, products)
            }
        } finally { tcpSessions.release(socket) }
    }

    private fun exchangeStreams(input: DataInputStream, out: DataOutputStream, invite: FamilyInvite, request: FamilyRequest,
        known: Long?, products: Boolean): FamilyWire.SyncResponse {
        require(input.readInt() == FamilyWire.VERSION && input.readUTF() == invite.group.toString())
        val challenge = ByteArray(32).also(input::readFully)
        out.writeUTF(invite.peer.toString())
        // Old owners receive the unchanged wire format. A notes-bearing publish is kept pending
        // rather than being silently truncated, and other stock operations can still proceed.
        val notes = products && known != null && FamilyWire.supportsNotes(challenge)
        val dishNames = FamilyWire.supportsDishNames(challenge)
        val (noteCompatible, deferredNotes) = request.forNotesCapability(notes)
        val (sent, deferredDish) = noteCompatible.forDishNamesCapability(dishNames)
        val revision = if (notes && notesSyncedGroup != invite.group) -1L else known
        val encoded = if (revision == null) FamilyWire.encode(sent) else FamilyWire.encodeSync(sent, revision, products, notes)
        FamilyWire.writeFrame(out, FamilyWire.seal(invite, challenge, false, encoded))
        return FamilyWire.syncResponse(FamilyWire.open(invite, challenge, true, FamilyWire.readFrame(input)), revision != null, products)
            .copy(notesSupported = notes, deferredRecipe = deferredNotes || deferredDish, dishNamesSupported = dishNames)
    }

    /** Owner accepts paired, explicitly selected phones; LAN and RFCOMM share the same receipt transaction. */
    @android.annotation.SuppressLint("MissingPermission")
    private suspend fun bluetoothHost(epoch: Int, owner: FamilyRole.Owner) {
        while (epoch == generation) {
            val listener = if (bluetoothEnabled()) bluetooth.listen(owner.group) else null
            if (listener == null) { delay(10_000); continue }
            synchronized(this) {
                if (epoch != generation) { runCatching { listener.close() }; return }
                bluetoothServer = listener
                change(epoch) { it.copy(bluetoothListening = true) }
            }
            try {
                while (epoch == generation && bluetoothEnabled() && bluetoothPermissionGranted()) {
                    val socket = try { listener.accept() } catch (_: Exception) { break }
                    socket.use {
                        val address = socket.remoteDevice.address
                        if (address !in bluetoothPeers() || bluetooth.available(address) == null) return@use
                        synchronized(this) {
                            if (epoch != generation) return@use
                            bluetoothSockets.add(socket)
                        }
                        try {
                            FamilyTransportDeadline.bounded(socket, 12_000) {
                                serveStreams(DataInputStream(socket.inputStream), DataOutputStream(socket.outputStream), owner, epoch) {
                                    bluetoothPermissionGranted() && address in bluetoothPeers()
                                }
                            }
                        } catch (_: Exception) { /* No health or family data on failed authentication. */ } finally { synchronized(this) { bluetoothSockets.remove(socket) } }
                    }
                }
            } finally {
                runCatching { listener.close() }
                synchronized(this) { if (bluetoothServer == listener) { bluetoothServer = null; change(epoch) { it.copy(bluetoothListening = false) } } }
            }
            delay(1000)
        }
    }

    /** Single guest path per cycle: LAN first, then a secure direct socket only to the selected owner. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun bluetoothGuest(epoch: Int, invite: FamilyInvite): Boolean {
        if (epoch != generation || !bluetoothEnabled() || !bluetoothPermissionGranted()) return false
        val address = bluetoothPeers().singleOrNull() ?: return false
        val socket = runCatching { bluetooth.open(address, invite.group) }.getOrNull() ?: return false
        return try {
            socket.use {
                synchronized(this) {
                    if (epoch != generation) return false
                    bluetoothSockets.add(socket)
                }
                FamilyTransportDeadline.bounded(socket, 15_000) {
                    socket.connect()
                    var pending = familyStore.pending(invite, includeNotes = canQueueRecipeNotes(invite), includeDishNames = canQueueDishNames(invite))
                    val request = pending?.request ?: FamilyRequest.Snapshot
                    val known = if (familyStore.productCacheSupported(invite)) familyStore.cached(invite)?.revision ?: -1 else -1
                    val result = exchangeStreams(DataInputStream(socket.inputStream), DataOutputStream(socket.outputStream), invite, request, known, true)
                    val acceptedCache = synchronized(this) {
                        if (role() != FamilyRole.Guest(invite)) return@bounded false
                        if (epoch != generation || address !in bluetoothPeers() || !bluetoothPermissionGranted()) return@bounded false
                        val response = result.response
                        val cache = familyStore.acceptSync(invite, response, result.revision, true, result.notesSupported == true)
                        observeNoteSupport(invite, result, cache)
                        if (result.deferredRecipe) pending = null
                        if (pending != null) {
                            require(response.receipt != FamilyReceipt.NONE)
                            val available = (request as? FamilyRequest.Consume)?.let { r ->
                                cache?.snapshot?.let { snap -> snap.batches.find { it.id == r.batch }?.remaining ?: 0L }
                            }
                            familyStore.finish(invite, request.operationId(), response.receipt, available)
                        } else require(response.receipt == FamilyReceipt.NONE)
                        change(epoch) {
                            readGuest(invite, it).copy(connection = if (cache != null) FamilyConnection.CONNECTED else FamilyConnection.WAITING,
                                receipt = if (pending != null) response.receipt else it.receipt, problem = cache == null,
                                legacyProducts = false, legacyRecipeNotes = result.notesSupported != true, legacyDishNames = result.dishNamesSupported != true, viaBluetooth = cache != null)
                        }
                        cache != null
                    }
                    FamilyConflictNotifications.post(context, familyStore, invite)
                    acceptedCache
                }
            }
        } catch (_: Exception) { false } finally { synchronized(this) { bluetoothSockets.remove(socket) } }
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
