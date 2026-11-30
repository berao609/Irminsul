package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModelStore
import com.irminsul.codex.data.catalogue.EnhancementCatalogueEntry
import com.irminsul.codex.data.catalogue.EnhancementMaterialRequirement
import com.irminsul.codex.data.catalogue.EnhancementPlanRequest
import com.irminsul.codex.data.catalogue.EnhancementPlanResult
import com.irminsul.codex.data.catalogue.EnhancementSubjectType
import com.irminsul.codex.domain.repository.MaterialInventoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class EnhancementCalculatorViewModelTest {
    @Test
    fun calculatesPlanAndPublishesMaterialRequirements() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val entry = EnhancementCatalogueEntry(
                id = "10000002",
                name = "Test Character",
                rarity = 5,
                subjectType = EnhancementSubjectType.CHARACTER
            )
            val requirement = EnhancementMaterialRequirement("104319", "Mora", 120L, "icon", "fallback", 3)
            val viewModel = EnhancementCalculatorViewModel(
                calculatePlan = { request, _ ->
                    assertEquals(entry, request.entry)
                    EnhancementPlanResult(materials = listOf(requirement))
                },
                inventoryStore = FakeMaterialInventoryStore(),
                ioDispatcher = UnconfinedTestDispatcher()
            )
            store.put("calculator", viewModel)

            viewModel.calculate(
                EnhancementPlanRequest(entry, 1, 90, 0),
                emptyMap()
            )

            assertFalse(viewModel.uiState.value.isCalculating)
            assertEquals(listOf(requirement), viewModel.uiState.value.materials)
            assertNull(viewModel.uiState.value.issue)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun delegatesInventoryReadsAndWritesToStore() {
        val inventory = FakeMaterialInventoryStore()
        inventory.values["104319"] = 50L
        val viewModel = EnhancementCalculatorViewModel(
            calculatePlan = { _, _ -> EnhancementPlanResult() },
            inventoryStore = inventory
        )

        assertEquals(50L, viewModel.getOwnedQuantity("104319", "legacy"))
        viewModel.saveOwnedQuantity("104319", -10L)
        assertEquals(0L, inventory.values["104319"])
    }

    private class FakeMaterialInventoryStore : MaterialInventoryStore {
        val values = mutableMapOf<String, Long>()
        override fun getOwnedQuantity(materialId: String, legacyStorageKey: String): Long? =
            values[materialId]
        override fun saveOwnedQuantity(materialId: String, quantity: Long) {
            values[materialId] = quantity
        }
    }
}
