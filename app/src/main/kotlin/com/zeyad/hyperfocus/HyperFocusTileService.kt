package com.zeyad.hyperfocus

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import java.util.concurrent.Executors

class HyperFocusTileService : TileService() {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        if (Settings.canDrawOverlays(this)) {
            startForegroundService(
                Intent(this, EdgeOverlayService::class.java).setAction(EdgeOverlayService.ACTION_OPEN_DRAWER)
            )
            refreshTileState()
        } else {
            executor.execute {
                val cur = RootEngine.fetchTelemetry().mode
                val next = when (cur) {
                    "balanced" -> "performance"
                    "performance" -> "auto"
                    else -> "balanced"
                }
                RootEngine.setMode(next)
                mainHandler.post { refreshTileState() }
            }
        }
    }

    private fun refreshTileState() {
        executor.execute {
            val t = RootEngine.fetchTelemetry()
            mainHandler.post {
                val tile = qsTile ?: return@post
                tile.label = "HyperFocus"
                tile.subtitle = when (t.mode) {
                    "performance" -> "أقصى أداء"
                    "auto" -> "تلقائي ذكي"
                    "powersave" -> "توفير طاقة"
                    else -> "متوازن"
                }
                tile.state = if (t.mode == "performance" || t.mode == "auto") Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.updateTile()
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
