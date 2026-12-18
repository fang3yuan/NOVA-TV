package com.novatv.app

import android.app.Application
import com.novatv.app.di.AppContainer

class NovaTvApplication : Application() {
    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
        appContainer.beginStartupInitialization()
    }
}
