package com.tokbox.sample.basicvideochatgracefulteardown.cleanup

import android.content.Context
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Single sink for every lifecycle/disconnect event this sample cares about.
 *
 * Every line goes to:
 *  - Logcat under tag [TAG], so it can be captured with `adb logcat -s CLEANUP`
 *    even if the debug panel was never opened,
 *  - an in-memory list, for the debug panel while the process is alive,
 *  - a small file in app-private storage, appended to synchronously so a
 *    line written from `onTaskRemoved` right before the process is killed is
 *    not lost, and so the debug panel can show what happened on the *previous*
 *    run after the app is relaunched (a swipe test is otherwise unobservable).
 *
 * Why not just `Log.d(TAG, ...)`?
 *
 * Logcat is a system-wide buffer, so it alone would be enough for
 * `adb logcat -s CLEANUP` to show every line, including the one logged
 * right before a swipe kills the process. It is not enough for the in-app
 * Debug Log screen, which is the whole point of this sample: an app cannot
 * read back its own Logcat output, because `READ_LOGS` has not been
 * grantable to normal apps since Android 4.1. So the only way for this
 * sample to show "what happened right before the last swipe" *on-device*,
 * without `adb`, is to have written it to a file first, synchronously,
 * before `onTaskRemoved` returns and the process can die mid-write. That
 * disk write, plus the live in-memory feed the Debug Log screen subscribes
 * to while the process is alive, is what `Log.d` alone cannot provide.
 */
object CleanupLogger {

    private const val TAG = "CLEANUP"
    private const val LOG_FILE_NAME = "cleanup_log.txt"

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
