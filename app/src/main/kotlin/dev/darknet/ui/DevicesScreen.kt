package dev.darknet.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.darknet.ShizukuBridge
import dev.darknet.data.Device
import dev.darknet.data.ShareStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private data class HotspotDetails(
    val ssid: String,
    val password: String,
    val security: Int
)

@Composable
fun DevicesScreen(
    status: ShareStatus,
    shizukuReady: Boolean
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hotspot by remember { mutableStateOf<HotspotDetails?>(null) }
    var hotspotErr by remember { mutableStateOf<String?>(null) }
    var loadingHotspot by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }

    fun loadHotspot() {
        if (!shizukuReady || loadingHotspot) return
        loadingHotspot = true
        hotspotErr = null
        scope.launch {
            try {
                val raw = withContext(Dispatchers.IO) { ShizukuBridge.requireService().hotspotInfo() }
                val json = JSONObject(raw)
                if (json.has("error")) {
                    hotspotErr = json.optString("error")
                } else {
                    hotspot = HotspotDetails(
                        ssid = json.optString("ssid"),
                        password = json.optString("password"),
                        security = json.optInt("security", 1)
                    )
                }
            } catch (t: Throwable) {
                hotspotErr = t.message ?: t.javaClass.simpleName
            } finally {
                loadingHotspot = false
            }
        }
    }

    LaunchedEffect(shizukuReady) {
        if (shizukuReady && hotspot == null) loadHotspot()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Dispositivos", style = DnType.title())

        // Connected devices list
        Panel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionTitle("Conectados")
                if (status.isActive) {
                    StatusPill("${status.devices.size}", p.accentText)
                }
            }

            if (!status.isActive) {
                Text("Empieza a compartir para ver quién se conecta.", style = DnType.muted())
            } else if (status.devices.isEmpty()) {
                Text("Nadie conectado todavía.", style = DnType.muted())
            } else {
                status.devices.forEachIndexed { idx, device ->
                    if (idx > 0) HorizontalDivider(color = p.border.copy(alpha = 0.5f))
                    DeviceRow(device)
                }
            }
        }

        // Hotspot QR & Password panel
        Panel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionTitle("Conectarse con QR")
                if (shizukuReady) {
                    IconButton(onClick = { loadHotspot() }, enabled = !loadingHotspot) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Actualizar", tint = p.muted)
                    }
                }
            }

            when {
                !shizukuReady -> {
                    Text("Activa Shizuku para leer el nombre y contraseña del hotspot.", style = DnType.muted())
                }
                loadingHotspot && hotspot == null -> {
                    Text("Leyendo el hotspot…", style = DnType.muted())
                }
                hotspotErr != null && hotspot == null -> {
                    Text("No se pudo leer el hotspot: $hotspotErr", color = p.error, fontSize = 13.sp)
                }
                hotspot != null -> {
                    val info = hotspot!!
                    val qrBmp = remember(info) { generateWifiQr(info) }
                    if (qrBmp != null) {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(220.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color.White)
                                    .padding(12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    bitmap = qrBmp.asImageBitmap(),
                                    contentDescription = "Código QR Wi-Fi",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(info.ssid.ifBlank { "Hotspot" }, style = DnType.section())
                        if (info.password.isNotEmpty() && info.security != 0) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showPassword = !showPassword }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (showPassword) "Contraseña: ${info.password}" else "Toca para ver la contraseña",
                                    style = DnType.body(),
                                    color = p.accentText
                                )
                                IconButton(
                                    onClick = {
                                        val cm = context.getSystemService(ClipboardManager::class.java)
                                        cm?.setPrimaryClip(ClipData.newPlainText("Hotspot", info.password))
                                        Toast.makeText(context, "Contraseña copiada", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copiar", tint = p.muted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        Text("Abre la cámara del otro teléfono y lee el código QR.", style = DnType.muted())
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun DeviceRow(device: Device) {
    val p = LocalPalette.current
    val lower = device.name.lowercase()
    val isPc = lower.contains("pc") || lower.contains("laptop") || lower.contains("mac") ||
        lower.contains("desktop") || lower.contains("win") || lower.contains("linux")

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(p.surfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (device.isUsb) Icons.Filled.Usb else if (isPc) Icons.Filled.Computer else Icons.Filled.PhoneAndroid,
                contentDescription = null,
                tint = p.accentText,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                device.name.ifBlank { "Dispositivo sin nombre" },
                style = DnType.body(),
                fontWeight = FontWeight.Medium
            )
            val meta = listOf(device.ip, device.mac).filter { it.isNotBlank() }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(meta, style = DnType.muted(), fontSize = 12.sp)
            }
        }
        Icon(
            imageVector = if (device.isUsb) Icons.Filled.Usb else Icons.Filled.Wifi,
            contentDescription = null,
            tint = p.muted,
            modifier = Modifier.size(18.dp)
        )
    }
}

private fun escapeWifiQr(s: String): String = s
    .replace("\\", "\\\\")
    .replace(";", "\\;")
    .replace(",", "\\,")
    .replace(":", "\\:")
    .replace("\"", "\\\"")

private fun generateWifiQr(info: HotspotDetails): Bitmap? = runCatching {
    val type = when {
        info.password.isEmpty() || info.security == 0 -> "nopass"
        info.security >= 2 -> "SAE"
        else -> "WPA"
    }
    val payload = if (type == "nopass") {
        "WIFI:T:nopass;S:${escapeWifiQr(info.ssid)};;"
    } else {
        "WIFI:T:$type;S:${escapeWifiQr(info.ssid)};P:${escapeWifiQr(info.password)};;"
    }
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 1
    )
    val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 440, 440, hints)
    val w = matrix.width
    val h = matrix.height
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
        val offset = y * w
        for (x in 0 until w) {
            pixels[offset + x] = if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
    }
    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, w, 0, 0, w, h)
    }
}.getOrNull()
