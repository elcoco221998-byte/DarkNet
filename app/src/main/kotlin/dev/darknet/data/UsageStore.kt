package dev.darknet.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

object UsageStore {
    private val _usage = MutableStateFlow(Usage())
    val usage: StateFlow<Usage> = _usage.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val raw = context.applicationContext
                .getSharedPreferences("usage", Context.MODE_PRIVATE)
                .getString("usage", null)
            _usage.value = parseUsage(raw).pruned(LocalDate.now())
            loaded = true
        }
    }

    fun addBytes(context: Context, deltaBytes: Long) {
        if (deltaBytes <= 0L) return
        load(context)
        val today = LocalDate.now().toString()
        val current = _usage.value
        val updatedDays = current.days.toMutableMap()
        updatedDays[today] = (updatedDays[today] ?: 0L) + deltaBytes
        _usage.value = current.copy(days = updatedDays)
    }

    fun recordSession(context: Context, record: SessionRecord) {
        load(context)
        val current = _usage.value
        val nextSessions = (listOf(record) + current.sessions).take(60)
        _usage.value = current.copy(sessions = nextSessions)
        save(context)
    }

    fun clear(context: Context) {
        load(context)
        _usage.value = Usage()
        save(context)
    }

    fun save(context: Context) {
        load(context)
        val current = _usage.value
        val root = JSONObject()
        val daysObj = JSONObject()
        for ((k, v) in current.days) {
            daysObj.put(k, v)
        }
        root.put("days", daysObj)
        val sessionsArr = JSONArray()
        for (s in current.sessions) {
            sessionsArr.put(
                JSONObject()
                    .put("s", s.start)
                    .put("e", s.end)
                    .put("b", s.bytes)
                    .put("d", s.devices)
            )
        }
        root.put("sessions", sessionsArr)
        context.applicationContext
            .getSharedPreferences("usage", Context.MODE_PRIVATE)
            .edit()
            .putString("usage", root.toString())
            .apply()
    }

    private fun parseUsage(raw: String?): Usage {
        if (raw == null) return Usage()
        return runCatching {
            val json = JSONObject(raw)
            val days = LinkedHashMap<String, Long>()
            json.optJSONObject("days")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    days[k] = obj.optLong(k)
                }
            }
            val sessions = mutableListOf<SessionRecord>()
            json.optJSONArray("sessions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    sessions.add(
                        SessionRecord(
                            start = obj.optLong("s"),
                            end = obj.optLong("e"),
                            bytes = obj.optLong("b"),
                            devices = obj.optInt("d")
                        )
                    )
                }
            }
            Usage(days = days, sessions = sessions)
        }.getOrDefault(Usage())
    }
}
