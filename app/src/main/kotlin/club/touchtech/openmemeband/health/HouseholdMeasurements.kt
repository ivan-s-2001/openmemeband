package club.touchtech.openmemeband.health

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import club.touchtech.openmemeband.protocol.household.BloodPressureParser
import club.touchtech.openmemeband.protocol.household.BloodPressureReading
import club.touchtech.openmemeband.protocol.household.ScaleReading
import club.touchtech.openmemeband.protocol.household.XiaomiScaleModel
import club.touchtech.openmemeband.protocol.household.XiaomiScaleParser
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Foreground, one-reader-at-a-time helpers. Never connect to a scale in the background,
 * write proprietary commands, record automatically, or touch the existing band session. */
@SuppressLint("MissingPermission") // The UI obtains the runtime permissions before calling.
class HouseholdMeasurements(context: Context) {
    private val context = context.applicationContext

    data class ScaleDevice(val address: String, val name: String?)
    data class PressureCandidate(val measurement: BloodPressureMeasurement, val status: Int?)

    private fun adapter(): BluetoothAdapter =
        checkNotNull(context.getSystemService(BluetoothManager::class.java)?.adapter) { "Bluetooth unavailable" }
            .also { check(it.isEnabled) { "Bluetooth disabled" } }

    private fun uuid(value: Int): UUID = UUID.fromString(
        String.format(Locale.ROOT, "%08x-0000-1000-8000-00805f9b34fb", value)
    )

    private fun address(value: String): String = value.trim().uppercase(Locale.ROOT).also {
        require(BluetoothAdapter.checkBluetoothAddress(it)) { "Invalid Bluetooth address" }
    }

