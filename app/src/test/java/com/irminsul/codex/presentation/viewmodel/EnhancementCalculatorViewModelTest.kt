package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModelStore
import com.irminsul.codex.data.catalogue.EnhancementCatalogueEntry
import com.irminsul.codex.data.catalogue.EnhancementMaterialRequirement
import com.irminsul.codex.data.catalogue.EnhancementPlanRequest
import com.irminsul.codex.data.catalogue.EnhancementPlanResult
import com.irminsul.codex.data.catalogue.EnhancementSubjectType
import com.irminsul.codex.domain.repository.AccountSettingsStore
import com.irminsul.codex.domain.repository.CredentialStore
import com.irminsul.codex.domain.repository.MaterialInventoryStore
import com.irminsul.codex.domain.repository.SyncedMaterialInventorySnapshot
import com.irminsul.codex.domain.repository.SyncedMaterialQuantity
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
    fun loadsAndSavesInventoryAndPublishesOwnedQuantities() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        val inventory = FakeMaterialInventoryStore()
        inventory.values["104319"] = 50L
        try {
            val viewModel = EnhancementCalculatorViewModel(
                calculatePlan = { _, _ -> EnhancementPlanResult() },
                inventoryStore = inventory,
                ioDispatcher = UnconfinedTestDispatcher()
            )
            store.put("calculator", viewModel)

            viewModel.loadOwnedQuantity("104319", "legacy")
            assertEquals(50L, viewModel.uiState.value.ownedQuantities["104319"])

            viewModel.saveOwnedQuantity("104319", -10L)
            assertEquals(0L, viewModel.uiState.value.ownedQuantities["104319"])
            assertEquals(0L, inventory.values["104319"])
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun calculationSyncsOnlyItsMaterialsAndUsesSyncedQuantities() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        val inventory = FakeMaterialInventoryStore().apply { values["104319"] = 7L }
        val entry = EnhancementCatalogueEntry(
            id = "10000089",
            name = "Furina",
            rarity = 5,
            subjectType = EnhancementSubjectType.CHARACTER
        )
        val requirement = EnhancementMaterialRequirement("104319", "Mora", 120L, "icon", "fallback", 3)
        var syncedIds: Set<String>? = null
        try {
            val viewModel = EnhancementCalculatorViewModel(
                calculatePlan = { _, _ -> EnhancementPlanResult(materials = listOf(requirement)) },
                inventoryStore = inventory,
                ioDispatcher = UnconfinedTestDispatcher(),
                credentialStore = object : CredentialStore {
                    override fun getCookie() = "ltoken_v2=test; ltuid_v2=123456789"
                    override fun saveCookie(cookie: String) = Unit
                    override fun clearCookie() = Unit
                },
                accountSettingsStore = object : AccountSettingsStore {
                    override suspend fun getUid() = "800000001"
                    override suspend fun saveUid(uid: String) = Unit
                    override suspend fun clearUid() = Unit
                },
                syncInventory = { request, materialIds, uid, cookie ->
                    assertEquals(entry, request.entry)
                    assertEquals("800000001", uid)
                    assertEquals("ltoken_v2=test; ltuid_v2=123456789", cookie)
                    syncedIds = materialIds
                    SyncedMaterialInventorySnapshot(
                        quantities = mapOf(
                            "104319" to SyncedMaterialQuantity(
                                240L,
                                SyncedMaterialQuantity.Confidence.APPROXIMATE
                            )
                        ),
                        retrievedAtEpochMillis = 1L
                    )
                }
            )
            store.put("calculator", viewModel)

            viewModel.calculate(EnhancementPlanRequest(entry, 1, 90, 0), emptyMap())

            assertEquals(setOf("104319"), syncedIds)
            assertEquals(240L, viewModel.uiState.value.ownedQuantities["104319"])
            assertFalse(viewModel.uiState.value.isSyncingInventory)
            assertEquals("HoYoLAB inventory synced · estimated quantities", viewModel.uiState.value.inventorySyncMessage)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    private class FakeMaterialInventoryStore : MaterialInventoryStore {
        val values = mutableMapOf<String, Long>()
        private val synced = mutableMapOf<String, Long>()
        override fun getOwnedQuantity(materialId: String, legacyStorageKey: String): Long? =
            synced[materialId] ?: values[materialId]
        override fun saveOwnedQuantity(materialId: String, quantity: Long) {
            values[materialId] = quantity
        }
        override fun replaceSyncedInventorySnapshot(snapshot: SyncedMaterialInventorySnapshot) {
            snapshot.quantities.forEach { (id, value) -> synced[id] = value.quantity }
        }
    }
}
