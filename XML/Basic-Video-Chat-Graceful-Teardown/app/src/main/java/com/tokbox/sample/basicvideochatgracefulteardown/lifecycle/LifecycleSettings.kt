package com.tokbox.sample.basicvideochatgracefulteardown.lifecycle

import android.content.Context

/**
 * Demo-only switches shown on the Join screen. `SessionLifecycleService#onTaskRemoved`
 * always disconnects (not configurable here); these switches let you compare that
 * fixed behavior against the `onDestroy()` path, and against running the lifecycle
 * service as foreground vs. plain.
 */
object LifecycleSettings {

    private const val PREFS_NAME = "lifecycle_settings"
    private const val KEY_DISCONNECT_ON_DESTROY = "disconnect_on_destroy"
    private const val KEY_FOREGROUND_SERVICE = "foreground_service"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Whether CallActivity#onDestroy should disconnect at all when its gate passes. Default on. */
    fun isDisconnectOnDestroyEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DISCONNECT_ON_DESTROY, true)

    fun setDisconnectOnDestroyEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DISCONNECT_ON_DESTROY, enabled).apply()
    }

    /** Run SessionLifecycleService as a plain started service (false) or promoted to foreground (true). */
    fun isForegroundServiceEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FOREGROUND_SERVICE, false)

    fun setForegroundServiceEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FOREGROUND_SERVICE, enabled).apply()
    }
}
