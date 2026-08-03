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

import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.res.R
import com.android.systemui.shade.shared.model.ShadeMode
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.Mockito.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(JUnit4::class)
class ShadeContainerDimensionsTest : SysuiTestCase() {

    private val density = Density(density = 1f) // 1 dp = 1 px

    @Test
    fun calculatePreloadedResources_singleShade() {
        val resources =
            createMockResources(
                screenWidthDp = 400,
                notificationPanelMarginBottom = 16f,
                notificationPanelMarginHorizontal = 8f,
                notificationSidePaddingsSingle = 4f,
            )

        val result =
            calculatePreloadedResources(
                resources = resources,
                density = density,
                screenWidth = 400.dp,
                isFullWidthShade = true,
                shadeMode = ShadeMode.Single,
                windowInsetStart = 0.dp,
                windowInsetTop = 0.dp,
                windowInsetEnd = 0.dp,
                windowInsetBottom = 24.dp,
            )

        assertThat(result.isFullWidthShade).isTrue()

        // Notifications
        with(result.notificationsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.CenterHorizontally)
            assertPaddingValues(margins, start = 8.dp, end = 8.dp, bottom = 0.dp)
            assertThat(width).isEqualTo(384.dp) // 400 - 8 - 8
            assertThat(contentPaddingTop).isEqualTo(4.dp)
            assertThat(contentPaddingBottom).isEqualTo(24.dp)
            assertThat(contentPaddingHorizontal).isEqualTo(4.dp)
        }

