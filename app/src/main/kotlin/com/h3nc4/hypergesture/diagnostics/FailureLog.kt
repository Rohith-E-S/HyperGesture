// Copyright (C) 2026  Henrique Almeida <me@h3nc4.com>
//
// This file is part of HyperGesture.
//
// This program is free software: you can redistribute it and/or modify
// it under the terms of the GNU General Public License as published by
// the Free Software Foundation, either version 3 of the License, or
// (at your option) any later version.
//
// This program is distributed in the hope that it will be useful,
// but WITHOUT ANY WARRANTY; without even the implied warranty of
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
// GNU General Public License for more details.
//
// You should have received a copy of the GNU General Public License
// along with this program.  If not, see <https://www.gnu.org/licenses/>.

package com.h3nc4.hypergesture.diagnostics

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * Logcat cannot be trusted on the target ROM: its global `log.tag` threshold drops debug
 * and info logs, its `adb shell` lacks `WRITE_SECURE_SETTINGS`, and DropBox stayed empty —
 * a crash can be invisible from a host machine. So the stack trace goes to app storage:
 * `adb shell run-as com.h3nc4.hypergesture cat files/last_failure.txt` (debug builds).
 */
object FailureLog {

    private const val TAG = "HyperGesture"
    private const val FILE_NAME = "last_failure.txt"
    private const val MAX_CHARS = 16 * 1024
    private const val TRUNCATED_MARKER = "\n... [truncated]"

    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "hypergesture-failure-log").apply { isDaemon = true }
    }

    /**
     * Bumped by every clear, guarded by this object's monitor (the same lock as the file IO).
     * A write queued before a clear carries the old generation and is dropped when it runs,
     * so it cannot resurrect a log the user just cleared; a write queued after the clear
     * captures the new generation and persists normally.
     */
    private var generation = 0L

    fun record(
        context: Context,
        label: String,
        throwable: Throwable? = null,
        message: String? = null,
        timestamp: String = currentTimestamp(),
    ) {
        // Captured first, at record time: a clear landing while the entry is formatted
        // still drops this write when the executor eventually runs it.
        val capturedGeneration = currentGeneration()
        if (throwable != null) {
            Log.e(TAG, "FAILURE [$label] ${message.orEmpty()}", throwable)
        } else {
            Log.w(TAG, "FAILURE [$label] ${message.orEmpty()}")
        }
        val entry = formatEntry(
            label = label,
            throwable = throwable,
            message = message,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            release = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            timestamp = timestamp,
        )
        val appContext = context.applicationContext ?: context
        ioExecutor.execute { persistEntry(file(appContext), entry, capturedGeneration) }
    }

    fun read(context: Context): String? = readFile(file(context))

    fun clear(context: Context) = clearFile(file(context))

    internal fun currentGeneration(): Long = synchronized(this) { generation }

    @Synchronized
    internal fun clearFile(file: File) {
        generation++
        runCatching { file.delete() }
    }

    internal fun readFile(file: File): String? = synchronized(this) {
        runCatching {
            if (file.exists()) file.readText().ifBlank { null } else null
        }.getOrNull()
    }

    /**
     * Writes [entry] unless a clear happened after [capturedGeneration] was taken.
     * Returns false when the entry was dropped as stale (or could not be written).
     */
    internal fun persistEntry(file: File, entry: String, capturedGeneration: Long): Boolean = synchronized(this) {
        if (capturedGeneration != generation) {
            false
        } else {
            runCatching {
                val existing = if (file.exists()) file.readText().trim() else null
                val combined = combineEntries(entry, existing, MAX_CHARS)
                file.writeText(combined)
            }.fold(
                onSuccess = { true },
                onFailure = {
                    Log.e(TAG, "Could not persist the failure record", it)
                    false
                },
            )
        }
    }

    internal fun formatEntry(
        label: String,
        throwable: Throwable? = null,
        message: String? = null,
        manufacturer: String? = null,
        model: String? = null,
        release: String? = null,
        sdkInt: Int = 0,
        timestamp: String = currentTimestamp(),
    ): String = buildString {
        appendLine("[$timestamp] $label")
        val devInfo = listOfNotNull(manufacturer, model).joinToString(" ").ifBlank { null }
        val osInfo = when {
            release != null && sdkInt > 0 -> "Android $release (API $sdkInt)"
            release != null -> "Android $release"
            sdkInt > 0 -> "API $sdkInt"
            else -> null
        }
        val meta = listOfNotNull(devInfo?.let { "device: $it" }, osInfo).joinToString(" | ")
        if (meta.isNotBlank()) {
            appendLine(meta)
        }
        if (!message.isNullOrBlank()) {
            appendLine("message: $message")
        }
        if (throwable != null) {
            appendLine("---")
            append(throwable.stackTraceToString().trimEnd())
        }
    }.trimEnd()

    internal fun combineEntries(newEntry: String, existing: String?, maxChars: Int = MAX_CHARS): String {
        val base = if (existing.isNullOrBlank()) {
            newEntry
        } else {
            "$newEntry\n\n========================================\n\n$existing"
        }
        if (base.length <= maxChars) return base
        val takeLen = (maxChars - TRUNCATED_MARKER.length).coerceAtLeast(0)
        return "${base.take(takeLen)}$TRUNCATED_MARKER"
    }

    internal fun currentTimestamp(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)
}
