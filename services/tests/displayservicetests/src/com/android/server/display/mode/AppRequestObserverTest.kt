/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.display.mode

import android.content.Context
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.TestableContext
import android.util.SparseArray
import android.view.Display
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.internal.R
import com.android.server.display.ModeRequestManager
import com.android.server.display.feature.DisplayManagerFlags
import com.android.server.display.feature.flags.Flags
import com.android.server.display.mode.DisplayModeDirector.DisplayDeviceConfigProvider
import com.android.server.display.mode.RefreshRateVote.RenderVote
import com.android.server.testutils.TestHandler
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@SmallTest
@RunWith(TestParameterInjector::class)
class AppRequestObserverTest {
    @get:Rule
    val setFlagRule = SetFlagsRule()

    private lateinit var context: Context
    private val mockInjector = mock<DisplayModeDirector.Injector>()
    private val mockFlags = mock<DisplayManagerFlags>()
    private val mockDisplayDeviceConfigProvider = mock<DisplayDeviceConfigProvider>()
    private val mockModeRequestManager = mock<ModeRequestManager>()

    @get:Rule
    val mContext: TestableContext = TestableContext(
        InstrumentationRegistry.getInstrumentation().getContext()
    )
    private val testHandler = TestHandler(null)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    @EnableFlags(Flags.FLAG_CONFIGURE_APP_RESOLUTION_CHANGE)
    fun testAppRequestVotes(@TestParameter testCase: AppRequestTestCase) {
        mContext.getOrCreateTestableResources().addOverride(
            R.bool.config_appResolutionSwitchVoteDisabled,
            false
        )
        val displayModeDirector = DisplayModeDirector(
            mContext, testHandler, mockInjector, mockFlags,
            mockDisplayDeviceConfigProvider, mockModeRequestManager)
        val modes = arrayOf(
            Display.Mode(1, 1000, 1000, 60f),
            Display.Mode(2, 1000, 1000, 90f),
            Display.Mode(3, 1000, 1000, 120f),
            Display.Mode(99, Display.Mode.INVALID_MODE_ID, Display.Mode.INVALID_MODE_ID,
                Display.Mode.FLAG_ARR_RENDER_RATE, 1000, 1000, 45f, 45f, floatArrayOf(),
                intArrayOf())
        )

        displayModeDirector.injectSupportedModesByDisplay(
            SparseArray<Array<Display.Mode>>().apply {
                append(Display.DEFAULT_DISPLAY, modes)
            })
        displayModeDirector.injectDefaultModeByDisplay(SparseArray<Display.Mode>().apply {
            append(Display.DEFAULT_DISPLAY, modes[0])
        })

        displayModeDirector.appRequestObserver.setAppRequest(Display.DEFAULT_DISPLAY,
            testCase.modeId,
            testCase.requestedRefreshRates,
            testCase.requestedMinRefreshRates,
            testCase.requestedMaxRefreshRates)

        val baseModeVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
            Vote.PRIORITY_APP_REQUEST_BASE_MODE_REFRESH_RATE)
        assertThat(baseModeVote).isEqualTo(testCase.expectedBaseModeVote)

