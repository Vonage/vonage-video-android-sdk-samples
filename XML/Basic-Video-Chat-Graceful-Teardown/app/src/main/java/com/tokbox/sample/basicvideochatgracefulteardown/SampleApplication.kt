package com.tokbox.sample.basicvideochatgracefulteardown

import android.app.Application
import android.os.Process
import com.tokbox.sample.basicvideochatgracefulteardown.lifecycle.LifecycleLogger

/** Initializes [LifecycleLogger] before any Activity or Service runs. */
class SampleApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        LifecycleLogger.init(this)
        LifecycleLogger.log("SampleApplication onCreate pid=${Process.myPid()}")
    }
}
