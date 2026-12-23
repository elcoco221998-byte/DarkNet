package dev.darknet.data

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Locale

enum class ShareState {
    IDLE, STARTING, ACTIVE, STOPPING, ERROR
}

data class Device(
    val name: String,
    val ip: String,
    val mac: String,
    val isUsb: Boolean
)

data class ShareStatus(
    val state: ShareState = ShareState.IDLE,
    val detail: String = "",
    val fastPath: Boolean = false,
    val upstreamOk: Boolean = false,
    val bytesUp: Long = 0L,
    val bytesDown: Long = 0L,
    val since: Long = 0L,
    val devices: List<Device> = emptyList(),
    val speed: Long = 0L,
    val speedDown: Long = 0L,
    val speedUp: Long = 0L,
    val fastPath6: Boolean = false,
    val udpFast: Boolean = false,
    val congestion: String = "",
    val mtu: Int = 0,
    val combined: Int = 0,
    val vpn: String = ""
) {
    val isActive: Boolean get() = state == ShareState.ACTIVE
    val isBusy: Boolean get() = state == ShareState.STARTING || state == ShareState.STOPPING
}

enum class HealthRating(val label: String) {
    UNKNOWN("Midiendo…"),
    GREAT("Excelente"),
    GOOD("Buena"),
    UNSTABLE("Inestable"),
    BAD("Lenta"),
    OFFLINE("Sin internet")
}

data class Health(
    val samples: List<Long?> = emptyList(),
    val drops: Int = 0,
    val offline: Boolean = false,
    val slow: Boolean = false
) {
    val okSamples: List<Long>
        get() = samples.filterNotNull()

    val avgPingMs: Long?
        get() = okSamples.takeIf { it.isNotEmpty() }?.average()?.toLong()

    val jitterMs: Long?
        get() {
            val ok = okSamples
            if (ok.size < 2) return null
            val diffs = ok.zipWithNext { a, b -> kotlin.math.abs(a - b) }
            return diffs.average().toLong()
        }

    val lossPercent: Int
        get() {
            if (samples.isEmpty()) return 0
            val lost = samples.count { it == null }
            return (lost * 100) / samples.size
        }

    val rating: HealthRating
        get() {
            if (offline) return HealthRating.OFFLINE
            if (samples.size < 2) return HealthRating.UNKNOWN
            val loss = lossPercent
            val avg = avgPingMs ?: return HealthRating.OFFLINE
            return when {
                loss >= 20 || drops >= 2 -> HealthRating.UNSTABLE
                slow || avg > 250 -> HealthRating.BAD
                avg <= 80 && loss == 0 -> HealthRating.GREAT
                else -> HealthRating.GOOD
            }
        }
}

data class Verdict(
    val warn: Boolean,
    val text: String
)

data class SessionRecord(
    val start: Long,
    val end: Long,
    val bytes: Long,
    val devices: Int
)

data class Usage(
    val days: Map<String, Long> = emptyMap(),
    val sessions: List<SessionRecord> = emptyList()
) {
    fun bytesInCycle(today: LocalDate, resetDay: Int): Long {
        val clamped = resetDay.coerceIn(1, 28)
        val start = if (today.dayOfMonth >= clamped) {
            today.withDayOfMonth(clamped)
        } else {
            today.withDayOfMonth(clamped).minusMonths(1)
        }
        var total = 0L
        for ((key, value) in days) {
            val parsed = runCatching { LocalDate.parse(key) }.getOrNull() ?: continue
            if (!parsed.isBefore(start) && !parsed.isAfter(today)) {
                total += value
            }
        }
        return total
    }

    fun bytesForDay(day: LocalDate): Long = days[day.toString()] ?: 0L

    fun pruned(today: LocalDate): Usage {
        val cutoff = today.minusDays(120)
        val kept = days.filterKeys { key ->
            runCatching { !LocalDate.parse(key).isBefore(cutoff) }.getOrDefault(false)
        }
        return copy(days = kept)
    }
}

object DnsPresets {
    val servers: Map<String, List<String>> = mapOf(
        "normal" to listOf("1.1.1.1", "8.8.8.8", "2606:4700:4700::1111", "2001:4860:4860::8888"),
        "cloudflare" to listOf("1.1.1.1", "1.0.0.1", "2606:4700:4700::1111", "2606:4700:4700::1001"),
        "secure" to listOf("1.1.1.2", "1.0.0.2", "2606:4700:4700::1112", "2606:4700:4700::1002"),
        "google" to listOf("8.8.8.8", "8.8.4.4", "2001:4860:4860::8888", "2001:4860:4860::8844"),
        "quad9" to listOf("9.9.9.9", "149.112.112.112", "2620:fe::fe", "2620:fe::9"),
        "noads" to listOf("94.140.14.14", "94.140.15.15", "2a10:50c0::ad1:ff", "2a10:50c0::ad2:ff"),
        "family" to listOf("94.140.14.15", "94.140.15.16", "2a10:50c0::bad1:ff", "2a10:50c0::bad2:ff")
    )

    val labels: LinkedHashMap<String, String> = linkedMapOf(
        "auto" to "Automático (el más rápido)",
        "cloudflare" to "Cloudflare 1.1.1.1",
        "secure" to "Cloudflare sin virus (1.1.1.2)",
        "google" to "Google",
        "quad9" to "Quad9",
        "noads" to "Sin anuncios",
        "family" to "Familiar",
        "normal" to "Normal"
    )

