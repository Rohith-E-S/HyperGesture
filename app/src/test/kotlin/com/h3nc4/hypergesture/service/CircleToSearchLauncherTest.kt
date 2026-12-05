package com.h3nc4.hypergesture.service

import android.os.IBinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CircleToSearchLauncherTest {

    private val hardcodedCode = IBinder.FIRST_CALL_TRANSACTION + 2

    @Test
    fun `reflected code wins on a proven SDK`() {
        assertEquals(7, CircleToSearchLauncher.resolveTransactionCode(sdkInt = 36, reflectedCode = 7))
    }

    @Test
    fun `reflected code wins on an unproven newer SDK`() {
        assertEquals(7, CircleToSearchLauncher.resolveTransactionCode(sdkInt = 37, reflectedCode = 7))
        assertEquals(9, CircleToSearchLauncher.resolveTransactionCode(sdkInt = 38, reflectedCode = 9))
    }

    @Test
    fun `hardcoded code is the fallback through API 36`() {
        assertEquals(hardcodedCode, CircleToSearchLauncher.resolveTransactionCode(sdkInt = 30, reflectedCode = null))
        assertEquals(hardcodedCode, CircleToSearchLauncher.resolveTransactionCode(sdkInt = 36, reflectedCode = null))
    }

    @Test
    fun `no code on newer SDKs without reflection`() {
        assertNull(CircleToSearchLauncher.resolveTransactionCode(sdkInt = 37, reflectedCode = null))
        assertNull(CircleToSearchLauncher.resolveTransactionCode(sdkInt = 38, reflectedCode = null))
    }

    @Test
    fun `invalid reflected code falls back to the SDK gate`() {
        assertEquals(hardcodedCode, CircleToSearchLauncher.resolveTransactionCode(sdkInt = 36, reflectedCode = 0))
        assertNull(CircleToSearchLauncher.resolveTransactionCode(sdkInt = 37, reflectedCode = 0))
        assertNull(CircleToSearchLauncher.resolveTransactionCode(sdkInt = 37, reflectedCode = -1))
    }
}
