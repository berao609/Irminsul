package com.irminsul.codex.domain.assistant

import com.irminsul.codex.domain.model.StructuredData
import com.irminsul.codex.domain.agent.AgentExecutionRetrySafety
import com.irminsul.codex.domain.agent.AgentExecutionStep
import com.irminsul.codex.domain.agent.AgentExternalEffectIdentity
import com.irminsul.codex.domain.agent.AgentExternalEffectReconciliationResult
import com.irminsul.codex.domain.agent.AgentExternalEffectReconciler
import java.security.MessageDigest
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.util.concurrent.CancellationException

/** Types accepted by the provider-independent action argument contract. */
enum class AssistantToolValueType {
    STRING,
    INTEGER,
    NUMBER,
    BOOLEAN
}

data class AssistantToolParameter(
    val name: String,
    val type: AssistantToolValueType,
    val required: Boolean = true,
    val allowedValues: Set<String> = emptySet(),
    val minimum: String? = null,
    val maximum: String? = null,
    val minLength: Int? = null,
    val maxLength: Int? = null
) {
    init {
        require(name.isNotBlank()) { "Tool parameter name must not be blank." }
        require(allowedValues.isEmpty() || type == AssistantToolValueType.STRING) {
            "Allowed values are supported only for string parameters."
        }
        require(minimum == null || type == AssistantToolValueType.INTEGER || type == AssistantToolValueType.NUMBER) {
            "Minimum is supported only for numeric parameters."
        }
        require(maximum == null || type == AssistantToolValueType.INTEGER || type == AssistantToolValueType.NUMBER) {
            "Maximum is supported only for numeric parameters."
        }
        require(minLength == null || (type == AssistantToolValueType.STRING && minLength >= 0)) {
            "Minimum length is supported only for strings and cannot be negative."
        }
        require(maxLength == null || (type == AssistantToolValueType.STRING && maxLength > 0)) {
            "Maximum length is supported only for strings and must be positive."
        }
        require(minLength == null || maxLength == null || minLength <= maxLength) {
            "Minimum length must not exceed maximum length."
        }
        val minValue = minimum?.toBigDecimalOrNull()
        val maxValue = maximum?.toBigDecimalOrNull()
        require(minimum == null || minValue != null) { "Minimum must be a valid number." }
        require(maximum == null || maxValue != null) { "Maximum must be a valid number." }
        require(minValue == null || maxValue == null || minValue <= maxValue) {
            "Minimum must not exceed maximum."
        }
    }
}

/** Risk determines whether the app must obtain explicit user confirmation. */
enum class AssistantToolRisk {
    REVERSIBLE,
    CONSEQUENTIAL,
    PERSISTENT,
    DESTRUCTIVE;

    val requiresConfirmation: Boolean
        get() = this != REVERSIBLE
}

data class AssistantToolDefinition(
    val id: String,
    val description: String,
    val parameters: List<AssistantToolParameter>,
    val risk: AssistantToolRisk
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_.-]{1,63}"))) { "Invalid assistant tool ID." }
        require(description.isNotBlank()) { "Tool description must not be blank." }
        require(parameters.map { it.name }.distinct().size == parameters.size) {
            "Tool parameter names must be unique."
        }
    }
}

data class AssistantToolCall(
    val callId: String,
    val toolId: String,
    val arguments: StructuredData.ObjectValue
) {
    init {
        require(callId.isNotBlank()) { "Tool call ID must not be blank." }
        require(toolId.isNotBlank()) { "Tool ID must not be blank." }
    }
}

/** Confirmation is bound to the exact call ID and argument object shown to the user. */
sealed interface AssistantToolConfirmation {
    data object NotProvided : AssistantToolConfirmation
    data class Approved(
        val callId: String,
        val arguments: StructuredData.ObjectValue
    ) : AssistantToolConfirmation
    data class Denied(
        val callId: String,
        val arguments: StructuredData.ObjectValue
    ) : AssistantToolConfirmation
}

data class AssistantToolExecutionPolicy(
    val canExecuteActions: Boolean
)

sealed interface AssistantToolStateValidation {
    data object Valid : AssistantToolStateValidation
    data class Invalid(val message: String) : AssistantToolStateValidation
    data class Stale(val message: String) : AssistantToolStateValidation
}

