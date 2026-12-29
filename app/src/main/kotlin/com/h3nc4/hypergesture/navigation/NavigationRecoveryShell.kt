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

import android.content.pm.PackageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.InputStream
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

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
