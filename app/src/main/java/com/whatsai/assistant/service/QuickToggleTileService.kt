package com.whatsai.assistant.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.whatsai.assistant.data.AssistantPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android Quick Settings Tile (in the pull-down notification shade) so the user can
 * toggle WhatsAI Assistant ON or OFF anytime with a single tap without even leaving WhatsApp!
 */
class QuickToggleTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        tileScope.launch {
            val prefs = AssistantPreferences(applicationContext)
            val newState = !prefs.getSnapshot().isEnabled
            prefs.setEnabled(newState)

            if (newState) {
                AssistantMonitorService.start(applicationContext)
            } else {
                AssistantMonitorService.stop(applicationContext)
            }
            updateTileUi(newState)
        }
    }

    private fun refreshTileState() {
        tileScope.launch {
            val enabled = AssistantPreferences(applicationContext).getSnapshot().isEnabled
            updateTileUi(enabled)
        }
    }

    private fun updateTileUi(enabled: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (enabled) "مساعد واتساب: نشط" else "مساعد واتساب: متوقف"
        tile.updateTile()
    }

    override fun onDestroy() {
        super.onDestroy()
        tileScope.cancel()
    }
}
