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

package com.h3nc4.hypergesture.update

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

private const val TAG = "HyperGesture"
private const val TIMEOUT_MS = 15_000
private const val MAX_REDIRECTS = 5
private const val BUFFER_BYTES = 64 * 1024

/** A release answer is a few kilobytes; anything past this is not one. */
private const val MAX_RELEASE_BYTES = 2 * 1024 * 1024

/**
 * The APK is tens of MB, so 256 MiB leaves generous headroom for growth while bounding what a
 * bad or hostile asset response can write to storage. A download also gets a total deadline,
 * since the per-read timeout alone lets a slow drip run forever.
 */
internal const val MAX_APK_BYTES: Long = 256L * 1024 * 1024
internal const val MAX_APK_DOWNLOAD_MS: Long = 10L * 60 * 1000

internal const val LATEST_RELEASE_URL =
    "https://api.github.com/repos/Rohith-E-S/HyperGesture/releases/latest"

internal fun userAgent(versionName: String?) = "HyperGesture/${versionName ?: "unknown"}"

internal fun Throwable.reason(): String = message ?: javaClass.name

internal interface HttpResponse : Closeable {
    val code: Int
    val contentLength: Long
    fun header(name: String): String?
    fun body(): InputStream
}

/** One request and no redirects, which [followRedirects] takes so it can check every hop. */
internal fun interface HttpTransport {
    fun open(url: String, accept: String): HttpResponse
}

internal class UrlConnectionTransport(private val userAgent: String) : HttpTransport {

    override fun open(url: String, accept: String): HttpResponse {
        val connection = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", accept)
        }
        return object : HttpResponse {
            override val code = connection.responseCode
            override val contentLength get() = connection.contentLengthLong
            override fun header(name: String): String? = connection.getHeaderField(name)
            override fun body(): InputStream = connection.inputStream
            override fun close() = connection.disconnect()
        }
    }
}

internal class BlockedHostException(val host: String) : IOException("blocked host $host")

internal fun followRedirects(transport: HttpTransport, url: String, accept: String): HttpResponse {
    var target = url
    repeat(MAX_REDIRECTS + 1) {
        if (!AllowedHosts.isAllowed(target)) throw BlockedHostException(AllowedHosts.hostOf(target))
        val response = transport.open(target, accept)
        if (response.code !in 300..399) return response
        val location = response.header("Location")
        response.close()
        target = resolve(target, location ?: throw IOException("redirect without a location"))
    }
    throw IOException("too many redirects")
}

private fun resolve(base: String, location: String): String = try {
    URI(base).resolve(location).toString()
} catch (e: IllegalArgumentException) {
    throw IOException("bad redirect location", e)
}

internal class GitHubReleaseSource(private val transport: HttpTransport) : ReleaseSource {

    override suspend fun latest(): FetchResult = withContext(Dispatchers.IO) {
        try {
            followRedirects(transport, LATEST_RELEASE_URL, "application/vnd.github+json").use {
                FetchResult.of(
                    code = it.code,
                    remaining = it.header("x-ratelimit-remaining"),
                    reset = it.header("x-ratelimit-reset"),
                ) { it.body().use { body -> body.readCapped() } }
            }
        } catch (e: IOException) {
            Log.i(TAG, "update check failed: ${e.javaClass.simpleName}")
            FetchResult.NoNetwork(e.reason())
        }
    }
}

/** Reads at most [MAX_RELEASE_BYTES], so a huge answer cannot exhaust memory. */
private fun InputStream.readCapped(): String {
    val buffer = ByteArray(BUFFER_BYTES)
    val out = ByteArrayOutputStream()
    var total = 0
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        total += read
        if (total > MAX_RELEASE_BYTES) throw IOException("release response too large")
        out.write(buffer, 0, read)
    }
    return out.toByteArray().decodeToString()
}

