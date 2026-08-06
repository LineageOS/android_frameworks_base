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

package com.android.systemui.screencapture.common.data.repository

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.mediaprojection.data.model.MediaProjectionState
import com.android.systemui.mediaprojection.data.repository.fakeMediaProjectionRepository
import com.android.systemui.shared.recents.model.ThumbnailData
import com.android.systemui.shared.system.activityManagerWrapper
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class ScreenCaptureThumbnailRepositoryImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val activityManager = kosmos.activityManagerWrapper
    private val mediaProjectionRepository = kosmos.fakeMediaProjectionRepository

    private val repository =
        ScreenCaptureThumbnailRepositoryImpl(
            bgContext = kosmos.testDispatcher,
            activityManager = activityManager,
            mediaProjectionRepository = mediaProjectionRepository,
        )

    @Test
    fun loadThumbnail_notProjecting_callsTakeTaskThumbnail() {
        kosmos.runTest {
            val taskId = 123
            val mockBitmap = mock<Bitmap>()
            val thumbnailData = ThumbnailData(thumbnail = mockBitmap)
            mediaProjectionRepository.mediaProjectionState.value =
                MediaProjectionState.NotProjecting
            whenever(activityManager.takeTaskThumbnail(taskId)).thenReturn(thumbnailData)

            val result = repository.loadThumbnail(taskId)

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrNull()).isEqualTo(mockBitmap)
            verify(activityManager).takeTaskThumbnail(taskId)
            verify(activityManager, never()).getTaskThumbnail(any(), any())
        }
    }

    @Test
    fun loadThumbnail_notProjecting_takeTaskThumbnailFails_fallsBackToGetTaskThumbnail() {
        kosmos.runTest {
            val taskId = 123
            val mockBitmap = mock<Bitmap>()
            val emptyThumbnailData = ThumbnailData()
            val fallbackThumbnailData = ThumbnailData(thumbnail = mockBitmap)
            mediaProjectionRepository.mediaProjectionState.value =
                MediaProjectionState.NotProjecting
            whenever(activityManager.takeTaskThumbnail(taskId)).thenReturn(emptyThumbnailData)
            whenever(activityManager.getTaskThumbnail(taskId, false))
                .thenReturn(fallbackThumbnailData)

            val result = repository.loadThumbnail(taskId)

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrNull()).isEqualTo(mockBitmap)
            verify(activityManager).takeTaskThumbnail(taskId)
            verify(activityManager).getTaskThumbnail(taskId, false)
        }
    }

    @Test
    fun loadThumbnail_isProjecting_bypassesTakeTaskThumbnailAndCallsGetTaskThumbnail() {
        kosmos.runTest {
            val taskId = 123
            val mockBitmap = mock<Bitmap>()
            val thumbnailData = ThumbnailData(thumbnail = mockBitmap)
            mediaProjectionRepository.mediaProjectionState.value =
                MediaProjectionState.Projecting.EntireScreen(hostPackage = "testPackage")
            whenever(activityManager.getTaskThumbnail(taskId, false)).thenReturn(thumbnailData)

            val result = repository.loadThumbnail(taskId)

            assertThat(result.isSuccess).isTrue()
            assertThat(result.getOrNull()).isEqualTo(mockBitmap)
            verify(activityManager, never()).takeTaskThumbnail(taskId)
            verify(activityManager).getTaskThumbnail(taskId, false)
        }
    }
}
