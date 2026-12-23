package dev.darknet.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.darknet.ShareService
import dev.darknet.ShizukuState
import dev.darknet.data.Formatters
import dev.darknet.data.HealthRating
import dev.darknet.data.ShareState
import dev.darknet.data.ShareStatus
import dev.darknet.data.UsageStore
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

@Composable
fun HomeScreen(
    status: ShareStatus,
    shizukuState: ShizukuState,
    fastEngineEnabled: Boolean,
    quotaGb: Int,
    quotaResetDay: Int,
    onToggle: () -> Unit,
    onRequestShizuku: () -> Unit
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val health by ShareService.health.collectAsState()
    val speedHistory by ShareService.speedHistory.collectAsState()
    val usage by UsageStore.usage.collectAsState()
    val vitals by rememberVitals()

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status.isActive) {
        while (status.isActive) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val shizukuPill = when (shizukuState) {
        ShizukuState.NOT_INSTALLED -> "Sin Shizuku" to p.error
        ShizukuState.NOT_RUNNING -> "Shizuku apagado" to p.warn
        ShizukuState.NO_PERMISSION -> "Falta permiso" to p.warn
        ShizukuState.READY -> "Shizuku listo" to p.ok
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("DarkNet", style = DnType.title())
            StatusPill(
                text = shizukuPill.first,
                color = shizukuPill.second,
                onClick = if (shizukuState == ShizukuState.NO_PERMISSION) onRequestShizuku
                else if (shizukuState != ShizukuState.READY) ({ openOrInstallShizuku(context, shizukuState) })
                else null
            )
        }

        // Power Button Hero
        PowerHero(
            status = status,
            ready = shizukuState == ShizukuState.READY,
            elapsedMs = if (status.isActive && status.since > 0L) (nowMs - status.since).coerceAtLeast(0L) else 0L,
            onToggle = {
                if (shizukuState == ShizukuState.READY || status.isActive) {
                    onToggle()
                } else if (shizukuState == ShizukuState.NO_PERMISSION) {
                    onRequestShizuku()
                } else {
                    openOrInstallShizuku(context, shizukuState)
                }
            }
        )

        // Shizuku missing step banner
        if (shizukuState != ShizukuState.READY) {
            Panel(highlight = p.warn) {
                Text("Falta un paso", style = DnType.section())
                Text(
                    when (shizukuState) {
                        ShizukuState.NOT_INSTALLED -> "DarkNet usa Shizuku para controlar el hotspot sin root. Instálalo desde Play Store o GitHub."
                        ShizukuState.NOT_RUNNING -> "Abre Shizuku y actívalo (por depuración inalámbrica)."
                        ShizukuState.NO_PERMISSION -> "Dale permiso a DarkNet en Shizuku."
                        else -> ""
                    },
                    style = DnType.muted()
                )
                Button(
                    onClick = {
                        if (shizukuState == ShizukuState.NO_PERMISSION) onRequestShizuku()
                        else openOrInstallShizuku(context, shizukuState)
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accentPrimary, contentColor = Color.White)
                ) {
                    Text(
                        when (shizukuState) {
                            ShizukuState.NOT_INSTALLED -> "Instalar Shizuku"
                            ShizukuState.NOT_RUNNING -> "Abrir Shizuku"
                            else -> "Conceder permiso"
                        }
                    )
                }
            }
        }

        // Error panel
        if (status.state == ShareState.ERROR) {
            Panel(highlight = p.error) {
                Text("No se pudo compartir", style = DnType.section(), color = p.error)
                if (status.detail.isNotBlank()) {
                    Text(status.detail, style = DnType.body())
                }
                Text("Ajustes → Ver registro tiene los detalles.", style = DnType.muted())
            }
        }

        // Live telemetry & sparkline when active
        if (status.isActive) {
            Panel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("BAJADA", style = DnType.label())
                        Text(
                            Formatters.speed(status.speedDown),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.accentText
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("SUBIDA", style = DnType.label())
                        Text(
                            Formatters.speed(status.speedUp),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = p.accentSecondary
                        )
                    }
                }

                if (speedHistory.size >= 2) {
                    SpeedSparkline(
                        samples = speedHistory,
                        downColor = p.accentPrimary,
                        upColor = p.accentSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("COMPARTIDO", style = DnType.label())
                        Text(Formatters.bytes(status.bytesDown + status.bytesUp), style = DnType.body(), fontWeight = FontWeight.SemiBold)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("EQUIPOS", style = DnType.label())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Devices, null, tint = p.muted, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("${status.devices.size}", style = DnType.body(), fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("ESTABILIDAD", style = DnType.label())
                        val hColor = when (health.rating) {
                            HealthRating.GREAT, HealthRating.GOOD -> p.ok
                            HealthRating.UNSTABLE, HealthRating.BAD -> p.warn
                            HealthRating.OFFLINE -> p.error
                            HealthRating.UNKNOWN -> p.muted
                        }
                        val pingSuffix = health.avgPingMs?.let { " · ${it} ms" } ?: ""
                        Text(
                            "${health.rating.label}$pingSuffix",
                            color = hColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Engine, Route & VPN panel
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        Icons.Filled.Bolt,
                        contentDescription = null,
                        tint = if (status.fastPath) p.accentText else p.warn,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        val engineTitle = when {
                            !fastEngineEnabled -> "Motor estándar"
                            status.fastPath -> "Motor rápido activo"
                            else -> "Motor de respaldo"
                        }
                        val engineDesc = when {
                            !fastEngineEnabled -> "El motor rápido está desactivado en Ajustes."
                            status.fastPath -> "El TCP de Android mueve tus datos."
                            else -> "Tu teléfono no permitió el motor rápido; todo va por el motor de respaldo."
                        }
                        Text(engineTitle, style = DnType.body(), fontWeight = FontWeight.SemiBold)
                        Text(engineDesc, style = DnType.muted())
                    }
                }

                // Route verification
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (status.upstreamOk) p.ok else p.warn)
                    )
                    Column {
                        Text(
                            if (status.upstreamOk) "Salida por DarkNet" else "Comprobando la salida…",
                            style = DnType.body(),
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            if (status.upstreamOk) "El hotspot usa el túnel local."
                            else "Si no cambia, el hotspot puede estar usando los datos directamente.",
                            style = DnType.muted()
                        )
                    }
                }

                // VPN Lock status
                if (status.vpn.isNotEmpty()) {
                    val vpnOn = status.vpn == "on"
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            Icons.Filled.Shield,
                            contentDescription = null,
                            tint = if (vpnOn) p.ok else p.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                if (vpnOn) "Saliendo por tu VPN" else "Bloqueado: esperando la VPN",
                                style = DnType.body(),
                                fontWeight = FontWeight.Medium,
                                color = if (vpnOn) p.ok else p.error
                            )
                            Text(
                                if (vpnOn) "Si la VPN se cae, DarkNet bloquea el tráfico."
                                else "Nada sale hasta que tu VPN se conecte. Si ya está conectada, quítale el túnel dividido.",
                                style = DnType.muted()
                            )
                        }
                    }
                }

                // Feature badges
                val badges = buildList {
                    if (status.fastPath6) add("IPv6 rápido")
                    if (status.udpFast) add("UDP directo")
                    if (status.congestion.isNotBlank()) add(status.congestion.uppercase(Locale.US))
                    if (status.mtu > 0) add("MTU ${status.mtu}")
                    if (status.combined >= 2) add("${status.combined} redes")
                }
                if (badges.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        badges.take(4).forEach { badge ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.surfaceHigh)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(badge, fontSize = 11.sp, color = p.muted, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }

        // Phone Vitals strip
        if (vitals.batteryPercent >= 0 || vitals.network.isNotEmpty() || vitals.temperatureC != null) {
            Panel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (vitals.network.isNotEmpty() || vitals.signalDbm != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.SignalCellularAlt, null, tint = p.accentText, modifier = Modifier.size(18.dp))
                            val sigText = buildString {
                                if (vitals.network.isNotEmpty()) append(vitals.network)
                                if (vitals.signalDbm != null) {
                                    if (isNotEmpty()) append(" · ")
                                    append("${vitals.signalDbm} dBm")
                                }
                            }
                            Text(sigText, style = DnType.body(), fontWeight = FontWeight.Medium)
                        }
                    }
                    if (vitals.batteryPercent >= 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(
                                if (vitals.charging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd,
                                null,
                                tint = if (vitals.charging) p.ok else p.muted,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("${vitals.batteryPercent}%", style = DnType.body())
                        }
                    }
                    if (vitals.temperatureC != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(
                                Icons.Filled.Thermostat,
                                null,
                                tint = if (vitals.temperatureC!! >= 42.0) p.warn else p.muted,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(String.format(Locale.US, "%.0f °C", vitals.temperatureC), style = DnType.body())
                        }
                    }
                }
            }
        }

        // Monthly Quota card
        if (quotaGb > 0) {
            val today = LocalDate.now()
            val clampedReset = quotaResetDay.coerceIn(1, 28)
            val cycleStart = if (today.dayOfMonth >= clampedReset) {
                today.withDayOfMonth(clampedReset)
            } else {
                today.withDayOfMonth(clampedReset).minusMonths(1)
            }
            val nextReset = cycleStart.plusMonths(1)
            val usedBytes = usage.bytesInCycle(today, clampedReset)
            val limitBytes = quotaGb.toLong() * 1_000_000_000L
            val progress = (usedBytes.toFloat() / limitBytes.toFloat()).coerceIn(0f, 1f)
            val daysElapsed = (ChronoUnit.DAYS.between(cycleStart, today) + 1L).coerceAtLeast(1L)
            val cycleDays = ChronoUnit.DAYS.between(cycleStart, nextReset).coerceAtLeast(1L)
            val projected = (usedBytes / daysElapsed) * cycleDays

            Panel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Plan del mes", style = DnType.section())
                    Text("se renueva el $clampedReset", style = DnType.muted())
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (progress >= 0.85f) p.warn else p.accentPrimary,
                    trackColor = p.surfaceHigh
                )
                Text(
                    "${Formatters.bytes(usedBytes)} de $quotaGb GB",
                    style = DnType.body(),
                    fontWeight = FontWeight.SemiBold
                )
                val forecast = if (projected <= limitBytes) {
                    "A este ritmo te alcanza el mes (≈ ${Formatters.bytes(projected)})."
                } else {
                    "A este ritmo podrías pasarte del plan (≈ ${Formatters.bytes(projected)})."
                }
                Text(forecast, style = DnType.muted())
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PowerHero(
    status: ShareStatus,
    ready: Boolean,
    elapsedMs: Long,
    onToggle: () -> Unit
) {
    val p = LocalPalette.current
    val pulseTransition = rememberInfiniteTransition(label = "powerPulse")
    val pulse by pulseTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier.size(176.dp),
            contentAlignment = Alignment.Center
        ) {
            if (status.isActive || status.isBusy) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = (size.minDimension * 0.44f) * pulse
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(p.accentPrimary.copy(alpha = 0.34f), Color.Transparent),
                            center = center,
                            radius = r * 1.25f
                        ),
                        radius = r * 1.25f
                    )
                    drawCircle(
                        brush = Brush.linearGradient(listOf(p.accentPrimary, p.accentSecondary)),
                        radius = r,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(136.dp)
                    .clip(CircleShape)
                    .background(
                        if (status.isActive) {
                            Brush.linearGradient(listOf(p.accentPrimary, p.accentSecondary))
                        } else {
                            Brush.linearGradient(listOf(p.surfaceHigh, p.surface))
                        }
                    )
                    .border(
                        width = 2.dp,
                        color = if (status.isActive) Color.White.copy(alpha = 0.4f) else p.border,
                        shape = CircleShape
                    )
                    .clickable(enabled = !status.isBusy, onClick = onToggle),
                contentAlignment = Alignment.Center
            ) {
                if (status.isBusy) {
                    CircularProgressIndicator(
                        color = p.accentText,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(38.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.PowerSettingsNew,
                        contentDescription = if (status.isActive) "Detener" else "Compartir",
                        tint = if (status.isActive) Color.White else if (ready) p.accentText else p.muted,
                        modifier = Modifier.size(48.dp)
                    )
                }
            }
        }

        val stateLabel = when (status.state) {
            ShareState.IDLE -> if (ready) "Toca para compartir" else "Toca para configurar Shizuku"
            ShareState.STARTING -> "Iniciando hotspot…"
            ShareState.ACTIVE -> "Compartiendo · ${Formatters.duration(elapsedMs)}"
            ShareState.STOPPING -> "Deteniendo…"
            ShareState.ERROR -> "Error al iniciar"
        }
        Text(
            text = stateLabel,
            style = DnType.heading(),
            color = if (status.isActive) p.accentText else p.text
        )
    }
}

@Composable
private fun SpeedSparkline(
    samples: List<Pair<Long, Long>>,
    downColor: Color,
    upColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val maxVal = samples.maxOf { maxOf(it.first, it.second) }.coerceAtLeast(10_000L).toFloat()
        val stepX = size.width / (samples.size - 1).coerceAtLeast(1)

        fun buildLine(selector: (Pair<Long, Long>) -> Long): Path {
            val path = Path()
            samples.forEachIndexed { i, pair ->
                val x = i * stepX
                val y = size.height - ((selector(pair).toFloat() / maxVal) * (size.height * 0.88f)) - 4f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            return path
        }

        drawPath(
            path = buildLine { it.second },
            color = upColor.copy(alpha = 0.7f),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
        drawPath(
            path = buildLine { it.first },
            color = downColor,
            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}
