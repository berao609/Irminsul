package com.irminsul.codex.domain.automation

data class RemoteAutomation(
    val id: String, val name: String, val agentId: String, val prompt: String,
    val intervalMinutes: Int, val enabled: Boolean, val nextRunAtEpochSeconds: Long,
    val updatedAtEpochSeconds: Long
)

data class RemoteAutomationRun(
    val id: String, val automationId: String?, val agentId: String, val prompt: String,
    val triggerType: String, val status: String, val attempt: Int, val maxAttempts: Int,
    val result: String?, val error: String?, val createdAtEpochSeconds: Long,
    val finishedAtEpochSeconds: Long?,
    val approvalSummary: String? = null,
    val approvalDigest: String? = null
)

data class RemoteEventTrigger(
    val id: String, val name: String, val agentId: String, val prompt: String,
    val eventType: String, val matchFields: Map<String, Any?>, val enabled: Boolean,
    val updatedAtEpochSeconds: Long
)

data class RemoteEventSource(
    val id: String, val name: String, val eventTypes: List<String>,
    val createdAtEpochSeconds: Long, val revokedAtEpochSeconds: Long?
)
data class CreatedEventSource(val source: RemoteEventSource, val accessToken: String)

data class AutomationConnection(val baseUrl: String?, val paired: Boolean)

interface AutomationRepository {
    suspend fun connection(): AutomationConnection
    suspend fun pair(baseUrl: String, pairingToken: String)
    suspend fun disconnect()
    suspend fun listEventSources(): List<RemoteEventSource>
    suspend fun createEventSource(name: String, eventTypes: List<String>): CreatedEventSource
    suspend fun revokeEventSource(id: String)
    suspend fun listEventTriggers(): List<RemoteEventTrigger>
    suspend fun createEventTrigger(
        name: String, agentId: String, prompt: String, eventType: String,
        matchFields: Map<String, Any?>, enabled: Boolean
    ): RemoteEventTrigger
    suspend fun updateEventTrigger(item: RemoteEventTrigger): RemoteEventTrigger
    suspend fun deleteEventTrigger(id: String)
    suspend fun listAutomations(): List<RemoteAutomation>
    suspend fun createAutomation(name: String, agentId: String, prompt: String, intervalMinutes: Int, enabled: Boolean): RemoteAutomation
    suspend fun updateAutomation(item: RemoteAutomation): RemoteAutomation
    suspend fun deleteAutomation(id: String)
    suspend fun runAutomation(id: String): RemoteAutomationRun
    suspend fun listRuns(limit: Int = 20): List<RemoteAutomationRun>
    suspend fun cancelRun(id: String): RemoteAutomationRun
    suspend fun decideApproval(id: String, digest: String, approved: Boolean): RemoteAutomationRun
}