        val sizeVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
            Vote.PRIORITY_APP_REQUEST_SIZE)
        assertThat(sizeVote).isEqualTo(testCase.expectedSizeVote)

        val renderRateVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
                Vote.PRIORITY_APP_REQUEST_RENDER_FRAME_RATE_RANGE)
        assertThat(renderRateVote).isEqualTo(testCase.expectedRenderRateVote)
    }

    @Test
    fun testAppRequestVote_externalDisplay() {
        mContext.getOrCreateTestableResources().addOverride(
            com.android.internal.R.bool.config_appExternalDisplayBaseModeRefreshRateVoteEnabled,
            true)

        val displayModeDirector = DisplayModeDirector(
            mContext, testHandler, mockInjector, mockFlags,
            mockDisplayDeviceConfigProvider, mockModeRequestManager)
        val modes = arrayOf(
            Display.Mode(1, 1000, 1000, 60f),
            Display.Mode(2, 1000, 1000, 90f),
        )

        displayModeDirector.injectSupportedModesByDisplay(
            SparseArray<Array<Display.Mode>>().apply {
                append(Display.DEFAULT_DISPLAY, modes)
            })
        displayModeDirector.injectDefaultModeByDisplay(SparseArray<Display.Mode>().apply {
            append(Display.DEFAULT_DISPLAY, modes[0])
        })
        displayModeDirector.addExternalDisplayId(Display.DEFAULT_DISPLAY)

        displayModeDirector.appRequestObserver.setAppRequest(Display.DEFAULT_DISPLAY, 1, 0f, 0f, 0f)

        val baseModeVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
            Vote.PRIORITY_APP_REQUEST_BASE_MODE_REFRESH_RATE)
        assertThat(baseModeVote).isEqualTo(BaseModeRefreshRateVote(60f))

        val sizeVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
            Vote.PRIORITY_APP_REQUEST_SIZE)
        assertThat(sizeVote).isNull()

        val renderRateVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
            Vote.PRIORITY_APP_REQUEST_RENDER_FRAME_RATE_RANGE)
        assertThat(renderRateVote).isNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_CONFIGURE_APP_RESOLUTION_CHANGE)
    fun testAppResolutionSwitch_voteSizeAcknowledged_picksCorrectResolution() {
        mContext.getOrCreateTestableResources().addOverride(
            R.bool.config_appResolutionSwitchVoteDisabled,
            false)
        val displayModeDirector = DisplayModeDirector(
            mContext, testHandler, mockInjector, mockFlags,
            mockDisplayDeviceConfigProvider, mockModeRequestManager)
        val modes = arrayOf(
            Display.Mode(1, 1000, 1000, 60f),
            Display.Mode(2, 2000, 2000, 90f),
        )

        displayModeDirector.injectSupportedModesByDisplay(
            SparseArray<Array<Display.Mode>>().apply {
                append(Display.DEFAULT_DISPLAY, modes)
            })
        displayModeDirector.injectDefaultModeByDisplay(SparseArray<Display.Mode>().apply {
            append(Display.DEFAULT_DISPLAY, modes[0])
        })

        displayModeDirector.appRequestObserver.setAppRequest(Display.DEFAULT_DISPLAY, 2, 0f, 0f, 0f)
        val sizeVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
            Vote.PRIORITY_APP_REQUEST_SIZE)
        assertThat(sizeVote).isNotNull()
        assertThat(sizeVote).isEqualTo(SizeVote(2000, 2000, 2000, 2000))
    }

    @Test
    @EnableFlags(Flags.FLAG_CONFIGURE_APP_RESOLUTION_CHANGE)
    fun testAppResolutionSwitch_voteSizeNotAcknowledged_appRequestIgnored() {
        mContext.getOrCreateTestableResources().addOverride(
            R.bool.config_appResolutionSwitchVoteDisabled,
            true)
        val displayModeDirector = DisplayModeDirector(
            mContext, testHandler, mockInjector, mockFlags,
            mockDisplayDeviceConfigProvider, mockModeRequestManager)
        val modes = arrayOf(
            Display.Mode(1, 1000, 1000, 60f),
            Display.Mode(2, 2000, 2000, 90f),
        )

        displayModeDirector.injectSupportedModesByDisplay(
            SparseArray<Array<Display.Mode>>().apply {
                append(Display.DEFAULT_DISPLAY, modes)
            })
        displayModeDirector.injectDefaultModeByDisplay(SparseArray<Display.Mode>().apply {
            append(Display.DEFAULT_DISPLAY, modes[0])
        })

        displayModeDirector.appRequestObserver.setAppRequest(Display.DEFAULT_DISPLAY, 2, 0f, 0f, 0f)
        val sizeVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
            Vote.PRIORITY_APP_REQUEST_SIZE)
        assertThat(sizeVote).isNull()
    }

    @Test
    fun testAppRequestVote_externalDisplay_refreshRateModeChangeIgnored() {
        mContext.getOrCreateTestableResources().addOverride(
            R.bool.config_appExternalDisplayBaseModeRefreshRateVoteEnabled,
            false)

        val displayModeDirector = DisplayModeDirector(
            mContext, testHandler, mockInjector, mockFlags,
            mockDisplayDeviceConfigProvider, mockModeRequestManager)
        val modes = arrayOf(
            Display.Mode(1, 1000, 1000, 60f),
            Display.Mode(2, 1000, 1000, 90f),
        )

        displayModeDirector.injectSupportedModesByDisplay(
            SparseArray<Array<Display.Mode>>().apply {
                append(Display.DEFAULT_DISPLAY, modes)
            })
        displayModeDirector.injectDefaultModeByDisplay(SparseArray<Display.Mode>().apply {
            append(Display.DEFAULT_DISPLAY, modes[0])
        })
        displayModeDirector.addExternalDisplayId(Display.DEFAULT_DISPLAY)

        displayModeDirector.appRequestObserver.setAppRequest(Display.DEFAULT_DISPLAY, 1, 0f, 0f, 0f)

        val baseModeVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
            Vote.PRIORITY_APP_REQUEST_BASE_MODE_REFRESH_RATE)
        assertThat(baseModeVote).isNull()

        val sizeVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
            Vote.PRIORITY_APP_REQUEST_SIZE)
        assertThat(sizeVote).isNull()

        val renderRateVote = displayModeDirector.getVote(Display.DEFAULT_DISPLAY,
            Vote.PRIORITY_APP_REQUEST_RENDER_FRAME_RATE_RANGE)
        assertThat(renderRateVote).isNull()
    }

    enum class AppRequestTestCase(
        val modeId: Int,
        val requestedRefreshRates: Float,
        val requestedMinRefreshRates: Float,
        val requestedMaxRefreshRates: Float,
        internal val expectedBaseModeVote: Vote?,
        internal val expectedSizeVote: Vote?,
        internal val expectedRenderRateVote: Vote?,
    ) {
        BASE_MODE_60(
            1, 0f, 0f, 0f,
            BaseModeRefreshRateVote(60f), SizeVote(1000, 1000, 1000, 1000), null
        ),
        BASE_MODE_90(
            2, 0f, 0f, 0f,
            BaseModeRefreshRateVote(90f), SizeVote(1000, 1000, 1000, 1000), null
        ),
        MIN_REFRESH_RATE_60(
            0, 0f, 60f, 0f,
            null, null, RenderVote(60f, Float.POSITIVE_INFINITY)
        ),
        MIN_REFRESH_RATE_120(
            0, 0f, 120f, 0f,
            null, null, RenderVote(120f, Float.POSITIVE_INFINITY)
        ),
        MAX_REFRESH_RATE_60(
            0, 0f, 0f, 60f,
            null, null, RenderVote(0f, 60f)
        ),
        MAX_REFRESH_RATE_120(
            0, 0f, 0f, 120f,
            null, null, RenderVote(0f, 120f)
        ),
        INVALID_MIN_MAX_REFRESH_RATE(
            0, 0f, 90f, 60f,
            null, null, null
        ),
        BASE_MODE_MIN_MAX(
            1, 0f, 60f, 90f,
            BaseModeRefreshRateVote(60f), SizeVote(1000, 1000, 1000, 1000), RenderVote(60f, 90f)
        ),
        PREFERRED_REFRESH_RATE(
            0, 60f, 0f, 0f,
            RequestedRefreshRateVote(60f), null, null
        )
    }
}
