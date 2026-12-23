package dev.darknet.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.darknet.ShizukuState
import rikka.shizuku.ShizukuProvider

fun openOrInstallShizuku(context: Context, state: ShizukuState) {
    if (state == ShizukuState.NOT_INSTALLED) {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=${ShizukuProvider.MANAGER_APPLICATION_ID}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    } else {
        val launch = context.packageManager.getLaunchIntentForPackage(ShizukuProvider.MANAGER_APPLICATION_ID)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(launch) }
        }
    }
}

@Composable
fun OnboardingScreen(
    shizukuState: ShizukuState,
    onRequestShizuku: () -> Unit,
    onDone: () -> Unit
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    var page by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(3) { idx ->
                val active = idx == page
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .height(6.dp)
                        .size(width = if (active) 24.dp else 8.dp, height = 6.dp)
                        .clip(CircleShape)
                        .background(if (active) p.accentPrimary else p.border)
                )
            }
        }

        AnimatedContent(targetState = page, label = "onboarding") { step ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                val icon = when (step) {
                    0 -> Icons.Filled.Hub
                    1 -> Icons.Filled.Wifi
                    else -> Icons.Filled.Key
                }
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(p.accentPrimary.copy(alpha = 0.25f), p.accentSecondary.copy(alpha = 0.25f))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = p.accentText,
                        modifier = Modifier.size(40.dp)
                    )
                }

                when (step) {
                    0 -> {
                        Text("Bienvenido a DarkNet", style = DnType.title(), textAlign = TextAlign.Center)
                        Text(
                            "Comparte el internet de tu teléfono por hotspot a través de un túnel propio, con un motor que usa el TCP de Android para ir más rápido. No necesitas root.",
                            style = DnType.muted(),
                            textAlign = TextAlign.Center,
                            lineHeight = 20.sp
                        )
                    }
                    1 -> {
                        Text("Dos consejos", style = DnType.title(), textAlign = TextAlign.Center)
                        Panel {
                            Text(
                                "Para la mejor velocidad, pon tu hotspot en 5 GHz: Ajustes → Conexiones → Mobile Hotspot → Configurar → Banda.",
                                style = DnType.body(),
                                lineHeight = 20.sp
                            )
                            Text(
                                "Si algo falla, Ajustes → Ver registro dice exactamente dónde.",
                                style = DnType.muted(),
                                lineHeight = 20.sp
                            )
                        }
                    }
                    else -> {
                        Text("Conecta Shizuku", style = DnType.title(), textAlign = TextAlign.Center)
                        Text(
                            "DarkNet usa Shizuku para controlar el hotspot con permisos del sistema. Se activa una vez con la depuración inalámbrica.",
                            style = DnType.muted(),
                            textAlign = TextAlign.Center,
                            lineHeight = 20.sp
                        )
                        val statusText = when (shizukuState) {
                            ShizukuState.NOT_INSTALLED -> "Shizuku no está instalado."
                            ShizukuState.NOT_RUNNING -> "Shizuku no está activo."
                            ShizukuState.NO_PERMISSION -> "Falta el permiso para DarkNet."
                            ShizukuState.READY -> "Conectado y con permiso."
                        }
                        val statusColor = if (shizukuState == ShizukuState.READY) p.ok else p.warn
                        StatusPill(text = statusText, color = statusColor)

                        if (shizukuState != ShizukuState.READY) {
                            OutlinedButton(
                                onClick = {
                                    if (shizukuState == ShizukuState.NO_PERMISSION) {
                                        onRequestShizuku()
                                    } else {
                                        openOrInstallShizuku(context, shizukuState)
                                    }
                                },
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(
                                    when (shizukuState) {
                                        ShizukuState.NOT_INSTALLED -> "Instalar Shizuku"
                                        ShizukuState.NOT_RUNNING -> "Abrir Shizuku"
                                        else -> "Conceder permiso"
                                    },
                                    color = p.accentText
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (page > 0) {
                TextButton(onClick = { page-- }) {
                    Text("Atrás", color = p.muted)
                }
            } else {
                Spacer(Modifier.size(1.dp))
            }

            Button(
                onClick = {
                    if (page < 2) page++ else onDone()
                },
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = p.accentPrimary,
                    contentColor = Color.White
                )
            ) {
                Text(
                    text = if (page < 2) "Siguiente" else "Empezar",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
    }
}
