# Adding graceful teardown to a basic video chat app

This is a minimal, copy-pasteable version of the pattern used in this
sample, written as a patch on top of the plain
[`Basic-Video-Chat`](../Basic-Video-Chat) sample (`MainActivity.kt`, one
Activity that owns the `Session` directly). If you already have an app
shaped like that - a single Activity holding `session`/`publisher`/
`subscriber` as fields - these are the five changes needed to make it
disconnect cleanly when the user swipes the app away from Recents.

It skips the debug-log panel, the demo switches, and the foreground-service
promotion from the full sample; add those only if you need them. See
[README.md](README.md) for the full reasoning on why `onTaskRemoved()` and
not `Activity.onDestroy()`.

## 1. Add the dependency

`Basic-Video-Chat` has no `Service` dependency. Add one (version catalog
shown; use whatever your project's dependency management looks like):

```toml
# gradle/libs.versions.toml
[versions]
lifecycleService = "2.8.7"

[libraries]
androidx-lifecycle-service = { group = "androidx.lifecycle", name = "lifecycle-service", version.ref = "lifecycleService" }
```

```kotlin
// app/build.gradle(.kts)
dependencies {
    implementation(libs.androidx.lifecycle.service)
}
```

## 2. Move the `Session` out of the Activity

`MainActivity` currently declares `session`, `publisher`, and `subscriber`
as its own fields, so they disappear the moment the Activity is destroyed -
exactly the problem. Pull them into a process-scoped singleton that the
Activity talks to instead of owning:

```kotlin
// CallSessionHolder.kt
object CallSessionHolder {

    private var session: Session? = null
    var publisher: Publisher? = null
        private set
    private val disconnectStarted = AtomicBoolean(false)
    private var appContext: Context? = null

    fun connect(context: Context, apiKey: String, sessionId: String, token: String) {
        if (session != null) return // already connected; Activity recreation, e.g. rotation
        appContext = context.applicationContext
        disconnectStarted.set(false)
        session = Session.Builder(appContext, apiKey, sessionId).build().also {
            it.setSessionListener(sessionListener) // move your existing SessionListener here
            it.connect(token)
        }
        startLifecycleService()
    }

    /** Idempotent: only the first caller (End Call button vs. onTaskRemoved) does the work. */
    fun disconnectOnce(): Boolean {
        if (!disconnectStarted.compareAndSet(false, true)) return false
        session?.disconnect()
        session = null
        publisher = null
        stopLifecycleService()
        return true
    }

    fun onActivityPause() = session?.onPause()
    fun onActivityResume() = session?.onResume()

    private fun startLifecycleService() {
        val context = appContext ?: return
        context.startService(Intent(context, SessionLifecycleService::class.java))
    }

    private fun stopLifecycleService() {
        val context = appContext ?: return
        context.stopService(Intent(context, SessionLifecycleService::class.java))
    }

    // ... sessionListener/publisherListener/subscriberListener: same callbacks you already
    // have in MainActivity today, just moved here. Surface state back to the Activity
    // through a small Listener interface instead of touching Views directly.
}
```

`disconnectOnce()`'s `AtomicBoolean` guard matters: both the End Call button
and `onTaskRemoved()` below can call it, and the second call must be a
no-op rather than a second `session.disconnect()`.

## 3. Add the lifecycle Service

This is the whole fix. `onTaskRemoved()` fires when the user removes the
app's task from Recents, even if `MainActivity` was already destroyed:

```kotlin
// SessionLifecycleService.kt
class SessionLifecycleService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // No session to clean up if the system restarts us after a kill.
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        CallSessionHolder.disconnectOnce()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }
}
```

## 4. Register the service and its permission

```xml
<!-- AndroidManifest.xml -->
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />

<application ...>
    <service
        android:name=".SessionLifecycleService"
        android:exported="false"
        android:stopWithTask="false" />
    <!-- stopWithTask="false" is required: the default (true) would let Android tear the
         service down together with the task, before onTaskRemoved's disconnect call
         has a chance to run. -->
</application>
```

A plain started service like this does not need
`FOREGROUND_SERVICE_SPECIAL_USE` or a notification; that only applies if
you promote it to a foreground service (see the full sample's
`LifecycleSettings` / `SessionLifecycleService.promoteToForeground()` for
when and why you might want to).

## 5. Wire `MainActivity` to the holder

Replace the direct `session`/`publisher` field usage with calls into
`CallSessionHolder`:

```kotlin
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    // ...
    CallSessionHolder.connect(this, apiKey, sessionId, token)
}

override fun onPause() {
    super.onPause()
    CallSessionHolder.onActivityPause()
}

override fun onResume() {
    super.onResume()
    CallSessionHolder.onActivityResume()
}

override fun onDestroy() {
    // Gate on isFinishing && !isChangingConfigurations: rotation must not disconnect
    // a live call, only a real exit should.
    if (isFinishing && !isChangingConfigurations) {
        CallSessionHolder.disconnectOnce()
    }
    super.onDestroy()
}

private fun endCall() {
    CallSessionHolder.disconnectOnce()
    finish()
}
```

## What this does and does not cover

Same caveats as the full sample's [reliability
table](README.md#reliability-table): `onTaskRemoved()` is best-effort. It
does not fire for **Settings > Force stop**, `adb shell am kill`, or a
native crash - nothing on the client can observe those, so a server-side
heartbeat/timeout is still required as the backstop for full coverage.
What this change buys you is the common case: the user backgrounds the app
and swipes it from Recents without tapping End Call, which previously left
the signaling socket open until the server's own timeout.

## Further Reading

* [README.md](README.md) - the full sample this guide is a minimal version of, including the debug log panel, demo switches, and the `onDestroy()` vs `onTaskRemoved()` comparison in depth
* [`Basic-Video-Chat`](../Basic-Video-Chat) - the baseline app this guide patches
* [`Basic-Video-Chat-With-ForegroundServices`](../Basic-Video-Chat-With-ForegroundServices) - if you need the lifecycle service to run as a foreground service
