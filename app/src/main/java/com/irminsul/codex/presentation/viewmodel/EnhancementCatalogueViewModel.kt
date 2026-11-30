package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.data.catalogue.EnhancementCatalogueEntry
import com.irminsul.codex.data.catalogue.EnhancementFilterIconMetadata
import com.irminsul.codex.data.catalogue.MaterialVisualMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EnhancementCatalogueData(
    val entries: List<EnhancementCatalogueEntry>,
    val filterIcons: EnhancementFilterIconMetadata,
    val materialVisuals: Map<String, MaterialVisualMetadata>
)

data class EnhancementCatalogueUiState(
    val entries: List<EnhancementCatalogueEntry> = emptyList(),
    val filterIcons: EnhancementFilterIconMetadata? = null,
    val materialVisuals: Map<String, MaterialVisualMetadata> = emptyMap(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null
)

/**
 * Owns loading and publication of the bundled Enhancement Calculator catalogue.
 * The loader is supplied by the composition root and runs on the injected IO dispatcher.
 */
class EnhancementCatalogueViewModel(
    private val loadCatalogue: suspend () -> EnhancementCatalogueData,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    private val _uiState = MutableStateFlow(EnhancementCatalogueUiState())
    val uiState: StateFlow<EnhancementCatalogueUiState> = _uiState.asStateFlow()

    fun load() {
        if (_uiState.value.entries.isNotEmpty() || !_uiState.value.isLoading && _uiState.value.errorMessage == null) return
        if (_uiState.value.errorMessage != null) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, errorMessage = null)
            try {
                val data = withContext(ioDispatcher) { loadCatalogue() }
                _uiState.value = EnhancementCatalogueUiState(
                    entries = data.entries,
                    filterIcons = data.filterIcons,
                    materialVisuals = data.materialVisuals,
                    isLoading = false
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = failure.message ?: "The bundled game catalogue could not be loaded."
                )
            }
        }
    }

    class Factory(
        private val loadCatalogue: suspend () -> EnhancementCatalogueData,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(EnhancementCatalogueViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return EnhancementCatalogueViewModel(loadCatalogue, ioDispatcher) as T
        }
    }
}
