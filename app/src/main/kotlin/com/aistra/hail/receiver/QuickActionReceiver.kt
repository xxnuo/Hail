package com.aistra.hail.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.app.AppManager
import com.aistra.hail.app.HailApi
import com.aistra.hail.utils.HLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class QuickActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                when (intent.action) {
                    HailApi.ACTION_FREEZE_ALL,
                    HailApi.ACTION_FREEZE_NON_WHITELISTED -> AppManager.setAllFrozen(true)

                    HailApi.ACTION_UNFREEZE_ALL -> AppManager.setAllFrozen(false)
                    HailApi.ACTION_LOCK -> check(AppManager.lockScreen)
                    HailApi.ACTION_LOCK_FREEZE -> {
                        AppManager.setAllFrozen(true)
                        check(AppManager.lockScreen)
                    }
                }
                if (intent.action != HailApi.ACTION_LOCK) app.setAutoFreezeService()
            }.onFailure(HLog::e)
            pendingResult.finish()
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
