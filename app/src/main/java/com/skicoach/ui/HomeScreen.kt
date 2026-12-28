package com.skicoach.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skicoach.SkiCoachApp
import com.skicoach.data.CameraView
import com.skicoach.data.Equipment
import com.skicoach.data.SessionType
import com.skicoach.data.SlopeSteepness
import com.skicoach.data.TerrainType
import com.skicoach.data.SessionMeta
import com.skicoach.data.Technique
import com.skicoach.ui.components.SectionTitle
import com.skicoach.ui.theme.CardAlt
import com.skicoach.ui.theme.CardBg
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.TextMuted
import com.skicoach.util.formatShortDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    onRecord: (Technique, CameraView) -> Unit,
    onImported: (Technique, CameraView, String) -> Unit,
    onStartMulti: (Technique, List<CameraView>, Boolean) -> Unit,
    onSample: (String) -> Unit,
    onOpenSession: (String) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAthletes: () -> Unit,
) {
    val viewModel = appViewModel { HomeViewModel(it) }
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val activity by viewModel.activity.collectAsStateWithLifecycle()
    val athletes by viewModel.athletes.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    var technique by rememberSaveable { mutableStateOf(Technique.CLASSIC_DIAGONAL) }
    var selectedViews by remember { mutableStateOf(listOf(CameraView.SIDE)) }
    var importing by remember { mutableStateOf(false) }
    var sampleLoading by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                val file = copyToAppStorage(context, uri)
                importing = false
                if (file != null) {
                    onImported(technique, selectedViews.first(), file.absolutePath)
                } else {
                    Toast.makeText(context, "Не удалось открыть видео", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
        androidx.compose.foundation.lazy.LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 20.dp, end = 20.dp, top = 16.dp, bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Лыжный тренер",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            "AI-разбор техники лыжных ходов",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = "Настройки",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item { HeroCard() }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Выберите ход",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Technique.entries.forEach { item ->
                            FilterChip(
                                selected = technique == item,
                                onClick = { technique = item },
                                label = { Text(item.short) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Lime.copy(alpha = 0.18f),
                                    selectedLabelColor = Lime,
                                    containerColor = CardBg,
                                ),
                            )
                        }
                    }
                    Text(
                        text = technique.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Спортсмен и условия", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = activity.athleteId == null,
                            onClick = { viewModel.selectAthlete(null) },
                            label = { Text("Без профиля") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Lime.copy(alpha = 0.18f),
                                selectedLabelColor = Lime,
                                containerColor = CardBg,
                            ),
                        )
                        athletes.forEach { athlete ->
                            FilterChip(
                                selected = activity.athleteId == athlete.id,
                                onClick = { viewModel.selectAthlete(athlete) },
                                label = { Text(athlete.name) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Lime.copy(alpha = 0.18f),
                                    selectedLabelColor = Lime,
                                    containerColor = CardBg,
                                ),
                            )
                        }
                    }
                    if (activity.athleteName.isNotBlank()) {
                        val parts = buildList {
                            activity.heightCm?.let { add("рост $it см") }
                            activity.weightKg?.let { add("вес ${it.roundToInt()} кг") }
                            activity.bmi?.let { add("ИМТ ${"%.1f".format(it)}") }
                        }
                        Text(
                            if (parts.isEmpty()) "Профиль без роста и веса" else parts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onOpenAthletes) { Text("Профили спортсменов →", color = Lime) }

                    Text("Что анализируем", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Equipment.entries.forEach { equipment ->
                            FilterChip(
                                selected = activity.equipment == equipment,
                                onClick = { viewModel.setEquipment(equipment) },
                                label = { Text(equipment.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Lime.copy(alpha = 0.18f),
                                    selectedLabelColor = Lime,
                                    containerColor = CardBg,
                                ),
                            )
                        }
                    }
                    Text("Тип занятия", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SessionType.entries.forEach { type ->
                            FilterChip(
                                selected = activity.sessionType == type,
                                onClick = { viewModel.setSessionType(type) },
                                label = { Text(type.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Lime.copy(alpha = 0.18f),
                                    selectedLabelColor = Lime,
                                    containerColor = CardBg,
                                ),
                            )
                        }
                    }
                    Text("Рельеф", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TerrainType.entries.forEach { terrain ->
                            FilterChip(
                                selected = activity.terrain == terrain,
                                onClick = { viewModel.setTerrain(terrain) },
                                label = { Text(terrain.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Lime.copy(alpha = 0.18f),
                                    selectedLabelColor = Lime,
                                    containerColor = CardBg,
                                ),
                            )
                        }
                    }
                    if (activity.terrain != TerrainType.FLAT) {
                        Text("Крутизна", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SlopeSteepness.entries.forEach { slope ->
                                FilterChip(
                                    selected = activity.slope == slope,
                                    onClick = { viewModel.setSlope(slope) },
                                    label = { Text(slope.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Lime.copy(alpha = 0.18f),
                                        selectedLabelColor = Lime,
                                        containerColor = CardBg,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ракурс съёмки", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CameraView.entries.forEach { item ->
                            val selected = item in selectedViews
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedViews = when {
                                        selected && selectedViews.size > 1 -> selectedViews - item
                                        selected -> selectedViews
                                        else -> CameraView.entries.filter {
                                            it in selectedViews || it == item
                                        }
                                    }
                                },
                                label = { Text(item.short) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Lime.copy(alpha = 0.18f),
                                    selectedLabelColor = Lime,
                                    containerColor = CardBg,
                                ),
                            )
                        }
                    }
                    Text(
                        text = if (selectedViews.size > 1) {
                            "Выбрано ${selectedViews.size} ракурса: " +
                                selectedViews.joinToString(", ") { it.short.lowercase() } +
                                ". Для каждого нужно своё видео."
                        } else {
                            selectedViews.first().hint
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            if (selectedViews.size > 1) {
                                onStartMulti(technique, selectedViews, true)
                            } else {
                                onRecord(technique, selectedViews.first())
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Lime,
                            contentColor = Color(0xFF14200A),
                        ),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Icon(Icons.Rounded.Videocam, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (selectedViews.size > 1) "Снять ${selectedViews.size} ракурса" else "Снять видео",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            if (selectedViews.size > 1) {
                                onStartMulti(technique, selectedViews, false)
                            } else {
                                picker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = RoundedCornerShape(18.dp),
                        enabled = !importing,
                    ) {
                        if (importing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Копируем видео…")
                        } else {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Text(if (selectedViews.size > 1) "Импорт по ракурсам" else "Импорт из галереи")
                        }
                    }
                    TextButton(
                        onClick = { viewModel.createDemo(technique) { id -> onOpenSession(id) } },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Lime)
                        Spacer(Modifier.width(8.dp))
                        Text("Посмотреть демо-разбор", color = Lime)
                    }
                    TextButton(
                        onClick = {
                            sampleLoading = true
                            scope.launch {
                                val file = withContext(Dispatchers.IO) { copySampleAsset(context) }
                                sampleLoading = false
                                if (file != null) {
                                    onSample(file.absolutePath)
                                } else {
                                    Toast.makeText(context, "Не удалось открыть пример", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !sampleLoading,
                    ) {
                        if (sampleLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = TextMuted,
                            )
                        } else {
                            Icon(Icons.Rounded.Videocam, contentDescription = null, tint = TextMuted)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("Разобрать пример видео (конёк V2)", color = TextMuted)
                    }
                    Text(
                        text = "Пример: Cactus26, CC BY-SA 3.0, Wikimedia Commons",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Последние разборы", modifier = Modifier.weight(1f))
                    if (sessions.isNotEmpty()) {
                        TextButton(onClick = onOpenHistory) {
                            Text("Все", color = Lime)
                        }
                    }
                }
            }

            if (sessions.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBg),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(
                            text = "Здесь появятся разборы. Снимите видео или откройте демо-разбор, " +
                                "чтобы увидеть, как это работает.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp),
                        )
                    }
                }
            } else {
                items(sessions.take(3).size) { index ->
                    val session = sessions[index]
                    SessionCard(meta = session, onClick = { onOpenSession(session.id) })
                }
            }

            item {
                Text(
                    text = "Разбор строится по видео и является подсказкой для тренировок, " +
                        "а не медицинским заключением.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun HeroCard() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                brush = Brush.linearGradient(listOf(Color(0xFF27371A), CardAlt)),
                shape = RoundedCornerShape(26.dp),
            )
            .padding(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "Снимите лыжника — получите разбор ошибок",
                style = MaterialTheme.typography.titleLarge,
                color = Color(0xFFF2FBE0),
            )
            Text(
                "Съёмка сбоку, всё тело в кадре. Разбор появится через 20–60 секунд.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFC9D6B8),
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StepBadge("1", "Снимите")
                StepBadge("2", "Дождитесь")
                StepBadge("3", "Исправьте")
            }
        }
    }
}

@Composable
private fun StepBadge(number: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .background(Lime, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                number,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF14200A),
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFD7E3C6),
        )
    }
}

@Composable
private fun SessionCard(meta: SessionMeta, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(Color(0xFF26301B), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = meta.score.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    color = Lime,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        meta.technique.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (meta.source == "demo") {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "демо",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    meta.topFinding,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    formatShortDate(meta.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private suspend fun copySampleAsset(context: Context): File? =
    withContext(Dispatchers.IO) {
        runCatching {
            val app = context.applicationContext as SkiCoachApp
            val target = app.container.sessionStore.newVideoFile("sample")
            context.assets.open("sample_skate_v2.mp4").use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target
        }.getOrNull()
    }

private suspend fun copyToAppStorage(context: Context, uri: Uri): File? =
    withContext(Dispatchers.IO) {
        runCatching {
            val app = context.applicationContext as SkiCoachApp
            val target = app.container.sessionStore.newVideoFile("import")
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Нет доступа к видео")
            target
        }.getOrNull()
    }
