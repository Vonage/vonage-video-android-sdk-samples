package com.tokbox.sample.basicvideochatgracefulteardown.lifecycle

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Logs every lifecycle/disconnect event this sample cares about to Logcat (tag [TAG],
 * `adb logcat -s LIFECYCLE`), an in-memory list for the Debug Log screen, and a file in
 * app-private storage. The file write is synchronous because `onTaskRemoved` can be
 * followed by process death, and an app cannot read back its own Logcat output, so
 * the file is what lets the Debug Log screen show the previous run after a swipe test.
 */
object LifecycleLogger {

    private const val TAG = "LIFECYCLE"
    private const val LOG_FILE_NAME = "lifecycle_log.txt"

    private val startTime = SystemClock.elapsedRealtime()
    private val entries = CopyOnWriteArrayList<String>()
    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()

    @Volatile
    private var logFile: File? = null

    fun init(context: Context) {
        logFile = File(context.filesDir, LOG_FILE_NAME)
    }

    fun addListener(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (String) -> Unit) {
        listeners.remove(listener)
    }

    fun log(message: String) {
        val elapsedMs = SystemClock.elapsedRealtime() - startTime
        val line = "[+${elapsedMs}ms][pid=${Process.myPid()}] $message"
        Log.w(TAG, line)
        entries.add(line)
        for (listener in listeners) {
            listener(line)
        }
        appendToFileSync(line)
    }

    /** Whatever has been logged in the current process, oldest first. */
    fun snapshot(): List<String> = entries.toList()

    /** What a *previous* process run logged, read from disk. Empty if the file does not exist yet. */
    fun readPersistedLog(context: Context): List<String> {
        val file = logFile ?: File(context.filesDir, LOG_FILE_NAME)
        if (!file.exists()) return emptyList()
        return try {
            file.readLines()
        } catch (e: IOException) {
            Log.e(TAG, "Failed to read persisted log", e)
            emptyList()
        }
    }

    fun clearPersistedLog(context: Context) {
        entries.clear()
        val file = logFile ?: File(context.filesDir, LOG_FILE_NAME)
        file.delete()
    }

    private fun appendToFileSync(line: String) {
        val file = logFile ?: return
        try {
            FileOutputStream(file, true).use { out ->
                out.write((line + "\n").toByteArray())
                out.flush()
                out.fd.sync()
            }
        } catch (e: IOException) {
            Log.e(TAG, "Failed to persist log line", e)
        }
    }
}
