package club.touchtech.openmemeband.ui.devices

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import club.touchtech.openmemeband.health.HouseholdMeasurements

/** A foreground-only broadcast scale association, not a GATT connection or a health record. */
internal class ScaleRegistration(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("household_devices", Context.MODE_PRIVATE)

    fun current(): HouseholdMeasurements.ScaleDevice? {
        val address = prefs.getString("scale_address", null)?.takeIf(BluetoothAdapter::checkBluetoothAddress) ?: return null
        return HouseholdMeasurements.ScaleDevice(address, prefs.getString("scale_name", null))
    }

    fun save(device: HouseholdMeasurements.ScaleDevice) {
        require(BluetoothAdapter.checkBluetoothAddress(device.address))
        prefs.edit().putString("scale_address", device.address).putString("scale_name", device.name).apply()
    }

    fun automatic(): Boolean = prefs.getBoolean("scale_automatic", true)

    fun setAutomatic(enabled: Boolean) { prefs.edit().putBoolean("scale_automatic", enabled).apply() }

    fun forget() {
        prefs.edit().remove("scale_address").remove("scale_name").apply()
    }

    fun listen(listener: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.registerOnSharedPreferenceChangeListener(listener)
    fun unlisten(listener: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.unregisterOnSharedPreferenceChangeListener(listener)
}

@Composable
internal fun rememberScaleRegistration(registration: ScaleRegistration): HouseholdMeasurements.ScaleDevice? {
    var saved by remember(registration) { mutableStateOf(registration.current()) }
    DisposableEffect(registration) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> saved = registration.current() }
        registration.listen(listener)
        saved = registration.current()
        onDispose { registration.unlisten(listener) }
    }
    return saved
}

@Composable
internal fun rememberScaleAutomatic(registration: ScaleRegistration): Boolean {
    var automatic by remember(registration) { mutableStateOf(registration.automatic()) }
    DisposableEffect(registration) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> automatic = registration.automatic() }
        registration.listen(listener)
        automatic = registration.automatic()
        onDispose { registration.unlisten(listener) }
    }
    return automatic
}
