package com.skicoach.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.skicoach.SkiCoachApp
import com.skicoach.analysis.LivePose
import com.skicoach.analysis.LivePoseTracker
import com.skicoach.data.CameraView
import com.skicoach.data.Technique
import com.skicoach.ui.components.LivePoseOverlay
import com.skicoach.ui.theme.Danger
import com.skicoach.ui.theme.Lime
import com.skicoach.util.formatDuration
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val MAX_RECORDING_MS = 30_000L

@Composable
fun CameraScreen(
    technique: Technique,
    view: CameraView = CameraView.SIDE,
    onBack: () -> Unit,
    onRecorded: (String) -> Unit,
) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { result -> granted = result }

    LaunchedEffect(Unit) {
        if (!granted) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    if (granted) {
        CameraContent(technique = technique, view = view, onBack = onBack, onRecorded = onRecorded)
    } else {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Rounded.Videocam,
                contentDescription = null,
                tint = Lime,
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text("Нужна камера", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                "Приложение записывает видео и сразу разбирает технику на устройстве. " +
                    "Видео не покидает телефон, если не включён AI-тренер.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            Button(
                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Color(0xFF14200A)),
            ) {
                Text("Разрешить камеру")
            }
            TextButton(onClick = onBack) {
                Text("Назад")
            }
        }
        }
    }
}

@Composable
private fun CameraContent(
    technique: Technique,
    view: CameraView,
    onBack: () -> Unit,
    onRecorded: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val app = context.applicationContext as SkiCoachApp
    val executor = remember { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val poseTracker = remember { LivePoseTracker(context) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var starting by remember { mutableStateOf(false) }
    var recordingFile by remember { mutableStateOf<File?>(null) }
    var startElapsed by remember { mutableLongStateOf(0L) }
    var livePose by remember { mutableStateOf<LivePose?>(null) }

    LaunchedEffect(previewView, lifecycleOwner) {
        val provider = try {
            awaitCameraProvider(context)
        } catch (e: Exception) {
            error = "Камера недоступна: ${e.message}"
            return@LaunchedEffect
        }
        val resolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()
        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .build()
            .also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
        val imageAnalysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
        imageAnalysis.setAnalyzer(analysisExecutor) { proxy ->
            try {
                val detected = poseTracker.process(proxy)
                executor.execute { livePose = detected }
            } catch (_: Throwable) {
                // Один плохой кадр не должен ронять видоискатель.
            } finally {
                proxy.close()
            }
        }
        val recorder = Recorder.Builder()
            .setQualitySelector(
                QualitySelector.fromOrderedList(
                    listOf(Quality.FHD, Quality.HD),
                    androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(Quality.HD),
                )
            )
            .build()
        val capture = VideoCapture.withOutput(recorder)
        try {
            provider.unbindAll()
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                capture,
                imageAnalysis,
            )
            videoCapture = capture
        } catch (e: Exception) {
            // На части устройств камера не тянет три use case сразу:
            // запись важнее живого скелета, поэтому повторяем без анализа.
            try {
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture,
                )
                videoCapture = capture
                error = "Живой скелет недоступен на этой камере — запись работает."
            } catch (e2: Exception) {
                error = "Не удалось включить камеру: ${e2.message}"
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recording?.stop() }
            runCatching { poseTracker.close() }
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(isRecording) {
        while (isRecording) {
            elapsedMs = SystemClock.elapsedRealtime() - startElapsed
            if (elapsedMs >= MAX_RECORDING_MS) {
                runCatching { recording?.stop() }
            }
            delay(200)
        }
    }

    fun stopRecording() {
        runCatching { recording?.stop() }
    }

    fun startRecording() {
        val capture = videoCapture ?: return
        error = null
        starting = true
        val file = app.container.sessionStore.newVideoFile("rec")
        recordingFile = file
        val outputOptions = FileOutputOptions.Builder(file).build()
        val pending = capture.output.prepareRecording(context, outputOptions)
        try {
            recording = pending.start(executor) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        starting = false
                        isRecording = true
                        startElapsed = SystemClock.elapsedRealtime()
                        elapsedMs = 0
                    }

                    is VideoRecordEvent.Finalize -> {
                        starting = false
                        isRecording = false
                        recording = null
                        if (event.error == VideoRecordEvent.Finalize.ERROR_NONE) {
                            onRecorded(file.absolutePath)
                        } else {
                            error = "Запись прервалась (код ${event.error}). Попробуйте ещё раз."
                            runCatching { file.delete() }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            starting = false
            error = "Не удалось начать запись: ${e.message}"
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        LivePoseOverlay(pose = livePose, modifier = Modifier.fillMaxSize())

        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 16.dp, top = 78.dp)
                .background(Color(0x9905070A), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(
                            if (livePose != null) Lime else Color(0xFFC7D0DA),
                            CircleShape,
                        ),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (livePose != null) "Скелет найден" else "Ищем скелет…",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFE7EDF3),
                )
            }
        }

        FrameGuide()

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xCC05070A), Color(0x0005070A)),
                    )
                )
                .statusBarsPadding()
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    if (isRecording) {
                        runCatching { recording?.stop() }
                        recordingFile?.let { runCatching { it.delete() } }
                    }
                    onBack()
                }) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        technique.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Text(
                        "${view.short} · ${view.hint}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFC7D0DA),
                        maxLines = 1,
                    )
                }
                if (isRecording) {
                    Row(
                        modifier = Modifier
                            .background(Danger.copy(alpha = 0.2f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(Danger, CircleShape),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            formatDuration(elapsedMs),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0x0005070A), Color(0xE605070A)),
                    )
                )
                .navigationBarsPadding()
                .padding(top = 28.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            error?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = Danger,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(Modifier.height(10.dp))
            }

            if (isRecording) {
                Text(
                    "Снимаем… до ${formatDuration(MAX_RECORDING_MS)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFC7D0DA),
                )
                Spacer(Modifier.height(12.dp))
            } else {
                Text(
                    "Держите телефон неподвижно, лыжник — целиком в рамке",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFC7D0DA),
                )
                Spacer(Modifier.height(12.dp))
            }

            Box(
                modifier = Modifier
                    .size(78.dp)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(7.dp)
                    .background(if (isRecording) Danger else Color.White, CircleShape)
                    .clickable(enabled = videoCapture != null && !starting) {
                        if (isRecording) stopRecording() else startRecording()
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (isRecording) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .background(Color.White, RoundedCornerShape(6.dp)),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (isRecording) "Остановить" else "Начать запись",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
            )
            if (starting) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .size(20.dp),
                    strokeWidth = 2.dp,
                    color = Lime,
                )
            }
        }

    }
}

