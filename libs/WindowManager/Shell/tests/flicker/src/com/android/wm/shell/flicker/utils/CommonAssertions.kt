/*
 * Copyright (C) 2020 The Android Open Source Project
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

@file:JvmName("CommonAssertions")

package com.android.wm.shell.flicker.utils

import android.graphics.Region
import android.tools.Rotation
import android.tools.flicker.FlickerTest
import android.tools.flicker.subject.layers.LayerTraceEntrySubject
import android.tools.flicker.subject.layers.LayersTraceSubject
import android.tools.helpers.WindowUtils
import android.tools.traces.component.ComponentNameMatcher.Companion.DESKTOP_HANDLE
import android.tools.traces.component.ILayerMatcher
import android.tools.traces.component.IWindowMatcher

fun FlickerTest.appPairsDividerIsVisibleAtEnd() {
    assertLayersEnd { this.isVisible(APP_PAIR_SPLIT_DIVIDER_COMPONENT) }
}

fun FlickerTest.appPairsDividerIsInvisibleAtEnd() {
    assertLayersEnd { this.notContains(APP_PAIR_SPLIT_DIVIDER_COMPONENT) }
}

fun FlickerTest.appPairsDividerBecomesVisible() {
    assertLayers {
        this.isInvisible(DOCKED_STACK_DIVIDER_COMPONENT)
            .then()
            .isVisible(DOCKED_STACK_DIVIDER_COMPONENT)
    }
}

fun FlickerTest.splitScreenEntered(
    component1: IWindowMatcher,
    component2: IWindowMatcher,
    fromOtherApp: Boolean,
    appExistAtStart: Boolean = true,
) {
    if (fromOtherApp) {
        if (appExistAtStart) {
            appWindowIsInvisibleAtStart(component1)
        } else {
            appWindowIsNotContainAtStart(component1)
        }
    } else {
        appWindowIsVisibleAtStart(component1)
    }
    if (appExistAtStart) {
        appWindowIsInvisibleAtStart(component2)
    } else {
        appWindowIsNotContainAtStart(component2)
    }
    splitScreenDividerIsInvisibleAtStart()

    appWindowIsVisibleAtEnd(component1)
    appWindowIsVisibleAtEnd(component2)
    splitScreenDividerIsVisibleAtEnd()
}

fun FlickerTest.splitScreenDismissed(
    component1: IWindowMatcher,
    component2: IWindowMatcher,
    toHome: Boolean,
) {
    appWindowIsVisibleAtStart(component1)
    appWindowIsVisibleAtStart(component2)
    splitScreenDividerIsVisibleAtStart()

    appWindowIsInvisibleAtEnd(component1)
    if (toHome) {
        appWindowIsInvisibleAtEnd(component2)
    } else {
        appWindowIsVisibleAtEnd(component2)
    }
    splitScreenDividerIsInvisibleAtEnd()
}

fun FlickerTest.splitScreenDividerIsVisibleAtStart() {
    assertLayersStart { this.isVisible(SPLIT_SCREEN_DIVIDER_COMPONENT) }
}

fun FlickerTest.splitScreenDividerIsVisibleAtEnd() {
    assertLayersEnd { this.isVisible(SPLIT_SCREEN_DIVIDER_COMPONENT) }
}

fun FlickerTest.splitScreenDividerIsInvisibleAtStart() {
    assertLayersStart { this.isInvisible(SPLIT_SCREEN_DIVIDER_COMPONENT) }
}

fun FlickerTest.tilingDividerIsVisibleAtStart() {
    assertLayersStart { this.isVisible(TILING_SPLIT_DIVIDER) }
}

fun FlickerTest.tilingDividerIsVisibleAtEnd() {
    assertLayersEnd { this.isVisible(TILING_SPLIT_DIVIDER) }
}

fun FlickerTest.tilingDividerIsInvisibleAtEnd() {
    assertLayersEnd { this.isInvisible(TILING_SPLIT_DIVIDER) }
}

fun FlickerTest.tilingDividerIsInvisibleAtStart() {
    assertLayersStart { this.isInvisible(TILING_SPLIT_DIVIDER) }
}

fun FlickerTest.tilingScreenDividerIsInvisibleAtEnd() {
    assertLayersEnd { this.isInvisible(TILING_SPLIT_DIVIDER) }
}

fun FlickerTest.splitScreenDividerIsInvisibleAtEnd() {
    assertLayersEnd { this.isInvisible(SPLIT_SCREEN_DIVIDER_COMPONENT) }
}

fun FlickerTest.splitScreenDividerBecomesVisible() {
    layerBecomesVisible(SPLIT_SCREEN_DIVIDER_COMPONENT)
}

fun FlickerTest.splitScreenDividerBecomesInvisible() {
    assertLayers {
        this.isVisible(SPLIT_SCREEN_DIVIDER_COMPONENT)
            .then()
            .isInvisible(SPLIT_SCREEN_DIVIDER_COMPONENT)
    }
}

fun FlickerTest.layerBecomesVisible(component: ILayerMatcher) {
    assertLayers { this.isInvisible(component).then().isVisible(component) }
}

fun FlickerTest.layerBecomesVisibleThenInvisible(component: ILayerMatcher) {
    assertLayers {
        this.isInvisible(component).then().isVisible(component).then().isInvisible(component)
    }
}

fun FlickerTest.layerBecomesInvisible(component: ILayerMatcher) {
    assertLayers { this.isVisible(component).then().isInvisible(component) }
}

fun FlickerTest.layerCoversFullScreenAtEnd(component: ILayerMatcher) {
    assertLayersEnd {
        val displayBounds = entry.physicalDisplayBounds ?: error("Missing physical display bounds")
        visibleRegion(component).coversExactly(displayBounds)
    }
}

fun FlickerTest.layerIsVisibleAtEnd(component: ILayerMatcher) {
    assertLayersEnd { this.isVisible(component) }
}

fun FlickerTest.layerKeepVisible(component: ILayerMatcher) {
    assertLayers { this.isVisible(component) }
}

fun FlickerTest.layerIsVisibleThenInvisibleThenVisible(component: ILayerMatcher) {
    assertLayers {
        this.isVisible(component)
            .then()
            .isInvisible(component, isOptional = true)
            .then()
            .isVisible(component)
    }
}

fun FlickerTest.splitAppLayerBoundsBecomesVisible(
    component: ILayerMatcher,
    landscapePosLeft: Boolean,
    portraitPosTop: Boolean,
) {
    assertLayers {
        this.notContains(SPLIT_SCREEN_DIVIDER_COMPONENT.or(component), isOptional = true)
            .then()
            .isInvisible(SPLIT_SCREEN_DIVIDER_COMPONENT.or(component))
            .then()
            .splitAppLayerBoundsSnapToDivider(
                component,
                landscapePosLeft,
                portraitPosTop,
                scenario.endRotation,
            )
    }
}

fun FlickerTest.splitAppLayerBoundsBecomesVisibleByDrag(component: ILayerMatcher) {
    assertLayers {
        this.notContains(SPLIT_SCREEN_DIVIDER_COMPONENT.or(component), isOptional = true)
            .then()
            .isInvisible(SPLIT_SCREEN_DIVIDER_COMPONENT.or(component))
            .then()
            // TODO(b/245472831): Verify the component should snap to divider.
            .isVisible(component)
    }
}

fun FlickerTest.splitAppLayerBoundsBecomesInvisible(
    component: ILayerMatcher,
    landscapePosLeft: Boolean,
    portraitPosTop: Boolean,
) {
    assertLayers {
        this.splitAppLayerBoundsSnapToDivider(
                component,
                landscapePosLeft,
                portraitPosTop,
                scenario.endRotation,
            )
            .then()
            .isVisible(component, true)
            .then()
            .isInvisible(component)
    }
}

fun FlickerTest.splitAppLayerBoundsIsVisibleAtEnd(
    component: ILayerMatcher,
    landscapePosLeft: Boolean,
    portraitPosTop: Boolean,
) {
    assertLayersEnd {
        splitAppLayerBoundsSnapToDivider(
            component,
            landscapePosLeft,
            portraitPosTop,
            scenario.endRotation,
        )
    }
}

fun FlickerTest.splitAppLayerBoundsKeepVisible(
    component: ILayerMatcher,
    landscapePosLeft: Boolean,
    portraitPosTop: Boolean,
) {
    assertLayers {
        splitAppLayerBoundsSnapToDivider(
            component,
            landscapePosLeft,
            portraitPosTop,
            scenario.endRotation,
        )
    }
}

fun FlickerTest.splitAppLayerBoundsChanges(
    component: ILayerMatcher,
    landscapePosLeft: Boolean,
    portraitPosTop: Boolean,
) {
    assertLayers {
        if (landscapePosLeft) {
            splitAppLayerBoundsSnapToDivider(
                component,
                landscapePosLeft,
                portraitPosTop,
                scenario.endRotation,
            )
        } else {
            splitAppLayerBoundsSnapToDivider(
                    component,
                    landscapePosLeft,
                    portraitPosTop,
                    scenario.endRotation,
                )
                .then()
                .isInvisible(component)
                .then()
                .splitAppLayerBoundsSnapToDivider(
                    component,
                    landscapePosLeft,
                    portraitPosTop,
                    scenario.endRotation,
                )
        }
    }
}

fun LayersTraceSubject.splitAppLayerBoundsSnapToDivider(
    component: ILayerMatcher,
    landscapePosLeft: Boolean,
    portraitPosTop: Boolean,
    rotation: Rotation,
): LayersTraceSubject {
    return invoke("splitAppLayerBoundsSnapToDivider") {
        it.splitAppLayerBoundsSnapToDivider(component, landscapePosLeft, portraitPosTop, rotation)
    }
}

/**
 * Checks that surfaces are still within the expected region after snapping to a snap point.
 *
 * @param component The component we are checking (should be one of the two split apps)
 * @param landscapePosLeft If [true], and device is in left/right split, app is on the left side of
 *   the screen. Has no meaning if device is in top/bottom split.
 * @param portraitPosTop If [true], and device is in top/bottom split, app is on the top side of the
 *   screen. Has no meaning if device is in left/right split.
 * @param rotation The rotation state of the display.
 */
