package club.touchtech.openmemeband.ui.workouts

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import club.touchtech.openmemeband.diagnostics.LogBook
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.ManualTrainingStore
import club.touchtech.openmemeband.training.GymAction
import club.touchtech.openmemeband.training.GymState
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

    fun act(action: GymAction, onSuccess: () -> Unit) {
        val previous = _state.value ?: return
        if (_busy.value) return
        _busy.value = true
        _failed.value = false
        viewModelScope.launch {
            try {
                val next = withContext(Dispatchers.IO) { store.apply(action, System.currentTimeMillis()) }
                _state.value = next.copy(history = (next.history + previous.history.filter { old -> next.history.none { it.id == old.id } })
                    .sortedByDescending { it.startMillis })
                onSuccess()
            } catch (e: CancellationException) { throw e } catch (e: Exception) { LogBook.w("Manual training: save failed", e); _failed.value = true } finally { _busy.value = false }
        }
    }
}
