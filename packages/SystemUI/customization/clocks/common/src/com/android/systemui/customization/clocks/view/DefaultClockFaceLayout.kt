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

package com.android.systemui.customization.clocks.view

import android.content.Context
import android.util.DisplayMetrics
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.constraintlayout.widget.ConstraintSet
import androidx.constraintlayout.widget.ConstraintSet.BOTTOM
import androidx.constraintlayout.widget.ConstraintSet.END
import androidx.constraintlayout.widget.ConstraintSet.PARENT_ID
import androidx.constraintlayout.widget.ConstraintSet.START
import androidx.constraintlayout.widget.ConstraintSet.TOP
import androidx.constraintlayout.widget.ConstraintSet.WRAP_CONTENT
import com.android.compose.animation.scene.Flags
import com.android.compose.animation.scene.MovableElementContentScope
import com.android.compose.animation.scene.MovableElementKey
import com.android.systemui.customization.clocks.R as clocksR
import com.android.systemui.customization.clocks.utils.ContextUtils.getSafeStatusBarHeight
import com.android.systemui.plugins.keyguard.ui.clocks.AodClockBurnInModel
import com.android.systemui.plugins.keyguard.ui.clocks.ClockFaceLayout
import com.android.systemui.plugins.keyguard.ui.clocks.ClockPreviewConfig
import com.android.systemui.plugins.keyguard.ui.clocks.ClockViewIds
import com.android.systemui.plugins.keyguard.ui.composable.elements.BaseLockscreenElement.ElementSource
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementKeys
import com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenScope
import com.android.systemui.plugins.keyguard.ui.composable.elements.MovableLockscreenElement

/** A ClockFaceLayout that applies the default lockscreen layout to a single view */
open class DefaultClockFaceLayout(val view: View) : ClockFaceLayout {
    override val views = listOf(view)

    // Adding arguments to these lambdas can cause R8 to assume those arguments should always be
    // null when they are unused by some plugin apks. It'll insert checks to enforce that
    // assumption, which can cause runtime crashes.
    var smallClockModifier: () -> Modifier = { Modifier }
    var largeClockModifier: () -> Modifier = { Modifier }

    override val elements: List<ClockElement> by lazy { listOf(clockElement) }
    val clockElement: ClockElement by lazy {
        when (view.id) {
            ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE -> LargeClockElement()
            ClockViewIds.LOCKSCREEN_CLOCK_VIEW_SMALL -> SmallClockElement()
            else -> {
                Log.e("DefaultClockFaceLayout", "Invalid clock view id: ${view.id}")
                SmallClockElement()
            }
        }
    }

    inner class SmallClockElement : ClockElement() {
        override val context: Context = view.context

        // This is lazily returned to avoid an issue with R8 null enforcement.
        override val key: MovableElementKey
            get() = LockscreenElementKeys.Clock.Small

        @Composable
        override fun LockscreenScope<MovableElementContentScope>.LockscreenElement() {
            if (view is TextView) {
                // Compose gives us AT_MOST values that are too tight when STL is animating these
                // elements. To prevent this from causing our TextLayouts from becoming multi-line,
                // we enable single line enforcement on the text view.
                view.setSingleLine()
                // Override the default View.TEXT_DIRECTION_FIRST_STRONG, since this TextView only
                // contains numbers and special characters, which are directionally weak. This means
                // the Unicode Bidirectional Algorithm would fall back to the locale default
                // direction, yet the time should always have LTR directionality.
                view.textDirection = View.TEXT_DIRECTION_LTR
            }

            invalidate =
                clockView(
                    view,
                    Modifier.wrapContentWidth()
                        .fillMaxHeight()
                        .then(smallClockModifier())
                        .burnInAware(isClock = true)
                        .nonAuthUI(),
                )
        }
    }

    inner class LargeClockElement : ClockElement() {
        override val context: Context = view.context

        // This is lazily returned to avoid an issue with R8 null enforcement.
        override val key: MovableElementKey
            get() = LockscreenElementKeys.Clock.Large

        @Composable
        override fun LockscreenScope<MovableElementContentScope>.LockscreenElement() {
            invalidate =
                clockView(
                    view,
                    Modifier.wrapContentSize()
                        .then(largeClockModifier())
                        .burnInAware(isClock = true)
                        .nonAuthUI(),
                )
        }
    }