/** Reports a change of whole percent, or null throughout when the size is unknown. */
internal class ProgressMeter(private val total: Long) {
    private var written = 0L
    private var started = false

    var percent: Int? = null
        private set

    /** Whether [percent] moved, so progress goes out once per step rather than per buffer. */
    fun add(bytes: Int): Boolean {
        written += bytes
        val next = if (total > 0) (written * 100 / total).toInt().coerceAtMost(100) else null
        val moved = !started || next != percent
        started = true
        percent = next
        return moved
    }
}

/** Downloads into app-private storage that no other app can read or replace. */
internal class HttpApkDownloader(
    private val directory: File,
    private val transport: HttpTransport,
    private val progressContext: CoroutineContext,
    private val maxBytes: Long = MAX_APK_BYTES,
    private val downloadTimeoutMs: Long = MAX_APK_DOWNLOAD_MS,
    private val nanoClock: () -> Long = System::nanoTime,
) : ApkDownloader {

    override suspend fun download(asset: ReleaseAsset, onProgress: (Int?) -> Unit): DownloadResult = withContext(Dispatchers.IO) {
        val file = File(directory, ReleaseParser.APK_NAME)
        val result = try {
            Files.createDirectories(directory.toPath())
            Files.list(directory.toPath()).use { stale -> stale.forEach(::discard) }
            fetch(asset, file, onProgress)
        } catch (e: BlockedHostException) {
            DownloadResult.BlockedHost(e.host)
        } catch (e: IOException) {
            DownloadResult.Failed(e.reason())
        }
        if (result !is DownloadResult.Ok) discard(file.toPath())
        result
    }

    private suspend fun fetch(asset: ReleaseAsset, file: File, onProgress: (Int?) -> Unit): DownloadResult {
        // Fail fast on a declared size over the cap, before the request is even made.
        if (asset.size > maxBytes) {
            return DownloadResult.Failed("apk too large: declared ${asset.size} bytes exceeds $maxBytes")
        }
        return followRedirects(transport, asset.downloadUrl, "application/octet-stream").use { response ->
            if (response.code != 200) return@use DownloadResult.Failed("HTTP ${response.code}")
            if (response.contentLength > maxBytes) {
                return@use DownloadResult.Failed("apk too large: declared ${response.contentLength} bytes exceeds $maxBytes")
            }
            val declared = asset.size.takeIf { it > 0 } ?: response.contentLength.takeIf { it > 0 } ?: -1L
            val meter = ProgressMeter(declared)
            val deadlineNanos = nanoClock() + TimeUnit.MILLISECONDS.toNanos(downloadTimeoutMs)
            val (actualHash, actualBytes) = copyHashing(response.body(), file, deadlineNanos) { bytes ->
                if (meter.add(bytes)) withContext(progressContext) { onProgress(meter.percent) }
            }
            if (declared > 0 && actualBytes != declared) {
                return@use DownloadResult.Failed("apk size mismatch: expected $declared bytes, got $actualBytes")
            }
            when (asset.sha256) {
                null -> DownloadResult.Ok(file, verified = false)
                actualHash -> DownloadResult.Ok(file, verified = true)
                else -> DownloadResult.ChecksumMismatch
            }
        }
    }

    /** Streams at most [maxBytes] and no longer than the deadline; over either aborts the copy. */
    private suspend fun copyHashing(input: InputStream, file: File, deadlineNanos: Long, onChunk: suspend (Int) -> Unit): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        input.use { source ->
            file.outputStream().use { output ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw IOException("apk too large: exceeds $maxBytes bytes")
                    // Subtraction keeps the comparison correct when nanoTime wraps.
                    if (nanoClock() - deadlineNanos > 0) throw IOException("apk download timed out")
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    onChunk(read)
                    currentCoroutineContext().ensureActive()
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } to total
    }

    // A file left behind is harmless, since the next download clears the directory first.
    private fun discard(path: Path) {
        runCatching { Files.deleteIfExists(path) }
    }
}
