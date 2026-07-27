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

package com.android.systemui.statusbar.notification.row.ui.viewmodel

import android.graphics.drawable.Drawable
import com.android.compose.animation.scene.MutableSceneTransitionLayoutState
import com.android.systemui.statusbar.notification.collection.BundleIcon
import com.android.systemui.statusbar.notification.collection.BundleTitle
import kotlinx.coroutines.CoroutineScope

interface BundleHeaderViewModel {

    val titleText: BundleTitle

    val summaryText: String?

    val numberOfChildren: Int?

    val bundleIcon: BundleIcon

    val previewIcons: List<Drawable>

    var state: MutableSceneTransitionLayoutState?

    var composeScope: CoroutineScope?

    var backgroundDrawable: Drawable?

    val numberOfChildrenContentDescription: String

    val headerContentDescription: String

    var topRadius: Float

    var bottomRadius: Float

    var shouldShowBlur: Boolean

    var blurAlpha: Float

    fun onHeaderClicked()

    fun setExpansionState(isExpanded: Boolean)
}
