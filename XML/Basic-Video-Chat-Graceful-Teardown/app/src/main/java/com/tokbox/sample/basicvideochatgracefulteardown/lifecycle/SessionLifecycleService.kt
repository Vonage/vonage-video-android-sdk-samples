package com.tokbox.sample.basicvideochatgracefulteardown.lifecycle

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.tokbox.sample.basicvideochatgracefulteardown.CallSessionHolder
import com.tokbox.sample.basicvideochatgracefulteardown.R

/**
 * Hooks [onTaskRemoved], which fires when the user removes the app's task from
 * Recents. Unlike `Activity.onDestroy()`, it is task-scoped rather than
 * Activity-scoped, so it still runs even if the Activity that started the call was
 * already destroyed. Not a guarantee - see the README for the reliability trade-offs.
 */
class SessionLifecycleService : Service() {

    override fun onCreate() {
        super.onCreate()
        LifecycleLogger.log("SessionLifecycleService onCreate pid=${Process.myPid()}")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        LifecycleLogger.log("SessionLifecycleService onStartCommand pid=${Process.myPid()}")
        if (LifecycleSettings.isForegroundServiceEnabled(this)) {
            promoteToForeground()
        }
        // Don't let the system restart this after the process is killed - there would be
        // no session left to clean up.
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val elapsedMs = SystemClock.elapsedRealtime()
        LifecycleLogger.log("onTaskRemoved pid=${Process.myPid()} elapsedRealtime=${elapsedMs}ms")
        CallSessionHolder.disconnectOnce(DisconnectReason.TASK_REMOVED)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        LifecycleLogger.log("SessionLifecycleService onDestroy pid=${Process.myPid()}")
        super.onDestroy()
    }

    private fun promoteToForeground() {
        try {
            createNotificationChannelIfNeeded()
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.lifecycle_notification_title))
                .setContentText(getString(R.string.lifecycle_notification_text))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            LifecycleLogger.log("SessionLifecycleService promoted to foreground")
        } catch (e: Exception) {
            LifecycleLogger.log("SessionLifecycleService could not promote to foreground: ${e.message}")
        }
    }

    private fun createNotificationChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "session_lifecycle_channel"
        private const val CHANNEL_NAME = "Call lifecycle"
        private const val NOTIFICATION_ID = 42
    }
}
