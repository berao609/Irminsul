package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.data.catalogue.EnhancementMaterialRequirement
import com.irminsul.codex.data.catalogue.EnhancementPlanRequest
import com.irminsul.codex.data.catalogue.EnhancementPlanResult
import com.irminsul.codex.data.catalogue.MaterialVisualMetadata
import com.irminsul.codex.domain.repository.MaterialInventoryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EnhancementCalculationUiState(
    val isCalculating: Boolean = false,
    val materials: List<EnhancementMaterialRequirement> = emptyList(),
    val issue: String? = null
)

/** Owns enhancement calculation orchestration and material inventory persistence. */
class EnhancementCalculatorViewModel(
    private val calculatePlan: (EnhancementPlanRequest, Map<String, MaterialVisualMetadata>) -> EnhancementPlanResult,
    private val inventoryStore: MaterialInventoryStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    private val _uiState = MutableStateFlow(EnhancementCalculationUiState())
    val uiState: StateFlow<EnhancementCalculationUiState> = _uiState.asStateFlow()
    private var calculationJob: Job? = null

    fun calculate(request: EnhancementPlanRequest, materialVisuals: Map<String, MaterialVisualMetadata>) {
        calculationJob?.cancel()
        calculationJob = viewModelScope.launch {
            _uiState.value = EnhancementCalculationUiState(isCalculating = true)
            try {
                val result = withContext(ioDispatcher) { calculatePlan(request, materialVisuals) }
                _uiState.value = EnhancementCalculationUiState(
                    materials = result.materials,
                    issue = result.issue
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.value = EnhancementCalculationUiState(
                    issue = failure.message ?: "The calculation failed."
                )
            }
        }
    }

    fun clearResult() {
        calculationJob?.cancel()
        calculationJob = null
        _uiState.value = EnhancementCalculationUiState()
    }

    fun getOwnedQuantity(materialId: String, legacyStorageKey: String): Long? =
        inventoryStore.getOwnedQuantity(materialId, legacyStorageKey)

    fun saveOwnedQuantity(materialId: String, quantity: Long) =
        inventoryStore.saveOwnedQuantity(materialId, quantity.coerceAtLeast(0L))

    class Factory(
        private val calculatePlan: (EnhancementPlanRequest, Map<String, MaterialVisualMetadata>) -> EnhancementPlanResult,
        private val inventoryStore: MaterialInventoryStore,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(EnhancementCalculatorViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return EnhancementCalculatorViewModel(calculatePlan, inventoryStore, ioDispatcher) as T
        }
    }
}
