package com.tokbox.sample.basicvideochatgracefulteardown.ui

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.tokbox.sample.basicvideochatgracefulteardown.R
import com.tokbox.sample.basicvideochatgracefulteardown.lifecycle.LifecycleLogger

/**
 * Shows the persisted log from the previous process run (useful right after a swipe
 * test, since that process is gone by the time this screen opens), followed by the
 * current run's log, and keeps appending live.
 */
class DebugLogActivity : AppCompatActivity() {

    private lateinit var logTextView: TextView
    private lateinit var scrollView: ScrollView

    private val liveListener: (String) -> Unit = { line ->
        runOnUiThread { appendLine(line) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_debug_log)

        scrollView = findViewById(R.id.log_scroll_view)
        logTextView = findViewById(R.id.log_text_view)

        reloadLog()

        findViewById<Button>(R.id.clear_log_button).setOnClickListener {
            LifecycleLogger.clearPersistedLog(this)
            logTextView.text = ""
        }
    }

    override fun onStart() {
        super.onStart()
        LifecycleLogger.addListener(liveListener)
    }

    override fun onStop() {
        LifecycleLogger.removeListener(liveListener)
        super.onStop()
    }

    private fun reloadLog() {
        val persisted = LifecycleLogger.readPersistedLog(this)
        val live = LifecycleLogger.snapshot()
        logTextView.text = (persisted + live).distinct().joinToString("\n")
        scrollToBottom()
    }

    private fun appendLine(line: String) {
        logTextView.append("\n$line")
        scrollToBottom()
    }

    private fun scrollToBottom() {
        scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
    }
}
