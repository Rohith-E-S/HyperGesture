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

package com.h3nc4.hypergesture.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.h3nc4.hypergesture.MemoryDataStore
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.settings.GestureSettingsRepository
import com.h3nc4.hypergesture.setup.SetupStateRepository
import com.h3nc4.hypergesture.ui.theme.HyperGestureTheme
import com.h3nc4.hypergesture.update.UpdateViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UiScreensTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val modelScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val viewModelStore = ViewModelStore()

    @After
    fun tearDown() {
        // Clears UpdateViewModel so its InstallEvents collector cannot leak into later tests.
        viewModelStore.clear()
        modelScope.cancel()
    }

    private fun createUpdateViewModel(): UpdateViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = UpdateViewModel(rule.activity.application) as T
        }
        return ViewModelProvider(viewModelStore, factory)[UpdateViewModel::class.java]
    }

    private fun createModel(): AppModel = AppModel(
        context = rule.activity.applicationContext,
        settings = GestureSettingsRepository(MemoryDataStore()),
        setupState = SetupStateRepository(MemoryDataStore()),
        scope = modelScope,
    )

    @Test
    fun updatesScreenShowsObtainiumCardAndFiresActions() {
        val updates = createUpdateViewModel()
        val repoUrl = rule.activity.getString(R.string.url_repository)
        val clipboard = rule.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.clearPrimaryClip()

        rule.setContent {
            HyperGestureTheme {
                val snackbar = remember { SnackbarHostState() }
                Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
                    Box(Modifier.padding(padding)) {
                        UpdatesScreen(updates = updates, snackbar = snackbar)
                    }
                }
            }
        }

        rule.onNodeWithTag(TestTags.SCREEN_UPDATES).assertIsDisplayed()
        rule.onNodeWithText(rule.activity.getString(R.string.update_obtainium_title)).assertIsDisplayed()
        rule.onNodeWithText(repoUrl).assertIsDisplayed()

        rule.onNodeWithText(rule.activity.getString(R.string.action_copy_url)).performClick()
        rule.waitForIdle()
        assertEquals(repoUrl, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        rule.onNodeWithText(rule.activity.getString(R.string.snackbar_repo_url_copied)).assertIsDisplayed()

        rule.onNodeWithText(rule.activity.getString(R.string.update_obtainium_add)).performClick()
        rule.waitForIdle()
        val launched = shadowOf(rule.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, launched?.action)
        assertEquals(ObtainiumDeepLink.addUrl(repoUrl), launched?.dataString)
    }

    @Test
    fun setupScreenDefaultsToShizukuAndSwitchesToManualTab() {
        val model = createModel()
        val shizukuTab = rule.activity.getString(R.string.setup_tab_shizuku)
        val manualTab = rule.activity.getString(R.string.setup_tab_manual)

        rule.setContent {
            HyperGestureTheme {
                SetupScreen(model = model, onOpenGuide = {})
            }
        }

        rule.onNodeWithText(shizukuTab).assertIsSelected()
        rule.onNodeWithText(manualTab).assertIsNotSelected()

        rule.onNodeWithText(manualTab).performClick()
        rule.waitForIdle()

        rule.onNodeWithText(manualTab).assertIsSelected()
        rule.onNodeWithText(shizukuTab).assertIsNotSelected()
        rule.onNodeWithText(rule.activity.getString(R.string.onboarding_no_shizuku_warning_title))
            .assertIsDisplayed()
    }

    @Test
    fun onboardingScreenRendersWelcomeAndNavigatesSteps() {
        val model = createModel()
        var completed = false

        rule.setContent {
            HyperGestureTheme {
                OnboardingScreen(
                    model = model,
                    canExitBack = false,
                    onExitBack = {},
                    onComplete = { completed = true },
                )
            }
        }

        rule.onNodeWithText(rule.activity.getString(R.string.onboarding_welcome_title_generic))
            .assertIsDisplayed()
        rule.onNodeWithText(rule.activity.getString(R.string.onboarding_get_started))
            .assertIsDisplayed()

        rule.onNodeWithTag(TestTags.ONBOARDING_PRIMARY).performClick()
        rule.waitForIdle()

        rule.onNodeWithText(rule.activity.getString(R.string.onboarding_enable_title))
            .assertIsDisplayed()

        rule.onNodeWithTag(TestTags.NAV_BACK).performClick()
        rule.waitForIdle()

        rule.onNodeWithText(rule.activity.getString(R.string.onboarding_get_started))
            .assertIsDisplayed()

        rule.onNodeWithTag(TestTags.ONBOARDING_SKIP).performClick()
        rule.waitForIdle()
        assertTrue(completed)
    }

    @Test
    fun onboardingScreenAdvancesFromManualEnableToFinish() {
        val model = createModel()
        var completed = false

        rule.setContent {
            HyperGestureTheme {
                OnboardingScreen(
                    model = model,
                    canExitBack = false,
                    onExitBack = {},
                    onComplete = { completed = true },
                )
            }
        }

        // Welcome -> Enable
        rule.onNodeWithTag(TestTags.ONBOARDING_PRIMARY).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(rule.activity.getString(R.string.onboarding_enable_title))
            .assertIsDisplayed()

        // Enable (manual) -> Keep running
        rule.onNodeWithTag(TestTags.ONBOARDING_SECONDARY).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(rule.activity.getString(R.string.onboarding_keep_running_title_generic))
            .assertIsDisplayed()

        // Keep running -> Finish
        rule.onNodeWithTag(TestTags.ONBOARDING_PRIMARY).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(rule.activity.getString(R.string.onboarding_finish_title_skipped))
            .assertIsDisplayed()

        // Finish -> Complete
        rule.onNodeWithTag(TestTags.ONBOARDING_PRIMARY).performClick()
        rule.waitForIdle()
        assertTrue(completed)
    }
}
