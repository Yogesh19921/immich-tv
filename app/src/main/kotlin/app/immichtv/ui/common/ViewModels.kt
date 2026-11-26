package app.immichtv.ui.common

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.immichtv.core.data.AssetSource
import app.immichtv.di.AssetSourceRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Owns an [AssetSource] (created with the view model's scope) and registers it for the viewer. */
class SourceViewModel(registry: AssetSourceRegistry, create: (CoroutineScope) -> AssetSource) : ViewModel() {
    val source: AssetSource = create(viewModelScope).also { registry.put(it) }

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch { source.refresh() }
    }
}

/** The state of a one-shot load. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data object Failed : Load<Nothing>
    data class Loaded<T>(val value: T) : Load<T>
}

/** Loads one value (a list of albums, people, ...) and lets the screen retry. */
class LoaderViewModel<T>(private val loader: suspend () -> T) : ViewModel() {
    private val _state = MutableStateFlow<Load<T>>(Load.Loading)
    val state: StateFlow<Load<T>> = _state.asStateFlow()

    init {
        reload()
    }

    fun reload() {
        _state.value = Load.Loading
        viewModelScope.launch {
            _state.value = try {
                Load.Loaded(loader())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Failed
            }
        }
    }
}
