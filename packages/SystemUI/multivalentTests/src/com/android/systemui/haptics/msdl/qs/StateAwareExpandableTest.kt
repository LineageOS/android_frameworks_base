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

package com.android.systemui.haptics.msdl.qs

import android.content.ComponentName
import android.content.testableContext
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.ViewGroup
import android.view.ViewRootImpl
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.ActivityTransitionAnimator
import com.android.systemui.animation.DialogCuj
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.TransitionAnimator
import com.android.systemui.animation.TransitionSource
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class StateAwareExpandableTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    private lateinit var baseExpandable: Expandable
    private lateinit var source: TransitionSource
    private lateinit var fakeActivityController: FakeActivityTransitionController
    private lateinit var fakeDialogController: FakeDialogTransitionController

    private var dialogDrawingStarted = false
    private var dialogDrawingEnded = false
    private var activityLaunchIntentStartedCalled = false
    private var activityLaunchStarted = false
    private var activityLaunchEnded = false

    @Before
    fun setUp() {
        fakeActivityController = FakeActivityTransitionController()
        fakeDialogController = FakeDialogTransitionController()
        source = FakeTransitionSource(fakeActivityController, fakeDialogController)
        baseExpandable = Expandable.empty()
        dialogDrawingStarted = false
        dialogDrawingEnded = false
        activityLaunchIntentStartedCalled = false
        activityLaunchStarted = false
        activityLaunchEnded = false
    }

    private fun createWrappedExpandable(): Expandable {
        return baseExpandable.withStateAwareness(
            onDialogDrawingStart = { dialogDrawingStarted = true },
            onDialogDrawingEnd = { dialogDrawingEnded = true },
            onActivityLaunchIntentStarted = { _ -> activityLaunchIntentStartedCalled = true },
            onActivityLaunchTransitionStart = { activityLaunchStarted = true },
            onActivityLaunchTransitionEnd = { activityLaunchEnded = true },
        )
    }

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun withDynamicTargetResolution_sourceAddedLater_isIncludedInWrappedExpandable() {
        val wrappedExpandable = createWrappedExpandable()

        assertThat(wrappedExpandable.transitionSources).isEmpty()

        baseExpandable.addSource(source)

        assertThat(wrappedExpandable.transitionSources).hasSize(1)
        val controller = wrappedExpandable.dialogTransitionController()
        assertThat(controller).isNotNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun withDynamicTargetResolution_activityTransition_triggersCallbacks() {
        baseExpandable.addSource(source)

        val wrappedExpandable = createWrappedExpandable()
        val controller = wrappedExpandable.activityTransitionController()

        assertThat(controller).isNotNull()

        controller!!.onIntentStarted(true)
        assertThat(activityLaunchIntentStartedCalled).isTrue()

        controller.onTransitionAnimationStart(true)
        assertThat(activityLaunchStarted).isTrue()

        controller.onTransitionAnimationEnd(true)
        assertThat(activityLaunchEnded).isTrue()
    }

    @Test
    @DisableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun withoutDynamicTargetResolution_activityTransition_triggersCallbacks() {
        baseExpandable.addSource(source)

        val wrappedExpandable = createWrappedExpandable()
        val controller = wrappedExpandable.activityTransitionController()

        assertThat(controller).isNotNull()

        controller!!.onIntentStarted(true)
        assertThat(activityLaunchIntentStartedCalled).isTrue()

        controller.onTransitionAnimationStart(true)
        assertThat(activityLaunchStarted).isTrue()

        controller.onTransitionAnimationEnd(true)
        assertThat(activityLaunchEnded).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun withDynamicTargetResolution_dialogTransition_triggersCallbacks() {
        baseExpandable.addSource(source)

        val wrappedExpandable = createWrappedExpandable()
        val controller = wrappedExpandable.dialogTransitionController()

        assertThat(controller).isNotNull()

        val frameLayout = FrameLayout(kosmos.testableContext)
        controller!!.startDrawingInOverlayOf(frameLayout)
        assertThat(dialogDrawingStarted).isTrue()

        controller.stopDrawingInOverlay()
        assertThat(dialogDrawingEnded).isTrue()
    }

    @Test
    @DisableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun withoutDynamicTargetResolution_dialogTransition_triggersCallbacks() {
        baseExpandable.addSource(source)

        val wrappedExpandable = createWrappedExpandable()
        val controller = wrappedExpandable.dialogTransitionController()

        assertThat(controller).isNotNull()

        val frameLayout = FrameLayout(kosmos.testableContext)
        controller!!.startDrawingInOverlayOf(frameLayout)
        assertThat(dialogDrawingStarted).isTrue()

        controller.stopDrawingInOverlay()
        assertThat(dialogDrawingEnded).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ANIMATION_LIBRARY_DYNAMIC_TARGET_RESOLUTION)
    fun withDynamicTargetResolution_dialogIdentity_matchesDelegate() {
        baseExpandable.addSource(source)

        val wrappedExpandable = createWrappedExpandable()
        val controller = wrappedExpandable.dialogTransitionController()

        assertThat(controller).isNotNull()
        val dialogIdentity = baseExpandable.dialogTransitionController()!!.dialogIdentity
        assertThat(controller!!.dialogIdentity).isEqualTo(dialogIdentity)
    }

    private class FakeActivityTransitionController : ActivityTransitionAnimator.Controller {
        override lateinit var transitionContainer: ViewGroup
        override val isLaunching: Boolean = true

        override fun createAnimatorState(): TransitionAnimator.State = TransitionAnimator.State()
    }

    private class FakeDialogTransitionController : DialogTransitionAnimator.Controller {
        override val viewRoot: ViewRootImpl? = null
        override val dialogIdentity: Any = Any()
        override val cuj: DialogCuj? = null

        override fun startDrawingInOverlayOf(viewGroup: ViewGroup) {}

        override fun stopDrawingInOverlay() {}

        override fun createTransitionController(): TransitionAnimator.Controller = TODO()

        override fun createExitController(): TransitionAnimator.Controller = TODO()

        override fun shouldAnimateExit(): Boolean = false

        override fun onExitAnimationCancelled() {}

        override fun jankConfigurationBuilder(): InteractionJankMonitor.Configuration.Builder? =
            null
    }

    private class FakeTransitionSource(
        private val activityController: ActivityTransitionAnimator.Controller?,
        private val dialogController: DialogTransitionAnimator.Controller?,
    ) : TransitionSource {
        override var isSourceVisible: Boolean = true
        override var onSourceVisibilityChanged: (Boolean) -> Unit = {}

        override fun activityTransitionController(
            launchCujType: Int?,
            cookie: ActivityTransitionAnimator.TransitionCookie?,
            component: ComponentName?,
            returnCujType: Int?,
            isEphemeral: Boolean,
        ): ActivityTransitionAnimator.Controller? = activityController

        override fun dialogTransitionController(
            cuj: DialogCuj?
        ): DialogTransitionAnimator.Controller? = dialogController
    }
}
