package com.tokbox.sample.basicvideochatgracefulteardown.cleanup

import android.content.Context

/**
 * Demo-only switches, shown on the Join screen, that stand in for an
 * `SdkConfig` surface. In a real integration most of these would not exist
 * as runtime toggles: the cleanup-on-task-removed behavior would simply be
 * on by default.
 *
 * They exist in this sample so the same build can both reproduce the
 * original bug and demonstrate the fix.
 */
object CleanupSettings {

    private const val PREFS_NAME = "cleanup_settings"
    private const val KEY_FIX_ENABLED = "fix_enabled"
    private const val KEY_DISCONNECT_ON_DESTROY = "disconnect_on_destroy"
    private const val KEY_FOREGROUND_SERVICE = "foreground_service"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Equivalent to the proposed `disconnectOnTaskRemoved` SdkConfig flag. Default on. */
    fun isFixEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FIX_ENABLED, true)

    fun setFixEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FIX_ENABLED, enabled).apply()
    }

    /** Whether CallActivity#onDestroy should disconnect at all when its gate passes. Default on. */
    fun isDisconnectOnDestroyEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DISCONNECT_ON_DESTROY, true)

    fun setDisconnectOnDestroyEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DISCONNECT_ON_DESTROY, enabled).apply()
    }

    /** Run SessionCleanupService as a plain started service (false) or promoted to foreground (true). */
    fun isForegroundServiceEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FOREGROUND_SERVICE, false)

    fun setForegroundServiceEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FOREGROUND_SERVICE, enabled).apply()
    }
}
