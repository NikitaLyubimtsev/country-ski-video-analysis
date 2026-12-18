package com.skicoach.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skicoach.analysis.DeepSeekPricing
import com.skicoach.analysis.ReferenceProfiles
import com.skicoach.analysis.TechniqueHighlights
import com.skicoach.data.AiMode
import com.skicoach.data.ActivityContext
import com.skicoach.data.AiUsage
import com.skicoach.data.Finding
import com.skicoach.data.Session
import com.skicoach.data.Severity
import com.skicoach.ui.components.BiomechCard
import com.skicoach.ui.components.BodyAnalysisCard
import com.skicoach.ui.components.MetricChartCard
import com.skicoach.ui.components.MetricTile
import com.skicoach.ui.components.ReferenceCard
import com.skicoach.ui.components.ScoreRing
import com.skicoach.ui.components.SectionTitle
import com.skicoach.ui.components.SessionCard
import com.skicoach.ui.components.SeverityPill
import com.skicoach.ui.components.VideoWithPose
import com.skicoach.ui.components.severityColor
import com.skicoach.ui.components.severityLabel
import com.skicoach.ui.theme.CardBg
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.TextMuted
import com.skicoach.util.formatDate
import com.skicoach.util.formatDuration
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(
    sessionId: String,
    onBack: () -> Unit,
    onHome: () -> Unit,
) {
    val viewModel = appViewModel(key = "result-$sessionId") { ResultViewModel(it, sessionId) }
    val session by viewModel.session.collectAsStateWithLifecycle()
    val candidates by viewModel.candidates.collectAsStateWithLifecycle()
    val reference by viewModel.reference.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var seekTo by remember { mutableLongStateOf(-1L) }
    var showSkeleton by rememberSaveable { mutableStateOf(true) }
    var showReferenceDialog by remember { mutableStateOf(false) }
    var videoViewRotation by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Разбор") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    val current = session
                    if (current != null) {
                        IconButton(onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, buildShareText(current))
                            }
                            context.startActivity(Intent.createChooser(intent, "Поделиться разбором"))
                        }) {
                            Icon(Icons.Rounded.Share, contentDescription = "Поделиться")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        val current = session
        if (current == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = Lime)
            }
            return@Scaffold
        }

        val linkHighlights = remember(current.id) { TechniqueHighlights.forSession(current) }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item { ActivitySummaryCard(current.activity) }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val hasVideo = current.videoPath?.let { File(it).exists() } == true
                    if (hasVideo) {
                        val ratio = if (current.videoWidth > 0 && current.videoHeight > 0) {
                            current.videoWidth.toFloat() / current.videoHeight
                        } else {
                            16f / 9f
                        }
                        val quarterTurn = videoViewRotation == 90 || videoViewRotation == 270
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(if (quarterTurn) 1f / ratio else ratio)
                                .clip(RoundedCornerShape(20.dp)),
                        ) {
                            val childWidth = if (quarterTurn) maxHeight else maxWidth
                            val childHeight = if (quarterTurn) maxWidth else maxHeight
                            Box(
                                modifier = Modifier
                                    .size(childWidth, childHeight)
                                    .align(Alignment.Center)
                                    .graphicsLayer { rotationZ = videoViewRotation.toFloat() },
                            ) {
                                VideoWithPose(
                                    videoPath = current.videoPath!!,
                                    pose = current.pose,
                                    videoWidth = current.videoWidth,
                                    videoHeight = current.videoHeight,
                                    seekTo = seekTo.takeIf { it >= 0 },
                                    showSkeleton = showSkeleton,
                                    onSeekConsumed = { seekTo = -1L },
                                    highlights = linkHighlights,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Скелет поверх видео",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                videoViewRotation = (videoViewRotation + 90) % 360
                            }) {
                                Text("Повернуть +90°", color = Lime)
                            }
                            Switch(
                                checked = showSkeleton,
                                onCheckedChange = { showSkeleton = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color(0xFF14200A),
                                    checkedTrackColor = Lime,
                                ),
                            )
                        }
                        if (linkHighlights.isNotEmpty()) {
                            Text(
                                "Красный и жёлтый — звенья, где метрики вышли за норму.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        current.tracking?.let { tracking ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Groups,
                                    contentDescription = null,
                                    tint = if (tracking.coverage < 0.5f) Color(0xFFFFB35C) else Color(0xFF93A1B0),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = tracking.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (tracking.coverage < 0.5f) Color(0xFFFFB35C) else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        NoVideoPlaceholder(current)
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = CardBg,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    shape = RoundedCornerShape(22.dp),
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ScoreRing(score = current.score, size = 96.dp, stroke = 9.dp)
                            Spacer(Modifier.width(18.dp))
                            Column {
                                Text(
                                    buildString {
                                        append(current.technique.label)
                                        if (current.view != com.skicoach.data.CameraView.SIDE) {
                                            append(" · ")
                                            append(current.view.short.lowercase())
                                        }
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    formatDate(current.createdAt),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(6.dp))
                                SourceBadge(current.source, current.aiUsage?.mode)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = current.summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            current.aiUsage?.let { usage ->
                item { AiUsageCard(usage) }
            }

            current.aiReport?.let { report ->
                item { AiReportCard(report) }
            }

            if (current.note.isNotBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF2A2416)),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Row(modifier = Modifier.padding(14.dp)) {
                            Icon(
                                Icons.Rounded.Info,
                                contentDescription = null,
                                tint = Color(0xFFFFD27A),
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = current.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFF1DFB5),
                            )
                        }
                    }
                }
            }

            current.biomech?.let { biomech ->
                item { BiomechCard(biomech) }
            }

            if (current.pose.isNotEmpty()) {
                item { BodyAnalysisCard(current) }
                item { MetricChartCard(current) }
            }

            if (current.metrics.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Метрики")
                        current.metrics.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { metric ->
                                    MetricTile(metric = metric, modifier = Modifier.weight(1f))
                                }
                                if (row.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            item {
                val rows = ReferenceProfiles.compare(current, reference)
                ReferenceCard(
                    rows = rows,
                    referenceTitle = reference?.let { ref ->
                        "Ваш разбор: ${formatDate(ref.createdAt)} · ${ref.score}/100"
                    } ?: "Встроенные ориентиры для «${current.technique.short}»",
                    hasOwnReference = reference != null,
                    onPick = { showReferenceDialog = true },
                    onClear = viewModel::clearReference,
                )
            }

            item {
                val problems = current.findings.filter { it.severity != Severity.POSITIVE }
                val positives = current.findings.filter { it.severity == Severity.POSITIVE }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle(
                        text = if (problems.isEmpty()) "Замечаний нет" else "Что улучшить",
                    )
                    problems.forEach { finding ->
                        FindingCard(
                            finding = finding,
                            canSeek = current.videoPath != null,
                            onSeek = { seekTo = it },
                        )
                    }
                    if (positives.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        SectionTitle("Сильные стороны")
                        positives.forEach { finding ->
                            FindingCard(
                                finding = finding,
                                canSeek = current.videoPath != null,
                                onSeek = { seekTo = it },
                            )
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Разбор основан на анализе 33 точек скелета и ориентировочных " +
                            "коридорах. Это подсказка для тренировок, а не медицинское заключение " +
                            "и не замена тренеру.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    Button(
                        onClick = onHome,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Lime,
                            contentColor = Color(0xFF14200A),
                        ),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text("Новый разбор", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (showReferenceDialog) {
        AlertDialog(
            onDismissRequest = { showReferenceDialog = false },
            title = { Text("Выберите свой эталон") },
            text = {
                if (candidates.isEmpty()) {
                    Text("Пока нет других разборов этой техники. Снимите ещё одно видео — и его можно будет выбрать эталоном.")
                } else {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        candidates.take(12).forEach { meta ->
                            SessionCard(
                                meta = meta,
                                onClick = {
                                    viewModel.selectReference(meta.id)
                                    showReferenceDialog = false
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReferenceDialog = false }) {
                    Text("Закрыть")
                }
            },
        )
    }
}

@Composable
private fun SourceBadge(source: String, mode: AiMode? = null) {
    val (text, color) = when (source) {
        "deepseek" -> {
            val suffix = if (mode == AiMode.DEEP) "экспертиза" else "быстро"
            "DeepSeek · $suffix" to Color(0xFFB7F5FF)
        }
        "demo" -> "Демо-разбор" to Color(0xFFD7E3C6)
        else -> "Локальный разбор" to Lime
    }
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun NoVideoPlaceholder(session: Session) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Rounded.Videocam,
                contentDescription = null,
                tint = Lime,
                modifier = Modifier.size(40.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (session.source == "demo") "Демонстрационный разбор" else "Видео недоступно",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (session.source == "demo") {
                    "Метрики и замечания сгенерированы для примера — так выглядит результат " +
                        "после обработки реального видео."
                } else {
                    "Файл видео был удалён или перемещён."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun FindingCard(finding: Finding, canSeek: Boolean, onSeek: (Long) -> Unit) {
    var expanded by rememberSaveable(finding.code) { mutableStateOf(false) }
    val accent = severityColor(finding.severity)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = canSeek && finding.tMs != null) {
                finding.tMs?.let(onSeek)
            },
        colors = CardDefaults.cardColors(
            containerColor = if (finding.severity == Severity.POSITIVE) {
                Color(0xFF16241A)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SeverityPill(finding.severity)
                Spacer(Modifier.weight(1f))
                if (canSeek && finding.tMs != null) {
                    Row(
                        modifier = Modifier
                            .background(accent.copy(alpha = 0.12f), RoundedCornerShape(50))
                            .clickable { onSeek(finding.tMs!!) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            formatDuration(finding.tMs!!),
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = finding.title,
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = finding.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!finding.drill.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 0.dp,
                        vertical = 2.dp,
                    ),
                ) {
                    Text(
                        text = if (expanded) "Скрыть упражнение" else "Упражнение",
                        color = Lime,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = Lime,
                        modifier = Modifier.size(18.dp),
                    )
                }
                AnimatedVisibility(visible = expanded) {
                    Text(
                        text = finding.drill.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFD9E7C6),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF1E2A16), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AiUsageCard(usage: AiUsage) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF10241B)),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = Lime,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    "DeepSeek · ${usage.mode.label}",
                    style = MaterialTheme.typography.titleSmall,
                    color = Color(0xFFE9EFF6),
                )
                Text(
                    "Токены: ${usage.promptTokens} вход / ${usage.completionTokens} выход · " +
                        "≈ ${DeepSeekPricing.formatUsd(usage.costUsd)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFB7CFC0),
                )
                Text(
                    "Оценка стоимости по тарифам DeepSeek Flash",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
            }
        }
    }
}

@Composable
private fun AiReportCard(report: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = CardBg,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Экспертиза DeepSeek",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Свернуть" else "Показать", color = Lime)
                }
            }
            if (expanded) {
                SelectionContainer {
                    Text(
                        report,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    report.take(180).trimEnd() + "…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun buildShareText(session: Session): String = buildString {
    appendLine("Лыжный тренер — ${session.technique.label} (${session.view.short.lowercase()})")
    appendLine("Оценка техники: ${session.score}/100")
    appendLine()
    appendLine(session.summary)
    appendLine()
    session.aiReport?.let { report ->
        appendLine("Экспертиза DeepSeek:")
        appendLine(report)
        appendLine()
    }
    session.findings.filter { it.severity != Severity.POSITIVE }.forEach { finding ->
        appendLine("• ${finding.title} (${severityLabel(finding.severity)})")
        appendLine(finding.detail)
        finding.drill?.let { appendLine("Упражнение: $it") }
        appendLine()
    }
    appendLine("Разбор построен по видео, это не медицинское заключение.")
}


@Composable
private fun ActivitySummaryCard(activity: ActivityContext) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg, contentColor = MaterialTheme.colorScheme.onSurface),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(activity.shortLabel, style = MaterialTheme.typography.titleSmall, color = Lime)
            if (activity.heightCm != null || activity.weightKg != null) {
                val bmi = activity.bmi?.let { " · ИМТ ${"%.1f".format(it)}" }.orEmpty()
                Text(
                    listOfNotNull(
                        activity.heightCm?.let { "рост $it см" },
                        activity.weightKg?.let { "вес ${it.toInt()} кг" },
                    ).joinToString(" · ") + bmi,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "Контекст влияет на нормы: на подъёме выше частота, на спуске ниже; фронтальные углы ног — справочно.",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
            )
        }
    }
}
