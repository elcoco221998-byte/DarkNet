package dev.darknet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

enum class SpeedPhase {
    IDLE, PING, DOWNLOAD, UPLOAD, DONE, FAILED
}

data class SpeedResult(
    val phase: SpeedPhase = SpeedPhase.IDLE,
    val liveMbps: Double = 0.0,
    val pingMs: Long? = null,
    val downMbps: Double? = null,
    val upMbps: Double? = null,
    val error: String? = null
) {
    val isRunning: Boolean
        get() = phase == SpeedPhase.PING || phase == SpeedPhase.DOWNLOAD || phase == SpeedPhase.UPLOAD
}

object SpeedTester {
    private val _result = MutableStateFlow(SpeedResult())
    val result: StateFlow<SpeedResult> = _result.asStateFlow()

    private val uploadChunk: ByteArray by lazy { kotlin.random.Random.nextBytes(65536) }

    private fun open(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.useCaches = false
        return conn
    }

    private fun uploadStream(counter: AtomicLong, deadlineMs: Long) {
        val conn = open("https://speed.cloudflare.com/__up")
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setFixedLengthStreamingMode(8_000_000)
        try {
            var sent = 0
            conn.outputStream.use { out ->
                while (sent < 8_000_000 && System.currentTimeMillis() < deadlineMs) {
                    val toWrite = minOf(uploadChunk.size, 8_000_000 - sent)
                    out.write(uploadChunk, 0, toWrite)
                    sent += toWrite
                    counter.addAndGet(toWrite.toLong())
                }
            }
            if (sent >= 8_000_000) {
                runCatching { conn.inputStream.use { it.readBytes() } }
            }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun measurePing(): Long = withContext(Dispatchers.IO) {
        val times = mutableListOf<Long>()
        repeat(4) {
            runCatching {
                val start = System.nanoTime()
                val conn = open("https://speed.cloudflare.com/__down?bytes=0")
                try {
                    conn.inputStream.use { it.readBytes() }
                    val elapsedMs = (System.nanoTime() - start) / 1_000_000L
                    times.add(elapsedMs)
                } finally {
                    conn.disconnect()
                }
            }
        }
        if (times.isEmpty()) throw IllegalStateException("Sin conexión")
        times.sorted()[times.size / 2]
    }

    private suspend fun measureTransfer(isUpload: Boolean): Double = coroutineScope {
        val counter = AtomicLong(0L)
        val startMs = System.currentTimeMillis()
        val deadlineMs = startMs + 5_000L

        val sampler = launch {
            var lastBytes = 0L
            var lastTime = startMs
            while (isActive) {
                delay(250L)
                val now = System.currentTimeMillis()
                val curBytes = counter.get()
                val dt = now - lastTime
                val mbps = if (dt <= 0L) 0.0 else ((curBytes - lastBytes) * 8.0 / 1_000_000.0) / (dt / 1000.0)
                _result.value = _result.value.copy(liveMbps = mbps)
                lastBytes = curBytes
                lastTime = now
            }
        }

        try {
            (0 until 4).map {
                async(Dispatchers.IO) {
                    while (System.currentTimeMillis() < deadlineMs) {
                        val err = runCatching {
                            if (isUpload) {
                                uploadStream(counter, deadlineMs)
                            } else {
                                val conn = open("https://speed.cloudflare.com/__down?bytes=50000000")
                                try {
                                    conn.inputStream.use { input ->
                                        val buf = ByteArray(65536)
                                        while (System.currentTimeMillis() < deadlineMs) {
                                            val n = input.read(buf)
                                            if (n < 0) break
                                            counter.addAndGet(n.toLong())
                                        }
                                    }
                                } finally {
                                    conn.disconnect()
                                }
                            }
                        }.exceptionOrNull()
                        if (err != null && counter.get() == 0L) throw err
                    }
                }
            }.awaitAll()
        } finally {
            sampler.cancel()
        }

        val total = counter.get()
        if (total <= 0L) throw IllegalStateException("No se transfirieron datos")
        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        ((total * 8.0) / 1_000_000.0) / (elapsed / 1000.0)
    }

    suspend fun run() {
        if (_result.value.isRunning) return
        try {
            _result.value = SpeedResult(phase = SpeedPhase.PING)
            val ping = measurePing()
            _result.value = _result.value.copy(phase = SpeedPhase.DOWNLOAD, liveMbps = 0.0, pingMs = ping)
            val down = measureTransfer(isUpload = false)
            _result.value = _result.value.copy(phase = SpeedPhase.UPLOAD, liveMbps = 0.0, downMbps = down)
            val up = measureTransfer(isUpload = true)
            _result.value = _result.value.copy(phase = SpeedPhase.DONE, liveMbps = 0.0, upMbps = up)
        } catch (ce: CancellationException) {
            _result.value = SpeedResult()
            throw ce
        } catch (t: Throwable) {
            _result.value = _result.value.copy(
                phase = SpeedPhase.FAILED,
                liveMbps = 0.0,
                error = t.message ?: "error"
            )
        }
    }
}
