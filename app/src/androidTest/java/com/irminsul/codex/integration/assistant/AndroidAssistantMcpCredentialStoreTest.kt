package com.irminsul.codex.integration.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.irminsul.codex.domain.assistant.AssistantMcpCredentialStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.security.GeneralSecurityException

@RunWith(AndroidJUnit4::class)
class AndroidAssistantMcpCredentialStoreTest {
    @Test fun credentialsAreEncryptedAndSurviveStoreRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("irminsul_mcp_credentials", Context.MODE_PRIVATE).edit().clear().commit()
        val first: AssistantMcpCredentialStore = AndroidAssistantMcpCredentialStore(context)
        first.save("mcp.research", "secret-bearer-token")
        val raw = context.getSharedPreferences("irminsul_mcp_credentials", Context.MODE_PRIVATE)
            .all.values.single() as String
        assertFalse(raw.contains("secret-bearer-token"))
        val reopened = AndroidAssistantMcpCredentialStore(context)
        assertEquals("secret-bearer-token", reopened.resolve("mcp.research"))
        assertTrue(reopened.hasCredential("mcp.research"))
        reopened.delete("mcp.research")
        assertNull(reopened.resolve("mcp.research"))
    }

    @Test fun ciphertextCannotBeMovedToAnotherCredentialReference() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("irminsul_mcp_credentials", Context.MODE_PRIVATE).edit().clear().commit()
        val store = AndroidAssistantMcpCredentialStore(context)
        store.save("mcp.first", "token-one")
        val prefs = context.getSharedPreferences("irminsul_mcp_credentials", Context.MODE_PRIVATE)
        val firstKey = prefs.all.keys.single()
        val ciphertext = prefs.getString(firstKey, null)!!
        val secondKey = "credential_" + android.util.Base64.encodeToString(
            "mcp.second".toByteArray(), android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING
        )
        prefs.edit().putString(secondKey, ciphertext).commit()
        assertThrows(GeneralSecurityException::class.java) { store.resolve("mcp.second") }
    }
}
