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

package com.android.systemui.window.ui

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.SurfaceControl
import android.view.View
import android.view.ViewRootImpl
import android.view.ViewTreeObserver
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DEPTH_CONTROLLER_CLEANUP
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmos
import com.android.systemui.window.shared.model.BlurEffect
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
@UiThreadTest
class BlurChoreographerTest : SysuiTestCase() {

    private val kosmos = testKosmos()

    private val underTest = kosmos.defaultBlurChoreographer

    private val mockViewRootImpl: ViewRootImpl = mock()
    private val mockSurfaceControl: SurfaceControl = mock()
    private val mockViewTreeObserver: ViewTreeObserver = mock()

    @Before
    fun setUp() {
        whenever(kosmos.mockWindowRootView.viewTreeObserver).thenReturn(mockViewTreeObserver)
        whenever(mockViewTreeObserver.isAlive).thenReturn(true)

        // Synchronous task execution for View.post
        whenever(kosmos.mockWindowRootView.post(any())).thenAnswer { invocation ->
            val runnable = invocation.getArgument<Runnable>(0)
            runnable.run()
            true
        }
    }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun applyBlur_surfaceValid_schedulesFrameCallback() =
        kosmos.runTest {
            setupSurfaceValidity(isValid = true)

            underTest.applyBlur(BlurEffect(89f, 0.95f))

            verify(mockBlurUtils).prepareBlur(89)
            verify(mockChoreographer).postFrameCallback(any())
            verify(mockViewTreeObserver, never()).addOnDrawListener(any())
        }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun applyBlur_surfaceInvalid_registersOnDrawListenerAndReturnsEarly() =
        kosmos.runTest {
            setupSurfaceValidity(isValid = false)

            underTest.applyBlur(BlurEffect(89f, 0.95f))

            verify(mockBlurUtils, never()).prepareBlur(any())
            verify(mockChoreographer, never()).postFrameCallback(any())
            verify(mockViewTreeObserver).addOnDrawListener(any())
            verify(mockWindowRootView).addOnAttachStateChangeListener(any())
        }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun onDrawTrigger_surfaceBecomesValid_retriesAndSchedulesBlur() =
        kosmos.runTest {
            setupSurfaceValidity(isValid = false)
            underTest.applyBlur(BlurEffect(89f, 0.95f))

            val drawListenerCaptor = argumentCaptor<ViewTreeObserver.OnDrawListener>()
            verify(mockViewTreeObserver).addOnDrawListener(drawListenerCaptor.capture())

            // Simulate surface becoming valid
            setupSurfaceValidity(isValid = true)

            // Trigger draw pass
            val registeredCallback = drawListenerCaptor.firstValue
            registeredCallback.onDraw()

            // Verify unregistration happens first (one-shot)
            verify(mockViewTreeObserver).removeOnDrawListener(registeredCallback)
            verify(mockWindowRootView).removeOnAttachStateChangeListener(any())

            // Verify retry successful scheduling
            verify(mockBlurUtils).prepareBlur(89)
            verify(mockChoreographer).postFrameCallback(any())
        }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun newRequest_whileRetryPending_cancelsOldRetryAndSchedulesNew() =
        kosmos.runTest {
            setupSurfaceValidity(isValid = false)
            underTest.applyBlur(BlurEffect(89f, 0.95f))

            val drawListenerCaptor = argumentCaptor<ViewTreeObserver.OnDrawListener>()
            verify(mockViewTreeObserver).addOnDrawListener(drawListenerCaptor.capture())

            // New request comes in, surface is now valid
            setupSurfaceValidity(isValid = true)
            underTest.applyBlur(BlurEffect(50f, 0.95f))

            // Verify draw listener is unregistered immediately by the new request
            val registeredListener = drawListenerCaptor.firstValue
            verify(mockViewTreeObserver).removeOnDrawListener(registeredListener)

            // Now trigger the old, already-queued draw callback (simulating post execution delay)
            registeredListener.onDraw()

            // Verify that the 89px retry does NOT execute because it was cleared (cancelled)
            verify(mockBlurUtils, never()).prepareBlur(89)
            // Verify that the 50px successfully got scheduled
            verify(mockBlurUtils).prepareBlur(50)
            verify(mockChoreographer, times(1)).postFrameCallback(any())
        }

    @Test
    @EnableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun viewDetached_whileRetryPending_cleansUpDrawListener() =
        kosmos.runTest {
            setupSurfaceValidity(isValid = false)
            underTest.applyBlur(BlurEffect(89f, 0.95f))

            val attachListenerCaptor = argumentCaptor<View.OnAttachStateChangeListener>()
            verify(mockWindowRootView)
                .addOnAttachStateChangeListener(attachListenerCaptor.capture())

            val drawListenerCaptor = argumentCaptor<ViewTreeObserver.OnDrawListener>()
            verify(mockViewTreeObserver).addOnDrawListener(drawListenerCaptor.capture())

            // Simulate View Detachment
            attachListenerCaptor.firstValue.onViewDetachedFromWindow(mockWindowRootView)

            // Verify draw listener cleaned up on detachment
            verify(mockViewTreeObserver).removeOnDrawListener(drawListenerCaptor.firstValue)
            verify(mockWindowRootView)
                .removeOnAttachStateChangeListener(attachListenerCaptor.firstValue)
        }

    @Test
    @DisableFlags(FLAG_DEPTH_CONTROLLER_CLEANUP)
    fun applyBlur_cleanupFlagDisabled_retainsLegacyNoRetryBehavior() =
        kosmos.runTest {
            setupSurfaceValidity(isValid = false)

            underTest.applyBlur(BlurEffect(89f, 0.95f))

            // Verify that we do NOT register any retry listeners since cleanup flag is disabled
            verify(mockViewTreeObserver, never()).addOnDrawListener(any())
            verify(mockChoreographer, never()).postFrameCallback(any())
        }

    private fun Kosmos.setupSurfaceValidity(isValid: Boolean) {
        whenever(mockWindowRootView.viewRootImpl).thenReturn(mockViewRootImpl)
        whenever(mockViewRootImpl.surfaceControl).thenReturn(mockSurfaceControl)
        whenever(mockSurfaceControl.isValid).thenReturn(isValid)
    }
}
