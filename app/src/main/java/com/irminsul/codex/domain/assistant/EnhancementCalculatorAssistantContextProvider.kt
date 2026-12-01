package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import java.time.Clock

/**
 * Immutable calculator state captured from the feature when the user opens the assistant.
 * Values are copied from the live calculator UI and its deterministic result; this type
 * does not calculate costs or read presentation, persistence, or account stores.
 */
data class EnhancementCalculatorWorkingState(
    val page: String,
    val subjectType: String?,
    val selectedItemId: String?,
    val selectedItemName: String?,
    val selectedItemRarity: Int?,
    val currentLevel: Int?,
    val targetLevel: Int?,
    val currentAscensionRank: Int?,
    val talents: List<TalentTarget>,
    val selectedElementFilter: String?,
    val selectedWeaponTypeFilter: String?,
    val selectedRarityFilter: Int?,
    val ownedOnly: Boolean,
    val catalogueState: CatalogueState,
    val catalogueIssue: String? = null,
    val calculationState: CalculationState,
    val calculationIssue: String? = null,
    val materials: List<Material>,
    val inventoryIssue: String? = null
) {
    enum class CatalogueState { LOADING, AVAILABLE, FAILED, EMPTY }
    enum class CalculationState { NOT_RUN, CALCULATING, AVAILABLE, FAILED }

    data class TalentTarget(
        val talent: String,
        val currentLevel: Int,
        val targetLevel: Int
    )

    data class Material(
        val id: String,
        val name: String,
        val required: Long,
        val ownedQuantity: Long?,
        /** True when the inventory lookup completed, even if no quantity was recorded. */
        val inventoryLookupCompleted: Boolean
    )
}

