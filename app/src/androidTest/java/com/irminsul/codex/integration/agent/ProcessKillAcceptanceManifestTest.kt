package com.irminsul.codex.integration.agent

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Guards the merged Debug manifest contract used by the external ADB driver. */
@RunWith(AndroidJUnit4::class)
class ProcessKillAcceptanceManifestTest {
    @Suppress("DEPRECATION")
    @Test
    fun processHolderServiceIsRegisteredAndPermissionGated() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val component = ComponentName(
            context,
            ProcessKillAcceptanceHoldService::class.java
        )
        val service = context.packageManager.getServiceInfo(component, 0)

        assertTrue("The debug-only process holder must be enabled.", service.enabled)
        assertTrue("ADB must be able to resolve the process holder service.", service.exported)
        assertEquals(
            "External invocation must remain permission-gated.",
            android.Manifest.permission.DUMP,
            service.permission
        )
    }
}
