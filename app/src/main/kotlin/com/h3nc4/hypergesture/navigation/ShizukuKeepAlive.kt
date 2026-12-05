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

/** Shizuku's manager. Root users start the server differently, but the grants are harmless there. */
internal const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

/**
 * The same five exemptions HyperGesture grants itself, pointed at Shizuku, plus the switch
 * that stops Android reaping the server.
 *
 * `shizuku_server` is started by the shell (uid 2000) and belongs to no app record, so the
 * app-ops and standby-bucket grants on the package never reach it: what kills it while the
 * screen is off is Android's phantom-process monitor, which reaps idle shell-spawned
 * processes. Turning that off is the part that keeps the server up. The package grants still
 * matter for the manager process, which MIUI's cleaner kills and which is the one thing that
 * can start the server again after it does go.
 *
 * Every command is best effort: a build that refuses one must not fail HyperGesture's own
 * exemptions, which carry their own marker.
 */
internal object ShizukuKeepAlive {

    fun commands(packageName: String = SHIZUKU_PACKAGE): List<String> = listOf(
        "dumpsys deviceidle whitelist +$packageName 2>/dev/null",
        "appops set $packageName 10008 allow 2>/dev/null",
        "appops set $packageName 10021 allow 2>/dev/null",
        "am set-standby-bucket $packageName active 2>/dev/null",
        // Android 12+: the global switch and the ceiling behind it. Both are stored
        // harmlessly on Android 11, where no phantom-process monitor reads them.
        "settings put global settings_enable_monitor_phantom_procs false 2>/dev/null",
        "device_config put activity_manager max_phantom_processes 2147483647 2>/dev/null",
    )

    /**
     * The inverse of the two device-wide writes in [commands]: the phantom-process monitor
     * back on, and the ceiling override deleted so the platform default applies again. The
     * per-package grants are left alone; they name only Shizuku's own package, so leaving
     * them behind changes nothing device-wide.
     */
    fun restoreCommands(): List<String> = listOf(
        "settings put global settings_enable_monitor_phantom_procs true 2>/dev/null",
        "device_config delete activity_manager max_phantom_processes 2>/dev/null",
    )
}
