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

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.mainResources
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.Display
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.ui.compose.windowinsets.DisplayCutout
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.runTest
import com.android.systemui.res.R
import com.android.systemui.scene.ui.viewmodel.sceneContainerPreloadedResourcesViewModel
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.notification.stack.ui.viewbinder.SharedNotificationContainerBinderNotifier
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.SharedNotificationContainerViewModel.ConfigurationBasedDimensions
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.SharedNotificationContainerViewModel.HorizontalPosition
import com.android.systemui.statusbar.notification.ui.viewbinder.sharedNotificationContainerBinderNotifier
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.atMostOnce
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(JUnit4::class)
@EnableSceneContainer
class SceneContainerPreloadedResourcesTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()
    private val kosmos = testKosmosNew()

    @Composable
    private fun ContentUnderTest(
        key: Any,
        onRecomposition: () -> Unit,
        onFullWidthChange: (Boolean) -> Unit,
    ) {
        val preloadedResources = LocalSceneContainerPreloadedResources.current
        SideEffect {
            onRecomposition()
            onFullWidthChange(preloadedResources.isFullWidthShade)
        }
    }

    @Composable
    private fun PreloadedResourcesCaptor(
        key: Any,
        onInstanceChanged: (SceneContainerPreloadedResources) -> Unit,
    ) {
        val resources = LocalSceneContainerPreloadedResources.current
        SideEffect { onInstanceChanged(resources) }
    }

    @Test
    @DisableFlags(Flags.FLAG_UNIFIED_SHADE_DIMENSIONS)
    fun rememberSceneContainerPreloadedResources_doesNotRereadFromResources() {
        var key: Int by mutableStateOf(0)
        var recompositionCount = 0
        val resources = createMockResources()

        composeTestRule.setContent {
            WithTestResources(resources) {
                WithSceneContainerPreloadedResources(
                    viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                    sharedNotificationContainerBinderNotifier =
                        kosmos.sharedNotificationContainerBinderNotifier,
                ) {
                    ContentUnderTest(
                        key = key,
                        onRecomposition = { recompositionCount++ },
                        onFullWidthChange = {},
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertThat(recompositionCount).isEqualTo(1)
        verify(resources, atMostOnce()).getBoolean(R.bool.config_isFullWidthShade)

        // Changing the key should cause another recomposition but the number of reads on Resources
        // should remain the same as before.
        key++
        composeTestRule.waitForIdle()
        assertThat(recompositionCount).isEqualTo(2)
        verify(resources, atMostOnce()).getBoolean(anyInt())
    }

    @Test
    @DisableFlags(Flags.FLAG_UNIFIED_SHADE_DIMENSIONS)
    fun rememberSceneContainerPreloadedResources_rereadsWhenResourcesChange() {
        var recompositionCount = 0
        var resources: Resources by mutableStateOf(createMockResources(isFullWidthShade = false))
        var isFullWidth: Boolean? = null

        composeTestRule.setContent {
            WithTestResources(resources) {
                WithSceneContainerPreloadedResources(
                    viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                    sharedNotificationContainerBinderNotifier =
                        kosmos.sharedNotificationContainerBinderNotifier,
                ) {
                    ContentUnderTest(
                        key = 0,
                        onRecomposition = { recompositionCount++ },
                        onFullWidthChange = { isFullWidth = it },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        assertThat(isFullWidth).isFalse()

        // Changing the Resources should trigger another read of the resource.
        resources = createMockResources(isFullWidthShade = true)
        composeTestRule.waitForIdle()
        assertThat(isFullWidth).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_UNIFIED_SHADE_DIMENSIONS, Flags.FLAG_DUAL_SHADE)
    fun rememberSceneContainerPreloadedResourcesWithShadeDimensions_onlyRecalculatesWhenKeysChange() =
        kosmos.runTest {
            enableSingleShade()
            var density by mutableStateOf(Density(1f))
            var displayCutout by mutableStateOf(DisplayCutout(bottom = 200))
            var resources by mutableStateOf(mainResources)
            var dummyState by mutableStateOf(0)

            val calculatedResourceInstances = mutableListOf<SceneContainerPreloadedResources>()

            composeTestRule.setContent {
                CompositionLocalProvider(
                    LocalDensity provides density,
                    LocalDisplayCutout provides { displayCutout },
                ) {
                    WithTestResources(resources) {
                        val dummy = dummyState
                        WithSceneContainerPreloadedResources(
                            viewModel = kosmos.sceneContainerPreloadedResourcesViewModel,
                            sharedNotificationContainerBinderNotifier =
                                kosmos.sharedNotificationContainerBinderNotifier,
                        ) {
                            PreloadedResourcesCaptor(key = dummy) {
                                calculatedResourceInstances.add(it)
                            }
                        }
                    }
                }
            }

            // 1. Initially, there's a recomposition when window insets are determined.
            composeTestRule.waitForIdle()
            assertThat(calculatedResourceInstances).hasSize(2)
            val firstInstance = calculatedResourceInstances[0]
            val secondInstance = calculatedResourceInstances[1]
            assertThat(firstInstance.notificationsShadeDimens.contentPaddingBottom.value).isZero()
            assertThat(secondInstance.notificationsShadeDimens.contentPaddingBottom.value)
                .isNonZero()
            assertThat(firstInstance.quickSettingsShadeDimens.contentPaddingBottom.value).isZero()
            assertThat(secondInstance.quickSettingsShadeDimens.contentPaddingBottom.value)
                .isNonZero()

            // 2. Dummy recomposition should NOT trigger recalculation
            dummyState++
            composeTestRule.waitForIdle()
            assertThat(calculatedResourceInstances).hasSize(2)

            // 3. Change shadeMode -> should trigger recalculation
            enableDualShade(wideLayout = false)
            composeTestRule.waitForIdle()
            assertThat(calculatedResourceInstances).hasSize(3)
            val thirdInstance = calculatedResourceInstances[2]
            assertThat(thirdInstance).isNotSameInstanceAs(calculatedResourceInstances[1])

            // 4. Change isFullWidthShade -> should trigger recalculation
            enableDualShade(wideLayout = true)
            composeTestRule.waitForIdle()
            assertThat(calculatedResourceInstances).hasSize(4)
            val fourthInstance = calculatedResourceInstances[3]
            assertThat(fourthInstance).isNotSameInstanceAs(thirdInstance)

            // 5. Change density -> should trigger recalculation
            density = Density(2f)
            composeTestRule.waitForIdle()
            assertThat(calculatedResourceInstances).hasSize(5)
            val fifthInstance = calculatedResourceInstances[4]
            assertThat(fifthInstance).isNotSameInstanceAs(fourthInstance)

            // 6. Change displayCutout -> should trigger recalculation
            displayCutout = DisplayCutout(right = 200)
            composeTestRule.waitForIdle()
            assertThat(calculatedResourceInstances).hasSize(6)
            val sixthInstance = calculatedResourceInstances[5]
            assertThat(sixthInstance).isNotSameInstanceAs(fifthInstance)

            // 7. Change displayCutout to smaller than StatusBar -> should NOT trigger recalculation
            displayCutout = DisplayCutout(right = 200, bottom = 1)
            composeTestRule.waitForIdle()
            assertThat(calculatedResourceInstances).hasSize(6)

            // 8. Change resources -> should trigger recalculation
            resources = createMockResources(isFullWidthShade = false)
            composeTestRule.waitForIdle()
            assertThat(calculatedResourceInstances).hasSize(7)
            assertThat(calculatedResourceInstances[6]).isNotSameInstanceAs(fifthInstance)
        }

    @Test
    fun notifyShadeContainerDimensionsChanged_deduplicatesCallsWithSameDimensions() =
        kosmos.runTest {
            val receivedValues = mutableListOf<ConfigurationBasedDimensions?>()
            val disposable =
                sharedNotificationContainerBinderNotifier.cachedNotificationContainerDimensions
                    .observe(sendCurrentValue = false) { receivedValues.add(it) }

            var alignment by mutableStateOf(Alignment.Start)
            var width by mutableStateOf(100.dp)
            var margins by mutableStateOf(PaddingValues(8.dp))
            var paddings by mutableStateOf(PaddingValues(16.dp))
            var triggerRecomposition by mutableStateOf(0)
            var density: Density? = null

            composeTestRule.setContent {
                density = LocalDensity.current
                // Read triggerRecomposition to force parent recomposition
                if (triggerRecomposition >= 0) {
                    sharedNotificationContainerBinderNotifier.NotifyShadeContainerDimensionsChanged(
                        horizontalAlignment = alignment,
                        width = width,
                        margins = margins,
                        contentPaddingBottom = paddings.calculateBottomPadding(),
                    )
                }
            }

            composeTestRule.waitForIdle()
            val densityNonNull = checkNotNull(density)
            val expectedWidthOriginal = with(densityNonNull) { 100.dp.roundToPx() }

            // Verify initial call
            assertThat(receivedValues).hasSize(1)
            assertThat(receivedValues[0])
                .isEqualTo(
                    ConfigurationBasedDimensions(
                        horizontalPosition = HorizontalPosition.EdgeToMiddle(expectedWidthOriginal),
                        marginStart = with(densityNonNull) { 8.dp.roundToPx() },
                        marginTop = 0,
                        marginEnd = with(densityNonNull) { 8.dp.roundToPx() },
                        marginBottom = with(densityNonNull) { (8 + 16).dp.roundToPx() },
                    )
                )
            receivedValues.clear()

            // Trigger recomposition with SAME parameters
            triggerRecomposition++
            composeTestRule.waitForIdle()
            // Verify it was NOT called again
            assertThat(receivedValues).isEmpty()

            // Trigger recomposition with a DIFFERENT parameter (width)
            width = 200.dp
            composeTestRule.waitForIdle()

            val expectedWidthChange = with(densityNonNull) { 200.dp.roundToPx() }

            // Verify it WAS called again
            assertThat(receivedValues).hasSize(1)
            assertThat(receivedValues[0])
                .isEqualTo(
                    ConfigurationBasedDimensions(
                        horizontalPosition = HorizontalPosition.EdgeToMiddle(expectedWidthChange),
                        marginStart = with(densityNonNull) { 8.dp.roundToPx() },
                        marginTop = 0,
                        marginEnd = with(densityNonNull) { 8.dp.roundToPx() },
                        marginBottom = with(densityNonNull) { (8 + 16).dp.roundToPx() },
                    )
                )

            disposable.dispose()
        }

    @Test
    fun notifyShadeContainerDimensionsChanged_horizontalAlignmentMappedCorrectly() {
        val notifier = SharedNotificationContainerBinderNotifier()
        val receivedValues = mutableListOf<ConfigurationBasedDimensions?>()
        val disposable =
            notifier.cachedNotificationContainerDimensions.observe(sendCurrentValue = false) {
                receivedValues.add(it)
            }

        var alignment by mutableStateOf(Alignment.CenterHorizontally)
        val width = 100.dp
        var margins by mutableStateOf(PaddingValues(8.dp))
        var paddings by mutableStateOf(PaddingValues(16.dp))
        var density: Density? = null

        composeTestRule.setContent {
            density = LocalDensity.current
            notifier.NotifyShadeContainerDimensionsChanged(
                horizontalAlignment = alignment,
                width = width,
                margins = margins,
                contentPaddingBottom = paddings.calculateBottomPadding(),
            )
        }

        composeTestRule.waitForIdle()
        val densityNonNull = checkNotNull(density)
        val expectedWidthPx = with(densityNonNull) { width.roundToPx() }

        // CenterHorizontally -> EdgeToEdge
        assertThat(receivedValues).hasSize(1)
        assertThat(receivedValues[0]?.horizontalPosition).isEqualTo(HorizontalPosition.EdgeToEdge)
        receivedValues.clear()

        // Start -> EdgeToMiddle
        alignment = Alignment.Start
        composeTestRule.waitForIdle()
        assertThat(receivedValues).hasSize(1)
        assertThat(receivedValues[0]?.horizontalPosition)
            .isEqualTo(HorizontalPosition.EdgeToMiddle(expectedWidthPx))
        receivedValues.clear()

        // End -> MiddleToEdge
        alignment = Alignment.End
        composeTestRule.waitForIdle()
        assertThat(receivedValues).hasSize(1)
        assertThat(receivedValues[0]?.horizontalPosition)
            .isEqualTo(HorizontalPosition.MiddleToEdge(expectedWidthPx))

        disposable.dispose()
    }

    private fun createMockResources(isFullWidthShade: Boolean = false): Resources {
        val resources = mock<Resources>()
        whenever(resources.getBoolean(R.bool.config_isFullWidthShade)).thenReturn(isFullWidthShade)
        whenever(resources.configuration).thenReturn(Configuration())
        whenever(resources.getDimensionPixelSize(anyInt())).thenReturn(100)
        return resources
    }

    @Composable
    private fun WithTestResources(resources: Resources, content: @Composable () -> Unit) {
        val context = mock<Context>()
        whenever(context.resources).thenReturn(resources)
        whenever(context.display).thenReturn(mock<Display>())
        whenever(context.applicationContext).thenReturn(context)

        CompositionLocalProvider(
            LocalContext provides context,
            LocalResources provides resources,
            content = content,
        )
    }
}
