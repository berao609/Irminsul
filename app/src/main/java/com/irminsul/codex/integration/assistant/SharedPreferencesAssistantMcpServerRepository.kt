package com.irminsul.codex.integration.assistant

import android.content.Context
import android.content.SharedPreferences
import com.irminsul.codex.domain.assistant.AssistantMcpServerConfiguration
import com.irminsul.codex.domain.assistant.AssistantMcpServerRepository
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Persists endpoint metadata only. Authentication secrets must be stored separately
 * in the protected credential store and referenced by opaque credentialReference IDs.
 * A corrupt catalogue fails closed instead of silently dropping configured servers.
 */
class SharedPreferencesAssistantMcpServerRepository(
    context: Context,
    private val preferences: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )
) : AssistantMcpServerRepository {
    private val lock = Any()
    private val admissionLock = Mutex()

    override suspend fun list(): List<AssistantMcpServerConfiguration> = synchronized(lock) {
        readAll()
    }

    override suspend fun save(configuration: AssistantMcpServerConfiguration) =
        admissionLock.withLock {
            synchronized(lock) {
                val current = readAll().associateBy { it.serverId }.toMutableMap()
                require(configuration.serverId in current || current.size < MAX_SERVERS) {
                    "The MCP server limit has been reached."
                }
                current[configuration.serverId] = configuration
                persist(current.values.sortedBy { it.serverId })
            }
        }

    override suspend fun delete(serverId: String) = admissionLock.withLock {
        synchronized(lock) {
            require(serverId.matches(SERVER_ID_PATTERN)) { "Invalid MCP server ID." }
            val existing = readAll()
            val current = existing.filterNot { it.serverId == serverId }
            if (current.size != existing.size) persist(current)
        }
    }

    override suspend fun <T> withActiveConfiguration(
        expected: AssistantMcpServerConfiguration,
        action: suspend () -> T
    ): com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission<T> =
        admissionLock.withLock {
            val active = synchronized(lock) {
                expected.enabled && readAll().singleOrNull { it.serverId == expected.serverId } == expected
            }
            if (!active) {
                com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Denied
            } else {
                // Server replacement/removal waits until this admitted call completes.
                com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Admitted(action())
            }
        }

    private fun readAll(): List<AssistantMcpServerConfiguration> {
        val raw = preferences.getString(KEY_SERVERS, null) ?: return emptyList()
        val array = JSONArray(raw)
        require(array.length() <= MAX_SERVERS) { "Stored MCP server catalogue exceeds its limit." }
        val result = buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                add(
                    AssistantMcpServerConfiguration(
                        serverId = item.getString("id"),
                        displayName = item.getString("name"),
                        endpoint = item.getString("endpoint"),
                        enabled = item.getBoolean("enabled"),
                        credentialReference = item.optString("credential_reference")
                            .takeIf { it.isNotEmpty() }
                    )
                )
            }
        }
        require(result.map { it.serverId }.distinct().size == result.size) {
            "Stored MCP server catalogue contains duplicate IDs."
        }
        return result
    }

    private fun persist(configurations: List<AssistantMcpServerConfiguration>) {
        val array = JSONArray()
        configurations.forEach { configuration ->
            array.put(
                JSONObject()
                    .put("id", configuration.serverId)
                    .put("name", configuration.displayName)
                    .put("endpoint", configuration.endpoint)
                    .put("enabled", configuration.enabled)
                    .put("credential_reference", configuration.credentialReference ?: "")
            )
        }
        check(preferences.edit().putString(KEY_SERVERS, array.toString()).commit()) {
            "MCP server configuration could not be saved."
        }
    }

    companion object {
        private const val PREFERENCES_NAME = "irminsul_mcp_servers"
        private const val KEY_SERVERS = "servers_v1"
        private const val MAX_SERVERS = 32
        private val SERVER_ID_PATTERN = Regex("[a-z0-9][a-z0-9_-]{0,47}")
    }
}
