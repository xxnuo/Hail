package com.aistra.hail.app

import android.content.Intent
import com.aistra.hail.BuildConfig
import com.aistra.hail.utils.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AppManager {
    data class SetListFrozenResult(
        val successPackages: Set<String>,
        val hasFailure: Boolean,
        val toastArg: String?
    )

    val lockScreen: Boolean
        get() = with(HailData.workingMode) {
            when {
                startsWith(HailData.OWNER) -> HPolicy.lockScreen
                startsWith(HailData.DHIZUKU) -> HDhizuku.lockScreen
                startsWith(HailData.SU) || startsWith(HailData.JAILBREAK) -> HShell.lockScreen
                startsWith(HailData.SHIZUKU) -> HShizuku.lockScreen
                else -> false
            }
        }

    fun isAppFrozen(packageName: String): Boolean = with(HailData.workingMode) {
        when {
            endsWith(HailData.STOP) -> HPackages.isAppStopped(packageName)
            endsWith(HailData.DISABLE) -> HPackages.isAppDisabled(packageName)
            endsWith(HailData.HIDE) -> HPackages.isAppHidden(packageName)
            endsWith(HailData.SUSPEND) -> HPackages.isAppSuspended(packageName)
            else -> HPackages.isAppDisabled(packageName)
                    || HPackages.isAppHidden(packageName)
                    || HPackages.isAppSuspended(packageName)
        }
    }

    fun setListFrozen(frozen: Boolean, vararg appInfo: AppInfo): String? =
        setListFrozenResult(frozen, appInfo.asList()).toastArg

    fun setListFrozen(
        frozen: Boolean,
        appInfo: List<AppInfo>,
        skipWhitelisted: Boolean = true,
        method: AppUsageHistory.Method = AppUsageHistory.Method.MANUAL
    ): String? = setListFrozenResult(frozen, appInfo, skipWhitelisted, method).toastArg

    fun setAllFrozen(frozen: Boolean, skipWhitelisted: Boolean = true): SetListFrozenResult = setListFrozenResult(
        frozen,
        HailData.checkedListSnapshot().filter { isAppFrozen(it.packageName) != frozen },
        skipWhitelisted = skipWhitelisted
    )

    fun setListFrozenResult(frozen: Boolean, vararg appInfo: AppInfo): SetListFrozenResult =
        setListFrozenResult(frozen, appInfo.asList())

    fun setListFrozenResult(
        frozen: Boolean,
        appInfo: List<AppInfo>,
        skipWhitelisted: Boolean = true,
        method: AppUsageHistory.Method = AppUsageHistory.Method.MANUAL
    ): SetListFrozenResult {
        val targets = appInfo.filterListFrozenTargets(skipWhitelisted)
        return if (HailData.workingMode.startsWith(HailData.SU)) {
            val (success, hasFailure) = setSuListFrozen(frozen, targets)
            buildSetListFrozenResult(frozen, targets, success, hasFailure, method)
        } else {
            val success = mutableSetOf<String>()
            var hasFailure = false
            targets.forEach {
                when {
                    setAppFrozenRaw(it.packageName, frozen) -> success += it.packageName
                    it.applicationInfo != null -> hasFailure = true
                }
            }
            buildSetListFrozenResult(frozen, targets, success, hasFailure, method)
        }
    }

    private fun List<AppInfo>.filterListFrozenTargets(skipWhitelisted: Boolean): List<AppInfo> {
        val whitelistedPackages = if (skipWhitelisted) {
            HailData.checkedListSnapshot().filter { it.whitelisted }.mapTo(mutableSetOf()) { it.packageName }
        } else emptySet()
        return filter {
            it.packageName != BuildConfig.APPLICATION_ID &&
                    (!skipWhitelisted || (!it.whitelisted && it.packageName !in whitelistedPackages))
        }
    }

    private fun buildSetListFrozenResult(
        frozen: Boolean,
        appInfo: List<AppInfo>,
        success: Set<String>,
        hasFailure: Boolean,
        method: AppUsageHistory.Method
    ): SetListFrozenResult {
        if (success.isNotEmpty()) {
            AppUsageHistory.record(success, frozen, method)
            AppStateCache.markFrozen(success, frozen)
            AppStateCache.refreshAsync(success)
        }
        val toastArg = if (hasFailure && success.isEmpty()) null
        else if (success.size == 1) appInfo.firstOrNull { it.packageName in success }?.name?.toString()
        else success.size.toString()
        return SetListFrozenResult(success, hasFailure, toastArg)
    }

    private fun setSuListFrozen(frozen: Boolean, appInfo: List<AppInfo>): Pair<Set<String>, Boolean> {
        val packageNames = appInfo.map { it.packageName }
        val success = when (HailData.workingMode) {
            HailData.MODE_SU_STOP -> if (frozen) HShell.forceStopApps(packageNames)
            else appInfo.filter { it.applicationInfo != null }.mapTo(mutableSetOf()) { it.packageName }
            HailData.MODE_SU_DISABLE -> HShell.setAppsDisabled(packageNames, frozen)
            HailData.MODE_SU_HIDE -> HShell.setAppsHidden(packageNames, frozen)
            HailData.MODE_SU_SUSPEND -> HShell.setAppsSuspended(packageNames, frozen)
            else -> emptySet()
        }
        var hasFailure = false
        appInfo.forEach {
            if (it.packageName !in success && it.applicationInfo != null) hasFailure = true
        }
        return success to hasFailure
    }

    private fun setAppFrozenRaw(packageName: String, frozen: Boolean): Boolean =
        packageName != BuildConfig.APPLICATION_ID && when (HailData.workingMode) {
            HailData.MODE_OWNER_HIDE -> HPolicy.setAppHidden(packageName, frozen)
            HailData.MODE_OWNER_SUSPEND -> HPolicy.setAppSuspended(packageName, frozen)
            HailData.MODE_DHIZUKU_HIDE -> HDhizuku.setAppHidden(packageName, frozen)
            HailData.MODE_DHIZUKU_SUSPEND -> HDhizuku.setAppSuspended(packageName, frozen)
            HailData.MODE_SU_STOP -> !frozen || HShell.forceStopApp(packageName)
            HailData.MODE_SU_DISABLE -> HShell.setAppDisabled(packageName, frozen)
            HailData.MODE_SU_HIDE -> HShell.setAppHidden(packageName, frozen)
            HailData.MODE_SU_SUSPEND -> HShell.setAppSuspended(packageName, frozen)
            HailData.MODE_SHIZUKU_STOP -> !frozen || HShizuku.forceStopApp(packageName)
            HailData.MODE_SHIZUKU_DISABLE -> HShizuku.setAppDisabled(packageName, frozen)
            HailData.MODE_SHIZUKU_HIDE -> HShizuku.setAppHidden(packageName, frozen)
            HailData.MODE_SHIZUKU_SUSPEND -> HShizuku.setAppSuspended(packageName, frozen)
            HailData.MODE_ISLAND_HIDE -> HIsland.setAppHidden(packageName, frozen)
            HailData.MODE_ISLAND_SUSPEND -> HIsland.setAppSuspended(packageName, frozen)
            HailData.MODE_PRIVAPP_STOP -> !frozen || HPackages.forceStopApp(packageName)
            HailData.MODE_JAILBREAK_DISABLE, HailData.MODE_PRIVAPP_DISABLE ->
                HPackages.setAppDisabled(packageName, frozen)

            else -> false
        }

    fun setAppFrozen(
        packageName: String,
        frozen: Boolean,
        method: AppUsageHistory.Method = AppUsageHistory.Method.MANUAL
    ): Boolean =
        setAppFrozenRaw(packageName, frozen).also {
            if (it) {
                AppUsageHistory.record(listOf(packageName), frozen, method)
                AppStateCache.markFrozen(listOf(packageName), frozen)
                AppStateCache.refreshAsync(listOf(packageName))
            }
        }

    fun uninstallApp(packageName: String): Boolean = with(HailData.workingMode) {
        if (
            (startsWith(HailData.OWNER) && HPolicy.uninstallApp(packageName))
            || (startsWith(HailData.DHIZUKU) && HDhizuku.uninstallApp(packageName))
            || ((startsWith(HailData.SU) || startsWith(HailData.JAILBREAK)) && HShell.uninstallApp(packageName))
            || (startsWith(HailData.SHIZUKU) && HShizuku.uninstallApp(packageName))
        )
            return true
        HUI.startActivity(Intent.ACTION_DELETE, HPackages.packageUri(packageName))
        false
    }

    fun reinstallApp(packageName: String): Boolean = with(HailData.workingMode) {
        when {
            startsWith(HailData.SU) || startsWith(HailData.JAILBREAK) -> HShell.reinstallApp(packageName)
            startsWith(HailData.SHIZUKU) -> HShizuku.reinstallApp(packageName)
            else -> false
        }
    }

    fun launchAppPrivileged(packageName: String): Boolean = when {
        HailData.workingMode.startsWith(HailData.SU) -> HShell.launchApp(packageName)
        HailData.workingMode.startsWith(HailData.SHIZUKU) -> HShizuku.launchApp(packageName)
        else -> false
    }.also { if (it) AppUsageHistory.recordLaunch(packageName) }

    suspend fun execute(command: String): Pair<Int, String?> = withContext(Dispatchers.IO) {
        with(HailData.workingMode) {
            when {
                startsWith(HailData.SU) || startsWith(HailData.JAILBREAK) -> HShell.execute(command, true)
                startsWith(HailData.SHIZUKU) -> HShizuku.execute(command)
                else -> 0 to null
            }
        }
    }
}
