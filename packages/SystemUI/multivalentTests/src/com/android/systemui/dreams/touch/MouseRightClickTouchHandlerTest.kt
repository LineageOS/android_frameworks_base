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
package com.android.systemui.dreams.touch

import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.UiEventLogger
import com.android.systemui.SysuiTestCase
import com.android.systemui.ambient.touch.TouchHandler
import com.android.systemui.dreams.DreamOverlayContainerView
import com.android.systemui.dreams.ui.metrics.DreamSwitcherUiEvent
import com.android.systemui.dreams.ui.viewmodel.dreamDialogController
import com.android.systemui.dreams.ui.viewmodel.fake
import com.android.systemui.haptics.fake
import com.android.systemui.haptics.vibratorHelper
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.shared.system.InputChannelCompat
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class MouseRightClickTouchHandlerTest : SysuiTestCase() {
    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val Kosmos.session: TouchHandler.TouchSession by Kosmos.Fixture { mock() }

    private val Kosmos.containerView: DreamOverlayContainerView by
        Kosmos.Fixture { DreamOverlayContainerView(context, null) }

    private val Kosmos.inputListenerCaptor by
        Kosmos.Fixture { argumentCaptor<InputChannelCompat.InputEventListener>() }

    private val Kosmos.uiEventLogger: UiEventLogger by Kosmos.Fixture { mock() }

    private val Kosmos.underTest: MouseRightClickTouchHandler by
        Kosmos.Fixture {
            MouseRightClickTouchHandler(
                vibratorHelper,
                containerView,
                dreamDialogController,
                dreamTouchHandlerLogger,
                uiEventLogger,
            )
        }

    @Test
    fun onSessionStart_registersListener() =
        kosmos.runTest {

            // WHEN a new session starts
            underTest.onSessionStart(session)

            // THEN a listener is registered
            verify(session).registerInputListener(inputListenerCaptor.capture())
            assertThat(inputListenerCaptor.firstValue).isNotNull()
        }

    @Test
    fun onUp_popsSession() =
        kosmos.runTest {
            underTest.onSessionStart(session)
            verify(session).registerInputListener(inputListenerCaptor.capture())

            // Up event
            val upEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, 0f, 0f, 0)
            inputListenerCaptor.firstValue.onInputEvent(upEvent)

            verify(session).pop()
        }

    @Test
    fun onCancel_popsSession() =
        kosmos.runTest {
            underTest.onSessionStart(session)
            verify(session).registerInputListener(inputListenerCaptor.capture())

            // Cancel event
            val cancelEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            inputListenerCaptor.firstValue.onInputEvent(cancelEvent)

            verify(session).pop()
        }

    @Test
    fun onRightClick_showsSwitcher() =
        kosmos.runTest {
            underTest.onSessionStart(session)
            verify(session).registerInputListener(inputListenerCaptor.capture())

            val event = mock<MotionEvent> {
                on { actionMasked }.thenReturn(MotionEvent.ACTION_DOWN)
                on { action }.thenReturn(MotionEvent.ACTION_DOWN)
                on { buttonState }.thenReturn(MotionEvent.BUTTON_SECONDARY)
            }
            inputListenerCaptor.firstValue.onInputEvent(event)

            // THEN the switcher is shown
            assertThat(dreamDialogController.fake.dialogShowing).isTrue()

            // THEN the event is logged
            verify(uiEventLogger).log(DreamSwitcherUiEvent.DREAM_SWITCHER_LONG_PRESS)
        }

    @Test
    fun onRightClick_pilfers() =
        kosmos.runTest {
            underTest.onSessionStart(session)
            verify(session).registerInputListener(inputListenerCaptor.capture())

            val event = mock<MotionEvent> {
                on { actionMasked }.thenReturn(MotionEvent.ACTION_DOWN)
                on { action }.thenReturn(MotionEvent.ACTION_DOWN)
                on { buttonState }.thenReturn(MotionEvent.BUTTON_SECONDARY)
            }
            inputListenerCaptor.firstValue.onInputEvent(event)

            // THEN the session pilfers pointers
            verify(session).pilfer()
        }

    @Test
    fun onRightClick_vibrates() =
        kosmos.runTest {
            underTest.onSessionStart(session)
            verify(session).registerInputListener(inputListenerCaptor.capture())

            val event = mock<MotionEvent> {
                on { actionMasked }.thenReturn(MotionEvent.ACTION_DOWN)
                on { action }.thenReturn(MotionEvent.ACTION_DOWN)
                on { buttonState }.thenReturn(MotionEvent.BUTTON_SECONDARY)
            }
            inputListenerCaptor.firstValue.onInputEvent(event)

            // THEN the device vibrates
            assertThat(
                    vibratorHelper.fake.timesVibratedWithHapticFeedbackConstant(
                        HapticFeedbackConstants.LONG_PRESS
                    )
                )
                .isEqualTo(1)
        }
}
