package com.skicoach.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Локальный список профилей спортсменов. */
class AthleteStore(context: Context) {

    private val file = File(context.filesDir, "athletes.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    private val _athletes = MutableStateFlow(load())
    val athletes: StateFlow<List<AthleteProfile>> = _athletes.asStateFlow()

    @Synchronized
    fun add(name: String, heightCm: Int?, weightKg: Float?, note: String = ""): AthleteProfile {
        val profile = AthleteProfile(
            id = UUID.randomUUID().toString(),
            name = name.trim().takeIf { it.isNotEmpty() } ?: "Спортсмен",
            heightCm = heightCm?.takeIf { it in 100..250 },
            weightKg = weightKg?.takeIf { it in 25f..250f },
            disciplineNote = note.trim(),
            createdAt = System.currentTimeMillis(),
        )
        save(_athletes.value + profile)
        return profile
    }

    @Synchronized
    fun update(profile: AthleteProfile) {
        save(_athletes.value.map { if (it.id == profile.id) profile else it })
    }

    @Synchronized
    fun delete(id: String) {
        save(_athletes.value.filterNot { it.id == id })
    }

    fun find(id: String?): AthleteProfile? = _athletes.value.firstOrNull { it.id == id }

    private fun load(): List<AthleteProfile> {
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(AthleteProfile.serializer()), file.readText())
        }.getOrDefault(emptyList())
    }

    private fun save(list: List<AthleteProfile>) {
        file.writeText(json.encodeToString(ListSerializer(AthleteProfile.serializer()), list))
        _athletes.value = list
    }
}

/** Выбранный профиль и условия следующего разбора (переживают перезапуск). */
class ContextStore(context: Context) {

    private val prefs = context.getSharedPreferences("analysis_context", Context.MODE_PRIVATE)
    private val _context = MutableStateFlow(load())
    val context: StateFlow<ActivityContext> = _context.asStateFlow()

    fun setEquipment(value: com.skicoach.data.Equipment) = update { it.copy(equipment = value) }
    fun setSessionType(value: SessionType) = update { it.copy(sessionType = value) }
    fun setTerrain(value: TerrainType) = update { it.copy(terrain = value) }
    fun setSlope(value: SlopeSteepness) = update { it.copy(slope = value) }

    fun selectAthlete(profile: AthleteProfile?) {
        update {
            it.copy(
                athleteId = profile?.id,
                athleteName = profile?.name.orEmpty(),
                heightCm = profile?.heightCm,
                weightKg = profile?.weightKg,
            )
        }
    }

    private fun update(transform: (ActivityContext) -> ActivityContext) {
        val next = transform(_context.value)
        _context.value = next
        prefs.edit()
            .putString("equipment", next.equipment.name)
            .putString("sessionType", next.sessionType.name)
            .putString("terrain", next.terrain.name)
            .putString("slope", next.slope.name)
            .putString("athleteId", next.athleteId)
            .putString("athleteName", next.athleteName)
            .putInt("heightCm", next.heightCm ?: 0)
            .putFloat("weightKg", next.weightKg ?: 0f)
            .apply()
    }

    private fun load(): ActivityContext {
        fun <T : Enum<T>> enumValue(name: String?, values: Array<T>, fallback: T): T =
            values.firstOrNull { it.name == name } ?: fallback
        val height = prefs.getInt("heightCm", 0).takeIf { it > 0 }
        val weight = prefs.getFloat("weightKg", 0f).takeIf { it > 0f }
        return ActivityContext(
            equipment = enumValue(prefs.getString("equipment", null), com.skicoach.data.Equipment.entries.toTypedArray(), com.skicoach.data.Equipment.SKIS),
            sessionType = enumValue(prefs.getString("sessionType", null), SessionType.entries.toTypedArray(), SessionType.TRAINING),
            terrain = enumValue(prefs.getString("terrain", null), TerrainType.entries.toTypedArray(), TerrainType.FLAT),
            slope = enumValue(prefs.getString("slope", null), SlopeSteepness.entries.toTypedArray(), SlopeSteepness.SMALL),
            athleteId = prefs.getString("athleteId", null),
            athleteName = prefs.getString("athleteName", "").orEmpty(),
            heightCm = height,
            weightKg = weight,
        )
    }
}