    companion object {
        abstract class ClockElement : MovableLockscreenElement {
            override val source = ElementSource.DYNAMIC
            var invalidate: () -> Unit = {}
                protected set
        }

        @Composable
        fun clockView(view: View?, modifier: Modifier = Modifier): () -> Unit {
            // This provides an explicit trigger which refreshes the composable. This is
            // used to avoid stuttering on the second hand on the analog clock, as it's
            // position updates every frame while lockscreen is visible.
            var invalidationTrigger by remember { mutableStateOf(false) }
            val listener = remember {
                fun() {
                    invalidationTrigger = !invalidationTrigger
                }
            }
            fun Modifier.invalidationModifier(): Modifier {
                return layout { measurable, constraints ->
                    if (!isLookingAhead) {
                        @Suppress("UNUSED_EXPRESSION") invalidationTrigger
                    }

                    measurable.measure(constraints).run {
                        layout(width, height) { place(IntOffset.Zero) }
                    }
                }
            }

            if (Flags.redesignElementState()) {
                if (view == null) return listener
                AndroidView(
                    factory = {
                        (view.parent as? ViewGroup)?.removeView(view)
                        view
                    },
                    modifier = modifier.invalidationModifier(),
                )
            } else {
                AndroidView(
                    factory = {
                        FrameLayout(it).apply {
                            // Clip nothing. The clock views at times render outside their bounds.
                            // Compose does not clip by default, so only this layer needs clipping
                            // to be explicitly disabled.
                            clipChildren = false
                            clipToPadding = false
                        }
                    },
                    update = { parent ->
                        view?.let {
                            parent.removeAllViews()
                            (view.parent as? ViewGroup)?.removeView(view)
                            parent.addView(view)
                        } ?: run { parent.removeAllViews() }
                    },
                    modifier = modifier.invalidationModifier(),
                )
            }

            return listener
        }
    }

    override fun applyConstraints(constraints: ConstraintSet): ConstraintSet {
        if (views.size != 1) {
            throw IllegalArgumentException(
                "Should have only one container view when using DefaultClockFaceLayout"
            )
        }
        return constraints
    }

    override fun applyExternalDisplayPresentationConstraints(
        constraints: ConstraintSet
    ): ConstraintSet {
        return constraints.apply {
            constrainWidth(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, WRAP_CONTENT)
            constrainHeight(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, WRAP_CONTENT)

            connect(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, TOP, PARENT_ID, TOP)
            connect(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, BOTTOM, PARENT_ID, BOTTOM)
            connect(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, START, PARENT_ID, START)
            connect(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, END, PARENT_ID, END)
        }
    }

    override fun applyPreviewConstraints(
        clockPreviewConfig: ClockPreviewConfig,
        constraints: ConstraintSet,
    ): ConstraintSet {
        val res = view.context.resources
        return constraints.apply {
            constrainWidth(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, WRAP_CONTENT)
            constrainHeight(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, WRAP_CONTENT)
            constrainMaxHeight(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, 0)

            val largeClockTopMargin =
                view.context.getSafeStatusBarHeight() / 2 +
                    res.getDimensionPixelSize(clocksR.dimen.keyguard_smartspace_top_offset) +
                    res.getDimensionPixelSize(clocksR.dimen.enhanced_smartspace_height)

            connect(
                ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE,
                TOP,
                PARENT_ID,
                TOP,
                largeClockTopMargin,
            )
            connect(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, START, PARENT_ID, START)
            connect(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, END, PARENT_ID, END)

            clockPreviewConfig.udfpsTop?.let { udfpsTop ->
                connect(
                    ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE,
                    BOTTOM,
                    PARENT_ID,
                    BOTTOM,
                    (res.displayMetrics.heightPixels - udfpsTop).toInt(),
                )
            }
                ?: run {
                    // Copied calculation codes from applyConstraints in DefaultDeviceEntrySection
                    clockPreviewConfig.lockViewId?.let { lockViewId ->
                        connect(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE, BOTTOM, lockViewId, TOP)
                    }
                        ?: run {
                            val bottomPaddingPx =
                                res.getDimensionPixelSize(clocksR.dimen.lock_icon_margin_bottom)
                            val defaultDensity =
                                DisplayMetrics.DENSITY_DEVICE_STABLE.toFloat() /
                                    DisplayMetrics.DENSITY_DEFAULT.toFloat()
                            val lockIconRadiusPx = (defaultDensity * 36).toInt()
                            val clockBottomMargin = bottomPaddingPx + 2 * lockIconRadiusPx
                            connect(
                                ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE,
                                BOTTOM,
                                PARENT_ID,
                                BOTTOM,
                                clockBottomMargin,
                            )
                        }
                }

            constrainWidth(ClockViewIds.LOCKSCREEN_CLOCK_VIEW_SMALL, WRAP_CONTENT)
            constrainHeight(
                ClockViewIds.LOCKSCREEN_CLOCK_VIEW_SMALL,
                res.getDimensionPixelSize(clocksR.dimen.small_clock_height),
            )
            connect(
                ClockViewIds.LOCKSCREEN_CLOCK_VIEW_SMALL,
                START,
                PARENT_ID,
                START,
                res.getDimensionPixelSize(clocksR.dimen.clock_padding_start) +
                    clockPreviewConfig.statusViewMarginHorizontal,
            )

            val smallClockTopMargin = clockPreviewConfig.getSmallClockTopPadding()
            connect(
                ClockViewIds.LOCKSCREEN_CLOCK_VIEW_SMALL,
                TOP,
                PARENT_ID,
                TOP,
                smallClockTopMargin,
            )
        }
    }

    override fun applyAodBurnIn(aodBurnInModel: AodClockBurnInModel) {
        // Default clock doesn't need detailed control of view
    }
}