    val autoCandidates: List<Pair<String, String>> = listOf(
        "cloudflare" to "Cloudflare",
        "google" to "Google",
        "quad9" to "Quad9"
    )
}

object Formatters {
    private val units = listOf("B", "KB", "MB", "GB", "TB")

    fun duration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    fun bytes(bytes: Long): String {
        if (bytes < 1000L) return "$bytes B"
        var value = bytes.toDouble()
        var idx = 0
        while (value >= 1000.0 && idx < units.lastIndex) {
            value /= 1000.0
            idx++
        }
        return if (value < 10.0) {
            String.format(Locale.US, "%.1f %s", value, units[idx])
        } else {
            String.format(Locale.US, "%.0f %s", value, units[idx])
        }
    }

    fun speed(bytesPerSec: Long): String {
        val bitsPerSec = bytesPerSec.coerceAtLeast(0L) * 8.0
        return when {
            bitsPerSec >= 1_000_000.0 -> {
                val mbps = bitsPerSec / 1_000_000.0
                if (mbps < 10.0) String.format(Locale.US, "%.1f Mb/s", mbps)
                else String.format(Locale.US, "%.0f Mb/s", mbps)
            }
            bitsPerSec >= 1_000.0 -> String.format(Locale.US, "%.0f Kb/s", bitsPerSec / 1_000.0)
            else -> "0 Kb/s"
        }
    }
}

object NetHelpers {
    fun ipv6Prefix(ip6: String): String =
        ip6.split(':').take(4).joinToString(":")

    fun ip4Changed(before: String, after: String): Boolean =
        before.isNotEmpty() && after.isNotEmpty() && before != after

    fun ip6Changed(before: String, after: String): Boolean =
        before.isNotEmpty() && after.isNotEmpty() && ipv6Prefix(before) != ipv6Prefix(after)

    fun anyIpChanged(before4: String, after4: String, before6: String, after6: String): Boolean =
        ip4Changed(before4, after4) || ip6Changed(before6, after6)

    fun buildDnsQuery(domain: String, id: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write((id shr 8) and 0xFF)
        out.write(id and 0xFF)
        out.write(1)
        out.write(0)
        out.write(0)
        out.write(1)
        repeat(6) { out.write(0) }
        val trimmed = domain.trimEnd('.')
        for (label in trimmed.split('.')) {
            out.write(label.length)
            out.write(label.toByteArray(Charsets.US_ASCII))
        }
        out.write(0)
        out.write(0)
        out.write(1)
        out.write(0)
        out.write(1)
        return out.toByteArray()
    }

    fun isDnsResponseValid(buf: ByteArray, len: Int, id: Int): Boolean {
        return len >= 12 &&
            (buf[0].toInt() and 0xFF) == ((id shr 8) and 0xFF) &&
            (buf[1].toInt() and 0xFF) == (id and 0xFF) &&
            (buf[2].toInt() and 0x80) != 0 &&
            (buf[3].toInt() and 0x0F) == 0
    }

    private fun calcRate(prev: ShareStatus?, elapsedMs: Long, currentBytes: Long, prevBytes: Long?): Long {
        if (prev != null && prev.isActive && elapsedMs > 0 && prevBytes != null) {
            val delta = currentBytes - prevBytes
            if (delta >= 0) return (delta * 1000L) / elapsedMs
        }
        return 0L
    }

    fun parseShareStatus(rawJson: String, prev: ShareStatus?, elapsedMs: Long): ShareStatus {
        val json = runCatching { JSONObject(rawJson) }.getOrElse {
            return ShareStatus(state = ShareState.ERROR, detail = rawJson)
        }
        val state = when (json.optString("state")) {
            "starting" -> ShareState.STARTING
            "active" -> ShareState.ACTIVE
            "stopping" -> ShareState.STOPPING
            "error" -> ShareState.ERROR
            else -> ShareState.IDLE
        }
        val clientsArr = json.optJSONArray("clients")
        val devices = buildList {
            if (clientsArr != null) {
                for (i in 0 until clientsArr.length()) {
                    val obj = clientsArr.optJSONObject(i) ?: continue
                    add(
                        Device(
                            name = obj.optString("name", ""),
                            ip = obj.optString("ip", ""),
                            mac = obj.optString("mac", ""),
                            isUsb = obj.optBoolean("usb", false)
                        )
                    )
                }
            }
        }
        val up = json.optLong("up")
        val down = json.optLong("down")
        val downRate = calcRate(prev, elapsedMs, down, prev?.bytesDown)
        val upRate = calcRate(prev, elapsedMs, up, prev?.bytesUp)
        return ShareStatus(
            state = state,
            detail = json.optString("detail", ""),
            fastPath = json.optBoolean("fastPath", false),
            upstreamOk = json.optBoolean("upstreamOk", false),
            bytesUp = up,
            bytesDown = down,
            since = json.optLong("since", 0L),
            devices = devices,
            speed = downRate + upRate,
            speedDown = downRate,
            speedUp = upRate,
            fastPath6 = json.optBoolean("fastPath6", false),
            udpFast = json.optBoolean("udpFast", false),
            congestion = json.optString("congestion", ""),
            mtu = json.optInt("mtu", 0),
            combined = json.optInt("combined", 0),
            vpn = json.optString("vpn", "")
        )
    }
}
