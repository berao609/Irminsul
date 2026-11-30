package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.domain.model.WeaponPassive
import com.irminsul.codex.domain.repository.WeaponPassiveRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WeaponPassiveUiState(
    val isLoading: Boolean = false,
    val passive: WeaponPassive? = null,
    val isLoaded: Boolean = false
)

internal fun weaponPassiveRequestKey(weaponId: Int, refinementLevel: Int): String =
    "$weaponId:${refinementLevel.coerceIn(1, 5)}"

/** Owns on-demand weapon passive lookup and publishes lifecycle-safe UI state. */
class WeaponPassiveViewModel(
    private val repository: WeaponPassiveRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow<Map<String, WeaponPassiveUiState>>(emptyMap())
    val uiState: StateFlow<Map<String, WeaponPassiveUiState>> = _uiState.asStateFlow()

    fun load(weaponId: Int, weaponName: String?, refinementLevel: Int) {
        val rank = refinementLevel.coerceIn(1, 5)
        val key = weaponPassiveRequestKey(weaponId, rank)
        val current = _uiState.value[key]
        if (current?.isLoading == true || current?.isLoaded == true) return

        _uiState.update { it + (key to WeaponPassiveUiState(isLoading = true)) }
        viewModelScope.launch {
            try {
                val passive = repository.getPassive(weaponName, rank)
                _uiState.update {
                    it + (key to WeaponPassiveUiState(passive = passive, isLoaded = true))
                }
            } catch (cancelled: CancellationException) {
                _uiState.update { it + (key to WeaponPassiveUiState()) }
                throw cancelled
            } catch (_: Exception) {
                _uiState.update {
                    it + (key to WeaponPassiveUiState(isLoaded = true))
                }
            }
        }
    }

    class Factory(
        private val repository: WeaponPassiveRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(WeaponPassiveViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return WeaponPassiveViewModel(repository) as T
        }
    }
}
