package com.starreacher.app.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.starreacher.app.MainActivity
import com.starreacher.app.R

/**
 * Keeps the process alive while a GPS-tracked run is in progress, so the tracker keeps receiving
 * fixes with the screen off. It only holds the notification: the tracking itself stays in the
 * ViewModel's LocationTracker.
 */
class RunService : Service() {
    companion object {
        private const val CHANNEL = "run_tracking"
        private const val NOTIF_ID = 4401

        fun intent(context: Context): Intent = Intent(context, RunService::class.java)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { stopForeground(true) }
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Run tracking", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Keeps GPS distance tracking alive during a run"
                setShowBadge(false)
                setSound(null, null)
            },
        )
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = runCatching {
            PendingIntent.getActivity(
                this, 31, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.getOrNull()
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rest)
            .setContentTitle("Run tracking")
            .setContentText("Measuring distance with GPS")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        pending?.let { builder.setContentIntent(it) }
        return builder.build()
    }
}
