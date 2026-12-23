package dev.darknet

import android.app.Application

class DarkNetApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ShizukuBridge.init(this)
    }
}
