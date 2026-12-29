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

package com.h3nc4.hypergesture.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

internal object ObtainiumDeepLink {
    private const val ADD_PREFIX = "obtainium://add/"
    private const val HEX_DIGITS = "0123456789ABCDEF"

    /**
     * Builds Obtainium's official `obtainium://add/<url-encoded-repo-url>` deep link.
     *
     * Uses RFC 3986 percent-encoding (space as `%20`, unreserved `A-Za-z0-9-_.~` preserved)
     * so Obtainium's `interpretLink` handler decodes the path segment cleanly.
     */
    fun addUrl(repoUrl: String): String {
        val trimmed = repoUrl.trim()
        require(trimmed.isNotEmpty()) { "Repository URL must not be blank" }
        return ADD_PREFIX + percentEncode(trimmed)
    }

    internal fun percentEncode(value: String): String = buildString(value.length * 2) {
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val code = byte.toInt() and 0xFF
            if (isUnreserved(code)) {
                append(code.toChar())
            } else {
                append('%')
                append(HEX_DIGITS[code ushr 4])
                append(HEX_DIGITS[code and 0x0F])
            }
        }
    }

    private fun isUnreserved(code: Int): Boolean = code in 'A'.code..'Z'.code ||
        code in 'a'.code..'z'.code ||
        code in '0'.code..'9'.code ||
        code == '-'.code ||
        code == '.'.code ||
        code == '_'.code ||
        code == '~'.code
}

internal enum class ObtainiumLaunchResult {
    OPENED,
    FALLBACK_COPIED,
    OPEN_FAILED_COPIED,
}

internal fun copyRepoUrl(context: Context, repoUrl: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("HyperGesture Repository", repoUrl))
}

internal fun openInObtainium(
    context: Context,
    repoUrl: String,
    launcher: (Intent) -> Unit = { intent ->
        if (context.findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    },
    onFallbackCopy: () -> Unit = { copyRepoUrl(context, repoUrl) },
): ObtainiumLaunchResult {
    val intent = Intent(Intent.ACTION_VIEW, ObtainiumDeepLink.addUrl(repoUrl).toUri())
    return try {
        launcher(intent)
        ObtainiumLaunchResult.OPENED
    } catch (_: ActivityNotFoundException) {
        onFallbackCopy()
        ObtainiumLaunchResult.FALLBACK_COPIED
    } catch (_: SecurityException) {
        onFallbackCopy()
        ObtainiumLaunchResult.OPEN_FAILED_COPIED
    }
}
