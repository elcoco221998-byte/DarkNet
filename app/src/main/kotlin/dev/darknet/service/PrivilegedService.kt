package dev.darknet.service

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Process
import android.util.Log
import dev.darknet.IDarkNetService
import dev.darknet.data.NetHelpers
import engine.Engine
import engine.Session
import org.json.JSONArray
import org.json.JSONObject
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.system.exitProcess

class PrivilegedService(base: Context) : IDarkNetService.Stub() {
    companion object {
        const val SHELL_PACKAGE = "com.android.shell"
        const val SHELL_UID = 2000
        const val SPEED_BYTES_PER_STREAM = 12_000_000
        const val AIRPLANE_FIRST_MS = 6_000L
        const val SERVICE_VERSION = 17
        private val WHITESPACE_REGEX = Regex("\\s+")
    }

    private val context: Context
    private val net: NetControl by lazy { NetControl(context) }
    private val lock = Any()

    @Volatile private var state: String = "idle"
    @Volatile private var detail: String = ""
    @Volatile private var since: Long = 0L
    @Volatile private var clients: List<TetherClient> = emptyList()
    @Volatile private var upstream: Network? = null
    @Volatile private var mtu: Int = 1500
    @Volatile private var mtuSource: String = ""
    @Volatile private var dnsServers: List<String> = emptyList()
    @Volatile private var combined: Int = 0
    @Volatile private var vpn: String = ""

    private var engineSession: Session? = null
    private var testNet: TestNet? = null
    private var eventsCallback: Any? = null
    private var uplinks: List<ConnectivityManager.NetworkCallback> = emptyList()
    private var vpnWatch: ConnectivityManager.NetworkCallback? = null
    private var usb: Boolean = false

    init {
        runCatching { HiddenApiBypass.addHiddenApiExemptions("L") }
            .onFailure { Log.e("DarkNet", "hidden API exemption failed", it) }

        var ctx = base
        while (ctx is ContextWrapper && ctx.baseContext != null) {
            ctx = ctx.baseContext
        }

        runCatching {
            val attr = AttributionSource.Builder(SHELL_UID).setPackageName(SHELL_PACKAGE).build()
            val f = Reflect.findField(ctx.javaClass, "mAttributionSource")
            f.isAccessible = true
            f.set(ctx, attr)
        }.onFailure {
            RingLog.e("could not set shell attribution", it)
        }

        runCatching {
            val f = Reflect.findField(ctx.javaClass, "mBasePackageName")
            f.isAccessible = true
            f.set(ctx, SHELL_PACKAGE)
        }

        context = ctx
        RingLog.i("acting as ${ctx.opPackageName} (uid ${Process.myUid()})")
        RingLog.i("service up: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), DarkNet 0.8.3, ${Engine.Version}")

        // Defensive recovery: ensure preferTestNetworks is not left stuck true after an unexpected crash
        runCatching { net.setPreferTestNetworks(false) }
    }

    private fun readCounters(iface: String): Pair<Long, Long> = runCatching {
        val prefix = "$iface:"
        File("/proc/net/dev").useLines { lines ->
            for (raw in lines) {
                val trimmed = raw.trimStart()
                if (trimmed.startsWith(prefix)) {
                    val cols = trimmed.substringAfter(':').trim().split(WHITESPACE_REGEX)
                    val tx = cols[8].toLong()
                    val rx = cols[0].toLong()
                    return@useLines tx to rx
                }
            }
            0L to 0L
        }
    }.getOrDefault(0L to 0L)

    private fun restartHotspot() {
        synchronized(lock) {
            if (state != "active") return
            runCatching {
                net.setPreferTestNetworks(true)
                net.stopTethering(0)
                Thread.sleep(600L)
                val err = net.startTethering(0)
                if (err != null) throw IllegalStateException(err)
                if (usb) {
                    net.startTethering(1)
                }
                RingLog.i("hotspot back on after airplane mode")
            }.onFailure {
                RingLog.e("could not restart the hotspot", it)
            }
        }
    }

