package com.example.saberastudy

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import app.jigglass.ble.BleCompanionDeviceService
import app.jigglass.ble.BleDeviceSelector
import app.jigglass.glass.SdkActivityHost
import app.jigglass.glass.getGlassManager
import com.example.saberastudy.audio.AudioStudyEngine
import com.example.saberastudy.sabera.SaberaGateway
import com.example.saberastudy.ui.StudyScreen
import com.example.saberastudy.ui.StudyViewModel
import com.example.saberastudy.voice.VoiceAnswerEngine
import kotlinx.coroutines.MainScope

class MainActivity : ComponentActivity() {

    private lateinit var deviceSelector: BleDeviceSelector
    private lateinit var viewModel: StudyViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        deviceSelector = BleDeviceSelector(this)
        SdkActivityHost.showBleDeviceSelectionDialog = { _: Context, callback: (String?) -> Unit ->
            deviceSelector.showDialog(scope = lifecycleScope, singleTarget = false, callback = callback)
        }

        BleCompanionDeviceService.connectToLastDevice(this)
        requestBlePermissionsIfNeeded()

        val manager = getGlassManager(applicationContext)
        val gateway = SaberaGateway(manager = manager, scope = lifecycleScope)
        val voiceEngine = VoiceAnswerEngine(applicationContext)
        val audioEngine = AudioStudyEngine(applicationContext)
        viewModel = StudyViewModel(
            gateway = gateway,
            voiceEngine = voiceEngine,
            audioEngine = audioEngine,
            scope = lifecycleScope,
        )

        setContent {
            MaterialTheme {
                StudyScreen(
                    viewModel = viewModel,
                    onConnectClick = { viewModel.connectGlass(this) },
                    onRequestAudioPermission = { requestAudioPermissionIfNeeded() },
                )
            }
        }
    }

    override fun onDestroy() {
        SdkActivityHost.showBleDeviceSelectionDialog = null
        if (::viewModel.isInitialized) {
            viewModel.onDestroy()
        }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    @Deprecated("Use Activity Result API", ReplaceWith("registerForActivityResult(...)"))
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (deviceSelector.onActivityResult(requestCode, resultCode, data, MainScope())) return
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun requestBlePermissionsIfNeeded() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            add(Manifest.permission.RECORD_AUDIO)
        }.toTypedArray()
        if (perms.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) {
            @Suppress("DEPRECATION")
            requestPermissions(perms, REQUEST_PERMISSIONS)
        }
    }

    private fun requestAudioPermissionIfNeeded() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            @Suppress("DEPRECATION")
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO_PERMISSION)
        }
    }

    private companion object {
        const val REQUEST_PERMISSIONS = 1001
        const val REQUEST_AUDIO_PERMISSION = 1002
    }
}
