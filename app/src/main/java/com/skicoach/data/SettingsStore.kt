package com.skicoach.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "ski_coach_settings")

data class ChatSettings(
    val apiKey: String = "",
    val model: String = DEFAULT_MODEL,
    val useAiCoach: Boolean = true,
    val aiMode: AiMode = AiMode.QUICK,
    val fps: Float = 10f,
    val useGpu: Boolean = false,
    val seenIntro: Boolean = false,
) {
    companion object {
        const val DEFAULT_MODEL = "deepseek-flash"
    }
}

class SettingsStore(private val context: Context) {

    private object Keys {
        val API_KEY = stringPreferencesKey("deepseek_api_key")
        val MODEL = stringPreferencesKey("deepseek_model")
        val AI_MODE = stringPreferencesKey("ai_mode")
        val USE_AI = booleanPreferencesKey("use_ai_coach")
        val FPS = floatPreferencesKey("analysis_fps")
        val USE_GPU = booleanPreferencesKey("pose_gpu")
        val SEEN_INTRO = booleanPreferencesKey("seen_intro")
    }

    val settings: Flow<ChatSettings> = context.settingsDataStore.data.map { prefs ->
        ChatSettings(
            apiKey = prefs[Keys.API_KEY].orEmpty(),
            model = prefs[Keys.MODEL]?.takeIf { it.isNotBlank() } ?: ChatSettings.DEFAULT_MODEL,
            useAiCoach = prefs[Keys.USE_AI] ?: true,
            aiMode = prefs[Keys.AI_MODE]
                ?.let { name -> runCatching { AiMode.valueOf(name) }.getOrNull() }
                ?: AiMode.QUICK,
            fps = prefs[Keys.FPS] ?: 10f,
            useGpu = prefs[Keys.USE_GPU] ?: false,
            seenIntro = prefs[Keys.SEEN_INTRO] ?: false,
        )
    }

    suspend fun setApiKey(value: String) {
        context.settingsDataStore.edit { it[Keys.API_KEY] = value.trim() }
    }

    suspend fun setModel(value: String) {
        context.settingsDataStore.edit { it[Keys.MODEL] = value.trim() }
    }

    suspend fun setAiMode(value: AiMode) {
        context.settingsDataStore.edit { it[Keys.AI_MODE] = value.name }
    }

    suspend fun setUseAiCoach(value: Boolean) {
        context.settingsDataStore.edit { it[Keys.USE_AI] = value }
    }

    suspend fun setFps(value: Float) {
        context.settingsDataStore.edit { it[Keys.FPS] = value.coerceIn(4f, 15f) }
    }

    suspend fun setUseGpu(value: Boolean) {
        context.settingsDataStore.edit { it[Keys.USE_GPU] = value }
    }

    suspend fun setSeenIntro(value: Boolean) {
        context.settingsDataStore.edit { it[Keys.SEEN_INTRO] = value }
    }

    suspend fun reset() {
        context.settingsDataStore.edit { it.clear() }
    }
}
