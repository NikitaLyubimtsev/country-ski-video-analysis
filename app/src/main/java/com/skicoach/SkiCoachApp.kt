package com.skicoach

import android.app.Application
import com.skicoach.analysis.AnalysisPipeline
import com.skicoach.data.SessionStore
import com.skicoach.data.SettingsStore

class AppContainer(application: Application) {
    val appContext: android.content.Context = application.applicationContext
    val sessionStore = SessionStore(application)
    val settingsStore = SettingsStore(application)
    val pipeline = AnalysisPipeline(application, sessionStore)
}

class SkiCoachApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
