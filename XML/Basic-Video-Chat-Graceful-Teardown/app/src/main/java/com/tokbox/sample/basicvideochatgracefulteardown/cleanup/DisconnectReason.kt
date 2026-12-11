package com.tokbox.sample.basicvideochatgracefulteardown.cleanup

import com.tokbox.sample.basicvideochatgracefulteardown.CallSessionHolder

/**
 * Why [CallSessionHolder.disconnectOnce] was called. Logged with every call
 * so the debug panel (and Logcat under tag CLEANUP) can show which layer of
 * the disconnect design actually produced the disconnect.
 */
enum class DisconnectReason {
    /** The user tapped End Call. */
    USER_ACTION,

    /** CallActivity#onDestroy, gated on isFinishing && !isChangingConfigurations. */
    ACTIVITY_FINISHING,

    /** SessionCleanupService#onTaskRemoved: the task was swiped from Recents. */
    TASK_REMOVED,

    /** The SDK reported the session was closed from the server side. */
    SERVER_CLOSED,

    /** A session or publisher/subscriber error forced the call to end. */
    ERROR
}
