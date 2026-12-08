package com.skicoach.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skicoach.AppContainer
import com.skicoach.analysis.DeepSeekCoach
import com.skicoach.data.AiMode
import com.skicoach.data.ChatSettings
import com.skicoach.data.SessionMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HistoryViewModel(private val container: AppContainer) : ViewModel() {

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

    fun delete(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.sessionStore.delete(id) }
            refresh()
        }
    }
}

sealed interface BalanceUiState {
    data object Idle : BalanceUiState
    data object Checking : BalanceUiState
    data class Ready(val available: Boolean, val text: String) : BalanceUiState
    data class Failed(val message: String) : BalanceUiState
}

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val settings: StateFlow<ChatSettings> = container.settingsStore.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ChatSettings(),
    )

    private val _balance = MutableStateFlow<BalanceUiState>(BalanceUiState.Idle)
    val balance: StateFlow<BalanceUiState> = _balance.asStateFlow()

    fun setApiKey(value: String) = viewModelScope.launch { container.settingsStore.setApiKey(value) }

    fun setModel(value: String) = viewModelScope.launch { container.settingsStore.setModel(value) }

    fun setAiMode(value: AiMode) = viewModelScope.launch { container.settingsStore.setAiMode(value) }

    fun setUseAi(value: Boolean) = viewModelScope.launch { container.settingsStore.setUseAiCoach(value) }

    fun setFps(value: Float) = viewModelScope.launch { container.settingsStore.setFps(value) }

    fun setUseGpu(value: Boolean) = viewModelScope.launch { container.settingsStore.setUseGpu(value) }

    fun checkBalance(apiKey: String) {
        if (apiKey.isBlank()) {
            _balance.value = BalanceUiState.Failed("Сначала вставьте API-ключ.")
            return
        }
        viewModelScope.launch {
            _balance.value = BalanceUiState.Checking
            try {
                val info = withContext(Dispatchers.IO) { DeepSeekCoach().checkBalance(apiKey) }
                _balance.value = BalanceUiState.Ready(info.available, info.text)
            } catch (e: Exception) {
                _balance.value = BalanceUiState.Failed(e.message ?: "Не удалось проверить ключ.")
            }
        }
    }

    fun clearAll(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { container.sessionStore.deleteAll() }
            container.settingsStore.reset()
            onDone()
        }
    }
}
