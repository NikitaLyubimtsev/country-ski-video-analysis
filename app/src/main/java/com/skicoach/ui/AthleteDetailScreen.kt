package com.skicoach.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skicoach.AppContainer
import com.skicoach.data.SessionMeta
import com.skicoach.ui.theme.CardBg
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.TextMuted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.skicoach.util.formatShortDate

class AthleteDetailViewModel(
    container: AppContainer,
    private val athleteId: String,
) : ViewModel() {
    val athlete = container.athleteStore.athletes
    val competitionData = container.competitionStore.data
    private val _sessions = MutableStateFlow<List<SessionMeta>>(emptyList())
    val sessions: StateFlow<List<SessionMeta>> = _sessions

    init {
        _sessions.value = container.sessionStore.listMetas().filter { it.athleteId == athleteId }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AthleteDetailScreen(
    athleteId: String,
    onBack: () -> Unit,
    onOpenSession: (String) -> Unit,
    onOpenCompetitions: (String) -> Unit,
) {
    val viewModel = appViewModel(key = "athlete-detail-$athleteId") { AthleteDetailViewModel(it, athleteId) }
    val athletes by viewModel.athlete.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val data by viewModel.competitionData.collectAsStateWithLifecycle()
    val athlete = athletes.firstOrNull { it.id == athleteId }
    val competitions = data.competitions.filter { it.athleteId == athleteId }
    val raceCount = data.races.count { race -> competitions.any { it.id == race.competitionId } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(athlete?.name ?: "Спортсмен") },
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
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBg, contentColor = MaterialTheme.colorScheme.onSurface),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        val params = buildList {
                            athlete?.heightCm?.let { add("рост $it см") }
                            athlete?.weightKg?.let { add("вес ${it.toInt()} кг") }
                            athlete?.bmi?.let { add("ИМТ ${"%.1f".format(it)}") }
                        }
                        Text(
                            if (params.isEmpty()) "Рост и вес не указаны" else params.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (!athlete?.disciplineNote.isNullOrBlank()) {
                            Text(athlete?.disciplineNote.orEmpty(), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        }
                        Text(
                            "Разборов: ${sessions.size} · стартов: ${competitions.size} · гонок: $raceCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = Lime,
                        )
                    }
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Результаты стартов", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onOpenCompetitions(athleteId) }) {
                        Text("Все старты →", color = Lime)
                    }
                }
            }
            if (competitions.isEmpty()) {
                item {
                    Text(
                        "Соревнований пока нет. Добавьте старт, круги, лыжи и результаты гонок.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(competitions.sortedByDescending { it.dateText }, key = { "comp-${it.id}" }) { competition ->
                    val races = data.races.filter { it.competitionId == competition.id }
                    val venue = data.venues.firstOrNull { it.id == competition.venueId }?.name.orEmpty()
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBg, contentColor = MaterialTheme.colorScheme.onSurface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().clickable { onOpenCompetitions(athleteId) },
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(competition.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("${competition.level.label} · $venue · ${competition.dateText}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (races.isNotEmpty()) {
                                Text(
                                    races.joinToString("; ") { race ->
                                        listOfNotNull(
                                            race.style.label,
                                            race.distanceKm?.let { "$it км" },
                                            race.timeText.takeIf { it.isNotBlank() },
                                            race.place?.let { "$it место" },
                                        ).joinToString(" ")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextMuted,
                                )
                            } else {
                                Text("Гонок пока нет", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            }
                        }
                    }
                }
            }

            item {
                Text("История разборов", style = MaterialTheme.typography.titleMedium)
            }
            if (sessions.isEmpty()) {
                item {
                    Text(
                        "Разборов этого спортсмена пока нет. Выберите его профиль перед анализом видео.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(sessions, key = { "session-${it.id}" }) { session ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBg, contentColor = MaterialTheme.colorScheme.onSurface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().clickable { onOpenSession(session.id) },
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(session.technique.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${session.sessionType.label} · ${formatShortDate(session.createdAt)} · ${session.topFinding}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text("${session.score}", color = Lime, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
