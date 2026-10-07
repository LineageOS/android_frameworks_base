/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.systemui.statusbar.phone

import android.os.Handler
import android.os.PowerManager
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper.RunWithLooper
import android.view.Display
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.internal.jank.Cuj.CUJ_KEYGUARD_AOD_ENTER_ANIMATION
import com.android.internal.jank.InteractionJankMonitor
import com.android.systemui.DejankUtils
import com.android.systemui.Flags.FLAG_GATE_UNLOCKED_SCREEN_OFF_ON_CONTROL
import com.android.systemui.SysuiTestCase
import com.android.systemui.display.domain.interactor.DisplayStateInteractor
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.KeyguardViewMediator
import com.android.systemui.keyguard.WakefulnessLifecycle
import com.android.systemui.power.domain.interactor.ControlScreenOffInteractor
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.ShadeViewController
import com.android.systemui.shade.domain.interactor.PanelExpansionInteractor
import com.android.systemui.shade.domain.interactor.ShadeLockscreenInteractor
import com.android.systemui.statusbar.LiftReveal
import com.android.systemui.statusbar.LightRevealEffect
import com.android.systemui.statusbar.LightRevealScrim
import com.android.systemui.statusbar.NotificationShadeWindowController
import com.android.systemui.statusbar.StatusBarStateControllerImpl
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.eq
import com.android.systemui.util.settings.GlobalSettings
import junit.framework.Assert.assertFalse
import junit.framework.Assert.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mock
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
class UnlockedScreenOffAnimationControllerTest : SysuiTestCase() {

    private lateinit var controller: UnlockedScreenOffAnimationController
    @Mock private lateinit var keyguardViewMediator: KeyguardViewMediator
    @Mock private lateinit var dozeParameters: DozeParameters
    @Mock private lateinit var globalSettings: GlobalSettings
    @Mock private lateinit var centralSurfaces: CentralSurfaces
    @Mock private lateinit var shadeViewController: ShadeViewController
    @Mock private lateinit var shadeLockscreenInteractor: ShadeLockscreenInteractor
    @Mock private lateinit var panelExpansionInteractor: PanelExpansionInteractor
    @Mock private lateinit var notifShadeWindowController: NotificationShadeWindowController
    @Mock private lateinit var lightRevealScrim: LightRevealScrim
    @Mock private lateinit var wakefulnessLifecycle: WakefulnessLifecycle
    @Mock private lateinit var revealEffect: LightRevealEffect
    @Mock private lateinit var statusBarStateController: StatusBarStateControllerImpl
    @Mock private lateinit var interactionJankMonitor: InteractionJankMonitor
    @Mock private lateinit var powerManager: PowerManager
    @Mock private lateinit var displayStateInteractor: DisplayStateInteractor
    @Mock private lateinit var handler: Handler
    @Mock private lateinit var sceneInteractor: SceneInteractor
    @Mock private lateinit var controlScreenOffInteractor: ControlScreenOffInteractor

