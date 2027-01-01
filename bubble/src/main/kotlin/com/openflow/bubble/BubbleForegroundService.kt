package com.openflow.bubble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * The armed microphone foreground service. It keeps the bubble alive after the
 * app closes (ARCHITECTURE: Bubble and the microphone) but never opens the mic
 * itself — the mic opens only on a tap on the bubble (P11).
 */
class BubbleForegroundService : Service() {

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, notification())
        BubblePrefs.setArmed(this, true)
        return START_STICKY
    }

    override fun onDestroy() {
        BubblePrefs.setArmed(this, false)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.bubble_service_title), NotificationManager.IMPORTANCE_LOW),
            )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bubble_mic)
            .setContentTitle(getString(R.string.bubble_service_title))
            .setContentText(getString(R.string.bubble_service_text))
            .setOngoing(true)
            .setPriority(Notification.PRIORITY_LOW)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "bubble"
        const val NOTIFICATION_ID = 0xB000
        const val ACTION_START = "com.openflow.bubble.ACTION_ARM"
        const val ACTION_STOP = "com.openflow.bubble.ACTION_DISARM"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, BubbleForegroundService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BubbleForegroundService::class.java))
        }
    }
}
