package com.irminsul.codex.integration.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.security.KeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutomationConnectionStoreTest {
    @Test fun deviceBearerTokenIsEncryptedAtRestAndCanBeCleared() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = AutomationConnectionStore(context)
        store.clear()
        val token = "device-token-that-must-not-be-stored-in-plaintext"
        store.saveBaseUrl("https://automation.example.test")
        store.saveAccessToken(token)

        val preferences = context.getSharedPreferences("irminsul_automation_connection", Context.MODE_PRIVATE)
        val stored = preferences.getString("device_token", null)
        assertNotEquals(token, stored)
        assertEquals(token, store.accessToken())
        assertEquals(token, AutomationConnectionStore(context).accessToken())
        assertEquals("https://automation.example.test", store.baseUrl())

        store.clear()
        assertNull(store.accessToken())
        assertNull(store.baseUrl())
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        assertEquals(false, keyStore.containsAlias("irminsul_automation_device_token_aes_gcm_v1"))
    }
}