    private fun teardown() {
        vpnWatch?.let { net.unregisterCallbacks(listOf(it)) }
        vpnWatch = null
        vpn = ""

        if (uplinks.isNotEmpty()) {
            net.unregisterCallbacks(uplinks)
            uplinks = emptyList()
        }
        combined = 0

        net.unregisterTetheringEvents(eventsCallback)
        eventsCallback = null

        if (state == "active" || state == "starting") {
            net.stopTethering(0)
            if (usb) net.stopTethering(1)
        }

        runCatching { net.setPreferTestNetworks(false) }

        engineSession?.let { s -> runCatching { s.stop() } }
        engineSession = null

        testNet?.let { t -> net.teardownTestNetwork(t) }
        testNet = null

        upstream = null
        clients = emptyList()
        since = 0L
    }

    override fun start(configJson: String?): String = synchronized(lock) {
        if (state == "active") return status()

        val cfg = runCatching { JSONObject(configJson ?: "{}") }.getOrDefault(JSONObject())
        val fastEngine = cfg.optBoolean("fastEngine", true)
        usb = cfg.optBoolean("usb", false)
        val band = cfg.optInt("band", 0)
        val bbr = cfg.optBoolean("bbr", true)
        val vpnLock = cfg.optBoolean("vpnLock", false)
        val combine = cfg.optBoolean("combine", false) && !vpnLock
        val dns = cfg.optJSONArray("dns")?.let { arr ->
            List(arr.length()) { i -> arr.getString(i) }
        } ?: emptyList()

        state = "starting"
        detail = ""
        RingLog.i("start: fast engine $fastEngine, usb $usb, band $band")

        try {
            val (resolvedMtu, resolvedSrc) = net.resolveMtu(cfg.optString("mtu", "auto"))
            mtu = resolvedMtu
            mtuSource = resolvedSrc
            RingLog.i("MTU $mtu ($mtuSource)")

            val created = net.createTestNetwork(mtu, dns)
            dnsServers = dns.ifEmpty { NetControl.DEFAULT_DNS }
            RingLog.i("DNS for devices: $dnsServers")
            testNet = created

            val session = Engine.start(
                created.fd.fd.toLong(),
                mtu.toLong(),
                "192.0.2.2",
                "192.0.2.3",
                fastEngine
            )
            engineSession = session
            session.setCongestion(if (bbr) "bbr" else "")

            if (fastEngine) {
                val v6 = session.enableIPv6("2001:db8::2", "2001:db8::3")
                RingLog.i("IPv6 fast path: ${if (v6) "ACTIVE" else "not available, IPv6 uses the userspace path"}")
                RingLog.i("UDP relay: ${if (session.udpRelayActive()) "ACTIVE" else "off"}")
            }

            if (vpnLock) {
                session.setBlocked(true)
                vpn = "waiting"
                vpnWatch = net.watchVpn { activeVpn ->
                    if (activeVpn != null) {
                        session.setNetwork(activeVpn.networkHandle)
                        session.setBlocked(false)
                        vpn = "on"
                        RingLog.i("VPN up: going out through it")
                    } else {
                        session.setBlocked(true)
                        vpn = "waiting"
                        RingLog.w("VPN down: blocking traffic until it returns")
                    }
                }
            }

            if (combine) {
                uplinks = net.watchCombinedUplinks { nets ->
                    combined = nets.size
                    val csv = if (nets.size >= 2) {
                        nets.joinToString(",") { it.networkHandle.toString() }
                    } else {
                        ""
                    }
                    session.setNetworks(csv)
                    RingLog.i("combining networks: ${nets.size} available${if (nets.size >= 2) ", spreading connections" else ""}")
                }
            }

            RingLog.i(
                when {
                    !fastEngine -> "engine started (userspace path only)"
                    session.fastPathActive() -> "engine started: fast path ACTIVE"
                    else -> "engine started: fast path probe failed, using the userspace path"
                }
            )

            eventsCallback = net.registerTetheringEvents(
                onUpstream = { up ->
                    upstream = up
                    val tag = if (up == created.network) " (DarkNet)" else ""
                    RingLog.i("tethering upstream: ${up ?: "none"}$tag")
                },
                onClients = { list ->
                    if (list.size != clients.size) {
                        RingLog.i("clients: ${list.size}")
                    }
                    clients = list
                }
            )

            net.setPreferTestNetworks(true)
            net.stopTethering(0)
            Thread.sleep(600L)

            if (band != 0) {
                runCatching { net.setHotspotBand(band) }
                    .onSuccess { RingLog.i("hotspot band: $it") }
                    .onFailure { RingLog.e("could not change the hotspot band", it) }
            }

            val wifiErr = net.startTethering(0)
            if (wifiErr != null) {
                throw IllegalStateException("Wi-Fi hotspot: $wifiErr")
            }
            RingLog.i("Wi-Fi hotspot started")

            if (usb) {
                val usbErr = net.startTethering(1)
                if (usbErr != null) {
                    RingLog.w("USB tethering: $usbErr")
                }
            }

            state = "active"
            since = System.currentTimeMillis()
        } catch (t: Throwable) {
            RingLog.e("start failed", t)
            teardown()
            state = "error"
            detail = "${t.javaClass.simpleName}: ${t.message}"
        }
        status()
    }

