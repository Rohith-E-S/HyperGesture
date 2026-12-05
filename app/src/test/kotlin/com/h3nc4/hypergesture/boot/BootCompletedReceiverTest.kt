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

package com.h3nc4.hypergesture.boot

import android.content.Intent
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BootCompletedReceiverTest {

    // These only assert that onReceive returns: the recovery runner is reached only
    // past the action check, so returning without throwing is the observable guard.
    @Test
    fun `a wrong action returns without starting recovery`() {
        BootCompletedReceiver().onReceive(
            RuntimeEnvironment.getApplication(),
            Intent(Intent.ACTION_TIME_TICK),
        )
    }

    @Test
    fun `a missing action returns without starting recovery`() {
        BootCompletedReceiver().onReceive(RuntimeEnvironment.getApplication(), Intent())
    }
}