@Composable
private fun FrameGuide() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val horizontalInset = size.width * 0.08f
        val top = size.height * 0.18f
        val bottom = size.height * 0.78f
        val rectSize = Size(size.width - horizontalInset * 2, bottom - top)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.55f),
            topLeft = Offset(horizontalInset, top),
            size = rectSize,
            cornerRadius = CornerRadius(24.dp.toPx()),
            style = Stroke(
                width = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(
                    floatArrayOf(14.dp.toPx(), 10.dp.toPx()),
                    0f,
                ),
            ),
        )
        // Уголки рамки
        val corner = 26.dp.toPx()
        val w = 3.dp.toPx()
        val corners = listOf(
            Offset(horizontalInset, top) to Offset(1f, 1f),
            Offset(size.width - horizontalInset, top) to Offset(-1f, 1f),
            Offset(horizontalInset, bottom) to Offset(1f, -1f),
            Offset(size.width - horizontalInset, bottom) to Offset(-1f, -1f),
        )
        corners.forEach { (point, direction) ->
            drawLine(
                Color.White.copy(alpha = 0.9f),
                start = point,
                end = Offset(point.x + corner * direction.x, point.y),
                strokeWidth = w,
            )
            drawLine(
                Color.White.copy(alpha = 0.9f),
                start = point,
                end = Offset(point.x, point.y + corner * direction.y),
                strokeWidth = w,
            )
        }
    }
}

private suspend fun awaitCameraProvider(context: Context): ProcessCameraProvider =
    suspendCancellableCoroutine { continuation ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                try {
                    continuation.resume(future.get())
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                }
            },
            ContextCompat.getMainExecutor(context),
        )
        continuation.invokeOnCancellation { runCatching { future.cancel(true) } }
    }
