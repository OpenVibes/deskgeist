package com.openvibes.deskgeist

import android.app.Application

class DeskgeistApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notify.channels(this)
    }
}
