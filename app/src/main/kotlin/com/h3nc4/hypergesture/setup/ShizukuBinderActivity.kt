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

package com.h3nc4.hypergesture.setup

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import com.h3nc4.hypergesture.navigation.ShizukuAvailability
import com.h3nc4.hypergesture.navigation.SystemShizukuGateway
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

internal enum class BinderWakeResult {
    RECEIVED,
    OPENED_SETTINGS,
    CANCELLED,
}

/**
 * Shizuku's server delivers its binder when an Activity enters the foreground, so a tile tap
 * in a cold background process cannot rely on passive waiting alone. This invisible Activity
 * briefly enters the foreground to receive the binder, then finishes immediately — or opens
 * Accessibility Settings directly while still in the foreground if Shizuku is truly stopped.
 */
class ShizukuBinderActivity : Activity() {

    private var scope: CoroutineScope? = null
    private var waitJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        suppressTransitions()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    override fun onResume() {
        super.onResume()
        if (waitJob != null) return
        val activeScope = scope ?: return
        waitJob = activeScope.launch {
            val availability = SystemShizukuGateway.awaitBinder(ACTIVE_BINDER_WAIT_MS)
            val result = if (availability != ShizukuAvailability.BinderDown) {
                BinderWakeResult.RECEIVED
            } else if (!isFinishing && !isDestroyed) {
                val opened = runCatching {
                    startActivity(GestureTileService.accessibilityIntent(this@ShizukuBinderActivity))
                }.isSuccess
                if (opened) BinderWakeResult.OPENED_SETTINGS else BinderWakeResult.CANCELLED
            } else {
                BinderWakeResult.CANCELLED
            }
            completePending(result)
            finish()
        }
    }

    override fun finish() {
        super.finish()
        suppressTransitions()
    }

    override fun onDestroy() {
        waitJob?.cancel()
        scope?.cancel()
        scope = null
        completePending(BinderWakeResult.CANCELLED)
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun suppressTransitions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            overridePendingTransition(0, 0)
        }
    }

    internal companion object {
        private const val ACTIVE_BINDER_WAIT_MS = 1_200L
        private val pending = AtomicReference<CompletableDeferred<BinderWakeResult>?>(null)

        fun intent(context: Context): Intent = Intent(context, ShizukuBinderActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
            )
        }

        fun prepareRequest(): CompletableDeferred<BinderWakeResult> {
            val next = CompletableDeferred<BinderWakeResult>()
            pending.getAndSet(next)?.complete(BinderWakeResult.CANCELLED)
            return next
        }

        fun cancelRequest(request: CompletableDeferred<BinderWakeResult>) {
            pending.compareAndSet(request, null)
            request.complete(BinderWakeResult.CANCELLED)
        }

        private fun completePending(result: BinderWakeResult) {
            pending.getAndSet(null)?.complete(result)
        }
    }
}
