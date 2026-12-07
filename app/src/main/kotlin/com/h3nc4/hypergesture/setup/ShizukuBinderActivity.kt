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
import android.os.Handler
import android.os.Looper
import rikka.shizuku.Shizuku

/**
 * Shizuku's server delivers its binder when an Activity enters the foreground, so a tile tap
 * in a background process without a binder briefly enters the foreground until the binder
 * arrives — or opens Accessibility Settings directly while still foregrounded if Shizuku is
 * stopped (HyperOS drops a second startActivityAndCollapse after the shade collapses).
 */
class ShizukuBinderActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var listenerRegistered = false
    private var completed = false

    private val binderListener = Shizuku.OnBinderReceivedListener {
        if (completed) return@OnBinderReceivedListener
        completed = true
        handler.removeCallbacks(timeoutRunnable)
        finish()
    }

    private val timeoutRunnable = Runnable {
        if (completed) return@Runnable
        completed = true
        if (!Shizuku.pingBinder() && !isFinishing && !isDestroyed) {
            openedSettings = runCatching {
                startActivity(GestureTileService.accessibilityIntent(this))
                true
            }.getOrDefault(false)
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        suppressTransitions()
    }

    override fun onResume() {
        super.onResume()
        if (listenerRegistered || completed) return
        listenerRegistered = true
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        handler.postDelayed(timeoutRunnable, FOREGROUND_WAIT_MS)
    }

    override fun finish() {
        super.finish()
        suppressTransitions()
    }

    override fun onDestroy() {
        handler.removeCallbacks(timeoutRunnable)
        if (listenerRegistered) {
            Shizuku.removeBinderReceivedListener(binderListener)
        }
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
        // Just under SystemShizukuGateway's 2s wait so Settings opens before awaitBinder returns.
        private const val FOREGROUND_WAIT_MS = 1_900L

        @Volatile
        var openedSettings: Boolean = false

        fun intent(context: Context): Intent = Intent(context, ShizukuBinderActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_NO_ANIMATION or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
        )
    }
}
