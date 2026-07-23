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

package com.android.systemui.scene.ui.composable

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

/**
 * A collection of Composables to access the current dimensions of the shade containers
 * (notifications and Quick Settings).
 *
 * These are merely convenience wrappers around [LocalSceneContainerPreloadedResources].
 */
object ShadeDimens {
    private val current: SceneContainerPreloadedResources
        @Composable @ReadOnlyComposable get() = LocalSceneContainerPreloadedResources.current

    val IsFullWidth: Boolean
        @Composable @ReadOnlyComposable get() = current.isFullWidthShade

    val Notifications: ShadeContainerDimensions
        @Composable @ReadOnlyComposable get() = current.notificationsShadeDimens

    val QuickSettings: ShadeContainerDimensions
        @Composable @ReadOnlyComposable get() = current.quickSettingsShadeDimens
}
