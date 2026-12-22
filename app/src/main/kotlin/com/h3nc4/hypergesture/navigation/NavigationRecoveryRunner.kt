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
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
// GNU General Public License for more details.
//
// You should have received a copy of the GNU General Public License
// along with this program.  If not, see <https://www.gnu.org/licenses/>.

package com.h3nc4.hypergesture.navigation

import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import com.h3nc4.hypergesture.diagnostics.DiagnosticsCollector
import com.h3nc4.hypergesture.diagnostics.FailureLog
import com.h3nc4.hypergesture.settings.GestureSettingsRepository
import com.h3nc4.hypergesture.setup.setupState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.InputStream
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** The settings recovery maintains; the repair script and the probe are generated from it. */
internal object NavigationSettingTargets {
    val all = listOf(
        SettingTarget("global", "force_fsg_nav_bar", "1"),
        SettingTarget("secure", "navigation_mode", "2"),
    )

    /** Only meaningful, and only written, on HyperOS builds. */
    private val hyperOs = listOf(
        SettingTarget("global", "use_gesture_version_three", "1"),
    )

    fun targets(includeHyperOs: Boolean): List<SettingTarget> = if (includeHyperOs) all + hyperOs else all

    fun verified(values: Map<String, String?>, includeHyperOs: Boolean = false): Boolean {
        if (!all.all { values[it.key] == it.value }) return false
        if (!includeHyperOs) return true
        // A build that does not expose the gesture flag reports null. Treat that as not
        // applicable so a ROM that ignores the write cannot trigger a shell every time.
        val flag = hyperOs.single()
        return values[flag.key]?.let { it == flag.value } ?: true
    }

    fun buttonsHidden(values: Map<String, String?>): Boolean = values["force_fsg_nav_bar"] == "1" || values["navigation_mode"] == "2"
}

internal data class SettingTarget(val namespace: String, val key: String, val value: String)

/** Reading these needs no permission and no process; that is what keeps probes free. */
internal interface SettingsReader {
    fun navigationValues(): Map<String, String?>
}

internal class ContentResolverSettingsReader(private val context: Context) : SettingsReader {
    override fun navigationValues(): Map<String, String?> = mapOf(
        "force_fsg_nav_bar" to Settings.Global.getString(context.contentResolver, "force_fsg_nav_bar"),
        "navigation_mode" to Settings.Secure.getString(context.contentResolver, "navigation_mode"),
        "use_gesture_version_three" to
            Settings.Global.getString(context.contentResolver, "use_gesture_version_three"),
    )
}

internal data class CommandResult(
    val exitCode: Int,
    val output: String,
    val timedOut: Boolean = false,
)

internal interface ShellRunner {
    suspend fun exec(command: String, timeoutSeconds: Long): CommandResult
}

internal sealed interface ShizukuAvailability {
    data object Available : ShizukuAvailability
    data object BinderDown : ShizukuAvailability
    data object PermissionDenied : ShizukuAvailability
}

internal interface ShizukuGateway {
    fun availability(): ShizukuAvailability
}

internal object SystemShizukuGateway : ShizukuGateway {
    override fun availability(): ShizukuAvailability = try {
        when {
            !Shizuku.pingBinder() -> ShizukuAvailability.BinderDown
            Shizuku.isPreV11() -> ShizukuAvailability.PermissionDenied
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ->
                ShizukuAvailability.PermissionDenied
            else -> ShizukuAvailability.Available
        }
    } catch (_: Exception) {
        ShizukuAvailability.BinderDown
    }

    /**
     * A tap can land in the moment between Shizuku starting and its binder being called, and
     * that moment is not a reason to send the user to Settings. So a binder that is still on
     * its way is waited for, bounded, and whatever is there afterwards is the answer.
     */
    suspend fun awaitBinder(timeoutMs: Long = BINDER_WAIT_MS): ShizukuAvailability {
        if (availability() != ShizukuAvailability.BinderDown) return availability()
        var listener: Shizuku.OnBinderReceivedListener? = null
        try {
            withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { continuation ->
                    val registered = Shizuku.OnBinderReceivedListener {
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                    listener = registered
                    // Sticky: a binder that came up before this registered still resumes the wait.
                    Shizuku.addBinderReceivedListenerSticky(registered)
                    continuation.invokeOnCancellation { Shizuku.removeBinderReceivedListener(registered) }
                }
            }
        } finally {
            listener?.let { Shizuku.removeBinderReceivedListener(it) }
        }
        return availability()
    }

