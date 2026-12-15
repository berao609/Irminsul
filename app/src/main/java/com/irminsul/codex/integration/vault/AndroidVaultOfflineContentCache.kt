package com.irminsul.codex.integration.vault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONObject
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultNote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Explicitly saved, encrypted Markdown copies for offline reading. */
internal class AndroidVaultOfflineContentCache(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.noBackupFilesDir, "vault-offline-content").apply { mkdirs() }
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun budgetBytes(): Long = preferences.getLong(KEY_BUDGET_BYTES, DEFAULT_BUDGET_BYTES)
        .coerceIn(MIN_BUDGET_BYTES, MAX_BUDGET_BYTES)

    suspend fun setBudgetBytes(value: Long) = withContext(Dispatchers.IO) {
        require(value in MIN_BUDGET_BYTES..MAX_BUDGET_BYTES) { "Offline cache budget must be between 1 and 512 MiB." }
        synchronized(LOCK) {
            check(preferences.edit().putLong(KEY_BUDGET_BYTES, value).commit()) {
                "Offline cache budget could not be saved."
            }
            evictToBudget(value)
        }
    }

    suspend fun write(treeUri: String, note: VaultNote) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val plaintext = note.content.toByteArray(StandardCharsets.UTF_8)
            val budget = budgetBytes()
            require(plaintext.isNotEmpty() && plaintext.size <= budget) {
                "The offline copy exceeds the configured offline-cache budget or is empty."
            }
            require(VaultContentRevision.from(plaintext) == note.revision) {
                "The note revision does not match its content."
            }
            val file = atomicFile(treeUri, note.file.documentId)
            val directory = file.baseFile.parentFile ?: error("Offline cache directory is unavailable.")
            val used = directory.listFiles().orEmpty()
                .filter { it.name != file.baseFile.name && it.name != file.baseFile.name + ".bak" }
                .sumOf { it.length() }
            val payload = JSONObject()
                .put("version", VERSION)
                .put("treeUri", treeUri)
                .put("documentId", note.file.documentId)
                .put("displayName", note.file.displayName)
                .put("relativePath", note.file.relativePath)
                .put("sizeBytes", note.file.sizeBytes ?: JSONObject.NULL)
                .put("lastModifiedMillis", note.file.lastModifiedMillis ?: JSONObject.NULL)
                .put("revision", note.revision)
                .put("content", note.content)
                .toString().toByteArray(StandardCharsets.UTF_8)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            cipher.updateAAD(associatedData(treeUri, note.file.documentId))
            val encrypted = cipher.iv + cipher.doFinal(payload)
            require(encrypted.size <= budget) { "The encrypted offline copy exceeds the configured cache budget." }
            evictToBudget((budget - encrypted.size).coerceAtLeast(0), excludeName = file.baseFile.name)
            val remaining = directory.listFiles().orEmpty()
                .filter { it.name != file.baseFile.name && it.name != file.baseFile.name + ".bak" }
                .sumOf { it.length() }
            require(remaining + encrypted.size <= budget) {
                "The configured offline-cache budget cannot fit this copy."
            }
            val stream = file.startWrite()
            try {
                stream.write(encrypted)
                stream.flush()
                file.finishWrite(stream)
            } catch (error: Exception) {
                file.failWrite(stream)
                throw error
            }
        }
    }

    suspend fun read(treeUri: String, file: VaultFile): VaultNote? = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val atomic = atomicFile(treeUri, file.documentId)
            val stored = try {
                atomic.openRead().use { it.readBytes() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                runCatching { atomic.delete() }
                return@synchronized null
            }
            if (stored.size <= IV_BYTES + TAG_BYTES || stored.size > MAX_BUDGET_BYTES.toInt() + IV_BYTES + TAG_BYTES) {
                atomic.delete()
                return@synchronized null
            }

            // Key retrieval and cipher initialization stay outside the corruption cleanup
            // handler. Keystore access failure is not evidence that the ciphertext is corrupt.
            val key = getExistingKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(TAG_BITS, stored.copyOfRange(0, IV_BYTES))
            )
            cipher.updateAAD(associatedData(treeUri, file.documentId))
            try {
                val json = JSONObject(String(
                    cipher.doFinal(stored.copyOfRange(IV_BYTES, stored.size)),
                    StandardCharsets.UTF_8
                ))
                if (json.getInt("version") != VERSION ||
                    json.getString("treeUri") != treeUri ||
                    json.getString("documentId") != file.documentId
                ) {
                    atomic.delete()
                    return@synchronized null
                }
                val content = json.getString("content")
                atomic.baseFile.setLastModified(System.currentTimeMillis())
                val bytes = content.toByteArray(StandardCharsets.UTF_8)
                val revision = json.getString("revision")
                if (bytes.isEmpty() || bytes.size > MAX_BUDGET_BYTES.toInt() ||
                    VaultContentRevision.from(bytes) != revision
                ) {
                    atomic.delete()
                    return@synchronized null
                }
                val size = if (json.isNull("sizeBytes")) null else json.getLong("sizeBytes")
                val modified = if (json.isNull("lastModifiedMillis")) null else json.getLong("lastModifiedMillis")
                VaultNote(
                    file = VaultFile(
                        file.documentId, json.getString("displayName"), json.getString("relativePath"),
                        size, modified, false
                    ),
                    content = content,
                    revision = revision
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                runCatching { atomic.delete() }
                null
            }
        }
    }

    suspend fun has(treeUri: String, file: VaultFile): Boolean = withContext(Dispatchers.IO) {
        atomicFile(treeUri, file.documentId).baseFile.isFile
    }

    suspend fun remove(treeUri: String, file: VaultFile) = withContext(Dispatchers.IO) {
        atomicFile(treeUri, file.documentId).delete()
    }

    suspend fun clearTree(treeUri: String) = withContext(Dispatchers.IO) {
        val directory = treeDirectory(treeUri)
        directory.listFiles().orEmpty().forEach { it.delete() }
        directory.delete()
    }

    suspend fun usage(treeUri: String): Pair<Long, Int> = withContext(Dispatchers.IO) {
        val files = treeDirectory(treeUri).listFiles().orEmpty().filter { it.isFile }
        files.sumOf { it.length() } to files.count { it.name.endsWith(".note") }
    }

    private fun evictToBudget(targetBytes: Long, excludeName: String? = null) {
        val directories = root.listFiles().orEmpty().filter { it.isDirectory }
        val entries = directories.flatMap { directory ->
            directory.listFiles().orEmpty().filter { it.name.endsWith(".note") }.map { base ->
                val backup = File(base.path + ".bak")
                Triple(base, base.length() + if (backup.isFile) backup.length() else 0L, base.lastModified())
            }
        }.filter { it.first.name != excludeName }.sortedBy { it.third }
        var used = directories.sumOf { directory ->
            directory.listFiles().orEmpty().filter { it.isFile }.sumOf { it.length() }
        }
        for ((base, bytes, _) in entries) {
            if (used <= targetBytes) break
            AtomicFile(base).delete()
            used -= bytes
        }
    }

    private fun atomicFile(treeUri: String, documentId: String): AtomicFile =
        AtomicFile(File(treeDirectory(treeUri), "${sha256(documentId)}.note"))

    private fun treeDirectory(treeUri: String): File =
        File(root, sha256(treeUri)).apply { mkdirs() }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun associatedData(treeUri: String, documentId: String) =
        "$treeUri\u0000$documentId".toByteArray(StandardCharsets.UTF_8)

    private fun getExistingKey(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return store.getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw IllegalStateException("Offline vault encryption key is unavailable.")
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (store.containsAlias(KEY_ALIAS)) {
            throw IllegalStateException("Offline vault encryption key is invalid. Existing offline copies were not replaced.")
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "irminsul_vault_offline_content_aes_gcm_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
        const val TAG_BITS = 128
        const val VERSION = 1
        const val PREFERENCES_NAME = "vault_offline_cache_settings"
        const val KEY_BUDGET_BYTES = "budget_bytes"
        const val DEFAULT_BUDGET_BYTES = 20L * 1024 * 1024
        const val MIN_BUDGET_BYTES = 1L * 1024 * 1024
        const val MAX_BUDGET_BYTES = 512L * 1024 * 1024
        val LOCK = Any()
    }
}
