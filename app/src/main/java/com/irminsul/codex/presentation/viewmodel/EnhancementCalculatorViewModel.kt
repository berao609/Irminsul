package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.irminsul.codex.data.catalogue.EnhancementMaterialRequirement
import com.irminsul.codex.data.catalogue.EnhancementPlanRequest
import com.irminsul.codex.data.catalogue.EnhancementPlanResult
import com.irminsul.codex.data.catalogue.MaterialVisualMetadata
import com.irminsul.codex.domain.repository.AccountSettingsStore
import com.irminsul.codex.domain.repository.CredentialStore
import com.irminsul.codex.domain.repository.MaterialInventoryStore
import com.irminsul.codex.domain.repository.SyncedMaterialInventorySnapshot
import com.irminsul.codex.domain.repository.SavedEnhancementCalculation
import com.irminsul.codex.domain.repository.SavedEnhancementCalculationStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EnhancementCalculationUiState(
    val isCalculating: Boolean = false,
    val hasCalculated: Boolean = false,
    val materials: List<EnhancementMaterialRequirement> = emptyList(),
    val issue: String? = null,
    val ownedQuantities: Map<String, Long?> = emptyMap(),
    val inventoryIssue: String? = null,
    val isSyncingInventory: Boolean = false,
    val inventorySyncMessage: String? = null,
    val savedCalculations: List<SavedEnhancementCalculation> = emptyList(),
    val isLoadingSavedCalculations: Boolean = false,
    val savedCalculationIssue: String? = null
)