    /**
     * The prompt is answered from Shizuku's own callback, which can arrive after the panel has
     * closed or never at all, so a timeout counts as a no rather than leaving the tap hanging.
     */
    suspend fun requestPermission(requestCode: Int, timeoutMs: Long = PERMISSION_WAIT_MS): Boolean {
        var listener: Shizuku.OnRequestPermissionResultListener? = null
        val granted = try {
            withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { continuation ->
                    val registered = Shizuku.OnRequestPermissionResultListener { code, result ->
                        if (code == requestCode && continuation.isActive) {
                            continuation.resume(result == PackageManager.PERMISSION_GRANTED)
                        }
                    }
                    listener = registered
                    // Registered before the prompt: a fast answer must not be missed.
                    Shizuku.addRequestPermissionResultListener(registered)
                    continuation.invokeOnCancellation { Shizuku.removeRequestPermissionResultListener(registered) }
                    runCatching { Shizuku.requestPermission(requestCode) }.onFailure {
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
            }
        } finally {
            listener?.let { Shizuku.removeRequestPermissionResultListener(it) }
        }
        return granted == true
    }

    private const val BINDER_WAIT_MS = 2_000L
    private const val PERMISSION_WAIT_MS = 60_000L
}

/**
 * Bounded capture for one shell stream: the first [headCapacity] chars and the last
 * [tailCapacity] chars are kept, with a marker where the middle was dropped. Shell output
 * is only ever scanned for a trailing marker line, so an unbounded stream must not be able
 * to grow memory without limit — and the tail is what keeps that marker reachable.
 */
internal class BoundedCapture(
    private val headCapacity: Int = MAX_HEAD_CHARS,
    private val tailCapacity: Int = MAX_TAIL_CHARS,
) {
    private val head = StringBuilder(headCapacity)
    private val tail = StringBuilder(tailCapacity)
    private var truncated = false

    @Synchronized
    fun append(chunk: CharArray, length: Int) {
        require(length in 0..chunk.size)
        var offset = 0
        if (head.length < headCapacity) {
            val take = minOf(length, headCapacity - head.length)
            head.append(chunk, 0, take)
            offset = take
        }
        if (offset < length) {
            truncated = true
            tail.append(chunk, offset, length - offset)
            val excess = tail.length - tailCapacity
            if (excess > 0) tail.delete(0, excess)
        }
    }

    fun append(text: String) = append(text.toCharArray(), text.length)

    @Synchronized
    fun snapshot(): String = if (!truncated) {
        head.toString()
    } else {
        head.toString() + TRUNCATION_MARKER + tail.toString()
    }

    private companion object {
        const val MAX_HEAD_CHARS = 16_384
        const val MAX_TAIL_CHARS = 16_384
        const val TRUNCATION_MARKER = "\n[output truncated]\n"
    }
}

/**
 * Shizuku runs the script as the shell user. Both pipes are drained on background threads
 * before waiting, so a chatty command cannot fill the pipe buffer and deadlock the wait.
 * [runInterruptible] makes cancellation interrupt the wait; an interruption destroys the
 * child and propagates, so a cancelled caller never sees a fabricated result.
 */
internal class ShizukuShellRunner : ShellRunner {

    override suspend fun exec(command: String, timeoutSeconds: Long): CommandResult = runInterruptible(Dispatchers.IO) {
        try {
            run(command, timeoutSeconds)
        } catch (interrupted: InterruptedException) {
            throw interrupted
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (throwable: Throwable) {
            CommandResult(exitCode = -1, output = throwable.message ?: throwable.javaClass.name)
        }
    }

    private fun run(command: String, timeoutSeconds: Long): CommandResult {
        val process = try {
            newProcessMethod().invoke(null, arrayOf("sh", "-c", command), null, null) as Process
        } catch (t: Throwable) {
            return CommandResult(exitCode = -1, output = t.message ?: t.javaClass.simpleName)
        }
        return runProcess(process, timeoutSeconds)
    }

    internal fun runProcess(process: Process, timeoutSeconds: Long): CommandResult {
        val stdout = BoundedCapture()
        val stderr = BoundedCapture()
        val drainOut = drain(process.inputStream, stdout)
        val drainErr = drain(process.errorStream, stderr)
        // The pipes reach EOF when the shell exits, which can land moments before shizuku_server
        // finishes reaping the child; poll exitValue() briefly up to the deadline instead of
        // calling waitFor()/isAlive() or failing on a single premature IllegalArgumentException.
        val deadlineNanos = System.nanoTime() +
            TimeUnit.SECONDS.toNanos(timeoutSeconds) +
            TimeUnit.MILLISECONDS.toNanos(DRAIN_JOIN_MS)
        val exit = try {
            awaitDrains(drainOut, drainErr, deadlineNanos)
            if (drainOut.isAlive || drainErr.isAlive) {
                runCatching { process.destroyForcibly() }
                return CommandResult(
                    exitCode = -1,
                    output = "Timed out after ${timeoutSeconds}s",
                    timedOut = true,
                )
            }
            awaitExitValue(process, deadlineNanos)
        } catch (interrupted: InterruptedException) {
            runCatching { process.destroyForcibly() }
            Thread.currentThread().interrupt()
            throw interrupted
        }
        if (exit.isFailure) {
            runCatching { process.destroyForcibly() }
        }
        val exitCode = exit.getOrDefault(-1)
        val exited = exit.isSuccess
        return CommandResult(
            exitCode = exitCode,
            output = (stdout.snapshot() + stderr.snapshot()).trim(),
            timedOut = !exited,
        )
    }

    private fun awaitExitValue(process: Process, deadlineNanos: Long): Result<Int> {
        while (true) {
            val exit = runCatching { process.exitValue() }
            if (exit.isSuccess) return exit
            val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime())
            if (remainingMs <= 0) return exit
            Thread.sleep(minOf(EXIT_POLL_MS, remainingMs))
        }
    }