fun LayerTraceEntrySubject.splitAppLayerBoundsSnapToDivider(
    component: ILayerMatcher,
    landscapePosLeft: Boolean,
    portraitPosTop: Boolean,
    rotation: Rotation,
): LayerTraceEntrySubject {
    val displayBounds = WindowUtils.getDisplayBounds(rotation)
    return invoke {
        val dividerRegion =
            layer(SPLIT_SCREEN_DIVIDER_COMPONENT)?.visibleRegion?.region?.bounds
                ?: error("$SPLIT_SCREEN_DIVIDER_COMPONENT component not found")
        visibleRegion(component).isNotEmpty()
        visibleRegion(component)
            .coversAtMost(
                // TODO (b/403082705): Should use the new method for determining left/right split.
                if (displayBounds.width() > displayBounds.height()) {
                    if (landscapePosLeft) {
                        Region(
                            // TODO (b/403304310): Check if we're in an offscreen-enabled mode.
                            -displayBounds.right, // the receding app can go offscreen
                            0,
                            (dividerRegion.left + dividerRegion.right) / 2,
                            displayBounds.bottom,
                        )
                    } else {
                        Region(
                            (dividerRegion.left + dividerRegion.right) / 2,
                            0,
                            displayBounds.right * 2, // the receding app can go offscreen
                            displayBounds.bottom,
                        )
                    }
                } else {
                    if (portraitPosTop) {
                        Region(
                            0,
                            -displayBounds.bottom, // the receding app can go offscreen
                            displayBounds.right,
                            (dividerRegion.top + dividerRegion.bottom) / 2,
                        )
                    } else {
                        Region(
                            0,
                            (dividerRegion.top + dividerRegion.bottom) / 2,
                            displayBounds.right,
                            displayBounds.bottom * 2, // the receding app can go offscreen
                        )
                    }
                }
            )
    }
}

