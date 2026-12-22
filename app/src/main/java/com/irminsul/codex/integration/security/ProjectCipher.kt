package com.irminsul.codex.integration.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.irminsul.codex.domain.project.*
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts project and task text and state; relational IDs remain authenticated metadata. */
class ProjectCipher(context: Context) {
    private val appContext = context.applicationContext

    fun encryptProject(project: Project): String = synchronized(LOCK) {
        encrypt(aad("project", project.id, project.createdAtEpochMillis.toString(), project.updatedAtEpochMillis.toString()), JSONObject().apply {
            put("version", VERSION)
            put("name", project.name)
            put("description", project.description ?: JSONObject.NULL)
            put("status", project.status.name)
        }.toString())
    }

    fun decryptProject(row: com.irminsul.codex.data.project.ProjectRecord): Project = synchronized(LOCK) {
        val p = JSONObject(decrypt(aad("project", row.id, row.createdAtEpochMillis.toString(), row.updatedAtEpochMillis.toString()), row.encryptedPayload))
        checkVersion(p)
        Project(row.id, p.getString("name"), p.nullableString("description"),
            enumValueOf<ProjectStatus>(p.getString("status")),
            row.createdAtEpochMillis, row.updatedAtEpochMillis)
    }

    fun encryptTask(task: ProjectTask): String = synchronized(LOCK) {
        encrypt(aad("task", task.id, task.projectId, task.parentTaskId.orEmpty(), task.createdAtEpochMillis.toString(), task.updatedAtEpochMillis.toString(), task.dueAtEpochMillis?.toString().orEmpty()), JSONObject().apply {
            put("version", VERSION)
            put("title", task.title)
            put("description", task.description ?: JSONObject.NULL)
            put("status", task.status.name)
            put("priority", task.priority.name)
            put("completedAtEpochMillis", task.completedAtEpochMillis ?: JSONObject.NULL)
        }.toString())
    }

    fun decryptTask(row: com.irminsul.codex.data.project.ProjectTaskRecord): ProjectTask =
        synchronized(LOCK) {
            val p = JSONObject(decrypt(
                aad("task", row.id, row.projectId, row.parentTaskId.orEmpty(), row.createdAtEpochMillis.toString(), row.updatedAtEpochMillis.toString(), row.dueAtEpochMillis?.toString().orEmpty()), row.encryptedPayload
            ))
            checkVersion(p)
            ProjectTask(row.id, row.projectId, row.parentTaskId, p.getString("title"),
                p.nullableString("description"),
                enumValueOf<ProjectTaskStatus>(p.getString("status")),
                enumValueOf<ProjectTaskPriority>(p.getString("priority")),
                row.dueAtEpochMillis, p.nullableLong("completedAtEpochMillis"),
                row.createdAtEpochMillis, row.updatedAtEpochMillis)
        }

    /** Encrypts a stable undo-request fingerprint without exposing task text or hashes at rest. */
    fun encryptTaskUndoFingerprint(idempotencyKey: String, fingerprint: String): String = synchronized(LOCK) {
        require(idempotencyKey.isNotBlank() && fingerprint.isNotBlank())
        encrypt(aad("task-status-undo", idempotencyKey), fingerprint)
    }

    /** Authenticates and decrypts the fingerprint bound to one undo idempotency key. */
    fun decryptTaskUndoFingerprint(idempotencyKey: String, encryptedFingerprint: String): String = synchronized(LOCK) {
        require(idempotencyKey.isNotBlank())
        decrypt(aad("task-status-undo", idempotencyKey), encryptedFingerprint)
    }

    private fun encrypt(aad: ByteArray, value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(aad)
        return PREFIX + Base64.encodeToString(
            cipher.iv + cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8)), Base64.NO_WRAP
        )
    }

    private fun decrypt(aad: ByteArray, value: String): String {
        if (!value.startsWith(PREFIX)) throw GeneralSecurityException("Unsupported project encryption format.")
        val bytes = try { Base64.decode(value.removePrefix(PREFIX), Base64.NO_WRAP) }
        catch (_: IllegalArgumentException) { throw GeneralSecurityException("Malformed project ciphertext.") }
        if (bytes.size <= IV_BYTES + TAG_BYTES) throw GeneralSecurityException("Incomplete project ciphertext.")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, existingKey(),
            GCMParameterSpec(TAG_BITS, bytes.copyOfRange(0, IV_BYTES)))
        cipher.updateAAD(aad)
        return String(cipher.doFinal(bytes.copyOfRange(IV_BYTES, bytes.size)), StandardCharsets.UTF_8)
    }

    private fun aad(vararg parts: String) =
        (listOf(appContext.packageName) + parts).joinToString("\u0000").toByteArray(StandardCharsets.UTF_8)

    private fun existingKey(): SecretKey =
        keyStore().getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw GeneralSecurityException("Irminsul project encryption key is unavailable.")

    private fun getOrCreateKey(): SecretKey {
        val store = keyStore()
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (store.containsAlias(KEY_ALIAS)) throw GeneralSecurityException("Irminsul project encryption key is invalid.")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build())
        }.generateKey()
    }

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun checkVersion(p: JSONObject) {
        if (p.optInt("version") != VERSION) throw GeneralSecurityException("Unsupported project payload version.")
    }
    private fun JSONObject.nullableString(k: String) = if (isNull(k)) null else getString(k)
    private fun JSONObject.nullableLong(k: String) = if (isNull(k)) null else getLong(k)

    companion object {
        const val KEY_ALIAS = "irminsul_projects_aes_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFIX = "v1:"
        private const val VERSION = 1
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
        private val LOCK = Any()
    }
}
