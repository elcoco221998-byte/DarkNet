package dev.darknet.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

data class Vitals(
    val network: String = "",
    val signalBars: Int = -1,
    val signalDbm: Int? = null,
    val batteryPercent: Int = -1,
    val charging: Boolean = false,
    val temperatureC: Double? = null
)

@Composable
fun rememberVitals(): State<Vitals> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(Vitals()) }

    DisposableEffect(context) {
        fun updateBattery(intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) (level * 100) / scale else -1
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            val rawTemp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            val tempC = if (rawTemp > -500) rawTemp / 10.0 else null
            state.value = state.value.copy(
                batteryPercent = pct,
                charging = charging,
                temperatureC = tempC
            )
        }

        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                updateBattery(intent)
            }
        }
        val sticky = runCatching {
            context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        updateBattery(sticky)

        val tm = context.getSystemService(TelephonyManager::class.java)
        var telephonyCb: TelephonyCallback? = null
        val hasPhonePerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (tm != null && hasPhonePerm) {
            runCatching {
                val cb = object : TelephonyCallback(),
                    TelephonyCallback.DisplayInfoListener,
                    TelephonyCallback.SignalStrengthsListener {

                    override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
                        val label = when (info.overrideNetworkType) {
                            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> "5G+"
                            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA -> "5G"
                            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO,
                            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA -> "4G+"
                            else -> when (info.networkType) {
                                TelephonyManager.NETWORK_TYPE_NR -> "5G"
                                TelephonyManager.NETWORK_TYPE_LTE -> "4G"
                                TelephonyManager.NETWORK_TYPE_HSPAP,
                                TelephonyManager.NETWORK_TYPE_HSPA,
                                TelephonyManager.NETWORK_TYPE_HSDPA,
                                TelephonyManager.NETWORK_TYPE_HSUPA,
                                TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
                                else -> ""
                            }
                        }
                        state.value = state.value.copy(network = label)
                    }

                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        val dbm = signalStrength.cellSignalStrengths.firstOrNull()?.dbm
                        state.value = state.value.copy(
                            signalBars = signalStrength.level,
                            signalDbm = dbm
                        )
                    }
                }
                tm.registerTelephonyCallback(context.mainExecutor, cb)
                telephonyCb = cb
            }
        }

        onDispose {
            runCatching { context.unregisterReceiver(batteryReceiver) }
            if (tm != null && telephonyCb != null) {
                runCatching { tm.unregisterTelephonyCallback(telephonyCb!!) }
            }
        }
    }

    return state
}
