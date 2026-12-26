package com.aistra.hail.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.app.AppStateCache
import com.aistra.hail.app.AppUsageHistory
import com.aistra.hail.app.HailData
import com.aistra.hail.utils.HLog
import com.aistra.hail.utils.HShizuku.setAppRestricted
import com.aistra.hail.utils.HTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class UnsuspendedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PACKAGE_UNSUSPENDED_MANUALLY) return
        val packageName = intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME) ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (HTarget.P && HailData.workingMode == HailData.MODE_SHIZUKU_SUSPEND) {
                    runCatching { setAppRestricted(packageName, false) }.onFailure(HLog::e)
                }
                AppUsageHistory.record(listOf(packageName), false)
                AppStateCache.markFrozen(listOf(packageName), false)
                AppStateCache.refresh(packageName)
                app.syncAutoFreezeService()
            } catch (t: Throwable) {
                HLog.e(t)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val ACTION_PACKAGE_UNSUSPENDED_MANUALLY =
            "android.intent.action.PACKAGE_UNSUSPENDED_MANUALLY"
    }
}
