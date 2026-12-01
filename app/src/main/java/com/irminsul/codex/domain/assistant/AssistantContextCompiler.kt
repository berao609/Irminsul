package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import java.time.Clock

/**
 * Deterministically selects the active feature state and only the supporting facts
 * requested for this turn. This class has no provider SDK, Android, or persistence dependency.
 */
class AssistantContextCompiler(
    private val clock: Clock = Clock.systemUTC()
) {
    fun compile(
        request: AssistantContextRequest,
        providers: Iterable<AssistantContextProvider>
    ): AssistantContextEnvelope {
        val contributions = providers.flatMap { it.provide(request) }
        return compileContributions(request, contributions)
    }

    internal fun compileContributions(
        request: AssistantContextRequest,
        contributions: List<AssistantContextContribution>
    ): AssistantContextEnvelope {
        val active = contributions.filter {
            it.section == AssistantContextSection.ACTIVE_WORKING_STATE &&
                it.ownerId == request.activeFeatureId
        }
        require(active.size == 1) {
            "Exactly one active working-state contribution is required for ${request.activeFeatureId}."
        }

        val selected = mutableListOf<AssistantContextSectionPayload>()
        selected += active.single().toPayload().also(::validatePayload)

        request.requestedSections
            .asSequence()
            .filterNot { it == AssistantContextSection.ACTIVE_WORKING_STATE }
            .sortedBy { it.ordinal }
            .forEach { section ->
                val matches = contributions.filter { it.section == section }
                require(matches.size <= 1) {
                    "Multiple providers supplied the requested context section $section."
                }
                val contribution = matches.singleOrNull()
                val payload = contribution?.toPayload() ?: unavailableSection(section)
                validatePayload(payload)
                selected += payload
            }

        return AssistantContextEnvelope(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            generatedAt = clock.instant(),
            activeFeatureId = request.activeFeatureId,
            activeDestination = request.activeDestination,
            sections = selected
        )
    }

    private fun unavailableSection(section: AssistantContextSection) =
        AssistantContextSectionPayload(
            section = section,
            ownerId = "context-compiler",
            source = AssistantContextSource(
                sourceId = "none",
                kind = AssistantContextSourceKind.NONE
            ),
            state = AssistantContextDataState.UNAVAILABLE,
            message = "No context provider supplied this requested section."
        )

    private fun AssistantContextContribution.toPayload() =
        AssistantContextSectionPayload(
            section = section,
            ownerId = ownerId,
            source = source,
            state = state,
            payload = payload,
            assumptions = assumptions,
            message = message
        )

    private fun validatePayload(section: AssistantContextSectionPayload) {
        section.payload?.let { validateObject(it, section.section.name) }
    }

    private fun validateObject(value: StructuredData.ObjectValue, path: String) {
        value.fields.forEach { (key, child) ->
            require(!isSensitiveFieldName(key)) {
                "Sensitive field name is not permitted in assistant context: $path.$key."
            }
            when (child) {
                is StructuredData.ObjectValue -> validateObject(child, "$path.$key")
                is StructuredData.ArrayValue -> child.items.forEachIndexed { index, item ->
                    validateValue(item, "$path.$key[$index]")
                }
                else -> Unit
            }
        }
    }

    private fun validateValue(value: StructuredData, path: String) {
        when (value) {
            is StructuredData.ObjectValue -> validateObject(value, path)
            is StructuredData.ArrayValue -> value.items.forEachIndexed { index, item ->
                validateValue(item, "$path[$index]")
            }
            else -> Unit
        }
    }

    private fun isSensitiveFieldName(fieldName: String): Boolean {
        val normalized = fieldName.lowercase().filter(Char::isLetterOrDigit)
        val blockedFragments = listOf(
            "cookie",
            "password",
            "apikey",
            "authorization",
            "sessionheader",
            "accesstoken",
            "refreshtoken",
            "secret",
            "keystore"
        )
        return blockedFragments.any(normalized::contains)
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}
