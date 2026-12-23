package dev.darknet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.BatteryManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.service.quicksettings.TileService
import dev.darknet.data.DnsPresets
import dev.darknet.data.Formatters
import dev.darknet.data.Health
import dev.darknet.data.NetHelpers
import dev.darknet.data.SessionRecord
import dev.darknet.data.Settings
import dev.darknet.data.SettingsStore
import dev.darknet.data.ShareState
import dev.darknet.data.ShareStatus
import dev.darknet.data.UsageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.time.LocalDate
import java.util.Locale

class ShareService : Service() {

    companion object {
        const val ACTION_STOP = "dev.darknet.STOP"
        private const val CHANNEL_SHARING = "sharing"
        private const val CHANNEL_ALERTS = "alerts"
        private const val NOTIF_ID = 1

        private val _status = MutableStateFlow(ShareStatus())
        val status: StateFlow<ShareStatus> = _status.asStateFlow()

        private val _health = MutableStateFlow(Health())
        val health: StateFlow<Health> = _health.asStateFlow()

        private val _speedHistory = MutableStateFlow<List<Pair<Long, Long>>>(emptyList())
        val speedHistory: StateFlow<List<Pair<Long, Long>>> = _speedHistory.asStateFlow()

        private val bandMap: Map<String, Int> = mapOf("2" to 1, "5" to 2, "6" to 4)

        fun start(context: Context) {
            context.startForegroundService(Intent(context, ShareService::class.java))
        }

        fun stop(context: Context) {
            context.startForegroundService(
                Intent(context, ShareService::class.java).setAction(ACTION_STOP)
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settingsStore: SettingsStore by lazy { SettingsStore(this) }

    private lateinit var nm: NotificationManager
    private lateinit var pm: PowerManager
    private lateinit var openAppIntent: PendingIntent
    private lateinit var stopActionIntent: PendingIntent

    private var pollJob: Job? = null
    private var healthJob: Job? = null

    private var sessionStartMs: Long = 0L
    private var sessionBytes: Long = 0L
    private var sessionPeakDevices: Int = 0
    private var lastNonEmptyMs: Long = 0L
    private var knownDevices: Map<String, String> = emptyMap()
    private var lastSaveMs: Long = 0L
    private var lastAutoRestartMs: Long = 0L
    private var heatAlertSent: Boolean = false
    private var lastHeatCheckMs: Long = 0L
    private var lastScreenOffNotifMs: Long = 0L
    private var lastWidgetSignature: String = ""

    @Volatile
    private var showSpeedIcon: Boolean = true

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        pm = getSystemService(PowerManager::class.java)

        // Create notification channels once instead of every second
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SHARING, "Compartir internet", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Avisos", NotificationManager.IMPORTANCE_DEFAULT)
        )

        openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        stopActionIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ShareService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            NOTIF_ID,
            buildNotification(_status.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        if (intent?.action == ACTION_STOP) {
            beginStop(null)
            return START_NOT_STICKY
        }
        val cur = _status.value
        if (cur.isActive || cur.isBusy) {
            return START_NOT_STICKY
        }
        _status.value = ShareStatus(state = ShareState.STARTING)
        scope.launch { startSharing() }
        return START_NOT_STICKY
    }

    private suspend fun startSharing() {
        try {
            val s = settingsStore.flow.first()
            showSpeedIcon = s.speedIcon
            val dnsList = resolveDnsServers(s)
            val cfg = JSONObject()
                .put("fastEngine", s.fastEngine)
                .put("usb", s.usb)
                .put("dns", JSONArray(dnsList))
                .put("band", bandMap[s.band] ?: 0)
                .put("mtu", s.mtu)
                .put("bbr", s.bbr)
                .put("combine", s.combine)
                .put("vpnLock", s.vpnLock)

            val raw = ShizukuBridge.requireService().start(cfg.toString())
            val parsed = NetHelpers.parseShareStatus(raw, null, 0L)
            publishStatus(parsed, forceWidget = true)
            if (parsed.isActive) {
                startWatchers()
            } else {
                stopSelf()
            }
        } catch (t: Throwable) {
            publishStatus(
                ShareStatus(
                    state = ShareState.ERROR,
                    detail = t.message ?: t.javaClass.simpleName
                ),
                forceWidget = true
            )
            stopSelf()
        }
    }

    /**
     * Improved parallel Auto-DNS benchmark: tests Cloudflare, Google, and Quad9 concurrently
     * instead of sequentially, cutting startup delay by 3x-10x on slow or dropping resolvers.
     */
    private suspend fun resolveDnsServers(settings: Settings): List<String> {
        if (settings.dns != "auto") {
            return DnsPresets.servers[settings.dns] ?: emptyList()
        }
        val domains = listOf("google.com", "youtube.com", "whatsapp.net", "instagram.com", "netflix.com")
        val results = coroutineScope {
            DnsPresets.autoCandidates.map { (key, label) ->
                async(Dispatchers.IO) {
                    val server = DnsPresets.servers[key]?.firstOrNull() ?: return@async null
                    val latencies = mutableListOf<Long>()
                    for (domain in domains) {
                        val ms = probeDns(server, domain)
                        if (ms != null) latencies.add(ms)
                    }
                    if (latencies.size >= 3) {
                        val median = latencies.sorted()[latencies.size / 2]
                        Triple(key, label, median)
                    } else {
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }
        val best = results.minByOrNull { it.third }
        return if (best != null) {
            settingsStore.setDnsAutoResult("${best.second} (${best.third} ms)")
            DnsPresets.servers[best.first] ?: emptyList()
        } else {
            DnsPresets.servers["normal"] ?: emptyList()
        }
    }

    private fun probeDns(serverIp: String, domain: String): Long? = runCatching {
        DatagramSocket().use { sock ->
            sock.soTimeout = 1500
            val id = (Math.random() * 65535).toInt()
            val query = NetHelpers.buildDnsQuery(domain, id)
            val t0 = System.nanoTime()
            sock.send(DatagramPacket(query, query.size, InetAddress.getByName(serverIp), 53))
            val buf = ByteArray(512)
            while (true) {
                val resp = DatagramPacket(buf, buf.size)
                sock.receive(resp)
                if (NetHelpers.isDnsResponseValid(buf, resp.length, id)) {
                    return@use (System.nanoTime() - t0) / 1_000_000L
                }
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }
    }.getOrNull()

    private fun startWatchers() {
        pollJob?.cancel()
        healthJob?.cancel()

        val now = System.currentTimeMillis()
        sessionStartMs = now
        sessionBytes = 0L
        sessionPeakDevices = 0
        lastNonEmptyMs = now
        knownDevices = emptyMap()
        heatAlertSent = false
        lastHeatCheckMs = 0L
        UsageStore.load(this)
        _speedHistory.value = emptyList()
        _health.value = Health()

        healthJob = scope.launch { watchStability() }
        pollJob = scope.launch { pollLoop() }
    }

    private suspend fun pollLoop() {
        var lastPollMs = System.currentTimeMillis()
        while (scope.isActive) {
            delay(1000L)
            val now = System.currentTimeMillis()
            val raw = runCatching { ShizukuBridge.requireService().status() }.getOrNull() ?: continue
            val next = NetHelpers.parseShareStatus(raw, _status.value, now - lastPollMs)
            lastPollMs = now

            publishStatus(next)
            if (!next.isActive) {
                finalizeSession()
                stopSelf()
                return
            }

            val s = settingsStore.flow.first()
            showSpeedIcon = s.speedIcon

            val totalNow = next.bytesUp + next.bytesDown
            val delta = if (totalNow >= sessionBytes) totalNow - sessionBytes else totalNow
            sessionBytes = totalNow
            if (delta > 0L) {
                UsageStore.addBytes(this, delta)
            }
            sessionPeakDevices = maxOf(sessionPeakDevices, next.devices.size)
            if (now - lastSaveMs >= 30_000L) {
                lastSaveMs = now
                UsageStore.save(this)
            }

            // Device join/leave alerts
            val currentMap = LinkedHashMap<String, String>(next.devices.size)
            for (d in next.devices) {
                val key = d.mac.ifBlank { d.ip }
                val label = d.name.ifBlank { "Un dispositivo" }
                currentMap[key] = label
            }
            val joined = currentMap.keys - knownDevices.keys
            val left = knownDevices.keys - currentMap.keys
            knownDevices = currentMap
            if (s.deviceAlerts) {
                for (k in joined) {
                    notifyAlert("${currentMap[k]} se conectó", "${currentMap.size} conectados", vibrate = true)
                }
                for (ignored in left) {
                    notifyAlert("Se desconectó un dispositivo", "${currentMap.size} conectados", vibrate = false)
                }
            }

            // Thermal protection check every 30s
            if (s.heatLimit > 0 && now - lastHeatCheckMs >= 30_000L) {
                lastHeatCheckMs = now
                val batt = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val tempC = (batt?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE) / 10.0
                if (tempC >= -50.0) {
                    if (tempC < s.heatLimit - 2) {
                        heatAlertSent = false
                    }
                    if (tempC >= s.heatLimit) {
                        if (s.heatStop) {
                            beginStop(String.format(Locale.US, "El teléfono llegó a %.0f °C; deja que se enfríe", tempC))
                            return
                        } else if (!heatAlertSent) {
                            heatAlertSent = true
                            notifyAlert(
                                String.format(Locale.US, "El teléfono está caliente: %.0f °C", tempC),
                                "Quítale la funda, aléjalo del sol o del cargador rápido, o baja a 5 GHz.",
                                vibrate = true
                            )
                        }
                    }
                }
            }

            // Idle auto-stop
            if (next.devices.isNotEmpty()) {
                lastNonEmptyMs = now
            }
            if (s.idleMinutes > 0 && now - lastNonEmptyMs >= s.idleMinutes * 60_000L) {
                beginStop("Nadie se conectó en ${s.idleMinutes} min")
                return
            }

            // Monthly data quota alert (80%) and optional auto-stop (100%)
            if (s.quotaGb > 0) {
                val today = LocalDate.now()
                val usedBytes = UsageStore.usage.value.bytesInCycle(today, s.quotaResetDay)
                val limitBytes = s.quotaGb.toLong() * 1_000_000_000L
                val clampedDay = s.quotaResetDay.coerceIn(1, 28)
                val cycleStart = if (today.dayOfMonth >= clampedDay) {
                    today.withDayOfMonth(clampedDay)
                } else {
                    today.withDayOfMonth(clampedDay).minusMonths(1)
                }
                val cycleKey = cycleStart.toString()
                if (usedBytes >= (limitBytes * 8L) / 10L) {
                    val prefs = getSharedPreferences("alerts", MODE_PRIVATE)
                    if (prefs.getString("quota_cycle", null) != cycleKey) {
                        prefs.edit().putString("quota_cycle", cycleKey).apply()
                        val pct = (usedBytes * 100L) / limitBytes
                        notifyAlert(
                            "Plan de datos al $pct%",
                            "${Formatters.bytes(usedBytes)} de ${s.quotaGb} GB este ciclo",
                            vibrate = false
                        )
                    }
                }
                if (s.quotaStop && usedBytes >= limitBytes) {
                    beginStop("Se acabó tu plan de ${s.quotaGb} GB")
                    return
                }
            }
        }
    }

    /**
     * Improved stability monitor: probes 1.1.1.1:443 with automatic fallback to 8.8.8.8:443
     * before counting a miss, avoiding false-positive airplane mode / data restarts.
     */
    private suspend fun watchStability() {
        while (scope.isActive) {
            val prev = _health.value
            val ping = probeTcp("1.1.1.1", 443) ?: probeTcp("8.8.8.8", 443)
            val samples = (prev.samples + ping).takeLast(24)

            val trailingNulls = samples.takeLastWhile { it == null }.size
            val offline = if (prev.offline) {
                ping == null
            } else {
                trailingNulls >= 3
            }
            val recentSix = samples.takeLast(6)
            val slow = recentSix.size == 6 && recentSix.all { it != null && it > 300L }
            val drops = prev.drops + if (offline && !prev.offline) 1 else 0
            val next = Health(samples = samples, drops = drops, offline = offline, slow = slow)
            _health.value = next

            val s = settingsStore.flow.first()
            maybeAutoRestartData(prev, next, s)

            if (s.stabilityAlerts) {
                when {
                    next.offline && !prev.offline -> {
                        val body = if (s.autoRestartData) {
                            "Tus datos no responden: DarkNet los va a reiniciar."
                        } else {
                            "Tus datos móviles no responden; DarkNet sigue esperando."
                        }
                        notifyAlert("Se cortó el internet", body, vibrate = true)
                    }
                    !next.offline && prev.offline -> {
                        notifyAlert("Volvió el internet", "La conexión respondió de nuevo.", vibrate = false)
                    }
                    next.slow && !prev.slow -> {
                        notifyAlert("Conexión lenta", "El ping lleva un rato por encima de 300 ms.", vibrate = false)
                    }
                }
            }

            delay(if (pm.isInteractive) 5_000L else 10_000L)
        }
    }

    private fun probeTcp(host: String, port: Int): Long? = runCatching {
        Socket().use { s ->
            val t0 = System.nanoTime()
            s.connect(InetSocketAddress(host, port), 2000)
            (System.nanoTime() - t0) / 1_000_000L
        }
    }.getOrNull()

    private suspend fun maybeAutoRestartData(prev: Health, next: Health, s: Settings) {
        if (!next.offline || prev.offline || !s.autoRestartData) return
        val now = SystemClock.elapsedRealtime()
        if (lastAutoRestartMs != 0L && now - lastAutoRestartMs < 900_000L) return
        lastAutoRestartMs = now
        val res = runCatching {
            val raw = ShizukuBridge.requireService().renewIp(1)
            JSONObject(raw)
        }.getOrNull() ?: return
        if (res.has("error")) {
            notifyAlert("No se pudieron reiniciar los datos", res.optString("error"), vibrate = false)
        } else {
            val sec = res.optDouble("seconds")
            notifyAlert("Datos reiniciados", String.format(Locale.US, "Volvieron en %.0f s.", sec), vibrate = false)
        }
    }

    private fun finalizeSession() {
        if (sessionStartMs == 0L) return
        UsageStore.recordSession(
            this,
            SessionRecord(
                start = sessionStartMs,
                end = System.currentTimeMillis(),
                bytes = sessionBytes,
                devices = sessionPeakDevices
            )
        )
        sessionStartMs = 0L
    }

    private fun beginStop(reason: String?) {
        pollJob?.cancel()
        healthJob?.cancel()
        _status.value = _status.value.copy(state = ShareState.STOPPING)
        scope.launch {
            runCatching { ShizukuBridge.requireService().stop() }
            finalizeSession()
            UsageStore.save(this@ShareService)
            if (reason != null) {
                notifyAlert("DarkNet se detuvo", reason, vibrate = false)
            }
            publishStatus(ShareStatus(), forceWidget = true)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun publishStatus(next: ShareStatus, forceWidget: Boolean = false) {
        val prevState = _status.value.state
        _status.value = next
        if (next.isActive) {
            _speedHistory.value = (_speedHistory.value + (next.speedDown to next.speedUp)).takeLast(60)
        } else {
            healthJob?.cancel()
        }

        val interactive = pm.isInteractive
        val now = SystemClock.elapsedRealtime()
        if (interactive || forceWidget || prevState != next.state || now - lastScreenOffNotifMs >= 3000L) {
            lastScreenOffNotifMs = now
            nm.notify(NOTIF_ID, buildNotification(next))
        }

        val widgetSig = "${next.state}|${next.devices.size}|${Formatters.bytes(next.bytesUp + next.bytesDown)}"
        if (forceWidget || (interactive && widgetSig != lastWidgetSignature) || prevState != next.state) {
            lastWidgetSignature = widgetSig
            DarkNetWidget.updateAll(this, next)
        }

        if (prevState != next.state || forceWidget) {
            runCatching {
                TileService.requestListeningState(this, ComponentName(this, DarkNetTileService::class.java))
            }
        }
    }

    private fun notifyAlert(title: String, text: String, vibrate: Boolean) {
        val id = ((System.nanoTime() % 100_000L).toInt()).coerceAtLeast(0) + 10
        val notif = Notification.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_darknet)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000L)
            .build()
        nm.notify(id, notif)
        if (vibrate) {
            runCatching {
                getSystemService(Vibrator::class.java)
                    ?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            }
        }
    }

    private fun buildNotification(s: ShareStatus): Notification {
        val (title, text) = when (s.state) {
            ShareState.IDLE -> "DarkNet" to "Sin compartir"
            ShareState.STARTING -> "Iniciando…" to "Preparando el hotspot"
            ShareState.ACTIVE -> {
                val t = "↓ ${Formatters.speed(s.speedDown)}   ↑ ${Formatters.speed(s.speedUp)}"
                val sub = "${s.devices.size} conectados · ${Formatters.bytes(s.bytesUp + s.bytesDown)} compartidos" +
                    if (s.fastPath) " · motor rápido" else ""
                t to sub
            }
            ShareState.STOPPING -> "Deteniendo…" to "Restaurando el hotspot"
            ShareState.ERROR -> "No se pudo compartir" to s.detail
        }

        val icon = if (s.isActive && showSpeedIcon) {
            SpeedIcon.forBytesPerSec(s.speed)
        } else {
            Icon.createWithResource(this, R.drawable.ic_stat_darknet)
        }

        return Notification.Builder(this, CHANNEL_SHARING)
            .setSmallIcon(icon)
            .setOnlyAlertOnce(true)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent)
            .setOngoing(s.isActive || s.isBusy)
            .addAction(Notification.Action.Builder(null as Icon?, "Detener", stopActionIntent).build())
            .build()
    }
}
