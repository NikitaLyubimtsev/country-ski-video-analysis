package com.skicoach.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Профиль соревнований: старты, места, круги, лыжи и результаты гонок. */
class CompetitionStore(context: Context) {

    private val file = File(context.filesDir, "competitions.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
    private val _data = MutableStateFlow(load())
    val data: StateFlow<CompetitionData> = _data.asStateFlow()

    @Synchronized
    fun addCompetition(
        athleteId: String,
        name: String,
        level: CompetitionLevel,
        venueName: String,
        dateText: String,
        notes: String = "",
    ): Competition {
        val trimmedVenue = venueName.trim().ifBlank { "Место не указано" }
        val venue = findVenueByName(trimmedVenue) ?: Venue(UUID.randomUUID().toString(), trimmedVenue)
        val competition = Competition(
            id = UUID.randomUUID().toString(),
            athleteId = athleteId,
            name = name.trim().ifBlank { "Соревнование" },
            level = level,
            venueId = venue.id,
            dateText = dateText.trim(),
            notes = notes.trim(),
        )
        save(
            _data.value.copy(
                competitions = _data.value.competitions + competition,
                venues = if (_data.value.venues.any { it.id == venue.id }) _data.value.venues
                else _data.value.venues + venue,
            )
        )
        return competition
    }

    @Synchronized
    fun addRace(
        competitionId: String,
        courseName: String,
        terrain: CourseTerrain,
        style: SkiStyle,
        distanceKm: Float?,
        startType: StartType,
        timeText: String,
        place: Int?,
        skiName: String,
        weather: String,
        snowType: String,
        feelings: String,
        hrMax: Int?,
        hrAvg: Int?,
        notes: String = "",
    ): RaceResult {
        val data = _data.value
        val competition = data.competitions.firstOrNull { it.id == competitionId }
            ?: return RaceResult(UUID.randomUUID().toString(), competitionId)
        val course = data.courses.firstOrNull {
            it.competitionId == competitionId && it.venueId == competition.venueId &&
                it.name.equals(courseName.trim(), ignoreCase = true)
        } ?: Course(
            id = UUID.randomUUID().toString(),
            venueId = competition.venueId,
            competitionId = competitionId,
            name = courseName.trim().ifBlank { "Круг" },
            terrain = terrain,
        )
        val ski = data.skiPairs.firstOrNull { it.name.equals(skiName.trim(), ignoreCase = true) }
            ?: SkiPair(UUID.randomUUID().toString(), skiName.trim())
        val race = RaceResult(
            id = UUID.randomUUID().toString(),
            competitionId = competitionId,
            courseId = course.id,
            style = style,
            distanceKm = distanceKm,
            startType = startType,
            timeText = timeText.trim(),
            place = place,
            skiPairId = if (ski.name.isBlank()) "" else ski.id,
            weather = weather.trim(),
            snowType = snowType.trim(),
            feelings = feelings.trim(),
            hrMax = hrMax,
            hrAvg = hrAvg,
            notes = notes.trim(),
        )
        save(
            data.copy(
                courses = if (data.courses.any { it.id == course.id }) data.courses else data.courses + course,
                skiPairs = if (data.skiPairs.any { it.id == ski.id } || ski.name.isBlank()) data.skiPairs
                else data.skiPairs + ski,
                races = data.races + race,
            )
        )
        return race
    }

    fun competitionsFor(athleteId: String): List<Competition> =
        _data.value.competitions.filter { it.athleteId == athleteId }

    fun racesFor(competitionId: String): List<RaceResult> =
        _data.value.races.filter { it.competitionId == competitionId }

    fun venue(id: String): Venue? = _data.value.venues.firstOrNull { it.id == id }
    fun course(id: String): Course? = _data.value.courses.firstOrNull { it.id == id }
    fun ski(id: String): SkiPair? = _data.value.skiPairs.firstOrNull { it.id == id }
    fun coursesAt(venueId: String): List<Course> =
        _data.value.courses.filter { it.venueId == venueId }

    private fun findVenueByName(name: String): Venue? =
        _data.value.venues.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    private fun load(): CompetitionData {
        if (!file.exists()) return CompetitionData()
        return runCatching { json.decodeFromString(CompetitionData.serializer(), file.readText()) }
            .getOrDefault(CompetitionData())
    }

    private fun save(data: CompetitionData) {
        file.writeText(json.encodeToString(CompetitionData.serializer(), data))
        _data.value = data
    }
}
