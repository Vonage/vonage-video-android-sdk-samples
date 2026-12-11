package com.tokbox.sample.basicvideochatgracefulteardown.cleanup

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
 * The hook this whole sample exists to demonstrate.
 *
 * [onTaskRemoved] fires when the user removes this app's task from Recents,
 * as long as its preconditions hold. It is task-scoped, not Activity-scoped:
 * it does not care how many Activities existed, were recreated, or were
 * already destroyed. That is what makes it a better fit than
 * `Activity.onDestroy()` for "the user left the app" - not a guarantee.
 *
 * In a real SDK this class (and its manifest `<service>` entry) would live
 * inside the library and be merged into the integrator's manifest
 * automatically, so no integrator code is required for the default path.
 * It is declared in this sample's own manifest only because there is no
 * separate SDK module here to merge it from.
 */
class SessionCleanupService : Service() {

    override fun onCreate() {
        super.onCreate()
        CleanupLogger.log("SessionCleanupService onCreate pid=${Process.myPid()}")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CleanupLogger.log("SessionCleanupService onStartCommand pid=${Process.myPid()}")
        if (CleanupSettings.isForegroundServiceEnabled(this)) {
            promoteToForeground()
        }
        // Do not let the system restart this service after the process is killed: if the
        // process is gone there is nothing left to clean up client-side, and restarting it
        // would just leave a service running with no session to watch.
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val elapsedMs = SystemClock.elapsedRealtime()
        CleanupLogger.log("onTaskRemoved pid=${Process.myPid()} elapsedRealtime=${elapsedMs}ms")
        if (CleanupSettings.isFixEnabled(this)) {
            CallSessionHolder.disconnectOnce(DisconnectReason.TASK_REMOVED)
        } else {
            CleanupLogger.log(
                "onTaskRemoved: fix switched OFF in Settings, intentionally not disconnecting " +
                    "(bug-reproduction mode)"
            )
        }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        CleanupLogger.log("SessionCleanupService onDestroy pid=${Process.myPid()}")
        super.onDestroy()
    }

    private fun promoteToForeground() {
        try {
            createNotificationChannelIfNeeded()
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.cleanup_notification_title))
                .setContentText(getString(R.string.cleanup_notification_text))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            CleanupLogger.log("SessionCleanupService promoted to foreground")
        } catch (e: Exception) {
            CleanupLogger.log("SessionCleanupService could not promote to foreground: ${e.message}")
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
        private const val CHANNEL_ID = "session_cleanup_channel"
        private const val CHANNEL_NAME = "Call cleanup"
        private const val NOTIFICATION_ID = 42
    }
}
