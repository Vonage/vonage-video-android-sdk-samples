package com.tokbox.sample.basicvideochatgracefulteardown.ui

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.tokbox.sample.basicvideochatgracefulteardown.R
import com.tokbox.sample.basicvideochatgracefulteardown.cleanup.CleanupLogger

/**
 * Debug panel (section 8.2 #3 in the brief): shows the persisted log from
 * whatever the previous process run logged (useful right after a swipe test,
 * since the process that logged `onTaskRemoved` is gone by the time you can
 * look at the screen again), followed by whatever this run has logged so
 * far, and keeps appending live.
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
            CleanupLogger.clearPersistedLog(this)
            logTextView.text = ""
        }
    }

    override fun onStart() {
        super.onStart()
        CleanupLogger.addListener(liveListener)
    }

    override fun onStop() {
        CleanupLogger.removeListener(liveListener)
        super.onStop()
    }

    private fun reloadLog() {
        val persisted = CleanupLogger.readPersistedLog(this)
        val live = CleanupLogger.snapshot()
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
