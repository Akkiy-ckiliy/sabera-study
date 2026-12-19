package com.example.saberastudy

import android.app.Application
import android.util.Log
import app.jigglass.glass.GlassesSDK
import app.jigglass.glass.SdkActivityHost
import java.util.ArrayDeque

class SaberaStudyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        GlassesSDK.setLogger { tag, msg ->
            if (!(tag == "DeviceLog" && msg.startsWith("notify:"))) {
                Log.d("SaberaSDK/$tag", msg)
            }
            recordSdkLog(tag, msg)
        }
        // SDK 1.3.1 画面取得（captureScreenshot）を利用するための必須設定
        GlassesSDK.setProd(false)
        GlassesSDK.setSubscribeDeviceLogOnConnect(true)
        GlassesSDK.setDevicePersistence(SharedPrefsDevicePersistence(this))
        SdkActivityHost.showBleDeviceSelectionDialog = null
    }

    companion object {
        private val logLock = Any()
        private val recentNonNotifyLogs = ArrayDeque<String>(24)

        @Volatile
        var isGlassDisplayAsleep: Boolean = false
            private set

        @Volatile
        var hasReceivedAnyDeviceLog: Boolean = false
            private set

        private fun recordSdkLog(tag: String, msg: String) {
            val trimmed = msg.trim()
            if (trimmed.isEmpty()) return
            if (tag == "DeviceLog") {
                hasReceivedAnyDeviceLog = true
                if (trimmed.startsWith("notify:")) return
                when {
                    trimmed.contains("panel power off") ||
                        trimmed.contains("display blanking on") ||
                        trimmed.contains("Enter S1") -> {
                        isGlassDisplayAsleep = true
                    }

                    trimmed.contains("panel power on") ||
                        trimmed.contains("display blanking off") ||
                        trimmed.contains("display_composer_post") ||
                        trimmed.contains("Exit S1") -> {
                        isGlassDisplayAsleep = false
                    }
                }
            }
            synchronized(logLock) {
                if (recentNonNotifyLogs.size >= 20) {
                    recentNonNotifyLogs.removeFirst()
                }
                recentNonNotifyLogs.addLast("[$tag] $trimmed")
            }
        }

        fun snapshotRecentLogs(): List<String> = synchronized(logLock) {
            recentNonNotifyLogs.toList()
        }
    }
}