    override fun stop(): String = synchronized(lock) {
        RingLog.i("stop requested")
        teardown()
        state = "idle"
        detail = ""
        status()
    }

    override fun status(): String {
        val session = engineSession
        val tNet = testNet
        val iface = tNet?.iface
        val (txRaw, rxRaw) = if (iface != null) readCounters(iface) else (0L to 0L)
        val fastUp = session?.fastBytesUp() ?: 0L
        val fastDown = session?.fastBytesDown() ?: 0L
        val up = (txRaw - fastDown).coerceAtLeast(0L)
        val down = (rxRaw - fastUp).coerceAtLeast(0L)

        val clientsArr = JSONArray()
        for (c in clients) {
            val ip = c.addresses.firstOrNull { it.contains('.') } ?: c.addresses.firstOrNull() ?: ""
            clientsArr.put(
                JSONObject()
                    .put("name", c.name)
                    .put("mac", c.mac)
                    .put("ip", ip)
                    .put("usb", c.type == 1)
            )
        }

        val upOk = upstream != null && tNet != null && upstream == tNet.network
        return JSONObject()
            .put("state", state)
            .put("detail", detail)
            .put("interface", iface ?: "")
            .put("since", since)
            .put("fastPath", session?.fastPathActive() == true)
            .put("fastPath6", session?.fastPath6Active() == true)
            .put("udpFast", session?.udpRelayActive() == true)
            .put("congestion", session?.congestion() ?: "")
            .put("mtu", if (session != null) mtu else 0)
            .put("combined", combined)
            .put("vpn", vpn)
            .put("upstreamOk", upOk)
            .put("up", up)
            .put("down", down)
            .put("clients", clientsArr)
            .toString()
    }

    override fun log(): String = JSONArray(RingLog.snapshot()).toString()

    override fun setNetwork(handle: Long) {
        engineSession?.setNetwork(handle)
    }

    override fun version(): Int = SERVICE_VERSION

    override fun hotspotInfo(): String = runCatching {
        val (ssid, password, security) = net.hotspotConfig()
        JSONObject()
            .put("ssid", ssid)
            .put("password", password)
            .put("security", security)
            .toString()
    }.getOrElse { t ->
        RingLog.e("hotspot info", t)
        JSONObject().put("error", t.message ?: t.javaClass.simpleName).toString()
    }

