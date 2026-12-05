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
package com.h3nc4.hypergesture.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationSettingTargetsTest {
    @Test
    fun onlyTheTwoOptedInNavigationValuesAreVerified() {
        assertEquals(
            listOf(
                SettingTarget("global", "force_fsg_nav_bar", "1"),
                SettingTarget("secure", "navigation_mode", "2"),
            ),
            NavigationSettingTargets.all,
        )
        assertTrue(
            NavigationSettingTargets.verified(
                mapOf("force_fsg_nav_bar" to "1", "navigation_mode" to "2"),
            ),
        )
        assertFalse(
            NavigationSettingTargets.verified(
                mapOf("force_fsg_nav_bar" to "1", "navigation_mode" to "0"),
            ),
        )
        assertFalse(NavigationSettingTargets.verified(mapOf("force_fsg_nav_bar" to "1")))
        assertFalse(NavigationSettingTargets.verified(mapOf("force_fsg_nav_bar" to null, "navigation_mode" to "2")))
    }

    @Test
    fun theGestureFlagIsVerifiedOnlyOnHyperOs() {
        val correct = mapOf("force_fsg_nav_bar" to "1", "navigation_mode" to "2")
        assertTrue(NavigationSettingTargets.verified(correct))
        // A build that does not expose the flag (null) is not a mismatch.
        assertTrue(NavigationSettingTargets.verified(correct, includeHyperOs = true))
        assertTrue(
            NavigationSettingTargets.verified(
                correct + ("use_gesture_version_three" to "1"),
                includeHyperOs = true,
            ),
        )
        assertTrue(
            "a wrong flag is ignored when HyperOS is not requested",
            NavigationSettingTargets.verified(correct + ("use_gesture_version_three" to "0")),
        )
        assertFalse(
            NavigationSettingTargets.verified(
                correct + ("use_gesture_version_three" to "0"),
                includeHyperOs = true,
            ),
        )
    }

    @Test
    fun theRepairScriptIsGeneratedFromTheTargets() {
        val script = NavigationRecoveryScript.build(
            packageName = "com.h3nc4.hypergesture",
            includeExemptions = true,
            hyperOs = true,
            guard = true,
        )
        NavigationSettingTargets.all.forEach { target ->
            assertTrue(script.contains("settings put ${target.namespace} ${target.key} ${target.value}"))
            assertTrue(script.contains("settings get ${target.namespace} ${target.key}"))
        }
        assertTrue(script.contains("appops set com.h3nc4.hypergesture 10008 allow"))
        assertTrue(script.contains("appops set com.h3nc4.hypergesture 10021 allow"))
        assertTrue(script.contains("dumpsys deviceidle whitelist +com.h3nc4.hypergesture"))
        assertTrue(script.contains("am set-standby-bucket com.h3nc4.hypergesture active"))
        assertTrue(script.contains("use_gesture_version_three"))
        assertTrue(script.contains("if [ \"\$(settings get global force_fsg_nav_bar)\" != \"1\" ] || [ \"\$(settings get secure navigation_mode)\" != \"2\" ]"))
        assertFalse("the duplicate user 0 writes are gone", script.contains("--user 0"))
    }

    @Test
    fun exemptionFailuresAreVisibleToTheRunner() {
        val script = NavigationRecoveryScript.build(
            packageName = "com.h3nc4.hypergesture",
            includeExemptions = true,
            hyperOs = false,
            guard = false,
        )
        assertTrue(script.contains("exemption_failed=0"))
        assertTrue(script.contains("|| exemption_failed=1"))
        assertTrue(script.contains("echo \"EXEMPTIONS=$((1 - exemption_failed))\""))
        assertTrue(script.contains("exit \$exemption_failed"))
        assertTrue(NavigationRecoveryScript.grantsSucceeded("noise\nEXEMPTIONS=1\n"))
        assertFalse(NavigationRecoveryScript.grantsSucceeded("noise\nEXEMPTIONS=0\n"))
        assertFalse(NavigationRecoveryScript.grantsSucceeded(""))
    }

    @Test
    fun exemptionsAndHyperOsBitsAreOnlyAddedWhenAsked() {
        val minimal = NavigationRecoveryScript.build(
            packageName = "com.h3nc4.hypergesture",
            includeExemptions = false,
            hyperOs = false,
            guard = true,
        )
        assertFalse(minimal.contains("appops"))
        assertFalse(minimal.contains("deviceidle"))
        assertFalse(minimal.contains("moe.shizuku"))
        assertFalse(minimal.contains("use_gesture_version_three"))
        assertFalse(minimal.contains("cmd overlay"))
    }

    @Test
    fun aForcedScriptWritesWithoutTheGuard() {
        val forced = NavigationRecoveryScript.build(
            packageName = "com.h3nc4.hypergesture",
            includeExemptions = true,
            hyperOs = false,
            guard = false,
        )
        assertFalse(forced.contains("if ["))
        assertTrue(forced.contains("settings put global force_fsg_nav_bar 1"))
    }

    @Test
    fun aForcedRunAlsoGrantsShizukuTheSameExemptions() {
        val forced = NavigationRecoveryScript.build(
            packageName = "com.h3nc4.hypergesture",
            includeExemptions = true,
            hyperOs = false,
            guard = false,
        )
        // Every keep-alive command is appended as best effort, so one refused write cannot
        // mark the app's own exemptions as ungranted.
        ShizukuKeepAlive.commands().forEach { command ->
            assertTrue(command, forced.contains("$command || true"))
        }
        assertTrue(forced.contains("dumpsys deviceidle whitelist +moe.shizuku.privileged.api"))
        assertTrue(forced.contains("appops set moe.shizuku.privileged.api 10008 allow"))
        assertTrue(forced.contains("appops set moe.shizuku.privileged.api 10021 allow"))
        assertTrue(forced.contains("am set-standby-bucket moe.shizuku.privileged.api active"))
        assertTrue(forced.contains("settings put global settings_enable_monitor_phantom_procs false"))
        assertTrue(forced.contains("device_config put activity_manager max_phantom_processes 2147483647"))
        assertFalse("keep-alive failures are not counted", forced.contains("moe.shizuku.privileged.api 10008 allow 2>/dev/null || exemption_failed=1"))
        assertFalse("keep-alive failures are not counted", forced.contains("phantom_procs false 2>/dev/null || exemption_failed=1"))
    }

    @Test
    fun restoringKeepAliveUndoesOnlyTheDeviceWideWrites() {
        val restore = ShizukuKeepAlive.restoreCommands()
        assertTrue(restore.contains("settings put global settings_enable_monitor_phantom_procs true 2>/dev/null"))
        assertTrue(restore.contains("device_config delete activity_manager max_phantom_processes 2>/dev/null"))
        assertTrue("the per-package grants are not device-wide, so they stay", restore.none { it.contains("moe.shizuku") })
        assertEquals(restore.joinToString("\n"), NavigationRecoveryScript.buildRestoreShizukuKeepAlive())
    }

    @Test(expected = IllegalArgumentException::class)
    fun aPackageNameWithShellSyntaxIsRejected() {
        NavigationRecoveryScript.build(
            packageName = "com.h3nc4.hypergesture; reboot",
            includeExemptions = false,
            hyperOs = false,
            guard = true,
        )
    }
}
