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

package com.android.systemui.screencapture.common.ui.viewmodel

import android.content.ComponentName
import android.graphics.Bitmap
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.screencapture.common.data.repository.fakeScreenCaptureIconRepository
import com.android.systemui.screencapture.common.data.repository.fakeScreenCaptureLabelRepository
import com.android.systemui.screencapture.common.data.repository.fakeScreenCaptureThumbnailRepository
import com.android.systemui.screencapture.common.domain.interactor.screenCaptureIconInteractor
import com.android.systemui.screencapture.common.domain.interactor.screenCaptureLabelInteractor
import com.android.systemui.screencapture.common.domain.interactor.screenCaptureThumbnailInteractor
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureRecentTask
import com.android.systemui.screencapture.common.ui.viewmodel.CaptureItemViewModel.CaptureIcon
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock

@SmallTest
@RunWith(AndroidJUnit4::class)
class RecentTaskViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    val fakeComponent = ComponentName("FakePackage", "FakeClass")
    val fakeComponent2 = ComponentName("FakePackage", "FakeClass2")

    @Test
    fun constructor_initializesFields() {
        kosmos.runTest {
            // Arrange
            val fakeTask =
                ScreenCaptureRecentTask(
                    taskId = 1,
                    displayId = 2,
                    userId = 3,
                    component = fakeComponent,
                    backgroundColor = 0x99123456.toInt(),
                    splitBounds = null,
                    baseIntent = null,
                    isForegroundTask = false,
                )

            // Act
            val viewModel =
                RecentTaskViewModel(
                    initialCaptureItem = fakeTask,
                    iconInteractor = screenCaptureIconInteractor,
                    labelInteractor = screenCaptureLabelInteractor,
                    thumbnailInteractor = screenCaptureThumbnailInteractor,
                )

            // Assert
            with(viewModel) {
                assertThat(captureItem).isEqualTo(fakeTask)
                assertThat(icon).isEqualTo(CaptureIcon.Loading)
                assertThat(label).isNull()
                assertThat(thumbnail).isNull()
                assertThat(backgroundColorOpaque).isEqualTo(Color(0xFF123456))
            }
        }
    }

    @Test
    fun constructor_noBackgroundColor_initializesBackgroundColorOpaqueToBlack() {
        kosmos.runTest {
            // Arrange
            val fakeTask =
                ScreenCaptureRecentTask(
                    taskId = 1,
                    displayId = 2,
                    userId = 3,
                    component = fakeComponent,
                    backgroundColor = null,
                    splitBounds = null,
                    baseIntent = null,
                    isForegroundTask = false,
                )

            // Act
            val viewModel =
                RecentTaskViewModel(
                    initialCaptureItem = fakeTask,
                    iconInteractor = screenCaptureIconInteractor,
                    labelInteractor = screenCaptureLabelInteractor,
                    thumbnailInteractor = screenCaptureThumbnailInteractor,
                )

            // Assert
            with(viewModel) {
                assertThat(captureItem).isEqualTo(fakeTask)
                assertThat(icon).isEqualTo(CaptureIcon.Loading)
                assertThat(label).isNull()
                assertThat(thumbnail).isNull()
                assertThat(backgroundColorOpaque).isEqualTo(Color.Black)
            }
        }
    }

    @Test
    fun onActivated_loadsResources() {
        kosmos.runTest {
            // Arrange
            val fakeTask =
                ScreenCaptureRecentTask(
                    taskId = 1,
                    displayId = 2,
                    userId = 3,
                    component = fakeComponent,
                    backgroundColor = 0x99123456.toInt(),
                    splitBounds = null,
                    baseIntent = null,
                    isForegroundTask = false,
                )
            val viewModel =
                RecentTaskViewModel(
                    initialCaptureItem = fakeTask,
                    iconInteractor = screenCaptureIconInteractor,
                    labelInteractor = screenCaptureLabelInteractor,
                    thumbnailInteractor = screenCaptureThumbnailInteractor,
                )

            // Act
            viewModel.activateIn(testScope)

            // Assert
            with(viewModel) {
                assertThat(captureItem).isEqualTo(fakeTask)
                val expectedIcon =
                    CaptureIcon.BitmapIcon(
                        fakeScreenCaptureIconRepository.fakeIcon.getOrThrow(),
                        CaptureIcon.IconStyle.Avatar,
                    )
                assertThat(icon).isEqualTo(expectedIcon)
                assertThat(label).isEqualTo(fakeScreenCaptureLabelRepository.fakeLabel)
                assertThat(thumbnail)
                    .isEqualTo(fakeScreenCaptureThumbnailRepository.defaultFakeThumbnail)
                assertThat(backgroundColorOpaque).isEqualTo(Color(0xFF123456))
            }
        }
    }

    @Test
    fun updateCaptureItem_doesNotFlicker_preservesOldResourcesUntilNewOnesLoad() {
        kosmos.runTest {
            // Arrange
            val task1 =
                ScreenCaptureRecentTask(
                    taskId = 1,
                    displayId = 2,
                    userId = 3,
                    component = fakeComponent,
                    backgroundColor = 0x99123456.toInt(),
                    splitBounds = null,
                    baseIntent = null,
                    isForegroundTask = false,
                )
            val task2 =
                ScreenCaptureRecentTask(
                    taskId = 2,
                    displayId = 2,
                    userId = 3,
                    component = fakeComponent2,
                    backgroundColor = 0x99654321.toInt(),
                    splitBounds = null,
                    baseIntent = null,
                    isForegroundTask = false,
                )

            val viewModel =
                RecentTaskViewModel(
                    initialCaptureItem = task1,
                    iconInteractor = screenCaptureIconInteractor,
                    labelInteractor = screenCaptureLabelInteractor,
                    thumbnailInteractor = screenCaptureThumbnailInteractor,
                )
            viewModel.activateIn(testScope)

            // Record all states the icon takes
            val iconStates = mutableListOf<CaptureIcon>()
            val job = backgroundScope.launch {
                snapshotFlow { viewModel.icon }.collect { state -> iconStates.add(state) }
            }

            // We need to wait for the repository to be ready to provide a new value
            val updatedIconBitmap: Bitmap = mock()
            val updatedIcon = Result.success(updatedIconBitmap)
            val iconLoadingDeferred = CompletableDeferred<Result<Bitmap>>()
            fakeScreenCaptureIconRepository.onLoadIcon = { component: ComponentName ->
                if (component == fakeComponent2) iconLoadingDeferred.await()
                else kosmos.fakeScreenCaptureIconRepository.fakeIcon
            }

            // Act
            viewModel.updateCaptureItem(task2)

            // Assert
            // 1. The capture item updated immediately
            assertThat(viewModel.captureItem).isEqualTo(task2)
            // 2. The background color updated immediately (derived from captureItem)
            assertThat(viewModel.backgroundColorOpaque).isEqualTo(Color(0xFF654321))

            // 3. The icon is still the old one (or at least not null/failure)
            val initialIcon =
                CaptureIcon.BitmapIcon(
                    fakeScreenCaptureIconRepository.fakeIcon.getOrThrow(),
                    CaptureIcon.IconStyle.Avatar,
                )
            assertThat(viewModel.icon).isEqualTo(initialIcon)

            // 4. Now let the new icon load
            iconLoadingDeferred.complete(updatedIcon)

            // 5. The icon eventually updated to the new one
            val expectedUpdatedIcon =
                CaptureIcon.BitmapIcon(updatedIconBitmap, CaptureIcon.IconStyle.Avatar)
            assertThat(viewModel.icon).isEqualTo(expectedUpdatedIcon)

            // 6. CRITICAL: The icon never became Loading or transitioned through an Error state.
            assertThat(iconStates.all { it is CaptureIcon.BitmapIcon }).isTrue()

            job.cancel()
        }
    }
}
