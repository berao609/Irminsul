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
