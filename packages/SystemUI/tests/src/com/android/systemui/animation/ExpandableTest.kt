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

package com.android.systemui.animation

import android.content.ComponentName
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper.RunWithLooper
import android.view.View
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.headline.shared.HeadlineHunAnimation
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper
class ExpandableTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private lateinit var expandable: Expandable
    private lateinit var source1: TransitionSource
    private lateinit var source2: TransitionSource

    @Before
    fun setUp() {
        source1 = mock()
        whenever(source1.priority).thenReturn(TransitionSource.Priority.LOW)
        source2 = mock()
        whenever(source2.priority).thenReturn(TransitionSource.Priority.HIGH)
        expandable = Expandable.empty()
    }

    @Test
    fun addSource_setsVisibilityAndCallback() {
        kosmos.runTest {
            expandable.addSource(source1)

            verify(source1).isSourceVisible = true
            verify(source1).onSourceVisibilityChanged = any()
            assertThat(expandable.transitionSources).contains(source1)
        }
    }

    @Test
    fun removeSource_removesFromSet() {
        kosmos.runTest {
            expandable.addSource(source1)
            expandable.removeSource(source1)

            assertThat(expandable.transitionSources).doesNotContain(source1)
        }
    }

    @Test
    fun updateSourceVisibility_updatesAllSources() {
        expandable.addSource(source1)
        expandable.addSource(source2)

        // Find the callback that was registered on source1 (it's the same for all sources)
        val callbackCapture = argumentCaptor<(Boolean) -> Unit>()
        verify(source1).onSourceVisibilityChanged = callbackCapture.capture()
        val callback = callbackCapture.firstValue

        // Trigger callback
        callback.invoke(false)

        verify(source1).isSourceVisible = false
        verify(source2).isSourceVisible = false
    }

    @Test
    fun dialogTransitionController_returnsWrappedController() {
        val mockController = mock<DialogTransitionAnimator.Controller>()
        whenever(source1.dialogTransitionController(anyOrNull())).thenReturn(mockController)
        expandable.addSource(source1)

        val controller = expandable.dialogTransitionController()

        assertThat(controller).isNotNull()
        assertThat(controller?.dialogIdentity).isSameInstanceAs(expandable)
    }

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun activityTransitionController_returnsControllerFromSource() {
        val mockController = mock<ActivityTransitionAnimator.Controller>()
        whenever(
                source1.activityTransitionController(
                    anyOrNull(),
                    anyOrNull(),
                    anyOrNull(),
                    anyOrNull(),
                    anyOrNull(),
                )
            )
            .thenReturn(mockController)
        expandable.addSource(source1)

        val controller = expandable.activityTransitionController()

        assertThat(controller).isSameInstanceAs(mockController)
    }

    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_SHARED_CONTAINER)
    @Test
    fun containerTransitionController_returnsControllerFromSource() {
        kosmos.runTest {
            var started = false
            var ended = false
            val containerController =
                FakeSharedContainerTransitionController(
                    FrameLayout(context),
                    onStart = { started = true },
                    onEnd = { ended = true },
                )
            whenever(source1.containerTransitionController()).thenReturn(containerController)
            expandable.addSource(source1)

            val controller = expandable.containerTransitionController(isTarget = true)
            assertThat(controller).isNotNull()

            val internalController = controller!!.createTransitionController()
            internalController.onTransitionAnimationStart(isExpandingFullyAbove = true)
            assertThat(started).isTrue()

            internalController.onTransitionAnimationEnd(isExpandingFullyAbove = true)
            assertThat(ended).isTrue()
        }
    }

    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_SHARED_CONTAINER)
    @Test
    fun containerTransitionController_setsPresent() {
        kosmos.runTest {
            val containerController = FakeSharedContainerTransitionController(FrameLayout(context))
            whenever(source1.containerTransitionController()).thenReturn(containerController)
            expandable.addSource(source1)
            assertThat(expandable.shouldBePresent(default = true)).isTrue()
            assertThat(expandable.shouldBePresent(default = false)).isFalse()

            var controller = expandable.containerTransitionController(isTarget = false)
            assertThat(expandable.shouldBePresent(default = false)).isTrue()
            var internalController = controller!!.createTransitionController()
            internalController.onTransitionAnimationStart(isExpandingFullyAbove = true)
            assertThat(expandable.shouldBePresent(default = false)).isTrue()
            internalController.onTransitionAnimationEnd(isExpandingFullyAbove = true)
            assertThat(expandable.shouldBePresent(default = false)).isFalse()

            controller = expandable.containerTransitionController(isTarget = true)
            assertThat(expandable.shouldBePresent(default = false)).isTrue()
            internalController = controller!!.createTransitionController()
            internalController.onTransitionAnimationStart(isExpandingFullyAbove = true)
            assertThat(expandable.shouldBePresent(default = false)).isTrue()
            internalController.onTransitionAnimationEnd(isExpandingFullyAbove = true)
            assertThat(expandable.shouldBePresent(default = false)).isFalse()
        }
    }

    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_SHARED_CONTAINER)
    @Test
    fun containerTransitionController_setsInvisible_onlyIfTarget() {
        kosmos.runTest {
            val containerController = FakeSharedContainerTransitionController(FrameLayout(context))
            whenever(source1.containerTransitionController()).thenReturn(containerController)
            expandable.addSource(source1)
            assertThat(expandable.shouldBeVisible(default = true)).isTrue()
            assertThat(expandable.shouldBeVisible(default = false)).isFalse()

            var controller = expandable.containerTransitionController(isTarget = false)
            assertThat(expandable.shouldBeVisible(default = true)).isTrue()
            var internalController = controller!!.createTransitionController()
            internalController.onTransitionAnimationStart(isExpandingFullyAbove = true)
            assertThat(expandable.shouldBeVisible(default = true)).isTrue()
            internalController.onTransitionAnimationProgress(
                state =
                    TransitionAnimator.State(
                            left = 0,
                            top = 0,
                            right = 100,
                            bottom = 100,
                            topCornerRadius = 40f,
                            bottomCornerRadius = 40f,
                        )
                        .apply { visible = false },
                progress = 0.5f,
                linearProgress = 0.5f,
            )
            assertThat(expandable.shouldBeVisible(default = true)).isTrue()
            internalController.onTransitionAnimationProgress(
                state =
                    TransitionAnimator.State(
                            left = 0,
                            top = 0,
                            right = 100,
                            bottom = 100,
                            topCornerRadius = 40f,
                            bottomCornerRadius = 40f,
                        )
                        .apply { visible = true },
                progress = 0.5f,
                linearProgress = 0.5f,
            )
            assertThat(expandable.shouldBeVisible(default = true)).isTrue()
            internalController.onTransitionAnimationEnd(isExpandingFullyAbove = true)
            assertThat(expandable.shouldBeVisible(default = true)).isTrue()

            controller = expandable.containerTransitionController(isTarget = true)
            assertThat(expandable.shouldBeVisible(default = true)).isFalse()
            internalController = controller!!.createTransitionController()
            internalController.onTransitionAnimationStart(isExpandingFullyAbove = true)
            assertThat(expandable.shouldBeVisible(default = true)).isFalse()
            internalController.onTransitionAnimationProgress(
                state =
                    TransitionAnimator.State(
                            left = 0,
                            top = 0,
                            right = 100,
                            bottom = 100,
                            topCornerRadius = 40f,
                            bottomCornerRadius = 40f,
                        )
                        .apply { visible = false },
                progress = 0.5f,
                linearProgress = 0.5f,
            )
            assertThat(expandable.shouldBeVisible(default = true)).isFalse()
            internalController.onTransitionAnimationProgress(
                state =
                    TransitionAnimator.State(
                            left = 0,
                            top = 0,
                            right = 100,
                            bottom = 100,
                            topCornerRadius = 40f,
                            bottomCornerRadius = 40f,
                        )
                        .apply { visible = true },
                progress = 0.5f,
                linearProgress = 0.5f,
            )
            assertThat(expandable.shouldBeVisible(default = true)).isTrue()
            internalController.onTransitionAnimationStart(isExpandingFullyAbove = true)
            assertThat(expandable.shouldBeVisible(default = true)).isTrue()
        }
    }

    @Test
    fun fromView_createsExpandableWithSource() {
        kosmos.runTest {
            val view = View(context)
            val expandableFromView = Expandable.fromView(view)

            assertThat(expandableFromView.transitionSources).hasSize(1)
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun requiredTransitionSource_throwsIfEmptyAndFlagDisabled() {
        val emptyExpandable = Expandable.empty()

        // dialogTransitionController calls requiredTransitionSource internally
        try {
            emptyExpandable.dialogTransitionController()
            assertThat(false).isTrue() // Should have thrown
        } catch (e: IllegalStateException) {
            assertThat(e.message).contains("No TransitionSource found")
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun requiredTransitionSource_returnsNullIfEmptyAndFlagEnabled() {
        val emptyExpandable = Expandable.empty()

        assertThat(emptyExpandable.dialogTransitionController()).isNull()
    }

    @Test
    fun activityTransitionController_withParams_callsSourceWithSameParams() {
        val mockController = mock<ActivityTransitionAnimator.Controller>()
        val launchCujType = 10
        val cookie = mock<ActivityTransitionAnimator.TransitionCookie>()
        val component = ComponentName("pkg", "cls")
        val returnCujType = 20
        val isEphemeral = false

        whenever(
                source1.activityTransitionController(
                    eq(launchCujType),
                    eq(cookie),
                    eq(component),
                    eq(returnCujType),
                    eq(isEphemeral),
                )
            )
            .thenReturn(mockController)

        expandable.addSource(source1)
        val controller =
            expandable.activityTransitionController(
                launchCujType,
                cookie,
                component,
                returnCujType,
                isEphemeral,
            )

        assertThat(controller).isSameInstanceAs(mockController)
    }

    @Test
    fun activityTransitionController_prioritizesSources() {
        kosmos.runTest {
            val launchCujType = 10
            val cookie = mock<ActivityTransitionAnimator.TransitionCookie>()
            val component = ComponentName("pkg", "cls")
            val returnCujType = 20
            val isEphemeral = false

            // Low priority source only
            expandable.addSource(source1)
            expandable.activityTransitionController(
                launchCujType,
                cookie,
                component,
                returnCujType,
                isEphemeral,
            )
            verify(source1)
                .activityTransitionController(
                    eq(launchCujType),
                    eq(cookie),
                    eq(component),
                    eq(returnCujType),
                    eq(isEphemeral),
                )

            // Low priority added first, high priority added next
            Mockito.clearInvocations(source1, source2)
            expandable.addSource(source2)
            expandable.activityTransitionController(
                launchCujType,
                cookie,
                component,
                returnCujType,
                isEphemeral,
            )
            verify(source2)
                .activityTransitionController(
                    eq(launchCujType),
                    eq(cookie),
                    eq(component),
                    eq(returnCujType),
                    eq(isEphemeral),
                )

            // High priority only
            Mockito.clearInvocations(source1, source2)
            expandable.removeSource(source1)
            expandable.activityTransitionController(
                launchCujType,
                cookie,
                component,
                returnCujType,
                isEphemeral,
            )
            verify(source2)
                .activityTransitionController(
                    eq(launchCujType),
                    eq(cookie),
                    eq(component),
                    eq(returnCujType),
                    eq(isEphemeral),
                )

            // High priority added first, low priority added next
            Mockito.clearInvocations(source1, source2)
            expandable.addSource(source1)
            expandable.activityTransitionController(
                launchCujType,
                cookie,
                component,
                returnCujType,
                isEphemeral,
            )
            verify(source2)
                .activityTransitionController(
                    eq(launchCujType),
                    eq(cookie),
                    eq(component),
                    eq(returnCujType),
                    eq(isEphemeral),
                )
        }
    }

    @Test
    fun dialogTransitionController_prioritizesSources() {
        kosmos.runTest {
            val cujType = mock<DialogCuj>()

            // Low priority source only
            expandable.addSource(source1)
            expandable.dialogTransitionController(cujType)
            verify(source1).dialogTransitionController(cujType)

            // Low priority added first, high priority added next
            Mockito.clearInvocations(source1, source2)
            expandable.addSource(source2)
            expandable.dialogTransitionController(cujType)
            verify(source2).dialogTransitionController(cujType)

            // High priority only
            Mockito.clearInvocations(source1, source2)
            expandable.removeSource(source1)
            expandable.dialogTransitionController(cujType)
            verify(source2).dialogTransitionController(cujType)

            // High priority added first, low priority added next
            Mockito.clearInvocations(source1, source2)
            expandable.addSource(source1)
            expandable.dialogTransitionController(cujType)
            verify(source2).dialogTransitionController(cujType)
        }
    }

    @Test
    @EnableFlags(HeadlineHunAnimation.FLAG_NAME)
    fun testVisibilityOverrides() = kosmos.runTest {
        expandable.markWaitingToAnimateIn()
        assertThat(expandable.shouldBeVisible(default = true)).isFalse()

        expandable.resetVisibilityOverrides()
        assertThat(expandable.shouldBeVisible(default = true)).isTrue()
    }
}
