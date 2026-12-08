package com.skicoach.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skicoach.AppContainer
import com.skicoach.data.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MultiResultViewModel(
    container: AppContainer,
    ids: List<String>,
) : ViewModel() {

    private val _sessions = MutableStateFlow<List<Session>>(emptyList())
    val sessions: StateFlow<List<Session>> = _sessions.asStateFlow()

    init {
        viewModelScope.launch {
            _sessions.value = withContext(Dispatchers.IO) {
                ids.mapNotNull { container.sessionStore.load(it) }
            }
        }
    }
}
