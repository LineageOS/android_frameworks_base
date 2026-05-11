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

package com.android.systemui.qs.tiles.dialog

import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub

@SmallTest
@RunWith(AndroidJUnit4::class)
class AsyncDetailsLookaheadStateTest : SysuiTestCase() {
    @Test
    fun layoutListener_canBeInvoked() {
        val state = AsyncDetailsLookaheadState()
        state.isContentReady = true
        val view = mock<View>()
        view.stub { on { height } doReturn TEST_HEIGHT }

        // Verify that onLayoutChange updates lookaheadInvalidatorValue with the new height.
        state.layoutListener.onLayoutChange(view, 0, 0, TEST_HEIGHT, TEST_HEIGHT, 0, 0, 0, 0)

        assertEquals(TEST_HEIGHT, state.lookaheadInvalidator)
    }

    companion object {
        private const val TEST_HEIGHT = 100
    }
}
