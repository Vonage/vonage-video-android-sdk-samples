package com.tokbox.sample.basicvideochatgracefulteardown

import android.app.Application
import android.os.Process
import com.tokbox.sample.basicvideochatgracefulteardown.cleanup.CleanupLogger

/**
 * The app's [Application] subclass. Its only job is bootstrapping
 * [CleanupLogger] before anything else runs - it has nothing to do with
 * teardown itself, which is why it is not named with a "Cleanup" prefix.
 */
class SampleApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        CleanupLogger.init(this)
        CleanupLogger.log("SampleApplication onCreate pid=${Process.myPid()}")
    }
}
