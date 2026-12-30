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

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.getSystemService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class ObtainiumDeepLinkTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun buildsOfficialEncodedAddDeepLinkForRepositoryUrl() {
        val repoUrl = "https://github.com/Rohith-E-S/HyperGesture"
        assertEquals(
            "obtainium://add/https%3A%2F%2Fgithub.com%2FRohith-E-S%2FHyperGesture",
            ObtainiumDeepLink.addUrl(repoUrl),
        )
    }

    @Test
    fun trimsWhitespaceAndPercentEncodesReservedAndNonAsciiCharacters() {
        val url = "  https://example.com/a b?foo=bar&x=1#top~_.-café  "
        assertEquals(
            "obtainium://add/https%3A%2F%2Fexample.com%2Fa%20b%3Ffoo%3Dbar%26x%3D1%23top~_.-caf%C3%A9",
            ObtainiumDeepLink.addUrl(url),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyRepositoryUrl() {
        ObtainiumDeepLink.addUrl("")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsWhitespaceOnlyRepositoryUrl() {
        ObtainiumDeepLink.addUrl("   \t\n  ")
    }

    @Test
    fun openInObtainiumLaunchesViewIntentWithEncodedUri() {
        val repoUrl = "https://github.com/Rohith-E-S/HyperGesture"
        var captured: Intent? = null
        val copied = mutableListOf<Boolean>()

        val result = openInObtainium(
            context = context,
            repoUrl = repoUrl,
            launcher = { captured = it },
            onFallbackCopy = { copied.add(true) },
        )

        assertEquals(ObtainiumLaunchResult.OPENED, result)
        assertTrue(copied.isEmpty())
        assertEquals(Intent.ACTION_VIEW, captured?.action)
        assertEquals(
            "obtainium://add/https%3A%2F%2Fgithub.com%2FRohith-E-S%2FHyperGesture",
            captured?.dataString,
        )
    }

    @Test
    fun openInObtainiumFallsBackToCopyingRepoUrlWhenMissing() {
        val repoUrl = "https://github.com/Rohith-E-S/HyperGesture"
        val clipboard = context.getSystemService<ClipboardManager>()
        clipboard?.setPrimaryClip(ClipData.newPlainText("empty", ""))

        val result = openInObtainium(
            context = context,
            repoUrl = repoUrl,
            launcher = { throw ActivityNotFoundException("No Activity found to handle Intent") },
        )

        assertEquals(ObtainiumLaunchResult.FALLBACK_COPIED, result)
        assertEquals(repoUrl, clipboard?.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun openInObtainiumAddsNewTaskFlagForNonActivityContext() {
        val repoUrl = "https://github.com/Rohith-E-S/HyperGesture"

        val result = openInObtainium(context = context, repoUrl = repoUrl)

        val started = Shadows.shadowOf(context).nextStartedActivity
        assertEquals(ObtainiumLaunchResult.OPENED, result)
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(
            "obtainium://add/https%3A%2F%2Fgithub.com%2FRohith-E-S%2FHyperGesture",
            started.dataString,
        )
        assertTrue((started.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun openInObtainiumReturnsOpenFailedAndCopiesRepoUrlOnSecurityException() {
        val repoUrl = "https://github.com/Rohith-E-S/HyperGesture"
        val clipboard = context.getSystemService<ClipboardManager>()
        clipboard?.setPrimaryClip(ClipData.newPlainText("empty", ""))

        val result = openInObtainium(
            context = context,
            repoUrl = repoUrl,
            launcher = { throw SecurityException("Permission denied") },
        )

        assertEquals(ObtainiumLaunchResult.OPEN_FAILED_COPIED, result)
        assertEquals(repoUrl, clipboard?.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun copyRepoUrlCopiesPlainTextToClipboard() {
        val repoUrl = "https://github.com/Rohith-E-S/HyperGesture"
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.clearPrimaryClip()
        assertNull(clipboard.primaryClip)

        copyRepoUrl(context, repoUrl)

        assertEquals(repoUrl, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }
}
