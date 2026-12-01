package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModelStore
import com.irminsul.codex.data.catalogue.EnhancementCatalogueEntry
import com.irminsul.codex.data.catalogue.EnhancementFilterIconMetadata
import com.irminsul.codex.data.catalogue.EnhancementSubjectType
import com.irminsul.codex.data.catalogue.MaterialVisualMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancementCatalogueViewModelTest {
    @Test
    fun publishesCatalogueAndMetadataAfterSuccessfulLoad() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val entry = EnhancementCatalogueEntry(
                id = "10000002",
                name = "Test Character",
                rarity = 5,
                subjectType = EnhancementSubjectType.CHARACTER
            )
            val icons = EnhancementFilterIconMetadata(
                elementIcons = mapOf("Anemo" to "https://enka.network/ui/anemo.png"),
                weaponTypeIcons = mapOf("SWORD" to "https://enka.network/ui/sword.png")
            )
            val visual = MaterialVisualMetadata(
                itemId = "104319",
                iconName = "UI_ItemIcon_104319",
                rarity = 4,
                iconUrl = "https://api.ambr.top/assets/UI/UI_ItemIcon_104319.png",
                fallbackIconUrl = "https://enka.network/ui/UI_ItemIcon_104319.png"
            )
            val viewModel = EnhancementCatalogueViewModel(
                loadCatalogue = { EnhancementCatalogueData(listOf(entry), icons, mapOf(visual.itemId to visual)) },
                ioDispatcher = UnconfinedTestDispatcher()
            )
            store.put("catalogue", viewModel)

            viewModel.load()

            val state = viewModel.uiState.value
            assertFalse(state.isLoading)
            assertNull(state.errorMessage)
            assertEquals(listOf(entry), state.entries)
            assertEquals(icons, state.filterIcons)
            assertEquals(mapOf(visual.itemId to visual), state.materialVisuals)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun exposesLoadFailureAndAllowsRetry() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            var attempts = 0
            val entry = EnhancementCatalogueEntry(
                id = "10000002",
                name = "Test Character",
                rarity = 5,
                subjectType = EnhancementSubjectType.CHARACTER
            )
            val viewModel = EnhancementCatalogueViewModel(
                loadCatalogue = {
                    attempts++
                    if (attempts == 1) throw IllegalStateException("asset unavailable")
                    EnhancementCatalogueData(
                        entries = listOf(entry),
                        filterIcons = EnhancementFilterIconMetadata(emptyMap(), emptyMap()),
                        materialVisuals = emptyMap()
                    )
                },
                ioDispatcher = UnconfinedTestDispatcher()
            )
            store.put("catalogue", viewModel)

            viewModel.load()
            assertFalse(viewModel.uiState.value.isLoading)
            assertEquals("asset unavailable", viewModel.uiState.value.errorMessage)

            viewModel.load()
            assertEquals(2, attempts)
            assertTrue(viewModel.uiState.value.entries.contains(entry))
            assertNull(viewModel.uiState.value.errorMessage)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }
}