    override fun diagnose(): String {
        val arr = JSONArray()
        fun add(name: String, st: String, det: String) {
            arr.put(JSONObject().put("name", name).put("state", st).put("detail", det))
        }

        val session = engineSession
        val tNet = testNet
        if (session == null || tNet == null || state != "active") {
            add("Compartiendo", "fail", "Empieza a compartir y vuelve a comprobar.")
            return arr.toString()
        }

        val upOk = upstream == tNet.network
        add(
            "El hotspot sale por DarkNet",
            if (upOk) "ok" else "fail",
            if (upOk) "Android confirmó la ruta del hotspot."
            else "El hotspot está usando otra salida: ${upstream ?: "ninguna"}."
        )

        add(
            "Motor rápido TCP (IPv4)",
            if (session.fastPathActive()) "ok" else "warn",
            if (session.fastPathActive()) "El TCP de Android mueve tus datos."
            else "Tu teléfono no lo permitió: va por el motor de respaldo."
        )

        add(
            "Motor rápido TCP (IPv6)",
            if (session.fastPath6Active()) "ok" else "warn",
            if (session.fastPath6Active()) "Activo."
            else "No disponible aquí: IPv6 va por el motor de respaldo."
        )

        add(
            "UDP directo para juegos y llamadas",
            if (session.udpRelayActive()) "ok" else "warn",
            if (session.udpRelayActive()) "Sin pasar por el motor de respaldo."
            else "Activa el motor rápido en Ajustes."
        )

        val traceRes = runCatching {
            val t0 = System.nanoTime()
            val conn = tNet.network.openConnection(URL("https://1.1.1.1/cdn-cgi/trace")) as HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            try {
                val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                val ms = (System.nanoTime() - t0) / 1_000_000L
                val colo = body.lineSequence().firstOrNull { it.startsWith("colo=") }?.substringAfter('=')
                ms to colo
            } finally {
                conn.disconnect()
            }
        }
        add(
            "Internet a través del motor",
            if (traceRes.isSuccess) "ok" else "fail",
            traceRes.fold(
                onSuccess = { (ms, colo) ->
                    val srv = if (colo != null) " (servidor $colo)" else ""
                    "Respuesta real de internet por el túnel en $ms ms$srv."
                },
                onFailure = { "La petición de prueba falló: ${it.message}" }
            )
        )

        val dnsIp = dnsServers.firstOrNull { it.contains('.') } ?: "1.1.1.1"
        val dnsRes = runCatching {
            DatagramSocket().use { sock ->
                tNet.network.bindSocket(sock)
                sock.soTimeout = 3000
                val query = NetHelpers.buildDnsQuery("example.com", 10794)
                val t0 = System.nanoTime()
                sock.send(DatagramPacket(query, query.size, InetAddress.getByName(dnsIp), 53))
                val buf = ByteArray(512)
                val resp = DatagramPacket(buf, buf.size)
                sock.receive(resp)
                if (!NetHelpers.isDnsResponseValid(buf, resp.length, 10794)) {
                    throw IllegalStateException("respuesta inválida")
                }
                (System.nanoTime() - t0) / 1_000_000L
            }
        }
        add(
            "DNS elegido a través del motor",
            if (dnsRes.isSuccess) "ok" else "fail",
            dnsRes.fold(
                onSuccess = { ms -> "$dnsIp respondió en $ms ms." },
                onFailure = { "$dnsIp no respondió: ${it.message}" }
            )
        )

        val (txRaw, rxRaw) = readCounters(tNet.iface)
        val fastTotal = session.fastBytesDown() + session.fastBytesUp()
        val statsObj = runCatching { JSONObject(session.stats()) }.getOrDefault(JSONObject())
        val udpTotal = statsObj.optLong("udpDown") + statsObj.optLong("udpUp")
        val denom = ((txRaw + rxRaw) - fastTotal).coerceAtLeast(1L)
        val tcpPct = ((fastTotal * 100L) / denom).coerceIn(0L, 100L)
        val udpPct = ((udpTotal * 100L) / denom).coerceIn(0L, 100L)
        val totalPct = (tcpPct + udpPct).coerceAtMost(100L)
        add(
            "Tráfico del motor rápido",
            if (totalPct >= 50L) "ok" else "info",
            "$totalPct % de lo compartido en esta sesión (TCP $tcpPct %, UDP $udpPct %). El resto va por el motor de respaldo."
        )

        val cong = session.congestion() ?: ""
        add(
            "Control de congestión",
            if (cong.startsWith("bbr")) "ok" else "info",
            cong.ifEmpty { "Se verá cuando haya conexiones." }
        )

        add("MTU", "info", "$mtu ($mtuSource)")

        when (vpn) {
            "on" -> add("Salida por tu VPN", "ok", "Todo sale por la VPN; si se cae, DarkNet bloquea el tráfico.")
            "waiting" -> add(
                "Salida por tu VPN",
                "fail",
                "No hay VPN que DarkNet pueda usar: nada sale. Conecta tu VPN, y si ya está conectada, quítale el túnel dividido para que cubra todas las apps."
            )
        }

        if (uplinks.isNotEmpty()) {
            add(
                "Sumar Wi‑Fi y datos",
                if (combined >= 2) "ok" else "warn",
                if (combined >= 2) "Repartiendo conexiones entre $combined redes."
                else "Solo hay $combined red disponible ahora."
            )
        }

        return arr.toString()
    }

