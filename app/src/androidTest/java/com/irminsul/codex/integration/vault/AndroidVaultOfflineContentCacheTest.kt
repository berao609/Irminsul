package com.irminsul.codex.integration.vault

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.irminsul.codex.domain.vault.VaultContentRevision
import com.irminsul.codex.domain.vault.VaultFile
import com.irminsul.codex.domain.vault.VaultNote
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import org.json.JSONObject
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AndroidVaultOfflineContentCacheTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var cache: AndroidVaultOfflineContentCache
    private val treeUri = "content://offline-test/tree/vault"
    private val file = VaultFile("document-1", "Private.md", "Notes/Private.md", 28, 1234, true)
    private val content = "# Private note\n\nOffline-safe text."

    @Before
    fun setUp() {
        cache = AndroidVaultOfflineContentCache(context)
    }

    @After
    fun tearDown() = runBlocking {
        cache.setBudgetBytes(treeUri, 20L * 1024 * 1024)
        cache.clearTree(treeUri)
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (store.containsAlias("irminsul_vault_offline_content_aes_gcm_v1")) {
            store.deleteEntry("irminsul_vault_offline_content_aes_gcm_v1")
        }
    }

    @Test
    fun encryptsAndRestoresExactNoteAsReadOnly() = runBlocking {
        val note = note()
        cache.write(treeUri, note)

        val restored = cache.read(treeUri, file)

        assertEquals(content, restored?.content)
        assertEquals(note.revision, restored?.revision)
        assertFalse(restored?.file?.isWritable ?: true)
        assertEquals(true, cache.has(treeUri, file))
        val stored = offlineFile().readBytes().toString(StandardCharsets.ISO_8859_1)
        assertFalse(stored.contains(content))
    }

    @Test
    fun writesIndependentEncryptedChunksAndRestoresMultibyteUtf8() = runBlocking {
        val largeContent = ("雪と星🌌 café — Привет\n").repeat(40_000)
        val bytes = largeContent.toByteArray(StandardCharsets.UTF_8)
        val largeNote = VaultNote(file, largeContent, VaultContentRevision.from(bytes))

        cache.write(treeUri, largeNote)

        val directory = offlineFile().parentFile!!
        val chunks = directory.listFiles().orEmpty().filter { it.name.endsWith(".chunk") }
        assertTrue("Large note should be stored in multiple chunks", chunks.size > 1)
        assertTrue(chunks.all { it.length() <= 256L * 1024 + 28 })
        assertEquals(largeContent, cache.read(treeUri, file)?.content)
        assertEquals(1, cache.usage(treeUri).second)
        assertTrue(cache.usage(treeUri).first >= chunks.sumOf { it.length() })
    }

    @Test
    fun streamsEncryptedChunksWithoutReturningAWholeNote() = runBlocking {
        val largeContent = ("stream 雪🌌 café — data\n").repeat(35_000)
        val bytes = largeContent.toByteArray(StandardCharsets.UTF_8)
        val expectedRevision = VaultContentRevision.from(bytes)
        cache.write(treeUri, VaultNote(file, largeContent, expectedRevision))
        val received = java.io.ByteArrayOutputStream()
        val chunkSizes = mutableListOf<Int>()

        val result = cache.stream(treeUri, file, bytes.size.toLong()) { chunk ->
            chunkSizes += chunk.size
            received.write(chunk)
        }

        assertEquals(bytes.size.toLong(), result?.byteCount)
        assertEquals(expectedRevision, result?.revision)
        assertTrue(chunkSizes.size > 1)
        assertTrue(chunkSizes.all { it in 1..(256 * 1024) })
        assertTrue(bytes.contentEquals(received.toByteArray()))
    }

    @Test
    fun offlineStreamHonorsReadBudgetBeforeDeliveringOversizedEntry() = runBlocking {
        val largeContent = "budget-check-".repeat(40_000)
        val bytes = largeContent.toByteArray(StandardCharsets.UTF_8)
        cache.write(treeUri, VaultNote(file, largeContent, VaultContentRevision.from(bytes)))
        var delivered = 0

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                cache.stream(treeUri, file, bytes.size.toLong() - 1) { delivered += it.size }
            }
        }
        assertEquals(0, delivered)
    }

    @Test
    fun removeAndClearDeleteManifestAndAllChunkFiles() = runBlocking {
        val largeContent = "chunked-content-".repeat(40_000)
        val bytes = largeContent.toByteArray(StandardCharsets.UTF_8)
        cache.write(treeUri, VaultNote(file, largeContent, VaultContentRevision.from(bytes)))
        assertTrue(offlineFile().parentFile!!.listFiles().orEmpty().any { it.name.endsWith(".chunk") })

        cache.remove(treeUri, file)
        assertFalse(offlineFile().exists())
        assertTrue(offlineFile().parentFile!!.listFiles().orEmpty().none { it.name.endsWith(".chunk") })

        cache.write(treeUri, note())
        cache.clearTree(treeUri)
        assertFalse(offlineFile().parentFile!!.exists())
    }

    @Test
    fun replacingAnEntryKeepsOnlyTheCommittedGeneration() = runBlocking {
        val first = "first-generation-".repeat(30_000)
        val firstBytes = first.toByteArray(StandardCharsets.UTF_8)
        cache.write(treeUri, VaultNote(file, first, VaultContentRevision.from(firstBytes)))
        val firstGeneration = offlineFile().parentFile!!.listFiles().orEmpty()
            .filter { it.name.endsWith(".chunk") }.map { it.name }.toSet()

        val second = "second-generation-".repeat(30_000)
        val secondBytes = second.toByteArray(StandardCharsets.UTF_8)
        cache.write(treeUri, VaultNote(file, second, VaultContentRevision.from(secondBytes)))

        val remaining = offlineFile().parentFile!!.listFiles().orEmpty()
            .filter { it.name.endsWith(".chunk") }.map { it.name }.toSet()
        assertTrue(firstGeneration.intersect(remaining).isEmpty())
        assertEquals(second, cache.read(treeUri, file)?.content)
    }

    @Test
    fun interruptedChunkWritePreservesPreviouslyCommittedGeneration() = runBlocking {
        cache.write(treeUri, note())
        val failingCache = AndroidVaultOfflineContentCache(context) { index, _ ->
            if (index == 1) error("simulated chunk write failure")
        }
        val replacement = "new-generation-".repeat(50_000)
        val bytes = replacement.toByteArray(StandardCharsets.UTF_8)
        val replacementNote = VaultNote(file, replacement, VaultContentRevision.from(bytes))

        assertThrows(IllegalStateException::class.java) {
            runBlocking { failingCache.write(treeUri, replacementNote) }
        }

        assertEquals(content, cache.read(treeUri, file)?.content)
        assertEquals(1, cache.usage(treeUri).second)
    }

    @Test
    fun readsLegacyVersionOneEncryptedWholeNoteEntries() = runBlocking {
        cache.write(treeUri, note()) // Creates the Android Keystore key.
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = store.getKey("irminsul_vault_offline_content_aes_gcm_v1", null) as javax.crypto.SecretKey
        val legacyPayload = JSONObject()
            .put("version", 1)
            .put("treeUri", treeUri)
            .put("documentId", file.documentId)
            .put("displayName", file.displayName)
            .put("relativePath", file.relativePath)
            .put("sizeBytes", file.sizeBytes)
            .put("lastModifiedMillis", file.lastModifiedMillis)
            .put("revision", note().revision)
            .put("content", content)
            .toString().toByteArray(StandardCharsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD("$treeUri\u0000${file.documentId}".toByteArray(StandardCharsets.UTF_8))
        offlineFile().writeBytes(cipher.iv + cipher.doFinal(legacyPayload))
        offlineFile().parentFile!!.listFiles().orEmpty()
            .filter { it.name.endsWith(".chunk") }.forEach { it.delete() }

        assertEquals(content, cache.read(treeUri, file)?.content)
        val streamed = java.io.ByteArrayOutputStream()
        val streamResult = cache.stream(treeUri, file, content.toByteArray(StandardCharsets.UTF_8).size.toLong()) {
            streamed.write(it)
        }
        assertEquals(note().revision, streamResult?.revision)
        assertEquals(content, streamed.toString(StandardCharsets.UTF_8.name()))
    }

    @Test
    fun offlineCopyIsScopedToTheSelectedVault() = runBlocking {
        cache.write(treeUri, note())

        assertNull(cache.read("content://another-provider/tree/vault", file))
    }

    @Test
    fun unavailableKeystoreKeyDoesNotDeleteEncryptedOfflineCopy() = runBlocking {
        cache.write(treeUri, note())
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.deleteEntry("irminsul_vault_offline_content_aes_gcm_v1")

        assertThrows(IllegalStateException::class.java) {
            runBlocking { cache.read(treeUri, file) }
        }
        assertEquals(true, cache.has(treeUri, file))
        assertTrue(offlineFile().isFile)
    }

    @Test
    fun modifiedCiphertextIsRejectedAndRemoved() = runBlocking {
        cache.write(treeUri, note())
        val storedFile = offlineFile()
        val bytes = storedFile.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        storedFile.writeBytes(bytes)

        assertNull(cache.read(treeUri, file))
        assertFalse(cache.has(treeUri, file))
    }

    @Test
    fun acceptsOfflineNotesLargerThanTheRetiredTwoMibPerNoteLimit() = runBlocking {
        val largeContent = "x".repeat(2 * 1024 * 1024 + 1)
        val bytes = largeContent.toByteArray(StandardCharsets.UTF_8)
        val largeNote = VaultNote(file, largeContent, VaultContentRevision.from(bytes))

        cache.write(treeUri, largeNote)

        assertEquals(largeContent, cache.read(treeUri, file)?.content)
    }

    @Test
    fun configurableBudgetEvictsLeastRecentlyUsedCopyWithinOnlyThatVault() = runBlocking {
        cache.setBudgetBytes(treeUri, 2L * 1024 * 1024)
        val firstFile = file.copy(documentId = "first", displayName = "First.md")
        val secondFile = file.copy(documentId = "second", displayName = "Second.md")
        val firstContent = "a".repeat(700 * 1024)
        val secondContent = "b".repeat(700 * 1024)
        fun makeNote(target: VaultFile, value: String): VaultNote {
            val bytes = value.toByteArray(StandardCharsets.UTF_8)
            return VaultNote(target, value, VaultContentRevision.from(bytes))
        }

        cache.write(treeUri, makeNote(firstFile, firstContent))
        cache.write(treeUri, makeNote(secondFile, secondContent))
        assertEquals(firstContent, cache.read(treeUri, firstFile)?.content)
        offlineFile(firstFile.documentId).setLastModified(2_000L)
        offlineFile(secondFile.documentId).setLastModified(1_000L)

        cache.setBudgetBytes(treeUri, 1L * 1024 * 1024)

        assertEquals(firstContent, cache.read(treeUri, firstFile)?.content)
        assertNull(cache.read(treeUri, secondFile))
        assertEquals(1, cache.usage(treeUri).second)
    }

    @Test
    fun removingOfflineCopyDoesNotChangeSourceNote() = runBlocking {
        cache.write(treeUri, note())
        cache.remove(treeUri, file)

        assertNull(cache.read(treeUri, file))
        assertEquals(content, note().content)
    }

    private fun note(): VaultNote {
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        return VaultNote(file, content, VaultContentRevision.from(bytes))
    }

    private fun offlineFile(documentId: String = file.documentId): File {
        fun hash(value: String) = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(
            File(context.noBackupFilesDir, "vault-offline-content"),
            "${hash(treeUri)}/${hash(documentId)}.note"
        )
    }
}