/** Owns enhancement calculation orchestration and material inventory persistence. */
class EnhancementCalculatorViewModel(
    private val calculatePlan: (EnhancementPlanRequest, Map<String, MaterialVisualMetadata>) -> EnhancementPlanResult,
    private val inventoryStore: MaterialInventoryStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val savedCalculationStore: SavedEnhancementCalculationStore? = null,
    private val credentialStore: CredentialStore? = null,
    private val accountSettingsStore: AccountSettingsStore? = null,
    private val syncInventory: (suspend (EnhancementPlanRequest, Set<String>, String, String) -> SyncedMaterialInventorySnapshot)? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(EnhancementCalculationUiState())
    val uiState: StateFlow<EnhancementCalculationUiState> = _uiState.asStateFlow()
    private var calculationJob: Job? = null
    private var savedCalculationsJob: Job? = null

    fun calculate(request: EnhancementPlanRequest, materialVisuals: Map<String, MaterialVisualMetadata>) {
        calculationJob?.cancel()
        calculationJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isCalculating = true, hasCalculated = false, materials = emptyList(), issue = null, ownedQuantities = emptyMap(), inventoryIssue = null, isSyncingInventory = false, inventorySyncMessage = null)
            try {
                val result = withContext(ioDispatcher) { calculatePlan(request, materialVisuals) }
                _uiState.update {
                    it.copy(
                        isCalculating = false,
                        hasCalculated = true,
                        materials = result.materials,
                        issue = result.issue,
                        ownedQuantities = emptyMap(),
                        inventoryIssue = null,
                        isSyncingInventory = false,
                        inventorySyncMessage = null
                    )
                }
                if (result.issue == null && result.materials.isNotEmpty() && syncInventory != null) {
                    _uiState.update {
                        it.copy(
                            isSyncingInventory = true,
                            inventoryIssue = null,
                            inventorySyncMessage = null
                        )
                    }
                    try {
                        val (uid, cookie) = withContext(ioDispatcher) {
                            val selectedUid = accountSettingsStore?.getUid()
                                ?.trim()
                                ?.takeIf(String::isNotBlank)
                                ?: error("Connect your Genshin account in Account before syncing inventory.")
                            val savedCookie = credentialStore?.getCookie()
                                ?.trim()
                                ?.takeIf(String::isNotBlank)
                                ?: error("Reconnect HoYoLAB in Account before syncing inventory.")
                            selectedUid to savedCookie
                        }
                        val snapshot = syncInventory.invoke(
                            request,
                            result.materials.map { it.id }.toSet(),
                            uid,
                            cookie
                        )
                        val quantities = withContext(ioDispatcher) {
                            inventoryStore.replaceSyncedInventorySnapshot(snapshot)
                            result.materials.associate { material ->
                                val legacyKey = "enhancement_owned_" + request.entry.subjectType.name +
                                    ":" + request.entry.id + ":" + material.id
                                material.id to inventoryStore.getOwnedQuantity(material.id, legacyKey)
                            }
                        }
                        _uiState.update {
                            it.copy(
                                isSyncingInventory = false,
                                ownedQuantities = quantities,
                                inventoryIssue = null,
                                inventorySyncMessage = "HoYoLAB inventory synced · estimated quantities"
                            )
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (syncFailure: Exception) {
                        _uiState.update {
                            it.copy(
                                isSyncingInventory = false,
                                inventoryIssue = syncFailure.message
                                    ?: "HoYoLAB inventory sync failed. Manual quantities remain available."
                            )
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(isCalculating = false, hasCalculated = true, materials = emptyList(), issue = failure.message ?: "The calculation failed.", ownedQuantities = emptyMap(), inventoryIssue = null) }
            }
        }
    }

    fun clearResult() {
        calculationJob?.cancel()
        calculationJob = null
        _uiState.update { it.copy(isCalculating = false, hasCalculated = false, materials = emptyList(), issue = null, ownedQuantities = emptyMap(), inventoryIssue = null, isSyncingInventory = false, inventorySyncMessage = null) }
    }

    fun loadSavedCalculations() {
        val store = savedCalculationStore ?: return
        if (savedCalculationsJob?.isActive == true) return
        savedCalculationsJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSavedCalculations = true, savedCalculationIssue = null) }
            try {
                val values = withContext(ioDispatcher) { store.getAll() }
                _uiState.update { it.copy(savedCalculations = values, isLoadingSavedCalculations = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(isLoadingSavedCalculations = false, savedCalculationIssue = failure.message ?: "Could not load saved calculations.") }
            }
        }
    }

    fun saveSavedCalculation(calculation: SavedEnhancementCalculation) {
        val store = savedCalculationStore ?: run {
            _uiState.update { it.copy(savedCalculationIssue = "Saved calculations are unavailable.") }
            return
        }
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { store.save(calculation) }
                val values = withContext(ioDispatcher) { store.getAll() }
                _uiState.update { it.copy(savedCalculations = values, savedCalculationIssue = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(savedCalculationIssue = failure.message ?: "Could not save this calculation.") }
            }
        }
    }

    fun deleteSavedCalculation(id: String) {
        val store = savedCalculationStore ?: return
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { store.delete(id) }
                val values = withContext(ioDispatcher) { store.getAll() }
                _uiState.update { it.copy(savedCalculations = values, savedCalculationIssue = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(savedCalculationIssue = failure.message ?: "Could not delete this calculation.") }
            }
        }
    }

    fun loadOwnedQuantity(materialId: String, legacyStorageKey: String) {
        if (_uiState.value.ownedQuantities.containsKey(materialId)) return
        viewModelScope.launch {
            try {
                val quantity = withContext(ioDispatcher) {
                    inventoryStore.getOwnedQuantity(materialId, legacyStorageKey)
                }
                _uiState.update { current ->
                    if (current.ownedQuantities.containsKey(materialId)) current
                    else current.copy(ownedQuantities = current.ownedQuantities + (materialId to quantity))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(inventoryIssue = failure.message ?: "Could not load owned materials.") }
            }
        }
    }

    fun saveOwnedQuantity(materialId: String, quantity: Long) {
        val safeQuantity = quantity.coerceAtLeast(0L)
        _uiState.update {
            it.copy(ownedQuantities = it.ownedQuantities + (materialId to safeQuantity), inventoryIssue = null)
        }
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) { inventoryStore.saveOwnedQuantity(materialId, safeQuantity) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _uiState.update { it.copy(inventoryIssue = failure.message ?: "Could not save owned materials.") }
            }
        }
    }

    class Factory(
        private val calculatePlan: (EnhancementPlanRequest, Map<String, MaterialVisualMetadata>) -> EnhancementPlanResult,
        private val inventoryStore: MaterialInventoryStore,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        private val savedCalculationStore: SavedEnhancementCalculationStore? = null,
        private val credentialStore: CredentialStore? = null,
        private val accountSettingsStore: AccountSettingsStore? = null,
        private val syncInventory: (suspend (EnhancementPlanRequest, Set<String>, String, String) -> SyncedMaterialInventorySnapshot)? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(EnhancementCalculatorViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return EnhancementCalculatorViewModel(calculatePlan, inventoryStore, ioDispatcher, savedCalculationStore, credentialStore, accountSettingsStore, syncInventory) as T
        }
    }
}
