/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.systemui.settings.brightness

import android.content.Intent
import android.graphics.Rect
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManagerPolicyConstants.EXTRA_FROM_BRIGHTNESS_KEY
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.FlakyTest
import androidx.test.filters.SmallTest
import androidx.test.rule.ActivityTestRule
import com.android.systemui.SysuiTestCase
import com.android.systemui.activity.SingleActivityFactory
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.brightness.ui.viewmodel.brightnessSliderViewModelFactory
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.desktop.domain.interactor.DesktopInteractor
import com.android.systemui.desktop.domain.interactor.desktopInteractor
import com.android.systemui.res.R
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.shared.Flags
import com.android.systemui.statusbar.policy.AccessibilityManagerWrapper
import com.android.systemui.testKosmos
import com.android.systemui.util.concurrency.DelayableExecutor
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.mockito.whenever
import com.android.systemui.util.time.FakeSystemClock
import com.android.systemui.volume.dialog.domain.interactor.ExpandedAudioTileDetailsFeatureInteractor
import com.android.systemui.volume.dialog.domain.interactor.expandedAudioTileDetailsFeatureInteractor
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.timeout
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.eq
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper
@DisableFlags(Flags.FLAG_BRIGHTNESS_SYSTEM_UI_DIALOG)
class BrightnessDialogTest : SysuiTestCase() {

    private val viewId = R.id.brightness_dialog_slider

    @Mock private lateinit var accessibilityMgr: AccessibilityManagerWrapper
    @Mock private lateinit var shadeInteractor: ShadeInteractor
    @Mock private lateinit var broadcastSender: BroadcastSender

    private val kosmos = testKosmos()

    private val clock = FakeSystemClock()
    private val mainExecutor = FakeExecutor(clock)

    private val onDestroyLatch = CountDownLatch(1)

    companion object {
        var sTestUserId: Int? = null
    }

