package com.skicoach.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skicoach.AppContainer
import com.skicoach.data.Session
import com.skicoach.data.SessionMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ResultViewModel(
    private val container: AppContainer,
    private val sessionId: String,
) : ViewModel() {

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    private val _candidates = MutableStateFlow<List<SessionMeta>>(emptyList())
    val candidates: StateFlow<List<SessionMeta>> = _candidates.asStateFlow()

    private val _reference = MutableStateFlow<Session?>(null)
    val reference: StateFlow<Session?> = _reference.asStateFlow()

    init {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { container.sessionStore.load(sessionId) }
            _session.value = loaded
            if (loaded != null) {
                _candidates.value = withContext(Dispatchers.IO) {
                    container.sessionStore.listMetas()
                        .filter { it.technique == loaded.technique && it.id != loaded.id }
                }
            }
        }
    }

    fun selectReference(id: String) {
        viewModelScope.launch {
            _reference.value = withContext(Dispatchers.IO) { container.sessionStore.load(id) }
        }
    }

    fun clearReference() {
        _reference.value = null
    }
}
