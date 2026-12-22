package club.touchtech.openmemeband.ui.devices

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.HouseholdMeasurements
import club.touchtech.openmemeband.health.recordBodyMeasurement
import club.touchtech.openmemeband.protocol.household.ScaleWeighingMachine
import club.touchtech.openmemeband.protocol.household.ScaleWeighingSession
import club.touchtech.openmemeband.protocol.household.WeighingStage
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Activity-scoped single scanner: remains alive when the measurement page is pushed. */
internal class ScaleWeighingViewModel(application: Application) : AndroidViewModel(application) {
    private val reader = HouseholdMeasurements(application)
    private val store = HealthStore.get(application)
    private var machine = ScaleWeighingMachine()
    private var watch: Job? = null
    private var selected: HouseholdMeasurements.ScaleDevice? = null
    private val _session = MutableStateFlow<ScaleWeighingSession?>(null)
    val session = _session.asStateFlow()
    private val _discovering = MutableStateFlow(false)
    val discovering = _discovering.asStateFlow()
    private val _saving = MutableStateFlow(false)
    val saving = _saving.asStateFlow()
    private val _saveFailed = MutableStateFlow(false)
    val saveFailed = _saveFailed.asStateFlow()

    private fun publish() { _session.value = machine.session }

    fun configure(device: HouseholdMeasurements.ScaleDevice?, enabled: Boolean) {
        if (selected?.address != device?.address) {
            watch?.cancel(); watch = null
            selected = device
            machine = ScaleWeighingMachine()
            publish()
        }
        if (!enabled || device == null || _discovering.value) {
            if (watch != null) {
                watch?.cancel(); watch = null
                machine.interrupt()
                publish()
            }
            return
        }
        if (watch?.isActive == true) return
        machine.watchStarted(System.currentTimeMillis())
        val activeMachine = machine
        watch = viewModelScope.launch {
            try {
                coroutineScope {
                    launch {
                        reader.observeScale2(device.address).collect { frame ->
                            val now = System.currentTimeMillis()
                            val timestamp = frame.reading?.deviceTime?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
                            activeMachine.accept(frame, now, timestamp)
                            if (machine === activeMachine) publish()
                        }
                    }
                    // While idle most packets need no UI changes; tick only the active session.
                    while (true) {
                        delay(500)
                        activeMachine.tick(System.currentTimeMillis())
                        if (machine === activeMachine) publish()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (machine === activeMachine) {
                    activeMachine.interrupt()
                    publish()
                }
            }
        }
    }

    fun stopForeground() { configure(selected, enabled = false) }

    suspend fun discover(): List<HouseholdMeasurements.ScaleDevice> {
        _discovering.value = true
        // Await scan cleanup before starting discovery: Android limits concurrent scans.
        val current = watch
        watch = null
        current?.cancel()
        current?.join()
        machine.dismiss()
        publish()
        return reader.findScales(club.touchtech.openmemeband.protocol.household.XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2)
    }

    fun finishDiscovery() { _discovering.value = false }

    fun startManual(device: HouseholdMeasurements.ScaleDevice) {
        if (selected?.address != device.address) configure(device, enabled = false)
        _saveFailed.value = false
        machine.startManual(System.currentTimeMillis())
        publish()
        configure(device, enabled = true)
    }

    fun dismiss() {
        if (_saving.value) return
        machine.dismiss()
        _saveFailed.value = false
        publish()
    }

    fun measurement(current: ScaleWeighingSession): BodyMeasurement? {
        val device = selected ?: return null
        if (current.stage != WeighingStage.READY) return null
        return reader.scaleMeasurement(device.address, current.reading ?: return null, (current.observedAtMs ?: return null) / 1000)
    }

    fun save(measurement: BodyMeasurement, done: () -> Unit) {
        if (_saving.value || session.value?.stage != WeighingStage.READY) return
        _saving.value = true
        _saveFailed.value = false
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { store.recordBodyMeasurement(measurement) }
                machine.dismiss()
                publish()
                done()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _saveFailed.value = true
            } finally { _saving.value = false }
        }
    }
}
