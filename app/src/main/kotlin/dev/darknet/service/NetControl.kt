package dev.darknet.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.telephony.TelephonyManager
import java.lang.reflect.Array as ReflectArray
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal data class TetherClient(
    val name: String,
    val mac: String,
    val addresses: List<String>,
    val type: Int
)

internal data class TestNet(
    val iface: String,
    val fd: ParcelFileDescriptor,
    val network: Network,
    val binder: Binder,
    val callback: ConnectivityManager.NetworkCallback
)

internal class NetControl(private val context: Context) {
    companion object {
        val DEFAULT_DNS: List<String> = listOf(
            "1.1.1.1",
            "8.8.8.8",
            "2606:4700:4700::1111",
            "2001:4860:4860::8888"
        )

        fun fetchTraceIp(network: Network, url: String): String? = runCatching {
            val conn = network.openConnection(URL(url)) as HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            try {
                val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                body.lineSequence().firstOrNull { it.startsWith("ip=") }?.substringAfter('=')
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    val cm: ConnectivityManager = context.getSystemService(ConnectivityManager::class.java)
    private val executor = Executors.newSingleThreadExecutor()

    fun tetheringService(): Any =
        context.getSystemService("tethering")
            ?: throw IllegalStateException("this phone has no tethering service")

    fun waitForCellular(timeoutMs: Long): Network? {
        val latch = CountDownLatch(1)
        var found: Network? = null
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    found = network
                    latch.countDown()
                }
            }
        }
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .build()
        cm.registerNetworkCallback(req, cb)
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        runCatching { cm.unregisterNetworkCallback(cb) }
        return found
    }

