package com.aistra.hail.app

import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.utils.HLog
import org.json.JSONObject
import java.io.File

object AppUsageHistory {
    enum class Action(val value: String) {
        FREEZE("freeze"),
        UNFREEZE("unfreeze"),
        LAUNCH("launch")
    }

    enum class Method(val value: String) {
        MANUAL("manual"),
        AUTO("auto")
    }

    data class Event(
        val packageName: String,
        val timestamp: Long,
        val action: Action,
        val method: Method
    ) {
        val frozen: Boolean?
            get() = when (action) {
                Action.FREEZE -> true
                Action.UNFREEZE -> false
                Action.LAUNCH -> null
            }
    }

    private val lock = Any()
    private val file get() = File(app.filesDir, "v1/app_usage.jsonl")

    fun record(
        packageNames: Collection<String>,
        frozen: Boolean,
        method: Method = Method.MANUAL
    ) = record(packageNames, if (frozen) Action.FREEZE else Action.UNFREEZE, method)

    fun recordLaunch(packageName: String) = record(listOf(packageName), Action.LAUNCH)

    private fun record(
        packageNames: Collection<String>,
        action: Action,
        method: Method = Method.MANUAL
    ) {
        if (packageNames.isEmpty()) return
        val timestamp = System.currentTimeMillis()
        runCatching {
            synchronized(lock) {
                file.parentFile?.mkdirs()
                file.appendText(packageNames.joinToString(separator = "\n", postfix = "\n") {
                    JSONObject()
                        .put(KEY_PACKAGE, it)
                        .put(KEY_TIMESTAMP, timestamp)
                        .put(KEY_ACTION, action.value)
                        .putOpt(KEY_FROZEN, action.takeIf { it != Action.LAUNCH }?.let { it == Action.FREEZE })
                        .put(KEY_METHOD, method.value)
                        .toString()
                })
            }
        }.onFailure(HLog::e)
    }

    fun read(): List<Event> = runCatching {
        synchronized(lock) {
            if (!file.exists()) return emptyList()
            file.useLines { lines -> lines.mapNotNull(::parse).toList() }
        }
    }.onFailure(HLog::e).getOrDefault(emptyList())

    private fun parse(line: String): Event? = runCatching {
        val json = JSONObject(line)
        val action = Action.entries.firstOrNull { it.value == json.optString(KEY_ACTION) }
            ?: when {
                json.has(KEY_FROZEN) -> if (json.getBoolean(KEY_FROZEN)) Action.FREEZE else Action.UNFREEZE
                else -> return null
            }
        Event(
            packageName = json.getString(KEY_PACKAGE),
            timestamp = json.getLong(KEY_TIMESTAMP),
            action = action,
            method = Method.entries.first { it.value == json.getString(KEY_METHOD) }
        )
    }.getOrNull()

    private const val KEY_PACKAGE = "package"
    private const val KEY_TIMESTAMP = "timestamp"
    private const val KEY_ACTION = "action"
    private const val KEY_FROZEN = "frozen"
    private const val KEY_METHOD = "method"
}
