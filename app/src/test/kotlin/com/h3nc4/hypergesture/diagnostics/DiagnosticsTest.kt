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
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License for
// more details.
//
// You should have received a copy of the GNU General Public License
// along with this program.  If not, see <https://www.gnu.org/licenses/>.

package com.h3nc4.hypergesture.diagnostics

import com.h3nc4.hypergesture.navigation.NavigationMode
import com.h3nc4.hypergesture.navigation.RecoveryState
import com.h3nc4.hypergesture.ui.Assistant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {

    @Test
    fun `empty is a cheap placeholder with unknown typed failure kinds`() {
        val diagnostics = Diagnostics.empty()

        assertEquals(NavigationMode.UNKNOWN, diagnostics.navigationMode)
        assertEquals(ServiceStatus.OFF, diagnostics.serviceStatus)
        assertFalse(diagnostics.accessibilityServiceEnabled)
        assertFalse(diagnostics.accessibilityServiceRunning)
        assertFalse(diagnostics.navigationIntegrationAvailable)
        assertNull(diagnostics.lastAppSwitchFailureKind)
        assertNull(diagnostics.lastCircleToSearchFailureKind)
        assertNull(diagnostics.lastAppSwitchFailure)
        assertNull(diagnostics.lastCircleToSearchFailure)
        assertNull(diagnostics.lastRecordedFailure)
        assertTrue(diagnostics.failedOverlayEdges.isEmpty())
    }

    @Test
    fun `report names typed failure kinds only when present`() {
        val withKinds = Diagnostics.empty().copy(
            lastAppSwitchFailure = "app switch: usage access missing",
            lastAppSwitchFailureKind = FailureKind.USAGE_ACCESS,
            lastCircleToSearchFailure = "no assistant configured",
            lastCircleToSearchFailureKind = FailureKind.ASSISTANT,
        )
        val report = DiagnosticReport.format(
            diagnostics = withKinds,
            recoveryState = RecoveryState(),
            usageAccess = false,
            assistant = Assistant.UNKNOWN,
            batteryUnrestricted = false,
        )

        assertTrue(report.contains("- **Last App Switch Failure Kind:** USAGE_ACCESS"))
        assertTrue(report.contains("- **Last Circle to Search Failure Kind:** ASSISTANT"))

        val withoutKinds = DiagnosticReport.format(
            diagnostics = Diagnostics.empty(),
            recoveryState = RecoveryState(),
            usageAccess = false,
            assistant = Assistant.UNKNOWN,
            batteryUnrestricted = false,
        )
        assertFalse(withoutKinds.contains("Failure Kind"))
    }
}
