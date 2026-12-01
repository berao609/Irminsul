package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.AccountSectionMetadata
import com.irminsul.codex.domain.model.CharacterSnapshot
import com.irminsul.codex.domain.model.DataValue
import com.irminsul.codex.domain.model.SectionStatus
import com.irminsul.codex.domain.model.StructuredData
import java.time.Clock

/**
 * Captures the current four-slot lineup and the local owned roster.
 * It describes arrangement only; it does not infer roles, combat strength, or synergy.
 */
class LineupSimulatorAssistantContextProvider(
    private val roster: DataValue<List<CharacterSnapshot>>,
    private val sectionMetadata: AccountSectionMetadata?,
    private val selectedCharacterIds: List<Int>,
    private val clock: Clock = Clock.systemUTC()
) : AssistantContextProvider {

    override fun provide(request: AssistantContextRequest): List<AssistantContextContribution> {
        if (request.activeFeatureId != FEATURE_ID) return emptyList()

        val capturedAt = clock.instant()
        val characters = when (val value = roster) {
            is DataValue.Available -> value.value
            is DataValue.Stale -> value.value
            else -> emptyList()
        }
        val normalizedIds = selectedCharacterIds.distinct().take(MAX_TEAM_SIZE)
        val selectedIds = normalizedIds.filter { id -> characters.any { it.id == id } }
        val unresolvedIds = normalizedIds.filterNot { it in selectedIds }
        val selectedNames = selectedIds.mapNotNull { id ->
            characters.firstOrNull { it.id == id }?.name
        }

        val active = AssistantContextContribution(
            section = AssistantContextSection.ACTIVE_WORKING_STATE,
            ownerId = FEATURE_ID,
            source = appSource(capturedAt),
            state = AssistantContextDataState.AVAILABLE,
            payload = objectValue(
                "destination" to stringValue(request.activeDestination),
                "selectedCharacterIds" to arrayValue(selectedIds.map(::numberValue)),
                "selectedCharacterNames" to arrayValue(selectedNames.map(::stringValue)),
                "selectedCount" to numberValue(selectedIds.size),
                "teamCapacity" to numberValue(MAX_TEAM_SIZE),
                "unresolvedSelectedCharacterIds" to arrayValue(unresolvedIds.map(::numberValue)),
                "analysisScope" to stringValue("Arrangement only; combat strength, roles, rotations, and synergy are not evaluated.")
            )
        )

        val rosterState = when (roster) {
            is DataValue.Available -> when {
                unresolvedIds.isNotEmpty() -> AssistantContextDataState.PARTIAL
                sectionMetadata?.status == SectionStatus.PARTIAL -> AssistantContextDataState.PARTIAL
                else -> AssistantContextDataState.AVAILABLE
            }
            is DataValue.Stale -> AssistantContextDataState.STALE
            DataValue.Missing -> AssistantContextDataState.MISSING
            DataValue.Unavailable -> AssistantContextDataState.UNAVAILABLE
            is DataValue.Failed -> AssistantContextDataState.FAILED
        }
        val retrievedAt = when (val value = roster) {
            is DataValue.Available -> value.retrievedAt
            is DataValue.Stale -> value.lastRetrievedAt
            else -> sectionMetadata?.retrievedAt
        }
        val lastSuccessfulRetrievedAt = sectionMetadata?.lastSuccessfulRetrievalAt ?: retrievedAt
        val failureMessage = (roster as? DataValue.Failed)?.reason

        val rosterContribution = AssistantContextContribution(
            section = AssistantContextSection.OWNED_ROSTER,
            ownerId = FEATURE_ID,
            source = AssistantContextSource(
                sourceId = "account-snapshot.characters",
                kind = AssistantContextSourceKind.ACCOUNT_SNAPSHOT,
                capturedAt = capturedAt,
                retrievedAt = retrievedAt,
                lastSuccessfulRetrievedAt = lastSuccessfulRetrievedAt,
                provenance = sectionMetadata?.source
                    ?: "Normalized character roster from the local account snapshot."
            ),
            state = rosterState,
            payload = if (rosterState in PAYLOAD_STATES) {
                objectValue(
                    "characters" to arrayValue(characters.map { character ->
                        objectValue(
                            "id" to numberValue(character.id),
                            "name" to nullableString(character.name),
                            "element" to nullableString(character.element),
                            "rarity" to nullableNumber(character.rarity),
                            "level" to nullableNumber(character.level),
                            "isSelected" to booleanValue(character.id in selectedIds)
                        )
                    }),
                    "selectedCharacterIds" to arrayValue(selectedIds.map(::numberValue)),
                    "unresolvedSelectedCharacterIds" to arrayValue(unresolvedIds.map(::numberValue))
                )
            } else null,
            message = failureMessage ?: when (rosterState) {
                AssistantContextDataState.MISSING -> "The owned character roster is missing."
                AssistantContextDataState.UNAVAILABLE -> "The owned character roster is unavailable."
                else -> null
            }
        )
        return listOf(active, rosterContribution)
    }

    private fun appSource(capturedAt: java.time.Instant) = AssistantContextSource(
        sourceId = "tools.lineup-simulator",
        kind = AssistantContextSourceKind.APP_STATE,
        capturedAt = capturedAt,
        provenance = "Current Lineup Simulator selection and configuration."
    )

    private fun objectValue(vararg fields: Pair<String, StructuredData>) =
        StructuredData.ObjectValue(fields.toMap())
    private fun arrayValue(values: List<StructuredData>) = StructuredData.ArrayValue(values)
    private fun stringValue(value: String) = StructuredData.StringValue(value)
    private fun numberValue(value: Int) = StructuredData.NumberValue(value.toString())
    private fun nullableString(value: String?): StructuredData =
        value?.let(::stringValue) ?: StructuredData.NullValue
    private fun nullableNumber(value: Int?): StructuredData =
        value?.let(::numberValue) ?: StructuredData.NullValue
    private fun booleanValue(value: Boolean) = StructuredData.BooleanValue(value)

    companion object {
        const val FEATURE_ID = "lineup-simulator"
        private const val MAX_TEAM_SIZE = 4
        private val PAYLOAD_STATES = setOf(
            AssistantContextDataState.AVAILABLE,
            AssistantContextDataState.STALE,
            AssistantContextDataState.PARTIAL
        )
    }
}
