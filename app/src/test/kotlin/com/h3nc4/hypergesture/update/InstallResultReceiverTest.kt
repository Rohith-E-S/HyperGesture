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

import android.content.Intent
import android.content.pm.PackageInstaller
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InstallResultReceiverTest {

    private val receiver = InstallResultReceiver()

    @Before
    fun resetInstallEvents() {
        InstallEvents.reset()
    }

    @After
    fun tearDown() {
        InstallEvents.reset()
    }

    @Test
    fun `a successful install is emitted as installed`() {
        receiver.onReceive(
            RuntimeEnvironment.getApplication(),
            statusIntent(PackageInstaller.STATUS_SUCCESS),
        )

        assertEquals(InstallOutcome.Installed, InstallEvents.pending.value?.outcome)
    }

    @Test
    fun `an aborted install is emitted as declined`() {
        receiver.onReceive(
            RuntimeEnvironment.getApplication(),
            statusIntent(PackageInstaller.STATUS_FAILURE_ABORTED),
        )

        assertEquals(InstallOutcome.Declined, InstallEvents.pending.value?.outcome)
    }

    @Test
    fun `a pending user action with no confirmation screen fails`() {
        val status = PackageInstaller.STATUS_PENDING_USER_ACTION
        receiver.onReceive(RuntimeEnvironment.getApplication(), statusIntent(status))

        val outcome = InstallEvents.pending.value?.outcome
        assertTrue(outcome is InstallOutcome.Failed)
        assertEquals(InstallOutcome.Failed(status, "no confirmation screen"), outcome)
    }

    private fun statusIntent(status: Int) = Intent().putExtra(PackageInstaller.EXTRA_STATUS, status)
}
