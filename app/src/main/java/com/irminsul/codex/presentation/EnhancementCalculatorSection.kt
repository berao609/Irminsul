package com.irminsul.codex.presentation

import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irminsul.codex.data.catalogue.BundledEnhancementCatalogueRepository
import com.irminsul.codex.domain.assistant.EnhancementCalculatorWorkingState
import com.irminsul.codex.domain.assistant.AssistantToolDispatcher
import com.irminsul.codex.domain.assistant.AssistantToolRegistry
import com.irminsul.codex.domain.assistant.EnhancementCalculatorAssistantToolFactory
import com.irminsul.codex.domain.assistant.EnhancementCalculatorConfig
import com.irminsul.codex.domain.assistant.EnhancementCalculatorConfigAction
import com.irminsul.codex.domain.assistant.EnhancementCalculatorConfigReducer
import com.irminsul.codex.data.catalogue.EnhancementCatalogueEntry
import com.irminsul.codex.data.catalogue.EnhancementSubjectType
import com.irminsul.codex.domain.model.CharacterSnapshot
import com.irminsul.codex.domain.model.DataValue
import com.irminsul.codex.presentation.viewmodel.EnhancementCatalogueViewModel
import com.irminsul.codex.presentation.viewmodel.EnhancementCalculatorViewModel
import com.irminsul.codex.data.catalogue.EnhancementPlanRequest
import com.irminsul.codex.domain.repository.SavedEnhancementCalculation
import java.util.UUID
import coil.compose.SubcomposeAsyncImage

private enum class CalculatorPage { CHOOSE_TYPE, CHOOSE_ITEM, PLAN }
internal data class CalculatorMaterial(val id: String, val name: String, val required: Long, val iconUrl: String, val fallbackIconUrl: String, val rarity: Int?)

internal fun sortCalculatorMaterialsByRarity(materials: List<CalculatorMaterial>): List<CalculatorMaterial> =
    materials.sortedWith(
        compareByDescending<CalculatorMaterial> { it.rarity ?: 0 }
            .thenBy { if (it.id == "104319") 0 else 1 }
            .thenBy { it.name.lowercase() }
    )
