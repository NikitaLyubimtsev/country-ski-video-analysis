package com.skicoach.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Videocam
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.skicoach.SkiCoachApp
import com.skicoach.data.CameraView
import com.skicoach.data.MultiViewDraft
import com.skicoach.data.Technique
import com.skicoach.ui.theme.CardBg
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.Success
import com.skicoach.ui.theme.TextMuted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Экран сбора ракурсов: показывает, какие видео уже записаны, и позволяет
 * добрать недостающие (камерой или из галереи), затем запустить общий анализ.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiViewCollectScreen(
    onBack: () -> Unit,
    onRecord: (CameraView) -> Unit,
    onImported: (CameraView, String) -> Unit,
    onAnalyze: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as SkiCoachApp
    val draft = app.container.multiViewDraft
    var refresh by remember { mutableIntStateOf(0) }
    var importingView by remember { mutableStateOf<CameraView?>(null) }
    val scope = rememberCoroutineScope()

    if (draft == null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Черновик ракурсов потерян", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onBack) { Text("На главную") }
        }
        return
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val targetView = importingView
        if (uri != null && targetView != null) {
            scope.launch {
                val file = copyVideo(context, app, uri)
                importingView = null
                if (file != null) {
                    onImported(targetView, file.absolutePath)
                } else {
                    Toast.makeText(context, "Не удалось открыть видео", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            importingView = null
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Ракурсы") },
                navigationIcon = {
                    IconButton(onClick = {
                        app.container.multiViewDraft = null
                        onBack()
                    }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                draft.technique.label,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                "Собрано ${draft.capturedCount()} из ${draft.views.size}. Для каждого ракурса — своё видео.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            refresh.let { }

            draft.views.forEach { view ->
                val capture = draft.captureFor(view)
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = CardBg,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (capture != null) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = Success,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                view.label,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            if (capture != null) {
                                IconButton(onClick = {
                                    draft.remove(view)
                                    refresh++
                                }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Удалить ракурс",
                                        tint = TextMuted,
                                    )
                                }
                            }
                        }
                        Text(
                            if (capture != null) {
                                "Видео готово"
                            } else {
                                "Запишите или выберите видео для этого ракурса"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (capture == null) {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onRecord(view) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Lime,
                                        contentColor = Color(0xFF14200A),
                                    ),
                                ) {
                                    Icon(
                                        Icons.Rounded.Videocam,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Снять")
                                }
                                TextButton(onClick = {
                                    importingView = view
                                    picker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                }) {
                                    Icon(
                                        Icons.Rounded.PhotoLibrary,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = Lime,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Импорт", color = Lime)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onAnalyze,
                enabled = draft.isComplete(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Lime,
                    contentColor = Color(0xFF14200A),
                ),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text("Анализировать все ракурсы")
            }
            TextButton(
                onClick = {
                    app.container.multiViewDraft = null
                    onBack()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Отменить", color = TextMuted)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private suspend fun copyVideo(context: Context, app: SkiCoachApp, uri: Uri): File? =
    withContext(Dispatchers.IO) {
        runCatching {
            val target = app.container.sessionStore.newVideoFile("multi")
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Нет доступа к видео")
            target
        }.getOrNull()
    }
