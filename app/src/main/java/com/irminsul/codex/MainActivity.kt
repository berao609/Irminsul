package com.irminsul.codex

import com.irminsul.codex.presentation.CodexBottomNavigationBar
import com.irminsul.codex.presentation.CodexTab
import com.irminsul.codex.presentation.AccountSection

import com.irminsul.codex.presentation.InitialSignInSection
import com.irminsul.codex.presentation.AiAssistantSheet
import com.irminsul.codex.presentation.ToolsSection
import com.irminsul.codex.presentation.VisualsSection
import com.irminsul.codex.presentation.ScreenErrorBanner
import com.irminsul.codex.presentation.HomeInitialLoadingIndicator
import com.irminsul.codex.presentation.HomeSection
import com.irminsul.codex.presentation.CodexScreenHeader
import com.irminsul.codex.presentation.CodexAppTheme
import com.irminsul.codex.presentation.CodexScreen

import android.content.Context
import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil.compose.SubcomposeAsyncImage
import com.irminsul.codex.domain.model.CharacterSnapshot
import com.irminsul.codex.domain.model.DataValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irminsul.codex.api.DailyNote
import com.irminsul.codex.api.HoYoLabClient
import com.irminsul.codex.data.repository.HoYoLabAccountRepository
import com.irminsul.codex.data.repository.GenshinDbWeaponPassiveRepository
import com.irminsul.codex.data.repository.HoYoLabPrivateDataCoordinator
import com.irminsul.codex.data.repository.HoYoLabEnhancementInventorySyncService
import com.irminsul.codex.data.local.repository.RoomPrivateAccountDataStore
import com.irminsul.codex.data.local.IrminsulDatabase
import com.irminsul.codex.data.local.repository.RoomAccountSnapshotStore
import com.irminsul.codex.data.local.repository.SharedPreferencesAccountSettingsStore
import com.irminsul.codex.data.local.repository.SharedPreferencesMaterialInventoryStore
import com.irminsul.codex.data.local.repository.SharedPreferencesSavedEnhancementCalculationStore
import com.irminsul.codex.data.export.ContentResolverAccountDocumentStore
import com.irminsul.codex.data.catalogue.BundledEnhancementCatalogueRepository
import com.irminsul.codex.data.catalogue.BundledMaterialVisualMetadataRepository
import com.irminsul.codex.data.catalogue.BundledEnhancementPlanCalculator
import com.irminsul.codex.presentation.formatGameDescription
import com.irminsul.codex.presentation.sortCharactersByRelease
import com.irminsul.codex.presentation.viewmodel.AccountViewModel
import com.irminsul.codex.presentation.viewmodel.EnhancementCatalogueData
import com.irminsul.codex.presentation.viewmodel.EnhancementCatalogueViewModel
import com.irminsul.codex.presentation.viewmodel.EnhancementCalculatorViewModel
import com.irminsul.codex.presentation.viewmodel.WeaponPassiveViewModel
import com.irminsul.codex.ui.HoYoLabLoginDialog
import com.irminsul.codex.integration.security.HoYoLabCredentialStore
import com.irminsul.codex.integration.security.AssistantProviderCredentialStore
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsStore
import com.irminsul.codex.integration.assistant.AssistantProviderSettingsRepositoryImpl
import com.irminsul.codex.presentation.viewmodel.AssistantProviderSettingsViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.irminsul.codex.domain.analysis.LineupSelectionRules

class MainActivity : ComponentActivity() {
    private lateinit var accountViewModel: AccountViewModel
    private lateinit var enhancementCatalogueViewModel: EnhancementCatalogueViewModel
    private lateinit var enhancementCalculatorViewModel: EnhancementCalculatorViewModel
    private lateinit var weaponPassiveViewModel: WeaponPassiveViewModel
    private lateinit var assistantProviderSettingsViewModel: AssistantProviderSettingsViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hoyoLabCredentialStore = HoYoLabCredentialStore(applicationContext)
        val accountSettingsStore = SharedPreferencesAccountSettingsStore(
            getSharedPreferences("irminsul_prefs", Context.MODE_PRIVATE)
        )
        accountViewModel = ViewModelProvider(
            this,
            AccountViewModel.Factory(
                HoYoLabAccountRepository(),
                RoomAccountSnapshotStore(IrminsulDatabase.getInstance(applicationContext)),
                credentialStore = hoyoLabCredentialStore,
                privateDataCoordinator = HoYoLabPrivateDataCoordinator(
                    privateDataStore = RoomPrivateAccountDataStore(IrminsulDatabase.getInstance(applicationContext))
                ),
                accountSettingsStore = accountSettingsStore,
                accountDocumentStore = ContentResolverAccountDocumentStore(contentResolver)
            )
        )[AccountViewModel::class.java]
        val materialInventoryStore = SharedPreferencesMaterialInventoryStore(
            getSharedPreferences("irminsul_prefs", Context.MODE_PRIVATE)
        )
        enhancementCatalogueViewModel = ViewModelProvider(
            this,
            EnhancementCatalogueViewModel.Factory(loadCatalogue = {
                val appContext = applicationContext
                EnhancementCatalogueData(
                    entries = BundledEnhancementCatalogueRepository.loadAll(appContext),
                    filterIcons = BundledEnhancementCatalogueRepository.loadFilterIconMetadata(appContext),
                    materialVisuals = BundledMaterialVisualMetadataRepository.load(appContext)
                )
            })
        )[EnhancementCatalogueViewModel::class.java]
        enhancementCalculatorViewModel = ViewModelProvider(
            this,
            EnhancementCalculatorViewModel.Factory(
                calculatePlan = BundledEnhancementPlanCalculator(applicationContext)::calculate,
                inventoryStore = materialInventoryStore,
                savedCalculationStore = SharedPreferencesSavedEnhancementCalculationStore(
                    getSharedPreferences("irminsul_prefs", Context.MODE_PRIVATE)
                ),
                credentialStore = hoyoLabCredentialStore,
                accountSettingsStore = accountSettingsStore,
                syncInventory = HoYoLabEnhancementInventorySyncService()::sync
            )
        )[EnhancementCalculatorViewModel::class.java]
        val assistantProviderSettingsRepository = AssistantProviderSettingsRepositoryImpl(
            AssistantProviderSettingsStore(applicationContext),
            AssistantProviderCredentialStore(applicationContext)
        )
        assistantProviderSettingsViewModel = ViewModelProvider(
            this,
            AssistantProviderSettingsViewModel.Factory(
                assistantProviderSettingsRepository,
                assistantProviderSettingsRepository
            )
        )[AssistantProviderSettingsViewModel::class.java]
        weaponPassiveViewModel = ViewModelProvider(
            this,
            WeaponPassiveViewModel.Factory(GenshinDbWeaponPassiveRepository())
        )[WeaponPassiveViewModel::class.java]
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }

        setContent {
            val view = LocalView.current
            CodexAppTheme(
                window = window,
                view = view
            ) {
                CodexScreen(
                    accountViewModel = accountViewModel,
                    enhancementCatalogueViewModel = enhancementCatalogueViewModel,
                    enhancementCalculatorViewModel = enhancementCalculatorViewModel,
                    weaponPassiveViewModel = weaponPassiveViewModel,
                    assistantProviderSettingsViewModel = assistantProviderSettingsViewModel
                )
            }
        }
    }
}

