package com.irminsul.codex.domain.assistant

/** Creates a provider transport without exposing integration-layer implementations to presentation. */
fun interface AssistantTransportFactory {
    fun create(
        descriptor: AssistantProviderDescriptor,
        settingsRepository: AssistantProviderSettingsRepository,
        credentialRepository: AssistantProviderCredentialRepository,
        authorizer: AssistantExecutionAuthorizer
    ): AssistantTransport
}
