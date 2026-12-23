package dev.darknet

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import dev.darknet.data.Settings
import dev.darknet.data.SettingsStore
import dev.darknet.ui.ActivityScreen
import dev.darknet.ui.DarkNetTheme
import dev.darknet.ui.DevicesScreen
import dev.darknet.ui.DnType
import dev.darknet.ui.HomeScreen
import dev.darknet.ui.LocalPalette
import dev.darknet.ui.OnboardingScreen
import dev.darknet.ui.SettingsScreen
import dev.darknet.ui.SpeedScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class DarkNetTab(val label: String, val icon: ImageVector) {
    HOME("Inicio", Icons.Filled.Home),
    ACTIVITY("Actividad", Icons.Filled.BarChart),
    SPEED("Velocidad", Icons.Filled.Speed),
    DEVICES("Equipos", Icons.Filled.Devices),
    SETTINGS("Ajustes", Icons.Filled.Settings)
}

class MainActivity : FragmentActivity() {

    private val settingsStore by lazy { SettingsStore(this) }
    private val unlockedState = mutableStateOf(false)
    private val authErrorState = mutableStateOf("")
    private var backgroundedAtElapsed: Long = 0L

    private val authenticators =
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val missingPerms = listOf(
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.READ_PHONE_STATE
        ).filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missingPerms.isNotEmpty()) {
            requestPermissions(missingPerms.toTypedArray(), 1)
        }

        // Re-attach ShareService if PrivilegedService is already active
        lifecycleScope.launch {
            if (ShizukuBridge.state.value == ShizukuState.READY && !ShareService.status.value.isActive) {
                val active = runCatching {
                    val raw = withContext(Dispatchers.IO) { ShizukuBridge.requireService().status() }
                    JSONObject(raw).optString("state") == "active"
                }.getOrDefault(false)
                if (active) {
                    ShareService.start(this@MainActivity)
                }
            }
        }

        setContent {
            val settings by settingsStore.flow.collectAsState(initial = Settings())
            val status by ShareService.status.collectAsState()
            val shizuku by ShizukuBridge.state.collectAsState()
            val unlocked by unlockedState
            val authError by authErrorState
            val scope = rememberCoroutineScope()

            // Dynamically toggle FLAG_SECURE when biometric lock is enabled
            LaunchedEffect(settings.lock) {
                if (settings.lock) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            // Native smooth entrance motion (replaces fragile AnimatedActivityFactory)
            val entrance = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                entrance.animateTo(1f, tween(310, easing = CubicBezierEasing(0.2f, 0.75f, 0.2f, 1f)))
            }

            DarkNetTheme(themeMode = settings.theme, accentName = settings.accent) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(LocalPalette.current.background)
                        .graphicsLayer {
                            alpha = 0.65f + (0.35f * entrance.value)
                            translationY = (1f - entrance.value) * 12.dp.toPx()
                        }
                ) {
                    when {
                        settings.lock && !unlocked -> {
                            LaunchedEffect(Unit) {
                                authenticate("Desbloquear DarkNet", requireDevice = false) {
                                    unlockedState.value = true
                                }
                            }
                            LockScreen(
                                error = authError,
                                onUnlock = {
                                    authenticate("Desbloquear DarkNet", requireDevice = false) {
                                        unlockedState.value = true
                                    }
                                }
                            )
                        }
                        !settings.onboarded -> {
                            OnboardingScreen(
                                shizukuState = shizuku,
                                onRequestShizuku = { ShizukuBridge.requestPermission() },
                                onDone = { scope.launch { settingsStore.setOnboarded(true) } }
                            )
                        }
                        else -> {
                            var tab by remember { mutableStateOf(DarkNetTab.HOME) }
                            var logs by remember { mutableStateOf<List<String>>(emptyList()) }

                            Scaffold(
                                containerColor = LocalPalette.current.background,
                                bottomBar = {
                                    BottomBar(selected = tab, onSelect = { tab = it })
                                }
                            ) { innerPadding ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .statusBarsPadding()
                                        .padding(bottom = innerPadding.calculateBottomPadding())
                                ) {
                                    AnimatedContent(targetState = tab, label = "tab") { activeTab ->
                                        when (activeTab) {
                                            DarkNetTab.HOME -> HomeScreen(
                                                status = status,
                                                shizukuState = shizuku,
                                                fastEngineEnabled = settings.fastEngine,
                                                quotaGb = settings.quotaGb,
                                                quotaResetDay = settings.quotaResetDay,
                                                onToggle = {
                                                    if (status.isActive) ShareService.stop(this@MainActivity)
                                                    else ShareService.start(this@MainActivity)
                                                },
                                                onRequestShizuku = { ShizukuBridge.requestPermission() }
                                            )
                                            DarkNetTab.ACTIVITY -> ActivityScreen()
                                            DarkNetTab.SPEED -> SpeedScreen(
                                                isSharing = status.isActive,
                                                onStartSharing = { ShareService.start(this@MainActivity) }
                                            )
                                            DarkNetTab.DEVICES -> DevicesScreen(
                                                status = status,
                                                shizukuReady = shizuku == ShizukuState.READY
                                            )
                                            DarkNetTab.SETTINGS -> SettingsScreen(
                                                settings = settings,
                                                shizukuState = shizuku,
                                                logs = logs,
                                                onFastEngine = { v -> scope.launch { settingsStore.setFastEngine(v) } },
                                                onUsb = { v -> scope.launch { settingsStore.setUsb(v) } },
                                                onBbr = { v -> scope.launch { settingsStore.setBbr(v) } },
                                                onMtu = { v -> scope.launch { settingsStore.setMtu(v) } },
                                                onCombine = { v -> scope.launch { settingsStore.setCombine(v) } },
                                                onTheme = { v -> scope.launch { settingsStore.setTheme(v) } },
                                                onAccent = { v -> scope.launch { settingsStore.setAccent(v) } },
                                                onSpeedIcon = { v -> scope.launch { settingsStore.setSpeedIcon(v) } },
                                                onDns = { v -> scope.launch { settingsStore.setDns(v) } },
                                                onVpnLock = { v -> scope.launch { settingsStore.setVpnLock(v) } },
                                                onBand = { v -> scope.launch { settingsStore.setBand(v) } },
                                                onQuotaGb = { v -> scope.launch { settingsStore.setQuotaGb(v) } },
                                                onQuotaResetDay = { v -> scope.launch { settingsStore.setQuotaResetDay(v) } },
                                                onQuotaStop = { v -> scope.launch { settingsStore.setQuotaStop(v) } },
                                                onIdleMinutes = { v -> scope.launch { settingsStore.setIdleMinutes(v) } },
                                                onDeviceAlerts = { v -> scope.launch { settingsStore.setDeviceAlerts(v) } },
                                                onStabilityAlerts = { v -> scope.launch { settingsStore.setStabilityAlerts(v) } },
                                                onAutoRestartData = { v -> scope.launch { settingsStore.setAutoRestartData(v) } },
                                                onHeatLimit = { v -> scope.launch { settingsStore.setHeatLimit(v) } },
                                                onHeatStop = { v -> scope.launch { settingsStore.setHeatStop(v) } },
                                                onLock = { enable ->
                                                    authenticate(
                                                        title = if (enable) "Activar el bloqueo" else "Quitar el bloqueo",
                                                        requireDevice = enable
                                                    ) {
                                                        unlockedState.value = true
                                                        scope.launch { settingsStore.setLock(enable) }
                                                    }
                                                },
                                                onRequestShizuku = { ShizukuBridge.requestPermission() },
                                                onLoadLogs = {
                                                    scope.launch {
                                                        logs = withContext(Dispatchers.IO) { ShizukuBridge.readLogs() }
                                                    }
                                                },
                                                onClearLogs = { logs = emptyList() }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Use monotonic elapsedRealtime() so clock/NTP changes cannot bypass the 30s re-lock timer
        if (backgroundedAtElapsed > 0L && SystemClock.elapsedRealtime() - backgroundedAtElapsed > 30_000L) {
            unlockedState.value = false
        }
    }

    override fun onStop() {
        super.onStop()
        backgroundedAtElapsed = SystemClock.elapsedRealtime()
    }

    override fun onResume() {
        super.onResume()
        ShizukuBridge.onActivityResumed()
    }

    private fun authenticate(title: String, requireDevice: Boolean, onSuccess: () -> Unit) {
        val canAuth = BiometricManager.from(applicationContext).canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            val msg = "Configura una huella, cara o PIN en los ajustes del teléfono para usar el bloqueo."
            authErrorState.value = msg
            if (requireDevice) {
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            } else {
                onSuccess()
            }
            return
        }
        val prompt = BiometricPrompt(
            this,
            mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authErrorState.value = ""
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authErrorState.value = errString.toString()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle("Usa tu huella, cara o PIN")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }
}

@Composable
private fun LockScreen(error: String, onUnlock: () -> Unit) {
    val p = LocalPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(p.surfaceHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Lock, null, tint = p.accentText, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text("DarkNet bloqueado", style = DnType.heading())
        if (error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(error, color = p.warn, fontSize = 13.sp)
        }
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = onUnlock,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = p.accentPrimary, contentColor = Color.White)
        ) {
            Text("Desbloquear", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun BottomBar(selected: DarkNetTab, onSelect: (DarkNetTab) -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.surface)
            .border(width = 1.dp, color = p.border)
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        DarkNetTab.entries.forEach { item ->
            val active = item == selected
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (active) p.accentPrimary.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onSelect(item) }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.label,
                    tint = if (active) p.accentText else p.muted,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = item.label,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) p.accentText else p.muted,
                    maxLines = 1
                )
            }
        }
    }
}