    val kosmos = testKosmos()

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        whenever(lightRevealScrim.revealEffect).thenReturn(revealEffect)
        whenever(sceneInteractor.transitionState).thenReturn(TransitionState.Idle(Scenes.Gone))
        whenever(displayStateInteractor.isDefaultDisplayOff).thenReturn(MutableStateFlow(false))
        whenever(controlScreenOffInteractor.isControlScreenOff).thenReturn(true)
        controller =
            UnlockedScreenOffAnimationController(
                context,
                wakefulnessLifecycle,
                statusBarStateController,
                { dozeParameters },
                globalSettings,
                { notifShadeWindowController },
                interactionJankMonitor,
                powerManager,
                { shadeLockscreenInteractor },
                { displayStateInteractor },
                handler,
                { sceneInteractor },
                { controlScreenOffInteractor },
            )
        controller.initialize(centralSurfaces, shadeViewController, lightRevealScrim)
    }

    @After
    fun cleanUp() {
        // Tell the screen off controller to cancel the animations and clean up its state, or
        // subsequent tests will act unpredictably as the animator continues running.
        controller.onStartedWakingUp()
    }

    /**
     * The AOD UI is shown during the screen off animation, after a delay to allow the light reveal
     * animation to start. If the device is woken up during the screen off, we should *never* do
     * this.
     *
     * This test confirms that we do show the AOD UI when the device is not woken up
     * (PowerManager#isInteractive = false).
     */
    @Test
    fun testAodUiShownIfNotInteractive() {
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)
        `when`(powerManager.isInteractive).thenReturn(false)
        `when`(displayStateInteractor.isDefaultDisplayOff).thenReturn(MutableStateFlow(false))

        val callbackCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        controller.startAnimation()

        verify(handler).postDelayed(callbackCaptor.capture(), anyLong())

        callbackCaptor.value.run()

        verify(shadeLockscreenInteractor, times(1)).showAodUi()
    }

    @Test
    fun testAodUiShowNotInvokedIfWakingUp() {
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)
        `when`(powerManager.isInteractive).thenReturn(false)
        `when`(displayStateInteractor.isDefaultDisplayOff).thenReturn(MutableStateFlow(false))

        val callbackCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        controller.startAnimation()
        controller.onStartedWakingUp()

        verify(handler).postDelayed(callbackCaptor.capture(), anyLong())

        callbackCaptor.value.run()

        verify(shadeLockscreenInteractor, never()).showAodUi()
    }

    /**
     * The AOD UI is shown during the screen off animation, after a delay to allow the light reveal
     * animation to start. If the device is woken up during the screen off, we should *never* do
     * this.
     *
     * This test confirms that we do not show the AOD UI when the device is woken up during screen
     * off (PowerManager#isInteractive = true).
     */
    @Test
    fun testAodUiNotShownIfInteractive() {
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)
        `when`(powerManager.isInteractive(eq(Display.DEFAULT_DISPLAY))).thenReturn(true)
        `when`(displayStateInteractor.isDefaultDisplayOff).thenReturn(MutableStateFlow(false))

        val callbackCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        controller.startAnimation()

        verify(handler).postDelayed(callbackCaptor.capture(), anyLong())
        callbackCaptor.value.run()

        verify(shadeLockscreenInteractor, never()).showAodUi()
    }

    @Test
    fun testAodUiShownIfGloballyInteractiveButDefaultDisplayNotInteractive() {
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)
        `when`(powerManager.isInteractive()).thenReturn(false)
        `when`(powerManager.isInteractive(eq(Display.DEFAULT_DISPLAY))).thenReturn(false)
        `when`(displayStateInteractor.isDefaultDisplayOff).thenReturn(MutableStateFlow(false))

        val callbackCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        controller.startAnimation()

        verify(handler).postDelayed(callbackCaptor.capture(), anyLong())
        callbackCaptor.value.run()

        verify(shadeLockscreenInteractor).showAodUi()
    }

    @Test
    fun testNoAnimationPlaying_dozeParamsCanNotControlScreenOff() {
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(false)

        assertFalse(controller.shouldPlayUnlockedScreenOffAnimation())
        controller.startAnimation()
        assertFalse(controller.isAnimationPlaying())
    }

    @Test
    fun testNoAnimationPlaying_whenDefaultDisplayIsOff() {
        `when`(displayStateInteractor.isDefaultDisplayOff).thenReturn(MutableStateFlow(true))
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)

        assertFalse(controller.shouldPlayUnlockedScreenOffAnimation())
        controller.startAnimation()
        assertFalse(controller.isAnimationPlaying())
    }

    @Test
    fun testMinMode_noAodUi() {
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)
        `when`(dozeParameters.isMinModeActive()).thenReturn(true)
        `when`(displayStateInteractor.isDefaultDisplayOff).thenReturn(MutableStateFlow(false))

        controller.startAnimation()

        val callbackCaptor = ArgumentCaptor.forClass(Runnable::class.java)
        verify(handler).postDelayed(callbackCaptor.capture(), anyLong())
        callbackCaptor.value.run()

        verify(shadeLockscreenInteractor, never()).showAodUi()
    }

    @Test
    fun testMinMode_usesLiftReveal() {
        DejankUtils.setImmediate(true)
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)
        `when`(dozeParameters.isMinModeActive()).thenReturn(true)
        `when`(displayStateInteractor.isDefaultDisplayOff).thenReturn(MutableStateFlow(false))

        controller.startAnimation()

        verify(lightRevealScrim).revealEffect = LiftReveal

        // Clean up
        DejankUtils.setImmediate(false)
    }

    @Test
    fun testInitializeCalledMultipleTimes_onlyRegistersOnce() {
        // Verify that it was called once in setUp
        verify(wakefulnessLifecycle).addObserver(controller)
        verify(globalSettings)
            .registerContentObserverSync(
                any<android.net.Uri>(),
                any<Boolean>(),
                any<android.database.ContentObserver>(),
            )

        // Call it again
        controller.initialize(centralSurfaces, shadeViewController, lightRevealScrim)

        // Verify that registrations still only happened once in total
        verify(wakefulnessLifecycle).addObserver(controller)
        verify(globalSettings)
            .registerContentObserverSync(
                any<android.net.Uri>(),
                any<Boolean>(),
                any<android.database.ContentObserver>(),
            )
    }

    @Test
    @EnableSceneContainer
    fun testShouldPlayUnlockedScreenOffAnimation_sceneState() {
        whenever(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)
        whenever(sceneInteractor.transitionState).thenReturn(TransitionState.Idle(Scenes.Shade))

        assertFalse(controller.shouldPlayUnlockedScreenOffAnimation())

        whenever(sceneInteractor.transitionState).thenReturn(TransitionState.Idle(Scenes.Gone))

        assertTrue(controller.shouldPlayUnlockedScreenOffAnimation())

        whenever(sceneInteractor.transitionState)
            .thenReturn(
                object :
                    TransitionState.Transition.ChangeScene(
                        fromScene = Scenes.Gone,
                        toScene = Scenes.Lockscreen,
                    ) {
                    override val progress: Float
                        get() = TODO("Not yet implemented")

                    override val progressVelocity: Float
                        get() = TODO("Not yet implemented")

                    override val isInitiatedByUserInput: Boolean
                        get() = TODO("Not yet implemented")

                    override val isUserInputOngoing: Boolean
                        get() = TODO("Not yet implemented")

                    override suspend fun run() {
                        TODO("Not yet implemented")
                    }

                    override fun freezeAndAnimateToCurrentState() {
                        TODO("Not yet implemented")
                    }

                    override val currentScene: SceneKey
                        get() = TODO("Not yet implemented")
                }
            )

        assertTrue(controller.shouldPlayUnlockedScreenOffAnimation())

        whenever(sceneInteractor.transitionState)
            .thenReturn(
                object :
                    TransitionState.Transition.ChangeScene(
                        fromScene = Scenes.Lockscreen,
                        toScene = Scenes.Gone,
                    ) {
                    override val progress: Float
                        get() = TODO("Not yet implemented")

                    override val progressVelocity: Float
                        get() = TODO("Not yet implemented")

                    override val isInitiatedByUserInput: Boolean
                        get() = TODO("Not yet implemented")

                    override val isUserInputOngoing: Boolean
                        get() = TODO("Not yet implemented")

                    override suspend fun run() {
                        TODO("Not yet implemented")
                    }

                    override fun freezeAndAnimateToCurrentState() {
                        TODO("Not yet implemented")
                    }

                    override val currentScene: SceneKey
                        get() = TODO("Not yet implemented")
                }
            )

        assertFalse(controller.shouldPlayUnlockedScreenOffAnimation())
    }

    @Test
    @EnableSceneContainer
    fun underSceneContainer_doesNotEmitCujKeyguardAodEnterAnimation() {
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)
        controller.startAnimation()

        verify(interactionJankMonitor, never())
            .begin(any<View>(), eq(CUJ_KEYGUARD_AOD_ENTER_ANIMATION))
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(FLAG_GATE_UNLOCKED_SCREEN_OFF_ON_CONTROL)
    fun shouldPlayUnlockedScreenOffAnimation_false_ifControlScreenOffFalse() {
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)
        whenever(controlScreenOffInteractor.isControlScreenOff).thenReturn(false)

        assertFalse(controller.shouldPlayUnlockedScreenOffAnimation())
    }

    @Test
    @EnableFlags(FLAG_GATE_UNLOCKED_SCREEN_OFF_ON_CONTROL)
    fun onStartedWakingUp_cancelsInteractionJankMonitor() {
        DejankUtils.setImmediate(true)
        `when`(dozeParameters.canControlUnlockedScreenOff()).thenReturn(true)
        `when`(displayStateInteractor.isDefaultDisplayOff).thenReturn(MutableStateFlow(false))
        whenever(controlScreenOffInteractor.isControlScreenOff).thenReturn(true)

        controller.startAnimation()
        controller.onStartedWakingUp()

        verify(interactionJankMonitor).cancel(eq(CUJ_KEYGUARD_AOD_ENTER_ANIMATION))

        DejankUtils.setImmediate(false)
    }
}
