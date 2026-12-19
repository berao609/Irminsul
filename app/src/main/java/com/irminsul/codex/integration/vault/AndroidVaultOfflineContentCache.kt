package com.irminsul.codex.integration.vault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONObject
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultNote
import com.irminsul.codex.domain.vault.VaultStreamReadResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Explicitly saved, encrypted Markdown copies for offline reading. */
internal class AndroidVaultOfflineContentCache(
    context: Context,
    private val beforeChunkWrite: ((Int, File) -> Unit)? = null
) {
    private val appContext = context.applicationContext
    private val root = File(appContext.noBackupFilesDir, "vault-offline-content").apply { mkdirs() }
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun budgetBytes(treeUri: String): Long = preferences.getLong(KEY_BUDGET_BYTES + sha256(treeUri), DEFAULT_BUDGET_BYTES)
        .coerceIn(MIN_BUDGET_BYTES, MAX_BUDGET_BYTES)

    suspend fun setBudgetBytes(treeUri: String, value: Long) = withContext(Dispatchers.IO) {
        require(value in MIN_BUDGET_BYTES..MAX_BUDGET_BYTES) { "Offline cache budget must be between 1 and 64 MiB." }
        synchronized(LOCK) {
            check(preferences.edit().putLong(KEY_BUDGET_BYTES + sha256(treeUri), value).commit()) {
                "Offline cache budget could not be saved."
            }
            evictToBudget(treeUri, value)
        }
    }

    suspend fun write(treeUri: String, note: VaultNote) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val plaintext = note.content.toByteArray(StandardCharsets.UTF_8)
            val budget = budgetBytes(treeUri)
            require(plaintext.isNotEmpty() && plaintext.size <= budget) {
                "The offline copy exceeds the configured offline-cache budget or is empty."
            }
            require(VaultContentRevision.from(plaintext) == note.revision) {
                "The note revision does not match its content."
            }

            val directory = treeDirectory(treeUri)
            val docHash = sha256(note.file.documentId)
            val manifestFile = manifestFile(treeUri, note.file.documentId)
            val generation = UUID.randomUUID().toString()
            val generationPrefix = "$docHash.$generation."
            val newFiles = mutableListOf<File>()
            var committed = false
            val chunkCount = (plaintext.size + CHUNK_BYTES - 1) / CHUNK_BYTES
            try {
                var encryptedBytes = 0L
                repeat(chunkCount) { index ->
                    val start = index * CHUNK_BYTES
                    val end = minOf(start + CHUNK_BYTES, plaintext.size)
                    val chunkPlaintext = plaintext.copyOfRange(start, end)
                    val encrypted = encrypt(
                        chunkPlaintext,
                        chunkAssociatedData(treeUri, note.file.documentId, generation, index)
                    )
                    val chunkFile = File(directory, "$generationPrefix$index.chunk")
                    beforeChunkWrite?.invoke(index, chunkFile)
                    writeDurably(chunkFile, encrypted)
                    newFiles += chunkFile
                    encryptedBytes += encrypted.size
                }

                val manifest = JSONObject()
                    .put("version", CHUNKED_VERSION)
                    .put("treeUri", treeUri)
                    .put("documentId", note.file.documentId)
                    .put("displayName", note.file.displayName)
                    .put("relativePath", note.file.relativePath)
                    .put("sizeBytes", note.file.sizeBytes ?: JSONObject.NULL)
                    .put("lastModifiedMillis", note.file.lastModifiedMillis ?: JSONObject.NULL)
                    .put("revision", note.revision)
                    .put("plaintextBytes", plaintext.size)
                    .put("chunkCount", chunkCount)
                    .put("generation", generation)
                    .toString().toByteArray(StandardCharsets.UTF_8)
                val encryptedManifest = encrypt(
                    manifest,
                    manifestAssociatedData(treeUri, note.file.documentId)
                )
                encryptedBytes += encryptedManifest.size
                require(encryptedBytes <= budget) {
                    "The encrypted offline copy exceeds the configured cache budget."
                }

                // Reserve space while retaining the previous generation until the new
                // manifest is atomically committed.
                evictToBudget(
                    treeUri,
                    (budget - encryptedBytes).coerceAtLeast(0),
                    excludePrefix = "$docHash."
                )
                val existingBytes = directory.listFiles().orEmpty()
                    .filter { it.isFile && !it.name.startsWith("$docHash.") }
                    .sumOf { it.length() }
                require(existingBytes + encryptedBytes <= budget) {
                    "The configured offline-cache budget cannot fit this copy."
                }

                writeAtomic(manifestFile, encryptedManifest)
                committed = true
                // The manifest is the commit marker. Only now may older generations
                // and a legacy v1 entry for this document be removed.
                directory.listFiles().orEmpty()
                    .filter { it.name.startsWith("$docHash.") && !it.name.startsWith(generationPrefix) && it.name != manifestFile.baseFile.name }
                    .forEach { it.delete() }
                val total = directory.listFiles().orEmpty().filter { it.isFile }.sumOf { it.length() }
                if (total > budget) evictToBudget(treeUri, budget, excludePrefix = "$docHash.")
            } catch (error: Exception) {
                if (!committed) newFiles.forEach { it.delete() }
                throw error
            }
        }
    }

    suspend fun read(treeUri: String, file: VaultFile): VaultNote? = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val atomic = manifestFile(treeUri, file.documentId)
            val stored = try {
                atomic.openRead().use { it.readBytes() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                runCatching { atomic.delete() }
                deleteChunks(treeUri, file.documentId)
                return@synchronized null
            }
            if (stored.size <= IV_BYTES + TAG_BYTES || stored.size > MAX_BUDGET_BYTES.toInt() + IV_BYTES + TAG_BYTES) {
                atomic.delete()
                deleteChunks(treeUri, file.documentId)
                return@synchronized null
            }

            // Keystore failures are not evidence that ciphertext is corrupt.
            val key = getExistingKey()
            val decoded = try {
                decrypt(stored, key, legacyAssociatedData(treeUri, file.documentId))
            } catch (_: Exception) {
                // v2 manifests use a separate AAD domain. Try that before treating
                // the entry as corrupt; v1 entries retain their historical AAD.
                try {
                    decrypt(stored, key, manifestAssociatedData(treeUri, file.documentId))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    runCatching { atomic.delete() }
                    deleteChunks(treeUri, file.documentId)
                    return@synchronized null
                }
            }

            try {
                val json = JSONObject(String(decoded, StandardCharsets.UTF_8))
                val version = json.getInt("version")
                if (json.getString("treeUri") != treeUri ||
                    json.getString("documentId") != file.documentId
                ) {
                    atomic.delete()
                    deleteChunks(treeUri, file.documentId)
                    return@synchronized null
                }
                val content = if (version == LEGACY_VERSION) {
                    // Backward-compatible reader for the original encrypted whole-note JSON.
                    json.getString("content")
                } else if (version == CHUNKED_VERSION) {
                    readChunks(treeUri, file.documentId, json, key)
                } else {
                    atomic.delete()
                    deleteChunks(treeUri, file.documentId)
                    return@synchronized null
                }
                val bytes = content.toByteArray(StandardCharsets.UTF_8)
                val revision = json.getString("revision")
                if (bytes.isEmpty() || bytes.size > MAX_BUDGET_BYTES.toInt() ||
                    VaultContentRevision.from(bytes) != revision
                ) {
                    atomic.delete()
                    return@synchronized null
                }
                atomic.baseFile.setLastModified(System.currentTimeMillis())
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
                deleteChunks(treeUri, file.documentId)
                null
            }
        }
    }

    /**
     * Decrypts and authenticates one chunk at a time. No whole-note plaintext buffer
     * is created for v2 entries; the callback is synchronous to keep the cache lock
     * and generation stable while each chunk is delivered.
     */
    suspend fun stream(
        treeUri: String,
        file: VaultFile,
        maxBytes: Long,
        onChunk: (ByteArray) -> Unit
    ): VaultStreamReadResult? = withContext(Dispatchers.IO) {
        require(maxBytes > 0)
        synchronized(LOCK) {
            val atomic = manifestFile(treeUri, file.documentId)
            if (!atomic.baseFile.isFile && !File(atomic.baseFile.path + ".bak").isFile) {
                return@synchronized null
            }
            val stored = atomic.openRead().use { it.readBytes() }
            require(stored.size > IV_BYTES + TAG_BYTES &&
                stored.size <= MAX_BUDGET_BYTES.toInt() + IV_BYTES + TAG_BYTES) {
                "The encrypted offline manifest has an invalid size."
            }
            val key = getExistingKey()
            val decoded = try {
                decrypt(stored, key, legacyAssociatedData(treeUri, file.documentId))
            } catch (_: Exception) {
                decrypt(stored, key, manifestAssociatedData(treeUri, file.documentId))
            }
            val json = JSONObject(String(decoded, StandardCharsets.UTF_8))
            require(json.getString("treeUri") == treeUri &&
                json.getString("documentId") == file.documentId) {
                "The offline manifest belongs to a different vault or note."
            }
            val revision = json.getString("revision")
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L

            fun deliver(bytes: ByteArray) {
                require(bytes.isNotEmpty() && total + bytes.size <= maxBytes &&
                    total + bytes.size <= MAX_BUDGET_BYTES) {
                    "The offline note exceeds the streaming read budget."
                }
                digest.update(bytes)
                total += bytes.size
                onChunk(bytes)
            }

            when (json.getInt("version")) {
                LEGACY_VERSION -> {
                    val legacy = json.getString("content").toByteArray(StandardCharsets.UTF_8)
                    require(legacy.isNotEmpty() && legacy.size.toLong() <= maxBytes) {
                        "The legacy offline note exceeds the streaming read budget."
                    }
                    var offset = 0
                    while (offset < legacy.size) {
                        val end = minOf(offset + CHUNK_BYTES, legacy.size)
                        deliver(legacy.copyOfRange(offset, end))
                        offset = end
                    }
                }
                CHUNKED_VERSION -> {
                    val generation = json.getString("generation")
                    require(generation.matches(Regex("[0-9a-fA-F-]{36}"))) {
                        "Invalid offline-cache generation."
                    }
                    val count = json.getInt("chunkCount")
                    val expectedBytes = json.getInt("plaintextBytes")
                    require(count in 1..MAX_CHUNK_COUNT &&
                        expectedBytes in 1..MAX_BUDGET_BYTES.toInt() &&
                        expectedBytes.toLong() <= maxBytes) {
                        "The offline manifest exceeds the streaming read budget."
                    }
                    var observedBytes = 0
                    repeat(count) { index ->
                        val chunk = File(treeDirectory(treeUri),
                            "${sha256(file.documentId)}.$generation.$index.chunk")
                        require(chunk.isFile &&
                            chunk.length() in (IV_BYTES + TAG_BYTES + 1).toLong()..
                                (CHUNK_BYTES + IV_BYTES + TAG_BYTES).toLong()) {
                            "An offline-cache chunk is missing or has an invalid size."
                        }
                        val plain = decrypt(
                            chunk.readBytes(),
                            key,
                            chunkAssociatedData(treeUri, file.documentId, generation, index)
                        )
                        require(plain.isNotEmpty() && observedBytes + plain.size <= expectedBytes) {
                            "Offline-cache chunk lengths do not match the manifest."
                        }
                        observedBytes += plain.size
                        deliver(plain)
                    }
                    require(observedBytes == expectedBytes) {
                        "Offline-cache content length does not match the manifest."
                    }
                }
                else -> throw IllegalArgumentException("Unsupported offline-cache format.")
            }
            val actualRevision = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            require(total > 0 && actualRevision == revision) {
                "Offline-cache content failed its revision check."
            }
            atomic.baseFile.setLastModified(System.currentTimeMillis())
            VaultStreamReadResult(total, revision)
        }
    }

    suspend fun has(treeUri: String, file: VaultFile): Boolean =
        withContext(Dispatchers.IO) { manifestFile(treeUri, file.documentId).baseFile.isFile }

    suspend fun remove(treeUri: String, file: VaultFile) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            manifestFile(treeUri, file.documentId).delete()
            deleteChunks(treeUri, file.documentId)
        }
    }

    suspend fun clearTree(treeUri: String) = withContext(Dispatchers.IO) {
        synchronized(LOCK) {
            val directory = treeDirectory(treeUri)
            directory.listFiles().orEmpty().forEach { it.delete() }
            directory.delete()
        }
    }

    suspend fun usage(treeUri: String): Pair<Long, Int> = withContext(Dispatchers.IO) {
        val files = treeDirectory(treeUri).listFiles().orEmpty().filter { it.isFile }
        files.sumOf { it.length() } to files.count { it.name.endsWith(".note") }
    }

    private fun readChunks(treeUri: String, documentId: String, manifest: JSONObject, key: SecretKey): String {
        val generation = manifest.getString("generation")
        require(generation.matches(Regex("[0-9a-fA-F-]{36}"))) { "Invalid offline-cache generation." }
        val count = manifest.getInt("chunkCount")
        val expectedBytes = manifest.getInt("plaintextBytes")
        require(count in 1..MAX_CHUNK_COUNT && expectedBytes in 1..MAX_BUDGET_BYTES.toInt()) {
            "Invalid offline-cache manifest limits."
        }
        val output = java.io.ByteArrayOutputStream(expectedBytes)
        repeat(count) { index ->
            val chunk = File(treeDirectory(treeUri), "${sha256(documentId)}.$generation.$index.chunk")
            require(chunk.isFile && chunk.length() in (IV_BYTES + TAG_BYTES + 1).toLong()..(CHUNK_BYTES + IV_BYTES + TAG_BYTES).toLong()) {
                "An offline-cache chunk is missing or has an invalid size."
            }
            val plain = decrypt(
                chunk.readBytes(),
                key,
                chunkAssociatedData(treeUri, documentId, generation, index)
            )
            require(plain.isNotEmpty() && output.size().toLong() + plain.size <= expectedBytes) {
                "Offline-cache chunk lengths do not match the manifest."
            }
            output.write(plain)
        }
        val bytes = output.toByteArray()
        require(bytes.size == expectedBytes) { "Offline-cache content length does not match the manifest." }
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun deleteChunks(treeUri: String, documentId: String) {
        val prefix = "${sha256(documentId)}."
        treeDirectory(treeUri).listFiles().orEmpty()
            .filter { it.name.startsWith(prefix) && it.name.endsWith(".chunk") }
            .forEach { it.delete() }
    }

    private fun evictToBudget(
        treeUri: String,
        targetBytes: Long,
        excludePrefix: String? = null
    ) {
        val directory = treeDirectory(treeUri)
        val entries = directory.listFiles().orEmpty()
            .filter { it.name.endsWith(".note") }
            .filter { excludePrefix == null || !it.name.startsWith(excludePrefix) }
            .sortedBy { it.lastModified() }
        fun usedBytes(): Long {
            val all = directory.listFiles().orEmpty().filter { it.isFile }
            val total = all.sumOf { it.length() }
            val protected = if (excludePrefix == null) 0L else all
                .filter { it.name.startsWith(excludePrefix) }
                .sumOf { it.length() }
            return total - protected
        }
        for (manifest in entries) {
            if (usedBytes() <= targetBytes) break
            val docHash = manifest.name.removeSuffix(".note")
            AtomicFile(manifest).delete()
            directory.listFiles().orEmpty()
                .filter { it.name.startsWith("$docHash.") }
                .forEach { it.delete() }
            check(!manifest.exists() && !File(manifest.path + ".bak").exists()) {
                "An older offline copy could not be evicted safely."
            }
        }
        // Orphaned chunk files have no committed manifest and are disposable.
        val committed = directory.listFiles().orEmpty().filter { it.name.endsWith(".note") }
            .map { it.name.removeSuffix(".note") }.toSet()
        directory.listFiles().orEmpty().filter { it.name.endsWith(".chunk") }
            // During a replacement write, the new generation is deliberately
            // written before its manifest commit marker. Keep that protected
            // generation even though it is not yet referenced by a manifest.
            .filter { chunk -> excludePrefix == null || !chunk.name.startsWith(excludePrefix) }
            .filter { chunk -> committed.none { chunk.name.startsWith("$it.") } }
            .forEach { it.delete() }
    }

    private fun manifestFile(treeUri: String, documentId: String): AtomicFile =
        AtomicFile(File(treeDirectory(treeUri), "${sha256(documentId)}.note"))

    private fun treeDirectory(treeUri: String): File =
        File(root, sha256(treeUri)).apply { mkdirs() }

    private fun encrypt(plaintext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(aad)
        return cipher.iv + cipher.doFinal(plaintext)
    }

    private fun decrypt(stored: ByteArray, key: SecretKey, aad: ByteArray): ByteArray {
        require(stored.size > IV_BYTES + TAG_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, stored.copyOfRange(0, IV_BYTES)))
        cipher.updateAAD(aad)
        return cipher.doFinal(stored.copyOfRange(IV_BYTES, stored.size))
    }

    private fun writeDurably(file: File, bytes: ByteArray) {
        check(file.createNewFile()) { "An offline-cache chunk already exists." }
        FileOutputStream(file).use { stream ->
            stream.write(bytes)
            stream.flush()
            stream.fd.sync()
        }
    }

    private fun writeAtomic(file: AtomicFile, bytes: ByteArray) {
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            stream.flush()
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun legacyAssociatedData(treeUri: String, documentId: String) =
        "$treeUri\u0000$documentId".toByteArray(StandardCharsets.UTF_8)

    private fun manifestAssociatedData(treeUri: String, documentId: String) =
        "irminsul-offline-manifest-v2\u0000$treeUri\u0000$documentId".toByteArray(StandardCharsets.UTF_8)

    private fun chunkAssociatedData(treeUri: String, documentId: String, generation: String, index: Int) =
        "irminsul-offline-chunk-v2\u0000$treeUri\u0000$documentId\u0000$generation\u0000$index"
            .toByteArray(StandardCharsets.UTF_8)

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
        const val LEGACY_VERSION = 1
        const val CHUNKED_VERSION = 2
        const val CHUNK_BYTES = 256 * 1024
        const val MAX_CHUNK_COUNT = 256
        const val PREFERENCES_NAME = "vault_offline_cache_settings"
        const val KEY_BUDGET_BYTES = "budget_bytes"
        const val DEFAULT_BUDGET_BYTES = 20L * 1024 * 1024
        const val MIN_BUDGET_BYTES = 1L * 1024 * 1024
        const val MAX_BUDGET_BYTES = 64L * 1024 * 1024
        val LOCK = Any()
    }
}
