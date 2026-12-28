package com.skicoach

import android.app.Application
import com.skicoach.analysis.AnalysisPipeline
import com.skicoach.data.AthleteStore
import com.skicoach.data.CompetitionStore
import com.skicoach.data.ContextStore
import com.skicoach.data.SessionStore
import com.skicoach.data.SettingsStore

class AppContainer(application: Application) {
    val appContext: android.content.Context = application.applicationContext

    /** Черновик мультиракурсного разбора (2–3 видео одного спортсмена). */
    var multiViewDraft: com.skicoach.data.MultiViewDraft? = null

    /** id дочерних разборов последней мультиракурсной сессии. */
    var lastMultiSessionIds: List<String> = emptyList()
    val sessionStore = SessionStore(application)
    val athleteStore = AthleteStore(application)
    val contextStore = ContextStore(application)
    val competitionStore = CompetitionStore(application)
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