fun FlickerTest.appWindowBecomesVisible(component: IWindowMatcher) {
    assertWm {
        this.isAppWindowInvisible(component)
            .then()
            .notContains(component, isOptional = true)
            .then()
            .isAppWindowInvisible(component, isOptional = true)
            .then()
            .isAppWindowVisible(component)
    }
}

fun FlickerTest.appWindowBecomesInvisible(component: IWindowMatcher) {
    assertWm { this.isAppWindowVisible(component).then().isAppWindowInvisible(component) }
}

fun FlickerTest.appWindowIsVisibleAtStart(component: IWindowMatcher) {
    assertWmStart { this.isAppWindowVisible(component) }
}

fun FlickerTest.appWindowIsVisibleAtEnd(component: IWindowMatcher) {
    assertWmEnd { this.isAppWindowVisible(component) }
}

fun FlickerTest.appWindowIsInvisibleAtStart(component: IWindowMatcher) {
    assertWmStart { this.isAppWindowInvisible(component) }
}

fun FlickerTest.appWindowIsInvisibleAtEnd(component: IWindowMatcher) {
    assertWmEnd { this.isAppWindowInvisible(component) }
}

fun FlickerTest.appWindowOnTopAtStart(component: IWindowMatcher) {
    assertWmStart { this.isAppWindowOnTop(component) }
}

fun FlickerTest.appWindowOnTopAtEnd(component: IWindowMatcher) {
    assertWmEnd { this.isAppWindowOnTop(component) }
}

fun FlickerTest.appWindowInsideDisplayBoundsAtEnd(component: IWindowMatcher) {
    assertWmEnd {
        val displayBounds = WindowUtils.getDisplayBounds(scenario.endRotation)
        visibleRegion(component).coversAtMost(displayBounds)
    }
}

fun FlickerTest.appWindowIsNotContainAtStart(component: IWindowMatcher) {
    assertWmStart { this.notContains(component) }
}

