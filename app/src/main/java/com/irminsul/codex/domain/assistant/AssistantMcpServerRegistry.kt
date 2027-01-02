package com.irminsul.codex.domain.assistant


/**
 * A user-configured MCP endpoint. Credentials are referenced by opaque local IDs;
 * secret material must remain in the protected credential store.
 */
data class AssistantMcpServerConfiguration(
    val serverId: String,
    val displayName: String,
    val endpoint: String,
    val enabled: Boolean = false,
    val credentialReference: String? = null
) {
    init {
        require(serverId.matches(ID_PATTERN)) { "Invalid MCP server ID." }
        require(displayName.isNotBlank() && displayName.length <= MAX_DISPLAY_NAME_CHARS) {
            "MCP server display name is invalid."
        }
        require(endpoint == normalizeEndpoint(endpoint)) {
            "MCP endpoint must be stored in its validated canonical form."
        }
        require(credentialReference == null || credentialReference.matches(CREDENTIAL_REFERENCE_PATTERN)) {
            "MCP credential reference is invalid."
        }
    }

    companion object {
        const val MAX_DISPLAY_NAME_CHARS = 120
        private val ID_PATTERN = Regex("[a-z0-9][a-z0-9_-]{0,47}")
        private val CREDENTIAL_REFERENCE_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}")

        fun create(
            serverId: String,
            displayName: String,
            endpoint: String,
            enabled: Boolean = false,
            credentialReference: String? = null
        ) = AssistantMcpServerConfiguration(
            serverId = serverId,
            displayName = displayName.trim(),
            endpoint = normalizeEndpoint(endpoint),
            enabled = enabled,
            credentialReference = credentialReference
        )
    }
}

/**
 * Structural URL policy only. A concrete transport must additionally validate every
 * resolved peer address, revalidate after DNS changes, and reject redirects unless
 * the redirect target independently passes the same policy.
 */
fun normalizeEndpoint(rawEndpoint: String): String {
    require(rawEndpoint.isNotBlank() && rawEndpoint.length <= 2_048) {
        "MCP endpoint is empty or too long."
    }
    require(rawEndpoint.none { it.isWhitespace() || it.isISOControl() || it == '\\' }) {
        "MCP endpoint contains invalid characters."
    }
    require('?' !in rawEndpoint && '#' !in rawEndpoint && '@' !in rawEndpoint.substringAfter("://", "")) {
        "MCP endpoint must not contain credentials, query parameters, or fragments."
    }

    val schemeSeparator = rawEndpoint.indexOf("://")
    require(schemeSeparator > 0) { "MCP endpoint must be an absolute HTTP(S) URL." }
    val scheme = rawEndpoint.substring(0, schemeSeparator).lowercase()
    require(scheme == "https" || scheme == "http") { "MCP endpoint must use HTTPS." }

    val remainder = rawEndpoint.substring(schemeSeparator + 3)
    val authority = remainder.substringBefore('/')
    require(authority.isNotBlank()) { "MCP endpoint must contain a valid host." }
    val path = remainder.substring(authority.length)
    require(!path.split('/').any { it == ".." } && !path.contains("%2e", ignoreCase = true)) {
        "MCP endpoint path must not contain traversal segments."
    }

    val host: String
    val portText: String?
    if (authority.startsWith("[")) {
        val closingBracket = authority.indexOf(']')
        require(closingBracket > 1) { "MCP endpoint must contain a valid host." }
        host = authority.substring(0, closingBracket + 1).lowercase()
        val suffix = authority.substring(closingBracket + 1)
        require(suffix.isEmpty() || suffix.startsWith(":")) { "MCP endpoint authority is invalid." }
        portText = suffix.takeIf { it.isNotEmpty() }?.drop(1)
    } else {
        require(authority.count { it == ':' } <= 1) { "MCP endpoint host is invalid." }
        val split = authority.lastIndexOf(':')
        host = (if (split >= 0) authority.substring(0, split) else authority).lowercase()
        portText = if (split >= 0) authority.substring(split + 1) else null
    }
    require(host.isNotBlank() && (host.matches(Regex("[a-z0-9.-]+")) || (host.startsWith("[") && host.endsWith("]") && host.substring(1, host.length - 1).matches(Regex("[0-9a-f:.]+"))))) {
        "MCP endpoint must contain a valid host."
    }
    if (portText != null) {
        require(portText.isNotBlank() && portText.all(Char::isDigit) && (portText.toIntOrNull()?.let { it in 1..65_535 } == true)) {
            "MCP endpoint port is invalid."
        }
    }
    if (scheme == "http") {
        require(host == "localhost" || host == "127.0.0.1" || host == "[::1]") {
            "Unencrypted MCP connections are allowed only to loopback for local development."
        }
    }
    return "$scheme://$host${portText?.let { ":$it" } ?: ""}$path"
}

interface AssistantMcpServerRepository {
    suspend fun list(): List<AssistantMcpServerConfiguration>
    suspend fun save(configuration: AssistantMcpServerConfiguration)
    suspend fun delete(serverId: String)

    /**
     * Holds the exact enabled server configuration against replacement/removal while an
     * admitted external call is active. Implementations should serialize this with save
     * and delete so a change either blocks admission or waits for the call to finish.
     */
    suspend fun <T> withActiveConfiguration(
        expected: AssistantMcpServerConfiguration,
        action: suspend () -> T
    ): AssistantCapabilityGrantAdmission<T> {
        val active = list().any { it == expected && it.enabled }
        return if (active) {
            AssistantCapabilityGrantAdmission.Admitted(action())
        } else {
            AssistantCapabilityGrantAdmission.Denied
        }
    }
}

enum class AssistantMcpConnectionStatus {
    DISABLED,
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DEGRADED,
    FAILED
}

data class AssistantMcpConnectionSnapshot(
    val serverId: String,
    val status: AssistantMcpConnectionStatus,
    val updatedAtEpochMillis: Long,
    val message: String? = null
) {
    init {
        require(serverId.matches(Regex("[a-z0-9][a-z0-9_-]{0,47}")))
        require(updatedAtEpochMillis >= 0)
        require(message == null || message.length <= 240)
    }
}

/** Runtime seam. No server is usable until an implementation enforces the transport policy. */
interface AssistantMcpServerTransport {
    suspend fun connect(configuration: AssistantMcpServerConfiguration): AssistantMcpConnectionResult
    suspend fun disconnect(serverId: String)
    suspend fun listTools(serverId: String): List<AssistantMcpRemoteTool>
    suspend fun callTool(
        serverId: String,
        toolName: String,
        arguments: com.irminsul.codex.domain.model.StructuredData.ObjectValue
    ): AssistantMcpToolResult
}

sealed interface AssistantMcpConnectionResult {
    data object Connected : AssistantMcpConnectionResult
    data class Failed(val safeMessage: String) : AssistantMcpConnectionResult {
        init {
            require(safeMessage.isNotBlank() && safeMessage.length <= 240)
        }
    }
}
