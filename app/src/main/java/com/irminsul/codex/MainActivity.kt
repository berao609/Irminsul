package com.irminsul.codex

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsRepositoryImpl
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsStore
import com.irminsul.codex.integration.migration.LegacyAccountDataCleanup
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import com.irminsul.codex.presentation.IrminsulTheme
import com.irminsul.codex.presentation.IrminsulScreen
import com.irminsul.codex.presentation.IrminsulStartupScreen
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }

        setContent {
            val view = LocalView.current
            IrminsulTheme(window = window, view = view) {
                var settingsViewModel by remember {
                    mutableStateOf<AssistantProviderSettingsViewModel?>(null)
                }
                var startupError by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(Unit) {
                    try {
                        withContext(Dispatchers.IO) {
                            LegacyAccountDataCleanup(applicationContext).runIfNeeded()
                        }
                        val providerRepository = AssistantProviderSettingsRepositoryImpl(
                            AssistantProviderSettingsStore(applicationContext),
                            AssistantProviderCredentialStore(applicationContext)
                        )
                        settingsViewModel = ViewModelProvider(
                            this@MainActivity,
                            AssistantProviderSettingsViewModel.Factory(
                                providerRepository,
                                providerRepository
                            )
                        )[AssistantProviderSettingsViewModel::class.java]
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        startupError = "Irminsul could not finish its one-time data transition. Restart the app to retry."
                    }
                }

                val currentViewModel = settingsViewModel
                if (currentViewModel == null) {
                    IrminsulStartupScreen(error = startupError)
                } else {
                    IrminsulScreen(assistantProviderSettingsViewModel = currentViewModel)
                }
            }
        }
    }
}
