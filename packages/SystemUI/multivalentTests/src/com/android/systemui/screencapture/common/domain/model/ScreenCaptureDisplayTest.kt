/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.screencapture.common.domain.model

import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenCaptureDisplayTest : SysuiTestCase() {

    @Test
    fun constructor_usesDisplayFields() {
        // Arrange
        val mockDisplay =
            mock<Display> {
                on { displayId } doReturn 123
                on { name } doReturn "FakeLabel"
                on { type } doReturn Display.TYPE_INTERNAL
            }

        // Act
        val result = ScreenCaptureDisplay(mockDisplay)

        // Assert
        with(result) {
            assertThat(displayId).isEqualTo(123)
            assertThat(label).isEqualTo("FakeLabel")
            assertThat(type).isEqualTo(Display.TYPE_INTERNAL)
        }
    }
}
