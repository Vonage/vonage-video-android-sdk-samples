package com.tokbox.sample.basicvideochatgracefulteardown.ui

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.opentok.android.Publisher
import com.opentok.android.Stream
import com.tokbox.sample.basicvideochatgracefulteardown.CallSessionHolder
import com.tokbox.sample.basicvideochatgracefulteardown.ConnectionState
import com.tokbox.sample.basicvideochatgracefulteardown.OpenTokConfig
import com.tokbox.sample.basicvideochatgracefulteardown.R
import com.tokbox.sample.basicvideochatgracefulteardown.ServerConfig
import com.tokbox.sample.basicvideochatgracefulteardown.cleanup.CleanupLogger
import com.tokbox.sample.basicvideochatgracefulteardown.cleanup.CleanupSettings
import com.tokbox.sample.basicvideochatgracefulteardown.cleanup.DisconnectReason
import com.tokbox.sample.basicvideochatgracefulteardown.network.APIService
import com.tokbox.sample.basicvideochatgracefulteardown.network.GetSessionResponse
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

/**
 * Call screen. Owns no session state itself: it only asks [CallSessionHolder]
 * to connect/disconnect and renders whatever the holder reports.
 *
 * Every lifecycle callback is logged with `isFinishing` /
 * `isChangingConfigurations`, which is the information needed to verify
 * behavior across rotation and "Don't keep activities" scenarios.
 */
class CallActivity : AppCompatActivity(), CallSessionHolder.Listener {

    private lateinit var publisherContainer: FrameLayout
    private lateinit var subscriberContainer: FrameLayout
    private var muted = false
    private var cameraOn = true
    private var retrofit: Retrofit? = null
    private var apiService: APIService? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        logLifecycle("onCreate")
        setContentView(R.layout.activity_call)

        val roomName = intent.getStringExtra(EXTRA_ROOM_NAME).orEmpty()
        val userName = intent.getStringExtra(EXTRA_USER_NAME).orEmpty()
        CleanupLogger.log("CallActivity joining room=\"$roomName\" user=\"$userName\"")

        publisherContainer = findViewById(R.id.publisher_container)
        subscriberContainer = findViewById(R.id.subscriber_container)

        findViewById<Button>(R.id.mute_button).setOnClickListener { toggleMute() }
        findViewById<Button>(R.id.camera_button).setOnClickListener { toggleCamera() }
        findViewById<Button>(R.id.end_call_button).setOnClickListener { endCall() }
        findViewById<Button>(R.id.debug_button).setOnClickListener {
            startActivity(Intent(this, DebugLogActivity::class.java))
        }

        CallSessionHolder.setListener(this)
        setupSession()
    }

    override fun onStart() {
        super.onStart()
        logLifecycle("onStart")
    }

    override fun onResume() {
        super.onResume()
        logLifecycle("onResume")
        CallSessionHolder.onActivityResume()
    }

    override fun onPause() {
        super.onPause()
        logLifecycle("onPause")
        CallSessionHolder.onActivityPause()
    }

    override fun onStop() {
        super.onStop()
        logLifecycle("onStop")
    }

    override fun onDestroy() {
        logLifecycle("onDestroy")
        CallSessionHolder.setListener(null)
        /*
         * Layer 1 of the layered disconnect design: a normal, explicit
         * exit. Only disconnect here when this Activity instance is really
         * going away (isFinishing) and not merely being recreated for
         * a configuration change (isChangingConfigurations) - rotating the
         * device must never tear down a live call. Flip the
         * "Disconnect in onDestroy()" switch off on the Join screen to see
         * this guard skipped entirely and rely only on End Call /
         * onTaskRemoved.
         */
        if (CleanupSettings.isDisconnectOnDestroyEnabled(this) && isFinishing && !isChangingConfigurations) {
            CallSessionHolder.disconnectOnce(DisconnectReason.ACTIVITY_FINISHING)
        } else {
            CleanupLogger.log(
                "onDestroy: not disconnecting (isFinishing=$isFinishing, " +
                    "isChangingConfigurations=$isChangingConfigurations)"
            )
        }
        super.onDestroy()
    }

    private fun logLifecycle(name: String) {
        CleanupLogger.log(
            "CallActivity $name isFinishing=$isFinishing isChangingConfigurations=$isChangingConfigurations"
        )
    }

    private fun setupSession() {
        if (ServerConfig.hasChatServerUrl()) {
            if (!ServerConfig.isValid) {
                finishWithMessage("Invalid chat server url: ${ServerConfig.CHAT_SERVER_URL}")
                return
            }
            initRetrofit()
            fetchSessionFromServer()
        } else {
            if (!OpenTokConfig.isValid) {
                finishWithMessage("Invalid OpenTokConfig. ${OpenTokConfig.description}")
                return
            }
            CallSessionHolder.connect(this, OpenTokConfig.API_KEY, OpenTokConfig.SESSION_ID, OpenTokConfig.TOKEN)
        }
    }

    private fun fetchSessionFromServer() {
        apiService?.session?.enqueue(object : Callback<GetSessionResponse?> {
            override fun onResponse(call: Call<GetSessionResponse?>, response: Response<GetSessionResponse?>) {
                response.body()?.also {
                    CallSessionHolder.connect(this@CallActivity, it.apiKey, it.sessionId, it.token)
                }
            }

            override fun onFailure(call: Call<GetSessionResponse?>, t: Throwable) {
                finishWithMessage("getSession failed: ${t.message}")
            }
        })
    }

    private fun initRetrofit() {
        val logging = HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BODY }
        val client = OkHttpClient.Builder().addInterceptor(logging).build()
        retrofit = Retrofit.Builder()
            .baseUrl(ServerConfig.CHAT_SERVER_URL)
            .addConverterFactory(MoshiConverterFactory.create())
            .client(client)
            .build().also { apiService = it.create(APIService::class.java) }
    }

    private fun toggleMute() {
        muted = !muted
        CallSessionHolder.publisher?.publishAudio = !muted
        findViewById<Button>(R.id.mute_button).text = getString(if (muted) R.string.unmute else R.string.mute)
    }

    private fun toggleCamera() {
        cameraOn = !cameraOn
        CallSessionHolder.publisher?.publishVideo = cameraOn
        findViewById<Button>(R.id.camera_button).text =
            getString(if (cameraOn) R.string.camera_off else R.string.camera_on)
    }

    private fun endCall() {
        CallSessionHolder.disconnectOnce(DisconnectReason.USER_ACTION)
        finish()
    }

    private fun finishWithMessage(message: String) {
        Log.e(TAG, message)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onStateChanged(state: ConnectionState) {
        // No UI reaction needed for this sample; state transitions are already visible
        // in the debug panel via CleanupLogger.
    }

    override fun onPublisherReady(publisher: Publisher) {
        runOnUiThread {
            publisherContainer.removeAllViews()
            publisherContainer.addView(publisher.view)
        }
    }

    override fun onStreamReceived(stream: Stream) {
        runOnUiThread {
            val subscriber = CallSessionHolder.subscriber ?: return@runOnUiThread
            subscriberContainer.removeAllViews()
            subscriberContainer.addView(subscriber.view)
        }
    }

    override fun onStreamDropped(stream: Stream) {
        runOnUiThread { subscriberContainer.removeAllViews() }
    }

    override fun onError(message: String) {
        runOnUiThread { finishWithMessage(message) }
    }

    companion object {
        private val TAG = CallActivity::class.java.simpleName
        const val EXTRA_ROOM_NAME = "room_name"
        const val EXTRA_USER_NAME = "user_name"
    }
}
