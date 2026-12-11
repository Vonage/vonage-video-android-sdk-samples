package com.tokbox.sample.basicvideochatgracefulteardown

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.opentok.android.BaseVideoRenderer
import com.opentok.android.OpentokError
import com.opentok.android.Publisher
import com.opentok.android.PublisherKit
import com.opentok.android.Session
import com.opentok.android.Stream
import com.opentok.android.Subscriber
import com.opentok.android.SubscriberKit
import com.tokbox.sample.basicvideochatgracefulteardown.cleanup.CleanupLogger
import com.tokbox.sample.basicvideochatgracefulteardown.cleanup.CleanupSettings
import com.tokbox.sample.basicvideochatgracefulteardown.cleanup.DisconnectReason
import com.tokbox.sample.basicvideochatgracefulteardown.cleanup.SessionCleanupService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** [CallSessionHolder]'s state machine. Observed through [CallSessionHolder.Listener]. */
enum class ConnectionState { IDLE, CONNECTING, CONNECTED, DISCONNECTING, DISCONNECTED }

/**
 * Process-scoped owner of the single active call [Session].
 *
 * This is the piece that, in a real SDK, would ship inside the library
 * itself. It exists so that:
 *
 *  - the session is not tied to any one Activity, Fragment, ViewModel or
 *    Composable, and survives rotation/navigation unaffected,
 *  - [SessionCleanupService.onTaskRemoved] has something stable to call into
 *    even if the Activity that started the call has already been destroyed,
 *  - disconnect is idempotent, so the normal exit path (CallActivity) and
 *    the swipe path (SessionCleanupService) can both call it safely and only
 *    one of them actually does the work.
 *
 * Never holds an Activity or View reference. UI attaches [publisher]'s and
 * [subscriber]'s renderer views and detaches them; it does not own them.
 *
 * This class lives in the app's root package, not under `cleanup/`, because
 * its job is owning and running the video call session - connect, publish,
 * subscribe - not tearing it down. Only the piece of it that is actually
 * about teardown, [disconnectOnce], reaches into `cleanup/` (for
 * [CleanupLogger], [CleanupSettings], [DisconnectReason] and
 * [SessionCleanupService]).
 */
object CallSessionHolder {

    interface Listener {
        fun onStateChanged(state: ConnectionState)
        fun onPublisherReady(publisher: Publisher)
        fun onStreamReceived(stream: Stream)
        fun onStreamDropped(stream: Stream)
        fun onError(message: String)
    }

    private const val DISCONNECT_WAIT_MS = 500L

    @Volatile
    var state: ConnectionState = ConnectionState.IDLE
        private set

    var publisher: Publisher? = null
        private set

    var subscriber: Subscriber? = null
        private set

    private var session: Session? = null
    private var appContext: Context? = null
    private var listener: Listener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val disconnectStarted = AtomicBoolean(false)

    @Volatile
    private var disconnectLatch: CountDownLatch? = null

    fun setListener(l: Listener?) {
        listener = l
    }

    @Synchronized
    fun connect(context: Context, apiKey: String, sessionId: String, token: String) {
        if (session != null) {
            CleanupLogger.log("CallSessionHolder.connect ignored, a session is already active")
            return
        }
        appContext = context.applicationContext
        disconnectStarted.set(false)
        setState(ConnectionState.CONNECTING)
        session = Session.Builder(appContext, apiKey, sessionId).build().also {
            it.setSessionListener(sessionListener)
            it.connect(token)
        }
        // Started from the same user action (tapping Join) that is connecting the call, so the
        // app is guaranteed to be in the foreground here, avoiding the Android 12+
        // background-start restriction on services.
        startCleanupService()
    }

    fun onActivityPause() {
        session?.onPause()
    }

    fun onActivityResume() {
        session?.onResume()
    }

    /**
     * Idempotent, thread-safe disconnect. Safe to call from any thread
     * (including [SessionCleanupService.onTaskRemoved], which runs on the
     * main thread), any number of times, and when no session exists.
     *
     * Returns true if this call is the one that performed the disconnect
     * (the "winner"), false if a disconnect was already in progress or
     * already done (logged as "skipped").
     */
    @Synchronized
    fun disconnectOnce(reason: DisconnectReason): Boolean {
        if (!disconnectStarted.compareAndSet(false, true)) {
            CleanupLogger.log("disconnectOnce($reason) skipped, already disconnecting or disconnected")
            return false
        }

        CleanupLogger.log("disconnectOnce($reason) WINNER, sending leave and closing the signaling socket")
        setState(ConnectionState.DISCONNECTING)

        val activeSession = session
        if (activeSession == null) {
            CleanupLogger.log("disconnectOnce($reason) no-op, no active session")
            finishDisconnect()
            return true
        }

        // onTaskRemoved runs on the main thread and the process can be killed shortly after it
        // returns, so this work must stay minimal and bounded. We wait briefly for the SDK to
        // report onDisconnected purely so the log can show whether the goodbye was actually
        // sent, but we never block longer than DISCONNECT_WAIT_MS to avoid risking an ANR.
        val latch = CountDownLatch(1)
        disconnectLatch = latch
        activeSession.disconnect()
        val confirmed = latch.await(DISCONNECT_WAIT_MS, TimeUnit.MILLISECONDS)
        CleanupLogger.log(
            "disconnectOnce($reason) session.disconnect() returned, onDisconnected " +
                if (confirmed) {
                    "confirmed within ${DISCONNECT_WAIT_MS}ms"
                } else {
                    "NOT confirmed within ${DISCONNECT_WAIT_MS}ms (process may be killed before it arrives)"
                }
        )
        finishDisconnect()
        return true
    }

