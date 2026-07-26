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

package com.android.systemui

import android.testing.TestableLooper
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.R
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.systemui.biometrics.AuthController
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.log.ScreenDecorationsLogger
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.mockito.whenever
import com.android.systemui.util.time.FakeSystemClock
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class FaceScanningOverlayTest : SysuiTestCase() {

    @Mock private lateinit var statusBarStateController: StatusBarStateController
    @Mock private lateinit var keyguardUpdateMonitor: KeyguardUpdateMonitor
    @Mock private lateinit var keyguardInteractor: KeyguardInteractor
    @Mock private lateinit var shadeInteractor: ShadeInteractor
    @Mock private lateinit var logger: ScreenDecorationsLogger
    @Mock private lateinit var authController: AuthController
    private val fakeExecutor = FakeExecutor(FakeSystemClock())
    private lateinit var overlay: FaceScanningOverlay

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        mContext.orCreateTestableResources.addOverride(
            R.array.config_displayUniqueIdArray,
            arrayOf<String>(),
        )
        overlay =
            FaceScanningOverlay(
                context,
                pos = 0,
                statusBarStateController = statusBarStateController,
                keyguardUpdateMonitor = keyguardUpdateMonitor,
                keyguardInteractor = keyguardInteractor,
                shadeInteractor = shadeInteractor,
                mainExecutor = fakeExecutor,
                logger = logger,
                authController = authController,
            )
    }

    @Test
    fun initialVisibility_isInvisible() {
        assertThat(overlay.visibility).isEqualTo(View.INVISIBLE)
    }

    @Test
    fun enableShowProtection_faceAuthRunning_becomesVisible() {
        whenever(keyguardUpdateMonitor.isFaceAuthOrDetectionRunning).thenReturn(true)

        overlay.enableShowProtection(true)

        assertThat(overlay.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    fun enableShowProtection_faceAuthNotRunning_staysInvisible() {
        whenever(keyguardUpdateMonitor.isFaceAuthOrDetectionRunning).thenReturn(false)
        whenever(authController.isShowing).thenReturn(false)

        overlay.enableShowProtection(true)

        assertThat(overlay.visibility).isEqualTo(View.INVISIBLE)
    }
}
