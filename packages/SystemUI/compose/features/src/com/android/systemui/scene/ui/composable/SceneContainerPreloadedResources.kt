/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.scene.ui.composable

import android.content.res.Resources
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import com.android.internal.policy.SystemBarUtils
import com.android.systemui.Flags
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.android.systemui.res.R
import com.android.systemui.scene.ui.viewmodel.SceneContainerPreloadedResourcesViewModel
import com.android.systemui.statusbar.notification.stack.ui.viewbinder.SharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.SharedNotificationContainerViewModel.ConfigurationBasedDimensions
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.SharedNotificationContainerViewModel.HorizontalPosition
import kotlin.math.max

/**
 * Provides an instance of [SceneContainerPreloadedResources] that can be used to preload resources
 * from a [Resources] instance and keep them cached in memory as to not take on the repeated
 * overhead or suffer from any lock contention related to loading resources.
 */
val LocalSceneContainerPreloadedResources =
    staticCompositionLocalOf<SceneContainerPreloadedResources> {
        error(
            "LocalSceneContainerPreloadedResources not set yet, please use WithSceneContainerPreloadedResources or associate LocalSceneContainerPreloadedResources with rememberSceneContainerPreloadedResources!"
        )
    }

/**
 * Defines interface for classes that can provide properties backed by preloaded resources.
 *
 * There is a problem in Android where all threads accessing resources from the [Resources] API have
 * to hold a lock/mutex that's global. This means that if resources are being accessed/read from
 * multiple background threads, the main thread might get blocked awaiting the release of the global
 * mutex (e.g. "lock contention"). Since Compose runs on the main thread, this can lead to long
 * frames and jank.
 *
 * [SceneContainerPreloadedResources] is a solution to minimize this where a certain collection of
 * resources can be loaded once, in a common ancestor and multiple child composable functions can
 * then access the preloaded resources without hitting the contentious lock in the [Resources] API.
 */
@Stable
interface SceneContainerPreloadedResources {

    /**
     * Whether the shade layout should be full width (true) or floating (false).
     *
     * In a floating layout, notifications and quick settings each take up only up to half the
     * screen width (whether they are shown at the same time or not). In a full width layout, they
     * can each be as wide as the entire screen.
     */
    val isFullWidthShade: Boolean

    /** The dimensions of the notifications shade. */
    val notificationsShadeDimens: ShadeContainerDimensions
        get() = error("notificationsShadeDimens requires unified_shade_dimensions flag")

    /** The dimensions of the Quick Settings shade. */
    val quickSettingsShadeDimens: ShadeContainerDimensions
        get() = error("quickSettingsShadeDimens requires unified_shade_dimensions flag")
}

/**
 * Returns a remembered [SceneContainerPreloadedResources] that will preload all of its resources
 * just once, each time that the resources change.
 */
@Composable
fun rememberSceneContainerPreloadedResources(): SceneContainerPreloadedResources {
    val resources: Resources = LocalResources.current

    val isFullWidthShade by
        rememberUpdatedState(resources.getBoolean(R.bool.config_isFullWidthShade))

    return remember {
        object : SceneContainerPreloadedResources {
            override val isFullWidthShade: Boolean
                get() = isFullWidthShade
        }
    }
}

/**
 * Convenience wrapper around the [LocalSceneContainerPreloadedResources] composition local.
 *
 * Code in [content] can access preloaded resources via [LocalSceneContainerPreloadedResources].
 */
@Composable
fun WithSceneContainerPreloadedResources(
    viewModel: SceneContainerPreloadedResourcesViewModel,
    sharedNotificationContainerBinderNotifier: SharedNotificationContainerBinderNotifier,
    content: @Composable () -> Unit,
) {
    if (!Flags.unifiedShadeDimensions()) {
        CompositionLocalProvider(
            LocalSceneContainerPreloadedResources provides
                rememberSceneContainerPreloadedResources(),
            content,
        )
        return
    }

    val cachedResources = rememberSceneContainerPreloadedResourcesWithShadeDimensions(viewModel)

    with(cachedResources.notificationsShadeDimens) {
        sharedNotificationContainerBinderNotifier.NotifyShadeContainerDimensionsChanged(
            horizontalAlignment = horizontalAlignment,
            width = width,
            margins = margins,
            contentPaddingBottom = contentPaddingBottom,
        )
    }

    CompositionLocalProvider(
        LocalSceneContainerPreloadedResources provides cachedResources,
        content,
    )
}

