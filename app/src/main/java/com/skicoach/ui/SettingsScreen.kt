package com.skicoach.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skicoach.analysis.DeepSeekPricing
import com.skicoach.data.AiMode
import com.skicoach.data.ChatSettings
import com.skicoach.ui.theme.CardBg
import com.skicoach.ui.theme.Danger
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.Success
import com.skicoach.ui.theme.TextMuted
import com.skicoach.ui.theme.Warn
import kotlin.math.roundToInt

private const val API_KEYS_URL = "https://platform.deepseek.com/api_keys"
private const val TOP_UP_URL = "https://platform.deepseek.com/top_up"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenKnowledge: () -> Unit = {}) {
    val viewModel = appViewModel { SettingsViewModel(it) }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val balance by viewModel.balance.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var apiKey by remember { mutableStateOf(settings.apiKey) }
    var model by remember { mutableStateOf(settings.model) }
    var keyVisible by remember { mutableStateOf(false) }
    var fps by remember { mutableFloatStateOf(settings.fps) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(settings.apiKey) { apiKey = settings.apiKey }
    LaunchedEffect(settings.model) { model = settings.model }
    LaunchedEffect(settings.fps) { fps = settings.fps }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = CardBg,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "AI-тренер DeepSeek",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "Без ключа работает локальный разбор по метрикам. С ключом DeepSeek смотрит " +
                            "4 или 8 кадров и формулирует разбор как тренер.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = { Text("API-ключ DeepSeek") },
                        placeholder = { Text("sk-…") },
                        singleLine = true,
                        visualTransformation = if (keyVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { keyVisible = !keyVisible }) {
                                Icon(
                                    imageVector = if (keyVisible) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = if (keyVisible) "Скрыть" else "Показать",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("Модель") },
                        placeholder = { Text(ChatSettings.DEFAULT_MODEL) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                viewModel.setApiKey(apiKey)
                                viewModel.setModel(model.ifBlank { ChatSettings.DEFAULT_MODEL })
                                Toast.makeText(context, "Ключ сохранён", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Lime,
                                contentColor = Color(0xFF14200A),
                            ),
                        ) {
                            Text("Сохранить")
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = {
                                viewModel.setApiKey(apiKey)
                                viewModel.checkBalance(apiKey)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                        ) {
                            Text("Проверить ключ")
                        }
                    }

                    when (val state = balance) {
                        is BalanceUiState.Checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = Lime,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Проверяем подключение…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        is BalanceUiState.Ready -> Text(
                            state.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.available) Success else Danger,
                        )

                        is BalanceUiState.Failed -> Text(
                            state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = Danger,
                        )

                        BalanceUiState.Idle -> Unit
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { openUrl(context, API_KEYS_URL) }) {
                            Icon(
                                Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = Lime,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Получить ключ", color = Lime)
                        }
                        TextButton(onClick = { openUrl(context, TOP_UP_URL) }) {
                            Icon(
                                Icons.Rounded.Payments,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = Lime,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Пополнить баланс", color = Lime)
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text(
                        "Формат разбора",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AiMode.entries.forEach { mode ->
                            ModeCard(
                                mode = mode,
                                selected = settings.aiMode == mode,
                                modifier = Modifier.weight(1f),
                                onSelect = { viewModel.setAiMode(mode) },
                            )
                        }
                    }
                    Text(
                        "Оценка по тарифам DeepSeek Flash (вне пик/пик); итоговая стоимость — " +
                            "по фактическим токенам после запроса.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Использовать AI-тренера", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "Если ключа нет или сеть недоступна — разбор останется локальным",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.useAiCoach,
                            onCheckedChange = viewModel::setUseAi,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF14200A),
                                checkedTrackColor = Lime,
                            ),
                        )
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = CardBg,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "Анализ",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Кадров в секунду",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "Больше кадров — точнее тайминги, но дольше обработка",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "${fps.roundToInt()}",
                            style = MaterialTheme.typography.titleMedium,
                            color = Lime,
                        )
                    }
                    Slider(
                        value = fps,
                        onValueChange = { fps = it },
                        onValueChangeFinished = { viewModel.setFps(fps) },
                        valueRange = 4f..15f,
                        steps = 10,
                        colors = SliderDefaults.colors(
                            thumbColor = Lime,
                            activeTrackColor = Lime,
                        ),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "GPU для MediaPipe",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "Экспериментально: быстрее на мощных телефонах, " +
                                    "на части устройств может не запуститься",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.useGpu,
                            onCheckedChange = viewModel::setUseGpu,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF14200A),
                                checkedTrackColor = Lime,
                            ),
                        )
                    }
                    Text(
                        "Съёмка: 10–20 секунд, сбоку, всё тело в кадре, телефон неподвижен.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = CardBg,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Данные",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "Все видео, позы и разборы хранятся в приватной папке приложения. " +
                            "При включённом AI-тренере в DeepSeek уходят только кадры и метрики.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { confirmClear = true }) {
                        Text("Удалить все разборы и настройки", color = Danger)
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = CardBg,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Как это работает",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "1. Снимите или импортируйте видео.\n" +
                            "2. Тапните по нужному спортсмену.\n" +
                            "3. MediaPipe находит 33 точки, приложение считает метрики и биомеханику.\n" +
                            "4. DeepSeek формулирует ошибки: быстро или в режиме экспертизы.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    androidx.compose.material3.TextButton(onClick = onOpenKnowledge) {
                        Text("Научная база: исследования и что они меняют →", color = com.skicoach.ui.theme.Lime)
                    }
                    Text(
                        "Версия 0.10.0 · MVP. Разбор — подсказка для тренировок, " +
                            "не медицинское заключение.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Удалить все данные?") },
            text = { Text("Будут удалены все видео, разборы и сохранённый API-ключ.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    viewModel.clearAll {
                        Toast.makeText(context, "Данные удалены", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text("Удалить", color = Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text("Отмена")
                }
            },
        )
    }
}

@Composable
private fun ModeCard(
    mode: AiMode,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Card(
        modifier = modifier
            .clickable(onClick = onSelect)
            .then(
                if (selected) {
                    Modifier.border(2.dp, Lime, shape)
                } else {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                }
            ),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) Lime.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        shape = shape,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    mode.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    BoxDot()
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                mode.description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "≈ ${DeepSeekPricing.estimateText(mode)}",
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) Lime else Warn,
            )
        }
    }
}

@Composable
private fun BoxDot() {
    Spacer(
        modifier = Modifier
            .size(8.dp)
            .background(Lime, CircleShape),
    )
}

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }.onFailure {
        Toast.makeText(context, "Не удалось открыть браузер", Toast.LENGTH_SHORT).show()
    }
}
