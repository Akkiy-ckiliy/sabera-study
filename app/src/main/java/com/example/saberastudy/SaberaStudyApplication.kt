package com.example.saberastudy

import android.app.Application
import android.util.Log
import app.jigglass.glass.GlassesSDK
import app.jigglass.glass.SdkActivityHost

class SaberaStudyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        GlassesSDK.setLogger { tag, msg -> Log.d("SaberaSDK/$tag", msg) }
        // SDK 1.3.1 画面取得（captureScreenshot）を利用するための必須設定
        GlassesSDK.setProd(false)
        GlassesSDK.setSubscribeDeviceLogOnConnect(true)
        GlassesSDK.setDevicePersistence(SharedPrefsDevicePersistence(this))
        SdkActivityHost.showBleDeviceSelectionDialog = null
    }
}
