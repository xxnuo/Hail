package com.aistra.hail.services

import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.app.HailApi
import com.aistra.hail.app.HailData
import com.aistra.hail.receiver.QuickActionReceiver

@RequiresApi(Build.VERSION_CODES.N)
abstract class QuickActionTileService(
    private val action: String,
    private val requiresUnlock: Boolean = false
) : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val block = {
            sendBroadcast(Intent(this, QuickActionReceiver::class.java).setAction(action))
        }
        if (requiresUnlock && isLocked) unlockAndRun(block) else block()
    }
}

@RequiresApi(Build.VERSION_CODES.N)
class UnfreezeAllTileService : QuickActionTileService(HailApi.ACTION_UNFREEZE_ALL, requiresUnlock = true)

@RequiresApi(Build.VERSION_CODES.N)
class LockFreezeTileService : QuickActionTileService(HailApi.ACTION_LOCK_FREEZE)

@RequiresApi(Build.VERSION_CODES.N)
class AutoFreezeTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val block = {
            HailData.autoFreezeAfterLock = !HailData.autoFreezeAfterLock
            app.setAutoFreezeService()
            updateTile()
            requestListeningState(this, ComponentName(this, QSTileService::class.java))
        }
        if (isLocked) unlockAndRun(block) else block()
    }

    private fun updateTile() {
        qsTile?.apply {
            state = if (HailData.autoFreezeAfterLock) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }
}
