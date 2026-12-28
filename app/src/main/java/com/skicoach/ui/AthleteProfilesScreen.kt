package com.skicoach.ui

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.skicoach.data.AthleteProfile
import com.skicoach.data.ActivityContext
import com.skicoach.ui.theme.CardBg
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.TextMuted
import java.util.UUID

class AthleteProfilesViewModel(private val container: AppContainer) : ViewModel() {
    val athletes = container.athleteStore.athletes
    val activity: kotlinx.coroutines.flow.StateFlow<ActivityContext> = container.contextStore.context

    fun save(existing: AthleteProfile?, name: String, height: Int?, weight: Float?, note: String) {
        val profile = existing?.copy(
            name = name.trim().ifBlank { "Спортсмен" },
            heightCm = height?.takeIf { it in 100..250 },
            weightKg = weight?.takeIf { it in 25f..250f },
            disciplineNote = note.trim(),
        ) ?: container.athleteStore.add(name, height, weight, note)
        if (existing != null) container.athleteStore.update(profile)
        if (container.contextStore.context.value.athleteId == profile.id) {
            container.contextStore.selectAthlete(profile)
        }
    }

    fun toggleSelect(profile: AthleteProfile) {
        val store = container.contextStore
        if (store.context.value.athleteId == profile.id) store.selectAthlete(null)
        else store.selectAthlete(profile)
    }

    fun delete(profile: AthleteProfile) {
        container.athleteStore.delete(profile.id)
        if (container.contextStore.context.value.athleteId == profile.id) {
            container.contextStore.selectAthlete(null)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AthleteProfilesScreen(onBack: () -> Unit, onOpenAthlete: (String) -> Unit = {}) {
    val vm = appViewModel { AthleteProfilesViewModel(it) }
    val athletes by vm.athletes.collectAsStateWithLifecycle()
    val activity by vm.activity.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<AthleteProfile?>(null) }
    var dialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Профили спортсменов") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).navigationBarsPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp, 8.dp, 20.dp, 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Button(
                    onClick = { editing = null; dialog = true },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Color(0xFF14200A)),
                    shape = RoundedCornerShape(16.dp),
                ) { Text("Добавить спортсмена", fontWeight = FontWeight.SemiBold) }
            }
            items(athletes, key = { it.id }) { profile ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardBg, contentColor = MaterialTheme.colorScheme.onSurface),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(profile.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            if (activity.athleteId == profile.id) {
                                Text("выбран", color = Lime, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        val params = buildList {
                            profile.heightCm?.let { add("рост $it см") }
                            profile.weightKg?.let { add("вес ${it.toInt()} кг") }
                            profile.bmi?.let { add("ИМТ ${"%.1f".format(it)}") }
                        }
                        Text(
                            if (params.isEmpty()) "Рост и вес не указаны" else params.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (profile.disciplineNote.isNotBlank()) {
                            Text(profile.disciplineNote, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                containerSelect(vm, profile)
                            }) { Text(if (activity.athleteId == profile.id) "Снят с выбора" else "Выбрать", color = Lime) }
                            TextButton(onClick = { editing = profile; dialog = true }) { Text("Изменить", color = TextMuted) }
                            TextButton(onClick = { vm.delete(profile) }) { Text("Удалить", color = TextMuted) }
                        }
                        TextButton(onClick = { onOpenAthlete(profile.id) }) {
                            Text("История разборов и старты →", color = Lime)
                        }
                    }
                }
            }
        }
    }

    if (dialog) {
        var name by remember(editing?.id) { mutableStateOf(editing?.name.orEmpty()) }
        var height by remember(editing?.id) { mutableStateOf(editing?.heightCm?.toString().orEmpty()) }
        var weight by remember(editing?.id) { mutableStateOf(editing?.weightKg?.toString().orEmpty()) }
        var note by remember(editing?.id) { mutableStateOf(editing?.disciplineNote.orEmpty()) }
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text(if (editing == null) "Новый спортсмен" else "Профиль") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Имя") }, singleLine = true)
                    OutlinedTextField(height, { height = it.filter(Char::isDigit) }, label = { Text("Рост, см") }, singleLine = true)
                    OutlinedTextField(weight, { weight = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Вес, кг") }, singleLine = true)
                    OutlinedTextField(note, { note = it }, label = { Text("Заметка (ход, инвентарь)") })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.save(editing, name, height.toIntOrNull(), weight.toFloatOrNull(), note)
                    dialog = false
                }) { Text("Сохранить", color = Lime) }
            },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text("Отмена", color = TextMuted) } },
        )
    }
}

private fun containerSelect(vm: AthleteProfilesViewModel, profile: AthleteProfile) {
    // access store through public helper on VM
    vm.toggleSelect(profile)
}