fun FlickerTest.appWindowKeepVisible(component: IWindowMatcher) {
    assertWm { this.isAppWindowVisible(component) }
}

/**
 * Asserts that a layer has no associated desktop handle.
 *
 * This check is performed on the layers trace, ensuring no layer corresponding to a desktop handle
 * is present at the end of the scenario.
 */
fun FlickerTest.layerHasNoDesktopHandleAtEnd() {
    assertLayersEnd { this.notContains(DESKTOP_HANDLE) }
}

fun FlickerTest.dockedStackDividerIsVisibleAtEnd() {
    assertLayersEnd { this.isVisible(DOCKED_STACK_DIVIDER_COMPONENT) }
}

fun FlickerTest.dockedStackDividerBecomesVisible() {
    assertLayers {
        this.isInvisible(DOCKED_STACK_DIVIDER_COMPONENT)
            .then()
            .isVisible(DOCKED_STACK_DIVIDER_COMPONENT)
    }
}

fun FlickerTest.dockedStackDividerBecomesInvisible() {
    assertLayers {
        this.isVisible(DOCKED_STACK_DIVIDER_COMPONENT)
            .then()
            .isInvisible(DOCKED_STACK_DIVIDER_COMPONENT)
    }
}

fun FlickerTest.dockedStackDividerNotExistsAtEnd() {
    assertLayersEnd { this.notContains(DOCKED_STACK_DIVIDER_COMPONENT) }
}

fun FlickerTest.appPairsPrimaryBoundsIsVisibleAtEnd(
    rotation: Rotation,
    primaryComponent: ILayerMatcher,
) {
    assertLayersEnd {
        val dividerRegion =
            layer(APP_PAIR_SPLIT_DIVIDER_COMPONENT)?.visibleRegion?.region
                ?: error("$APP_PAIR_SPLIT_DIVIDER_COMPONENT component not found")
        visibleRegion(primaryComponent).overlaps(getPrimaryRegion(dividerRegion, rotation))
    }
}

fun FlickerTest.dockedStackPrimaryBoundsIsVisibleAtEnd(
    rotation: Rotation,
    primaryComponent: ILayerMatcher,
) {
    assertLayersEnd {
        val dividerRegion =
            layer(DOCKED_STACK_DIVIDER_COMPONENT)?.visibleRegion?.region
                ?: error("$DOCKED_STACK_DIVIDER_COMPONENT component not found")
        visibleRegion(primaryComponent).overlaps(getPrimaryRegion(dividerRegion, rotation))
    }
}

fun FlickerTest.appPairsSecondaryBoundsIsVisibleAtEnd(
    rotation: Rotation,
    secondaryComponent: ILayerMatcher,
) {
    assertLayersEnd {
        val dividerRegion =
            layer(APP_PAIR_SPLIT_DIVIDER_COMPONENT)?.visibleRegion?.region
                ?: error("$APP_PAIR_SPLIT_DIVIDER_COMPONENT component not found")
        visibleRegion(secondaryComponent).overlaps(getSecondaryRegion(dividerRegion, rotation))
    }
}

fun FlickerTest.dockedStackSecondaryBoundsIsVisibleAtEnd(
    rotation: Rotation,
    secondaryComponent: ILayerMatcher,
) {
    assertLayersEnd {
        val dividerRegion =
            layer(DOCKED_STACK_DIVIDER_COMPONENT)?.visibleRegion?.region
                ?: error("$DOCKED_STACK_DIVIDER_COMPONENT component not found")
        visibleRegion(secondaryComponent).overlaps(getSecondaryRegion(dividerRegion, rotation))
    }
}

fun getPrimaryRegion(dividerRegion: Region, rotation: Rotation): Region {
    val displayBounds = WindowUtils.getDisplayBounds(rotation)
    return if (rotation.isRotated()) {
        Region(
            0,
            0,
            dividerRegion.bounds.left + WindowUtils.dockedStackDividerInset,
            displayBounds.bottom,
        )
    } else {
        Region(
            0,
            0,
            displayBounds.right,
            dividerRegion.bounds.top + WindowUtils.dockedStackDividerInset,
        )
    }
}

fun getSecondaryRegion(dividerRegion: Region, rotation: Rotation): Region {
    val displayBounds = WindowUtils.getDisplayBounds(rotation)
    return if (rotation.isRotated()) {
        Region(
            dividerRegion.bounds.right - WindowUtils.dockedStackDividerInset,
            0,
            displayBounds.right,
            displayBounds.bottom,
        )
    } else {
        Region(
            0,
            dividerRegion.bounds.bottom - WindowUtils.dockedStackDividerInset,
            displayBounds.right,
            displayBounds.bottom,
        )
    }
}
