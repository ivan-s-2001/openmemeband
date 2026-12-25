package club.touchtech.openmemeband.ui.workouts

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import club.touchtech.openmemeband.diagnostics.LogBook
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.ManualTrainingStore
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymState
import club.touchtech.openmemeband.training.reconcileTrainingHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ManualTrainingViewModel(application: Application) : AndroidViewModel(application) {
    private val store = ManualTrainingStore(HealthStore.get(application))
    private val _state = MutableStateFlow<GymState?>(null)
    val state = _state.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _failed = MutableStateFlow(false)
    val failed = _failed.asStateFlow()

    init { reload() }

    fun reload() {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            try {
                _state.value = withContext(Dispatchers.IO) { store.load() }
                _failed.value = false
            } catch (e: CancellationException) { throw e } catch (e: Exception) { LogBook.w("Manual training: read failed", e); _failed.value = true } finally { _busy.value = false }
        }
    }

    fun act(action: GymAction) = act(action) {}

    fun act(action: GymAction, onSuccess: () -> Unit) = perform(action, null, onSuccess)

    internal fun start(action: GymAction, inGym: Boolean, onSuccess: () -> Unit) = perform(action, inGym, onSuccess)

    private fun perform(action: GymAction, inGym: Boolean?, onSuccess: () -> Unit) {
        val previous = _state.value ?: return
        if (_busy.value) return
        _busy.value = true
        _failed.value = false
        viewModelScope.launch {
            try {
                val next = withContext(Dispatchers.IO) { store.apply(action, System.currentTimeMillis(), inGym) }
                _state.value = reconcileTrainingHistory(previous, next, action)
                onSuccess()
            } catch (e: CancellationException) { throw e } catch (e: Exception) { LogBook.w("Manual training: save failed", e); _failed.value = true } finally { _busy.value = false }
        }
    }
}
