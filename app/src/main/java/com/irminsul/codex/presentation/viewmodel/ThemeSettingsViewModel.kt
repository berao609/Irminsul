package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.repository.ThemeSettingsStore
import com.irminsul.codex.presentation.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ThemeSettingsUiState(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val isLoaded: Boolean = false
)

/** Owns the persisted theme selection and serializes preference updates. */
class ThemeSettingsViewModel(
    private val store: ThemeSettingsStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    private val _uiState = MutableStateFlow(ThemeSettingsUiState())
    val uiState: StateFlow<ThemeSettingsUiState> = _uiState.asStateFlow()
    private val saveMutex = Mutex()
    private var userChangedMode = false

    init {
        viewModelScope.launch {
            try {
                val savedMode = withContext(ioDispatcher) { store.getThemeMode() }
                if (!userChangedMode) {
                    _uiState.update {
                        it.copy(mode = ThemeMode.fromPreference(savedMode), isLoaded = true)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!userChangedMode) _uiState.update { it.copy(isLoaded = true) }
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        userChangedMode = true
        _uiState.update { it.copy(mode = mode, isLoaded = true) }
        viewModelScope.launch {
            try {
                saveMutex.withLock {
                    withContext(ioDispatcher) { store.saveThemeMode(mode.preferenceValue) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the selected in-memory theme; persistence can be retried on the next change.
            }
        }
    }

    class Factory(
        private val store: ThemeSettingsStore,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(ThemeSettingsViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return ThemeSettingsViewModel(store, ioDispatcher) as T
        }
    }
}