/**
 * Calculates the preloaded resources object, and caches (i.e. `remember`s) it as long as all the
 * inputs for the calculation are unchanged. In practice, this means recalculations will only occur
 * on configuration changes (such as device rotation or unfolding) and shade mode changes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun rememberSceneContainerPreloadedResourcesWithShadeDimensions(
    viewModel: SceneContainerPreloadedResourcesViewModel
): SceneContainerPreloadedResources {
    val resources = LocalResources.current
    val density = LocalDensity.current
    val screenWidth = LocalWindowInfo.current.containerDpSize.width
    val layoutDirection = LocalLayoutDirection.current
    val displayCutoutTop = LocalDisplayCutout.current()
    val statusBarHeight = SystemBarUtils.getStatusBarHeight(LocalContext.current)

    val windowInsets =
        WindowInsets.navigationBarsIgnoringVisibility
            .union(WindowInsets.displayCutout)
            // TODO(b/537701051): This is a workaround; the cutout should be included in the above
            //  insets.
            .union(WindowInsets(top = max(statusBarHeight, displayCutoutTop.height)))
            .asPaddingValues()
    // Passing the insets separately ensures invalidation when they change. For some reason, passing
    // in the WindowInsets/PaddingValues object doesn't invalidate reliably.
    val windowInsetStart = windowInsets.calculateStartPadding(layoutDirection)
    val windowInsetTop = windowInsets.calculateTopPadding()
    val windowInsetEnd = windowInsets.calculateEndPadding(layoutDirection)
    val windowInsetBottom = windowInsets.calculateBottomPadding()

    val isFullWidth = viewModel.isFullWidthShade
    val shadeMode = viewModel.shadeMode

    return remember(
        resources,
        density,
        screenWidth,
        windowInsetStart,
        windowInsetTop,
        windowInsetEnd,
        windowInsetBottom,
        isFullWidth,
        shadeMode,
    ) {
        calculatePreloadedResources(
            resources = resources,
            density = density,
            screenWidth = screenWidth,
            windowInsetStart = windowInsetStart,
            windowInsetTop = windowInsetTop,
            windowInsetEnd = windowInsetEnd,
            windowInsetBottom = windowInsetBottom,
            isFullWidthShade = isFullWidth,
            shadeMode = shadeMode,
        )
    }
}

/**
 * Notifies the listener that the dimensions of the notifications shade container have changed.
 *
 * Multiple calls with the same parameters will only result in a single notification to listeners.
 *
 * Listeners are guaranteed to be notified synchronously after the end of a successful
 * recomposition.
 */
@Composable
@VisibleForTesting
internal fun SharedNotificationContainerBinderNotifier.NotifyShadeContainerDimensionsChanged(
    horizontalAlignment: Alignment.Horizontal,
    width: Dp,
    margins: PaddingValues,
    contentPaddingBottom: Dp,
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current

    SideEffect {
        with(density) {
            val widthPx = width.roundToPx()
            cachedNotificationContainerDimensions.value =
                ConfigurationBasedDimensions(
                    horizontalPosition =
                        when (horizontalAlignment) {
                            Alignment.Start -> HorizontalPosition.EdgeToMiddle(maxWidth = widthPx)
                            Alignment.End -> HorizontalPosition.MiddleToEdge(maxWidth = widthPx)
                            else -> HorizontalPosition.EdgeToEdge
                        },
                    marginStart = margins.calculateStartPadding(layoutDirection).roundToPx(),
                    marginTop = 0, // y position of the NSSL in the window needs to be 0.
                    marginEnd = margins.calculateEndPadding(layoutDirection).roundToPx(),
                    // NSSL's marginBottom includes both the bottom margin and padding.
                    marginBottom =
                        (margins.calculateBottomPadding() + contentPaddingBottom).roundToPx(),
                )
        }
    }
}
