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

package com.android.systemui.shade.ui.composable

import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.android.compose.animation.scene.ContentScope
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.LowestZIndexContentPicker
import com.android.compose.modifiers.thenIf
import com.android.systemui.res.R
import com.android.systemui.shade.ui.ShadeColors
import com.android.systemui.shade.ui.composable.OverlayScrim.Colors
import com.android.systemui.shade.ui.composable.OverlayScrim.Elements
import platform.test.motion.compose.values.MotionTestValueKey
import platform.test.motion.compose.values.motionTestValues

/** Renders a semi-transparent full-screen background scrim for an overlay. */
@Composable
fun ContentScope.OverlayScrim(
    // When false, this scrim only acts as an invisible click-target.
    showBackgroundColor: Boolean,
    onClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val closeOverlayActionLabel = stringResource(R.string.accessibility_close_overlay_action)
    val closeOverlayBoundingBoxDescription =
        stringResource(R.string.accessibility_close_overlay_box_description)

    val scrimBackgroundColor = Colors.ScrimBackground
    Spacer(
        modifier =
            modifier
                .element(Elements.Scrim)
                .motionTestValues {
                    Elements.Scrim.currentAlpha()?.let { alpha ->
                        alpha exportAs OverlayScrimMotionTestKeys.scrimAlpha
                    }
                }
                .fillMaxSize()
                .thenIf(showBackgroundColor) { Modifier.background(scrimBackgroundColor) }
                .clickable(
                    onClick = onClicked,
                    interactionSource = null,
                    indication = null,
                    onClickLabel = closeOverlayActionLabel,
                )
                .semantics { contentDescription = closeOverlayBoundingBoxDescription }
    )
}

@VisibleForTesting
object OverlayScrimMotionTestKeys {
    val scrimAlpha = MotionTestValueKey<Float>("scrim_alpha")
}

object OverlayScrim {
    object Elements {
        val Scrim = ElementKey("OverlayScrim", contentPicker = LowestZIndexContentPicker)
    }

    object Colors {
        val ScrimBackground: Color
            @Composable
            @ReadOnlyComposable
            get() = Color(ShadeColors.shadePanelScrimBehind(LocalContext.current))
    }
}