    fun waitForCellularDrop(timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            @Suppress("DEPRECATION")
            val hasCell = cm.allNetworks.any { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            }
            if (!hasCell) return
            Thread.sleep(250L)
        }
    }

    fun createTestNetwork(mtu: Int, dns: List<String>): TestNet {
        val tnm = context.getSystemService("test_network")
            ?: throw IllegalStateException("this phone has no test network service")
        val addr4 = Reflect.newInstance("android.net.LinkAddress", InetAddress.getByName("192.0.2.2"), 24)
        val addr6 = Reflect.newInstance("android.net.LinkAddress", InetAddress.getByName("2001:db8::2"), 64)

        val ifaceObj = runCatching {
            Reflect.invoke(tnm, "createTunInterface", listOf(addr4, addr6))
        }.getOrElse {
            val arr = ReflectArray.newInstance(addr4.javaClass, 2)
            ReflectArray.set(arr, 0, addr4)
            ReflectArray.set(arr, 1, addr6)
            Reflect.invoke(tnm, "createTunInterface", arr)
        }!!

        val iface = Reflect.invoke(ifaceObj, "getInterfaceName") as String
        val pfd = Reflect.invoke(ifaceObj, "getFileDescriptor") as ParcelFileDescriptor
        RingLog.i("TUN created: $iface")

        val binder = Binder()
        try {
            setupTestNetwork(tnm, iface, addr4, addr6, binder, dns, mtu)
            val (network, callback) = requestTestNetwork(iface)
            RingLog.i("test network available on $iface")
            return TestNet(iface, pfd, network, binder, callback)
        } catch (t: Throwable) {
            runCatching { pfd.close() }
            throw t
        }
    }

    private fun setupTestNetwork(
        tnm: Any,
        iface: String,
        addr4: Any,
        addr6: Any,
        binder: Binder,
        dns: List<String>,
        mtu: Int
    ) {
        val methods = buildList {
            var c: Class<*>? = tnm.javaClass
            while (c != null) {
                addAll(c.declaredMethods)
                c = c.superclass
            }
            addAll(tnm.javaClass.methods)
        }
        val has3Arg = methods.any { it.name == "setupTestNetwork" && it.parameterCount == 3 }
        if (has3Arg) {
            val lp = LinkProperties()
            Reflect.invoke(lp, "setInterfaceName", iface)
            Reflect.invoke(lp, "addLinkAddress", addr4)
            Reflect.invoke(lp, "addLinkAddress", addr6)
            val dnsList = dns.ifEmpty { DEFAULT_DNS }
            for (server in dnsList) {
                Reflect.invoke(lp, "addDnsServer", InetAddress.getByName(server))
            }
            Reflect.invoke(
                lp,
                "addRoute",
                Reflect.newInstance(
                    "android.net.RouteInfo",
                    Reflect.newInstance("android.net.IpPrefix", InetAddress.getByName("0.0.0.0"), 0),
                    null,
                    iface
                )
            )
            Reflect.invoke(
                lp,
                "addRoute",
                Reflect.newInstance(
                    "android.net.RouteInfo",
                    Reflect.newInstance("android.net.IpPrefix", InetAddress.getByName("::"), 0),
                    null,
                    iface
                )
            )
            Reflect.invoke(lp, "setMtu", mtu)
            Reflect.invoke(tnm, "setupTestNetwork", lp, false, binder)
        } else {
            Reflect.invoke(tnm, "setupTestNetwork", iface, binder)
        }
    }

    @Suppress("DEPRECATION")
    private fun requestTestNetwork(iface: String): Pair<Network, ConnectivityManager.NetworkCallback> {
        val latch = CountDownLatch(1)
        var found: Network? = null
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                found = network
                latch.countDown()
            }
        }
        val req = NetworkRequest.Builder()
            .clearCapabilities()
            .addTransportType(7) // NetworkCapabilities.TRANSPORT_TEST (@SystemApi)
            .setNetworkSpecifier(iface)
            .build()
        cm.requestNetwork(req, cb)
        if (latch.await(10L, TimeUnit.SECONDS)) {
            return found!! to cb
        }
        runCatching { cm.unregisterNetworkCallback(cb) }
        throw IllegalStateException("the test network on $iface never became available")
    }

    fun teardownTestNetwork(testNet: TestNet) {
        runCatching { cm.unregisterNetworkCallback(testNet.callback) }
        runCatching {
            val tnm = context.getSystemService("test_network")
            if (tnm != null) {
                Reflect.invoke(tnm, "teardownTestNetwork", testNet.network)
            }
        }.onFailure {
            RingLog.w("teardownTestNetwork: ${it.message}")
        }
        runCatching { testNet.fd.close() }
        // Keep binder token strongly referenced until teardown completes
        testNet.binder.hashCode()
    }

    fun resolveMtu(setting: String): Pair<Int, String> {
        val parsed = setting.toIntOrNull()
        if (parsed != null && parsed in 1280..1500) {
            return parsed to "elegido"
        }
        val activeMtu = runCatching {
            cm.getLinkProperties(cm.activeNetwork)?.mtu ?: 0
        }.getOrDefault(0)
        return if (activeMtu in 1280..1500) {
            activeMtu to "de tu operadora"
        } else {
            1500 to "estándar"
        }
    }

    fun setPreferTestNetworks(prefer: Boolean) {
        Reflect.invoke(tetheringService(), "setPreferTestNetworks", prefer)
        RingLog.i("prefer test networks: $prefer")
    }

    fun setAirplaneMode(enabled: Boolean) {
        val direct = runCatching {
            val m = cm.javaClass.getMethod("setAirplaneMode", Boolean::class.javaPrimitiveType)
            m.invoke(cm, enabled)
        }
        if (direct.isFailure) {
            val exit = Runtime.getRuntime()
                .exec(arrayOf("cmd", "connectivity", "airplane-mode", if (enabled) "enable" else "disable"))
                .waitFor()
            if (exit != 0) throw IllegalStateException("airplane mode command failed")
        }
    }

    fun setMobileDataEnabled(enabled: Boolean) {
        val direct = runCatching {
            val tm = context.getSystemService(TelephonyManager::class.java)
            tm.setDataEnabledForReason(TelephonyManager.DATA_ENABLED_REASON_USER, enabled)
        }
        if (direct.isFailure) {
            val exit = Runtime.getRuntime()
                .exec(arrayOf("svc", "data", if (enabled) "enable" else "disable"))
                .waitFor()
            if (exit != 0) throw IllegalStateException("svc data failed")
        }
    }

    fun hotspotConfig(): Triple<String, String, Int> {
        val wm = context.getSystemService(WifiManager::class.java)!!
        val cfg = Reflect.invoke(wm, "getSoftApConfiguration")!!
        val ssidFromWifiSsid = runCatching {
            Reflect.invoke(cfg, "getWifiSsid")?.toString()?.trim('"')
        }.getOrNull()
        val ssid = ssidFromWifiSsid
            ?: (Reflect.invoke(cfg, "getSsid") as? String)
            ?: ""
        val passphrase = (Reflect.invoke(cfg, "getPassphrase") as? String) ?: ""
        val security = (Reflect.invoke(cfg, "getSecurityType") as? Int) ?: 1
        return Triple(ssid, passphrase, security)
    }

    fun setHotspotBand(band: Int): String {
        val wm = context.getSystemService(WifiManager::class.java)!!
        val cfg = Reflect.invoke(wm, "getSoftApConfiguration")!!
        val curBand = Reflect.invoke(cfg, "getBand") as? Int
        val curSec = (Reflect.invoke(cfg, "getSecurityType") as? Int) ?: 1
        val pass = Reflect.invoke(cfg, "getPassphrase") as? String
        val targetSec = when {
            band == 4 && curSec != 3 -> 3
            band != 4 && curSec == 3 -> 2
            else -> curSec
        }
        if (curBand == band && targetSec == curSec) {
            return "already $band"
        }
        val builder = Reflect.newInstance("android.net.wifi.SoftApConfiguration\$Builder", cfg)
        if (targetSec != curSec && pass != null) {
            Reflect.invoke(builder, "setPassphrase", pass, targetSec)
        }
        Reflect.invoke(builder, "setBand", band)
        val built = Reflect.invoke(builder, "build")
        val ok = Reflect.invoke(wm, "setSoftApConfiguration", built) as? Boolean
        if (ok == false) {
            throw IllegalStateException("the system refused the new hotspot settings")
        }
        return "band $curBand -> $band, security $curSec -> $targetSec"
    }

    fun startTethering(type: Int): String? {
        val latch = CountDownLatch(1)
        var errorMsg: String? = null
        val builder = Reflect.newInstance("android.net.TetheringManager\$TetheringRequest\$Builder", type)
        val req = Reflect.invoke(builder, "build")!!
        val cb = Reflect.proxy("android.net.TetheringManager\$StartTetheringCallback") { name, args ->
            if (name == "onTetheringFailed") {
                val code = args.firstOrNull()
                errorMsg = "tethering error $code"
            }
            latch.countDown()
        }
        Reflect.invoke(tetheringService(), "startTethering", req, executor, cb)
        return if (!latch.await(15L, TimeUnit.SECONDS)) "tethering did not answer" else errorMsg
    }

    fun stopTethering(type: Int) {
        runCatching {
            Reflect.invoke(tetheringService(), "stopTethering", type)
        }.onFailure {
            RingLog.w("stopTethering($type): ${it.message}")
        }
    }

    fun registerTetheringEvents(
        onUpstream: (Network?) -> Unit,
        onClients: (List<TetherClient>) -> Unit
    ): Any? = runCatching {
        val cb = Reflect.proxy("android.net.TetheringManager\$TetheringEventCallback") { name, args ->
            when (name) {
                "onUpstreamChanged" -> {
                    onUpstream(args.firstOrNull() as? Network)
                }
                "onClientsChanged" -> {
                    val raw = args.firstOrNull() as? Collection<*> ?: emptyList<Any>()
                    val parsed = raw.mapNotNull { item ->
                        runCatching {
                            item!!
                            val mac = Reflect.invoke(item, "getMacAddress")?.toString() ?: ""
                            val type = Reflect.invoke(item, "getTetheringType") as Int
                            val addrObjs = Reflect.invoke(item, "getAddresses") as List<*>
                            val ips = addrObjs.mapNotNull { a ->
                                val s = Reflect.invoke(a!!, "getAddress")?.toString() ?: return@mapNotNull null
                                val slash = s.indexOf('/')
                                if (slash >= 0) s.substring(0, slash) else s
                            }
                            val host = addrObjs.firstNotNullOfOrNull { a ->
                                (Reflect.invoke(a!!, "getHostname") as? String)?.takeIf { it.isNotBlank() }
                            } ?: ""
                            TetherClient(name = host, mac = mac, addresses = ips, type = type)
                        }.getOrNull()
                    }
                    onClients(parsed)
                }
            }
        }
        Reflect.invoke(tetheringService(), "registerTetheringEventCallback", executor, cb)
        cb
    }.onFailure {
        RingLog.w("tethering events unavailable: ${it.message}")
    }.getOrNull()

    fun unregisterTetheringEvents(cb: Any?) {
        if (cb != null) {
            runCatching { Reflect.invoke(tetheringService(), "unregisterTetheringEventCallback", cb) }
        }
    }

    /**
     * Improved VPN watcher: tracks active VPN networks in a synchronized set so
     * reconnecting VPNs (where Android emits onAvailable(new) before onLost(old))
     * never falsely block traffic.
     */
    fun watchVpn(onActiveVpnChanged: (Network?) -> Unit): ConnectivityManager.NetworkCallback {
        val activeVpns = LinkedHashSet<Network>()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val chosen = synchronized(activeVpns) {
                    activeVpns.add(network)
                    network
                }
                onActiveVpnChanged(chosen)
            }

            override fun onLost(network: Network) {
                val fallback = synchronized(activeVpns) {
                    activeVpns.remove(network)
                    activeVpns.lastOrNull()
                }
                onActiveVpnChanged(fallback)
            }
        }
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        cm.registerNetworkCallback(req, cb)
        return cb
    }

    fun watchCombinedUplinks(onUplinksChanged: (List<Network>) -> Unit): List<ConnectivityManager.NetworkCallback> {
        val active = ConcurrentHashMap<Network, Boolean>()
        fun makeCb() = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                active[network] = true
                onUplinksChanged(active.keys.toList())
            }

            override fun onLost(network: Network) {
                active.remove(network)
                onUplinksChanged(active.keys.toList())
            }
        }
        val wifiCb = makeCb()
        val cellCb = makeCb()
        cm.requestNetwork(
            NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build(),
            wifiCb
        )
        cm.requestNetwork(
            NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .build(),
            cellCb
        )
        return listOf(wifiCb, cellCb)
    }

    fun unregisterCallbacks(callbacks: List<ConnectivityManager.NetworkCallback>) {
        for (cb in callbacks) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
    }
}
