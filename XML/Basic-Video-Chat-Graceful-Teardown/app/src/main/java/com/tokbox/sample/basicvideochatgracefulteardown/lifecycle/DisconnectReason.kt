package com.tokbox.sample.basicvideochatgracefulteardown.lifecycle

import com.tokbox.sample.basicvideochatgracefulteardown.CallSessionHolder

/** Why [CallSessionHolder.disconnectOnce] was called, logged for the debug panel. */
enum class DisconnectReason {
    /** The user tapped End Call. */
    USER_ACTION,

    /** CallActivity#onDestroy, gated on isFinishing && !isChangingConfigurations. */
    ACTIVITY_FINISHING,

    /** SessionLifecycleService#onTaskRemoved: the task was swiped from Recents. */
    TASK_REMOVED,

    /** The SDK reported the session was closed from the server side. */
    SERVER_CLOSED,

    /** A session or publisher/subscriber error forced the call to end. */
    ERROR
}
