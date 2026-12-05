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

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Scoped to the activity, which keeps the daily check to one per app open across rotations. */
internal class UpdateViewModel(application: Application) : AndroidViewModel(application) {

    private val controller: UpdateController

    // One job per operation, so resuming the screen never cancels a check or download
    // that is still running in the background.
    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var resumeJob: Job? = null

    val state: StateFlow<UpdateState>

    init {
        val transport = UrlConnectionTransport(userAgent(InstalledVersion.name(application)))
        controller = UpdateController(
            source = GitHubReleaseSource(transport),
            downloader = HttpApkDownloader(
                File(application.noBackupFilesDir, "update"),
                transport,
                Dispatchers.Main,
            ),
            installer = SessionApkInstaller(application),
            store = updateStore(application),
            installedVersion = { InstalledVersion.name(application) },
            clock = System::currentTimeMillis,
        )
        state = controller.state
        // Subscribe only after the opening reset, so a held outcome is applied on top of the
        // fresh state rather than overwritten by it.
        val opened = CompletableDeferred<Unit>()
        launchCheck {
            try {
                controller.onAppOpen()
            } finally {
                opened.complete(Unit)
            }
        }
        viewModelScope.launch {
            opened.await()
            InstallEvents.pending.collect { pending -> pending?.let(controller::onInstallOutcome) }
        }
    }

    fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            checkJob?.cancel()
            downloadJob?.cancel()
            resumeJob?.cancel()
        }
        launchCheck { controller.setEnabled(enabled) }
    }

    fun checkNow() = launchCheck { controller.checkNow() }

    fun downloadAndInstall() = launchDownload { controller.downloadAndInstall() }

    /** Resuming only carries on a permission-blocked install; it must never disturb other work. */
    fun onResume() {
        if (resumeJob?.isActive == true) return
        resumeJob = viewModelScope.launch { controller.onResume() }
    }

    private fun launchCheck(block: suspend () -> Unit): Job {
        checkJob?.cancel()
        return viewModelScope.launch { block() }.also { checkJob = it }
    }

    private fun launchDownload(block: suspend () -> Unit): Job {
        downloadJob?.cancel()
        return viewModelScope.launch { block() }.also { downloadJob = it }
    }
}
