package com.irminsul.codex.domain.assistant

/** Defines provider identity, transport requirements, and supported agent features. */
enum class AssistantProviderTransportKind {
    OPENAI_COMPATIBLE,
    ANTHROPIC_NATIVE
}

enum class AssistantProviderCapability {
    CHAT,
    TOOL_CALLING
}

data class AssistantProviderDescriptor(
    val id: String,
    val displayName: String,
    val defaultEndpoint: String,
    val transportKind: AssistantProviderTransportKind,
    val capabilities: Set<AssistantProviderCapability>
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9-]{0,47}")))
        require(displayName.isNotBlank())
        require(defaultEndpoint.startsWith("https://"))
    }
}

/** Central provider identities. Model IDs remain user-configurable and are not guessed. */
object AssistantProviderRegistry {
    private val standardCapabilities = setOf(
        AssistantProviderCapability.CHAT,
        AssistantProviderCapability.TOOL_CALLING
    )

    private val providers = listOf(
        AssistantProviderDescriptor(
            id = AssistantProviderConfiguration.PROVIDER_ID,
            displayName = "Custom OpenAI-compatible",
            defaultEndpoint = AssistantProviderConfiguration.DEFAULT_ENDPOINT,
            transportKind = AssistantProviderTransportKind.OPENAI_COMPATIBLE,
            capabilities = standardCapabilities
        ),
        AssistantProviderDescriptor(
            id = "openai",
            displayName = "OpenAI API (ChatGPT models)",
            defaultEndpoint = "https://api.openai.com/v1",
            transportKind = AssistantProviderTransportKind.OPENAI_COMPATIBLE,
            capabilities = standardCapabilities
        ),
        AssistantProviderDescriptor(
            id = "gemini",
            displayName = "Google Gemini API",
            defaultEndpoint = "https://generativelanguage.googleapis.com/v1beta/openai",
            transportKind = AssistantProviderTransportKind.OPENAI_COMPATIBLE,
            capabilities = standardCapabilities
        ),
        AssistantProviderDescriptor(
            id = "deepseek",
            displayName = "DeepSeek",
            defaultEndpoint = "https://api.deepseek.com",
            transportKind = AssistantProviderTransportKind.OPENAI_COMPATIBLE,
            capabilities = standardCapabilities
        ),
        AssistantProviderDescriptor(
            id = "openrouter",
            displayName = "OpenRouter",
            defaultEndpoint = "https://openrouter.ai/api/v1",
            transportKind = AssistantProviderTransportKind.OPENAI_COMPATIBLE,
            capabilities = standardCapabilities
        ),
        AssistantProviderDescriptor(
            id = "claude",
            displayName = "Anthropic Claude API",
            defaultEndpoint = "https://api.anthropic.com/v1",
            transportKind = AssistantProviderTransportKind.ANTHROPIC_NATIVE,
            capabilities = standardCapabilities
        )
    )

    private val providersById = providers.associateBy { it.id }

    fun all(): List<AssistantProviderDescriptor> = providers

    fun get(providerId: String): AssistantProviderDescriptor? = providersById[providerId]

    fun compatibleWith(transportKind: AssistantProviderTransportKind): List<AssistantProviderDescriptor> =
        providers.filter { it.transportKind == transportKind }

    fun supports(providerId: String, capability: AssistantProviderCapability): Boolean =
        get(providerId)?.capabilities?.contains(capability) == true
}
