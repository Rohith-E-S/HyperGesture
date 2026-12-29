// Copyright (C) 2026  Henrique Almeida <me@h3nc4.com>
// Copyright (C) 2026  Victor Eduardo (@victoresidoro)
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

import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.TileService
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.h3nc4.hypergesture.R
import com.h3nc4.hypergesture.ui.theme.HyperGestureTheme
import com.h3nc4.hypergesture.update.UpdateViewModel

class MainActivity : ComponentActivity() {

    private var homeResetNonce by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android 15 draws edge to edge anyway, and without this the status bar keeps white
        // icons on the light theme, so the clock and battery vanish.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (intent.action == TileService.ACTION_QS_TILE_PREFERENCES) {
            homeResetNonce = 1
        }
        setContent {
            HyperGestureTheme { HyperGestureApp(homeResetNonce) { homeResetNonce = 0 } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == TileService.ACTION_QS_TILE_PREFERENCES) {
            homeResetNonce++
        }
    }
}

/** Every screen sits one level under home, so a list of them is the whole back stack. */
internal enum class Screen(@param:StringRes val title: Int) {
    HOME(R.string.app_name),
    ONBOARDING(R.string.section_setup),
    SETUP(R.string.section_setup),
    APP_SWITCHING(R.string.section_app_switch),
    CIRCLE_TO_SEARCH(R.string.section_circle_to_search),
    UPDATES(R.string.section_updates),
    GESTURE_SETTINGS(R.string.section_gestures),
    TROUBLESHOOTING(R.string.section_troubleshooting),
    ABOUT(R.string.section_about),
}

private val BackStackSaver = Saver<List<Screen>, ArrayList<String>>(
    save = { stack -> ArrayList(stack.map { it.name }) },
    restore = { names ->
        val restored = names.mapNotNull { runCatching { Screen.valueOf(it) }.getOrNull() }
        restored.ifEmpty { listOf(Screen.HOME) }
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HyperGestureApp(homeResetNonce: Int, onHomeResetConsumed: () -> Unit) {
    val model = rememberAppModel()
    // Held here rather than in Updates. The daily check runs on app open and home reads its result.
    val updates: UpdateViewModel = viewModel()
    LifecycleResumeEffect(updates) {
        updates.onResume()
        onPauseOrDispose {}
    }
    var routeInitialized by rememberSaveable { mutableStateOf(false) }
    var stack by rememberSaveable(stateSaver = BackStackSaver) { mutableStateOf(listOf(Screen.HOME)) }

    LaunchedEffect(homeResetNonce) {
        if (homeResetNonce > 0) {
            routeInitialized = true
            stack = listOf(Screen.HOME)
            onHomeResetConsumed()
        }
    }

    // Wait for both DataStore and the first device snapshot so returning users never see
    // a one-frame flash of onboarding on cold launch.
    LaunchedEffect(model.initialLoadDone, routeInitialized) {
        if (model.initialLoadDone && !routeInitialized) {
            stack = if (model.shouldShowOnboardingOnLaunch) {
                listOf(Screen.ONBOARDING)
            } else {
                listOf(Screen.HOME)
            }
            routeInitialized = true
        }
    }

    if (!routeInitialized) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        return
    }

    val screen = stack.last()
    val back = { stack = stack.dropLast(1) }
    val navigate: (Screen) -> Unit = { target ->
        if (stack.last() != target) stack = stack + target
    }

    if (screen == Screen.ONBOARDING) {
        // Test tags become resource ids, so the e2e suites select controls without matching text.
        Box(modifier = Modifier.semantics { testTagsAsResourceId = true }) {
            OnboardingScreen(
                model = model,
                canExitBack = stack.size > 1,
                onExitBack = back,
                onComplete = { stack = listOf(Screen.HOME) },
            )
        }
        return
    }

    BackHandler(enabled = stack.size > 1, onBack = back)

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var edgePreview by remember { mutableStateOf<EdgePreviewState?>(null) }

    Box(modifier = Modifier.fillMaxSize()) {
        // Test tags become resource ids, so the e2e suites select rows without matching text.
        Scaffold(
            modifier = Modifier
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .semantics { testTagsAsResourceId = true },
            topBar = {
                // Matches the walkthrough ground and shifts subtly once content scrolls beneath.
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(screen.title),
                            style = MaterialTheme.typography.titleLarge.copy(letterSpacing = (-0.25).sp),
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    scrollBehavior = scrollBehavior,
                    navigationIcon = {
                        if (screen != Screen.HOME) {
                            IconButton(onClick = back, modifier = Modifier.testTag(TestTags.NAV_BACK)) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_navigate_up),
                                )
                            }
                        }
                    },
                )
            },
            snackbarHost = { SnackbarHost(model.snackbar) },
        ) { padding ->
            // Keyed by screen. Each one opens at its top rather than at the previous scroll.
            key(screen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    if (screen == Screen.SETUP) {
                        // Setup owns its scroll area so its Shizuku / No Shizuku toggle floats pinned at top.
                        Box(
                            modifier = Modifier
                                .widthIn(max = CONTENT_MAX_WIDTH)
                                .fillMaxSize(),
                        ) {
                            SetupScreen(model) { navigate(Screen.ONBOARDING) }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .widthIn(max = CONTENT_MAX_WIDTH)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .padding(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            when (screen) {
                                Screen.HOME -> HomeScreen(model, updates, navigate)
                                Screen.ONBOARDING, Screen.SETUP -> Unit
                                Screen.APP_SWITCHING -> AppSwitchingScreen(model)
                                Screen.CIRCLE_TO_SEARCH -> CircleToSearchScreen(model)
                                Screen.UPDATES -> UpdatesScreen(updates, model.snackbar)
                                Screen.GESTURE_SETTINGS -> GestureSettingsScreen(
                                    model = model,
                                    onEdgePreviewChange = { edgePreview = it },
                                )
                                Screen.TROUBLESHOOTING -> TroubleshootingScreen(model)
                                Screen.ABOUT -> AboutScreen(model)
                            }
                        }
                    }
                }
            }
        }

        EdgeZonePreviewOverlay(state = edgePreview)
    }
}
