package com.h3nc4.hypergesture.service

import com.h3nc4.hypergesture.gesture.GestureConfiguration
import com.h3nc4.hypergesture.gesture.PlatformDefaults
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayReinstallSkipTest {

    private val geometry = ScreenGeometry(
        widthPx = 1080,
        heightPx = 2400,
        density = 3f,
        navLeftPx = 0,
        navRightPx = 0,
        navBottomPx = 48,
    )

    private fun shouldSkip(
        last: GestureConfiguration?,
        new: GestureConfiguration,
        lastGeometry: ScreenGeometry? = geometry,
        newGeometry: ScreenGeometry = geometry,
        complete: Boolean = true,
    ): Boolean = shouldSkipOverlayInstall(
        lastConfiguration = last,
        lastGeometry = lastGeometry,
        newConfiguration = new,
        newGeometry = newGeometry,
        lastInstallComplete = complete,
    )

    @Test
    fun `unchanged configuration and geometry skip the rebuild`() {
        val configuration = GestureConfiguration()
        assertTrue(shouldSkip(configuration, configuration.copy()))
    }

    @Test
    fun `haptics only change skips because it applies live`() {
        val last = GestureConfiguration(hapticFeedbackEnabled = true)
        val new = GestureConfiguration(hapticFeedbackEnabled = false)
        assertTrue(shouldSkip(last, new))
        assertTrue(shouldSkip(new, last))
    }

    @Test
    fun `platform defaults change rebuilds`() {
        val last = GestureConfiguration()
        val new = GestureConfiguration(platform = PlatformDefaults(longPressTimeoutMs = 500L))
        assertFalse(shouldSkip(last, new))
    }

    @Test
    fun `edge width change rebuilds`() {
        val last = GestureConfiguration()
        assertFalse(shouldSkip(last, last.copy(edgeWidthDp = 24f)))
        assertFalse(shouldSkip(last, last.copy(leftEdgeWidthDp = 16f)))
        assertFalse(shouldSkip(last, last.copy(rightEdgeWidthDp = 32f)))
        assertFalse(shouldSkip(last, last.copy(keyboardAwareSideStripsEnabled = false)))
    }

    @Test
    fun `geometry change rebuilds`() {
        val configuration = GestureConfiguration()
        assertFalse(
            shouldSkip(
                configuration,
                configuration.copy(),
                newGeometry = geometry.copy(widthPx = 2400, heightPx = 1080),
            ),
        )
    }

    @Test
    fun `no previous install never skips`() {
        assertFalse(shouldSkip(null, GestureConfiguration()))
        assertFalse(shouldSkip(GestureConfiguration(), GestureConfiguration(), lastGeometry = null))
    }

    @Test
    fun `partial last install never skips so a retry can happen`() {
        val configuration = GestureConfiguration()
        assertFalse(shouldSkip(configuration, configuration.copy(), complete = false))
    }
}
