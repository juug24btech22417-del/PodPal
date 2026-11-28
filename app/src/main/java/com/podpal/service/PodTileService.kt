package com.podpal.service

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.podpal.R
import com.podpal.core.AncMode
import com.podpal.data.Prefs

/**
 * Quick Settings tile for cycling AirPods Noise Control (ANC / Transparency / Off)
 * and displaying live L/R battery percentages in the shade.
 */
class PodTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val state = PodMonitorService.state.value
        if (state == null) {
            PodMonitorService.start(this)
            refreshTile()
            return
        }
        val nextMode = when (state.ancMode) {
            AncMode.NOISE_CANCELLATION -> AncMode.TRANSPARENCY
            AncMode.TRANSPARENCY, AncMode.ADAPTIVE -> AncMode.OFF
            AncMode.OFF -> AncMode.NOISE_CANCELLATION
        }
        PodMonitorService.setAncMode(nextMode)
        refreshTile(overrideMode = nextMode)
    }

    private fun refreshTile(overrideMode: AncMode? = null) {
        val tile = qsTile ?: return
        val state = PodMonitorService.state.value
        val prefs = Prefs(this)

        if (state == null) {
            val l = prefs.lastLeft()
            val r = prefs.lastRight()
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.app_name)
            tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_pod)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = if (l >= 0 || r >= 0) {
                    "Last: ${if (l >= 0) "$l%" else "—"} · ${if (r >= 0) "$r%" else "—"}"
                } else {
                    getString(R.string.buds_not_visible)
                }
            }
            tile.updateTile()
            return
        }

        val mode = overrideMode ?: state.ancMode
        val (label, iconRes, tileState) = when (mode) {
            AncMode.NOISE_CANCELLATION -> Triple(
                "Noise Cancel",
                R.drawable.ic_noise_cancellation,
                Tile.STATE_ACTIVE,
            )
            AncMode.TRANSPARENCY, AncMode.ADAPTIVE -> Triple(
                getString(R.string.anc_transparency),
                R.drawable.ic_transparency,
                Tile.STATE_ACTIVE,
            )
            AncMode.OFF -> Triple(
                "Noise Off",
                R.drawable.ic_noise_off,
                Tile.STATE_INACTIVE,
            )
        }

        tile.state = tileState
        tile.label = label
        tile.icon = Icon.createWithResource(this, iconRes)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val l = state.left.text()
            val r = state.right.text()
            val c = state.caseBattery.percent?.let { " · C $it%" } ?: ""
            tile.subtitle = "L $l · R $r$c"
        }
        tile.updateTile()
    }

    companion object {
        fun requestUpdate(context: Context) {
            try {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, PodTileService::class.java),
                )
            } catch (_: Exception) {
            }
        }
    }
}
