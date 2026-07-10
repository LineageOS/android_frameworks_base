/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.apps.apppicker.ui.compose

import android.graphics.drawable.Drawable
import android.util.Log
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.android.systemui.apps.apppicker.R
import com.android.systemui.apps.apppicker.shared.model.AppModel
import com.android.systemui.apps.apppicker.shared.model.AppShortcutModel
import com.android.systemui.apps.apppicker.shared.model.ComponentName
import com.android.systemui.apps.apppicker.ui.viewmodel.AppPickerViewModel
import com.android.systemui.apps.apppicker.ui.viewmodel.AppShortcutListViewModel
import com.android.systemui.lifecycle.rememberViewModel
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.DurationUnit

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AppPickerScreen(
    modifier: Modifier = Modifier,
    onAppOrShortcutSelected: (packageName: String, className: String?, shortcutId: String?) -> Unit,
    onCloseActivity: () -> Unit,
    appPickerViewModelFactory: AppPickerViewModel.Factory,
    appShortcutListViewModelFactory: AppShortcutListViewModel.Factory,
) {
    val viewModel =
        rememberViewModel("AppPickerScreen-viewModel") { appPickerViewModelFactory.create() }
    val navController = rememberNavController()
    val apps = viewModel.appList
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(text = stringResource(R.string.app_launch_quick_affordance_picker_title))
                },
                navigationIcon = {
                    AppPickerNavigationIcon(
                        currentRoute = currentRoute,
                        onBack = { navController.popBackStack() },
                        onClose = onCloseActivity,
                    )
                },
            )
        }
    ) { paddingValues ->
        SharedTransitionLayout(
            modifier =
                modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(paddingValues)
        ) {
            CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                NavHost(navController = navController, startDestination = RouteAppList) {
                    appListScreen(
                        apps = apps,
                        loadIcon = { appModel ->
                            viewModel.loadAppIcon(appModel.launcherActivityInfo)
                        },
                        onShowAppShortcuts = { app ->
                            navController.navigate(
                                shortcutListRoute(
                                    packageName = app.componentName.packageName,
                                    className = app.componentName.className ?: "",
                                )
                            )
                        },
                        onAppSelected = onAppOrShortcutSelected,
                    )
                    appShortcutListScreen(
                        factory = appShortcutListViewModelFactory,
                        onError = { navController.popBackStack() },
                        onAppOrShortcutSelected = onAppOrShortcutSelected,
                    )
                }
            }
        }
    }
}

@Composable
private fun AppPickerNavigationIcon(
    modifier: Modifier = Modifier,
    currentRoute: String?,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    if (currentRoute?.startsWith(RouteShortcutList) == true) {
        IconButton(modifier = modifier, onClick = onBack) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription =
                    stringResource(R.string.accessibility_app_launch_quick_affordance_picker_back),
            )
        }
    } else {
        IconButton(modifier = modifier, onClick = onClose) {
            Icon(
                Icons.Default.Close,
                contentDescription =
                    stringResource(R.string.accessibility_app_launch_quick_affordance_picker_close),
            )
        }
    }
}