    override fun speedTest(mode: String?): String =
        speedTestUrl(mode, "https://speed.cloudflare.com/__down?bytes=$SPEED_BYTES_PER_STREAM")

    override fun speedTestUrl(mode: String?, url: String?): String = runCatching {
        val targetUrl = url ?: "https://speed.cloudflare.com/__down?bytes=$SPEED_BYTES_PER_STREAM"
        val network = if (mode == "engine") {
            testNet?.network ?: throw IllegalStateException("Empieza a compartir primero")
        } else {
            net.cm.activeNetwork ?: throw IllegalStateException("Sin red")
        }

        val totalBytes = AtomicLong(0L)
        val deadline = System.currentTimeMillis() + 4000L
        val startMs = System.currentTimeMillis()
        val threads = (0 until 4).map { idx ->
            Thread {
                runCatching {
                    val conn = network.openConnection(URL(targetUrl)) as HttpURLConnection
                    conn.connectTimeout = 5000
                    conn.readTimeout = 5000
                    if (!targetUrl.contains("speed.cloudflare.com")) {
                        val rangeStart = idx.toLong() * SPEED_BYTES_PER_STREAM
                        val rangeEnd = rangeStart + SPEED_BYTES_PER_STREAM - 1L
                        conn.setRequestProperty("Range", "bytes=$rangeStart-$rangeEnd")
                    }
                    try {
                        conn.inputStream.use { input ->
                            val buf = ByteArray(65536)
                            while (System.currentTimeMillis() < deadline) {
                                val n = input.read(buf)
                                if (n < 0) break
                                totalBytes.addAndGet(n.toLong())
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
            }.also { it.start() }
        }
        threads.forEach { it.join(12_000L) }

        val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val bytes = totalBytes.get()
        if (bytes == 0L) throw IllegalStateException("No se pudo descargar")
        val mbps = (bytes * 8.0 / 1000.0) / elapsedMs
        JSONObject()
            .put("mbps", mbps)
            .put("bytes", bytes)
            .put("ms", elapsedMs)
            .toString()
    }.getOrElse { t ->
        JSONObject().put("error", t.message ?: t.javaClass.simpleName).toString()
    }

    override fun restartData(): String = runCatching {
        val beforeNet = net.waitForCellular(2000L)
        val before = beforeNet?.let { NetControl.fetchTraceIp(it, "https://1.1.1.1/cdn-cgi/trace") }
        val startMs = System.currentTimeMillis()
        RingLog.i("restarting mobile data")
        net.setMobileDataEnabled(false)
        Thread.sleep(3000L)
        net.setMobileDataEnabled(true)
        val afterNet = net.waitForCellular(30_000L)
            ?: throw IllegalStateException("los datos no volvieron en 30 s; revísalos en los ajustes")
        val seconds = (System.currentTimeMillis() - startMs) / 1000.0
        val after = NetControl.fetchTraceIp(afterNet, "https://1.1.1.1/cdn-cgi/trace")
        RingLog.i(String.format(Locale.US, "mobile data back after %.1f s", seconds))
        JSONObject()
            .put("seconds", seconds)
            .put("before", before ?: "")
            .put("after", after ?: "")
            .toString()
    }.getOrElse { t ->
        RingLog.e("restart mobile data", t)
        runCatching { net.setMobileDataEnabled(true) }
        JSONObject().put("error", t.message ?: t.javaClass.simpleName).toString()
    }

    override fun renewIp(attempt: Int): String = runCatching {
        val beforeNet = net.waitForCellular(3000L)
            ?: throw IllegalStateException("no hay datos móviles conectados")
        val before4 = NetControl.fetchTraceIp(beforeNet, "https://1.1.1.1/cdn-cgi/trace")
        val before6 = NetControl.fetchTraceIp(beforeNet, "https://[2606:4700:4700::1111]/cdn-cgi/trace")
        val startMs = System.currentTimeMillis()
        val wasActive = state == "active"
        val airplaneWaitMs = if (attempt <= 1) AIRPLANE_FIRST_MS else 12_000L
        var method = "modo avión ${airplaneWaitMs / 1000L} s"
        RingLog.i("new IP: $method${if (wasActive) ", hotspot restarts after" else ""}")

        val airplaneRes = runCatching {
            net.setAirplaneMode(true)
            try {
                Thread.sleep(airplaneWaitMs)
            } finally {
                net.setAirplaneMode(false)
            }
        }
        if (airplaneRes.isFailure) {
            RingLog.w("airplane mode refused (${airplaneRes.exceptionOrNull()?.message}); turning data off instead")
            method = "datos apagados 15 s"
            net.setMobileDataEnabled(false)
            try {
                net.waitForCellularDrop(8000L)
                Thread.sleep(15_000L)
            } finally {
                net.setMobileDataEnabled(true)
            }
        }

        val afterNet = net.waitForCellular(45_000L)
            ?: throw IllegalStateException("los datos no volvieron en 45 s; revísalos en los ajustes")
        if (wasActive && airplaneRes.isSuccess) {
            restartHotspot()
        }

        val seconds = (System.currentTimeMillis() - startMs) / 1000.0
        var after6 = NetControl.fetchTraceIp(afterNet, "https://[2606:4700:4700::1111]/cdn-cgi/trace")
        if (after6 == null && before6 != null) {
            Thread.sleep(2000L)
            after6 = NetControl.fetchTraceIp(afterNet, "https://[2606:4700:4700::1111]/cdn-cgi/trace")
        }
        val after4 = NetControl.fetchTraceIp(afterNet, "https://1.1.1.1/cdn-cgi/trace")
        JSONObject()
            .put("before4", before4 ?: "")
            .put("before6", before6 ?: "")
            .put("after4", after4 ?: "")
            .put("after6", after6 ?: "")
            .put("seconds", seconds)
            .put("method", method)
            .toString()
    }.getOrElse { t ->
        RingLog.e("new IP", t)
        runCatching { net.setAirplaneMode(false) }
        runCatching { net.setMobileDataEnabled(true) }
        JSONObject().put("error", t.message ?: t.javaClass.simpleName).toString()
    }

    override fun destroy() {
        runCatching { stop() }
        exitProcess(0)
    }
}