    private fun scan(model: XiaomiScaleModel, selected: String? = null, scanMode: Int = ScanSettings.SCAN_MODE_LOW_LATENCY) = callbackFlow<ScanResult> {
        val scanner = checkNotNull(adapter().bluetoothLeScanner) { "Bluetooth scanner unavailable" }
        val service = ParcelUuid(uuid(model.serviceUuid16))
        val filter = ScanFilter.Builder().apply {
            if (selected != null) setDeviceAddress(address(selected))
            else setServiceData(service, byteArrayOf())
        }.build()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val bytes = result.scanRecord?.getServiceData(service) ?: return
                val expected = if (model == XiaomiScaleModel.MI_SCALE_V1) 10 else 13
                if (bytes.size == expected && (selected == null || result.device.address.equals(selected, true))) trySend(result)
            }
            override fun onScanFailed(errorCode: Int) { close(IllegalStateException("Bluetooth scan failed ($errorCode)")) }
        }
        try {
            scanner.startScan(listOf(filter),
                ScanSettings.Builder().setScanMode(scanMode).build(), callback)
        } catch (e: Exception) { close(e) }
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }

    /** Find only model-specific advertisement shapes; no neighboring measurements are shown or saved. */
    suspend fun findScales(model: XiaomiScaleModel): List<ScaleDevice> {
        val devices = LinkedHashMap<String, ScaleDevice>()
        withTimeoutOrNull(8_000L) {
            scan(model).collect { result ->
                val mac = result.device.address
                devices.putIfAbsent(mac, ScaleDevice(mac, result.scanRecord?.deviceName))
            }
        }
        return devices.values.toList()
    }

    /** One selected-address broadcast stream; the foreground host owns its lifetime. */
    fun observeScale2(selected: String) = scan(XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2, address(selected),
        ScanSettings.SCAN_MODE_BALANCED).mapNotNull { result ->
        val service = ParcelUuid(uuid(XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2.serviceUuid16))
        result.scanRecord?.getServiceData(service)?.let(XiaomiScaleParser::liveScale2)
    }

    /** Snapshot a settled observation using its receive time, not the later save-button time. */
    fun scaleMeasurement(selected: String, result: ScaleReading, receivedAtSeconds: Long): BodyMeasurement {
        val model = XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2
        val (time, sourceId) = identity(selected, result.deviceTime, "scale:$model:${result.weightKg}", receivedAtSeconds)
        return BodyMeasurement(time, result.weightKg, impedanceOhms = result.impedanceOhms,
            source = MeasurementSource.BLE, sourceId = sourceId)
    }

    suspend fun readXiaomiScale(
        selected: String,
        model: XiaomiScaleModel,
    ): BodyMeasurement = coroutineScope {
        val service = ParcelUuid(uuid(model.serviceUuid16))
        val startedAt = Instant.now().epochSecond
        val readings = scan(model, address(selected)).produceIn(this)
        try {
            suspend fun next(): ScaleReading {
                while (true) {
                    val bytes = readings.receive().scanRecord?.getServiceData(service) ?: continue
                    val reading = XiaomiScaleParser.parse(model, bytes) ?: continue
                    // A scale can keep advertising the previous user's final result. When its
                    // clock is plausible, insist on a reading from this foreground weigh-in.
                    val timestamp = reading.deviceTime?.atZone(ZoneId.systemDefault())?.toEpochSecond()
                    if (timestamp != null && abs(timestamp - Instant.now().epochSecond) <= 300 &&
                        timestamp < startedAt - 1) continue
                    return reading
                }
            }
            val first = withTimeout(45_000L) { next() }
            // Body composition can arrive just after the settled weight. Wait briefly for the
            // same measurement's impedance, not another person's weight from a later weigh-in.
            val result = if (model == XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2 && first.impedanceOhms == null) {
                withTimeoutOrNull(12_000L) {
                    while (true) {
                        val candidate = next()
                        val sameTime = first.deviceTime == null || candidate.deviceTime == null ||
                            abs(java.time.Duration.between(first.deviceTime, candidate.deviceTime).seconds) <= 20
                        if (sameTime && abs(candidate.weightKg - first.weightKg) < 0.1 && candidate.impedanceOhms != null)
                            return@withTimeoutOrNull candidate
                    }
                    @Suppress("UNREACHABLE_CODE")
                    null
                } ?: first
            } else first
            val (time, sourceId) = identity(selected, result.deviceTime, "scale:$model:${result.weightKg}")
            BodyMeasurement(time, result.weightKg, bodyFatPercent = null, impedanceOhms = result.impedanceOhms,
                source = MeasurementSource.BLE, sourceId = sourceId)
        } finally { readings.cancel() }
    }

    /**
     * Only the standard final measurement indication, never a speculative PICOOC command.
     * The user measures on the device; a device without the service fails explicitly.
     */
    suspend fun readStandardBloodPressure(selected: String): PressureCandidate {
        val mac = address(selected)
        val result = withTimeout(60_000L) { pressureFrames(mac).first() }
        val (time, sourceId) = identity(mac, result.deviceTime,
            "bp:${result.userId}:${result.systolicMmHg}:${result.diastolicMmHg}:${result.pulseBpm}")
        return PressureCandidate(BloodPressureMeasurement(time, result.systolicMmHg.roundToInt(),
            result.diastolicMmHg.roundToInt(), pulseBpm = result.pulseBpm?.roundToInt(), userSlot = result.userId,
            source = MeasurementSource.BLE, sourceId = sourceId), result.status)
    }

    private fun pressureFrames(selected: String) = callbackFlow<BloodPressureReading> {
        val service = uuid(BloodPressureParser.SERVICE_UUID16)
        val measurement = uuid(BloodPressureParser.MEASUREMENT_UUID16)
        val cccd = uuid(0x2902)
        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    close(IllegalStateException("Blood pressure device disconnected ($status)"))
                } else if (newState == BluetoothProfile.STATE_CONNECTED && !gatt.discoverServices()) {
                    close(IllegalStateException("Unable to discover services"))
                }
            }
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val c = gatt.getService(service)?.getCharacteristic(measurement)
                val d = c?.getDescriptor(cccd)
                if (status != BluetoothGatt.GATT_SUCCESS || c == null || d == null ||
                    c.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE == 0) {
                    close(IllegalStateException("Standard blood pressure service not found"))
                    return
                }
                if (!gatt.setCharacteristicNotification(c, true)) {
                    close(IllegalStateException("Unable to subscribe to blood pressure"))
                    return
                }
                val accepted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_INDICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    d.value = BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    @Suppress("DEPRECATION")
                    gatt.writeDescriptor(d)
                }
                if (!accepted) close(IllegalStateException("Unable to enable blood pressure indications"))
            }
            override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) close(IllegalStateException("Blood pressure subscription failed"))
            }
            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
                if (characteristic.uuid == measurement) BloodPressureParser.parse(value)?.let { trySend(it) }
            }

            @Deprecated("Compatibility below API 33")
            override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: return
                onCharacteristicChanged(gatt, characteristic, value)
            }
        }
        val gatt = checkNotNull(adapter().getRemoteDevice(selected).connectGatt(context, false, callback,
            android.bluetooth.BluetoothDevice.TRANSPORT_LE)) { "Unable to connect" }
        awaitClose {
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
    }

    /** Do not invent a stable device ID when the clock is unset/untrustworthy. Never persist raw MAC addresses. */
    private fun identity(address: String, deviceTime: LocalDateTime?, raw: String, now: Long = Instant.now().epochSecond): Pair<Long, String?> {
        val fromDevice = deviceTime?.atZone(ZoneId.systemDefault())?.toEpochSecond()
        val recent = fromDevice?.takeIf { abs(it - now) <= 300 } ?: return now to null
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("${address.trim().uppercase(Locale.ROOT)}:$recent:$raw".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return recent to "ble:$hash"
    }
}
