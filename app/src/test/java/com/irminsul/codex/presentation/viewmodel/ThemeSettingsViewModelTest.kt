package com.irminsul.codex.presentation.viewmodel

import androidx.lifecycle.ViewModelStore
import com.irminsul.codex.domain.repository.ThemeSettingsStore
import com.irminsul.codex.presentation.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSettingsViewModelTest {
    @Test
    fun restoresSavedThemeMode() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val preferences = FakeThemeSettingsStore("dark")
            val viewModel = ThemeSettingsViewModel(preferences, UnconfinedTestDispatcher())
            store.put("theme", viewModel)

            assertEquals(ThemeMode.DARK, viewModel.uiState.value.mode)
            assertTrue(viewModel.uiState.value.isLoaded)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun updatesObservableThemeAndPersistsPreference() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = ViewModelStore()
        try {
            val preferences = FakeThemeSettingsStore("system")
            val viewModel = ThemeSettingsViewModel(preferences, UnconfinedTestDispatcher())
            store.put("theme", viewModel)

            viewModel.setThemeMode(ThemeMode.LIGHT)

            assertEquals(ThemeMode.LIGHT, viewModel.uiState.value.mode)
            assertEquals("light", preferences.savedValue)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    private class FakeThemeSettingsStore(
        private var currentValue: String?
    ) : ThemeSettingsStore {
        var savedValue: String? = null

        override suspend fun getThemeMode(): String? = currentValue

        override suspend fun saveThemeMode(value: String) {
            currentValue = value
            savedValue = value
        }
    }
}
