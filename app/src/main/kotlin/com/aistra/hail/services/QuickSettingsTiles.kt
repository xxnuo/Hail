package com.aistra.hail.services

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
abstract class QuickActionTileService(private val action: String) : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile.state = Tile.STATE_ACTIVE
        qsTile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        sendBroadcast(Intent(this, QuickActionReceiver::class.java).setAction(action))
    }
}

@RequiresApi(Build.VERSION_CODES.N)
class UnfreezeAllTileService : QuickActionTileService(HailApi.ACTION_UNFREEZE_ALL)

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
        HailData.autoFreezeAfterLock = !HailData.autoFreezeAfterLock
        app.setAutoFreezeService(context = this)
        updateTile()
    }

    private fun updateTile() {
        qsTile.state = if (HailData.autoFreezeAfterLock) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        qsTile.updateTile()
    }
}
