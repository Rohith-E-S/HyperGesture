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

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationRecoveryRunnerTest {

    private class FakeStore(
        var enabled: Boolean = true,
        var granted: Boolean = true,
    ) : RecoveryStore {
        data class Record(val status: RecoveryStatus, val trigger: RecoveryTrigger, val at: Long)

        val records = mutableListOf<Record>()

        override suspend fun isEnabled() = enabled

        override suspend fun record(status: RecoveryStatus, trigger: RecoveryTrigger, at: Long) {
            records += Record(status, trigger, at)
        }

        override suspend fun exemptionsGranted() = granted

        override suspend fun markExemptionsGranted(granted: Boolean) {
            this.granted = granted
        }
    }

    private class FakeSettings(
        var fsg: String? = "0",
        var nav: String? = "0",
        var gesture: String? = "1",
        /** Runs on every probe, so a test can revoke setup mid-run. */
        var onRead: () -> Unit = {},
    ) : SettingsReader {
        override fun navigationValues(): Map<String, String?> {
            onRead()
            return mapOf(
                "force_fsg_nav_bar" to fsg,
                "navigation_mode" to nav,
                "use_gesture_version_three" to gesture,
            )
        }
    }

    private class FakeShell(
        var result: CommandResult = CommandResult(exitCode = 0, output = ""),
        var onExec: suspend (String) -> Unit = {},
    ) : ShellRunner {
        val commands = mutableListOf<String>()

        override suspend fun exec(command: String, timeoutSeconds: Long): CommandResult {
            commands += command
            onExec(command)
            return result
        }
    }

    private class FakeGateway(
        var availability: ShizukuAvailability = ShizukuAvailability.Available,
    ) : ShizukuGateway {
        override fun availability() = availability
    }

    private class Fixture(scope: CoroutineScope) {
        val store = FakeStore()
        val settings = FakeSettings()
        val shell = FakeShell()
        val gateway = FakeGateway()
        var hyperOs = false
        var setupComplete = true
        var serviceEverEnabled = false
        var accessibilityRunning = false
        var gesturesOn = true
        var now = 1_000L
        val runner = NavigationRecoveryRunner(
            store = store,
            settings = settings,
            shell = shell,
            gateway = gateway,
            isHyperOs = { hyperOs },
            setupComplete = { setupComplete },
            serviceEverEnabled = { serviceEverEnabled },
            isAccessibilityRunning = { accessibilityRunning },
            gesturesEnabled = { gesturesOn },
            packageName = "com.h3nc4.hypergesture",
            now = { now },
            scope = scope,
        )

        fun values(correct: Boolean) {
            settings.fsg = if (correct) "1" else "0"
            settings.nav = if (correct) "2" else "0"
            settings.gesture = if (correct) "1" else "0"
        }
    }

    @Test
    fun `a disabled recovery never probes or spawns a shell`() = runBlocking {
        val f = Fixture(this)
        f.store.enabled = false

        assertNull(f.runner.run(RecoveryTrigger.RESUME))
        assertNull(f.runner.run(RecoveryTrigger.MANUAL, force = true))
        assertTrue(f.shell.commands.isEmpty())
        assertTrue(f.store.records.isEmpty())
    }

    @Test
    fun `gestures off brings the buttons back instead of hiding them`() = runBlocking {
        val f = Fixture(this)
        f.gesturesOn = false
        f.values(correct = true)
        f.shell.onExec = { f.values(correct = false) }

        assertEquals(RecoveryStatus.GESTURES_OFF, f.runner.run(RecoveryTrigger.MANUAL, force = true))

        val script = f.shell.commands.single()
        assertTrue(script.contains("settings put global force_fsg_nav_bar 0"))
        assertTrue(script.contains("settings put secure navigation_mode 0"))
        assertFalse("gestures off never runs the repair", script.contains("force_fsg_nav_bar 1"))
    }

    @Test
    fun `gestures off leaves buttons that are already up alone`() = runBlocking {
        val f = Fixture(this)
        f.gesturesOn = false

        assertEquals(RecoveryStatus.GESTURES_OFF, f.runner.run(RecoveryTrigger.RESUME))

        assertTrue(f.shell.commands.isEmpty())
        assertEquals(
            listOf(FakeStore.Record(RecoveryStatus.GESTURES_OFF, RecoveryTrigger.RESUME, 1_000L)),
            f.store.records,
        )
    }

    @Test
    fun `the switch restores the buttons even with recovery off`() = runBlocking {
        val f = Fixture(this)
        f.store.enabled = false
        f.values(correct = true)
        f.shell.onExec = { f.values(correct = false) }

        assertTrue(f.runner.restoreButtons())

        val script = f.shell.commands.single()
        assertTrue(script.contains("settings put global force_fsg_nav_bar 0"))
        assertTrue(script.contains("settings put secure navigation_mode 0"))
    }

    @Test
    fun `the switch reports buttons it has no way to write`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = true)
        f.gateway.availability = ShizukuAvailability.BinderDown

        assertFalse(f.runner.restoreButtons())

        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `the switch needs no shell when the buttons were never hidden`() = runBlocking {
        val f = Fixture(this)

        assertTrue(f.runner.restoreButtons())

        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `incomplete setup never spawns the repair that hides the buttons`() = runBlocking {
        val f = Fixture(this)
        f.hyperOs = true
        f.setupComplete = false

        assertEquals(RecoveryStatus.SETUP_INCOMPLETE, f.runner.run(RecoveryTrigger.BOOT, force = true))

        assertTrue(f.shell.commands.isEmpty())
        assertEquals(
            listOf(FakeStore.Record(RecoveryStatus.SETUP_INCOMPLETE, RecoveryTrigger.BOOT, 1_000L)),
            f.store.records,
        )
    }

    @Test
    fun `incomplete setup leaves the buttons alone on a normal trigger too`() = runBlocking {
        val f = Fixture(this)
        f.setupComplete = false

        assertEquals(RecoveryStatus.SETUP_INCOMPLETE, f.runner.run(RecoveryTrigger.SETTINGS_OBSERVER))

        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `incomplete setup restores buttons if they were hidden`() = runBlocking {
        val f = Fixture(this)
        f.hyperOs = true
        f.setupComplete = false
        f.values(correct = true)

        assertEquals(RecoveryStatus.SETUP_INCOMPLETE, f.runner.run(RecoveryTrigger.BOOT, force = true))

        assertFalse(f.shell.commands.isEmpty())
        assertTrue(f.shell.commands.single().contains("settings put global force_fsg_nav_bar 0"))
        assertTrue(f.shell.commands.single().contains("settings put secure navigation_mode 0"))
        assertTrue(f.shell.commands.single().contains("cmd overlay enable com.android.internal.systemui.navbar.threebutton"))
    }

    @Test
    fun `incomplete setup restores accessibility service for user who had it enabled`() = runBlocking {
        val f = Fixture(this)
        f.setupComplete = false
        f.serviceEverEnabled = true

        assertEquals(RecoveryStatus.SETUP_INCOMPLETE, f.runner.run(RecoveryTrigger.RESUME))

        assertFalse(f.shell.commands.isEmpty())
        assertTrue(
            f.shell.commands.any {
                it.contains("settings put secure enabled_accessibility_services") &&
                    it.contains("com.h3nc4.hypergesture") &&
                    it.contains("settings put secure accessibility_enabled 0") &&
                    it.contains("settings put secure accessibility_enabled 1")
            },
        )
    }

    @Test
    fun `incomplete setup proceeds to verified once accessibility service and setup are restored`() = runBlocking {
        val f = Fixture(this)
        f.setupComplete = false
        f.serviceEverEnabled = true
        f.values(correct = true)
        f.shell.onExec = { command ->
            if (command.contains("enabled_accessibility_services")) {
                f.setupComplete = true
            }
        }

        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.RESUME))
    }

    @Test
    fun `incomplete setup leaves a live accessibility service untouched`() = runBlocking {
        val f = Fixture(this)
        f.setupComplete = false
        f.serviceEverEnabled = true
        f.accessibilityRunning = true

        assertEquals(RecoveryStatus.SETUP_INCOMPLETE, f.runner.run(RecoveryTrigger.SERVICE_CONNECTED))

        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `incomplete setup checks setup first even if values are currently gestural`() = runBlocking {
        val f = Fixture(this)
        f.setupComplete = false
        f.values(correct = true)

        assertEquals(RecoveryStatus.SETUP_INCOMPLETE, f.runner.run(RecoveryTrigger.PERIODIC))
    }

    /** The re-check inside the mutex: setup can break while the run waits for the lock. */
    @Test
    fun `setup lost after the first check still refuses the repair that hides the buttons`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = false)
        f.settings.onRead = { f.setupComplete = false }

        assertEquals(
            RecoveryStatus.SETUP_INCOMPLETE,
            f.runner.run(RecoveryTrigger.SETTINGS_OBSERVER),
        )

        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `correct values need no process at all`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = true)

        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.PERIODIC))

        assertTrue(f.shell.commands.isEmpty())
        assertEquals(
            listOf(FakeStore.Record(RecoveryStatus.VERIFIED, RecoveryTrigger.PERIODIC, 1_000L)),
            f.store.records,
        )
    }

    @Test
    fun `correct values still report a stopped Shizuku`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = true)
        f.gateway.availability = ShizukuAvailability.BinderDown

        assertEquals(RecoveryStatus.SHIZUKU_UNAVAILABLE, f.runner.run(RecoveryTrigger.RESUME))
        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `a mismatch cannot be repaired without Shizuku`() = runBlocking {
        val f = Fixture(this)
        f.gateway.availability = ShizukuAvailability.BinderDown

        assertEquals(RecoveryStatus.SHIZUKU_UNAVAILABLE, f.runner.run(RecoveryTrigger.PREFERRED_HOME))

        f.gateway.availability = ShizukuAvailability.PermissionDenied
        assertEquals(RecoveryStatus.PERMISSION_DENIED, f.runner.run(RecoveryTrigger.PERIODIC))

        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `a mismatch repairs the two values without the exemptions`() = runBlocking {
        val f = Fixture(this)
        f.shell.onExec = { f.values(correct = true) }

        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.SETTINGS_OBSERVER))

        val script = f.shell.commands.single()
        assertTrue(script.contains("settings put global force_fsg_nav_bar 1"))
        assertTrue(script.contains("settings put secure navigation_mode 2"))
        assertTrue("a normal repair does not grant exemptions", !script.contains("appops"))
        assertTrue(script.contains("if ["))
    }

    @Test
    fun `a forced run grants the exemptions even when the values are right`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = true)
        f.hyperOs = true
        f.shell.result = CommandResult(exitCode = 0, output = "EXEMPTIONS=1")

        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.MANUAL, force = true))

        val script = f.shell.commands.single()
        assertTrue(script.contains("appops set com.h3nc4.hypergesture 10008 allow"))
        assertTrue(script.contains("dumpsys deviceidle whitelist +com.h3nc4.hypergesture"))
        assertTrue(script.contains("am set-standby-bucket com.h3nc4.hypergesture active"))
        assertTrue(script.contains("use_gesture_version_three"))
        assertTrue(script.contains("cmd overlay"))
        assertFalse("a forced run writes without the guard", script.contains("if ["))
    }

    @Test
    fun `an ungranted exemption retries the forced path until it succeeds`() = runBlocking {
        val f = Fixture(this)
        f.store.granted = false
        f.values(correct = true)
        f.shell.result = CommandResult(exitCode = 0, output = "EXEMPTIONS=1")

        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.PERIODIC))

        val script = f.shell.commands.single()
        assertTrue(script.contains("appops set com.h3nc4.hypergesture 10008 allow"))
        assertTrue("a forced retry writes without the guard", !script.contains("if ["))
        assertTrue(f.store.granted)

        // Once granted, a steady state is back to probing without a process.
        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.PERIODIC))
        assertEquals(1, f.shell.commands.size)
    }

    @Test
    fun `a failed grant is not recorded and is retried`() = runBlocking {
        val f = Fixture(this)
        f.store.granted = false
        f.values(correct = true)
        f.shell.result = CommandResult(exitCode = 1, output = "appops: error\nEXEMPTIONS=0")

        // The values are right, so the readback still outranks the failed exit.
        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.MANUAL))
        assertFalse(f.store.granted)

        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.PERIODIC))
        assertEquals(2, f.shell.commands.size)
    }

    @Test
    fun `a HyperOS gesture flag mismatch still runs the repair`() = runBlocking {
        val f = Fixture(this)
        f.hyperOs = true
        f.values(correct = true)
        f.settings.gesture = "0"
        f.shell.onExec = { f.values(correct = true) }

        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.SETTINGS_OBSERVER))

        val script = f.shell.commands.single()
        assertTrue(script.contains("settings put global use_gesture_version_three 1"))
        assertTrue(script.contains("cmd overlay"))
    }

    @Test
    fun `a non-HyperOS build ignores the gesture flag`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = true)
        f.settings.gesture = "0"

        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.PERIODIC))

        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `a non-zero shell exit with the values still wrong is a command failure`() = runBlocking {
        val f = Fixture(this)
        f.shell.result = CommandResult(exitCode = 1, output = "permission denied")

        assertEquals(RecoveryStatus.COMMAND_FAILED, f.runner.run(RecoveryTrigger.SETTINGS_OBSERVER))
    }

    @Test
    fun `a successful shell that did not stick is not verified`() = runBlocking {
        val f = Fixture(this)

        assertEquals(RecoveryStatus.NOT_VERIFIED, f.runner.run(RecoveryTrigger.SETTINGS_OBSERVER))
    }

    @Test
    fun `a timeout counts as verified when the readback landed`() = runBlocking {
        val f = Fixture(this)
        f.shell.result = CommandResult(exitCode = -1, output = "Timed out", timedOut = true)
        f.shell.onExec = { f.values(correct = true) }

        assertEquals(RecoveryStatus.VERIFIED, f.runner.run(RecoveryTrigger.PREFERRED_HOME))
    }

    @Test
    fun `concurrent repairs run the shell once`() = runBlocking {
        val f = Fixture(this)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        f.shell.onExec = {
            entered.complete(Unit)
            release.await()
            f.values(correct = true)
        }

        val first = async { f.runner.run(RecoveryTrigger.PREFERRED_HOME) }
        entered.await()
        val second = async { f.runner.run(RecoveryTrigger.PACKAGE_CHANGE) }
        release.complete(Unit)

        assertEquals(
            listOf(RecoveryStatus.VERIFIED, RecoveryStatus.VERIFIED),
            awaitAll(first, second),
        )
        assertEquals(1, f.shell.commands.size)
    }

    @Test
    fun `rapid launches coalesce into a single repair`() = runBlocking {
        val f = Fixture(this)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        f.shell.onExec = {
            entered.complete(Unit)
            release.await()
            f.values(correct = true)
        }

        val jobs = List(5) { f.runner.launch(RecoveryTrigger.PACKAGE_CHANGE) }
        entered.await()
        // Let every launch submit while the repair is blocked, so they fold into the
        // leader's next batch instead of each queueing its own repair behind the lock.
        delay(50)
        release.complete(Unit)
        jobs.forEach { it.join() }

        assertEquals(1, f.shell.commands.size)
        assertTrue(f.store.records.isNotEmpty())
        assertTrue(f.store.records.all { it.status == RecoveryStatus.VERIFIED })
    }

    /** The re-check inside the mutex: gestures can go off while the run waits for the lock. */
    @Test
    fun `gestures turned off after the first check still refuse the repair that hides the buttons`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = false)
        // The probe before the lock still sees gestures on; the flip lands during its read,
        // so only the re-check under the lock can catch it.
        f.settings.onRead = { f.gesturesOn = false }

        assertEquals(
            RecoveryStatus.GESTURES_OFF,
            f.runner.run(RecoveryTrigger.SETTINGS_OBSERVER),
        )

        assertTrue(f.shell.commands.isEmpty())
        assertEquals(
            listOf(FakeStore.Record(RecoveryStatus.GESTURES_OFF, RecoveryTrigger.SETTINGS_OBSERVER, 1_000L)),
            f.store.records,
        )
    }

    @Test
    fun `restoring the keep-alive puts the phantom-process defaults back`() = runBlocking {
        val f = Fixture(this)

        assertTrue(f.runner.restoreShizukuKeepAlive())

        val script = f.shell.commands.single()
        assertTrue(script.contains("settings put global settings_enable_monitor_phantom_procs true"))
        assertTrue(script.contains("device_config delete activity_manager max_phantom_processes"))
        assertFalse(script.contains("settings_enable_monitor_phantom_procs false"))
        assertFalse(script.contains("max_phantom_processes 2147483647"))
    }

    @Test
    fun `restoring the keep-alive needs no shell without Shizuku`() = runBlocking {
        val f = Fixture(this)
        f.gateway.availability = ShizukuAvailability.BinderDown

        assertFalse(f.runner.restoreShizukuKeepAlive())

        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `captured output is bounded to a head and a tail`() {
        val capture = BoundedCapture(headCapacity = 8, tailCapacity = 8)
        capture.append("0123456789")
        capture.append("abcdefghijklmnopqrstuvwxyz")

        val snapshot = capture.snapshot()
        assertTrue(snapshot.startsWith("01234567"))
        assertTrue(snapshot.endsWith("stuvwxyz"))
        assertTrue(snapshot.contains("[output truncated]"))
        assertFalse("the middle is dropped, not kept", snapshot.contains("klmnop"))
    }

    @Test
    fun `short captured output is kept whole`() {
        val capture = BoundedCapture()
        capture.append("noise\nEXEMPTIONS=1")

        assertEquals("noise\nEXEMPTIONS=1", capture.snapshot())
    }

    @Test
    fun `disableAccessibilityService runs disable script when Shizuku is available`() = runBlocking {
        val f = Fixture(this)
        assertTrue(f.runner.disableAccessibilityService())

        val script = f.shell.commands.single()
        assertTrue(script.contains("enabled_accessibility_services"))
        assertTrue(script.contains("com.h3nc4.hypergesture/.service.HyperGestureAccessibilityService"))
        assertTrue(script.contains("accessibility_enabled 0"))
    }

    @Test
    fun `disableAccessibilityService skips shell when Shizuku is unavailable`() = runBlocking {
        val f = Fixture(this)
        f.gateway.availability = ShizukuAvailability.BinderDown

        assertFalse(f.runner.disableAccessibilityService())
        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `setup permissions grant restricted settings only where the platform has them`() {
        val withRestricted = NavigationRecoveryScript.buildSetupPermissions(
            packageName = "com.h3nc4.hypergesture",
            restrictedSettingsApply = true,
            includeBattery = false,
        )
        assertTrue(withRestricted.contains("appops set com.h3nc4.hypergesture ACCESS_RESTRICTED_SETTINGS allow"))
        assertTrue(withRestricted.contains("appops write-settings"))
        assertTrue(
            "the app-op is what unblocks the switch, so it lands before the service write",
            withRestricted.indexOf("ACCESS_RESTRICTED_SETTINGS") <
                withRestricted.indexOf("settings put secure enabled_accessibility_services"),
        )

        val withoutRestricted = NavigationRecoveryScript.buildSetupPermissions(
            packageName = "com.h3nc4.hypergesture",
            restrictedSettingsApply = false,
            includeBattery = false,
        )
        assertFalse(withoutRestricted.contains("ACCESS_RESTRICTED_SETTINGS"))
        assertFalse(withoutRestricted.contains("appops write-settings"))
    }

    @Test
    fun `setup permissions grant the battery exemptions only off HyperOS`() {
        val withBattery = NavigationRecoveryScript.buildSetupPermissions(
            packageName = "com.h3nc4.hypergesture",
            restrictedSettingsApply = true,
            includeBattery = true,
        )
        assertTrue(withBattery.contains("dumpsys deviceidle whitelist +com.h3nc4.hypergesture"))
        assertTrue(withBattery.contains("appops set com.h3nc4.hypergesture RUN_ANY_IN_BACKGROUND allow"))
        assertTrue(withBattery.contains("appops set com.h3nc4.hypergesture RUN_IN_BACKGROUND allow"))
        assertTrue(withBattery.contains("am set-standby-bucket com.h3nc4.hypergesture active"))

        val withoutBattery = NavigationRecoveryScript.buildSetupPermissions(
            packageName = "com.h3nc4.hypergesture",
            restrictedSettingsApply = true,
            includeBattery = false,
        )
        assertFalse(withoutBattery.contains("deviceidle"))
        assertFalse(withoutBattery.contains("RUN_ANY_IN_BACKGROUND"))
        assertFalse(withoutBattery.contains("RUN_IN_BACKGROUND"))
        assertFalse(withoutBattery.contains("standby-bucket"))
    }

    @Test
    fun `setup permissions take a cached service entry out before putting it back`() {
        val script = NavigationRecoveryScript.buildSetupPermissions(
            packageName = "com.h3nc4.hypergesture",
            restrictedSettingsApply = true,
            includeBattery = true,
        )

        val strip = script.indexOf("settings put secure enabled_accessibility_services \"${'$'}without_self\"")
        val reAdd = script.indexOf("settings put secure enabled_accessibility_services \"${'$'}new_curr\"")
        assertTrue("the strip only happens for an entry that is already enabled", script.contains("case \":${'$'}curr:\" in"))
        assertTrue(strip > 0)
        assertTrue("the cached entry comes out before it goes back in", strip < reAdd)
        assertTrue("a failed strip counts against the setup", script.substring(strip, reAdd).contains("|| setup_failed=1"))
        assertTrue("the strip pauses so AccessibilityManagerService observes the removal", script.substring(strip, reAdd).contains("sleep "))
        assertTrue(script.contains("settings put secure accessibility_enabled 0"))
        assertTrue(script.contains("settings put secure accessibility_enabled 1 || setup_failed=1"))
        assertTrue(script.contains("echo \"SETUP_GRANTS=${'$'}((1 - setup_failed))\""))
        assertTrue(script.endsWith("exit ${'$'}setup_failed"))
    }

    @Test
    fun `restricted settings grant does not abort the accessibility write when shell appops fails`() {
        val script = NavigationRecoveryScript.buildSetupPermissions(
            packageName = "com.h3nc4.hypergesture",
            restrictedSettingsApply = true,
            includeBattery = false,
        )

        val restrictedLine = script.lineSequence().first { it.contains("ACCESS_RESTRICTED_SETTINGS") }
        assertTrue(restrictedLine.endsWith("|| true"))
    }

    @Test
    fun `grantSetupPermissions skips the shell when Shizuku is unavailable`() = runBlocking {
        val f = Fixture(this)
        f.gateway.availability = ShizukuAvailability.BinderDown

        assertFalse(f.runner.grantSetupPermissions(restrictedSettingsApply = true, includeBattery = true))

        f.gateway.availability = ShizukuAvailability.PermissionDenied
        assertFalse(f.runner.grantSetupPermissions(restrictedSettingsApply = true, includeBattery = true))

        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `setup permissions leave a live service list alone`() {
        // Rewriting the list would unbind a service that is already running, so a caller whose
        // service is live leaves that part out and keeps the switches untouched.
        val script = NavigationRecoveryScript.buildSetupPermissions(
            packageName = "com.h3nc4.hypergesture",
            restrictedSettingsApply = true,
            includeBattery = true,
            includeAccessibility = false,
        )

        assertFalse(script.contains("enabled_accessibility_services"))
        assertFalse(script.contains("accessibility_enabled"))
        assertTrue("the app-op still rides along", script.contains("ACCESS_RESTRICTED_SETTINGS"))
        assertTrue(script.contains("deviceidle whitelist"))
        assertTrue(script.endsWith("exit ${'$'}setup_failed"))
    }

    @Test
    fun `setup permissions can grant only the battery exemption`() = runBlocking {
        val f = Fixture(this)
        f.shell.result = CommandResult(exitCode = 0, output = "SETUP_GRANTS=1")

        assertTrue(
            f.runner.grantSetupPermissions(
                restrictedSettingsApply = false,
                includeBattery = true,
                includeAccessibility = false,
            ),
        )

        val script = f.shell.commands.single()
        assertFalse(script.contains("ACCESS_RESTRICTED_SETTINGS"))
        assertFalse(script.contains("enabled_accessibility_services"))
        assertTrue(script.contains("deviceidle whitelist +com.h3nc4.hypergesture"))
    }

    @Test
    fun `setup permissions still rewrite the service list by default`() {
        // The default is the full grant: every existing caller keeps what it had.
        val script = NavigationRecoveryScript.buildSetupPermissions(
            packageName = "com.h3nc4.hypergesture",
            restrictedSettingsApply = true,
            includeBattery = true,
        )

        assertTrue(script.contains("settings put secure enabled_accessibility_services"))
        assertTrue(script.contains("settings put secure accessibility_enabled 1 || setup_failed=1"))
    }

    @Test
    fun `grantSetupPermissions runs the setup script the flags ask for`() = runBlocking {
        val f = Fixture(this)
        f.shell.result = CommandResult(exitCode = 0, output = "noise\nSETUP_GRANTS=1\n")

        assertTrue(f.runner.grantSetupPermissions(restrictedSettingsApply = true, includeBattery = false))

        val script = f.shell.commands.single()
        assertTrue(script.contains("ACCESS_RESTRICTED_SETTINGS"))
        assertTrue(script.contains("settings put secure enabled_accessibility_services"))
        assertFalse("HyperOS battery is handled by hand before Shizuku", script.contains("deviceidle"))
    }

    @Test
    fun `grantSetupPermissions needs a successful exit and the positive marker`() = runBlocking {
        val f = Fixture(this)

        f.shell.result = CommandResult(exitCode = 0, output = "")
        assertFalse("a missing marker is not success", f.runner.grantSetupPermissions(true, false))

        f.shell.result = CommandResult(exitCode = 0, output = "SETUP_GRANTS=0")
        assertFalse(f.runner.grantSetupPermissions(true, false))

        f.shell.result = CommandResult(exitCode = 1, output = "SETUP_GRANTS=1")
        assertFalse("a non-zero exit fails even with the marker", f.runner.grantSetupPermissions(true, false))

        f.shell.result = CommandResult(exitCode = -1, output = "Timed out", timedOut = true)
        assertFalse(f.runner.grantSetupPermissions(true, false))

        f.shell.onExec = { throw IllegalStateException("shizuku died") }
        assertFalse(f.runner.grantSetupPermissions(true, false))
    }

    @Test
    fun `cancellation propagates out of the shell`() = runBlocking {
        val f = Fixture(this)
        val entered = CompletableDeferred<Unit>()
        f.shell.onExec = {
            entered.complete(Unit)
            awaitCancellation()
        }

        val job = async { f.runner.run(RecoveryTrigger.PREFERRED_HOME) }
        entered.await()
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
    }

    @Test
    fun `the delayed pass still probes after the watchdog may have reset the values`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = true)
        f.shell.onExec = { f.values(correct = true) }

        val job = f.runner.launch(RecoveryTrigger.PREFERRED_HOME, delayMs = 50)
        // The broadcast lands while the values are still right; the reset comes after it.
        delay(10)
        f.values(correct = false)
        job.join()

        assertEquals(1, f.shell.commands.size)
        assertEquals(RecoveryStatus.VERIFIED, f.store.records.last().status)
    }

    @Test
    fun `legacy write failures read as command failures`() {
        assertEquals(RecoveryStatus.COMMAND_FAILED, decodeRecoveryStatus("WRITE_FAILED"))
        assertEquals(RecoveryStatus.DISABLED, decodeRecoveryStatus(null))
        assertEquals(RecoveryStatus.NOT_VERIFIED, decodeRecoveryStatus("NOT_VERIFIED"))
        assertEquals(RecoveryStatus.DISABLED, decodeRecoveryStatus("something else"))
        assertNull(decodeRecoveryTrigger("something else"))
        assertEquals(RecoveryTrigger.PERIODIC, decodeRecoveryTrigger("PERIODIC"))
    }

    @Test
    fun `only the self-update action reaches the manifest receiver`() {
        assertTrue(shouldHandle("android.intent.action.MY_PACKAGE_REPLACED"))
        assertFalse(shouldHandle("android.intent.action.PACKAGE_ADDED"))
        assertFalse(shouldHandle("android.intent.action.PACKAGE_CHANGED"))
        assertFalse(shouldHandle("android.intent.action.PACKAGE_REMOVED"))
        assertFalse(shouldHandle("android.intent.action.PACKAGE_REPLACED"))
        assertFalse(shouldHandle("android.intent.action.ACTION_PREFERRED_ACTIVITY_CHANGED"))
        assertFalse(shouldHandle(null))
    }

    @Test
    fun `shell runner waits briefly when exitValue lags behind pipe EOF`() {
        val process = object : Process() {
            private var checks = 0
            override fun getOutputStream() = java.io.OutputStream.nullOutputStream()
            override fun getInputStream() = "SETUP_GRANTS=1\n".byteInputStream()
            override fun getErrorStream() = java.io.InputStream.nullInputStream()
            override fun waitFor() = 0
            override fun exitValue(): Int {
                checks++
                if (checks < 3) throw IllegalArgumentException("process hasn't exited")
                return 0
            }
            override fun destroy() = Unit
        }

        val result = ShizukuShellRunner().runProcess(process, timeoutSeconds = 2L)

        assertFalse(result.timedOut)
        assertEquals(0, result.exitCode)
        assertEquals("SETUP_GRANTS=1", result.output)
    }

    @Test
    fun `hideButtons writes navigation settings via Shizuku and verifies them even with recovery off`() = runBlocking {
        val f = Fixture(this)
        f.store.enabled = false
        f.hyperOs = true
        f.values(correct = false)
        f.shell.onExec = { f.values(correct = true) }

        val status = f.runner.hideButtons()

        assertEquals(RecoveryStatus.VERIFIED, status)
        assertEquals(1, f.shell.commands.size)
        assertTrue(f.shell.commands.single().contains("force_fsg_nav_bar 1"))
        assertTrue(f.shell.commands.single().contains("navigation_mode 2"))
        assertTrue(f.shell.commands.single().contains("use_gesture_version_three 1"))
    }

    @Test
    fun `hideButtons skips shell when navigation settings are already hidden`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = true)

        assertEquals(RecoveryStatus.VERIFIED, f.runner.hideButtons())
        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `hideButtons refuses when gestures are off or setup is incomplete`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = false)

        f.gesturesOn = false
        assertEquals(RecoveryStatus.GESTURES_OFF, f.runner.hideButtons())
        assertTrue(f.shell.commands.isEmpty())

        f.gesturesOn = true
        f.setupComplete = false
        assertEquals(RecoveryStatus.SETUP_INCOMPLETE, f.runner.hideButtons())
        assertTrue(f.shell.commands.isEmpty())
    }

    @Test
    fun `hideButtons reports Shizuku availability and command failures`() = runBlocking {
        val f = Fixture(this)
        f.values(correct = false)

        f.gateway.availability = ShizukuAvailability.BinderDown
        assertEquals(RecoveryStatus.SHIZUKU_UNAVAILABLE, f.runner.hideButtons())
        assertTrue(f.shell.commands.isEmpty())

        f.gateway.availability = ShizukuAvailability.PermissionDenied
        assertEquals(RecoveryStatus.PERMISSION_DENIED, f.runner.hideButtons())
        assertTrue(f.shell.commands.isEmpty())

        f.gateway.availability = ShizukuAvailability.Available
        f.shell.result = CommandResult(exitCode = 1, output = "denied")
        assertEquals(RecoveryStatus.COMMAND_FAILED, f.runner.hideButtons())
        assertEquals(1, f.shell.commands.size)
    }
}
