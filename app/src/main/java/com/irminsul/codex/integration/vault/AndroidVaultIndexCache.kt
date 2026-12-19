package com.irminsul.codex.integration.vault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import com.irminsul.codex.domain.vault.*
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

/**
 * Encrypted, disposable cache. The selected SAF folder remains the source of truth.
 * Cache corruption, key invalidation, or schema changes are treated as a cache miss.
 */
internal class AndroidVaultIndexCache(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.noBackupFilesDir, "vault-index-cache").apply { mkdirs() }
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun budgetBytes(treeUri: String): Long = preferences.getLong(KEY_BUDGET_BYTES + digest(treeUri), DEFAULT_BUDGET_BYTES)
        .coerceIn(MIN_BUDGET_BYTES, MAX_BUDGET_BYTES)

    suspend fun setBudgetBytes(treeUri: String, value: Long) = withContext(Dispatchers.IO) {
        require(value in MIN_BUDGET_BYTES..MAX_BUDGET_BYTES) { "Derived metadata budget must be between 1 and 64 MiB." }
        check(preferences.edit().putLong(KEY_BUDGET_BYTES + digest(treeUri), value).commit()) {
            "Derived metadata budget could not be saved."
        }
        if (usage(treeUri) > value) clear(treeUri)
    }

    suspend fun read(treeUri: String): VaultCachedIndex? = withContext(Dispatchers.IO) {
        val file = atomicFile(treeUri)
        try {
            val stored = file.openRead().use { it.readBytes() }
            if (stored.size <= IV_BYTES + TAG_BYTES || stored.size > budgetBytes(treeUri) ||
                stored.size > MAX_BUDGET_BYTES) {
                file.delete()
                return@withContext null
            }
            val iv = stored.copyOfRange(0, IV_BYTES)
            val encrypted = stored.copyOfRange(IV_BYTES, stored.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getExistingKey(), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(treeUri.toByteArray(StandardCharsets.UTF_8))
            val json = JSONObject(String(cipher.doFinal(encrypted), StandardCharsets.UTF_8))
            if (json.getInt("version") != CACHE_VERSION || json.getString("treeUri") != treeUri) {
                file.delete()
                return@withContext null
            }
            json.toCachedIndex()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            runCatching { file.delete() }
            null
        }
    }

    suspend fun write(index: VaultCachedIndex) = withContext(Dispatchers.IO) {
        val json = index.toJson().toString().toByteArray(StandardCharsets.UTF_8)
        val budget = budgetBytes(index.vaultTreeUri)
        if (json.size.toLong() + IV_BYTES + TAG_BYTES > budget) {
            clear(index.vaultTreeUri)
            return@withContext
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        cipher.updateAAD(index.vaultTreeUri.toByteArray(StandardCharsets.UTF_8))
        val encrypted = cipher.iv + cipher.doFinal(json)
        val file = atomicFile(index.vaultTreeUri)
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

    suspend fun cachedAt(treeUri: String): Long? = read(treeUri)?.cachedAtMillis

    suspend fun clear(treeUri: String) = withContext(Dispatchers.IO) {
        atomicFile(treeUri).delete()
    }

    suspend fun usage(treeUri: String): Long = withContext(Dispatchers.IO) {
        val base = atomicFile(treeUri).baseFile
        listOf(base, File(base.path + ".bak")).filter { it.isFile }.sumOf { it.length() }
    }

    private fun atomicFile(treeUri: String): AtomicFile {
        return AtomicFile(File(directory, "${digest(treeUri)}.vault-index"))
    }

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun getExistingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw IllegalStateException("Vault cache key is unavailable.")
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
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

    private fun VaultCachedIndex.toJson(): JSONObject = JSONObject()
        .put("version", CACHE_VERSION)
        .put("treeUri", vaultTreeUri)
        .put("cachedAt", cachedAtMillis)
        .put("contentRevisions", JSONObject().apply {
            contentRevisions.forEach { (documentId, revision) -> put(documentId, revision) }
        })
        .put("listing", JSONObject()
            .put("files", JSONArray().apply { listing.files.forEach { put(it.toJson()) } })
            .put("folders", JSONArray().apply { listing.folders.forEach { put(it.toJson()) } })
            .put("attachments", JSONArray().apply { listing.attachments.forEach { put(it.toJson()) } })
        )
        .put("graph", JSONObject()
            .put("nodes", JSONArray().apply { graph.nodes.forEach { put(it.toJson()) } })
            .put("edges", JSONArray().apply { graph.edges.forEach { put(it.toJson()) } })
            .put("indexed", graph.indexedNoteCount)
            .put("skipped", graph.skippedNoteCount)
            .put("unresolved", graph.unresolvedLinkCount)
        )

    private fun JSONObject.toCachedIndex(): VaultCachedIndex {
        val listingJson = getJSONObject("listing")
        val graphJson = getJSONObject("graph")
        val files = listingJson.getJSONArray("files").toObjects { toVaultFile() }
        val folders = listingJson.getJSONArray("folders").toObjects { toVaultFolder() }
        val attachments = listingJson.getJSONArray("attachments").toObjects { toVaultAttachment() }
        val nodes = graphJson.getJSONArray("nodes").toObjects { toVaultFile() }
        val edges = graphJson.getJSONArray("edges").toObjects { toResolvedLink() }
        return VaultCachedIndex(
            vaultTreeUri = getString("treeUri"),
            listing = VaultListing(files, folders, attachments),
            graph = VaultGraphIndex(
                nodes, edges, graphJson.getInt("indexed"),
                graphJson.getInt("skipped"), graphJson.getInt("unresolved")
            ),
            cachedAtMillis = getLong("cachedAt"),
            contentRevisions = getJSONObject("contentRevisions").let { revisions ->
                buildMap {
                    val keys = revisions.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        put(key, revisions.getString(key))
                    }
                }
            }
        )
    }

    private fun VaultFile.toJson() = JSONObject()
        .put("id", documentId).put("name", displayName).put("path", relativePath)
        .put("size", sizeBytes ?: JSONObject.NULL)
        .put("modified", lastModifiedMillis ?: JSONObject.NULL)
        .put("writable", isWritable)

    private fun JSONObject.toVaultFile() = VaultFile(
        getString("id"), getString("name"), getString("path"),
        nullableLong("size"), nullableLong("modified"), optBoolean("writable", false)
    )

    private fun VaultFolder.toJson() = JSONObject()
        .put("path", relativePath).put("name", displayName)

    private fun JSONObject.toVaultFolder() = VaultFolder(getString("path"), getString("name"))

    private fun VaultAttachment.toJson() = JSONObject()
        .put("id", documentId).put("name", displayName).put("path", relativePath)
        .put("size", sizeBytes ?: JSONObject.NULL).put("mime", mimeType).put("uri", contentUri)

    private fun JSONObject.toVaultAttachment() = VaultAttachment(
        getString("id"), getString("name"), getString("path"),
        nullableLong("size"), getString("mime"), getString("uri")
    )

    private fun VaultResolvedLink.toJson() = JSONObject()
        .put("source", source.toJson())
        .put("target", target?.toJson() ?: JSONObject.NULL)
        .put("link", link.toJson())

    private fun JSONObject.toResolvedLink(): VaultResolvedLink = VaultResolvedLink(
        source = getJSONObject("source").toVaultFile(),
        link = getJSONObject("link").toVaultMarkdownLink(),
        target = optJSONObject("target")?.toVaultFile()
    )

    private fun VaultMarkdownLink.toJson() = JSONObject()
        .put("target", target).put("heading", heading ?: JSONObject.NULL)
        .put("label", label ?: JSONObject.NULL).put("embed", isEmbed).put("wiki", isWikiLink)

    private fun JSONObject.toVaultMarkdownLink() = VaultMarkdownLink(
        getString("target"), optNullableString("heading"), optNullableString("label"),
        optBoolean("embed", false), optBoolean("wiki", false)
    )

    private fun JSONObject.nullableLong(key: String): Long? =
        if (isNull(key)) null else optLong(key).takeIf { has(key) }

    private fun JSONObject.optNullableString(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { has(key) }

    private inline fun <T> JSONArray.toObjects(transform: JSONObject.() -> T): List<T> =
        List(length()) { index -> getJSONObject(index).transform() }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "irminsul_vault_index_cache_aes_gcm_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
        const val TAG_BITS = 128
        const val CACHE_VERSION = 2
        const val PREFERENCES_NAME = "vault_derived_cache_settings"
        const val KEY_BUDGET_BYTES = "budget_bytes_"
        const val DEFAULT_BUDGET_BYTES = 16L * 1024 * 1024
        const val MIN_BUDGET_BYTES = 1L * 1024 * 1024
        const val MAX_BUDGET_BYTES = 64L * 1024 * 1024
    }
}
