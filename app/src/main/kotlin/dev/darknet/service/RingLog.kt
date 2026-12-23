package dev.darknet.service

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object RingLog {
    private val buffer = ArrayDeque<String>(401)
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    private fun append(level: String, message: String) {
        Log.println(if (level == "E") Log.ERROR else Log.INFO, "DarkNet", message)
        buffer.addLast("${fmt.format(Date())} $level $message")
        while (buffer.size > 400) {
            buffer.removeFirst()
        }
    }

    fun i(message: String) = append("I", message)

    fun w(message: String) = append("W", message)

    fun e(message: String, t: Throwable) {
        append("E", "$message: ${t.javaClass.simpleName}: ${t.message}")
        t.stackTrace.take(6).forEach { frame ->
            append("E", "    at $frame")
        }
    }

    @Synchronized
    fun snapshot(): List<String> = buffer.toList()
}
