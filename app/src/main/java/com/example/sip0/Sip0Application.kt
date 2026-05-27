package com.example.sip0

import android.app.Application
import com.example.sip0.app.AppContainer

class Sip0Application : Application() {
    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
    }
}
