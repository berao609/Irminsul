package com.irminsul.codex.integration.vault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONObject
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

/** Encrypted write-ahead journal for one in-flight Markdown overwrite. */
internal class AndroidVaultWriteRecoveryJournal(context: Context) {
    private val root = File(context.applicationContext.noBackupFilesDir, "vault-write-recovery").apply { mkdirs() }

    suspend fun write(treeUri: String, documentId: String, record: VaultWriteRecoveryRecord) =
        withContext(Dispatchers.IO) {
            synchronized(LOCK) {
                require(record.originalBytes.size <= MAX_NOTE_BYTES && record.replacementBytes.size <= MAX_NOTE_BYTES)
                require(sha256(record.originalBytes) == record.expectedRevision)
                require(sha256(record.replacementBytes) == record.replacementRevision)
                val payload = JSONObject()
                    .put("version", VERSION)
                    .put("expectedRevision", record.expectedRevision)
                    .put("replacementRevision", record.replacementRevision)
                    .put("original", Base64.encodeToString(record.originalBytes, Base64.NO_WRAP))
                    .put("replacement", Base64.encodeToString(record.replacementBytes, Base64.NO_WRAP))
                    .toString().toByteArray(StandardCharsets.UTF_8)
                require(payload.size <= MAX_JOURNAL_BYTES)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                cipher.updateAAD(aad(treeUri, documentId))
                val file = atomicFile(treeUri, documentId)
                val stream = file.startWrite()
                try {
                    stream.write(cipher.iv + cipher.doFinal(payload))
                    stream.flush()
                    file.finishWrite(stream)
                } catch (error: Exception) {
                    file.failWrite(stream)
                    throw error
                }
            }
        }

    suspend fun read(treeUri: String, documentId: String): VaultWriteRecoveryRecord? =
        withContext(Dispatchers.IO) {
            synchronized(LOCK) {
                val file = atomicFile(treeUri, documentId)
                val stored = try {
                    file.openRead().use { it.readBytes() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    return@synchronized null
                }
                if (stored.size <= IV_BYTES + TAG_BYTES || stored.size > MAX_JOURNAL_BYTES + IV_BYTES + TAG_BYTES) {
                    throw IllegalStateException("The encrypted vault write-recovery record is invalid.")
                }
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    getExistingKey(),
                    GCMParameterSpec(TAG_BITS, stored.copyOfRange(0, IV_BYTES))
                )
                cipher.updateAAD(aad(treeUri, documentId))
                val json = JSONObject(String(
                    cipher.doFinal(stored.copyOfRange(IV_BYTES, stored.size)),
                    StandardCharsets.UTF_8
                ))
                check(json.getInt("version") == VERSION)
                val original = Base64.decode(json.getString("original"), Base64.NO_WRAP)
                val replacement = Base64.decode(json.getString("replacement"), Base64.NO_WRAP)
                val record = VaultWriteRecoveryRecord(
                    json.getString("expectedRevision"),
                    json.getString("replacementRevision"),
                    original,
                    replacement
                )
                check(original.size <= MAX_NOTE_BYTES && replacement.size <= MAX_NOTE_BYTES)
                check(sha256(original) == record.expectedRevision)
                check(sha256(replacement) == record.replacementRevision)
                record
            }
        }

    suspend fun clear(treeUri: String, documentId: String) = withContext(Dispatchers.IO) {
        synchronized(LOCK) { atomicFile(treeUri, documentId).delete() }
    }

    suspend fun clearTree(treeUri: String) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val prefix = "${sha256(treeUri)}-"
            root.listFiles().orEmpty().filter { it.name.startsWith(prefix) }.forEach { it.delete() }
        }
    }

    private fun atomicFile(treeUri: String, documentId: String): AtomicFile =
        AtomicFile(File(root, "${sha256(treeUri)}-${sha256(documentId)}.write"))

    private fun aad(treeUri: String, documentId: String) =
        "$treeUri\u0000$documentId".toByteArray(StandardCharsets.UTF_8)

    private fun sha256(value: String): String =
        sha256(value.toByteArray(StandardCharsets.UTF_8))

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun getExistingKey(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return store.getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw IllegalStateException("Vault write-recovery key is unavailable.")
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (store.containsAlias(KEY_ALIAS)) {
            throw IllegalStateException("Vault write-recovery key is invalid. The journal was not replaced.")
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
        const val KEY_ALIAS = "irminsul_vault_write_recovery_aes_gcm_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
        const val TAG_BITS = 128
        const val VERSION = 1
        const val MAX_NOTE_BYTES = 2 * 1024 * 1024
        const val MAX_JOURNAL_BYTES = 5 * 1024 * 1024
        val LOCK = Any()
    }
}

internal data class VaultWriteRecoveryRecord(
    val expectedRevision: String,
    val replacementRevision: String,
    val originalBytes: ByteArray,
    val replacementBytes: ByteArray
)
