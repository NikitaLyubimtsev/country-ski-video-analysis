package com.skicoach.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skicoach.AppContainer
import com.skicoach.data.Competition
import com.skicoach.data.CompetitionLevel
import com.skicoach.data.CourseTerrain
import com.skicoach.data.SkiStyle
import com.skicoach.data.StartType
import com.skicoach.ui.theme.CardBg
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.TextMuted

class CompetitionHistoryViewModel(
    private val container: AppContainer,
    val athleteId: String,
) : ViewModel() {
    val data = container.competitionStore.data

    fun addCompetition(name: String, level: CompetitionLevel, venue: String, date: String, notes: String) {
        container.competitionStore.addCompetition(athleteId, name, level, venue, date, notes)
    }

    fun addRace(
        competitionId: String, course: String, terrain: CourseTerrain, style: SkiStyle,
        distance: Float?, startType: StartType, time: String, place: Int?, ski: String,
        weather: String, snow: String, feelings: String, hrMax: Int?, hrAvg: Int?, notes: String,
    ) {
        container.competitionStore.addRace(
            competitionId, course, terrain, style, distance, startType, time, place, ski,
            weather, snow, feelings, hrMax, hrAvg, notes,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompetitionHistoryScreen(
    athleteId: String,
    onBack: () -> Unit,
) {
    val vm = appViewModel(key = "competitions-$athleteId") { CompetitionHistoryViewModel(it, athleteId) }
    val data by vm.data.collectAsStateWithLifecycle()
    val competitions = data.competitions.filter { it.athleteId == athleteId }
    var showCompetitionDialog by remember { mutableStateOf(false) }
    var raceFor by remember { mutableStateOf<Competition?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Старты и результаты") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).navigationBarsPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp, 4.dp, 20.dp, 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Button(
                    onClick = { showCompetitionDialog = true },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Color(0xFF14200A)),
                    shape = RoundedCornerShape(16.dp),
                ) { Text("Добавить соревнование", fontWeight = FontWeight.SemiBold) }
            }
            if (competitions.isEmpty()) {
                item {
                    Text(
                        "Добавьте соревнование: название, уровень, место. Потом — одну или несколько гонок с кругами, лыжами, временем и пульсом.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(competitions, key = { it.id }) { competition ->
                val venue = data.venues.firstOrNull { it.id == competition.venueId }?.name.orEmpty()
                val races = data.races.filter { it.competitionId == competition.id }
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBg, contentColor = MaterialTheme.colorScheme.onSurface),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(competition.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("${competition.level.label} · $venue${if (competition.dateText.isNotBlank()) " · ${competition.dateText}" else ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (competition.notes.isNotBlank()) Text(competition.notes, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        races.forEach { race ->
                            val course = data.courses.firstOrNull { it.id == race.courseId }
                            val ski = data.skiPairs.firstOrNull { it.id == race.skiPairId }
                            Column(Modifier.padding(top = 6.dp)) {
                                Text(
                                    listOfNotNull(
                                        race.style.label, race.distanceKm?.let { "${it} км" },
                                        race.startType.label, race.timeText.takeIf { it.isNotBlank() },
                                        race.place?.let { "$it место" },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                if (course != null) Text("Круг: ${course.name} (${course.terrain.label})", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                if (ski != null) Text("Лыжи: ${ski.name}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                val extra = listOfNotNull(
                                    race.weather.takeIf { it.isNotBlank() }?.let { "погода: $it" },
                                    race.snowType.takeIf { it.isNotBlank() }?.let { "снег: $it" },
                                    race.hrMax?.let { "HRmax $it" }, race.hrAvg?.let { "HRср $it" },
                                ).joinToString(" · ")
                                if (extra.isNotBlank()) Text(extra, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                if (race.feelings.isNotBlank()) Text("Ощущения: ${race.feelings}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                        }
                        TextButton(onClick = { raceFor = competition }) {
                            Text(if (races.isEmpty()) "Добавить гонку" else "Ещё гонка", color = Lime)
                        }
                    }
                }
            }
        }
    }

    if (showCompetitionDialog) {
        AddCompetitionDialog(
            venues = data.venues.map { it.name },
            onDismiss = { showCompetitionDialog = false },
            onSave = { name, level, venue, date, notes ->
                vm.addCompetition(name, level, venue, date, notes)
                showCompetitionDialog = false
            },
        )
    }
    raceFor?.let { competition ->
        val venue = data.venues.firstOrNull { it.id == competition.venueId }
        AddRaceDialog(
            venueName = venue?.name.orEmpty(),
            courses = data.courses.filter { it.venueId == competition.venueId }.map { it.name to it.terrain }.distinct(),
            skis = data.skiPairs.map { it.name }.filter { it.isNotBlank() },
            onDismiss = { raceFor = null },
            onSave = { args ->
                vm.addRace(competition.id, args.course, args.terrain, args.style, args.distance, args.startType, args.time, args.place, args.ski, args.weather, args.snow, args.feelings, args.hrMax, args.hrAvg, args.notes)
                raceFor = null
            },
        )
    }
}

private data class RaceForm(
    val course: String, val terrain: CourseTerrain, val style: SkiStyle, val distance: Float?,
    val startType: StartType, val time: String, val place: Int?, val ski: String,
    val weather: String, val snow: String, val feelings: String, val hrMax: Int?, val hrAvg: Int?, val notes: String,
)

@Composable
private fun ChipsRow(
    values: List<String>, selected: String, onSelected: (String) -> Unit,
) {
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { value ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelected(value) },
                label = { Text(value) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Lime.copy(alpha = 0.18f),
                    selectedLabelColor = Lime,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            )
        }
    }
}

@Composable
private fun AddCompetitionDialog(
    venues: List<String>,
    onDismiss: () -> Unit,
    onSave: (String, CompetitionLevel, String, String, String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var venue by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var level by remember { mutableStateOf(CompetitionLevel.REGIONAL) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новое соревнование") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Название") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Уровень", style = MaterialTheme.typography.labelSmall)
                ChipsRow(CompetitionLevel.entries.map { it.label }, level.label) { label ->
                    level = CompetitionLevel.entries.first { it.label == label }
                }
                OutlinedTextField(venue, { venue = it }, label = { Text("Место проведения") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (venues.isNotEmpty()) {
                    Text("Уже были:", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    ChipsRow(venues, venue) { venue = it }
                }
                OutlinedTextField(date, { date = it }, label = { Text("Дата (например 15.03.2026)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(notes, { notes = it }, label = { Text("Заметка") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank() && venue.isNotBlank()) onSave(name, level, venue, date, notes) }) { Text("Сохранить", color = Lime) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = TextMuted) } },
    )
}

@Composable
private fun AddRaceDialog(
    venueName: String,
    courses: List<Pair<String, CourseTerrain>>,
    skis: List<String>,
    onDismiss: () -> Unit,
    onSave: (RaceForm) -> Unit,
) {
    var course by remember { mutableStateOf("") }
    var terrain by remember { mutableStateOf(CourseTerrain.MIXED) }
    var style by remember { mutableStateOf(SkiStyle.CLASSIC) }
    var distance by remember { mutableStateOf("") }
    var startType by remember { mutableStateOf(StartType.INDIVIDUAL) }
    var time by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    var ski by remember { mutableStateOf("") }
    var weather by remember { mutableStateOf("") }
    var snow by remember { mutableStateOf("") }
    var feelings by remember { mutableStateOf("") }
    var hrMax by remember { mutableStateOf("") }
    var hrAvg by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Гонка · $venueName") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                OutlinedTextField(course, { course = it }, label = { Text("Круг") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (courses.isNotEmpty()) ChipsRow(courses.map { it.first }.distinct(), course) { c -> course = c; terrain = courses.firstOrNull { it.first == c }?.second ?: terrain }
                Text("Рельеф круга", style = MaterialTheme.typography.labelSmall)
                ChipsRow(CourseTerrain.entries.map { it.label }, terrain.label) { terrain = CourseTerrain.entries.first { it.label == it.label } }
                Text("Стиль", style = MaterialTheme.typography.labelSmall)
                ChipsRow(SkiStyle.entries.map { it.label }, style.label) { label -> style = SkiStyle.entries.first { it.label == label } }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(distance, { distance = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Дистанция, км") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(place, { place = it.filter(Char::isDigit) }, label = { Text("Место") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Text("Тип старта", style = MaterialTheme.typography.labelSmall)
                ChipsRow(StartType.entries.map { it.label }, startType.label) { label -> startType = StartType.entries.first { it.label == label } }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(time, { time = it }, label = { Text("Время (ч:мм:сс)") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(ski, { ski = it }, label = { Text("Пара лыж") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                if (skis.isNotEmpty()) ChipsRow(skis, ski) { ski = it }
                OutlinedTextField(weather, { weather = it }, label = { Text("Погода") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(snow, { snow = it }, label = { Text("Тип снега") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(feelings, { feelings = it }, label = { Text("Ощущения после гонки") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(hrMax, { hrMax = it.filter(Char::isDigit) }, label = { Text("Пульс max") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(hrAvg, { hrAvg = it.filter(Char::isDigit) }, label = { Text("Пульс средний") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                OutlinedTextField(notes, { notes = it }, label = { Text("Заметка") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    RaceForm(
                        course, terrain, style, distance.toFloatOrNull(), startType, time, place.toIntOrNull(),
                        ski, weather, snow, feelings, hrMax.toIntOrNull(), hrAvg.toIntOrNull(), notes,
                    )
                )
            }) { Text("Сохранить", color = Lime) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = TextMuted) } },
    )
}
