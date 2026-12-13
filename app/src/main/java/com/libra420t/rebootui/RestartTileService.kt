package com.libra420t.rebootui

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RestartTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        ShizukuManager.init(applicationContext)
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val state = ShizukuManager.refreshState(applicationContext)
        if (state.status != ShizukuStatus.READY) {
            Toast.makeText(
                applicationContext,
                "Open RebootUI to authorize Shizuku first",
                Toast.LENGTH_SHORT
            ).show()
            updateTileState()
            return
        }

        scope.launch {
            val result = ShizukuManager.executeRestart(applicationContext)
            result.onFailure { err ->
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        applicationContext,
                        err.message ?: "Failed to restart SystemUI",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val status = ShizukuManager.refreshState(applicationContext).status
        tile.state = if (status == ShizukuStatus.READY) {
            Tile.STATE_INACTIVE
        } else {
            Tile.STATE_UNAVAILABLE
        }
        tile.updateTile()
    }
}