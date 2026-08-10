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

package com.android.server.wm

import android.platform.test.annotations.Presubmit
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests for [LaunchParamsControllerV2].
 *
 * Build/Install/Run:
 *  atest WmTests:LaunchParamsControllerV2Test
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner::class)
class LaunchParamsControllerV2Test : WindowTestsBase() {
    private val emptyArgs = launchArgs()
    private lateinit var controller: LaunchParamsControllerV2

    @Before
    fun setUp() {
        controller = LaunchParamsControllerV2(mAtm)
    }

    @Test
    fun testCalculateDisplay_noApplicableRules_returnsDefaultTaskDisplayArea() {
        val defaultTda = mAtm.mRootWindowContainer.defaultTaskDisplayArea

        val result = controller.calculateDisplay(emptyArgs)

        assertThat(result).isEqualTo(defaultTda)
    }
}
