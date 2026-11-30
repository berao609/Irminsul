package com.irminsul.codex.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.NumberPicker
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import org.hamcrest.Matcher
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import com.irminsul.codex.data.catalogue.EnhancementCatalogueEntry
import com.irminsul.codex.data.catalogue.EnhancementFilterIconMetadata
import com.irminsul.codex.data.catalogue.EnhancementMaterialRequirement
import com.irminsul.codex.data.catalogue.EnhancementPlanResult
import com.irminsul.codex.data.catalogue.EnhancementSubjectType
import com.irminsul.codex.domain.repository.MaterialInventoryStore
import com.irminsul.codex.presentation.viewmodel.EnhancementCatalogueData
import com.irminsul.codex.presentation.viewmodel.EnhancementCatalogueViewModel
import com.irminsul.codex.presentation.viewmodel.EnhancementCalculatorViewModel
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EnhancementCalculatorSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val viewModelStore = ViewModelStore()

    @After
    fun clearViewModels() {
        viewModelStore.clear()
    }

    @Test
    fun selectingCharacterAndCalculatingDisplaysItsMaterialRequirements() {
        val entry = EnhancementCatalogueEntry(
            id = "10000002",
            name = "Test Character",
            rarity = 5,
            subjectType = EnhancementSubjectType.CHARACTER
        )
        val catalogueViewModel = createCatalogueViewModel {
            EnhancementCatalogueData(
                entries = listOf(entry),
                filterIcons = EnhancementFilterIconMetadata(
                    elementIcons = emptyMap(),
                    weaponTypeIcons = emptyMap()
                ),
                materialVisuals = emptyMap()
            )
        }
        val expectedRequirement = EnhancementMaterialRequirement(
            id = "104319",
            name = "Mora",
            required = 120L,
            iconUrl = "",
            fallbackIconUrl = "",
            rarity = 3
        )
        var calculatedEntry: EnhancementCatalogueEntry? = null
        val calculatorViewModel = createCalculatorViewModel { request, _ ->
            calculatedEntry = request.entry
            EnhancementPlanResult(materials = listOf(expectedRequirement))
        }

        composeRule.setContent {
            MaterialTheme {
                EnhancementCalculatorSection(
                    characters = emptyList(),
                    catalogueViewModel = catalogueViewModel,
                    calculatorViewModel = calculatorViewModel
                )
            }
        }

        composeRule.onNodeWithText("Character").performClick()
        composeRule.waitUntil(5_000) {
            !catalogueViewModel.uiState.value.isLoading
        }
        composeRule.onNodeWithText("Test Character").performClick()

        composeRule.onNodeWithText("Character level").assertIsDisplayed()
        composeRule.onNodeWithText("Talent levels").assertIsDisplayed()
        composeRule.onNodeWithText("Calculate").performClick()
        composeRule.waitUntil(5_000) {
            calculatorViewModel.uiState.value.materials.isNotEmpty()
        }

        composeRule.onNodeWithText("Materials").assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithText("Test Character").fetchSemanticsNodes().isNotEmpty()
        )
        composeRule.onNodeWithText("Mora").assertIsDisplayed()
        composeRule.onNodeWithText("120").assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(entry, calculatedEntry)
        }
    }

    @Test
    fun catalogueFailureIsShownInsteadOfAnEmptySelectionList() {
        val catalogueViewModel = createCatalogueViewModel {
            throw IllegalStateException("Catalogue unavailable for test")
        }
        val calculatorViewModel = createCalculatorViewModel { _, _ ->
            error("A calculation must not run when the catalogue fails.")
        }

        composeRule.setContent {
            MaterialTheme {
                EnhancementCalculatorSection(
                    characters = emptyList(),
                    catalogueViewModel = catalogueViewModel,
                    calculatorViewModel = calculatorViewModel
                )
            }
        }

        composeRule.onNodeWithText("Character").performClick()
        composeRule.waitUntil(5_000) {
            !catalogueViewModel.uiState.value.isLoading
        }
        composeRule.onNodeWithText("Catalogue unavailable for test").assertIsDisplayed()
    }

    @Test
    fun selectingWeaponCalculatesWeaponMaterialsWithoutTalentControls() {
        val character = EnhancementCatalogueEntry(
            id = "10000002",
            name = "Test Character",
            rarity = 5,
            subjectType = EnhancementSubjectType.CHARACTER
        )
        val weapon = EnhancementCatalogueEntry(
            id = "11501",
            name = "Test Weapon",
            rarity = 4,
            subjectType = EnhancementSubjectType.WEAPON,
            detail = "Bow"
        )
        val catalogueViewModel = createCatalogueViewModel {
            EnhancementCatalogueData(
                entries = listOf(character, weapon),
                filterIcons = EnhancementFilterIconMetadata(
                    elementIcons = emptyMap(),
                    weaponTypeIcons = emptyMap()
                ),
                materialVisuals = emptyMap()
            )
        }
        val expectedRequirement = EnhancementMaterialRequirement(
            id = "104319",
            name = "Mora",
            required = 250L,
            iconUrl = "",
            fallbackIconUrl = "",
            rarity = 3
        )
        var calculatedRequest: com.irminsul.codex.data.catalogue.EnhancementPlanRequest? = null
        val calculatorViewModel = createCalculatorViewModel { request, _ ->
            calculatedRequest = request
            EnhancementPlanResult(materials = listOf(expectedRequirement))
        }

        composeRule.setContent {
            MaterialTheme {
                EnhancementCalculatorSection(
                    characters = emptyList(),
                    catalogueViewModel = catalogueViewModel,
                    calculatorViewModel = calculatorViewModel
                )
            }
        }

        composeRule.onNodeWithText("Weapon").performClick()
        composeRule.waitUntil(5_000) {
            !catalogueViewModel.uiState.value.isLoading
        }
        composeRule.onNodeWithText("Test Weapon").performClick()

        composeRule.onNodeWithText("Weapon level").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Talent levels").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Calculate").performClick()
        composeRule.waitUntil(5_000) {
            calculatorViewModel.uiState.value.materials.isNotEmpty()
        }

        assertTrue(composeRule.onAllNodesWithText("Test Weapon").fetchSemanticsNodes().isNotEmpty())
        composeRule.onNodeWithText("Mora").assertIsDisplayed()
        composeRule.onNodeWithText("250").assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals(weapon, calculatedRequest?.entry)
            assertEquals(1, calculatedRequest?.currentLevel)
            assertEquals(90, calculatedRequest?.targetLevel)
        }
    }

    @Test
    fun weaponLevelPickerSupportsCancelAndConfirm() {
        val weapon = EnhancementCatalogueEntry(
            id = "11501",
            name = "Test Weapon",
            rarity = 4,
            subjectType = EnhancementSubjectType.WEAPON,
            detail = "Bow"
        )
        val catalogueViewModel = createCatalogueViewModel {
            EnhancementCatalogueData(
                entries = listOf(weapon),
                filterIcons = EnhancementFilterIconMetadata(
                    elementIcons = emptyMap(),
                    weaponTypeIcons = emptyMap()
                ),
                materialVisuals = emptyMap()
            )
        }
        var calculatedRequest: com.irminsul.codex.data.catalogue.EnhancementPlanRequest? = null
        val calculatorViewModel = createCalculatorViewModel { request, _ ->
            calculatedRequest = request
            EnhancementPlanResult(
                materials = listOf(
                    EnhancementMaterialRequirement(
                        id = "104319",
                        name = "Mora",
                        required = 1L,
                        iconUrl = "",
                        fallbackIconUrl = "",
                        rarity = 3
                    )
                )
            )
        }

        composeRule.setContent {
            MaterialTheme {
                EnhancementCalculatorSection(
                    characters = emptyList(),
                    catalogueViewModel = catalogueViewModel,
                    calculatorViewModel = calculatorViewModel
                )
            }
        }

        composeRule.onNodeWithText("Weapon").performClick()
        composeRule.waitUntil(5_000) { !catalogueViewModel.uiState.value.isLoading }
        composeRule.onNodeWithText("Test Weapon").performClick()

        composeRule.onNodeWithText("Target").performClick()
        composeRule.onNodeWithText("Target level").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Select value: 90").assertIsDisplayed()
        onView(isAssignableFrom(NumberPicker::class.java)).perform(scrollPickerBackward())
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithContentDescription("Select value: 89").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Select value: 89").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNodeWithText("Target").performClick()
        composeRule.onNodeWithText("Target level").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Select value: 90").assertIsDisplayed()
        onView(isAssignableFrom(NumberPicker::class.java)).perform(scrollPickerBackward())
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithContentDescription("Select value: 89").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Select value: 89").assertIsDisplayed()
        composeRule.onNodeWithText("Confirm").performClick()

        composeRule.onNodeWithText("Calculate").performClick()
        composeRule.waitUntil(5_000) {
            calculatorViewModel.uiState.value.materials.isNotEmpty()
        }
        composeRule.runOnIdle {
            assertEquals(1, calculatedRequest?.currentLevel)
            assertEquals(89, calculatedRequest?.targetLevel)
        }
    }

    @Test
    fun characterTalentPickerSupportsCancelAndConfirm() {
        val character = EnhancementCatalogueEntry(
            id = "10000002",
            name = "Test Character",
            rarity = 5,
            subjectType = EnhancementSubjectType.CHARACTER
        )
        val catalogueViewModel = createCatalogueViewModel {
            EnhancementCatalogueData(
                entries = listOf(character),
                filterIcons = EnhancementFilterIconMetadata(
                    elementIcons = emptyMap(),
                    weaponTypeIcons = emptyMap()
                ),
                materialVisuals = emptyMap()
            )
        }
        var calculatedRequest: com.irminsul.codex.data.catalogue.EnhancementPlanRequest? = null
        val calculatorViewModel = createCalculatorViewModel { request, _ ->
            calculatedRequest = request
            EnhancementPlanResult(
                materials = listOf(
                    EnhancementMaterialRequirement(
                        id = "104319",
                        name = "Mora",
                        required = 1L,
                        iconUrl = "",
                        fallbackIconUrl = "",
                        rarity = 3
                    )
                )
            )
        }

        composeRule.setContent {
            MaterialTheme {
                EnhancementCalculatorSection(
                    characters = emptyList(),
                    catalogueViewModel = catalogueViewModel,
                    calculatorViewModel = calculatorViewModel
                )
            }
        }

        composeRule.onNodeWithText("Character").performClick()
        composeRule.waitUntil(5_000) { !catalogueViewModel.uiState.value.isLoading }
        composeRule.onNodeWithText("Test Character").performClick()

        composeRule.onAllNodesWithText("Target").get(1).performClick()
        composeRule.onNodeWithText("Normal Attack · Target").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onAllNodesWithText("Target").get(1).performClick()
        composeRule.onNodeWithText("Normal Attack · Target").assertIsDisplayed()
        composeRule.onNodeWithText("Confirm").performClick()

        composeRule.onNodeWithText("Calculate").performClick()
        composeRule.waitUntil(5_000) {
            calculatorViewModel.uiState.value.materials.isNotEmpty()
        }
        composeRule.runOnIdle {
            assertEquals(1, calculatedRequest?.normalCurrent)
            assertEquals(1, calculatedRequest?.normalTarget)
        }
    }

    @Test
    fun calculationFailureIsDisplayedInTheMaterialsResult() {
        val entry = EnhancementCatalogueEntry(
            id = "10000002",
            name = "Test Character",
            rarity = 5,
            subjectType = EnhancementSubjectType.CHARACTER
        )
        val catalogueViewModel = createCatalogueViewModel {
            EnhancementCatalogueData(
                entries = listOf(entry),
                filterIcons = EnhancementFilterIconMetadata(
                    elementIcons = emptyMap(),
                    weaponTypeIcons = emptyMap()
                ),
                materialVisuals = emptyMap()
            )
        }
        val calculatorViewModel = createCalculatorViewModel { _, _ ->
            throw IllegalStateException("Calculation unavailable for test")
        }

        composeRule.setContent {
            MaterialTheme {
                EnhancementCalculatorSection(
                    characters = emptyList(),
                    catalogueViewModel = catalogueViewModel,
                    calculatorViewModel = calculatorViewModel
                )
            }
        }

        composeRule.onNodeWithText("Character").performClick()
        composeRule.waitUntil(5_000) {
            !catalogueViewModel.uiState.value.isLoading
        }
        composeRule.onNodeWithText("Test Character").performClick()
        composeRule.onNodeWithText("Calculate").performClick()
        composeRule.waitUntil(5_000) {
            calculatorViewModel.uiState.value.issue != null
        }

        composeRule.onNodeWithText("Materials").assertIsDisplayed()
        composeRule.onNodeWithText("Calculation unavailable for test").assertIsDisplayed()
    }


    private fun scrollPickerBackward(): ViewAction = object : ViewAction {
        override fun getDescription(): String = "Scroll the native number picker backward by one value"

        override fun getConstraints(): Matcher<View> =
            isAssignableFrom(NumberPicker::class.java)

        override fun perform(uiController: UiController, view: View) {
            check(
                view.performAccessibilityAction(
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
                    null
                )
            ) { "The native number picker did not accept the scroll-backward accessibility action." }
            uiController.loopMainThreadUntilIdle()
        }
    }

    private fun createCatalogueViewModel(
        load: suspend () -> EnhancementCatalogueData
    ) = EnhancementCatalogueViewModel(
        loadCatalogue = load,
        ioDispatcher = Dispatchers.Unconfined
    ).also { viewModelStore.put("catalogue", it) }

    private fun createCalculatorViewModel(
        calculate: (com.irminsul.codex.data.catalogue.EnhancementPlanRequest,
            Map<String, com.irminsul.codex.data.catalogue.MaterialVisualMetadata>) ->
            EnhancementPlanResult
    ) = EnhancementCalculatorViewModel(
        calculatePlan = calculate,
        inventoryStore = object : MaterialInventoryStore {
            override fun getOwnedQuantity(materialId: String, legacyStorageKey: String): Long? = null
            override fun saveOwnedQuantity(materialId: String, quantity: Long) = Unit
        },
        ioDispatcher = Dispatchers.Unconfined
    ).also { viewModelStore.put("calculator", it) }
}
