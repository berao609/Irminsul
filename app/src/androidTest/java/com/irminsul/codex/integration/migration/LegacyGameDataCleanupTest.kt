package com.irminsul.codex.integration.migration

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.security.KeyStore
import javax.crypto.KeyGenerator
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LegacyGameDataCleanupTest {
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

        createLegacyCredentialKey()
    }

    @After
    fun tearDown() {
        context.deleteDatabase("irminsul_codex.db")
        listOf(
            "irminsul_prefs",
            "irminsul_hoyolab_credentials",
            "irminsul_assistant_provider_settings",
            "irminsul_assistant_provider_credentials",
            "irminsul_migration_flags"
        ).forEach(context::deleteSharedPreferences)
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias("irminsul_hoyolab_cookie_aes_gcm_v1")) {
            keyStore.deleteEntry("irminsul_hoyolab_cookie_aes_gcm_v1")
        }
    }

    @Test
    fun removesLegacyGameDataButPreservesAssistantProviderConfigurationAndCredentials() {
        LegacyGameDataCleanup(context).runIfNeeded()

        assertFalse(context.getDatabasePath("irminsul_codex.db").exists())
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
                .getString("credential_openai-compatible", null)
        )
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        assertFalse(keyStore.containsAlias("irminsul_hoyolab_cookie_aes_gcm_v1"))
    }

    @Test
    fun cleanupIsIdempotent() {
        val cleanup = LegacyGameDataCleanup(context)
        cleanup.runIfNeeded()
        cleanup.runIfNeeded()
        assertTrue(
            context.getSharedPreferences("irminsul_migration_flags", Context.MODE_PRIVATE)
                .getBoolean("legacy_game_data_removed_v1", false)
        )
    }

    private fun createLegacyCredentialKey() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias("irminsul_hoyolab_cookie_aes_gcm_v1")) {
            keyStore.deleteEntry("irminsul_hoyolab_cookie_aes_gcm_v1")
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                "irminsul_hoyolab_cookie_aes_gcm_v1",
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
