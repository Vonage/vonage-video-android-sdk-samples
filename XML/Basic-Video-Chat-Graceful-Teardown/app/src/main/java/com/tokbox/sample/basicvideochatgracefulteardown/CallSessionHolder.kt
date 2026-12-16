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
import com.tokbox.sample.basicvideochatgracefulteardown.lifecycle.LifecycleLogger
import com.tokbox.sample.basicvideochatgracefulteardown.lifecycle.LifecycleSettings
import com.tokbox.sample.basicvideochatgracefulteardown.lifecycle.DisconnectReason
import com.tokbox.sample.basicvideochatgracefulteardown.lifecycle.SessionLifecycleService
import java.util.concurrent.atomic.AtomicBoolean

/** State machine for [CallSessionHolder], observed through [CallSessionHolder.Listener]. */
enum class ConnectionState { IDLE, CONNECTING, CONNECTED, DISCONNECTING, DISCONNECTED }

/**
 * Process-scoped owner of the single active call [Session], so the session survives
 * Activity recreation and [SessionLifecycleService.onTaskRemoved] can still reach it.
 * [disconnectOnce] is idempotent: whichever caller gets there first, the normal exit
 * path (CallActivity) or the swipe path (SessionLifecycleService), does the work; the
 * other is a no-op.
 *
 * Holds no Activity or View reference; the UI attaches/detaches the [publisher] and
 * [subscriber] renderer views but does not own them.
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
    private val disconnectFinished = AtomicBoolean(false)

    // onDisconnected normally arrives almost immediately on the main looper and runs
    // this, but onTaskRemoved can be followed shortly by process death, so this is
    // also scheduled as a timeout fallback. Both run on the main thread, so there is
    // no race between them;
    private val disconnectTimeoutRunnable = Runnable {
        LifecycleLogger.log(
            "disconnectOnce timeout fallback firing, onDisconnected NOT confirmed within ${DISCONNECT_WAIT_MS}ms " +
                "(process may be killed before it arrives)"
        )
        finishDisconnect()
    }

    fun setListener(l: Listener?) {
        listener = l
    }

    @Synchronized
    fun connect(context: Context, apiKey: String, sessionId: String, token: String) {
        if (session != null) {
            LifecycleLogger.log("CallSessionHolder.connect ignored, a session is already active")
            return
        }
        appContext = context.applicationContext
        disconnectStarted.set(false)
        disconnectFinished.set(false)
        setState(ConnectionState.CONNECTING)
        session = Session.Builder(appContext, apiKey, sessionId).build().also {
            it.setSessionListener(sessionListener)
            it.connect(token)
        }
        // Started from the Join tap, so the app is guaranteed to be in the foreground
        // here, avoiding the Android 12+ background-start restriction on services.
        startLifecycleService()
    }

    fun onActivityPause() {
        session?.onPause()
    }

    fun onActivityResume() {
        session?.onResume()
    }

    /**
     * Thread-safe, idempotent disconnect. Returns true if this call performed the
     * disconnect, false if one was already in progress or done.
     */
    @Synchronized
    fun disconnectOnce(reason: DisconnectReason): Boolean {
        if (!disconnectStarted.compareAndSet(false, true)) {
            LifecycleLogger.log("disconnectOnce($reason) skipped, already disconnecting or disconnected")
            return false
        }

        // Without a clean disconnect, the server's auto-reconnection grace period can
        // keep this client's connection looking "alive" to other participants for up to
        // 30s before it times out:
        // https://api.support.vonage.com/hc/en-us/articles/6646227389980-What-should-I-do-if-a-session-is-disconnected
        LifecycleLogger.log("disconnectOnce($reason) WINNER, sending leave and closing the signaling socket")
        setState(ConnectionState.DISCONNECTING)

        val activeSession = session
        if (activeSession == null) {
            LifecycleLogger.log("disconnectOnce($reason) no-op, no active session")
            finishDisconnect()
            return true
        }

        mainHandler.postDelayed(disconnectTimeoutRunnable, DISCONNECT_WAIT_MS)
        activeSession.disconnect()
        LifecycleLogger.log("disconnectOnce($reason) session.disconnect() called, awaiting onDisconnected")
        return true
    }

    /** Allows a fresh call after the user leaves and returns to the Join screen. */
    @Synchronized
    fun reset() {
        mainHandler.removeCallbacks(disconnectTimeoutRunnable)
        disconnectStarted.set(false)
        disconnectFinished.set(false)
        session = null
        publisher = null
        subscriber = null
        setState(ConnectionState.IDLE)
    }

    private fun finishDisconnect() {
        if (!disconnectFinished.compareAndSet(false, true)) {
            // Already finished by the other of {onDisconnected, timeout fallback}.
            return
        }
        mainHandler.removeCallbacks(disconnectTimeoutRunnable)
        stopLifecycleService()
        session = null
        publisher = null
        subscriber = null
        setState(ConnectionState.DISCONNECTED)
    }

    private fun setState(newState: ConnectionState) {
        state = newState
        LifecycleLogger.log("CallSessionHolder state -> $newState")
        val l = listener
        if (l != null) {
            mainHandler.post { l.onStateChanged(newState) }
        }
    }

    private fun startLifecycleService() {
        val context = appContext ?: return
        val intent = Intent(context, SessionLifecycleService::class.java)
        try {
            if (LifecycleSettings.isForegroundServiceEnabled(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            LifecycleLogger.log("SessionLifecycleService start requested")
        } catch (e: Exception) {
            LifecycleLogger.log("Failed to start SessionLifecycleService: ${e.message}")
        }
    }

    private fun stopLifecycleService() {
        val context = appContext ?: return
        context.stopService(Intent(context, SessionLifecycleService::class.java))
        LifecycleLogger.log("SessionLifecycleService stop requested")
    }

    private val publisherListener = object : PublisherKit.PublisherListener {
        override fun onStreamCreated(publisherKit: PublisherKit, stream: Stream) {
            LifecycleLogger.log("Publisher onStreamCreated ${stream.streamId}")
        }

        override fun onStreamDestroyed(publisherKit: PublisherKit, stream: Stream) {
            LifecycleLogger.log("Publisher onStreamDestroyed ${stream.streamId}")
        }

        override fun onError(publisherKit: PublisherKit, error: OpentokError) {
            LifecycleLogger.log("Publisher onError ${error.message}")
            val l = listener
            if (l != null) mainHandler.post { l.onError("Publisher error: ${error.message}") }
        }
    }

    private val subscriberListener = object : SubscriberKit.SubscriberListener {
        override fun onConnected(subscriberKit: SubscriberKit) {
            LifecycleLogger.log("Subscriber onConnected ${subscriberKit.stream?.streamId}")
        }

        override fun onDisconnected(subscriberKit: SubscriberKit) {
            LifecycleLogger.log("Subscriber onDisconnected ${subscriberKit.stream?.streamId}")
        }

        override fun onError(subscriberKit: SubscriberKit, error: OpentokError) {
            LifecycleLogger.log("Subscriber onError ${error.message}")
        }
    }

    private val sessionListener = object : Session.SessionListener {
        override fun onConnected(session: Session) {
            LifecycleLogger.log("Session onConnected ${session.sessionId}")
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
            LifecycleLogger.log("Session onDisconnected, stopping service")
            finishDisconnect()
        }

        override fun onStreamReceived(session: Session, stream: Stream) {
            LifecycleLogger.log("Session onStreamReceived ${stream.streamId}")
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
            LifecycleLogger.log("Session onStreamDropped ${stream.streamId}")
            subscriber = null
            val l = listener
            if (l != null) mainHandler.post { l.onStreamDropped(stream) }
        }

        override fun onError(session: Session, error: OpentokError) {
            LifecycleLogger.log("Session onError ${error.message}")
            val l = listener
            if (l != null) mainHandler.post { l.onError("Session error: ${error.message}") }
        }
    }
}
