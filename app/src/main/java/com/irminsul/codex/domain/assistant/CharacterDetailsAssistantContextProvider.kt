package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.AccountSectionMetadata
import com.irminsul.codex.domain.model.CharacterSnapshot
import com.irminsul.codex.domain.model.DataValue
import com.irminsul.codex.domain.model.SectionStatus
import com.irminsul.codex.domain.model.StatValueSnapshot
import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.model.WeaponSnapshot
import java.time.Clock

/**
 * Captures the selected Character Details working state from the normalized local
 * account snapshot. It never reads rendered UI, raw export JSON, or credentials.
 */
class CharacterDetailsAssistantContextProvider(
    private val characters: DataValue<List<CharacterSnapshot>>,
    private val sectionMetadata: AccountSectionMetadata?,
    private val selectedCharacterId: Int?,
    private val clock: Clock = Clock.systemUTC()
) : AssistantContextProvider {

    override fun provide(request: AssistantContextRequest): List<AssistantContextContribution> {
        if (request.activeFeatureId != FEATURE_ID) return emptyList()

        val selected = resolveSelectedCharacter()
        val capturedAt = clock.instant()
        val activeState = AssistantContextContribution(
            section = AssistantContextSection.ACTIVE_WORKING_STATE,
            ownerId = FEATURE_ID,
            source = AssistantContextSource(
                sourceId = "visuals.character-details",
                kind = AssistantContextSourceKind.APP_STATE,
                capturedAt = capturedAt,
                provenance = "Current Visuals > Character Details route and selection."
            ),
            state = AssistantContextDataState.AVAILABLE,
            payload = objectValue(
                "destination" to stringValue(request.activeDestination),
                "selectedCharacterId" to nullableNumber(selected?.character?.id ?: selectedCharacterId),
                "selectedCharacterName" to nullableString(selected?.character?.name)
            )
        )

        return listOf(activeState, selected.toContribution(capturedAt))
    }

    private fun resolveSelectedCharacter(): CharacterResolution {
        val roster = when (val value = characters) {
            is DataValue.Available -> value.value
            is DataValue.Stale -> value.value
            else -> emptyList()
        }
        val character = roster.firstOrNull { it.id == selectedCharacterId }
            ?: roster.firstOrNull()

        val state = when (characters) {
            is DataValue.Available -> when {
                character == null -> AssistantContextDataState.MISSING
                sectionMetadata?.status == SectionStatus.PARTIAL ->
                    AssistantContextDataState.PARTIAL
                else -> AssistantContextDataState.AVAILABLE
            }
            is DataValue.Stale -> if (character == null) {
                AssistantContextDataState.MISSING
            } else {
                AssistantContextDataState.STALE
            }
            DataValue.Missing -> AssistantContextDataState.MISSING
            DataValue.Unavailable -> AssistantContextDataState.UNAVAILABLE
            is DataValue.Failed -> AssistantContextDataState.FAILED
        }

        val retrievedAt = when (val value = characters) {
            is DataValue.Available -> value.retrievedAt
            is DataValue.Stale -> value.lastRetrievedAt
            else -> sectionMetadata?.retrievedAt
        }
        val lastSuccessfulRetrievedAt = sectionMetadata?.lastSuccessfulRetrievalAt ?: retrievedAt
        val failureMessage = (characters as? DataValue.Failed)?.reason

        return CharacterResolution(
            character = character,
            state = state,
            retrievedAt = retrievedAt,
            lastSuccessfulRetrievedAt = lastSuccessfulRetrievedAt,
            failureMessage = failureMessage
        )
    }

    private fun CharacterResolution.toContribution(capturedAt: java.time.Instant) =
        AssistantContextContribution(
            section = AssistantContextSection.CHARACTER_BUILD,
            ownerId = FEATURE_ID,
            source = AssistantContextSource(
                sourceId = "account-snapshot.characters",
                kind = AssistantContextSourceKind.ACCOUNT_SNAPSHOT,
                capturedAt = capturedAt,
                retrievedAt = retrievedAt,
                lastSuccessfulRetrievedAt = lastSuccessfulRetrievedAt,
                provenance = sectionMetadata?.source
                    ?: "Normalized character data from the local HoYoLAB account snapshot."
            ),
            state = state,
            payload = character?.let(::characterPayload),
            message = failureMessage ?: when (state) {
                AssistantContextDataState.MISSING ->
                    "The selected character is not present in the available character snapshot."
                AssistantContextDataState.UNAVAILABLE ->
                    "Character data is unavailable from the account data source."
                else -> null
            }
        )

    private data class CharacterResolution(
        val character: CharacterSnapshot?,
        val state: AssistantContextDataState,
        val retrievedAt: java.time.Instant?,
        val lastSuccessfulRetrievedAt: java.time.Instant?,
        val failureMessage: String?
    )

    private fun characterPayload(character: CharacterSnapshot) = objectValue(
        "id" to numberValue(character.id),
        "name" to nullableString(character.name),
        "element" to nullableString(character.element),
        "rarity" to nullableNumber(character.rarity),
        "level" to nullableNumber(character.level),
        "ascensionLevel" to nullableNumber(character.ascensionLevel),
        "friendshipLevel" to nullableNumber(character.friendshipLevel),
        "activeConstellationCount" to nullableNumber(character.activeConstellationCount),
        "weapon" to weaponValue(character.weapon),
        "artifacts" to artifactValue(character.artifacts),
        "selectedStats" to arrayValue(character.selectedProperties.map(::statPayload)),
        "baseStats" to arrayValue(character.baseProperties.map(::statPayload)),
        "extraStats" to arrayValue(character.extraProperties.map(::statPayload)),
        "elementStats" to arrayValue(character.elementProperties.map(::statPayload)),
        "talents" to arrayValue(character.skills.map { skill ->
            objectValue(
                "id" to numberValue(skill.id),
                "type" to nullableNumber(skill.type),
                "name" to nullableString(skill.name),
                "level" to nullableNumber(skill.level),
                "description" to nullableString(skill.description),
                "isUnlocked" to nullableBoolean(skill.isUnlocked),
                "isEnhanced" to nullableBoolean(skill.isEnhanced),
                "enhancedDescription" to nullableString(skill.enhancedDescription)
            )
        }),
        "constellations" to arrayValue(character.constellations.map { constellation ->
            objectValue(
                "id" to numberValue(constellation.id),
                "name" to nullableString(constellation.name),
                "effect" to nullableString(constellation.effect),
                "isActive" to nullableBoolean(constellation.isActive),
                "position" to nullableNumber(constellation.position),
                "isEnhanced" to nullableBoolean(constellation.isEnhanced),
                "enhancedEffect" to nullableString(constellation.enhancedEffect)
            )
        })
    )

    private fun weaponValue(value: DataValue<WeaponSnapshot>) = when (value) {
        is DataValue.Available -> objectValue(
            "state" to stringValue("AVAILABLE"),
            "value" to weaponPayload(value.value)
        )
        is DataValue.Stale -> objectValue(
            "state" to stringValue("STALE"),
            "value" to weaponPayload(value.value)
        )
        DataValue.Missing -> stateOnly("MISSING")
        DataValue.Unavailable -> stateOnly("UNAVAILABLE")
        is DataValue.Failed -> objectValue(
            "state" to stringValue("FAILED"),
            "message" to stringValue(value.reason)
        )
    }

    private fun weaponPayload(weapon: WeaponSnapshot) = objectValue(
        "id" to numberValue(weapon.id),
        "name" to nullableString(weapon.name),
        "type" to nullableString(weapon.typeName),
        "rarity" to nullableNumber(weapon.rarity),
        "level" to nullableNumber(weapon.level),
        "ascensionLevel" to nullableNumber(weapon.ascensionLevel),
        "refinementLevel" to nullableNumber(weapon.refinementLevel),
        "description" to nullableString(weapon.description),
        "mainStat" to (weapon.mainProperty?.let(::statPayload) ?: StructuredData.NullValue),
        "subStat" to (weapon.subProperty?.let(::statPayload) ?: StructuredData.NullValue)
    )

    private fun artifactValue(value: DataValue<List<com.irminsul.codex.domain.model.ArtifactSnapshot>>) =
        when (value) {
            is DataValue.Available -> objectValue(
                "state" to stringValue("AVAILABLE"),
                "items" to arrayValue(value.value.map(::artifactPayload))
            )
            is DataValue.Stale -> objectValue(
                "state" to stringValue("STALE"),
                "items" to arrayValue(value.value.map(::artifactPayload))
            )
            DataValue.Missing -> stateOnly("MISSING")
            DataValue.Unavailable -> stateOnly("UNAVAILABLE")
            is DataValue.Failed -> objectValue(
                "state" to stringValue("FAILED"),
                "message" to stringValue(value.reason)
            )
        }

    private fun artifactPayload(artifact: com.irminsul.codex.domain.model.ArtifactSnapshot) =
        objectValue(
            "id" to numberValue(artifact.id),
            "name" to nullableString(artifact.name),
            "slot" to nullableString(artifact.slotName),
            "rarity" to nullableNumber(artifact.rarity),
            "level" to nullableNumber(artifact.level),
            "mainStat" to (artifact.mainProperty?.let(::statPayload) ?: StructuredData.NullValue),
            "subStats" to arrayValue(artifact.subProperties.map(::statPayload))
        )

    private fun statPayload(stat: StatValueSnapshot) = objectValue(
        "propertyType" to nullableNumber(stat.propertyType),
        "name" to nullableString(stat.statName),
        "base" to nullableString(stat.base),
        "added" to nullableString(stat.add),
        "final" to nullableString(stat.final),
        "value" to nullableString(stat.value),
        "rolls" to nullableNumber(stat.rolls)
    )

    private fun stateOnly(state: String) = objectValue("state" to stringValue(state))

    private fun objectValue(vararg fields: Pair<String, StructuredData>) =
        StructuredData.ObjectValue(fields.toMap())

    private fun arrayValue(values: List<StructuredData>) = StructuredData.ArrayValue(values)
    private fun stringValue(value: String) = StructuredData.StringValue(value)
    private fun numberValue(value: Int) = StructuredData.NumberValue(value.toString())
    private fun nullableString(value: String?): StructuredData =
        value?.let(::stringValue) ?: StructuredData.NullValue
    private fun nullableNumber(value: Int?): StructuredData =
        value?.let(::numberValue) ?: StructuredData.NullValue
    private fun nullableBoolean(value: Boolean?): StructuredData =
        value?.let { StructuredData.BooleanValue(it) } ?: StructuredData.NullValue

    companion object {
        const val FEATURE_ID = "character-details"
    }
}
