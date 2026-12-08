package com.skicoach.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skicoach.AppContainer
import com.skicoach.analysis.DemoSession
import com.skicoach.data.SessionMeta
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
