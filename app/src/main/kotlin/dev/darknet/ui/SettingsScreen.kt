package dev.darknet.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.darknet.BuildConfig
import dev.darknet.ShizukuBridge
import dev.darknet.ShizukuState
import dev.darknet.data.DnsPresets
import dev.darknet.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class DiagCheck(
    val name: String,
    val state: String,
    val detail: String
)

@Composable
fun SettingsScreen(
    settings: Settings,
    shizukuState: ShizukuState,
    logs: List<String>,
    onFastEngine: (Boolean) -> Unit,
    onUsb: (Boolean) -> Unit,
    onBbr: (Boolean) -> Unit,
    onMtu: (String) -> Unit,
    onCombine: (Boolean) -> Unit,
    onTheme: (String) -> Unit,
    onAccent: (String) -> Unit,
    onSpeedIcon: (Boolean) -> Unit,
    onDns: (String) -> Unit,
    onVpnLock: (Boolean) -> Unit,
    onBand: (String) -> Unit,
    onQuotaGb: (Int) -> Unit,
    onQuotaResetDay: (Int) -> Unit,
    onQuotaStop: (Boolean) -> Unit,
    onIdleMinutes: (Int) -> Unit,
    onDeviceAlerts: (Boolean) -> Unit,
    onStabilityAlerts: (Boolean) -> Unit,
    onAutoRestartData: (Boolean) -> Unit,
    onHeatLimit: (Int) -> Unit,
    onHeatStop: (Boolean) -> Unit,
    onLock: (Boolean) -> Unit,
    onRequestShizuku: () -> Unit,
    onLoadLogs: () -> Unit,
    onClearLogs: () -> Unit
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var diagnosing by remember { mutableStateOf(false) }
    var checks by remember { mutableStateOf<List<DiagCheck>>(emptyList()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Ajustes", style = DnType.title())

        // 1. Motor
        Panel {
            SectionTitle("Motor")
            SwitchRow(
                title = "Motor rápido",
                subtitle = "Usa el TCP de Android para mover los datos más rápido.",
                checked = settings.fastEngine,
                onCheckedChange = onFastEngine
            )
            SwitchRow(
                title = "Compartir también por USB",
                subtitle = "Incluye un cable USB además del hotspot Wi-Fi.",
                checked = settings.usb,
                onCheckedChange = onUsb
            )
            SwitchRow(
                title = "BBR",
                subtitle = "Control de congestión moderno para mayor velocidad en redes móviles.",
                checked = settings.bbr,
                onCheckedChange = onBbr
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("MTU", style = DnType.body(), fontWeight = FontWeight.Medium)
                Text("Tamaño máximo de paquete. “Automático” usa el que indica tu operadora.", style = DnType.muted())
                ChipRow(
                    options = listOf(
                        "auto" to "Automático",
                        "1500" to "1500",
                        "1460" to "1460",
                        "1420" to "1420",
                        "1400" to "1400",
                        "1360" to "1360",
                        "1280" to "1280"
                    ),
                    selected = settings.mtu,
                    onSelect = onMtu
                )
            }
            SwitchRow(
                title = "Sumar Wi‑Fi y datos",
                subtitle = "Si el teléfono está conectado a un Wi-Fi y tiene datos, reparte las conexiones entre los dos. Gasta datos móviles aunque haya Wi-Fi.",
                checked = settings.combine,
                onCheckedChange = onCombine,
                enabled = !settings.vpnLock
            )
            Text("Los cambios se aplican la próxima vez que empiezas a compartir.", style = DnType.muted())
        }

        // 2. Apariencia
        Panel {
            SectionTitle("Apariencia")
            Text("Tema", style = DnType.body(), fontWeight = FontWeight.Medium)
            ChipRow(
                options = listOf("dark" to "Oscuro", "light" to "Claro", "system" to "Sistema"),
                selected = settings.theme,
                onSelect = onTheme
            )
            Text("Color", style = DnType.body(), fontWeight = FontWeight.Medium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Accent.entries.forEach { acc ->
                    val selected = acc.name.equals(settings.accent, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(acc.primary)
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) p.text else p.border,
                                shape = CircleShape
                            )
                            .clickable { onAccent(acc.name) }
                    )
                }
            }
            SwitchRow(
                title = "Velocidad en la barra de estado",
                subtitle = "Muestra los Mbps en vivo como icono arriba de la pantalla.",
                checked = settings.speedIcon,
                onCheckedChange = onSpeedIcon
            )
        }

        // 3. Red de los dispositivos
        Panel {
            SectionTitle("Red de los dispositivos")
            Text("DNS", style = DnType.body(), fontWeight = FontWeight.Medium)
            Text(
                "Traduce los nombres de las páginas. “Automático” mide cuál responde más rápido en tu red cada vez que empiezas a compartir.",
                style = DnType.muted()
            )
            ChipRow(
                options = DnsPresets.labels.entries.map { it.key to it.value },
                selected = settings.dns,
                onSelect = onDns
            )
            if (settings.dns == "auto" && settings.dnsAutoResult.isNotBlank()) {
                Text("Última elección: ${settings.dnsAutoResult}", style = DnType.muted(), color = p.accentText)
            }
            Text(
                "Se aplica la próxima vez que empiezas a compartir. Apps con su propio DNS seguro pueden ignorarlo.",
                style = DnType.muted()
            )
            HorizontalDivider(color = p.border.copy(alpha = 0.5f))
            SwitchRow(
                title = "Salir solo por tu VPN",
                subtitle = "Todo el tráfico del hotspot sale por tu VPN activa y se bloquea si la VPN cae.",
                checked = settings.vpnLock,
                onCheckedChange = onVpnLock
            )
        }

        // 4. Hotspot
        Panel {
            SectionTitle("Hotspot")
            Text("Banda Wi‑Fi", style = DnType.body(), fontWeight = FontWeight.Medium)
            Text(
                "5 GHz es la más rápida y compatible con iPhone. 6 GHz necesita WPA3 y equipos recientes; 2.4 GHz llega más lejos pero es más lenta.",
                style = DnType.muted()
            )
            ChipRow(
                options = listOf("auto" to "Automático", "2" to "2.4 GHz", "5" to "5 GHz", "6" to "6 GHz"),
                selected = settings.band,
                onSelect = onBand
            )
            Text(
                "Se aplica la próxima vez que empiezas a compartir y también cambia la banda en los ajustes del teléfono.",
                style = DnType.muted()
            )
        }

        // 5. Plan de datos
        Panel {
            SectionTitle("Plan de datos")
            Text("Límite mensual (GB)", style = DnType.body(), fontWeight = FontWeight.Medium)
            ChipRow(
                options = listOf(0 to "Sin límite", 10 to "10 GB", 20 to "20 GB", 30 to "30 GB", 50 to "50 GB", 100 to "100 GB"),
                selected = settings.quotaGb,
                onSelect = onQuotaGb
            )
            if (settings.quotaGb > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Día de reinicio del ciclo: ${settings.quotaResetDay}", style = DnType.body())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onQuotaResetDay((settings.quotaResetDay - 1).coerceAtLeast(1)) },
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("−", color = p.text) }
                        OutlinedButton(
                            onClick = { onQuotaResetDay((settings.quotaResetDay + 1).coerceAtMost(28)) },
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("+", color = p.text) }
                    }
                }
                SwitchRow(
                    title = "Detener al llegar al límite",
                    subtitle = "Apaga el hotspot automáticamente al consumir tu plan.",
                    checked = settings.quotaStop,
                    onCheckedChange = onQuotaStop
                )
            }
        }

        // 6. Automático
        Panel {
            SectionTitle("Automático")
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Apagar si no hay nadie", style = DnType.body(), fontWeight = FontWeight.Medium)
                Text("Tras este tiempo sin dispositivos conectados.", style = DnType.muted())
                ChipRow(
                    options = listOf(0 to "Nunca", 5 to "5 min", 10 to "10 min", 15 to "15 min", 30 to "30 min", 60 to "60 min"),
                    selected = settings.idleMinutes,
                    onSelect = onIdleMinutes
                )
            }
            SwitchRow(
                title = "Avisos de conexión",
                subtitle = "Notificación y vibración cuando alguien entra o sale.",
                checked = settings.deviceAlerts,
                onCheckedChange = onDeviceAlerts
            )
            SwitchRow(
                title = "Avisos de estabilidad",
                subtitle = "Te avisa si pierdes la red, si vuelve o si la latencia sube demasiado.",
                checked = settings.stabilityAlerts,
                onCheckedChange = onStabilityAlerts
            )
            SwitchRow(
                title = "Reiniciar datos si se traban",
                subtitle = "Si internet se corta por completo, renueva la conexión automáticamente (máx. cada 15 min).",
                checked = settings.autoRestartData,
                onCheckedChange = onAutoRestartData
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Protección de temperatura", style = DnType.body(), fontWeight = FontWeight.Medium)
                Text("Avisa cuando la batería llega a esta temperatura.", style = DnType.muted())
                ChipRow(
                    options = listOf(0 to "Off", 40 to "40 °C", 43 to "43 °C", 45 to "45 °C", 48 to "48 °C"),
                    selected = settings.heatLimit,
                    onSelect = onHeatLimit
                )
            }
            if (settings.heatLimit > 0) {
                SwitchRow(
                    title = "Pausar al llegar al límite",
                    subtitle = "Deja de compartir para que el teléfono se enfríe.",
                    checked = settings.heatStop,
                    onCheckedChange = onHeatStop
                )
            }
        }

        // 7. Seguridad
        Panel {
            SectionTitle("Seguridad")
            SwitchRow(
                title = "Bloqueo con huella o PIN",
                subtitle = "Pide tu huella, cara o PIN para abrir DarkNet y oculta la vista previa en apps recientes.",
                checked = settings.lock,
                onCheckedChange = onLock
            )
        }

        // 8. Shizuku & Registro
        Panel {
            SectionTitle("Shizuku")
            val shizukuDesc = when (shizukuState) {
                ShizukuState.NOT_INSTALLED -> "Shizuku no está instalado."
                ShizukuState.NOT_RUNNING -> "Shizuku está instalado pero apagado: ábrelo y pulsa Iniciar."
                ShizukuState.NO_PERMISSION -> "Shizuku está activo: falta darle permiso a DarkNet."
                ShizukuState.READY -> "✓ Shizuku listo y con permiso"
            }
            Text(
                shizukuDesc,
                style = DnType.body(),
                color = if (shizukuState == ShizukuState.READY) p.ok else p.warn
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (shizukuState != ShizukuState.READY) {
                    Button(
                        onClick = {
                            if (shizukuState == ShizukuState.NO_PERMISSION) onRequestShizuku()
                            else openOrInstallShizuku(context, shizukuState)
                        },
                        shape = RoundedCornerShape(12.dp),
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
                OutlinedButton(
                    onClick = { if (logs.isEmpty()) onLoadLogs() else onClearLogs() },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (logs.isEmpty()) "Ver registro" else "Ocultar", color = p.accentText)
                }
            }

            if (logs.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Registro", style = DnType.label())
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText("DarkNet Log", logs.joinToString("\n")))
                            Toast.makeText(context, "Registro copiado", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copiar registro", tint = p.muted, modifier = Modifier.size(18.dp))
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.background)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    logs.takeLast(120).forEach { line ->
                        Text(
                            text = line,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = p.text,
                            lineHeight = 14.sp
                        )
                    }
                }
            }
        }

        // 9. Diagnóstico
        Panel {
            SectionTitle("Diagnóstico")
            Text("Comprobar la ruta y el acceso a DNS", style = DnType.muted())
            Button(
                onClick = {
                    if (diagnosing) return@Button
                    diagnosing = true
                    scope.launch {
                        checks = try {
                            val raw = withContext(Dispatchers.IO) { ShizukuBridge.requireService().diagnose() }
                            val arr = JSONArray(raw)
                            List(arr.length()) { i ->
                                val o = arr.getJSONObject(i)
                                DiagCheck(o.optString("name"), o.optString("state"), o.optString("detail"))
                            }
                        } catch (t: Throwable) {
                            listOf(DiagCheck("Comprobación", "fail", t.message ?: "error"))
                        } finally {
                            diagnosing = false
                        }
                    }
                },
                enabled = !diagnosing,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accentPrimary, contentColor = Color.White)
            ) {
                if (diagnosing) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                        Text("Comprobando…")
                    }
                } else {
                    Text("Comprobar la red")
                }
            }

            if (checks.isNotEmpty()) {
                checks.forEachIndexed { idx, chk ->
                    if (idx > 0) HorizontalDivider(color = p.border.copy(alpha = 0.4f))
                    val (icon, tint) = when (chk.state) {
                        "ok" -> Icons.Filled.CheckCircle to p.ok
                        "warn" -> Icons.Filled.Warning to p.warn
                        "fail" -> Icons.Filled.Error to p.error
                        else -> Icons.Filled.Info to p.accentText
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(chk.name, style = DnType.body(), fontWeight = FontWeight.Medium)
                            Text(chk.detail, style = DnType.muted())
                        }
                    }
                }
            }
        }

        // 10. Acerca de
        Panel {
            SectionTitle("Acerca de")
            Text("DarkNet ${BuildConfig.VERSION_NAME}", style = DnType.body(), fontWeight = FontWeight.SemiBold)
            Text("Creada por zeussavage22.", style = DnType.muted())
            Text("Usa Shizuku (Apache-2.0) y gVisor (Apache-2.0).", style = DnType.muted())
            Text("Compartir datos puede ir contra el contrato de tu operadora.", style = DnType.muted())
        }

        Spacer(Modifier.height(12.dp))
    }
}
