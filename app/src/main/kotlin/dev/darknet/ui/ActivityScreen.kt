package dev.darknet.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.darknet.data.Formatters
import dev.darknet.data.UsageStore
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.TextStyle as DayTextStyle
import java.util.Date
import java.util.Locale

@Composable
fun ActivityScreen() {
    val p = LocalPalette.current
    val context = LocalContext.current
    LaunchedEffect(Unit) { UsageStore.load(context) }

    val usage by UsageStore.usage.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }

    val today = remember { LocalDate.now() }
    val todayBytes = usage.bytesForDay(today)
    val last7Days = remember(today) { (6L downTo 0L).map { today.minusDays(it) } }
    val weekBytes = last7Days.sumOf { usage.bytesForDay(it) }
    val monthBytes = usage.bytesInCycle(today, 1)
    val esLocale = remember { Locale("es") }
    val dateFmt = remember { SimpleDateFormat("EEE d MMM · HH:mm", esLocale) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Actividad", style = DnType.title())
            if (usage.days.isNotEmpty() || usage.sessions.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) {
                    Text("Borrar historial", color = p.muted, fontSize = 13.sp)
                }
            }
        }

        // Summary counters
        Panel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StatColumn("Hoy", Formatters.bytes(todayBytes), p.accentText)
                StatColumn("7 días", Formatters.bytes(weekBytes), p.text)
                StatColumn("Este mes", Formatters.bytes(monthBytes), p.text)
            }

            Spacer(Modifier.height(6.dp))

            // 7-day bar chart
            val dailyValues = last7Days.map { usage.bytesForDay(it) }
            val maxDay = dailyValues.maxOrNull()?.coerceAtLeast(1L) ?: 1L
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
            ) {
                val barCount = dailyValues.size
                val slotWidth = size.width / barCount
                val barWidth = (slotWidth * 0.48f).coerceAtMost(28.dp.toPx())
                dailyValues.forEachIndexed { idx, value ->
                    val frac = (value.toFloat() / maxDay.toFloat()).coerceIn(0f, 1f)
                    val barH = (size.height * frac).coerceAtLeast(if (value > 0) 6.dp.toPx() else 3.dp.toPx())
                    val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                    val y = size.height - barH
                    drawRoundRect(
                        brush = if (value > 0) {
                            Brush.verticalGradient(listOf(p.accentPrimary, p.accentSecondary))
                        } else {
                            Brush.verticalGradient(listOf(p.surfaceHigh, p.surfaceHigh))
                        },
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barH),
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                last7Days.forEach { d ->
                    val label = d.dayOfWeek.getDisplayName(DayTextStyle.SHORT, esLocale)
                        .replace(".", "")
                        .take(3)
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(label, fontSize = 11.sp, color = if (d == today) p.accentText else p.muted)
                    }
                }
            }
        }

        // Sessions list
        Panel {
            SectionTitle("Sesiones")
            if (usage.sessions.isEmpty()) {
                Text(
                    "Aún no hay sesiones. Empieza a compartir y aparecerán aquí.",
                    style = DnType.muted()
                )
            } else {
                usage.sessions.forEachIndexed { idx, s ->
                    if (idx > 0) {
                        HorizontalDivider(color = p.border.copy(alpha = 0.5f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                dateFmt.format(Date(s.start)),
                                style = DnType.body(),
                                fontWeight = FontWeight.Medium
                            )
                            val dur = Formatters.duration((s.end - s.start).coerceAtLeast(0L))
                            Text(
                                "$dur · ${s.devices} equipos máx.",
                                style = DnType.muted()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(p.surfaceHigh)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                Formatters.bytes(s.bytes),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = p.accentText
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = p.surface,
            titleContentColor = p.text,
            textContentColor = p.muted,
            title = { Text("Borrar historial") },
            text = { Text("¿Borrar todo el historial? No se puede deshacer.") },
            confirmButton = {
                Button(
                    onClick = {
                        UsageStore.clear(context)
                        confirmClear = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = p.error, contentColor = Color.White)
                ) {
                    Text("Borrar")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text("Cancelar", color = p.muted)
                }
            }
        )
    }
}

@Composable
private fun StatColumn(label: String, value: String, valueColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = DnType.muted())
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}
