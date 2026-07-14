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

import android.media.projection.MediaProjectionAppContent
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenCaptureAppContentTest : SysuiTestCase() {

    @Test
    fun constructor_usesMediaProjectionAppContentFields() {
        // Arrange
        val fakeThumbnail = createBitmap(100, 100)
        val fakeMediaProjectionAppContent =
            MediaProjectionAppContent.Builder(/* id= */ 123)
                .setThumbnail(fakeThumbnail)
                .setTitle("FakeTitle")
                .build()

        // Act
        val result = ScreenCaptureAppContent(context, "FakePackage", fakeMediaProjectionAppContent)

        // Assert
        with(result) {
            assertThat(packageName).isEqualTo("FakePackage")
            assertThat(contentId).isEqualTo(123)
            assertThat(label).isEqualTo("FakeTitle")
            assertThat(thumbnail?.sameAs(fakeThumbnail)).isTrue()
        }
    }
}
