package club.touchtech.openmemeband.family

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.Closeable
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal data class FamilyBluetoothPhone(val address: String, val name: String)

/** No scanning, no discoverability prompt, no automatic connections to a wearable.
 * Both users must already pair the phones and explicitly select the other phone in Family. */
@android.annotation.SuppressLint("MissingPermission")
internal class FamilyBluetooth(context: Context) {
    private val context = context.applicationContext
    private val adapter: BluetoothAdapter? get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    fun permissionGranted(): Boolean = Build.VERSION.SDK_INT < 31 ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun devices(): Set<BluetoothDevice> {
        if (!permissionGranted()) return emptySet()
        return runCatching { adapter?.takeIf { it.isEnabled }?.bondedDevices.orEmpty() }.getOrDefault(emptySet())
    }

    private fun BluetoothDevice.phone(): Boolean = runCatching {
        bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.PHONE &&
            type != BluetoothDevice.DEVICE_TYPE_LE
    }.getOrDefault(false)

    fun phones(): List<FamilyBluetoothPhone> = runCatching {
        devices().filter { it.phone() }.map {
            FamilyBluetoothPhone(it.address, runCatching { it.name }.getOrNull()?.take(80) ?: it.address)
        }.sortedBy { it.name }
    }.getOrDefault(emptyList())

    fun available(address: String): BluetoothDevice? = runCatching {
        devices().firstOrNull {
            it.address == address && it.bondState == BluetoothDevice.BOND_BONDED && it.phone()
        }
    }.getOrNull()

    /** Secure OS-paired RFCOMM transport; application-level challenge and AES-GCM remain mandatory. */
    fun listen(group: UUID): BluetoothServerSocket? {
        if (!permissionGranted()) return null
        return runCatching { adapter?.takeIf { it.isEnabled }?.listenUsingRfcommWithServiceRecord("Family nutrition", group) }.getOrNull()
    }

    fun open(address: String, group: UUID): BluetoothSocket? =
        available(address)?.createRfcommSocketToServiceRecord(group)

    companion object {
        private val timer = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "family-bt-deadline").apply { isDaemon = true }
        }

        /** RFCOMM streams have no Socket.soTimeout. Close on deadline so cancellation/peer failure
         * cannot hang the family worker indefinitely (including Bluetooth connect()). */
        fun <T> bounded(socket: Closeable, millis: Long, work: () -> T): T {
            val timeout = timer.schedule({ runCatching { socket.close() } }, millis, TimeUnit.MILLISECONDS)
            return try { work() } finally { timeout.cancel(false) }
        }
    }
}