/** Converts the calculator's current working state and authoritative plan output to AI context. */
class EnhancementCalculatorAssistantContextProvider(
    private val workingState: EnhancementCalculatorWorkingState,
    private val clock: Clock = Clock.systemUTC()
) : AssistantContextProvider {

    override fun provide(request: AssistantContextRequest): List<AssistantContextContribution> {
        if (request.activeFeatureId != FEATURE_ID) return emptyList()
        val capturedAt = clock.instant()
        val active = AssistantContextContribution(
            section = AssistantContextSection.ACTIVE_WORKING_STATE,
            ownerId = FEATURE_ID,
            source = appSource(capturedAt),
            state = AssistantContextDataState.AVAILABLE,
            payload = objectValue(
                "destination" to stringValue(request.activeDestination),
                "calculatorPage" to stringValue(workingState.page),
                "subjectType" to nullableString(workingState.subjectType),
                "selectedItemId" to nullableString(workingState.selectedItemId),
                "selectedItemName" to nullableString(workingState.selectedItemName),
                "selectedItemRarity" to nullableNumber(workingState.selectedItemRarity),
                "currentLevel" to nullableNumber(workingState.currentLevel),
                "targetLevel" to nullableNumber(workingState.targetLevel),
                "currentAscensionRank" to nullableNumber(workingState.currentAscensionRank),
                "catalogueState" to stringValue(workingState.catalogueState.name),
                "catalogueIssue" to nullableString(workingState.catalogueIssue),
                "talentTargets" to arrayValue(workingState.talents.map { talent ->
                    objectValue(
                        "talent" to stringValue(talent.talent),
                        "currentLevel" to numberValue(talent.currentLevel),
                        "targetLevel" to numberValue(talent.targetLevel)
                    )
                }),
                "filters" to objectValue(
                    "element" to nullableString(workingState.selectedElementFilter),
                    "weaponType" to nullableString(workingState.selectedWeaponTypeFilter),
                    "rarity" to nullableNumber(workingState.selectedRarityFilter),
                    "ownedOnly" to booleanValue(workingState.ownedOnly)
                )
            )
        )

        val result = when (workingState.calculationState) {
            EnhancementCalculatorWorkingState.CalculationState.AVAILABLE ->
                AssistantContextContribution(
                    section = AssistantContextSection.DETERMINISTIC_RESULTS,
                    ownerId = FEATURE_ID,
                    source = domainSource(capturedAt, "enhancement-calculator.deterministic-plan"),
                    state = AssistantContextDataState.AVAILABLE,
                    payload = objectValue(
                        "authority" to stringValue("Deterministic application calculation"),
                        "materials" to arrayValue(workingState.materials.map { material ->
                            objectValue(
                                "id" to stringValue(material.id),
                                "name" to stringValue(material.name),
                                "required" to numberValue(material.required)
                            )
                        })
                    )
                )
            EnhancementCalculatorWorkingState.CalculationState.FAILED ->
                AssistantContextContribution(
                    section = AssistantContextSection.DETERMINISTIC_RESULTS,
                    ownerId = FEATURE_ID,
                    source = domainSource(capturedAt, "enhancement-calculator.deterministic-plan"),
                    state = AssistantContextDataState.FAILED,
                    message = workingState.calculationIssue ?: "The enhancement calculation failed."
                )
            EnhancementCalculatorWorkingState.CalculationState.NOT_RUN,
            EnhancementCalculatorWorkingState.CalculationState.CALCULATING ->
                AssistantContextContribution(
                    section = AssistantContextSection.DETERMINISTIC_RESULTS,
                    ownerId = FEATURE_ID,
                    source = domainSource(capturedAt, "enhancement-calculator.deterministic-plan"),
                    state = AssistantContextDataState.UNAVAILABLE,
                    message = if (workingState.calculationState == EnhancementCalculatorWorkingState.CalculationState.CALCULATING) {
                        "The enhancement calculation is still running."
                    } else {
                        "No deterministic material calculation has been run for the current targets."
                    }
                )
        }

        val inventory = if (workingState.calculationState != EnhancementCalculatorWorkingState.CalculationState.AVAILABLE) {
            AssistantContextContribution(
                section = AssistantContextSection.MATERIAL_INVENTORY,
                ownerId = FEATURE_ID,
                source = domainSource(capturedAt, "enhancement-calculator.local-material-inventory"),
                state = AssistantContextDataState.UNAVAILABLE,
                message = "Material inventory is only loaded for a calculated material plan."
            )
        } else {
            val completed = workingState.materials.count { it.inventoryLookupCompleted }
            val state = when {
                workingState.materials.isEmpty() -> AssistantContextDataState.UNAVAILABLE
                completed == 0 -> AssistantContextDataState.MISSING
                completed < workingState.materials.size -> AssistantContextDataState.PARTIAL
                else -> AssistantContextDataState.AVAILABLE
            }
            if (state == AssistantContextDataState.MISSING || state == AssistantContextDataState.UNAVAILABLE) {
                AssistantContextContribution(
                    section = AssistantContextSection.MATERIAL_INVENTORY,
                    ownerId = FEATURE_ID,
                    source = domainSource(capturedAt, "enhancement-calculator.local-material-inventory"),
                    state = state,
                    message = workingState.inventoryIssue ?: if (workingState.materials.isEmpty()) {\n                        "The calculated plan contains no material rows, so inventory is not applicable."\n                    } else {\n                        "No owned-material quantities have been loaded."\n                    }
                )
            } else {
                AssistantContextContribution(
                    section = AssistantContextSection.MATERIAL_INVENTORY,
                    ownerId = FEATURE_ID,
                    source = domainSource(capturedAt, "enhancement-calculator.local-material-inventory"),
                    state = state,
                    payload = objectValue(
                        "materials" to arrayValue(workingState.materials.map { material ->
                            objectValue(
                                "id" to stringValue(material.id),
                                "name" to stringValue(material.name),
                                "ownedQuantity" to nullableLong(material.ownedQuantity),
                                "inventoryLookupCompleted" to booleanValue(material.inventoryLookupCompleted)
                            )
                        })
                    ),
                    message = workingState.inventoryIssue
                )
            }
        }

        return listOf(active, result, inventory)
    }

    private fun appSource(capturedAt: java.time.Instant) = AssistantContextSource(
        sourceId = "tools.enhancement-calculator",
        kind = AssistantContextSourceKind.APP_STATE,
        capturedAt = capturedAt,
        provenance = "Current Enhancement Calculator selections and inputs."
    )

    private fun domainSource(capturedAt: java.time.Instant, sourceId: String) = AssistantContextSource(
        sourceId = sourceId,
        kind = AssistantContextSourceKind.DOMAIN_RESULT,
        capturedAt = capturedAt,
        provenance = "Local Enhancement Calculator catalogue, deterministic plan, or saved material inventory."
    )

    private fun objectValue(vararg fields: Pair<String, StructuredData>) =
        StructuredData.ObjectValue(fields.toMap())
    private fun arrayValue(values: List<StructuredData>) = StructuredData.ArrayValue(values)
    private fun stringValue(value: String) = StructuredData.StringValue(value)
    private fun numberValue(value: Int) = StructuredData.NumberValue(value.toString())
    private fun numberValue(value: Long) = StructuredData.NumberValue(value.toString())
    private fun nullableString(value: String?): StructuredData = value?.let(::stringValue) ?: StructuredData.NullValue
    private fun nullableNumber(value: Int?): StructuredData = value?.let(::numberValue) ?: StructuredData.NullValue
    private fun nullableLong(value: Long?): StructuredData = value?.let(::numberValue) ?: StructuredData.NullValue
    private fun booleanValue(value: Boolean) = StructuredData.BooleanValue(value)

    companion object {
        const val FEATURE_ID = "enhancement-calculator"
    }
}
