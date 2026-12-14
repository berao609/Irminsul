package com.irminsul.codex.domain.assistant

/** Protected local storage for opaque MCP bearer-token references. Secrets never enter the server catalogue. */
interface AssistantMcpCredentialStore {
    fun save(reference: String, bearerToken: String)
    fun resolve(reference: String): String?
    fun hasCredential(reference: String): Boolean
    fun delete(reference: String)
}
