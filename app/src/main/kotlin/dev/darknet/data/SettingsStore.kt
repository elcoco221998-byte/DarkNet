package dev.darknet.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "darknet_settings")

data class Settings(
    val fastEngine: Boolean = true,
    val usb: Boolean = false,
    val quotaGb: Int = 0,
    val quotaResetDay: Int = 1,
    val quotaStop: Boolean = false,
    val idleMinutes: Int = 0,
    val deviceAlerts: Boolean = true,
    val accent: String = "VIOLET",
    val theme: String = "dark",
    val onboarded: Boolean = false,
    val dns: String = "normal",
    val dnsAutoResult: String = "",
    val band: String = "auto",
    val stabilityAlerts: Boolean = true,
    val lock: Boolean = false,
    val bbr: Boolean = true,
    val mtu: String = "auto",
    val combine: Boolean = false,
    val heatLimit: Int = 43,
    val heatStop: Boolean = false,
    val speedIcon: Boolean = true,
    val vpnLock: Boolean = false,
    val autoRestartData: Boolean = false
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val FAST_ENGINE = booleanPreferencesKey("fast_engine")
        val USB = booleanPreferencesKey("usb")
        val QUOTA_GB = intPreferencesKey("quota_gb")
        val QUOTA_RESET_DAY = intPreferencesKey("quota_reset_day")
        val QUOTA_STOP = booleanPreferencesKey("quota_stop")
        val IDLE_MINUTES = intPreferencesKey("idle_minutes")
        val DEVICE_ALERTS = booleanPreferencesKey("device_alerts")
        val ACCENT = stringPreferencesKey("accent")
        val THEME = stringPreferencesKey("theme")
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val DNS = stringPreferencesKey("dns")
        val DNS_AUTO_RESULT = stringPreferencesKey("dns_auto_result")
        val BAND = stringPreferencesKey("band")
        val STABILITY_ALERTS = booleanPreferencesKey("stability_alerts")
        val LOCK = booleanPreferencesKey("lock")
        val BBR = booleanPreferencesKey("bbr")
        val MTU = stringPreferencesKey("mtu")
        val COMBINE = booleanPreferencesKey("combine")
        val HEAT_LIMIT = intPreferencesKey("heat_limit")
        val HEAT_STOP = booleanPreferencesKey("heat_stop")
        val SPEED_ICON = booleanPreferencesKey("speed_icon")
        val VPN_LOCK = booleanPreferencesKey("vpn_lock")
        val AUTO_RESTART_DATA = booleanPreferencesKey("auto_restart_data")
    }

    val flow: Flow<Settings> = context.applicationContext.settingsDataStore.data.map { prefs ->
        val rawDns = prefs[Keys.DNS]
        val validDns = if (rawDns != null && DnsPresets.labels.containsKey(rawDns)) rawDns else "normal"
        Settings(
            fastEngine = prefs[Keys.FAST_ENGINE] ?: true,
            usb = prefs[Keys.USB] ?: false,
            quotaGb = (prefs[Keys.QUOTA_GB] ?: 0).coerceAtLeast(0),
            quotaResetDay = (prefs[Keys.QUOTA_RESET_DAY] ?: 1).coerceIn(1, 28),
            quotaStop = prefs[Keys.QUOTA_STOP] ?: false,
            idleMinutes = (prefs[Keys.IDLE_MINUTES] ?: 0).coerceAtLeast(0),
            deviceAlerts = prefs[Keys.DEVICE_ALERTS] ?: true,
            accent = prefs[Keys.ACCENT] ?: "VIOLET",
            theme = prefs[Keys.THEME] ?: "dark",
            onboarded = prefs[Keys.ONBOARDED] ?: false,
            dns = validDns,
            dnsAutoResult = prefs[Keys.DNS_AUTO_RESULT] ?: "",
            band = prefs[Keys.BAND] ?: "auto",
            stabilityAlerts = prefs[Keys.STABILITY_ALERTS] ?: true,
            lock = prefs[Keys.LOCK] ?: false,
            bbr = prefs[Keys.BBR] ?: true,
            mtu = prefs[Keys.MTU] ?: "auto",
            combine = prefs[Keys.COMBINE] ?: false,
            heatLimit = prefs[Keys.HEAT_LIMIT] ?: 43,
            heatStop = prefs[Keys.HEAT_STOP] ?: false,
            speedIcon = prefs[Keys.SPEED_ICON] ?: true,
            vpnLock = prefs[Keys.VPN_LOCK] ?: false,
            autoRestartData = prefs[Keys.AUTO_RESTART_DATA] ?: false
        )
    }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        context.applicationContext.settingsDataStore.edit { it[key] = value }
    }

    suspend fun setFastEngine(v: Boolean) = set(Keys.FAST_ENGINE, v)
    suspend fun setUsb(v: Boolean) = set(Keys.USB, v)
    suspend fun setQuotaGb(v: Int) = set(Keys.QUOTA_GB, v.coerceAtLeast(0))
    suspend fun setQuotaResetDay(v: Int) = set(Keys.QUOTA_RESET_DAY, v.coerceIn(1, 28))
    suspend fun setQuotaStop(v: Boolean) = set(Keys.QUOTA_STOP, v)
    suspend fun setIdleMinutes(v: Int) = set(Keys.IDLE_MINUTES, v.coerceAtLeast(0))
    suspend fun setDeviceAlerts(v: Boolean) = set(Keys.DEVICE_ALERTS, v)
    suspend fun setAccent(v: String) = set(Keys.ACCENT, v)
    suspend fun setTheme(v: String) = set(Keys.THEME, v)
    suspend fun setOnboarded(v: Boolean) = set(Keys.ONBOARDED, v)
    suspend fun setDns(v: String) = set(Keys.DNS, v)
    suspend fun setDnsAutoResult(v: String) = set(Keys.DNS_AUTO_RESULT, v)
    suspend fun setBand(v: String) = set(Keys.BAND, v)
    suspend fun setStabilityAlerts(v: Boolean) = set(Keys.STABILITY_ALERTS, v)
    suspend fun setLock(v: Boolean) = set(Keys.LOCK, v)
    suspend fun setBbr(v: Boolean) = set(Keys.BBR, v)
    suspend fun setMtu(v: String) = set(Keys.MTU, v)
    suspend fun setCombine(v: Boolean) = set(Keys.COMBINE, v)
    suspend fun setHeatLimit(v: Int) = set(Keys.HEAT_LIMIT, v)
    suspend fun setHeatStop(v: Boolean) = set(Keys.HEAT_STOP, v)
    suspend fun setSpeedIcon(v: Boolean) = set(Keys.SPEED_ICON, v)
    suspend fun setVpnLock(v: Boolean) = set(Keys.VPN_LOCK, v)
    suspend fun setAutoRestartData(v: Boolean) = set(Keys.AUTO_RESTART_DATA, v)
}
