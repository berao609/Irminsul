package com.irminsul.codex.integration.vault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import com.irminsul.codex.domain.vault.VaultContentRevision
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypted write-ahead journal for one in-flight Markdown overwrite. */
internal class AndroidVaultWriteRecoveryJournal(context: Context) {
    private val root = File(context.applicationContext.noBackupFilesDir, "vault-write-recovery").also { directory ->
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
            throw IllegalStateException("The encrypted vault recovery directory could not be created.")
        }
        if (!directory.isDirectory || !directory.canRead()) {
            throw IllegalStateException("The encrypted vault recovery directory is unavailable.")
        }
    }

    suspend fun write(treeUri: String, documentId: String, record: VaultWriteRecoveryRecord) =
        withContext(Dispatchers.IO) {
            synchronized(LOCK) {
                requireWritableRoot()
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
                val baseFile = recoveryRecordFile(treeUri, documentId)
                val stored = readAtomicFileOrNull(
                    AtomicFile(baseFile),
                    baseFile,
                    "The encrypted vault write-recovery record could not be read."
                ) ?: return@synchronized null
                if (stored.size <= IV_BYTES + TAG_BYTES || stored.size > MAX_JOURNAL_BYTES + IV_BYTES + TAG_BYTES) {
                    throw IllegalStateException("The encrypted vault write-recovery record is invalid.")
                }
                try {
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
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    throw IllegalStateException(
                        "The encrypted vault write-recovery record is invalid or cannot be authenticated.",
                        error
                    )
                }
            }
        }

    suspend fun clear(treeUri: String, documentId: String) = withContext(Dispatchers.IO) {
        synchronized(LOCK) { atomicFile(treeUri, documentId).delete() }
    }

    suspend fun writeOperationReceipt(record: VaultMutationReceipt) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            requireWritableRoot()
            validateOperationReceipt(record)
            val previous = readOperationReceiptLocked(record.idempotencyKey)
            if (previous != null) {
                check(previous.treeUri == record.treeUri &&
                    previous.expectedRevision == record.expectedRevision &&
                    previous.replacementRevision == record.replacementRevision &&
                    previous.resourceIdentitySha256 == record.resourceIdentitySha256
                ) { "The idempotency key is already bound to a different vault mutation." }
                val documentIdentityMatches = previous.documentId == record.documentId ||
                    (previous.documentId == "PENDING" &&
                        previous.state == "CREATING" &&
                        record.documentId != "PENDING" &&
                        record.state in setOf("CREATED", "CONFLICT"))
                check(documentIdentityMatches) {
                    "The provider document identity changed for an existing vault mutation."
                }
                check(isAllowedReceiptTransition(previous, record)) {
                    "The vault mutation receipt cannot move backwards or change a terminal outcome."
                }
                if (previous == record) return@synchronized
            }
            val payload = JSONObject().put("version", VERSION).put("treeUri", record.treeUri)
                .put("documentId", record.documentId).put("expectedRevision", record.expectedRevision)
                .put("replacementRevision", record.replacementRevision).put("state", record.state)
                .put("resourceIdentitySha256", record.resourceIdentitySha256 ?: JSONObject.NULL)
                .put("operationType", record.operationType)
                .put("parentDocumentId", record.parentDocumentId ?: JSONObject.NULL)
                .put("targetName", record.targetName ?: JSONObject.NULL)
                .put("sourceName", record.sourceName ?: JSONObject.NULL)
                .put("resultDocumentId", record.resultDocumentId ?: JSONObject.NULL)
                .toString().toByteArray(StandardCharsets.UTF_8)
            require(payload.size + IV_BYTES + TAG_BYTES <= MAX_RECEIPT_BYTES) {
                "The encrypted vault operation receipt exceeds its storage budget."
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            cipher.updateAAD(operationAad(record.idempotencyKey))
            val file = operationReceiptFile(record.idempotencyKey)
            val stream = file.startWrite()
            try { stream.write(cipher.iv + cipher.doFinal(payload)); stream.flush(); file.finishWrite(stream) }
            catch (error: Exception) { file.failWrite(stream); throw error }
        }
    }

    suspend fun readOperationReceipt(idempotencyKey: String): VaultMutationReceipt? =
        withContext(Dispatchers.IO) {
            synchronized(LOCK) { readOperationReceiptLocked(idempotencyKey) }
        }

    private fun readOperationReceiptLocked(idempotencyKey: String): VaultMutationReceipt? {
        require(idempotencyKey.isNotBlank() && idempotencyKey.length <= MAX_IDEMPOTENCY_KEY_CHARS)
        val baseFile = operationReceiptBaseFile(idempotencyKey)
        val stored = readAtomicFileOrNull(
            AtomicFile(baseFile),
            baseFile,
            "The encrypted vault operation receipt could not be read."
        ) ?: return null
        if (stored.size <= IV_BYTES + TAG_BYTES || stored.size > MAX_RECEIPT_BYTES) {
            throw IllegalStateException("The encrypted vault operation receipt is invalid.")
        }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getExistingKey(), GCMParameterSpec(TAG_BITS, stored.copyOfRange(0, IV_BYTES)))
            cipher.updateAAD(operationAad(idempotencyKey))
            val json = JSONObject(String(cipher.doFinal(stored.copyOfRange(IV_BYTES, stored.size)), StandardCharsets.UTF_8))
            check(json.getInt("version") == VERSION)
            val documentId = json.getString("documentId")
            val operationType = json.optString(
                "operationType",
                if (idempotencyKey.startsWith("vault-create:") || documentId == "PENDING") "CREATE" else "UPDATE"
            )
            return VaultMutationReceipt(
                idempotencyKey, json.getString("treeUri"), documentId,
                json.getString("expectedRevision"), json.getString("replacementRevision"), json.getString("state"),
                json.optString("resourceIdentitySha256").takeIf { it.isNotBlank() && it != "null" },
                operationType,
                json.optString("parentDocumentId").takeIf { it.isNotBlank() && it != "null" },
                json.optString("targetName").takeIf { it.isNotBlank() && it != "null" },
                json.optString("resultDocumentId").takeIf { it.isNotBlank() && it != "null" },
                json.optString("sourceName").takeIf { it.isNotBlank() && it != "null" }
            ).also(::validateOperationReceipt)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw IllegalStateException(
                "The encrypted vault operation receipt is invalid or cannot be authenticated.",
                error
            )
        }
    }

    private fun validateOperationReceipt(record: VaultMutationReceipt) {
        require(record.idempotencyKey.isNotBlank() && record.idempotencyKey.length <= MAX_IDEMPOTENCY_KEY_CHARS)
        require(record.treeUri.isNotBlank() && record.treeUri.length <= MAX_PROVIDER_IDENTITY_CHARS)
        require(record.documentId.isNotBlank() && record.documentId.length <= MAX_PROVIDER_IDENTITY_CHARS)
        require(record.expectedRevision.matches(Regex("[0-9a-f]{64}")))
        require(record.replacementRevision.matches(Regex("[0-9a-f]{64}")))
        require(record.state in setOf(
            "PREPARED", "CREATING", "CREATED", "DISPATCHING", "ACKNOWLEDGED",
            "VERIFIED", "CONFLICT", "OUTCOME_UNKNOWN", "FAILED"
        ))
        require(record.operationType in setOf("UPDATE", "CREATE", "RENAME", "DELETE"))
        require(record.resourceIdentitySha256 == null || record.resourceIdentitySha256.matches(Regex("[0-9a-f]{64}")))
        require(record.parentDocumentId == null || (record.parentDocumentId.isNotBlank() &&
            record.parentDocumentId.length <= MAX_PROVIDER_IDENTITY_CHARS))
        require(record.targetName == null || (record.targetName.isNotBlank() &&
            record.targetName.length <= 100))
        require(record.sourceName == null || (record.sourceName.isNotBlank() &&
            record.sourceName.length <= 100))
        require(record.resultDocumentId == null || (record.resultDocumentId.isNotBlank() &&
            record.resultDocumentId.length <= MAX_PROVIDER_IDENTITY_CHARS))
        when (record.operationType) {
            "RENAME" -> {
                require(record.parentDocumentId != null && record.targetName != null && record.sourceName != null)
                require(
                    record.replacementRevision == VaultContentRevision.from(
                        record.targetName.toByteArray(StandardCharsets.UTF_8)
                    )
                ) { "A rename receipt replacement revision must match the exact target filename." }
                if (record.state in setOf("ACKNOWLEDGED", "VERIFIED")) {
                    require(record.resultDocumentId != null)
                }
            }
            "DELETE" -> {
                require(record.parentDocumentId != null)
                require(record.targetName == null && record.sourceName == null && record.resultDocumentId == null)
                require(
                    record.replacementRevision == sha256(
                        ("delete\u0000" + record.documentId).toByteArray(StandardCharsets.UTF_8)
                    )
                )
            }
            "UPDATE", "CREATE" -> require(
                record.parentDocumentId == null && record.targetName == null &&
                    record.sourceName == null && record.resultDocumentId == null
            )
        }
    }

    private fun isAllowedReceiptTransition(
        previous: VaultMutationReceipt,
        next: VaultMutationReceipt
    ): Boolean {
        if (previous == next) return true
        if (previous.operationType != next.operationType ||
            previous.treeUri != next.treeUri ||
            previous.expectedRevision != next.expectedRevision ||
            previous.replacementRevision != next.replacementRevision ||
            previous.resourceIdentitySha256 != next.resourceIdentitySha256 ||
            previous.parentDocumentId != next.parentDocumentId ||
            previous.targetName != next.targetName ||
            previous.sourceName != next.sourceName ||
            (previous.resultDocumentId != null && previous.resultDocumentId != next.resultDocumentId)
        ) return false
        if (previous.operationType == "RENAME" || previous.operationType == "DELETE") {
            if (previous.documentId != next.documentId) return false
            return when (previous.state) {
                "PREPARED" -> next.state in setOf("DISPATCHING", "FAILED")
                "DISPATCHING" -> next.state in setOf("ACKNOWLEDGED", "CONFLICT", "OUTCOME_UNKNOWN")
                "ACKNOWLEDGED" -> next.state in (
                    if (previous.operationType == "RENAME") {
                        setOf("VERIFIED", "CONFLICT", "OUTCOME_UNKNOWN", "FAILED")
                    } else {
                        setOf("VERIFIED", "CONFLICT", "OUTCOME_UNKNOWN")
                    }
                )
                else -> false
            }
        }
        return when (previous.state) {
            "PREPARED" ->
                (next.state == "CREATING" && previous.documentId == "PENDING") ||
                    (next.state == "VERIFIED" && previous.documentId != "PENDING")
            "CREATING" ->
                next.documentId != "PENDING" &&
                    next.state in setOf("CREATED", "CONFLICT")
            "CREATED" ->
                previous.documentId != "PENDING" &&
                    next.documentId == previous.documentId &&
                    next.state in setOf("VERIFIED", "CONFLICT")
            "VERIFIED", "CONFLICT", "FAILED", "OUTCOME_UNKNOWN" -> false
            else -> false
        }
    }

    private fun operationReceiptBaseFile(idempotencyKey: String): File =
        File(root, "operation-${sha256(idempotencyKey)}.receipt")

    private fun operationReceiptFile(idempotencyKey: String): AtomicFile =
        AtomicFile(operationReceiptBaseFile(idempotencyKey))

    private fun operationAad(idempotencyKey: String) =
        ("vault-operation-receipt\\u0000" + idempotencyKey).toByteArray(StandardCharsets.UTF_8)

    private fun recoveryRecordFile(treeUri: String, documentId: String): File =
        File(root, "${sha256(treeUri)}-${sha256(documentId)}.write")

    private fun atomicFile(treeUri: String, documentId: String): AtomicFile =
        AtomicFile(recoveryRecordFile(treeUri, documentId))

    private fun requireWritableRoot() {
        check(root.isDirectory && root.canWrite()) {
            "The encrypted vault recovery directory is not writable."
        }
    }

    /**
     * AtomicFile may recover a .bak generation during openRead(). A missing base and backup
     * means no committed journal exists. If either committed artifact exists but cannot be
     * opened, propagate failure instead of treating the record as absent.
     */
    private fun readAtomicFileOrNull(file: AtomicFile, baseFile: File, message: String): ByteArray? =
        try {
            file.openRead().use { it.readBytes() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (missing: FileNotFoundException) {
            if (baseFile.exists() || File(baseFile.path + ".bak").exists()) {
                throw IllegalStateException(message, missing)
            }
            null
        } catch (error: Exception) {
            throw IllegalStateException(message, error)
        }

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
        const val MAX_RECEIPT_BYTES = 64 * 1024
        const val MAX_IDEMPOTENCY_KEY_CHARS = 512
        const val MAX_PROVIDER_IDENTITY_CHARS = 8 * 1024
        val LOCK = Any()
    }
}

internal data class VaultWriteRecoveryRecord(
    val expectedRevision: String,
    val replacementRevision: String,
    val originalBytes: ByteArray,
    val replacementBytes: ByteArray
)

/** Encrypted receipt for reconciling one provider-backed mutation without replaying blindly. */
internal data class VaultMutationReceipt(
    val idempotencyKey: String,
    val treeUri: String,
    val documentId: String,
    val expectedRevision: String,
    val replacementRevision: String,
    val state: String,
    val resourceIdentitySha256: String? = null,
    val operationType: String = if (documentId == "PENDING") "CREATE" else "UPDATE",
    val parentDocumentId: String? = null,
    val targetName: String? = null,
    val resultDocumentId: String? = null,
    val sourceName: String? = null
)