sealed interface AssistantToolExecutionOutcome {
    data class Success(
        val message: String,
        val data: StructuredData.ObjectValue? = null
    ) : AssistantToolExecutionOutcome

    data class Failure(val message: String) : AssistantToolExecutionOutcome
    /** The effect may have reached an external system; never treat this as a safe retry. */
    data class OutcomeUnknown(val message: String) : AssistantToolExecutionOutcome
    data object DurableExecutionUnsupported : AssistantToolExecutionOutcome
}

/**
 * App-owned handler. Implementations must validate current state and call existing
 * application/domain functions; they must not mutate arbitrary internal state.
 */
/** Marker for handlers that only read canonical local state and cannot cause effects. */
interface AssistantReadOnlyToolHandler : AssistantToolHandler

interface AssistantToolHandler {
    fun validateCurrentState(arguments: StructuredData.ObjectValue): AssistantToolStateValidation

    /** Human-readable description of the exact proposed change, shown before confirmation. */
    fun confirmationSummary(arguments: StructuredData.ObjectValue): String? = null

    fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome
}

/**
 * Suspendable app-owned handler for capabilities backed by coroutine repositories.
 * It shares the same schema, authorization, confirmation, and trace boundary as
 * synchronous handlers without blocking the Android main thread.
 */
data class AssistantToolExecutionIdentity(
    val runId: String,
    val stepId: String,
    val callId: String,
    val idempotencyKey: String,
    val resourceIdentitySha256: String? = null,
    val argumentsSha256: String? = null,
    val providerConfigurationFingerprintSha256: String? = null,
    val credentialGenerationReference: String? = null,
    private val mutationBeforeImageRecorder: (suspend (String) -> Unit)? = null
) {
    init {
        require(runId.isNotBlank() && stepId.isNotBlank() && callId.isNotBlank() && idempotencyKey.isNotBlank())
        require(resourceIdentitySha256 == null || resourceIdentitySha256.matches(Regex("[0-9a-f]{64}")))
        require(argumentsSha256 == null || argumentsSha256.matches(Regex("[0-9a-f]{64}")))
        require(providerConfigurationFingerprintSha256 == null ||
            providerConfigurationFingerprintSha256.matches(Regex("[0-9a-f]{64}")))
        require(credentialGenerationReference == null ||
            credentialGenerationReference.matches(Regex("[0-9a-fA-F-]{36}")))
    }

    /** Persist the before-image before a supported local mutation is attempted. */
    suspend fun recordMutationBeforeImage(beforeImageJson: String) {
        require(beforeImageJson.isNotBlank() && beforeImageJson.length <= 64_000)
        val recorder = mutationBeforeImageRecorder
            ?: error("This execution has no durable mutation journal.")
        recorder(beforeImageJson)
    }
}

/** Only handlers with real adapter-level idempotency may implement this contract. */
interface AssistantDurableAsyncToolHandler : AssistantAsyncToolHandler {
    /** Explicit adapter guarantee persisted with each execution checkpoint. Defaults fail closed. */
    val retrySafety: AgentExecutionRetrySafety
        get() = AgentExecutionRetrySafety.NEVER

    /** Stable adapter identity persisted with the original call; required for external reconciliation. */
    val effectAdapterId: String?
        get() = null

    /** Version of the concrete adapter contract; null means it cannot be safely reconciled. */
    val effectAdapterVersion: String?
        get() = null

    /** Canonical, resource-only identity; null keeps reconciliation fail-closed. */
    fun effectResourceIdentity(arguments: StructuredData.ObjectValue): String? = null

    suspend fun executeAsync(arguments: StructuredData.ObjectValue, identity: AssistantToolExecutionIdentity): AssistantToolExecutionOutcome
}


data class AssistantExternalEffectReconciliation(
    val adapterId: String,
    val adapterVersion: String,
    val result: AgentExternalEffectReconciliationResult
)

/** Optional read-only reconciliation surface for adapters that can verify external effects. */
interface AssistantExternalEffectReconciler : AgentExternalEffectReconciler

interface AssistantAsyncToolHandler : AssistantToolHandler {
    suspend fun validateCurrentStateAsync(arguments: StructuredData.ObjectValue): AssistantToolStateValidation =
        validateCurrentState(arguments)