    /** Waits for both drains, but never past [deadlineNanos] however they interleave. */
    private fun awaitDrains(first: Thread, second: Thread, deadlineNanos: Long) {
        while (first.isAlive || second.isAlive) {
            val remainingNanos = deadlineNanos - System.nanoTime()
            if (remainingNanos <= 0) return
            val target = if (first.isAlive) first else second
            target.join(remainingNanos / 1_000_000, (remainingNanos % 1_000_000).toInt())
        }
    }

    private fun drain(stream: InputStream, capture: BoundedCapture) = Thread({
        runCatching {
            stream.bufferedReader().use { reader ->
                val chunk = CharArray(DRAIN_CHUNK_CHARS)
                while (true) {
                    val read = reader.read(chunk)
                    if (read < 0) break
                    capture.append(chunk, read)
                }
            }
        }
    }, "shizuku-shell-drain").apply {
        isDaemon = true
        start()
    }

    private companion object {
        const val DRAIN_JOIN_MS = 1_000L
        const val DRAIN_CHUNK_CHARS = 1_024
        const val EXIT_POLL_MS = 15L

        @Volatile
        private var method: Method? = null

        fun newProcessMethod(): Method = method ?: synchronized(this) {
            method ?: Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            ).apply { isAccessible = true }.also { method = it }
        }
    }
}

/** Builds the repair script from [NavigationSettingTargets], so the two cannot drift. */
internal object NavigationRecoveryScript {

    private val PACKAGE_NAME = Regex("[A-Za-z0-9_.]+")

    /**
     * @param guard reads the settings first and repairs only on a mismatch; forced runs
     * write unconditionally.
     * @param includeExemptions grants the app-ops and battery exemptions; only forced runs
     * need them, and granting them on every probe would defeat the point of the probe.
     *
     * Shizuku's shell runs as user 0, which is the user these settings target, so the
     * commands need no explicit `--user` flag.
     */
    fun build(packageName: String, includeExemptions: Boolean, hyperOs: Boolean, guard: Boolean): String {
        require(PACKAGE_NAME.matches(packageName)) { "Unexpected package name: $packageName" }

        val targets = NavigationSettingTargets.targets(includeHyperOs = hyperOs)
        val repairs = buildList {
            addAll(targets.map { "settings put ${it.namespace} ${it.key} ${it.value}" })
            if (hyperOs) {
                // The overlay rides along with any target mismatch; it cannot be probed
                // without a shell, but it is re-enabled together with the gesture flag.
                add(
                    """
                    if cmd overlay list 2>/dev/null | grep -q '\[x\] com.android.internal.systemui.navbar.threebutton'; then
                      cmd overlay disable com.android.internal.systemui.navbar.threebutton 2>/dev/null || true
                    fi
                    """.trimIndent(),
                )
            }
        }
        val body = if (guard) {
            val mismatch = targets.joinToString(" || ") {
                "[ \"\$(settings get ${it.namespace} ${it.key})\" != \"${it.value}\" ]"
            }
            buildString {
                appendLine("if $mismatch; then")
                repairs.forEach { appendLine(it.prependIndent("  ")) }
                appendLine("fi")
            }
        } else {
            repairs.joinToString("\n")
        }
        val exemptions = if (includeExemptions) {
            buildString {
                appendLine("exemption_failed=0")
                listOf(
                    "appops set $packageName 10008 allow 2>/dev/null",
                    "appops set $packageName 10021 allow 2>/dev/null",
                    "appops set $packageName android:get_usage_stats allow 2>/dev/null",
                    "dumpsys deviceidle whitelist +$packageName 2>/dev/null",
                    "am set-standby-bucket $packageName active 2>/dev/null",
                ).forEach { appendLine("$it || exemption_failed=1") }
                // Shizuku keeps itself alive with the same grants, but nothing about them is
                // tracked: a ROM that refuses one must not hold the app's own grants back.
                ShizukuKeepAlive.commands().forEach { appendLine("$it || true") }
                // The grants can fail silently, so success needs a positive marker rather
                // than relying on the exit code alone.
                appendLine("echo \"$EXEMPTIONS_MARKER$((1 - exemption_failed))\"")
                appendLine("exit \$exemption_failed")
            }
        } else {
            ""
        }
        return listOf(body, exemptions).filter { it.isNotBlank() }.joinToString("\n")
    }

    /** True only when the script ran to the end and every grant reported success. */
    fun grantsSucceeded(output: String): Boolean = output.lineSequence().any { it.trim() == "${EXEMPTIONS_MARKER}1" }

