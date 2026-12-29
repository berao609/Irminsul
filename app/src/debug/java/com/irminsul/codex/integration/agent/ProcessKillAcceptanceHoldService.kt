package com.irminsul.codex.integration.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.Process

/** Debug-only process holder; it writes the checkpoints in the process it holds. */
class ProcessKillAcceptanceHoldService : Service() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Process-kill acceptance", NotificationManager.IMPORTANCE_MIN)
        )
        startForeground(
            NOTIFICATION_ID,
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("Irminsul acceptance test")
                .setContentText("Holding the checkpoint-writing process for explicit termination.")
                .setOngoing(true)
                .build()
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ProcessKillAcceptanceScenario.prepare(applicationContext)
        openFileOutput(PROCESS_ID_MARKER, MODE_PRIVATE).use { output ->
            output.write(Process.myPid().toString().toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val CHANNEL_ID = "process-kill-acceptance"
        const val NOTIFICATION_ID = 132
        const val PROCESS_ID_MARKER = "process-kill-setup.pid"
    }
}
