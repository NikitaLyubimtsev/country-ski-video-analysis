package com.skicoach.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skicoach.AppContainer
import com.skicoach.analysis.DemoSession
import com.skicoach.data.ActivityContext
import com.skicoach.data.Equipment
import com.skicoach.data.AthleteProfile
import com.skicoach.data.SessionMeta
import com.skicoach.data.SessionType
import com.skicoach.data.SlopeSteepness
import com.skicoach.data.TerrainType
import com.skicoach.data.Technique
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeViewModel(private val container: AppContainer) : ViewModel() {

    private val _sessions = MutableStateFlow<List<SessionMeta>>(emptyList())
    val sessions: StateFlow<List<SessionMeta>> = _sessions.asStateFlow()
    val activity: StateFlow<ActivityContext> = container.contextStore.context
    val athletes: StateFlow<List<AthleteProfile>> = container.athleteStore.athletes

    fun setEquipment(value: Equipment) = container.contextStore.setEquipment(value)
    fun setSessionType(value: SessionType) = container.contextStore.setSessionType(value)
    fun setTerrain(value: TerrainType) = container.contextStore.setTerrain(value)
    fun setSlope(value: SlopeSteepness) = container.contextStore.setSlope(value)
    fun selectAthlete(profile: AthleteProfile?) = container.contextStore.selectAthlete(profile)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _sessions.value = withContext(Dispatchers.IO) { container.sessionStore.listMetas() }
        }
    }

    fun createDemo(technique: Technique, onReady: (String) -> Unit) {
        viewModelScope.launch {
            val session = DemoSession.build(technique)
            withContext(Dispatchers.IO) { container.sessionStore.save(session) }
            refresh()
            onReady(session.id)
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.sessionStore.delete(id) }
            refresh()
        }
    }
}
