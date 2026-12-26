package com.aistra.hail.services

import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.R
import com.aistra.hail.app.HailApi
import com.aistra.hail.app.HailData
import com.aistra.hail.receiver.QuickActionReceiver

@RequiresApi(Build.VERSION_CODES.N)
class QSTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val action = HailData.tileAction
        val block = {
            if (action == HailData.AUTO_FREEZE_AFTER_LOCK) {
                HailData.autoFreezeAfterLock = !HailData.autoFreezeAfterLock
                app.setAutoFreezeService()
                updateTile()
                requestListeningState(this, ComponentName(this, AutoFreezeTileService::class.java))
            } else {
                sendBroadcast(Intent(this, QuickActionReceiver::class.java).setAction(
                    when (action) {
                        HailData.ACTION_FREEZE_ALL -> HailApi.ACTION_FREEZE_ALL
                        HailData.ACTION_FREEZE_NON_WHITELISTED -> HailApi.ACTION_FREEZE_NON_WHITELISTED
                        HailData.ACTION_LOCK -> HailApi.ACTION_LOCK
                        HailData.ACTION_LOCK_FREEZE -> HailApi.ACTION_LOCK_FREEZE
                        else -> HailApi.ACTION_UNFREEZE_ALL
                    }
                ))
            }
        }
        val requiresUnlock = action == HailData.AUTO_FREEZE_AFTER_LOCK || action == HailData.ACTION_UNFREEZE_ALL
        if (requiresUnlock && isLocked) unlockAndRun(block) else block()
    }

    override fun onTileAdded() {
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(
            this, when (HailData.tileAction) {
                HailData.ACTION_UNFREEZE_ALL -> R.drawable.ic_round_unfrozen
                HailData.ACTION_LOCK, HailData.ACTION_LOCK_FREEZE -> R.drawable.ic_outline_lock
                else -> R.drawable.ic_round_frozen
            }
        )
        val entries = resources.getStringArray(R.array.tile_action_entries)
        val index = HailData.TILE_ACTION_VALUES.indexOf(HailData.tileAction).takeIf { it in entries.indices } ?: 0
        tile.label = entries[index]
        tile.state =
            if (HailData.tileAction != HailData.AUTO_FREEZE_AFTER_LOCK || HailData.autoFreezeAfterLock) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