    @Rule(order = 200)
    @JvmField
    var activityRule =
        ActivityTestRule(
            /* activityFactory= */ SingleActivityFactory {
                TestDialog(
                    mainExecutor,
                    accessibilityMgr,
                    shadeInteractor,
                    broadcastSender,
                    kosmos.desktopInteractor,
                    kosmos.expandedAudioTileDetailsFeatureInteractor,
                    kosmos.brightnessSliderViewModelFactory,
                    onDestroyLatch,
                )
            },
            /* initialTouchMode= */ false,
            /* launchActivity= */ false,
        )

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        whenever(shadeInteractor.isAnyExpanded).thenReturn(MutableStateFlow(false))
        whenever(shadeInteractor.isQsExpanded).thenReturn(MutableStateFlow(false))
    }

    @After
    fun tearDown() {
        activityRule.finishActivity()
        onDestroyLatch.await()
    }

    @Test
    fun testGestureExclusion() {
        activityRule.launchActivity(Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG))
        val frame = activityRule.activity.requireViewById<View>(viewId)

        val lp = frame.layoutParams as ViewGroup.MarginLayoutParams
        val horizontalMargin = 0
        assertThat(lp.leftMargin).isEqualTo(horizontalMargin)
        assertThat(lp.rightMargin).isEqualTo(horizontalMargin)

        assertThat(frame.systemGestureExclusionRects.size).isEqualTo(1)
        val exclusion = frame.systemGestureExclusionRects[0]
        assertThat(exclusion)
            .isEqualTo(Rect(-horizontalMargin, 0, frame.width + horizontalMargin, frame.height))
    }

    @Test
    fun testTimeout() {
        `when`(
                accessibilityMgr.getRecommendedTimeoutMillis(
                    eq(BrightnessDialog.DIALOG_TIMEOUT_MILLIS),
                    anyInt(),
                )
            )
            .thenReturn(BrightnessDialog.DIALOG_TIMEOUT_MILLIS)
        val intent = Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG)
        intent.putExtra(EXTRA_FROM_BRIGHTNESS_KEY, true)
        activityRule.launchActivity(intent)

        assertThat(activityRule.activity.isFinishing()).isFalse()

        clock.advanceTime(BrightnessDialog.DIALOG_TIMEOUT_MILLIS.toLong())
        assertThat(activityRule.activity.isFinishing()).isTrue()
    }

    @Test
    fun testRestartTimeout() {
        `when`(
                accessibilityMgr.getRecommendedTimeoutMillis(
                    eq(BrightnessDialog.DIALOG_TIMEOUT_MILLIS),
                    anyInt(),
                )
            )
            .thenReturn(BrightnessDialog.DIALOG_TIMEOUT_MILLIS)
        val intent = Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG)
        intent.putExtra(EXTRA_FROM_BRIGHTNESS_KEY, true)
        activityRule.launchActivity(intent)

        assertThat(activityRule.activity.isFinishing()).isFalse()

        val timeout = BrightnessDialog.DIALOG_TIMEOUT_MILLIS.toLong()
        val halfTimeout = timeout / 2
        val remainingTimeout = timeout - halfTimeout

        clock.advanceTime(halfTimeout)
        // Restart the timeout
        activityRule.runOnUiThread { activityRule.activity.onResume() }

        clock.advanceTime(remainingTimeout)
        // The dialog should not have disappeared yet
        assertThat(activityRule.activity.isFinishing()).isFalse()

        clock.advanceTime(halfTimeout)
        assertThat(activityRule.activity.isFinishing()).isTrue()
    }

    @Test
    fun testRestartTimeoutOnArrowKey() {
        `when`(
                accessibilityMgr.getRecommendedTimeoutMillis(
                    eq(BrightnessDialog.DIALOG_TIMEOUT_MILLIS),
                    anyInt(),
                )
            )
            .thenReturn(BrightnessDialog.DIALOG_TIMEOUT_MILLIS)
        val intent = Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG)
        intent.putExtra(EXTRA_FROM_BRIGHTNESS_KEY, true)
        activityRule.launchActivity(intent)

        assertThat(activityRule.activity.isFinishing()).isFalse()

        val timeout = BrightnessDialog.DIALOG_TIMEOUT_MILLIS.toLong()
        val halfTimeout = timeout / 2
        val remainingTimeout = timeout - halfTimeout

        clock.advanceTime(halfTimeout)
        // Restart the timeout by simulating a right arrow key
        activityRule.runOnUiThread {
            activityRule.activity.dispatchKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)
            )
            activityRule.activity.dispatchKeyEvent(
                KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)
            )
        }

        clock.advanceTime(remainingTimeout)
        // The dialog should not have disappeared yet
        assertThat(activityRule.activity.isFinishing()).isFalse()

        // Restart the timeout by simulating a left arrow key
        activityRule.runOnUiThread {
            activityRule.activity.dispatchKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)
            )
            activityRule.activity.dispatchKeyEvent(
                KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT)
            )
        }

        clock.advanceTime(halfTimeout)
        // The dialog should not have disappeared yet
        assertThat(activityRule.activity.isFinishing()).isFalse()

        clock.advanceTime(remainingTimeout)
        assertThat(activityRule.activity.isFinishing()).isTrue()
    }

    @Test
    fun testNoTimeoutIfNotStartedByBrightnessKey() {
        `when`(
                accessibilityMgr.getRecommendedTimeoutMillis(
                    eq(BrightnessDialog.DIALOG_TIMEOUT_MILLIS),
                    anyInt(),
                )
            )
            .thenReturn(BrightnessDialog.DIALOG_TIMEOUT_MILLIS)
        activityRule.launchActivity(Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG))

        assertThat(activityRule.activity.isFinishing()).isFalse()

        clock.advanceTime(BrightnessDialog.DIALOG_TIMEOUT_MILLIS.toLong())
        assertThat(activityRule.activity.isFinishing()).isFalse()
    }

    @OptIn(FlowPreview::class)
    @FlakyTest(bugId = 326186573)
    @Test
    fun testFinishOnAnyExpanded() = runTest {
        val isAnyExpanded = MutableStateFlow(false)
        `when`(shadeInteractor.isAnyExpanded).thenReturn(isAnyExpanded)
        activityRule.launchActivity(Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG))

        assertThat(activityRule.activity.isFinishing()).isFalse()

        isAnyExpanded.value = true
        // Observe the activity's state until is it finishing or the timeout is reached, whatever
        // comes first. This fixes the flakiness seen when using advanceUntilIdle().
        activityRule.activity.finishing.timeout(100.milliseconds).takeWhile { !it }.collect {}
        assertThat(activityRule.activity.isFinishing()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_BRIGHTNESS_DIALOG_ON_SYSTEM_USER)
    fun testFinishIfNotUser0() = runTest {
        sTestUserId = UserHandle.USER_CURRENT
        activityRule.launchActivity(Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG))

        activityRule.activity.finishing.timeout(100.milliseconds).takeWhile { !it }.collect {}
        // Should be finished if not on user 0
        assertThat(activityRule.activity.isFinishing()).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_BRIGHTNESS_DIALOG_ON_SYSTEM_USER)
    fun testDoesNotFinishIfUser0() = runTest {
        sTestUserId = UserHandle.USER_SYSTEM
        activityRule.launchActivity(Intent(Intent.ACTION_SHOW_BRIGHTNESS_DIALOG))

        assertThat(activityRule.activity.isFinishing()).isFalse()
        clock.advanceTime(BrightnessDialog.DIALOG_TIMEOUT_MILLIS.toLong())
        assertThat(activityRule.activity.isFinishing()).isFalse()
    }

    class TestDialog(
        mainExecutor: DelayableExecutor,
        accessibilityMgr: AccessibilityManagerWrapper,
        shadeInteractor: ShadeInteractor,
        broadcastSender: BroadcastSender,
        desktopInteractor: DesktopInteractor,
        expandedAudioTileDetailsFeatureInteractor: ExpandedAudioTileDetailsFeatureInteractor,
        brightnessSliderViewModelFactory: BrightnessSliderViewModel.Factory,
        private val countdownLatch: CountDownLatch,
    ) :
        BrightnessDialog(
            mainExecutor,
            accessibilityMgr,
            { shadeInteractor },
            brightnessSliderViewModelFactory,
            broadcastSender,
            expandedAudioTileDetailsFeatureInteractor,
        ) {
        var finishing = MutableStateFlow(false)

        override fun isFinishing(): Boolean {
            return finishing.value
        }

        override fun requestFinish() {
            finishing.value = true
        }

        override fun onDestroy() {
            super.onDestroy()
            countdownLatch.countDown()
        }

        override fun getUserId(): Int {
            return sTestUserId ?: super.getUserId()
        }
    }
}
