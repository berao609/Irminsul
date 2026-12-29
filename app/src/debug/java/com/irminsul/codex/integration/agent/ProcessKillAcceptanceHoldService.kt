package com.irminsul.codex.integration.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Process

/**
 * Debug-only process holder for the OS process-kill acceptance test.
 *
 * Instrumentation exits between setup and verification phases. Without a live
 * component, Android is free to terminate the app process before the CI driver
 * can explicitly force-stop it, invalidating the process-death evidence.
 */
class ProcessKillAcceptanceHoldService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Process-kill acceptance",
                NotificationManager.IMPORTANCE_MIN
            )
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Irminsul acceptance test")
            .setContentText("Holding the checkpoint-writing process for explicit termination.")
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)

        openFileOutput(PROCESS_ID_MARKER, MODE_PRIVATE).use {
            it.write(Process.myPid().toString().toByteArray(Charsets.UTF_8))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        START_NOT_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val CHANNEL_ID = "process-kill-acceptance"
        const val NOTIFICATION_ID = 132
        const val PROCESS_ID_MARKER = "process-kill-setup.pid"
    }
}