        // Quick Settings
        with(result.quickSettingsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.CenterHorizontally)
            assertPaddingValues(margins, start = 0.dp, top = 0.dp, end = 0.dp, bottom = 0.dp)
            assertThat(width).isEqualTo(400.dp)
            assertThat(contentPaddingTop).isEqualTo(4.dp)
            assertThat(contentPaddingBottom).isEqualTo(24.dp)
            assertThat(contentPaddingHorizontal).isEqualTo(8.dp)
        }

        val rtlResult =
            calculatePreloadedResources(
                resources = resources,
                density = density,
                screenWidth = 400.dp,
                isFullWidthShade = true,
                shadeMode = ShadeMode.Single,
                windowInsetStart = 0.dp,
                windowInsetTop = 0.dp,
                windowInsetEnd = 0.dp,
                windowInsetBottom = 24.dp,
            )
        // Single shade dimensions are fully symmetric, RTL shouldn't differ from LTR.
        assertThat(rtlResult).isEqualTo(result)
    }

    @Test
    fun calculatePreloadedResources_splitShade() {
        val resources =
            createMockResources(
                screenWidthDp = 1000,
                notificationPanelMarginBottom = 20f,
                notificationPanelMarginHorizontal = 10f,
                notificationSidePaddingsSplit = 6f,
                overlayPanelMarginFromMiddle = 8f,
            )

        val result =
            calculatePreloadedResources(
                resources = resources,
                density = density,
                screenWidth = 1000.dp,
                isFullWidthShade = false,
                shadeMode = ShadeMode.Split,
                windowInsetStart = 0.dp,
                windowInsetTop = 0.dp,
                windowInsetEnd = 0.dp,
                windowInsetBottom = 24.dp,
            )

        assertThat(result.isFullWidthShade).isFalse()

        // Notifications
        with(result.notificationsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.End)
            assertPaddingValues(margins, start = 0.dp, end = 10.dp, bottom = 24.dp)
            assertThat(width).isEqualTo(490.dp) // (1000/2) - 0 - 10
            assertThat(contentPaddingTop).isEqualTo(6.dp)
        }

        // Quick Settings
        with(result.quickSettingsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.Start)
            assertPaddingValues(margins, start = 10.dp, end = 0.dp, bottom = 24.dp)
            assertThat(width).isEqualTo(490.dp) // (1000/2) - 10 - 0
            assertThat(contentPaddingTop).isEqualTo(6.dp)
        }
    }

    @Test
    fun calculatePreloadedResources_fullWidthDualShade() {
        val resources = createMockResources(screenWidthDp = 500, notificationSidePaddingsDual = 12f)

        // Bottom inset (20.dp) is larger than content padding (12.dp)
        val result =
            calculatePreloadedResources(
                resources = resources,
                density = density,
                screenWidth = 500.dp,
                isFullWidthShade = true,
                shadeMode = ShadeMode.Dual,
                windowInsetStart = 0.dp,
                windowInsetTop = 30.dp,
                windowInsetEnd = 0.dp,
                windowInsetBottom = 20.dp,
            )

        assertThat(result.isFullWidthShade).isTrue()

        with(result.notificationsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.CenterHorizontally)
            assertPaddingValues(margins, bottom = 20.dp) // maxOf(inset 20, padding 12)
            assertThat(width).isEqualTo(500.dp)
            assertThat(contentPaddingTop).isEqualTo(30.dp) // top inset
            assertThat(contentPaddingBottom).isEqualTo(12.dp)
            assertThat(contentPaddingHorizontal).isEqualTo(12.dp)
        }
        assertThat(result.quickSettingsShadeDimens).isEqualTo(result.notificationsShadeDimens)

        val rtlResult =
            calculatePreloadedResources(
                resources = resources,
                density = density,
                screenWidth = 500.dp,
                isFullWidthShade = true,
                shadeMode = ShadeMode.Dual,
                windowInsetStart = 0.dp,
                windowInsetTop = 30.dp,
                windowInsetEnd = 0.dp,
                windowInsetBottom = 20.dp,
            )
        // Full-width shade dimensions are fully symmetric, RTL shouldn't differ from LTR.
        assertThat(rtlResult).isEqualTo(result)
    }

    @Test
    fun calculatePreloadedResources_floatingDualShade_ltr_notifsStartAligned() {
        val resources =
            createMockResources(
                screenWidthDp = 800,
                isNotificationShadeOnTopEnd = false,
                notificationSidePaddingsDual = 8f,
                overlayPanelMarginHorizontal = 16f,
                overlayPanelMarginFromMiddle = 4f,
                overlayPanelWidth = 350f,
            )

        val result =
            calculatePreloadedResources(
                resources = resources,
                density = density,
                screenWidth = 800.dp,
                isFullWidthShade = false,
                shadeMode = ShadeMode.Dual,
                windowInsetStart = 10.dp,
                windowInsetTop = 25.dp,
                windowInsetEnd = 10.dp,
                windowInsetBottom = 15.dp,
            )

        assertThat(result.isFullWidthShade).isFalse()

        // Notifications
        with(result.notificationsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.Start)
            assertPaddingValues(margins, start = 16.dp, top = 25.dp, end = 4.dp, bottom = 15.dp)
            assertThat(width).isEqualTo(350.dp)
        }

        // Quick Settings
        with(result.quickSettingsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.End)
            assertPaddingValues(margins, start = 4.dp, top = 25.dp, end = 16.dp, bottom = 15.dp)
            assertThat(width).isEqualTo(350.dp)
        }
    }

    @Test
    fun calculatePreloadedResources_floatingDualShade_ltr_notifsEndAligned() {
        val resources =
            createMockResources(
                screenWidthDp = 800,
                isNotificationShadeOnTopEnd = true,
                notificationSidePaddingsDual = 8f,
                overlayPanelMarginHorizontal = 16f,
                overlayPanelMarginFromMiddle = 4f,
                overlayPanelWidth = 400f,
            )

        val result =
            calculatePreloadedResources(
                resources = resources,
                density = density,
                screenWidth = 800.dp,
                isFullWidthShade = false,
                shadeMode = ShadeMode.Dual,
                windowInsetStart = 30.dp,
                windowInsetTop = 25.dp,
                windowInsetEnd = 10.dp,
                windowInsetBottom = 15.dp,
            )

        // Notifications
        with(result.notificationsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.End)
            assertPaddingValues(
                margins,
                start = 4.dp,
                top = 25.dp,
                end = 16.dp,
                bottom = 15.dp,
                layoutDirection = LayoutDirection.Ltr,
            )
            assertThat(width).isEqualTo(380.dp)
        }

        // Quick Settings (same as Notifications when they're on the same side)
        assertThat(result.quickSettingsShadeDimens).isEqualTo(result.notificationsShadeDimens)
    }

    @Test
    fun calculatePreloadedResources_floatingDualShade_rtl_notifsStartAligned() {
        val resources =
            createMockResources(
                screenWidthDp = 800,
                isNotificationShadeOnTopEnd = false,
                notificationSidePaddingsDual = 8f,
                overlayPanelMarginHorizontal = 16f,
                overlayPanelMarginFromMiddle = 4f,
                overlayPanelWidth = 400f,
            )

        val result =
            calculatePreloadedResources(
                resources = resources,
                density = density,
                screenWidth = 800.dp,
                isFullWidthShade = false,
                shadeMode = ShadeMode.Dual,
                windowInsetStart = 30.dp,
                windowInsetTop = 25.dp,
                windowInsetEnd = 10.dp,
                windowInsetBottom = 15.dp,
            )

        // Notifications
        with(result.notificationsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.Start)
            assertPaddingValues(
                margins,
                start = 30.dp,
                top = 25.dp,
                end = 4.dp,
                bottom = 15.dp,
                layoutDirection = LayoutDirection.Rtl,
            )
            assertThat(width).isEqualTo(366.dp)
        }

        // Quick Settings
        with(result.quickSettingsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.End)
            assertPaddingValues(
                margins,
                start = 4.dp,
                top = 25.dp,
                end = 16.dp,
                bottom = 15.dp,
                layoutDirection = LayoutDirection.Rtl,
            )
            assertThat(width).isEqualTo(380.dp)
        }
    }

    @Test
    fun calculatePreloadedResources_floatingDualShade_rtl_notifsEndAligned() {
        val resources =
            createMockResources(
                screenWidthDp = 800,
                isNotificationShadeOnTopEnd = true,
                notificationSidePaddingsDual = 8f,
                overlayPanelMarginHorizontal = 16f,
                overlayPanelMarginFromMiddle = 4f,
                overlayPanelWidth = 400f,
            )

        val result =
            calculatePreloadedResources(
                resources = resources,
                density = density,
                screenWidth = 800.dp,
                isFullWidthShade = false,
                shadeMode = ShadeMode.Dual,
                windowInsetStart = 30.dp,
                windowInsetTop = 25.dp,
                windowInsetEnd = 10.dp,
                windowInsetBottom = 15.dp,
            )

        // Notifications
        with(result.notificationsShadeDimens) {
            assertThat(horizontalAlignment).isEqualTo(Alignment.End)
            assertPaddingValues(
                margins,
                start = 4.dp,
                top = 25.dp,
                end = 16.dp,
                bottom = 15.dp,
                layoutDirection = LayoutDirection.Rtl,
            )
            assertThat(width).isEqualTo(380.dp)
        }

        // Quick Settings (same as Notifications when they're on the same side)
        assertThat(result.quickSettingsShadeDimens).isEqualTo(result.notificationsShadeDimens)
    }

    private fun createMockResources(
        screenWidthDp: Int = 360,
        isNotificationShadeOnTopEnd: Boolean = false,
        notificationPanelMarginBottom: Float = 0f,
        notificationPanelMarginHorizontal: Float = 0f,
        notificationSidePaddingsSingle: Float = 0f,
        notificationSidePaddingsSplit: Float = 0f,
        notificationSidePaddingsDual: Float = 0f,
        overlayPanelMarginHorizontal: Float = 0f,
        overlayPanelMarginFromMiddle: Float = 0f,
        overlayPanelWidth: Float = 0f,
    ): Resources {
        val resources = mock(Resources::class.java)
        val config = Configuration().apply { this.screenWidthDp = screenWidthDp }
        whenever(resources.configuration).thenReturn(config)
        whenever(resources.getBoolean(R.bool.config_notificationShadeOnTopEnd))
            .thenReturn(isNotificationShadeOnTopEnd)

        whenever(resources.getDimension(R.dimen.notification_panel_margin_bottom))
            .thenReturn(notificationPanelMarginBottom)
        whenever(resources.getDimension(R.dimen.notification_panel_margin_horizontal))
            .thenReturn(notificationPanelMarginHorizontal)
        whenever(resources.getDimension(R.dimen.notification_side_paddings_single))
            .thenReturn(notificationSidePaddingsSingle)
        whenever(resources.getDimension(R.dimen.notification_side_paddings_split))
            .thenReturn(notificationSidePaddingsSplit)
        whenever(resources.getDimension(R.dimen.notification_side_paddings_dual))
            .thenReturn(notificationSidePaddingsDual)
        whenever(resources.getDimension(R.dimen.overlay_panel_margin_horizontal))
            .thenReturn(overlayPanelMarginHorizontal)
        whenever(resources.getDimension(R.dimen.overlay_panel_margin_from_middle))
            .thenReturn(overlayPanelMarginFromMiddle)
        whenever(resources.getDimension(R.dimen.overlay_panel_width)).thenReturn(overlayPanelWidth)

        return resources
    }

    private fun assertPaddingValues(
        actual: PaddingValues,
        start: Dp = 0.dp,
        top: Dp = 0.dp,
        end: Dp = 0.dp,
        bottom: Dp = 0.dp,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) {
        assertThat(actual.calculateStartPadding(layoutDirection)).isEqualTo(start)
        assertThat(actual.calculateTopPadding()).isEqualTo(top)
        assertThat(actual.calculateEndPadding(layoutDirection)).isEqualTo(end)
        assertThat(actual.calculateBottomPadding()).isEqualTo(bottom)
    }
}