    fun buildRestoreButtons(hyperOs: Boolean): String = buildList {
        add("settings put global force_fsg_nav_bar 0")
        add("settings put secure navigation_mode 0")
        if (hyperOs) {
            add(
                """
                if cmd overlay list 2>/dev/null | grep -q '\[ \] com.android.internal.systemui.navbar.threebutton'; then
                  cmd overlay enable com.android.internal.systemui.navbar.threebutton 2>/dev/null || true
                fi
                if cmd overlay list 2>/dev/null | grep -q '\[x\] com.android.internal.systemui.navbar.gestural'; then
                  cmd overlay disable com.android.internal.systemui.navbar.gestural 2>/dev/null || true
                fi
                """.trimIndent(),
            )
        }
    }.joinToString("\n")

    /** Undoes the device-wide half of [ShizukuKeepAlive.commands]; see its restoreCommands. */
    fun buildRestoreShizukuKeepAlive(): String = ShizukuKeepAlive.restoreCommands().joinToString("\n")

    /**
     * @param onFailure appended to the writes that matter for setup, so the generated script
     * can count them; the runner's best-effort restores pass nothing.
     */
    fun buildRestoreAccessibilityService(packageName: String, onFailure: String = ""): String {
        require(PACKAGE_NAME.matches(packageName)) { "Unexpected package name: $packageName" }
        val target = accessibilityService(packageName)
        return """
            curr="$(settings get secure enabled_accessibility_services 2>/dev/null)"
            case ":${'$'}curr:" in
              *":$target:"*|*":$packageName/.service.HyperGestureAccessibilityService:"*)
                new_curr="${'$'}curr"
                ;;
              *)
                if [ -z "${'$'}curr" ] || [ "${'$'}curr" = "null" ]; then
                  new_curr="$target"
                else
                  new_curr="${'$'}curr:$target"
                fi
                ;;
            esac
            settings put secure accessibility_enabled 0
            (sleep 0.2 2>/dev/null || sleep 1)
            settings put secure enabled_accessibility_services "${'$'}new_curr"$onFailure
            settings put secure accessibility_enabled 1$onFailure
        """.trimIndent()
    }

    fun buildDisableAccessibilityService(packageName: String): String {
        require(PACKAGE_NAME.matches(packageName)) { "Unexpected package name: $packageName" }
        return buildList {
            add(READ_SERVICES)
            addAll(stripOwnServiceLines(packageName))
            add("settings put secure enabled_accessibility_services \"${'$'}without_self\"")
            add("if [ -z \"${'$'}without_self\" ]; then")
            add("  settings put secure accessibility_enabled 0")
            add("fi")
        }.joinToString("\n")
    }

    /**
     * Every grant the setup checklist needs from Shizuku, in the one order that works.
     *
     * @param restrictedSettingsApply writes `ACCESS_RESTRICTED_SETTINGS` before enabling the
     * service (Android 13+ greys out the Accessibility switch until allowed).
     * @param includeBattery grants the doze and standby exemptions too. HyperOS handles
     * battery by hand, and off HyperOS a grant that already reads back needs no second one,
     * so the caller says when it is wanted.
     * @param includeAccessibility rewrites HyperGesture's entry in the enabled services. Left
     * out when the service is already live: the rewrite drops the entry for the moment
     * between the strip and the re-add, and can end with nothing bound at all.
     */
    fun buildSetupPermissions(
        packageName: String,
        restrictedSettingsApply: Boolean,
        includeBattery: Boolean,
        includeAccessibility: Boolean = true,
    ): String {
        require(PACKAGE_NAME.matches(packageName)) { "Unexpected package name: $packageName" }
        val full = accessibilityService(packageName)
        val short = accessibilityService(packageName, short = true)
        return buildList {
            add("setup_failed=0")
            if (restrictedSettingsApply) {
                // `cmd appops` only exists on newer builds, hence the plain `appops`
                // fallback; either one lifts the greyed-out switch. Non-fatal here so a
                // ROM that blocks shell appops does not abort when the switch is already allowed;
                // callers verify the live service binding afterwards.
                add(
                    "(cmd appops set $packageName ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null || " +
                        "appops set $packageName ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null) || true",
                )
                add("appops write-settings 2>/dev/null || true")
            }
            if (includeAccessibility) {
                // Android caches an AppOps rejection in enabled_accessibility_services until the
                // list itself changes (e2e/device.sh), so an entry that is already there is taken
                // out and given a moment for AccessibilityManagerService to observe the removal
                // before it goes back in.
                add(READ_SERVICES)
                add("case \":${'$'}curr:\" in")
                add("  *\":$full:\"*|*\":$short:\"*)")
                addAll(stripOwnServiceLines(packageName).map { it.prependIndent("    ") })
                add("    settings put secure enabled_accessibility_services \"${'$'}without_self\" || setup_failed=1")
                add("    (sleep 0.5 2>/dev/null || sleep 1)")
                add("    ;;")
                add("esac")
                // The re-add re-reads the list, so it appends to whatever the strip just left.
                addAll(buildRestoreAccessibilityService(packageName, onFailure = " || setup_failed=1").lines())
            }
            if (includeBattery) {
                add("dumpsys deviceidle whitelist +$packageName 2>/dev/null || setup_failed=1")
                add("appops set $packageName RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true")
                add("appops set $packageName RUN_IN_BACKGROUND allow 2>/dev/null || true")
                add("am set-standby-bucket $packageName active 2>/dev/null || true")
            }
            // The grants can fail silently, so success needs a positive marker rather than
            // relying on the exit code alone.
            add("echo \"$SETUP_GRANTS_MARKER${'$'}((1 - setup_failed))\"")
            add("exit ${'$'}setup_failed")
        }.joinToString("\n")
    }

