package com.irminsul.codex.integration.assistant

import android.content.Context
import com.irminsul.codex.domain.assistant.AssistantCapabilityGrant
import com.irminsul.codex.domain.assistant.AssistantCapabilityGrantRepository
import com.irminsul.codex.domain.assistant.AssistantCapabilityPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Stores only non-secret capability permission metadata. Invalid or unknown values
 * are ignored on load, which disables the affected capability rather than widening it.
 */
class SharedPreferencesAssistantCapabilityGrantRepository(
    context: Context
) : AssistantCapabilityGrantRepository {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    override suspend fun loadAll(): List<AssistantCapabilityGrant> = withContext(Dispatchers.IO) {
        val ids = preferences.all.keys
            .filter { it.startsWith(KEY_PREFIX) && it.endsWith(VERSION_SUFFIX) }
            .map { it.removePrefix(KEY_PREFIX).removeSuffix(VERSION_SUFFIX) }
            .distinct()
        ids.mapNotNull { id ->
            val version = preferences.getString(versionKey(id), null) ?: return@mapNotNull null
            val rawPermissions = preferences.getStringSet(permissionsKey(id), null)
                ?.toSet() ?: return@mapNotNull null
            val permissions = rawPermissions.mapNotNull { raw ->
                AssistantCapabilityPermission.entries.firstOrNull { it.name == raw }
            }.toSet()
            if (permissions.size != rawPermissions.size || permissions.isEmpty()) {
                return@mapNotNull null
            }
            runCatching {
                AssistantCapabilityGrant(id, version, permissions)
            }.getOrNull()
        }.sortedBy { it.capabilityId }
    }

    override suspend fun save(grant: AssistantCapabilityGrant) {
        require(grant.capabilityId.matches(Regex("[a-z][a-z0-9_.-]{1,127}"))) {
            "Invalid capability ID."
        }
        require(grant.manifestVersion.matches(Regex("[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}"))) {
            "Invalid capability version."
        }
        lockFor(grant.capabilityId).withLock {
            withContext(Dispatchers.IO) {
                check(preferences.edit()
                    .putString(versionKey(grant.capabilityId), grant.manifestVersion)
                    .putStringSet(permissionsKey(grant.capabilityId), grant.permissions.map { it.name }.toSet())
                    .commit()) { "Could not save capability permissions." }
            }
        }
    }

    override suspend fun revoke(capabilityId: String) {
        require(capabilityId.matches(Regex("[a-z][a-z0-9_.-]{1,127}"))) {
            "Invalid capability ID."
        }
        lockFor(capabilityId).withLock {
            withContext(Dispatchers.IO) {
                check(preferences.edit()
                    .remove(versionKey(capabilityId))
                    .remove(permissionsKey(capabilityId))
                    .commit()) { "Could not revoke capability permissions." }
            }
        }
    }

    override suspend fun <T> withActiveGrant(
        capabilityId: String,
        manifestVersion: String,
        requiredPermissions: Set<AssistantCapabilityPermission>,
        action: suspend () -> T
    ): com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission<T> =
        lockFor(capabilityId).withLock {
            val active = withContext(Dispatchers.IO) {
                loadAll().any {
                    it.capabilityId == capabilityId &&
                        it.manifestVersion == manifestVersion &&
                        it.permissions.containsAll(requiredPermissions)
                }
            }
            if (!active) {
                com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Denied
            } else {
                // An admitted effect may finish; revocation blocks subsequent admissions.
                com.irminsul.codex.domain.assistant.AssistantCapabilityGrantAdmission.Admitted(action())
            }
        }

    private fun lockFor(capabilityId: String): Mutex =
        admissionLocks.getOrPut(capabilityId) { Mutex() }

    private fun versionKey(id: String) = "$KEY_PREFIX$id$VERSION_SUFFIX"
    private fun permissionsKey(id: String) = "$KEY_PREFIX$id$PERMISSIONS_SUFFIX"

    private companion object {
        val admissionLocks = ConcurrentHashMap<String, Mutex>()
        const val PREFERENCES_NAME = "irminsul_capability_grants"
        const val KEY_PREFIX = "grant."
        const val VERSION_SUFFIX = ".version"
        const val PERMISSIONS_SUFFIX = ".permissions"
    }
}
