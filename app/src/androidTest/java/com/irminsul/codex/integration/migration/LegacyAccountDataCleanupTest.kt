package com.irminsul.codex.integration.migration

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.security.KeyStore
import javax.crypto.KeyGenerator
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.irminsul.codex.domain.memory.MemoryCategory
import com.irminsul.codex.domain.memory.MemoryProvenance
import com.irminsul.codex.domain.memory.MemoryRecord
import com.irminsul.codex.domain.memory.MemorySourceType
import com.irminsul.codex.integration.security.MemoryRecordCipher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LegacyAccountDataCleanupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        context.getSharedPreferences("irminsul_migration_flags", Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("irminsul_prefs", Context.MODE_PRIVATE)
            .edit().putString("uid", "123456789").putString("cookie", "legacy-secret").commit()
        context.getSharedPreferences("irminsul_hoyolab_credentials", Context.MODE_PRIVATE)
            .edit().putString("cookie_encrypted", "legacy-ciphertext").commit()
        context.getSharedPreferences("irminsul_assistant_provider_settings", Context.MODE_PRIVATE)
            .edit().putString("model", "preserve-this-model").commit()
        context.getSharedPreferences("irminsul_assistant_provider_credentials", Context.MODE_PRIVATE)
            .edit().putString("provider_api_key:openai-compatible", "preserve-this-ciphertext").commit()

        val database = context.getDatabasePath("irminsul_codex.db")
        database.parentFile?.mkdirs()
        database.writeText("legacy database fixture")

        val memoryDatabase = context.getDatabasePath("irminsul_memory.db")
        memoryDatabase.writeText("new memory database fixture")
        MemoryRecordCipher(context).encryptRecord(
            MemoryRecord(
                id = "cleanup-memory-test",
                category = MemoryCategory.PROFILE,
                content = "Keep this encrypted memory",
                createdAtEpochMillis = 1L,
                updatedAtEpochMillis = 1L,
                provenance = MemoryProvenance(
                    sourceType = MemorySourceType.USER_PROVIDED,
                    capturedAtEpochMillis = 1L
                )
            )
        )

        createCredentialKey("irminsul_hoyolab_cookie_aes_gcm_v1")
        createCredentialKey("irminsul_assistant_api_key_aes_gcm_v1_openai-compatible")
    }

    @After
    fun tearDown() {
        context.deleteDatabase("irminsul_codex.db")
        context.deleteDatabase("irminsul_memory.db")
        listOf(
            "irminsul_prefs",
            "irminsul_hoyolab_credentials",
            "irminsul_assistant_provider_settings",
            "irminsul_assistant_provider_credentials",
            "irminsul_migration_flags"
        ).forEach { name -> context.deleteSharedPreferences(name) }
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        listOf(
            "irminsul_hoyolab_cookie_aes_gcm_v1",
            "irminsul_assistant_api_key_aes_gcm_v1_openai-compatible",
            MemoryRecordCipher.KEY_ALIAS
        ).forEach { alias -> if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias) }
    }

    @Test
    fun removesLegacyAccountDataButPreservesAssistantProviderConfigurationAndCredentials() {
        LegacyAccountDataCleanup(context).runIfNeeded()

        assertFalse(context.getDatabasePath("irminsul_codex.db").exists())
        assertTrue(context.getDatabasePath("irminsul_memory.db").exists())
        assertEquals(
            "new memory database fixture",
            context.getDatabasePath("irminsul_memory.db").readText()
        )
        assertTrue(context.getSharedPreferences("irminsul_prefs", Context.MODE_PRIVATE).all.isEmpty())
        assertTrue(context.getSharedPreferences("irminsul_hoyolab_credentials", Context.MODE_PRIVATE).all.isEmpty())
        assertEquals(
            "preserve-this-model",
            context.getSharedPreferences("irminsul_assistant_provider_settings", Context.MODE_PRIVATE)
                .getString("model", null)
        )
        assertEquals(
            "preserve-this-ciphertext",
            context.getSharedPreferences("irminsul_assistant_provider_credentials", Context.MODE_PRIVATE)
                .getString("provider_api_key:openai-compatible", null)
        )
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        assertFalse(keyStore.containsAlias("irminsul_hoyolab_cookie_aes_gcm_v1"))
        assertTrue(keyStore.containsAlias("irminsul_assistant_api_key_aes_gcm_v1_openai-compatible"))
        assertTrue(keyStore.containsAlias(MemoryRecordCipher.KEY_ALIAS))
    }

    @Test
    fun cleanupIsIdempotent() {
        val cleanup = LegacyAccountDataCleanup(context)
        cleanup.runIfNeeded()
        cleanup.runIfNeeded()
        assertTrue(
            context.getSharedPreferences("irminsul_migration_flags", Context.MODE_PRIVATE)
                .getBoolean("legacy_game_data_removed_v1", false)
        )
    }

    private fun createCredentialKey(alias: String) {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        generator.generateKey()
    }
}
