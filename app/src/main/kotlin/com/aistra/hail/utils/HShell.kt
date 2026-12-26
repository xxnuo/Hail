package com.aistra.hail.utils

import android.os.Build
import androidx.annotation.RequiresApi

object HShell {
    private const val BATCH_STATUS_PREFIX = "__HAIL_STATUS__"

    private fun getCurrentUserId(): Int = execSU("am get-current-user").second?.trim()?.toIntOrNull() ?: 0

    private val userArg: String
        get() = "--user ${getCurrentUserId()}"

    fun execute(command: String, root: Boolean): Pair<Int, String?> = runCatching {
        ProcessBuilder(if (root) "su" else "sh").redirectErrorStream(true).start().run {
            val output = StringBuffer()
            val reader = Thread {
                inputStream.bufferedReader().use {
                    output.append(it.readText())
                }
            }.also { it.start() }
            outputStream.use {
                it.write(command.toByteArray())
            }
            waitFor().also {
                reader.join()
                destroy()
            } to output.toString()
        }
    }.getOrElse { 1 to it.stackTraceToString() }

    private fun execSU(command: String) = execute(command, true)

    private fun execSUBatch(packageNames: Collection<String>, command: (String, String) -> String): Set<String> {
        val targets = packageNames.distinct()
        if (targets.isEmpty()) return emptySet()
        val script = buildString {
            append("USER_ID=$(am get-current-user 2>/dev/null | tr -dc '0-9')\n")
            append("[ -n \"\$USER_ID\" ] || USER_ID=0\n")
            val user = "--user \"\$USER_ID\""
            targets.forEachIndexed { index, packageName ->
                append("{ ").append(command(user, shellQuote(packageName))).append("; } >/dev/null 2>&1\n")
                append("echo $BATCH_STATUS_PREFIX$index:$?\n")
            }
        }
        val output = execSU(script).second.orEmpty()
        val successIndexes = output.lineSequence().mapNotNull { line ->
            if (!line.startsWith(BATCH_STATUS_PREFIX)) return@mapNotNull null
            val status = line.removePrefix(BATCH_STATUS_PREFIX).split(':', limit = 2)
            status.getOrNull(0)?.toIntOrNull()?.takeIf { status.getOrNull(1) == "0" }
        }.toSet()
        return targets.filterIndexed { index, _ -> index in successIndexes }.toSet()
    }

    private fun shellQuote(value: String) = "'${value.replace("'", "'\"'\"'")}'"

    val checkSU get() = execSU("whoami").first == 0

    val lockScreen get() = execSU("input keyevent KEYCODE_POWER").first == 0

    fun launchApp(packageName: String): Boolean =
        HPackages.getLaunchComponentName(packageName)?.let {
            execSU("am start $userArg -n ${shellQuote(it.flattenToString())}").first == 0
        } ?: false

    fun forceStopApp(packageName: String): Boolean =
        execSU("am force-stop $userArg ${shellQuote(packageName)}").first == 0

    fun forceStopApps(packageNames: Collection<String>): Set<String> =
        execSUBatch(packageNames) { user, pkg -> "am force-stop $user $pkg" }

    fun setAppDisabled(packageName: String, disabled: Boolean): Boolean =
        execSU("pm ${if (disabled) "disable" else "enable"} $userArg ${shellQuote(packageName)}").first == 0

    fun setAppsDisabled(packageNames: Collection<String>, disabled: Boolean): Set<String> =
        execSUBatch(packageNames) { user, pkg -> "pm ${if (disabled) "disable" else "enable"} $user $pkg" }

    fun setAppHidden(packageName: String, hidden: Boolean): Boolean =
        execSU("pm ${if (hidden) "hide" else "unhide"} $userArg ${shellQuote(packageName)}").first == 0

    fun setAppsHidden(packageNames: Collection<String>, hidden: Boolean): Set<String> =
        execSUBatch(packageNames) { user, pkg -> "pm ${if (hidden) "hide" else "unhide"} $user $pkg" }

    fun setAppSuspended(packageName: String, suspended: Boolean): Boolean =
        execSU("pm ${if (suspended) "suspend" else "unsuspend"} $userArg ${shellQuote(packageName)}").first == 0

    fun setAppsSuspended(packageNames: Collection<String>, suspended: Boolean): Set<String> =
        execSUBatch(packageNames) { user, pkg -> "pm ${if (suspended) "suspend" else "unsuspend"} $user $pkg" }

    fun uninstallApp(packageName: String) = execSU(
        "pm ${if (HPackages.canUninstallNormally(packageName)) "uninstall" else "uninstall $userArg"} ${shellQuote(packageName)}"
    ).first == 0

    fun reinstallApp(packageName: String) =
        execSU("pm install-existing $userArg ${shellQuote(packageName)}").first == 0

    @RequiresApi(Build.VERSION_CODES.P)
    fun setAppRestricted(packageName: String, restricted: Boolean) = execSU(
        "appops set $userArg ${shellQuote(packageName)} RUN_ANY_IN_BACKGROUND ${if (restricted) "ignore" else "allow"}"
    ).first == 0
    fun grantPermission(packageName: String, permission: String) =
        execSU("pm grant $userArg ${shellQuote(packageName)} ${shellQuote(permission)}").first == 0
}