    /** True only when the script ran to the end and every setup grant reported success. */
    fun setupGrantsSucceeded(output: String): Boolean = output.lineSequence().any { it.trim() == "${SETUP_GRANTS_MARKER}1" }

    private fun accessibilityService(packageName: String, short: Boolean = false): String = if (short) {
        "$packageName/.service.HyperGestureAccessibilityService"
    } else {
        "$packageName/$packageName.service.HyperGestureAccessibilityService"
    }

    /** Drops HyperGesture's own entry from `curr`, keeping every other enabled service. */
    private fun stripOwnServiceLines(packageName: String): List<String> {
        val full = accessibilityService(packageName)
        val short = accessibilityService(packageName, short = true)
        return listOf(
            "without_self=\"\"",
            "IFS=':'",
            "for entry in ${'$'}curr; do",
            "  case \"${'$'}entry\" in",
            "    \"\"|\"null\"|\"$full\"|\"$short\") ;;",
            "    *)",
            "      if [ -z \"${'$'}without_self\" ]; then",
            "        without_self=\"${'$'}entry\"",
            "      else",
            "        without_self=\"${'$'}without_self:${'$'}entry\"",
            "      fi",
            "      ;;",
            "  esac",
            "done",
            "unset IFS",
        )
    }

    private const val READ_SERVICES = "curr=\"\$(settings get secure enabled_accessibility_services 2>/dev/null)\""

    private const val EXEMPTIONS_MARKER = "EXEMPTIONS="
    private const val SETUP_GRANTS_MARKER = "SETUP_GRANTS="
}