    /** Allows a fresh call after the user leaves and returns to the Join screen. */
    @Synchronized
    fun reset() {
        disconnectStarted.set(false)
        session = null
        publisher = null
        subscriber = null
        setState(ConnectionState.IDLE)
    }

    private fun finishDisconnect() {
        stopCleanupService()
        session = null
        publisher = null
        subscriber = null
        setState(ConnectionState.DISCONNECTED)
    }

    private fun setState(newState: ConnectionState) {
        state = newState
        CleanupLogger.log("CallSessionHolder state -> $newState")
        val l = listener
        if (l != null) {
            mainHandler.post { l.onStateChanged(newState) }
        }
    }

    private fun startCleanupService() {
        val context = appContext ?: return
        val intent = Intent(context, SessionCleanupService::class.java)
        try {
            if (CleanupSettings.isForegroundServiceEnabled(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            CleanupLogger.log("SessionCleanupService start requested")
        } catch (e: Exception) {
            CleanupLogger.log("Failed to start SessionCleanupService: ${e.message}")
        }
    }

    private fun stopCleanupService() {
        val context = appContext ?: return
        context.stopService(Intent(context, SessionCleanupService::class.java))
        CleanupLogger.log("SessionCleanupService stop requested")
    }

    private val publisherListener = object : PublisherKit.PublisherListener {
        override fun onStreamCreated(publisherKit: PublisherKit, stream: Stream) {
            CleanupLogger.log("Publisher onStreamCreated ${stream.streamId}")
        }

        override fun onStreamDestroyed(publisherKit: PublisherKit, stream: Stream) {
            CleanupLogger.log("Publisher onStreamDestroyed ${stream.streamId}")
        }

        override fun onError(publisherKit: PublisherKit, error: OpentokError) {
            CleanupLogger.log("Publisher onError ${error.message}")
            val l = listener
            if (l != null) mainHandler.post { l.onError("Publisher error: ${error.message}") }
        }
    }

    private val subscriberListener = object : SubscriberKit.SubscriberListener {
        override fun onConnected(subscriberKit: SubscriberKit) {
            CleanupLogger.log("Subscriber onConnected ${subscriberKit.stream?.streamId}")
        }

        override fun onDisconnected(subscriberKit: SubscriberKit) {
            CleanupLogger.log("Subscriber onDisconnected ${subscriberKit.stream?.streamId}")
        }

        override fun onError(subscriberKit: SubscriberKit, error: OpentokError) {
            CleanupLogger.log("Subscriber onError ${error.message}")
        }
    }

    private val sessionListener = object : Session.SessionListener {
        override fun onConnected(session: Session) {
            CleanupLogger.log("Session onConnected ${session.sessionId}")
            setState(ConnectionState.CONNECTED)
            val context = appContext ?: return
            val createdPublisher = Publisher.Builder(context).build().also {
                it.setPublisherListener(publisherListener)
                it.renderer?.setStyle(BaseVideoRenderer.STYLE_VIDEO_SCALE, BaseVideoRenderer.STYLE_VIDEO_FILL)
            }
            publisher = createdPublisher
            session.publish(createdPublisher)
            val l = listener
            if (l != null) mainHandler.post { l.onPublisherReady(createdPublisher) }
        }

        override fun onDisconnected(session: Session) {
            CleanupLogger.log("Session onDisconnected")
            disconnectLatch?.countDown()
            disconnectLatch = null
        }

        override fun onStreamReceived(session: Session, stream: Stream) {
            CleanupLogger.log("Session onStreamReceived ${stream.streamId}")
            if (subscriber == null) {
                val context = appContext ?: return
                val createdSubscriber = Subscriber.Builder(context, stream).build().also {
                    it.renderer?.setStyle(BaseVideoRenderer.STYLE_VIDEO_SCALE, BaseVideoRenderer.STYLE_VIDEO_FILL)
                    it.setSubscriberListener(subscriberListener)
                }
                subscriber = createdSubscriber
                session.subscribe(createdSubscriber)
                val l = listener
                if (l != null) mainHandler.post { l.onStreamReceived(stream) }
            }
        }

        override fun onStreamDropped(session: Session, stream: Stream) {
            CleanupLogger.log("Session onStreamDropped ${stream.streamId}")
            subscriber = null
            val l = listener
            if (l != null) mainHandler.post { l.onStreamDropped(stream) }
        }

        override fun onError(session: Session, error: OpentokError) {
            CleanupLogger.log("Session onError ${error.message}")
            val l = listener
            if (l != null) mainHandler.post { l.onError("Session error: ${error.message}") }
        }
    }
}
