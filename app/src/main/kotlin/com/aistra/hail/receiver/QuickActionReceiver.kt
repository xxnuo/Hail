package com.aistra.hail.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.R
import com.aistra.hail.app.AppManager
import com.aistra.hail.app.HailApi
import com.aistra.hail.app.HailData
import com.aistra.hail.utils.HLog
import com.aistra.hail.utils.HUI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class QuickActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action !in ACTIONS) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            var shouldSyncAutoFreeze = false
            try {
                if (HailData.workingMode == HailData.MODE_DEFAULT) {
                    withContext(Dispatchers.Main) { HUI.showToast(R.string.msg_guide) }
                    return@launch
                }
                when (action) {
                    HailApi.ACTION_FREEZE_ALL,
                    HailApi.ACTION_FREEZE_NON_WHITELISTED -> {
                        shouldSyncAutoFreeze = true
                        if (AppManager.setAllFrozen(true).toastArg == null) {
                            withContext(Dispatchers.Main) { HUI.showToast(R.string.permission_denied) }
                        }
                    }

                    HailApi.ACTION_UNFREEZE_ALL -> {
                        shouldSyncAutoFreeze = true
                        if (AppManager.setAllFrozen(false).toastArg == null) {
                            withContext(Dispatchers.Main) { HUI.showToast(R.string.permission_denied) }
                        }
                    }

                    HailApi.ACTION_LOCK -> {
                        if (!AppManager.lockScreen) {
                            withContext(Dispatchers.Main) { HUI.showToast(R.string.permission_denied) }
                        }
                    }

                    HailApi.ACTION_LOCK_FREEZE -> {
                        shouldSyncAutoFreeze = true
                        val freezeResult = AppManager.setAllFrozen(true)
                        if (freezeResult.toastArg == null) {
                            withContext(Dispatchers.Main) { HUI.showToast(R.string.permission_denied) }
                        } else if (!AppManager.lockScreen) {
                            withContext(Dispatchers.Main) { HUI.showToast(R.string.permission_denied) }
                        }
                    }
                }
            } catch (t: Throwable) {
                HLog.e(t)
            } finally {
                if (shouldSyncAutoFreeze) {
                    runCatching { app.syncAutoFreezeService() }.onFailure(HLog::e)
                }
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val ACTIONS = setOf(
            HailApi.ACTION_FREEZE_ALL,
            HailApi.ACTION_UNFREEZE_ALL,
            HailApi.ACTION_FREEZE_NON_WHITELISTED,
            HailApi.ACTION_LOCK,
            HailApi.ACTION_LOCK_FREEZE
        )
    }
}
