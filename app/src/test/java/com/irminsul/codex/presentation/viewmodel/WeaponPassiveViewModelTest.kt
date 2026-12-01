package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModelStore
import com.irminsul.codex.domain.model.WeaponPassive
import com.irminsul.codex.domain.repository.WeaponPassiveRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeaponPassiveViewModelTest {
    @Test
    fun publishesPassiveAndDoesNotRepeatSuccessfulLookup() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val repository = FakeWeaponPassiveRepository(
                WeaponPassive("Example Passive", "The refinement effect.")
            )
            val viewModel = WeaponPassiveViewModel(repository)
            store.put("weapon-passive", viewModel)

            viewModel.load(11501, "Example Weapon", 2)
            viewModel.load(11501, "Example Weapon", 2)

            val state = viewModel.uiState.value["11501:2"]
            assertFalse(state?.isLoading ?: true)
            assertTrue(state?.isLoaded == true)
            assertEquals("The refinement effect.", state?.passive?.description)
            assertEquals(1, repository.calls)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun publishesUnavailableStateWhenRepositoryFails() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val repository = FakeWeaponPassiveRepository(null).apply {
                failure = IllegalStateException("network unavailable")
            }
            val viewModel = WeaponPassiveViewModel(repository)
            store.put("weapon-passive", viewModel)

            viewModel.load(11501, "Example Weapon", 1)

            val state = viewModel.uiState.value["11501:1"]
            assertFalse(state?.isLoading ?: true)
            assertTrue(state?.isLoaded == true)
            assertEquals(null, state?.passive)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    private class FakeWeaponPassiveRepository(
        private val result: WeaponPassive?
    ) : WeaponPassiveRepository {
        var calls = 0
        var failure: Exception? = null

        override suspend fun getPassive(weaponName: String?, refinementLevel: Int): WeaponPassive? {
            calls++
            failure?.let { throw it }
            return result
        }
    }
}
