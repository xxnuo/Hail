package com.aistra.hail.work

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.app.AppManager
import com.aistra.hail.app.HailData

class FrozenWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val pkg = inputData.getString(HailData.KEY_PACKAGE) ?: return Result.failure()
        val frozen = inputData.getBoolean(HailData.KEY_FROZEN, true)
        return if (AppManager.setAppFrozen(pkg, frozen)) {
            app.setAutoFreezeService()
            Result.success()
        } else Result.failure()
    }
}
