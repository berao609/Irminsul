package com.irminsul.codex

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.ViewModelProvider
import androidx.core.view.WindowCompat
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsRepositoryImpl
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsStore
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import com.irminsul.codex.presentation.CodexAppTheme
import com.irminsul.codex.presentation.IrminsulScreen
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel

class MainActivity : ComponentActivity() {
    private lateinit var assistantProviderSettingsViewModel: AssistantProviderSettingsViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val assistantProviderRepository = AssistantProviderSettingsRepositoryImpl(
            AssistantProviderSettingsStore(applicationContext),
            AssistantProviderCredentialStore(applicationContext)
        )
        assistantProviderSettingsViewModel = ViewModelProvider(
            this,
            AssistantProviderSettingsViewModel.Factory(
                assistantProviderRepository,
                assistantProviderRepository
            )
        )[AssistantProviderSettingsViewModel::class.java]

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }

        setContent {
            val view = LocalView.current
            CodexAppTheme(window = window, view = view) {
                IrminsulScreen(
                    assistantProviderSettingsViewModel = assistantProviderSettingsViewModel
                )
            }
        }
    }
}