@Composable
private fun AppListScreenLayout(
    modifier: Modifier = Modifier,
    instructionText: String,
    instructionAlpha: Float = 1f,
    content: @Composable () -> Unit,
) {
    Column(modifier = modifier.padding(16.dp)) {
        Text(
            text = instructionText,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(16.dp).graphicsLayer { alpha = instructionAlpha },
        )
        Box(modifier = Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun AppListScreen(
    modifier: Modifier = Modifier,
    apps: List<AppModel>,
    loadIcon: suspend (AppModel) -> Drawable?,
    onAppClick: (AppModel) -> Unit,
    onShowAppShortcuts: (AppModel) -> Unit,
) {
    AppListScreenLayout(
        modifier = modifier,
        instructionText =
            stringResource(R.string.app_launch_quick_affordance_picker_app_instructions),
    ) {
        AppListContent(
            modifier = Modifier.fillMaxWidth(),
            apps = apps,
            loadIcon = loadIcon,
            onAppClick = onAppClick,
            onShowShortcuts = onShowAppShortcuts,
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun AppShortcutListScreen(
    modifier: Modifier = Modifier,
    app: AppModel,
    viewModel: AppShortcutListViewModel,
    loadAppIcon: suspend (AppModel) -> Drawable?,
    loadShortcutIcon: suspend (AppShortcutModel) -> Drawable?,
    onAppOrShortcutSelected: (packageName: String, className: String?, shortcutId: String?) -> Unit,
    animatedVisibilityScope: AnimatedVisibilityScope,
) {
    val shortcuts = viewModel.shortcuts
    val transition = animatedVisibilityScope.transition
    val nonSharedAlpha by
        transition.animateFloat(
            transitionSpec = {
                tween(durationMillis = FastExitDuration.toInt(DurationUnit.MILLISECONDS))
            },
            label = "nonSharedAlpha",
        ) { state ->
            if (state == EnterExitState.Visible) 1f else 0f
        }

    AppListScreenLayout(
        modifier = modifier,
        instructionText =
            stringResource(R.string.app_launch_quick_affordance_picker_shortcut_instructions),
        instructionAlpha = nonSharedAlpha,
    ) {
        AppShortcutListContent(
            modifier = Modifier.fillMaxWidth(),
            app = app,
            shortcuts = shortcuts ?: emptyList(),
            loadAppIcon = loadAppIcon,
            loadShortcutIcon = loadShortcutIcon,
            onShortcutClick = { shortcut ->
                onAppOrShortcutSelected(
                    app.componentName.packageName,
                    app.componentName.className,
                    shortcut.shortcutId,
                )
            },
            onAppClick = { appItem ->
                onAppOrShortcutSelected(
                    appItem.componentName.packageName,
                    appItem.componentName.className,
                    null,
                )
            },
            nonSharedAlpha = nonSharedAlpha,
        )
    }
}

private fun NavGraphBuilder.appListScreen(
    apps: List<AppModel>,
    loadIcon: suspend (AppModel) -> Drawable?,
    onShowAppShortcuts: (AppModel) -> Unit,
    onAppSelected: (packageName: String, className: String?, shortcutId: String?) -> Unit,
) {
    composable(
        route = RouteAppList,
        exitTransition = { fadeOut(tween(InstantDuration.toInt(DurationUnit.MILLISECONDS))) },
        popEnterTransition = {
            fadeIn(tween(ScreenTransitionDuration.toInt(DurationUnit.MILLISECONDS)))
        },
    ) {
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            AppListScreen(
                apps = apps,
                loadIcon = loadIcon,
                onAppClick = { app ->
                    onAppSelected(app.componentName.packageName, app.componentName.className, null)
                },
                onShowAppShortcuts = onShowAppShortcuts,
            )
        }
    }
}

private fun NavGraphBuilder.appShortcutListScreen(
    factory: AppShortcutListViewModel.Factory,
    onError: () -> Unit,
    onAppOrShortcutSelected: (packageName: String, className: String?, shortcutId: String?) -> Unit,
) {
    composable(
        route = "$RouteShortcutList/{$NavArgumentPackageName}/{$NavArgumentClassName}",
        arguments =
            listOf(
                navArgument(NavArgumentPackageName) { type = NavType.StringType },
                navArgument(NavArgumentClassName) { type = NavType.StringType },
            ),
        enterTransition = {
            fadeIn(tween(ScreenTransitionDuration.toInt(DurationUnit.MILLISECONDS)))
        },
        exitTransition = {
            fadeOut(tween(ScreenTransitionDuration.toInt(DurationUnit.MILLISECONDS)))
        },
        popEnterTransition = {
            fadeIn(tween(ScreenTransitionDuration.toInt(DurationUnit.MILLISECONDS)))
        },
        popExitTransition = { fadeOut(tween(FastExitDuration.toInt(DurationUnit.MILLISECONDS))) },
    ) { backStackEntry ->
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            val packageName = backStackEntry.arguments?.getString(NavArgumentPackageName) ?: ""
            val className = backStackEntry.arguments?.getString(NavArgumentClassName) ?: ""
            val componentName = ComponentName(packageName, className)
            val viewModel =
                rememberViewModel("AppShortcutListViewModel") { factory.create(componentName) }
            val app = viewModel.app
            if (app != null) {
                AppShortcutListScreen(
                    app = app,
                    viewModel = viewModel,
                    loadAppIcon = { appModel ->
                        viewModel.loadAppIcon(appModel.launcherActivityInfo)
                    },
                    loadShortcutIcon = { shortcutModel ->
                        viewModel.loadShortcutIcon(shortcutModel.shortcutInfo)
                    },
                    onAppOrShortcutSelected = onAppOrShortcutSelected,
                    animatedVisibilityScope = this,
                )
            } else {
                Log.e("AppPickerShortcutList", "App not found: $packageName/$className")
                onError()
            }
        }
    }
}

private const val RouteAppList = "app_list"
private const val RouteShortcutList = "shortcut_list"
private const val NavArgumentPackageName = "packageName"
private const val NavArgumentClassName = "className"

private val ScreenTransitionDuration = 300.milliseconds
internal val SharedElementDuration = 150.milliseconds
private val FastExitDuration = 100.milliseconds
private val InstantDuration = 0.milliseconds

private fun shortcutListRoute(packageName: String, className: String): String {
    return "$RouteShortcutList/$packageName/$className"
}
