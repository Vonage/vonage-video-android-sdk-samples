package com.tokbox.sample.basicvideochatgracefulteardown.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.tokbox.sample.basicvideochatgracefulteardown.R
import com.tokbox.sample.basicvideochatgracefulteardown.lifecycle.LifecycleSettings

/**
 * Join screen: room/user name, Join button, and the demo switches from
 * [LifecycleSettings] for comparing the `onDestroy()` path and the foreground-service
 * mode. `onTaskRemoved()` always disconnects and isn't one of these switches.
 */
class JoinActivity : AppCompatActivity() {

    private lateinit var roomNameInput: EditText
    private lateinit var userNameInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_join)

        roomNameInput = findViewById(R.id.room_name_input)
        userNameInput = findViewById(R.id.user_name_input)
        roomNameInput.setText(getString(R.string.default_room_name))
        userNameInput.setText(getString(R.string.default_user_name))

        bindSwitch(
            R.id.switch_disconnect_on_destroy,
            LifecycleSettings::isDisconnectOnDestroyEnabled,
            LifecycleSettings::setDisconnectOnDestroyEnabled
        )
        bindSwitch(
            R.id.switch_foreground_service,
            LifecycleSettings::isForegroundServiceEnabled,
            LifecycleSettings::setForegroundServiceEnabled
        )

        findViewById<Button>(R.id.join_button).setOnClickListener { requestPermissionsThenJoin() }
        findViewById<Button>(R.id.debug_log_button).setOnClickListener {
            startActivity(Intent(this, DebugLogActivity::class.java))
        }
    }

    private fun bindSwitch(
        id: Int,
        getter: (Context) -> Boolean,
        setter: (Context, Boolean) -> Unit
    ) {
        findViewById<Switch>(id).apply {
            isChecked = getter(this@JoinActivity)
            setOnCheckedChangeListener { _, checked -> setter(this@JoinActivity, checked) }
        }
    }

    private fun requestPermissionsThenJoin() {
        val needed = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            goToCallScreen()
        } else {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), PERMISSIONS_REQUEST_CODE)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSIONS_REQUEST_CODE &&
            grantResults.isNotEmpty() &&
            grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        ) {
            goToCallScreen()
        }
    }

    private fun goToCallScreen() {
        startActivity(
            Intent(this, CallActivity::class.java).apply {
                putExtra(CallActivity.EXTRA_ROOM_NAME, roomNameInput.text.toString())
                putExtra(CallActivity.EXTRA_USER_NAME, userNameInput.text.toString())
            }
        )
    }

    companion object {
        private const val PERMISSIONS_REQUEST_CODE = 100
    }
}