internal class NavigationRecoveryRunner(
    private val store: RecoveryStore,
    private val settings: SettingsReader,
    private val shell: ShellRunner,
    private val gateway: ShizukuGateway,
    private val isHyperOs: () -> Boolean,
    /** Accessibility running, Autostart confirmed and Battery done, read when a repair is needed. */
    private val setupComplete: suspend () -> Boolean,
    private val serviceEverEnabled: suspend () -> Boolean = { false },
    private val isAccessibilityRunning: () -> Boolean = { false },
    /** The app's own switch. While it is off the buttons are wanted, not hidden. */
    private val gesturesEnabled: suspend () -> Boolean = { true },
    private val packageName: String,
    private val now: () -> Long,
    private val scope: CoroutineScope,
) {
    private val repairMutex = Mutex()
    private val launchLock = Any()
    private val pendingLaunches = mutableListOf<PendingLaunch>()
    private var leaderRunning = false

    private class PendingLaunch(
        val trigger: RecoveryTrigger,
        val force: Boolean,
        val completion: CompletableDeferred<Unit> = CompletableDeferred(),
    )

    /**
     * The returned job completes only when the pass representing this launch has run: a
     * delayed launch waits out its delay first, then folds into the leader's pending batch
     * like any other, so [NavigationRecoveryReceiver]'s goAsync hold is preserved.
     */
    fun launch(trigger: RecoveryTrigger, force: Boolean = false, delayMs: Long = 0): Job = scope.launch {
        if (delayMs > 0) delay(delayMs)
        val request = PendingLaunch(trigger, force)
        enqueueLaunch(request)
        request.completion.await()
    }

    private fun enqueueLaunch(request: PendingLaunch) {
        val startLeader = synchronized(launchLock) {
            pendingLaunches += request
            if (leaderRunning) {
                false
            } else {
                leaderRunning = true
                true
            }
        }
        if (startLeader) scope.launch { runLaunchLoop() }
    }

    /**
     * One leader drains [pendingLaunches] in batches, so a storm of triggers folds into
     * passes instead of queueing a repair per trigger. Requests that land mid-pass form the
     * next batch, which probes first and so spawns no shell when the pass before it already
     * repaired the values. A batch runs forced when any of its launches asked for it, and
     * records under the first launch's trigger.
     */
    private suspend fun runLaunchLoop() {
        while (true) {
            val batch = synchronized(launchLock) {
                if (pendingLaunches.isEmpty()) {
                    leaderRunning = false
                    return
                }
                pendingLaunches.toList().also { pendingLaunches.clear() }
            }
            try {
                run(batch.first().trigger, batch.any { it.force })
                batch.forEach { it.completion.complete(Unit) }
            } catch (cancelled: CancellationException) {
                val stranded = synchronized(launchLock) {
                    leaderRunning = false
                    pendingLaunches.toList().also { pendingLaunches.clear() }
                }
                (batch + stranded).forEach { it.completion.completeExceptionally(cancelled) }
                throw cancelled
            } catch (throwable: Throwable) {
                batch.forEach { it.completion.completeExceptionally(throwable) }
            }
        }
    }

    /** Probes first, so a steady state spawns no process at all. */
    suspend fun run(trigger: RecoveryTrigger, force: Boolean = false): RecoveryStatus? {
        if (!store.isEnabled()) return null

        // The app's switch is off, so the buttons are the only navigation there is: they are
        // put back here, and the repair that would take them away again never runs.
        if (!gesturesEnabled()) return finishWithButtons(trigger)

        // The exemption grants cannot be read back, so until a forced run reports success
        // every trigger retries that path; otherwise enabling while Shizuku was down would
        // leave the app without its app-ops/doze/standby exemptions forever.
        val forceRun = force || !store.exemptionsGranted()
        val hyperOs = isHyperOs()

        val availability = gateway.availability()
        // The repair writes gestural navigation and disables the three-button overlay, which
        // takes away the only navigation a user has when accessibility is not actually live.
        // HyperOS can revoke it across a reboot or battery saver, so the stored setup is not enough either.
        ensureSetup(availability, hyperOs)?.let { return finishLocked(it, trigger) }
        if (!forceRun && valuesAreCorrect(hyperOs)) {
            return finishLocked(availability.status(), trigger)
        }
        if (availability != ShizukuAvailability.Available) {
            return finishLocked(availability.status(), trigger)
        }

        return repairMutex.withLock {
            // A run that queued behind another may already have repaired the values, and the
            // user may have turned gestures off while it waited: never hide the bar then.
            if (!store.isEnabled()) return@withLock null
            if (!gesturesEnabled()) return@withLock finishWithButtonsLocked(trigger)
            ensureSetupLocked(hyperOs)?.let { return@withLock finish(it, trigger) }
            if (!forceRun && valuesAreCorrect(hyperOs)) {
                return@withLock finish(RecoveryStatus.VERIFIED, trigger)
            }
            finish(repair(forceRun, hyperOs), trigger)
        }
    }

    /** Takes [repairMutex]; Shizuku unavailable means only the missing step to report. */
    private suspend fun ensureSetup(
        availability: ShizukuAvailability,
        hyperOs: Boolean,
    ): RecoveryStatus? {
        if (setupComplete()) return null
        if (availability != ShizukuAvailability.Available) return RecoveryStatus.SETUP_INCOMPLETE
        return repairMutex.withLock { ensureSetupLocked(hyperOs) }
    }

    /** Caller holds [repairMutex] (it is not reentrant) — the only place the repair runs. */
    private suspend fun ensureSetupLocked(hyperOs: Boolean): RecoveryStatus? {
        if (setupComplete()) return null
        // Never toggle accessibility_enabled 0 -> 1 when the service is already live: missing
        // Battery/Autostart confirmations leave setupComplete false, and rewriting a live
        // service can unbind it right after it connected.
        if (serviceEverEnabled() && !isAccessibilityRunning()) {
            restoreAccessibilityService()
        }
        if (!setupComplete() && buttonsHidden()) {
            executeRestoreButtons(hyperOs)
        }
        return if (setupComplete()) null else RecoveryStatus.SETUP_INCOMPLETE
    }

    /** The switch turned gestures off, so a bar a repair hid has to come back. */
    private suspend fun finishWithButtons(trigger: RecoveryTrigger): RecoveryStatus = repairMutex.withLock { finishWithButtonsLocked(trigger) }

    /** Caller holds [repairMutex]. */
    private suspend fun finishWithButtonsLocked(trigger: RecoveryTrigger): RecoveryStatus {
        val restored = restoreButtonsLocked()
        // A restore that left the bar hidden is a failure, not a quiet gestures-off.
        return finish(
            if (restored) RecoveryStatus.GESTURES_OFF else RecoveryStatus.COMMAND_FAILED,
            trigger,
        )
    }

    /**
     * The one the switch calls directly, because a user who turned recovery off keeps a
     * hidden bar with no repair left to ask for it.
     *
     * True when the buttons are usable: they were never hidden, or this restored them.
     */
    suspend fun restoreButtons(): Boolean = repairMutex.withLock { restoreButtonsLocked() }

    /**
     * One-shot hide of the 3-button bar via Shizuku without requiring periodic recovery to be
     * turned on. Respects the same [gesturesEnabled] and [setupComplete] safety guards so a
     * user cannot be stranded without navigation, and probes first to skip redundant shells.
     */
    suspend fun hideButtons(): RecoveryStatus = repairMutex.withLock {
        val hyperOs = isHyperOs()
        if (!gesturesEnabled()) return@withLock RecoveryStatus.GESTURES_OFF
        if (!setupComplete()) return@withLock RecoveryStatus.SETUP_INCOMPLETE
        val availability = gateway.availability()
        if (availability != ShizukuAvailability.Available) return@withLock availability.status()
        if (valuesAreCorrect(hyperOs)) return@withLock RecoveryStatus.VERIFIED
        repair(force = false, hyperOs = hyperOs)
    }

    /**
     * Puts the phantom-process monitor and the ceiling behind it back to their platform
     * defaults, undoing the device-wide half of the keep-alive a forced repair applied.
     * Best effort, like [restoreButtons]: false when Shizuku cannot run it. Serialized on
     * [repairMutex], so a repair already in flight finishes (and re-applies) first, and a
     * queued run re-checks [RecoveryStore.isEnabled] before it could re-apply afterwards.
     */
    suspend fun restoreShizukuKeepAlive(): Boolean = repairMutex.withLock {
        if (gateway.availability() != ShizukuAvailability.Available) return@withLock false
        val script = NavigationRecoveryScript.buildRestoreShizukuKeepAlive()
        runCatching {
            val result = shell.exec(script, SHELL_TIMEOUT_SECONDS)
            !result.timedOut && result.exitCode == 0
        }.getOrElse { if (it is CancellationException) throw it else false }
    }

    /** Removes HyperGesture from enabled_accessibility_services through Shizuku. */
    suspend fun disableAccessibilityService(): Boolean = repairMutex.withLock {
        if (gateway.availability() != ShizukuAvailability.Available) return@withLock false
        val script = NavigationRecoveryScript.buildDisableAccessibilityService(packageName)
        runCatching { shell.exec(script, SHELL_TIMEOUT_SECONDS).exitCode == 0 }
            .getOrElse { if (it is CancellationException) throw it else false }
    }

    /**
     * The whole setup checklist's grants in one shell, in the order they need: restricted
     * settings, then the accessibility service when it is not live yet, then the battery
     * exemptions. Each part is left out when it reads done already.
     *
     * True only when the script ran to the end and every grant reported success.
     */
    suspend fun grantSetupPermissions(
        restrictedSettingsApply: Boolean,
        includeBattery: Boolean,
        includeAccessibility: Boolean = true,
    ): Boolean = repairMutex.withLock {
        if (gateway.availability() != ShizukuAvailability.Available) return@withLock false
        val script = NavigationRecoveryScript.buildSetupPermissions(
            packageName = packageName,
            restrictedSettingsApply = restrictedSettingsApply,
            includeBattery = includeBattery,
            includeAccessibility = includeAccessibility,
        )
        val result = try {
            shell.exec(script, SHELL_TIMEOUT_SECONDS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@withLock false
        }
        !result.timedOut &&
            result.exitCode == 0 &&
            NavigationRecoveryScript.setupGrantsSucceeded(result.output)
    }

    /** Caller holds [repairMutex]. False only when the bar stays hidden with no way to write it. */
    private suspend fun restoreButtonsLocked(): Boolean {
        if (!buttonsHidden()) return true
        if (gateway.availability() != ShizukuAvailability.Available) return false
        executeRestoreButtons(isHyperOs())
        return !buttonsHidden()
    }

    private suspend fun repair(force: Boolean, hyperOs: Boolean): RecoveryStatus {
        val script = NavigationRecoveryScript.build(
            packageName = packageName,
            includeExemptions = force,
            hyperOs = hyperOs,
            guard = !force,
        )
        val result = try {
            shell.exec(script, SHELL_TIMEOUT_SECONDS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return if (valuesAreCorrect(hyperOs)) {
                RecoveryStatus.VERIFIED
            } else {
                gateway.availability().failureStatus()
            }
        }
        if (force && !result.timedOut && NavigationRecoveryScript.grantsSucceeded(result.output)) {
            store.markExemptionsGranted(true)
        }
        // The settings provider is the truth, even when the shell timed out or exited non-zero.
        return when {
            valuesAreCorrect(hyperOs) -> RecoveryStatus.VERIFIED
            result.timedOut || result.exitCode != 0 -> RecoveryStatus.COMMAND_FAILED
            else -> RecoveryStatus.NOT_VERIFIED
        }
    }

    private fun valuesAreCorrect(hyperOs: Boolean): Boolean = NavigationSettingTargets.verified(
        runCatching { settings.navigationValues() }.getOrDefault(emptyMap()),
        includeHyperOs = hyperOs,
    )

    private suspend fun executeRestoreButtons(hyperOs: Boolean) {
        val script = NavigationRecoveryScript.buildRestoreButtons(hyperOs)
        try {
            shell.exec(script, SHELL_TIMEOUT_SECONDS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Best effort restoration
        }
    }

    private suspend fun restoreAccessibilityService() {
        val script = NavigationRecoveryScript.buildRestoreAccessibilityService(packageName)
        try {
            shell.exec(script, SHELL_TIMEOUT_SECONDS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Best effort restoration
        }
    }

    private fun buttonsHidden(): Boolean = NavigationSettingTargets.buttonsHidden(
        runCatching { settings.navigationValues() }.getOrDefault(emptyMap()),
    )

    /**
     * Records a probe outcome under [repairMutex] like every other outcome, so concurrent
     * triggers cannot overwrite each other's status out of order.
     */
    private suspend fun finishLocked(status: RecoveryStatus, trigger: RecoveryTrigger): RecoveryStatus = repairMutex.withLock { finish(status, trigger) }

    private suspend fun finish(status: RecoveryStatus, trigger: RecoveryTrigger): RecoveryStatus {
        store.record(status, trigger, now())
        return status
    }

    private fun ShizukuAvailability.status(): RecoveryStatus = when (this) {
        ShizukuAvailability.Available -> RecoveryStatus.VERIFIED
        ShizukuAvailability.BinderDown -> RecoveryStatus.SHIZUKU_UNAVAILABLE
        ShizukuAvailability.PermissionDenied -> RecoveryStatus.PERMISSION_DENIED
    }

    private fun ShizukuAvailability.failureStatus(): RecoveryStatus = if (this == ShizukuAvailability.Available) RecoveryStatus.COMMAND_FAILED else status()

    private companion object {
        const val SHELL_TIMEOUT_SECONDS = 8L
    }
}

/** One runner per process: the worker and the service share it, and it outlives unbind. */
internal object NavigationRecoveryRuntime {

    @Volatile
    private var runner: NavigationRecoveryRunner? = null

    fun runner(context: Context): NavigationRecoveryRunner = runner ?: synchronized(this) {
        runner ?: create(context.applicationContext).also { runner = it }
    }

    private fun create(context: Context): NavigationRecoveryRunner {
        val failures = CoroutineExceptionHandler { _, throwable ->
            FailureLog.record(context, "navigation recovery", throwable = throwable)
        }
        val gestureSettings = GestureSettingsRepository(context)
        return NavigationRecoveryRunner(
            store = NavigationRecoveryRepository(context),
            settings = ContentResolverSettingsReader(context),
            shell = ShizukuShellRunner(),
            gateway = SystemShizukuGateway,
            isHyperOs = { NavigationModeReader.isHyperOsDevice() },
            setupComplete = { safetySetupDone(context) },
            serviceEverEnabled = {
                runCatching { context.setupState.record.first().serviceEverEnabled }.getOrDefault(false)
            },
            isAccessibilityRunning = { DiagnosticsCollector.isAccessibilityServiceRunning() },
            gesturesEnabled = { gestureSettings.read().enabled },
            packageName = context.packageName,
            now = System::currentTimeMillis,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + failures),
        )
    }

    /**
     * Read at repair time rather than when recovery is enabled: HyperOS can revoke
     * accessibility across a reboot, and the navigation buttons must stay whenever
     * gestures cannot actually run. The battery and autostart steps are the user's
     * confirmations from the setup checklist.
     */
    private suspend fun safetySetupDone(context: Context): Boolean {
        // An unreadable store reads as "not set up", which keeps the buttons rather than
        // letting a corrupt file make the repair hide them.
        val record = runCatching { context.setupState.record.first() }.getOrNull() ?: return false
        // The checklist's "done" is the live service, not merely the Accessibility toggle.
        val accessibilityDone = DiagnosticsCollector.isAccessibilityServiceRunning()
        // A yes is trusted; HyperOS keeps its own Power setting, so a no proves nothing there.
        val batteryUnrestricted = context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
        val batteryDone = batteryUnrestricted || record.batteryConfirmed
        val autostartDone = !NavigationModeReader.isHyperOsDevice() || record.autostartConfirmed
        return accessibilityDone && batteryDone && autostartDone
    }
}

/**
 * The single implementation behind every master gestures toggle: persists the new state,
 * triggers the recovery runner to hide buttons if turning on, or restores them if turning off.
 */
internal suspend fun applyGesturesEnabled(context: Context, enabled: Boolean) {
    persistGesturesEnabled(context, enabled)
    val runner = NavigationRecoveryRuntime.runner(context)
    if (enabled) {
        runner.launch(RecoveryTrigger.MANUAL)
    } else {
        // Without Shizuku this reports failure only by leaving the bar hidden, which
        // the status card then says out loud.
        withContext(Dispatchers.IO) { runner.restoreButtons() }
    }
}

/**
 * Only the stored state, with no repair behind it: a tile that enables through Shizuku has to
 * write the switch's answer first and grant second, so the repair cannot hold the lock the
 * grant's own restore needs. The repair is launched separately once the service is live.
 */
internal suspend fun persistGesturesEnabled(context: Context, enabled: Boolean) {
    GestureSettingsRepository(context).update { it.copy(enabled = enabled) }
}
