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

package com.android.systemui.screencapture.ui

import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.view.KeyEvent
import android.view.accessibility.AccessibilityManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.SysuiTestCase
import com.android.systemui.mediaprojection.MediaProjectionMetricsLogger
import com.android.systemui.screencapture.common.ScreenCaptureComponent
import com.android.systemui.screencapture.sharescreen.domain.interactor.ShareScreenSessionManager
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class ShareScreenActivityTest : SysuiTestCase() {

    @Test
    fun shareScreenActivity_manifest_finishOnCloseSystemDialogsIsFalse() {
        val componentName = ComponentName(context, ShareScreenActivity::class.java)
        val activityInfo = context.packageManager.getActivityInfo(componentName, 0)

        // Check if the FLAG_FINISH_ON_CLOSE_SYSTEM_DIALOGS (0x100) is present in the flags.
        // This flag corresponds to the android:finishOnCloseSystemDialogs manifest attribute.
        val hasFinishOnCloseFlag =
            (activityInfo.flags and ActivityInfo.FLAG_FINISH_ON_CLOSE_SYSTEM_DIALOGS) != 0

        assertWithMessage(
                "ShareScreenActivity must have finishOnCloseSystemDialogs set to false " +
                    "to prevent dismissal when interacting with the taskbar."
            )
            .that(hasFinishOnCloseFlag)
            .isFalse()
    }

    /**
     * Verifies that when a custom key listener is registered, any dispatched key event is forwarded
     * to it and consumes the event if the listener returns true.
     *
     * Impact: Confirms that custom keyboard shortcut logic in Compose can successfully intercept
     * key inputs from the activity window level.
     */
    @Test
    fun dispatchKeyEvent_delegatesToRegisteredListener() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val activity = createShareScreenActivity()

            var keyEventReceived: KeyEvent? = null
            activity.setKeyListener(
                object : ShareScreenActivity.ActivityKeyListener {
                    override fun onKeyEvent(event: KeyEvent): Boolean {
                        keyEventReceived = event
                        return true
                    }
                }
            )

            val enterEvent = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)
            val consumed = activity.dispatchKeyEvent(enterEvent)

            assertThat(consumed).isTrue()
            assertThat(keyEventReceived).isEqualTo(enterEvent)
        }
    }

    /**
     * Verifies that when a custom listener is registered but does not consume/handle the key event
     * (returns false), the event falls back to the superclass.
     *
     * Impact: Ensures keys that the listener is not designed to handle (such as the volume buttons
     * or back navigation keys) are allowed to fall through and trigger standard system behaviors.
     */
    @Test
    fun dispatchKeyEvent_listenerDoesNotConsume_delegatesToSuper() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val activity = createShareScreenActivity()

            // Register a key listener that does NOT consume the event.
            activity.setKeyListener(
                object : ShareScreenActivity.ActivityKeyListener {
                    override fun onKeyEvent(event: KeyEvent): Boolean {
                        return false
                    }
                }
            )

            val backEvent = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)

            // Since the listener returned false, the key event should not be swallowed
            // and should fallback to super.dispatchKeyEvent (throwing NPE due to null window).
            try {
                activity.dispatchKeyEvent(backEvent)
                org.junit.Assert.fail("Expected NullPointerException from super.dispatchKeyEvent()")
            } catch (e: NullPointerException) {
                // Passed: Key event fell through listener and delegated to super.
            }
        }
    }

    private fun createShareScreenActivity(): ShareScreenActivity {
        val mockBuilder: ScreenCaptureComponent.Builder = mock()
        val mockMetricsLogger: MediaProjectionMetricsLogger = mock()
        val mockAccessibilityManager: AccessibilityManager = mock()
        val mockSessionManager: ShareScreenSessionManager = mock()

        return ShareScreenActivity(
            mockBuilder,
            mockMetricsLogger,
            mockAccessibilityManager,
            mockSessionManager,
        )
    }
}
