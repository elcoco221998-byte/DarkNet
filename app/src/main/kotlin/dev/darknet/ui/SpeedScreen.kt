package dev.darknet.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.darknet.ShizukuBridge
import dev.darknet.SpeedPhase
import dev.darknet.SpeedResult
import dev.darknet.SpeedTester
import dev.darknet.data.NetHelpers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ln

@Composable
fun SpeedScreen(
    isSharing: Boolean,
    onStartSharing: () -> Unit
) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val res by SpeedTester.result.collectAsState()
    var speedJob by remember { mutableStateOf<Job?>(null) }

    // Engine vs Direct comparison state
    var comparing by remember { mutableStateOf(false) }
    var directMbps by remember { mutableStateOf<Double?>(null) }
    var engineMbps by remember { mutableStateOf<Double?>(null) }
    var compareErr by remember { mutableStateOf<String?>(null) }

    // Video throttle test state
    var testingVideo by remember { mutableStateOf(false) }
    var normalMbps by remember { mutableStateOf<Double?>(null) }
    var videoMbps by remember { mutableStateOf<Double?>(null) }
    var videoErr by remember { mutableStateOf<String?>(null) }

    // Renew IP / Restart Data state
    var renewingIp by remember { mutableStateOf(false) }
    var renewAttempt by remember { mutableIntStateOf(0) }
    var renewSummary by remember { mutableStateOf<String?>(null) }
    var renewChanged by remember { mutableStateOf<Boolean?>(null) }
    var restartingData by remember { mutableStateOf(false) }
    var restartSummary by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Velocidad", style = DnType.title())

        // Main Speedometer panel
        Panel {
            SpeedGauge(res = res)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                MetricBox("PING", res.pingMs?.let { "$it ms" } ?: "—")
                MetricBox("BAJADA", formatMbps(res.downMbps))
                MetricBox("SUBIDA", formatMbps(res.upMbps))
            }

            if (res.phase == SpeedPhase.FAILED && !res.error.isNullOrBlank()) {
                Text("La prueba falló: ${res.error}", color = p.error, fontSize = 13.sp)
            }

            Button(
                onClick = {
                    if (res.isRunning) {
                        speedJob?.cancel()
                        speedJob = null
                    } else {
                        speedJob = scope.launch { SpeedTester.run() }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (res.isRunning) p.surfaceHigh else p.accentPrimary,
                    contentColor = if (res.isRunning) p.text else Color.White
                )
            ) {
                Text(
                    if (res.isRunning) "Cancelar" else "Probar",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            Text(
                "Mide la conexión de este teléfono. Para probar el Wi-Fi, usa el otro equipo.",
                style = DnType.muted(),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Engine vs Direct network comparator
        Panel {
            SectionTitle("Motor contra tu red")
            Text(
                "Descarga unos segundos por los datos del teléfono y luego por el motor de DarkNet, y compara. Consumo de MB variable.",
                style = DnType.muted()
            )
            if (directMbps != null || engineMbps != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    MetricBox("Directo", formatMbps(directMbps))
                    MetricBox("Con DarkNet", formatMbps(engineMbps))
                }
                val d = directMbps
                val e = engineMbps
                if (d != null && e != null && d > 0.0) {
                    val pct = (e / d) * 100.0
                    val verdict = when {
                        pct >= 90.0 -> String.format(Locale.US, "El motor entrega el %.0f %% de tu velocidad directa: sin pérdida apreciable.", pct)
                        pct >= 70.0 -> String.format(Locale.US, "El motor entrega el %.0f %% de tu velocidad directa.", pct)
                        else -> String.format(Locale.US, "El motor entrega el %.0f %%. Repite la prueba: la señal cambia mucho entre una y otra.", pct)
                    }
                    Text(verdict, style = DnType.body(), color = if (pct >= 80.0) p.ok else p.warn)
                }
            }
            if (compareErr != null) {
                Text(compareErr!!, color = p.error, fontSize = 13.sp)
            }
            Button(
                onClick = {
                    if (!isSharing) {
                        onStartSharing()
                    } else if (!comparing) {
                        comparing = true
                        compareErr = null
                        directMbps = null
                        engineMbps = null
                        scope.launch {
                            try {
                                val svc = ShizukuBridge.requireService()
                                val dJson = withContext(Dispatchers.IO) { JSONObject(svc.speedTest("direct")) }
                                if (dJson.has("error")) throw IllegalStateException(dJson.optString("error"))
                                directMbps = dJson.optDouble("mbps")
                                val eJson = withContext(Dispatchers.IO) { JSONObject(svc.speedTest("engine")) }
                                if (eJson.has("error")) throw IllegalStateException(eJson.optString("error"))
                                engineMbps = eJson.optDouble("mbps")
                            } catch (t: Throwable) {
                                compareErr = t.message ?: t.javaClass.simpleName
                            } finally {
                                comparing = false
                            }
                        }
                    }
                },
                enabled = !comparing,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isSharing) p.accentPrimary else p.surfaceHigh,
                    contentColor = if (isSharing) Color.White else p.muted
                )
            ) {
                if (comparing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text(if (isSharing) "Comparar" else "Empieza a compartir para comparar")
                }
            }
        }

        // Video throttle detector
        Panel {
            SectionTitle("¿Tu operadora limita video?")
            Text(
                "Compara una descarga normal frente a un video en streaming para detectar si reducen la velocidad en video.",
                style = DnType.muted()
            )
            if (normalMbps != null || videoMbps != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    MetricBox("Normal", formatMbps(normalMbps))
                    MetricBox("Video", formatMbps(videoMbps))
                }
                val n = normalMbps
                val v = videoMbps
                if (n != null && v != null && n > 0.0) {
                    val ratio = v / n
                    val msg = when {
                        ratio < 0.55 && v < 8.0 -> "Posible límite de video: el video bajó mucho más lento que la descarga normal."
                        ratio >= 0.75 -> "Sin límite aparente de video."
                        else -> "Diferencia moderada; repite la prueba para confirmar."
                    }
                    Text(msg, style = DnType.body(), color = if (ratio < 0.55 && v < 8.0) p.warn else p.ok)
                }
            }
            if (videoErr != null) {
                Text(videoErr!!, color = p.error, fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = {
                    if (testingVideo) return@OutlinedButton
                    testingVideo = true
                    videoErr = null
                    normalMbps = null
                    videoMbps = null
                    scope.launch {
                        try {
                            val svc = ShizukuBridge.requireService()
                            val nJson = withContext(Dispatchers.IO) {
                                JSONObject(svc.speedTestUrl("direct", "https://speed.cloudflare.com/__down?bytes=12000000"))
                            }
                            if (nJson.has("error")) throw IllegalStateException(nJson.optString("error"))
                            normalMbps = nJson.optDouble("mbps")
                            val vJson = withContext(Dispatchers.IO) {
                                JSONObject(svc.speedTestUrl("direct", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4"))
                            }
                            if (vJson.has("error")) throw IllegalStateException(vJson.optString("error"))
                            videoMbps = vJson.optDouble("mbps")
                        } catch (t: Throwable) {
                            videoErr = t.message ?: t.javaClass.simpleName
                        } finally {
                            testingVideo = false
                        }
                    }
                },
                enabled = !testingVideo,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (testingVideo) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = p.accentText)
                } else {
                    Text("Probar límite de video", color = p.accentText)
                }
            }
        }

        // Renew IP & Restart mobile data tools
        Panel {
            SectionTitle("Nueva IP y datos móviles")
            Text(
                "Renueva la IP de tu línea con modo avión breve (y vuelve a levantar el hotspot si estabas compartiendo) o reinicia solo los datos móviles.",
                style = DnType.muted()
            )
            if (renewSummary != null) {
                Text(
                    renewSummary!!,
                    style = DnType.body(),
                    color = when (renewChanged) {
                        true -> p.ok
                        false -> p.warn
                        null -> p.error
                    }
                )
            }
            if (restartSummary != null) {
                Text(restartSummary!!, style = DnType.body())
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (renewingIp || restartingData) return@Button
                        renewingIp = true
                        renewAttempt = if (renewChanged == false) 2 else 1
                        renewSummary = null
                        renewChanged = null
                        scope.launch {
                            try {
                                val svc = ShizukuBridge.requireService()
                                val json = withContext(Dispatchers.IO) { JSONObject(svc.renewIp(renewAttempt)) }
                                if (json.has("error")) {
                                    renewSummary = json.optString("error")
                                    renewChanged = null
                                } else {
                                    val b4 = json.optString("before4")
                                    val a4 = json.optString("after4")
                                    val b6 = json.optString("before6")
                                    val a6 = json.optString("after6")
                                    val sec = json.optDouble("seconds")
                                    val method = json.optString("method")
                                    val changed = NetHelpers.anyIpChanged(b4, a4, b6, a6)
                                    renewChanged = changed
                                    renewSummary = buildString {
                                        append(if (changed) "IP cambiada" else "Misma IP (puedes reintentar con pausa larga)")
                                        append(String.format(Locale.US, " · %.1f s (%s)", sec, method))
                                        if (a4.isNotEmpty()) append("\nIPv4: $b4 → $a4")
                                        if (a6.isNotEmpty()) append("\nIPv6: ${NetHelpers.ipv6Prefix(b6)} → ${NetHelpers.ipv6Prefix(a6)}")
                                    }
                                }
                            } catch (t: Throwable) {
                                renewSummary = t.message ?: t.javaClass.simpleName
                                renewChanged = null
                            } finally {
                                renewingIp = false
                            }
                        }
                    },
                    enabled = !renewingIp && !restartingData,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accentPrimary, contentColor = Color.White)
                ) {
                    if (renewingIp) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Text(if (renewChanged == false) "Reintentar (12 s)" else "Cambiar IP")
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (restartingData || renewingIp) return@OutlinedButton
                        restartingData = true
                        restartSummary = null
                        scope.launch {
                            try {
                                val svc = ShizukuBridge.requireService()
                                val json = withContext(Dispatchers.IO) { JSONObject(svc.restartData()) }
                                restartSummary = if (json.has("error")) {
                                    json.optString("error")
                                } else {
                                    val sec = json.optDouble("seconds")
                                    val b = json.optString("before")
                                    val a = json.optString("after")
                                    String.format(Locale.US, "Datos reiniciados en %.1f s%s", sec, if (a.isNotEmpty()) " ($b → $a)" else "")
                                }
                            } catch (t: Throwable) {
                                restartSummary = t.message ?: t.javaClass.simpleName
                            } finally {
                                restartingData = false
                            }
                        }
                    },
                    enabled = !restartingData && !renewingIp,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (restartingData) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accentText)
                    } else {
                        Text("Reiniciar datos", color = p.accentText)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SpeedGauge(res: SpeedResult) {
    val p = LocalPalette.current
    val shownMbps = when (res.phase) {
        SpeedPhase.DOWNLOAD, SpeedPhase.UPLOAD -> res.liveMbps
        SpeedPhase.DONE -> res.downMbps ?: 0.0
        else -> 0.0
    }
    val targetFrac = if (shownMbps <= 0.0) 0f else (ln(shownMbps + 1.0) / ln(501.0)).toFloat().coerceIn(0f, 1f)
    val animatedFrac by animateFloatAsState(
        targetValue = targetFrac,
        animationSpec = tween(240),
        label = "gaugeFrac"
    )
    val phaseLabel = when (res.phase) {
        SpeedPhase.IDLE -> "LISTO"
        SpeedPhase.PING -> "PING"
        SpeedPhase.DOWNLOAD -> "BAJADA"
        SpeedPhase.UPLOAD -> "SUBIDA"
        SpeedPhase.DONE -> "RESULTADO"
        SpeedPhase.FAILED -> "FALLÓ"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(185.dp)) {
            val stroke = 14.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = p.surfaceHigh,
                startAngle = 140f,
                sweepAngle = 260f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            if (animatedFrac > 0.005f) {
                drawArc(
                    brush = Brush.sweepGradient(listOf(p.accentPrimary, p.accentSecondary, p.accentPrimary)),
                    startAngle = 140f,
                    sweepAngle = 260f * animatedFrac,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(phaseLabel, style = DnType.label())
            val numStr = if (shownMbps >= 100.0) {
                String.format(Locale.US, "%.0f", shownMbps)
            } else {
                String.format(Locale.US, "%.1f", shownMbps)
            }
            Text(numStr, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = p.text)
            Text("Mbps", style = DnType.muted())
        }
    }
}

@Composable
private fun MetricBox(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = DnType.label())
        Text(value, style = DnType.body(), fontWeight = FontWeight.SemiBold)
    }
}

private fun formatMbps(v: Double?): String {
    if (v == null) return "—"
    return when {
        v >= 100.0 -> String.format(Locale.US, "%.0f Mbps", v)
        v >= 1.0 -> String.format(Locale.US, "%.1f Mbps", v)
        v > 0.0 -> String.format(Locale.US, "%.0f kbps", v * 1000.0)
        else -> "0 Mbps"
    }
}
