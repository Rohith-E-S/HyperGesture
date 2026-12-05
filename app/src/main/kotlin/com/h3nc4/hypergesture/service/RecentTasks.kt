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

package com.h3nc4.hypergesture.service

import android.os.SystemClock
import android.util.Log
import com.h3nc4.hypergesture.navigation.ShellRunner
import com.h3nc4.hypergesture.navigation.ShizukuAvailability
import com.h3nc4.hypergesture.navigation.ShizukuGateway
import com.h3nc4.hypergesture.navigation.ShizukuShellRunner
import com.h3nc4.hypergesture.navigation.SystemShizukuGateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext

/**
 * The recents stack the user actually sees, newest first, read through Shizuku.
 *
 * Without a privilege only usage events are available, and those are a history rather
 * than a stack: an app dismissed from recents keeps its events, so a Previous step would
 * reopen something the user closed. Shizuku runs this as the shell user, whose identity
 * may read the system task list - the same list the recents UI draws.
 *
 * Reads happen off the gesture thread. The service asks for a refresh when a bottom-edge
 * touch begins, which is usually finished by the time the swipe fires.
 */
internal class RecentTasksSource(
    private val shell: ShellRunner = ShizukuShellRunner(),
    private val gateway: ShizukuGateway = SystemShizukuGateway,
    private val isAppSwitchEnabled: () -> Boolean = { true },
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    coroutineContext: CoroutineContext = Dispatchers.IO,
) {

    private val scope = CoroutineScope(
        SupervisorJob() + coroutineContext +
            CoroutineExceptionHandler { _, throwable ->
                android.util.Log.w("HyperGesture", "Could not read the recents stack", throwable)
            },
    )

    @Volatile
    private var packages: List<String>? = null

    @Volatile
    private var fetchedAt = 0L

    private val refreshing = AtomicBoolean()

    /** The last list, when it was fetched less than [maxAgeMs] ago; null when too old. */
    fun cached(maxAgeMs: Long): List<String>? {
        val age = clock() - fetchedAt
        return packages?.takeIf { age in 0..maxAgeMs }
    }

    /** Refreshes in the background; a call while one is still running is dropped. */
    fun refresh() {
        if (!isAppSwitchEnabled()) return
        if (!refreshing.compareAndSet(false, true)) return
        if (!scope.isActive) {
            refreshing.set(false)
            return
        }
        scope.launch {
            try {
                if (!isAppSwitchEnabled()) return@launch
                if (gateway.availability() != ShizukuAvailability.Available) return@launch
                val result = shell.exec(COMMAND, TIMEOUT_SECONDS)
                if (result.timedOut || result.exitCode != 0) return@launch
                val parsed = parseRecentTasks(result.output)
                if (parsed.isNotEmpty()) {
                    packages = parsed
                    fetchedAt = clock()
                } else if (result.output.isNotBlank()) {
                    Log.w(
                        "HyperGesture",
                        "recents: dumpsys output was non-empty but no tasks parsed " +
                            "(${result.output.length} chars); keeping previous recents " +
                            "(possible format drift)",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                android.util.Log.w("HyperGesture", "Could not read the recents stack", throwable)
            } finally {
                refreshing.set(false)
            }
        }
    }

    /** Cancels the recents scope. Call when the owner is torn down. */
    fun close() {
        scope.cancel()
    }

    private companion object {
        const val COMMAND = "dumpsys activity recents"
        const val TIMEOUT_SECONDS = 2L
    }
}

/**
 * Packages of the tasks the recents UI shows, newest first, from `dumpsys activity recents`.
 *
 * Only `type=standard` tasks are kept: home and the recents activity are not apps to
 * switch to. Tasks the launcher hides ([mHiddenTasks]) are skipped, and so are tasks the
 * system excludes or removes on its own. Each package appears once, at its newest task.
 */
internal fun parseRecentTasks(dump: String): List<String> {
    val hidden = dump.lineSequence()
        .firstOrNull { it.contains("mHiddenTasks=") }
        ?.let { line -> HIDDEN_ID.findAll(line).map { it.groupValues[1].toInt() }.toSet() }
        .orEmpty()

    val tasks = mutableListOf<ParsedTask>()
    var current: ParsedTask? = null
    for (line in dump.lineSequence()) {
        val header = HEADER.find(line)
        if (header != null) {
            current?.let(tasks::add)
            current = ParsedTask(
                id = header.groupValues[1].toInt(),
                type = header.groupValues[2],
            )
        }
        val task = current ?: continue
        COMPONENT.find(line)?.let { task.packageName = it.groupValues[1] }
        if (line.contains("isForceExcludedFromRecents=true") ||
            line.contains("autoRemoveRecents=true")
        ) {
            task.ignored = true
        }
    }
    current?.let(tasks::add)

    val seen = mutableSetOf<String>()
    return tasks.asSequence()
        .filter { it.type == "standard" && !it.ignored && it.id !in hidden }
        .mapNotNull { it.packageName }
        .filter { seen.add(it) }
        .toList()
}

private class ParsedTask(val id: Int, val type: String) {
    var packageName: String? = null
    var ignored = false
}

private val HEADER = Regex("""^\s*\* Recent #\d+: Task\{[0-9a-f]+ #(\d+) type=(\w+)""")

private val HIDDEN_ID = Regex("""#(\d+) type=""")

private val COMPONENT = Regex("""^\s*(?:mActivityComponent|realActivity)=([^/\s]+)/""")