    suspend fun executeAsync(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome

    override fun execute(arguments: StructuredData.ObjectValue): AssistantToolExecutionOutcome =
        AssistantToolExecutionOutcome.Failure("This capability requires asynchronous execution.")
}

data class AssistantToolRegistration(
    val definition: AssistantToolDefinition,
    val handler: AssistantToolHandler
)

class AssistantToolRegistry(registrations: Iterable<AssistantToolRegistration>) {
    private val tools: Map<String, AssistantToolRegistration>

    init {
        val entries = registrations.toList()
        require(entries.map { it.definition.id }.distinct().size == entries.size) {
            "Assistant tool IDs must be unique."
        }
        tools = entries.associateBy { it.definition.id }
    }

    fun find(toolId: String): AssistantToolRegistration? = tools[toolId]
    fun definitions(): List<AssistantToolDefinition> = tools.values.map { it.definition }.sortedBy { it.id }
}

enum class AssistantToolDispatchStatus {
    SUCCESS,
    UNKNOWN_TOOL,
    INVALID_ARGUMENTS,
    PERMISSION_DENIED,
    INVALID_CURRENT_STATE,
    STALE_CURRENT_STATE,
    INVALID_TOOL_CONFIGURATION,
    CONFIRMATION_REQUIRED,
    CONFIRMATION_DENIED,
    CONFIRMATION_MISMATCH,
    EXECUTION_FAILED,
    OUTCOME_UNKNOWN,
    DURABLE_EXECUTION_UNSUPPORTED
}

data class AssistantToolExecutionTrace(
    val callId: String,
    val toolId: String,
    val status: AssistantToolDispatchStatus,
    val completedAt: Instant
)

data class AssistantToolDispatchResult(
    val status: AssistantToolDispatchStatus,
    val message: String,
    val trace: AssistantToolExecutionTrace,
    val output: StructuredData.ObjectValue? = null,
    val confirmationSummary: String? = null
)

/**
 * Central, provider-independent gate for tool execution. It validates declared
 * arguments, action permission, current state, and confirmation before invoking
 * an explicitly registered app-owned handler.
 */
class AssistantToolDispatcher(
    private val registry: AssistantToolRegistry,
    private val clock: Clock = Clock.systemUTC()
) {
    /** Capability grants filter the registry before the normal per-call dispatch gate. */
    constructor(
        capabilityRegistry: AssistantCapabilityRegistry,
        clock: Clock = Clock.systemUTC()
    ) : this(capabilityRegistry.tools(), clock)

    /** Exposes only registered tool metadata; handlers remain private to the dispatcher. */
    fun definitions(): List<AssistantToolDefinition> = registry.definitions()


    fun reconciliationAdapterId(toolName: String): String? {
        val handler = registry.find(toolName)?.handler as? AssistantExternalEffectReconciler ?: return null
        val adapterId = handler.reconciliationAdapterId.takeIf(String::isNotBlank) ?: return null
        val durableHandler = handler as? AssistantDurableAsyncToolHandler ?: return null
        return adapterId.takeIf { durableHandler.effectAdapterId == it && !durableHandler.effectAdapterVersion.isNullOrBlank() }
    }

    suspend fun reconcileExternalEffect(step: AgentExecutionStep): AssistantExternalEffectReconciliation? {
        if (step.retrySafety != AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED ||
            step.effectAdapterId.isNullOrBlank()) return null
        val handler = registry.find(step.toolName)?.handler as? AssistantExternalEffectReconciler ?: return null
        val arguments = try {
            RecoveryArgumentsJson.decodeObject(step.argumentsJson)
        } catch (_: Exception) {
            return null
        }
        if (RecoveryArgumentsJson.encode(arguments) != step.argumentsJson) return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(step.argumentsJson.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val durableHandler = handler as? AssistantDurableAsyncToolHandler ?: return null
        val adapterVersion = durableHandler.effectAdapterVersion?.takeIf(String::isNotBlank) ?: return null
        val currentResourceIdentity = durableHandler.effectResourceIdentity(arguments)
            ?.takeIf { it.isNotBlank() && it.length <= 4_096 } ?: return null
        val currentResourceHash = MessageDigest.getInstance("SHA-256")
            .digest(currentResourceIdentity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        if (currentResourceHash != step.resourceIdentitySha256) return null
        if (durableHandler.effectAdapterId != step.effectAdapterId ||
            handler.reconciliationAdapterId != step.effectAdapterId ||
            step.effectAdapterVersion != adapterVersion) return null
        val identity = AgentExternalEffectIdentity(
            runId = step.runId,
            stepId = step.id,
            callId = step.toolCallId,
            idempotencyKey = step.idempotencyKey,
            toolName = step.toolName,
            argumentsSha256 = digest,
            adapterVersion = adapterVersion,
            resourceIdentitySha256 = step.resourceIdentitySha256 ?: return null,
            providerConfigurationFingerprintSha256 = step.providerConfigurationFingerprintSha256 ?: return null,
            credentialGenerationReference = step.credentialGenerationReference ?: return null
        )
        return AssistantExternalEffectReconciliation(
            handler.reconciliationAdapterId,
            adapterVersion,
            handler.reconcileExternalEffect(identity)
        )
    }

    /** Returns only an explicitly declared durable adapter guarantee; all other tools fail closed. */
    fun retrySafety(toolId: String): AgentExecutionRetrySafety {
        val handler = registry.find(toolId)?.handler as? AssistantDurableAsyncToolHandler
            ?: return AgentExecutionRetrySafety.NEVER
        if (handler.retrySafety == AgentExecutionRetrySafety.NEVER ||
            handler.effectAdapterId.isNullOrBlank() ||
            handler.effectAdapterVersion.isNullOrBlank()
        ) return AgentExecutionRetrySafety.NEVER
        if (handler.retrySafety == AgentExecutionRetrySafety.EXTERNAL_RECONCILIATION_REQUIRED &&
            (handler !is AssistantExternalEffectReconciler ||
                handler.reconciliationAdapterId != handler.effectAdapterId)
        ) return AgentExecutionRetrySafety.NEVER
        return handler.retrySafety
    }

    fun effectAdapterId(toolId: String): String? =
        (registry.find(toolId)?.handler as? AssistantDurableAsyncToolHandler)?.effectAdapterId
            ?.takeIf(String::isNotBlank)

    fun effectAdapterVersion(toolId: String): String? =
        (registry.find(toolId)?.handler as? AssistantDurableAsyncToolHandler)?.effectAdapterVersion
            ?.takeIf(String::isNotBlank)

    fun effectResourceIdentitySha256(toolId: String, arguments: StructuredData.ObjectValue): String? {
        val handler = registry.find(toolId)?.handler as? AssistantDurableAsyncToolHandler ?: return null
        val identity = handler.effectResourceIdentity(arguments)?.takeIf(String::isNotBlank) ?: return null
        if (identity.length > 4_096) return null
        return MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /**
     * Rechecks the persisted guarantee against the currently registered handler.
     * A revoked capability, removed tool, changed adapter contract, or non-local
     * effect is never eligible. The caller must still renew approval and authorize.
     */
    fun isRecoveryEligible(step: AgentExecutionStep): Boolean =
        step.isRecoveryEligible && isRecoveryHandlerCompatible(step)

    /**
     * Revalidates the complete persisted adapter contract before a local replay:
     * retry guarantee, adapter identity/version, canonical arguments, and resource identity.
     */
    fun isRecoveryHandlerCompatible(step: AgentExecutionStep): Boolean {
        if (step.retrySafety != AgentExecutionRetrySafety.LOCAL_IDEMPOTENT) return false
        val currentHandler = registry.find(step.toolName)?.handler as? AssistantDurableAsyncToolHandler
            ?: return false
        if (currentHandler.retrySafety != step.retrySafety ||
            currentHandler.effectAdapterId.isNullOrBlank() ||
            currentHandler.effectAdapterVersion.isNullOrBlank() ||
            currentHandler.effectAdapterId != step.effectAdapterId ||
            currentHandler.effectAdapterVersion != step.effectAdapterVersion
        ) return false
        val arguments = try {
            RecoveryArgumentsJson.decodeObject(step.argumentsJson)
        } catch (_: Exception) {
            return false
        }
        if (RecoveryArgumentsJson.encode(arguments) != step.argumentsJson) return false
        val resourceIdentity = currentHandler.effectResourceIdentity(arguments)?.takeIf {
            it.isNotBlank() && it.length <= 4_096
        }
        val currentResourceHash = resourceIdentity?.let {
            MessageDigest.getInstance("SHA-256")
                .digest(it.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(byte) }
        }
        return currentResourceHash == step.resourceIdentitySha256
    }

    /** Coarse compatibility check retained for callers without a persisted checkpoint. */
    fun isRecoveryHandlerCompatible(toolName: String, retrySafety: AgentExecutionRetrySafety): Boolean {
        val currentHandler = registry.find(toolName)?.handler as? AssistantDurableAsyncToolHandler
            ?: return false
        return retrySafety == AgentExecutionRetrySafety.LOCAL_IDEMPOTENT &&
            currentHandler.retrySafety == retrySafety &&
            !currentHandler.effectAdapterId.isNullOrBlank() &&
            !currentHandler.effectAdapterVersion.isNullOrBlank()
    }

    fun dispatch(
        call: AssistantToolCall,
        policy: AssistantToolExecutionPolicy,
        confirmation: AssistantToolConfirmation = AssistantToolConfirmation.NotProvided
    ): AssistantToolDispatchResult {
        val registration = registry.find(call.toolId)
            ?: return result(call, AssistantToolDispatchStatus.UNKNOWN_TOOL, "The requested tool is not registered.")

        val argumentError = validateArguments(registration.definition, call.arguments)
        if (argumentError != null) {
            return result(call, AssistantToolDispatchStatus.INVALID_ARGUMENTS, argumentError)
        }

        if (!policy.canExecuteActions) {
            return result(call, AssistantToolDispatchStatus.PERMISSION_DENIED, "The app has not granted permission to execute assistant actions.")
        }

        val initialState = registration.handler.validateCurrentState(call.arguments)
        stateFailure(call, initialState)?.let { return it }

        if (registration.definition.risk.requiresConfirmation) {
            when (confirmation) {
                AssistantToolConfirmation.NotProvided -> {
                    val summary = registration.handler.confirmationSummary(call.arguments)
                        ?.takeIf(String::isNotBlank)
                        ?: return result(
                            call,
                            AssistantToolDispatchStatus.INVALID_TOOL_CONFIGURATION,
                            "This tool cannot run because it did not provide a clear confirmation summary."
                        )
                    return result(
                        call,
                        AssistantToolDispatchStatus.CONFIRMATION_REQUIRED,
                        "Review and confirm this action before it can run.",
                        confirmationSummary = summary
                    )
                }
                is AssistantToolConfirmation.Denied -> {
                    if (!confirmation.matches(call)) return confirmationMismatch(call)
                    return result(call, AssistantToolDispatchStatus.CONFIRMATION_DENIED, "The action was not approved.")
                }
                is AssistantToolConfirmation.Approved -> {
                    if (!confirmation.matches(call)) return confirmationMismatch(call)
                }
            }
        }

        // Recheck state after approval. The underlying selection or account may have changed.
        val finalState = registration.handler.validateCurrentState(call.arguments)
        stateFailure(call, finalState)?.let { return it }

        return try {
            when (val outcome = registration.handler.execute(call.arguments)) {
                is AssistantToolExecutionOutcome.Success -> result(
                    call,
                    AssistantToolDispatchStatus.SUCCESS,
                    outcome.message,
                    output = outcome.data
                )
                is AssistantToolExecutionOutcome.Failure -> result(
                    call,
                    AssistantToolDispatchStatus.EXECUTION_FAILED,
                    outcome.message
                )
                is AssistantToolExecutionOutcome.OutcomeUnknown -> result(
                    call,
                    AssistantToolDispatchStatus.OUTCOME_UNKNOWN,
                    outcome.message
                )
                AssistantToolExecutionOutcome.DurableExecutionUnsupported -> result(
                    call,
                    AssistantToolDispatchStatus.DURABLE_EXECUTION_UNSUPPORTED,
                    "This tool's execution adapter does not support durable idempotency."
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            result(
                call,
                AssistantToolDispatchStatus.EXECUTION_FAILED,
                "The action failed unexpectedly."
            )
        }
    }

    /**
     * Coroutine-aware dispatch used by the agent loop. Synchronous handlers retain
     * their existing behavior; repository-backed handlers execute without runBlocking.
     */
    suspend fun dispatchAsync(
        call: AssistantToolCall,
        policy: AssistantToolExecutionPolicy,
        confirmation: AssistantToolConfirmation = AssistantToolConfirmation.NotProvided,
        executionIdentity: AssistantToolExecutionIdentity? = null,
        requireFreshConfirmation: Boolean = false,
        preDispatchGuard: suspend () -> Boolean = { true }
    ): AssistantToolDispatchResult {
        val registration = registry.find(call.toolId)
            ?: return result(call, AssistantToolDispatchStatus.UNKNOWN_TOOL, "The requested tool is not registered.")
        val handler = registration.handler
        if (executionIdentity != null && handler !is AssistantDurableAsyncToolHandler &&
            handler !is AssistantReadOnlyToolHandler
        ) {
            return result(call, AssistantToolDispatchStatus.DURABLE_EXECUTION_UNSUPPORTED,
                "This tool has no durable idempotency adapter and cannot run in a journaled execution.")
        }
        if (handler !is AssistantAsyncToolHandler) return dispatch(call, policy, confirmation)

        val argumentError = validateArguments(registration.definition, call.arguments)
        if (argumentError != null) return result(call, AssistantToolDispatchStatus.INVALID_ARGUMENTS, argumentError)
        if (!policy.canExecuteActions) {
            return result(call, AssistantToolDispatchStatus.PERMISSION_DENIED, "The app has not granted permission to execute assistant actions.")
        }
        val initialState = try {
            handler.validateCurrentStateAsync(call.arguments)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return result(call, AssistantToolDispatchStatus.EXECUTION_FAILED, "The current target could not be verified.")
        }
        stateFailure(call, initialState)?.let { return it }

        if (registration.definition.risk.requiresConfirmation || requireFreshConfirmation) {
            when (confirmation) {
                AssistantToolConfirmation.NotProvided -> {
                    val summary = handler.confirmationSummary(call.arguments)?.takeIf(String::isNotBlank)
                        ?: return result(call, AssistantToolDispatchStatus.INVALID_TOOL_CONFIGURATION,
                            "This tool cannot run because it did not provide a clear confirmation summary.")
                    return result(call, AssistantToolDispatchStatus.CONFIRMATION_REQUIRED,
                        "Review and confirm this action before it can run.", confirmationSummary = summary)
                }
                is AssistantToolConfirmation.Denied -> {
                    if (!confirmation.matches(call)) return confirmationMismatch(call)
                    return result(call, AssistantToolDispatchStatus.CONFIRMATION_DENIED, "The action was not approved.")
                }
                is AssistantToolConfirmation.Approved -> {
                    if (!confirmation.matches(call)) return confirmationMismatch(call)
                }
            }
        }

        val finalState = try {
            handler.validateCurrentStateAsync(call.arguments)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return result(call, AssistantToolDispatchStatus.EXECUTION_FAILED, "The current target could not be verified.")
        }
        stateFailure(call, finalState)?.let { return it }
        // Recovery authorization can change while current-state validation suspends.
        // Evaluate the supplied guard after all validation and immediately before the effect adapter.
        if (!preDispatchGuard()) {
            return result(
                call,
                AssistantToolDispatchStatus.PERMISSION_DENIED,
                "Current execution authorization or capability changed before the effect could be dispatched."
            )
        }
        return try {
            when (val outcome = if (executionIdentity != null) {
                (handler as AssistantDurableAsyncToolHandler).executeAsync(call.arguments, executionIdentity)
            } else handler.executeAsync(call.arguments)) {
                AssistantToolExecutionOutcome.DurableExecutionUnsupported -> result(
                    call, AssistantToolDispatchStatus.DURABLE_EXECUTION_UNSUPPORTED,
                    "This tool's execution adapter does not support durable idempotency."
                )
                is AssistantToolExecutionOutcome.Success -> result(call, AssistantToolDispatchStatus.SUCCESS,
                    outcome.message, output = outcome.data)
                is AssistantToolExecutionOutcome.Failure -> result(call, AssistantToolDispatchStatus.EXECUTION_FAILED,
                    outcome.message)
                is AssistantToolExecutionOutcome.OutcomeUnknown -> result(call, AssistantToolDispatchStatus.OUTCOME_UNKNOWN,
                    outcome.message)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (executionIdentity != null) {
                result(
                    call,
                    AssistantToolDispatchStatus.OUTCOME_UNKNOWN,
                    "The durable adapter failed during execution. Its effect may have committed; verify the target before retrying."
                )
            } else {
                result(call, AssistantToolDispatchStatus.EXECUTION_FAILED, "The action failed unexpectedly.")
            }
        }
    }

    private fun AssistantToolConfirmation.matches(call: AssistantToolCall): Boolean =
        when (this) {
            AssistantToolConfirmation.NotProvided -> false
            is AssistantToolConfirmation.Approved -> callId == call.callId && arguments == call.arguments
            is AssistantToolConfirmation.Denied -> callId == call.callId && arguments == call.arguments
        }

    private fun confirmationMismatch(call: AssistantToolCall) =
        result(
            call,
            AssistantToolDispatchStatus.CONFIRMATION_MISMATCH,
            "The confirmation does not match this exact tool call."
        )

    private fun stateFailure(
        call: AssistantToolCall,
        validation: AssistantToolStateValidation
    ): AssistantToolDispatchResult? = when (validation) {
        AssistantToolStateValidation.Valid -> null
        is AssistantToolStateValidation.Invalid -> result(
            call,
            AssistantToolDispatchStatus.INVALID_CURRENT_STATE,
            validation.message
        )
        is AssistantToolStateValidation.Stale -> result(
            call,
            AssistantToolDispatchStatus.STALE_CURRENT_STATE,
            validation.message
        )
    }

    private fun validateArguments(
        definition: AssistantToolDefinition,
        arguments: StructuredData.ObjectValue
    ): String? {
        val parameters = definition.parameters.associateBy { it.name }
        val unknown = arguments.fields.keys - parameters.keys
        if (unknown.isNotEmpty()) return "Unknown argument(s): ${unknown.sorted().joinToString()}."

        for (parameter in definition.parameters) {
            val value = arguments.fields[parameter.name]
            if (value == null) {
                if (parameter.required) return "Required argument '${parameter.name}' is missing."
                continue
            }
            val typeMatches = when (parameter.type) {
                AssistantToolValueType.STRING -> value is StructuredData.StringValue
                AssistantToolValueType.INTEGER -> (value as? StructuredData.NumberValue)?.value?.toLongOrNull() != null
                AssistantToolValueType.NUMBER -> (value as? StructuredData.NumberValue)?.value?.toBigDecimalOrNull() != null
                AssistantToolValueType.BOOLEAN -> value is StructuredData.BooleanValue
            }
            if (!typeMatches) return "Argument '${parameter.name}' must be ${parameter.type.name.lowercase()}."

            if (value is StructuredData.StringValue) {
                if (parameter.allowedValues.isNotEmpty() && value.value !in parameter.allowedValues) {
                    return "Argument '${parameter.name}' is not an allowed value."
                }
                if (parameter.minLength != null && value.value.length < parameter.minLength) {
                    return "Argument '${parameter.name}' is below its minimum length."
                }
                if (parameter.maxLength != null && value.value.length > parameter.maxLength) {
                    return "Argument '${parameter.name}' exceeds its maximum length."
                }
            }

            if (value is StructuredData.NumberValue) {
                val number = value.value.toBigDecimalOrNull()
                    ?: return "Argument '${parameter.name}' must be numeric."
                if (parameter.type == AssistantToolValueType.INTEGER && value.value.toLongOrNull() == null) {
                    return "Argument '${parameter.name}' must be an integer."
                }
                parameter.minimum?.let {
                    if (number < BigDecimal(it)) return "Argument '${parameter.name}' is below its minimum."
                }
                parameter.maximum?.let {
                    if (number > BigDecimal(it)) return "Argument '${parameter.name}' exceeds its maximum."
                }
            }
        }
        return null
    }

    private fun result(
        call: AssistantToolCall,
        status: AssistantToolDispatchStatus,
        message: String,
        output: StructuredData.ObjectValue? = null,
        confirmationSummary: String? = null
    ) = AssistantToolDispatchResult(
        status = status,
        message = message,
        trace = AssistantToolExecutionTrace(
            callId = call.callId,
            toolId = call.toolId,
            status = status,
            completedAt = clock.instant()
        ),
        output = output,
        confirmationSummary = confirmationSummary
    )
}
