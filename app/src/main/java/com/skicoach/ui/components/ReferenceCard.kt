package com.skicoach.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.skicoach.analysis.ComparisonRow
import com.skicoach.ui.theme.CardBg
import com.skicoach.ui.theme.Danger
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.Success
import com.skicoach.ui.theme.TextMuted
import com.skicoach.util.formatMetric
import kotlin.math.abs

@Composable
fun ReferenceCard(
    rows: List<ComparisonRow>,
    referenceTitle: String,
    hasOwnReference: Boolean,
    onPick: () -> Unit,
    onClear: () -> Unit,
) {
    val goodCount = rows.count { it.good == true }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = CardBg,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text("Сравнение с эталоном", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = referenceTitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (rows.isEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Недостаточно метрик для сравнения.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.height(6.dp))
                if (!hasOwnReference) {
                    Text(
                        "Ближе к ориентирам: $goodCount из ${rows.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Lime,
                    )
                }
                Spacer(Modifier.height(6.dp))
                rows.forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            row.label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            valueWithUnit(row.current, row.unit),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "→ ${valueWithUnit(row.reference, row.unit)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                        DeltaBadge(row)
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (hasOwnReference) {
                    TextButton(onClick = onClear) {
                        Text("Встроенные ориентиры", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    TextButton(onClick = onPick) {
                        Text("Сравнить со своим разбором", color = Lime)
                    }
                }
            }
        }
    }
}

private fun valueWithUnit(value: Float, unit: String): String {
    val number = formatMetric(value)
    return when {
        unit.isBlank() -> number
        unit.startsWith("°") || unit.startsWith("%") -> "$number$unit"
        else -> "$number $unit"
    }
}

@Composable
private fun DeltaBadge(row: ComparisonRow) {
    val color = when (row.good) {
        true -> Success
        false -> Danger
        null -> TextMuted
    }
    val sign = when {
        row.delta > 0.05f -> "+"
        row.delta < -0.05f -> "−"
        else -> ""
    }
    val text = if (abs(row.delta) < 0.05f) "=" else "$sign${formatMetric(abs(row.delta))}"
    Row(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
        )
    }
}