private data class CalculatorResult(val materials: List<CalculatorMaterial>, val issue: String? = null)
private val calculatorLevelCaps = listOf(20, 40, 50, 60, 70, 80, 90)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EnhancementCalculatorSection(
    characters: List<CharacterSnapshot>,
    catalogueViewModel: EnhancementCatalogueViewModel,
    calculatorViewModel: EnhancementCalculatorViewModel,
    onWorkingStateChanged: (EnhancementCalculatorWorkingState) -> Unit,
    onAssistantDispatcherChanged: (AssistantToolDispatcher?) -> Unit
) {
    val catalogueState by catalogueViewModel.uiState.collectAsStateWithLifecycle()
    val calculationState by calculatorViewModel.uiState.collectAsStateWithLifecycle()
    val calculating = calculationState.isCalculating
    val result = remember(calculationState) {
        if (calculationState.isCalculating || !calculationState.hasCalculated) null
        else CalculatorResult(calculationState.materials.map { CalculatorMaterial(it.id, it.name, it.required, it.iconUrl, it.fallbackIconUrl, it.rarity) }, calculationState.issue)
    }
    var calculatorConfig by remember { mutableStateOf(EnhancementCalculatorConfig()) }
    var showSavedCalculations by remember { mutableStateOf(false) }
    val page = when (calculatorConfig.page) {
        EnhancementCalculatorConfig.Page.CHOOSE_TYPE -> CalculatorPage.CHOOSE_TYPE
        EnhancementCalculatorConfig.Page.CHOOSE_ITEM -> CalculatorPage.CHOOSE_ITEM
        EnhancementCalculatorConfig.Page.PLAN -> CalculatorPage.PLAN
    }
    val subjectType = when (calculatorConfig.subjectType) {
        EnhancementCalculatorConfig.SubjectType.CHARACTER -> EnhancementSubjectType.CHARACTER
        EnhancementCalculatorConfig.SubjectType.WEAPON -> EnhancementSubjectType.WEAPON
    }
    fun dispatchConfig(action: EnhancementCalculatorConfigAction) {
        val result = EnhancementCalculatorConfigReducer.reduce(calculatorConfig, action)
        if (result is com.irminsul.codex.domain.assistant.EnhancementCalculatorConfigResult.Accepted) {
            calculatorConfig = result.state
        }
    }
    fun updateFilters(element: String? = calculatorConfig.elementFilter, weaponType: String? = calculatorConfig.weaponTypeFilter, rarity: Int? = calculatorConfig.rarityFilter, owned: Boolean = calculatorConfig.ownedOnly) {
        dispatchConfig(EnhancementCalculatorConfigAction.SetFilters(element, weaponType, rarity, owned))
    }
    var pickerRequest by remember { mutableStateOf<CalculatorPickerRequest?>(null) }
    val selectedEntry = remember(catalogueState.entries, calculatorConfig.selectedItemId, calculatorConfig.subjectType) {
        catalogueState.entries.firstOrNull { entry ->
            entry.id == calculatorConfig.selectedItemId &&
                (if (entry.subjectType == EnhancementSubjectType.CHARACTER) EnhancementCalculatorConfig.SubjectType.CHARACTER else EnhancementCalculatorConfig.SubjectType.WEAPON) == calculatorConfig.subjectType
        }
    }
    LaunchedEffect(catalogueState.entries, catalogueState.isLoading, catalogueState.errorMessage, calculatorConfig.selectedItemId, calculatorConfig.subjectType) {
        val selectedId = calculatorConfig.selectedItemId
        if (selectedId != null && !catalogueState.isLoading && catalogueState.errorMessage == null &&
            catalogueState.entries.none { entry ->
                entry.id == selectedId &&
                    (if (entry.subjectType == EnhancementSubjectType.CHARACTER) EnhancementCalculatorConfig.SubjectType.CHARACTER else EnhancementCalculatorConfig.SubjectType.WEAPON) == calculatorConfig.subjectType
            }
        ) {
            dispatchConfig(EnhancementCalculatorConfigAction.ClearSelection)
            calculatorViewModel.clearResult()
        }
    }
    val currentLevel = calculatorConfig.currentLevel
    val targetLevel = calculatorConfig.targetLevel
    val currentRank = calculatorConfig.currentAscensionRank
    val normalCurrent = calculatorConfig.normalCurrent
    val normalTarget = calculatorConfig.normalTarget
    val skillCurrent = calculatorConfig.skillCurrent
    val skillTarget = calculatorConfig.skillTarget
    val burstCurrent = calculatorConfig.burstCurrent
    val burstTarget = calculatorConfig.burstTarget

    val assistantWorkingState = EnhancementCalculatorWorkingState(
        page = page.name,
        subjectType = selectedEntry?.subjectType?.name ?: subjectType.name,
        selectedItemId = calculatorConfig.selectedItemId,
        selectedItemName = selectedEntry?.name,
        selectedItemRarity = selectedEntry?.rarity,
        currentLevel = selectedEntry?.let { currentLevel },
        targetLevel = selectedEntry?.let { targetLevel },
        currentAscensionRank = selectedEntry?.let { currentRank },
        talents = if (selectedEntry?.subjectType == EnhancementSubjectType.CHARACTER) {
            listOf(
                EnhancementCalculatorWorkingState.TalentTarget("Normal Attack", normalCurrent, normalTarget),
                EnhancementCalculatorWorkingState.TalentTarget("Elemental Skill", skillCurrent, skillTarget),
                EnhancementCalculatorWorkingState.TalentTarget("Elemental Burst", burstCurrent, burstTarget)
            )
        } else emptyList(),
        selectedElementFilter = calculatorConfig.elementFilter,
        selectedWeaponTypeFilter = calculatorConfig.weaponTypeFilter,
        selectedRarityFilter = calculatorConfig.rarityFilter,
        ownedOnly = calculatorConfig.ownedOnly,
        catalogueState = when {
            catalogueState.errorMessage != null -> EnhancementCalculatorWorkingState.CatalogueState.FAILED
            catalogueState.isLoading -> EnhancementCalculatorWorkingState.CatalogueState.LOADING
            catalogueState.entries.isEmpty() -> EnhancementCalculatorWorkingState.CatalogueState.EMPTY
            else -> EnhancementCalculatorWorkingState.CatalogueState.AVAILABLE
        },
        catalogueIssue = catalogueState.errorMessage,
        calculationState = when {
            calculationState.isCalculating -> EnhancementCalculatorWorkingState.CalculationState.CALCULATING
            calculationState.hasCalculated && calculationState.issue != null -> EnhancementCalculatorWorkingState.CalculationState.FAILED
            calculationState.hasCalculated -> EnhancementCalculatorWorkingState.CalculationState.AVAILABLE
            else -> EnhancementCalculatorWorkingState.CalculationState.NOT_RUN
        },
        calculationIssue = calculationState.issue,
        materials = calculationState.materials.map { material ->
            EnhancementCalculatorWorkingState.Material(
                id = material.id,
                name = material.name,
                required = material.required,
                ownedQuantity = calculationState.ownedQuantities[material.id],
                inventoryLookupCompleted = calculationState.ownedQuantities.containsKey(material.id)
            )
        },
        inventoryIssue = calculationState.inventoryIssue
    )
    val assistantDispatcher = remember {
        AssistantToolDispatcher(
            AssistantToolRegistry(
                EnhancementCalculatorAssistantToolFactory.create(
                    currentState = { calculatorConfig },
                    updateState = { updated ->
                        calculatorConfig = updated
                        calculatorViewModel.clearResult()
                    }
                )
            )
        )
    }
    SideEffect {
        onWorkingStateChanged(assistantWorkingState)
        onAssistantDispatcherChanged(assistantDispatcher)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onAssistantDispatcherChanged(null) }
    }

    BackHandler(enabled = showSavedCalculations || (page != CalculatorPage.CHOOSE_TYPE && result == null)) {
        if (showSavedCalculations) showSavedCalculations = false else when (page) {
            CalculatorPage.PLAN -> {
                dispatchConfig(EnhancementCalculatorConfigAction.Navigate(EnhancementCalculatorConfig.Page.CHOOSE_ITEM))
                calculatorViewModel.clearResult()
            }
            CalculatorPage.CHOOSE_ITEM -> dispatchConfig(EnhancementCalculatorConfigAction.Navigate(EnhancementCalculatorConfig.Page.CHOOSE_TYPE))
            CalculatorPage.CHOOSE_TYPE -> Unit
        }
    }

    LaunchedEffect(catalogueViewModel) {
        catalogueViewModel.load()
        calculatorViewModel.loadSavedCalculations()
    }

    val choices = remember(catalogueState.entries, characters, subjectType, calculatorConfig.elementFilter, calculatorConfig.weaponTypeFilter, calculatorConfig.rarityFilter, calculatorConfig.ownedOnly) {
        sortEnhancementCatalogueByRelease(catalogueState.entries.filter { entry ->
            entry.subjectType == subjectType &&
                (calculatorConfig.elementFilter == null || entry.element == calculatorConfig.elementFilter) &&
                (calculatorConfig.weaponTypeFilter == null || entry.weaponType == calculatorConfig.weaponTypeFilter) &&
                (calculatorConfig.rarityFilter == null || entry.rarity == calculatorConfig.rarityFilter) &&
                (!calculatorConfig.ownedOnly || if (entry.subjectType == EnhancementSubjectType.CHARACTER) characters.any { it.id.toString() == entry.id } else characters.any { c -> when (val w = c.weapon) { is DataValue.Available -> w.value.id.toString() == entry.id; is DataValue.Stale -> w.value.id.toString() == entry.id; else -> false } })
        }, characters)
    }

    fun selectItem(entry: EnhancementCatalogueEntry) {
        val ownedLevel = when (entry.subjectType) {
            EnhancementSubjectType.CHARACTER ->
                characters.firstOrNull { it.id.toString() == entry.id }?.level
            EnhancementSubjectType.WEAPON ->
                characters.firstNotNullOfOrNull { character ->
                    when (val weapon = character.weapon) {
                        is DataValue.Available -> weapon.value.takeIf { it.id.toString() == entry.id }?.level
                        is DataValue.Stale -> weapon.value.takeIf { it.id.toString() == entry.id }?.level
                        else -> null
                    }
                }
        }
        val selectedCurrentLevel = (ownedLevel ?: 1).coerceIn(1, 90)
        val selectedTargetLevel = 90
        val rankFloor = calculatorLevelCaps.indexOfFirst { selectedCurrentLevel <= it }.coerceAtLeast(0)
        val rankCeiling = if (selectedCurrentLevel == calculatorLevelCaps[rankFloor]) {
            (rankFloor + 1).coerceAtMost(6)
        } else rankFloor
        val accountAscensionRank = when (entry.subjectType) {
            EnhancementSubjectType.CHARACTER ->
                characters.firstOrNull { it.id.toString() == entry.id }?.ascensionLevel
            EnhancementSubjectType.WEAPON ->
                characters.firstNotNullOfOrNull { character ->
                    when (val weapon = character.weapon) {
                        is DataValue.Available -> weapon.value.takeIf { it.id.toString() == entry.id }?.ascensionLevel
                        is DataValue.Stale -> weapon.value.takeIf { it.id.toString() == entry.id }?.ascensionLevel
                        else -> null
                    }
                }
        }
        val selectedCurrentRank = (accountAscensionRank ?: rankFloor).coerceIn(rankFloor, rankCeiling)
        val skills = characters.firstOrNull { it.id.toString() == entry.id }?.skills.orEmpty()
        val selectedNormalCurrent = skills.firstOrNull { it.type == 1 }?.level?.coerceIn(1, 10) ?: 1
        val selectedSkillCurrent = skills.firstOrNull { it.type == 2 }?.level?.coerceIn(1, 10) ?: 1
        val selectedBurstCurrent = skills.firstOrNull { it.type == 3 }?.level?.coerceIn(1, 10) ?: 1
        dispatchConfig(
            EnhancementCalculatorConfigAction.SelectItem(
                itemId = entry.id,
                subject = if (entry.subjectType == EnhancementSubjectType.CHARACTER) EnhancementCalculatorConfig.SubjectType.CHARACTER else EnhancementCalculatorConfig.SubjectType.WEAPON,
                currentLevel = selectedCurrentLevel,
                targetLevel = selectedTargetLevel,
                ascensionRank = selectedCurrentRank,
                normalCurrent = selectedNormalCurrent,
                normalTarget = 10,
                skillCurrent = selectedSkillCurrent,
                skillTarget = 10,
                burstCurrent = selectedBurstCurrent,
                burstTarget = 10
            )
        )
        calculatorViewModel.clearResult()
    }

    fun calculate() {
        val entry = selectedEntry ?: return
        calculatorViewModel.calculate(
            EnhancementPlanRequest(
                entry = entry,
                currentLevel = currentLevel,
                targetLevel = targetLevel,
                currentAscensionRank = currentRank,
                normalCurrent = normalCurrent,
                normalTarget = normalTarget,
                skillCurrent = skillCurrent,
                skillTarget = skillTarget,
                burstCurrent = burstCurrent,
                burstTarget = burstTarget
            ),
            catalogueState.materialVisuals
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        when (page) {
            CalculatorPage.CHOOSE_TYPE -> {
                if (showSavedCalculations) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showSavedCalculations = false }) { Text("‹ Back") }
                        Text("Saved Calculation", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    calculationState.savedCalculationIssue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    when {
                        calculationState.isLoadingSavedCalculations -> CircularProgressIndicator()
                        calculationState.savedCalculations.isEmpty() -> Text("No saved calculations yet.")
                        else -> calculationState.savedCalculations.forEach { saved ->
                            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(saved.itemName, fontWeight = FontWeight.SemiBold)
                                        Text(saved.subjectType.name + " · " + saved.currentLevel + " → " + saved.targetLevel, style = MaterialTheme.typography.bodySmall)
                                        // Keep the saved subject artwork beneath its identifying text.
                                        if (!saved.iconUrl.isNullOrBlank()) {
                                            SubcomposeAsyncImage(
                                                model = saved.iconUrl,
                                                contentDescription = saved.itemName,
                                                modifier = Modifier.padding(top = 6.dp).size(44.dp),
                                                contentScale = ContentScale.Fit
                                            )
                                        }
                                        TextButton(onClick = {
                                            val type = if (saved.subjectType == SavedEnhancementCalculation.SubjectType.CHARACTER) EnhancementSubjectType.CHARACTER else EnhancementSubjectType.WEAPON
                                            val entry = catalogueState.entries.firstOrNull { it.id == saved.itemId && it.subjectType == type }
                                            if (entry != null) {
                                                dispatchConfig(EnhancementCalculatorConfigAction.SelectItem(
                                                    itemId = saved.itemId,
                                                    subject = if (type == EnhancementSubjectType.CHARACTER) EnhancementCalculatorConfig.SubjectType.CHARACTER else EnhancementCalculatorConfig.SubjectType.WEAPON,
                                                    currentLevel = saved.currentLevel, targetLevel = saved.targetLevel, ascensionRank = saved.currentAscensionRank,
                                                    normalCurrent = saved.normalCurrent, normalTarget = saved.normalTarget,
                                                    skillCurrent = saved.skillCurrent, skillTarget = saved.skillTarget,
                                                    burstCurrent = saved.burstCurrent, burstTarget = saved.burstTarget
                                                ))
                                                showSavedCalculations = false
                                                calculatorViewModel.calculate(EnhancementPlanRequest(
                                                    entry, saved.currentLevel, saved.targetLevel, saved.currentAscensionRank,
                                                    saved.normalCurrent, saved.normalTarget, saved.skillCurrent, saved.skillTarget,
                                                    saved.burstCurrent, saved.burstTarget
                                                ), catalogueState.materialVisuals)
                                            } else {
                                                calculatorViewModel.loadSavedCalculations()
                                            }
                                        }) { Text("Open") }
                                    }
                                    TextButton(onClick = { calculatorViewModel.deleteSavedCalculation(saved.id) }) { Text("Delete") }
                                }
                            }
                        }
                    }
                } else {
                    Text("Enhancement Calculator", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Choose a character or weapon. The catalogue includes all supported 4-star and 5-star game items, not only items on your account.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CalculatorTypeCard("Character", "Character level, ascension, and talent materials") {
                    dispatchConfig(EnhancementCalculatorConfigAction.ChooseSubject(EnhancementCalculatorConfig.SubjectType.CHARACTER))
                }
                CalculatorTypeCard("Weapon", "Weapon level and ascension materials") {
                    dispatchConfig(EnhancementCalculatorConfigAction.ChooseSubject(EnhancementCalculatorConfig.SubjectType.WEAPON))
                }
                CalculatorTypeCard("Saved Calculation", "Reopen or delete a saved enhancement target") {
                    calculatorViewModel.loadSavedCalculations()
                    showSavedCalculations = true
                }
                }
            }
            CalculatorPage.CHOOSE_ITEM -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { dispatchConfig(EnhancementCalculatorConfigAction.Navigate(EnhancementCalculatorConfig.Page.CHOOSE_TYPE)) }) { Text("‹ Back") }
                    Text(if (subjectType == EnhancementSubjectType.CHARACTER) "Choose Character" else "Choose Weapon", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                if (subjectType == EnhancementSubjectType.WEAPON) CalculatorRarityFilters(calculatorConfig.rarityFilter) { updateFilters(rarity = it) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !calculatorConfig.ownedOnly, onClick = { updateFilters(owned = false) }, label = { Text(if (subjectType == EnhancementSubjectType.CHARACTER) "All Characters" else "All Weapons") })
                    FilterChip(selected = calculatorConfig.ownedOnly, onClick = { updateFilters(owned = true) }, label = { Text("Already Owned") })
                }
                if (subjectType == EnhancementSubjectType.CHARACTER) {
                    CalculatorIconFilterRow("Element", calculatorElementFilterOptions(catalogueState.filterIcons?.elementIcons.orEmpty()), calculatorConfig.elementFilter) {
                        updateFilters(element = it)
                    }
                }
                CalculatorIconFilterRow("Weapon type", calculatorWeaponTypeFilterOptions(catalogueState.filterIcons?.weaponTypeIcons.orEmpty()), calculatorConfig.weaponTypeFilter) {
                    updateFilters(weaponType = it)
                }
                Text(choices.size.toString() + " available · 4-star and 5-star", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    catalogueState.isLoading -> CircularProgressIndicator()
                    catalogueState.errorMessage != null -> Text(catalogueState.errorMessage ?: "Catalogue unavailable", color = MaterialTheme.colorScheme.error)
                    choices.isEmpty() -> Text("No items match these filters.")
                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 560.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(choices, key = { it.subjectType.name + ":" + it.id }) { entry ->
                            val isOwned = if (entry.subjectType == EnhancementSubjectType.CHARACTER) {
                                characters.any { it.id.toString() == entry.id }
                            } else {
                                characters.any { character ->
                                    when (val weapon = character.weapon) {
                                        is DataValue.Available -> weapon.value.id.toString() == entry.id
                                        is DataValue.Stale -> weapon.value.id.toString() == entry.id
                                        else -> false
                                    }
                                }
                            }
                            CalculatorChoiceCard(entry, isOwned) { selectItem(entry) }
                        }
                    }
                }
                Text(
                    "Portraits and item icons use source-attributed game asset metadata. Missing assets use a neutral placeholder.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            CalculatorPage.PLAN -> {
                val entry = selectedEntry
                if (entry == null) {
                    Text("Choose a character or weapon first.")
                    TextButton(onClick = { dispatchConfig(EnhancementCalculatorConfigAction.Navigate(EnhancementCalculatorConfig.Page.CHOOSE_TYPE)) }) { Text("Choose item") }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        TextButton(onClick = { dispatchConfig(EnhancementCalculatorConfigAction.Navigate(EnhancementCalculatorConfig.Page.CHOOSE_ITEM)); calculatorViewModel.clearResult() }) { Text("‹ Change") }
                        if (!entry.iconUrl.isNullOrBlank()) {
                            SubcomposeAsyncImage(
                                model = entry.iconUrl,
                                contentDescription = "${entry.name} icon",
                                modifier = Modifier.size(54.dp).clip(RoundedCornerShape(10.dp)),
                                contentScale = if (entry.subjectType == EnhancementSubjectType.CHARACTER) ContentScale.Crop else ContentScale.Fit,
                                loading = { Text("✦") },
                                error = { Text("✦") }
                            )
                        } else {
                            Surface(
                                modifier = Modifier.size(54.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(if (entry.subjectType == EnhancementSubjectType.CHARACTER) "✦" else "⚔")
                                }
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(entry.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2)
                            Text(
                                entry.rarity.toString() + "★ · " + if (entry.subjectType == EnhancementSubjectType.CHARACTER) "Character" else (entry.detail ?: "Weapon"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    CalculatorInputSection(if (entry.subjectType == EnhancementSubjectType.CHARACTER) "Character level" else "Weapon level") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                            CalculatorValueTrigger("Current", currentLevel, Modifier.weight(1f)) {
                                pickerRequest = CalculatorPickerRequest("Current level", currentLevel, 1, 90) { next ->
                                    val floor = calculatorLevelCaps.indexOfFirst { cap -> next <= cap }.coerceAtLeast(0)
                                    val ceiling = if (next == calculatorLevelCaps[floor]) (floor + 1).coerceAtMost(6) else floor
                                    dispatchConfig(
                                        EnhancementCalculatorConfigAction.SetLevelTargets(
                                            current = next,
                                            target = targetLevel.coerceAtLeast(next),
                                            ascensionRank = currentRank.coerceIn(floor, ceiling)
                                        )
                                    )
                                }
                            }
                            CalculatorValueTrigger("Target", targetLevel, Modifier.weight(1f)) { pickerRequest = CalculatorPickerRequest("Target level", targetLevel, currentLevel, 90) { dispatchConfig(EnhancementCalculatorConfigAction.SetLevelTargets(currentLevel, it, currentRank)) } }
                        }
                    }
                    if (entry.subjectType == EnhancementSubjectType.CHARACTER) {
                        CalculatorInputSection("Talent levels") {
                            CalculatorTalentValueRow("Normal Attack", normalCurrent, normalTarget,
                                { pickerRequest = CalculatorPickerRequest("Normal Attack · Current", normalCurrent, 1, 10) { dispatchConfig(EnhancementCalculatorConfigAction.SetTalentTargets(it, normalTarget.coerceAtLeast(it), skillCurrent, skillTarget, burstCurrent, burstTarget)) } },
                                { pickerRequest = CalculatorPickerRequest("Normal Attack · Target", normalTarget, normalCurrent, 10) { dispatchConfig(EnhancementCalculatorConfigAction.SetTalentTargets(normalCurrent, it, skillCurrent, skillTarget, burstCurrent, burstTarget)) } })
                            CalculatorTalentValueRow("Elemental Skill", skillCurrent, skillTarget,
                                { pickerRequest = CalculatorPickerRequest("Elemental Skill · Current", skillCurrent, 1, 10) { dispatchConfig(EnhancementCalculatorConfigAction.SetTalentTargets(normalCurrent, normalTarget, it, skillTarget.coerceAtLeast(it), burstCurrent, burstTarget)) } },
                                { pickerRequest = CalculatorPickerRequest("Elemental Skill · Target", skillTarget, skillCurrent, 10) { dispatchConfig(EnhancementCalculatorConfigAction.SetTalentTargets(normalCurrent, normalTarget, skillCurrent, it, burstCurrent, burstTarget)) } })
                            CalculatorTalentValueRow("Elemental Burst", burstCurrent, burstTarget,
                                { pickerRequest = CalculatorPickerRequest("Elemental Burst · Current", burstCurrent, 1, 10) { dispatchConfig(EnhancementCalculatorConfigAction.SetTalentTargets(normalCurrent, normalTarget, skillCurrent, skillTarget, it, burstTarget.coerceAtLeast(it))) } },
                                { pickerRequest = CalculatorPickerRequest("Elemental Burst · Target", burstTarget, burstCurrent, 10) { dispatchConfig(EnhancementCalculatorConfigAction.SetTalentTargets(normalCurrent, normalTarget, skillCurrent, skillTarget, burstCurrent, it)) } })
                        }
                    }
                    Button(onClick = { calculate() }, enabled = !calculating, modifier = Modifier.fillMaxWidth()) {
                        if (calculating) CircularProgressIndicator(modifier = Modifier.size(18.dp)) else Text("Calculate")
                    }
                    Text(
                        "Current EXP within the selected level is assumed to be 0. Ascension rank is retained from account data when available, otherwise inferred from the selected level. Upgrade costs remain candidate data; incomplete totals are withheld.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    pickerRequest?.let { request ->
        ModalBottomSheet(onDismissRequest = { pickerRequest = null }) {
            var pendingValue by remember(request) { mutableIntStateOf(request.value) }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(request.title, style = MaterialTheme.typography.titleMedium)
                WheelNumberPicker("Select value", pendingValue, request.minimum, request.maximum, onValueChange = { pendingValue = it })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { pickerRequest = null }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                    Button(onClick = { request.onConfirm(pendingValue); pickerRequest = null }, modifier = Modifier.weight(1f)) { Text("Confirm") }
                }
            }
        }
    }

    result?.let { plan ->
        LaunchedEffect(plan.materials, selectedEntry?.id, selectedEntry?.subjectType) {
            val entry = selectedEntry ?: return@LaunchedEffect
            plan.materials.forEach { material ->
                val legacyStorageKey = "enhancement_owned_" + entry.subjectType.name + ":" + entry.id + ":" + material.id
                calculatorViewModel.loadOwnedQuantity(material.id, legacyStorageKey)
            }
        }
        Dialog(onDismissRequest = { calculatorViewModel.clearResult() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(
                Modifier.fillMaxWidth(0.985f).fillMaxHeight(0.97f)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text("Materials", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(selectedEntry?.name.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    TextButton(onClick = { calculatorViewModel.clearResult() }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                        Text("Close", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (plan.issue != null) {
                    Text(plan.issue, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (calculationState.isSyncingInventory) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text(
                            "Syncing this calculation's materials with HoYoLAB…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                calculationState.inventorySyncMessage?.let { message ->
                    Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
                calculationState.inventoryIssue?.let { issue ->
                    Text(issue, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (plan.issue == null && plan.materials.isEmpty()) {
                    Text("No additional materials required.", style = MaterialTheme.typography.bodySmall)
                } else if (plan.issue == null) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 30.dp, end = 2.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Material · owned", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Required", Modifier.width(58.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        Text("Needed", Modifier.width(54.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    val orderedMaterials = sortCalculatorMaterialsByRarity(plan.materials)
                    orderedMaterials.forEachIndexed { index, material ->
                        val hasInventoryValue = calculationState.ownedQuantities.containsKey(material.id)
                        val storedQuantity = calculationState.ownedQuantities[material.id]
                        val remaining = com.irminsul.codex.data.catalogue.EnhancementMaterialInventoryCalculator
                            .remainingQuantity(material.required, storedQuantity)
                        CalculatorMaterialRow(
                            material, storedQuantity ?: 0L, remaining, hasInventoryValue,
                            { next -> calculatorViewModel.saveOwnedQuantity(material.id, next) },
                            { calculatorViewModel.saveOwnedQuantity(material.id, 0L) }
                        )
                        if (index != plan.materials.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f), thickness = 0.5.dp)
                        }
                    }
                }
                Text(
                    "Candidate costs · not production-verified · Genshin-DB " + BundledEnhancementCatalogueRepository.GAME_VERSION,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                calculationState.savedCalculationIssue?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Button(onClick = {
                    val entry = selectedEntry ?: return@Button
                    calculatorViewModel.saveSavedCalculation(SavedEnhancementCalculation(
                        id = UUID.randomUUID().toString(),
                        subjectType = if (entry.subjectType == EnhancementSubjectType.CHARACTER) SavedEnhancementCalculation.SubjectType.CHARACTER else SavedEnhancementCalculation.SubjectType.WEAPON,
                        itemId = entry.id, itemName = entry.name, rarity = entry.rarity, detail = entry.detail, iconUrl = entry.iconUrl,
                        currentLevel = currentLevel, targetLevel = targetLevel, currentAscensionRank = currentRank,
                        normalCurrent = normalCurrent, normalTarget = normalTarget, skillCurrent = skillCurrent, skillTarget = skillTarget,
                        burstCurrent = burstCurrent, burstTarget = burstTarget, savedAtEpochMillis = System.currentTimeMillis()
                    ))
                }, modifier = Modifier.fillMaxWidth()) { Text("Save Calculation") }
            }
        }
    }
}

@Composable
private fun CalculatorTypeCard(title: String, subtitle: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private data class CalculatorFilterOption(val key: String, val label: String, val iconUrl: String)
private fun calculatorElementFilterOptions(icons: Map<String, String>): List<CalculatorFilterOption> =
    listOf("Anemo", "Geo", "Electro", "Dendro", "Hydro", "Pyro", "Cryo").mapNotNull { key ->
        icons[key]?.let { CalculatorFilterOption(key, key, it) }
    }
private fun calculatorWeaponTypeFilterOptions(icons: Map<String, String>): List<CalculatorFilterOption> =
    listOf(
        "SWORD" to "Sword",
        "CLAYMORE" to "Claymore",
        "BOW" to "Bow",
        "POLEARM" to "Polearm",
        "CATALYST" to "Catalyst"
    ).mapNotNull { (key, label) ->
        icons[key]?.let { CalculatorFilterOption(key, label, it) }
    }
private fun calculatorMaterialRarityBackground(rarity: Int?): Color = when (rarity) {
    5 -> Color(0xFFFFC857).copy(alpha = 0.42f)
    4 -> Color(0xFFB388FF).copy(alpha = 0.42f)
    3 -> Color(0xFF64B5F6).copy(alpha = 0.42f)
    2 -> Color(0xFF81C784).copy(alpha = 0.42f)
    1 -> Color(0xFFB0BEC5).copy(alpha = 0.42f)
    else -> Color(0xFF9E9E9E).copy(alpha = 0.18f)
}

@Composable
private fun CalculatorIconFilterRow(title: String, options: List<CalculatorFilterOption>, selected: String?, onSelected: (String?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            CalculatorIconFilter("All", null, selected == null) { onSelected(null) }
            options.forEach { option ->
                CalculatorIconFilter(option.label, option.iconUrl, selected == option.key) { onSelected(if (selected == option.key) null else option.key) }
            }
        }
    }
}
@Composable
private fun CalculatorIconFilter(label: String, iconUrl: String?, selected: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        modifier = Modifier.size(42.dp)) {
        Column(Modifier.fillMaxWidth().padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (iconUrl == null) Text("✦", style = MaterialTheme.typography.titleMedium)
            else SubcomposeAsyncImage(model = iconUrl, contentDescription = "$label filter icon", modifier = Modifier.size(25.dp), contentScale = ContentScale.Fit, colorFilter = if (label == "Cryo") ColorFilter.tint(Color(0xFF8AD7F5)) else null, loading = { Text(if (label == "Cryo") "❄" else "·", color = if (label == "Cryo") Color(0xFF8AD7F5) else MaterialTheme.colorScheme.onSurfaceVariant) }, error = { Text(if (label == "Cryo") "❄" else "·", color = if (label == "Cryo") Color(0xFF8AD7F5) else MaterialTheme.colorScheme.onSurfaceVariant) })
        }
    }
}
@Composable
private fun CalculatorRarityFilters(selected: Int?, onSelected: (Int?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Rarity", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        FilterChip(selected == null, onClick = { onSelected(null) }, label = { Text("All") })
        FilterChip(selected == 5, onClick = { onSelected(if (selected == 5) null else 5) }, label = { Text("5★") })
        FilterChip(selected == 4, onClick = { onSelected(if (selected == 4) null else 4) }, label = { Text("4★") })
    }
}
@Composable
private fun CalculatorChoiceCard(entry: EnhancementCatalogueEntry, owned: Boolean, onClick: () -> Unit) {
    val background = if (entry.rarity == 5) Color(0xFFFFC857).copy(alpha = 0.22f) else Color(0xFFB388FF).copy(alpha = 0.22f)
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = background), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(7.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!entry.iconUrl.isNullOrBlank()) SubcomposeAsyncImage(
                model = entry.iconUrl, contentDescription = "${entry.name} game icon",
                modifier = Modifier.size(76.dp).clip(RoundedCornerShape(10.dp)),
                contentScale = if (entry.subjectType == EnhancementSubjectType.CHARACTER) ContentScale.Crop else ContentScale.Fit,
                loading = { Text("✦", style = MaterialTheme.typography.headlineMedium) },
                error = { Text("✦", style = MaterialTheme.typography.headlineMedium) }
            ) else Text(if (entry.subjectType == EnhancementSubjectType.CHARACTER) "✦" else "⚔", style = MaterialTheme.typography.headlineMedium)
            Text(entry.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, minLines = 2)
            Text(entry.rarity.toString() + "★", style = MaterialTheme.typography.labelSmall)
            Text(if (entry.subjectType == EnhancementSubjectType.CHARACTER) { if (owned) "On account" else "Not owned" } else { if (owned) "Equipped" else "Not seen equipped" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
@Composable
private fun CalculatorInputSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
}
@Composable
private fun CalculatorTalentValueRow(title: String, current: Int, target: Int, onCurrent: () -> Unit, onTarget: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CalculatorValueTrigger("Current", current, Modifier.width(66.dp), onCurrent)
            Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant)
            CalculatorValueTrigger("Target", target, Modifier.width(66.dp), onTarget)
        }
    }
}
private data class CalculatorPickerRequest(val title: String, val value: Int, val minimum: Int, val maximum: Int, val onConfirm: (Int) -> Unit)
@Composable
private fun CalculatorValueTrigger(label: String, value: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier, color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), shape = RoundedCornerShape(8.dp)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}
@Composable
private fun CalculatorMaterialRow(
    material: CalculatorMaterial,
    ownedQuantity: Long,
    remaining: Long?,
    isInventoryKnown: Boolean,
    onOwnedChange: (Long) -> Unit,
    onConfirmZero: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        var useAlternateIcon by remember(material.id) { mutableStateOf(false) }
        SubcomposeAsyncImage(
            model = if (useAlternateIcon) material.fallbackIconUrl else material.iconUrl,
            contentDescription = "${material.name} icon",
            modifier = Modifier.size(26.dp).clip(RoundedCornerShape(5.dp)).background(calculatorMaterialRarityBackground(material.rarity)),
            contentScale = ContentScale.Fit,
            loading = { Text("✦", style = MaterialTheme.typography.labelSmall) },
            error = {
                if (!useAlternateIcon) useAlternateIcon = true
                else Text("✦", style = MaterialTheme.typography.labelSmall)
            }
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text(material.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Own", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (isInventoryKnown) {
                    Surface(
                        onClick = { onOwnedChange((ownedQuantity - 1L).coerceAtLeast(0L)) },
                        modifier = Modifier.size(20.dp),
                        shape = RoundedCornerShape(5.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) { Box(contentAlignment = Alignment.Center) { Text("−", style = MaterialTheme.typography.labelMedium) } }
                    Text(ownedQuantity.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Surface(
                        onClick = { onOwnedChange((ownedQuantity + 1L).coerceAtMost(Long.MAX_VALUE - 1L)) },
                        modifier = Modifier.size(20.dp),
                        shape = RoundedCornerShape(5.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) { Box(contentAlignment = Alignment.Center) { Text("+", style = MaterialTheme.typography.labelMedium) } }
                } else {
                    Box(
                        modifier = Modifier.size(34.dp, 20.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable(onClick = onConfirmZero),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Set 0", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
        Text(material.required.toString(), Modifier.width(58.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, maxLines = 1)
        Text(remaining?.toString() ?: "—", Modifier.width(54.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
    }
}

@Composable
private fun CalculatorQuantityControl(label: String, value: Long, onChange: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        if (label.isNotBlank()) Text(label, style = MaterialTheme.typography.labelSmall)
        TextButton(onClick = { onChange((value - 1L).coerceAtLeast(0L)) }, enabled = value > 0L, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 2.dp, vertical = 0.dp)) { Text("−") }
        Text(value.toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        TextButton(onClick = { onChange((value + 1L).coerceAtMost(Long.MAX_VALUE - 1L)) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 2.dp, vertical = 0.dp)) { Text("+") }
    }
}
