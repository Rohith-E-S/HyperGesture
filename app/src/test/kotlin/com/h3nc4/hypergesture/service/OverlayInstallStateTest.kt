package com.h3nc4.hypergesture.service

import com.h3nc4.hypergesture.gesture.ScreenEdge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayInstallStateTest {

    @Test
    fun `missing bottom strip is a partial install, not installed`() {
        val state = OverlayInstallState()
        state.reset(setOf(ScreenEdge.LEFT, ScreenEdge.RIGHT, ScreenEdge.BOTTOM))
        state.recordInstalled(ScreenEdge.LEFT)
        state.recordInstalled(ScreenEdge.RIGHT)
        state.recordFailed(ScreenEdge.BOTTOM)

        assertFalse(state.isFullyInstalled())
        assertEquals(setOf(ScreenEdge.LEFT, ScreenEdge.RIGHT), state.installedEdges())
        assertEquals(setOf(ScreenEdge.BOTTOM), state.failedEdges())
        assertEquals(setOf(ScreenEdge.LEFT, ScreenEdge.RIGHT, ScreenEdge.BOTTOM), state.expectedEdges())
    }

    @Test
    fun `every expected strip installed is fully installed`() {
        val state = OverlayInstallState()
        state.reset(setOf(ScreenEdge.LEFT, ScreenEdge.BOTTOM))
        state.recordInstalled(ScreenEdge.LEFT)
        state.recordInstalled(ScreenEdge.BOTTOM)

        assertTrue(state.isFullyInstalled())
        assertEquals(emptySet<ScreenEdge>(), state.failedEdges())
    }

    @Test
    fun `bottom only is fully installed when side edges are disabled`() {
        val state = OverlayInstallState()
        state.reset(setOf(ScreenEdge.BOTTOM))
        state.recordInstalled(ScreenEdge.BOTTOM)

        assertTrue(state.isFullyInstalled())
    }

    @Test
    fun `a later outcome replaces the earlier one for an edge`() {
        val state = OverlayInstallState()
        state.reset(setOf(ScreenEdge.BOTTOM))
        state.recordFailed(ScreenEdge.BOTTOM)
        state.recordInstalled(ScreenEdge.BOTTOM)

        assertTrue(state.isFullyInstalled())
        assertEquals(emptySet<ScreenEdge>(), state.failedEdges())

        state.recordFailed(ScreenEdge.BOTTOM)

        assertFalse(state.isFullyInstalled())
        assertEquals(emptySet<ScreenEdge>(), state.installedEdges())
        assertEquals(setOf(ScreenEdge.BOTTOM), state.failedEdges())
    }

    @Test
    fun `reset and clear drop previous outcomes`() {
        val state = OverlayInstallState()
        state.reset(setOf(ScreenEdge.LEFT, ScreenEdge.BOTTOM))
        state.recordFailed(ScreenEdge.BOTTOM)

        state.reset(setOf(ScreenEdge.BOTTOM))

        assertEquals(setOf(ScreenEdge.BOTTOM), state.expectedEdges())
        assertEquals(emptySet<ScreenEdge>(), state.installedEdges())
        assertEquals(emptySet<ScreenEdge>(), state.failedEdges())
        assertFalse(state.isFullyInstalled())

        state.recordInstalled(ScreenEdge.BOTTOM)
        state.clear()

        assertEquals(emptySet<ScreenEdge>(), state.expectedEdges())
        assertEquals(emptySet<ScreenEdge>(), state.installedEdges())
        assertFalse(state.isFullyInstalled())
    }
}
