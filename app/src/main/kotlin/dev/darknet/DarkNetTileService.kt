package dev.darknet

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.darknet.data.Formatters
import dev.darknet.data.ShareState

class DarkNetTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val status = ShareService.status.value
        ShizukuBridge.refresh()
        when {
            status.isActive -> ShareService.stop(this)
            status.isBusy -> Unit
            ShizukuBridge.state.value == ShizukuState.READY -> ShareService.start(this)
            else -> {
                val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (Build.VERSION.SDK_INT >= 34) {
                    val pi = PendingIntent.getActivity(
                        this,
                        41,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(intent)
                }
            }
        }
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val status = ShareService.status.value
        tile.label = "DarkNet"
        tile.state = when (status.state) {
            ShareState.ACTIVE -> Tile.STATE_ACTIVE
            ShareState.STARTING, ShareState.STOPPING -> Tile.STATE_UNAVAILABLE
            else -> Tile.STATE_INACTIVE
        }
        tile.subtitle = when (status.state) {
            ShareState.ACTIVE -> "${status.devices.size} eq · ${Formatters.bytes(status.bytesUp + status.bytesDown)}"
            ShareState.STARTING -> "Iniciando…"
            ShareState.STOPPING -> "Deteniendo…"
            ShareState.ERROR -> "Error"
            ShareState.IDLE -> "Sin compartir"
        }
        tile.updateTile()
    }
}
