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

import android.graphics.Bitmap
import androidx.compose.runtime.snapshotFlow
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.screencapture.common.domain.interactor.screenCaptureThumbnailInteractor
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureDisplay
import com.android.systemui.screenshot.mockImageCapture
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.launch
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.stub

@SmallTest
@RunWith(AndroidJUnit4::class)
class DisplayViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val Kosmos.fakeDisplay by
        Kosmos.Fixture { ScreenCaptureDisplay(displayId = 123, label = "FakeLabel") }
    private val Kosmos.viewModel by
        Kosmos.Fixture {
            DisplayViewModel(
                initialModel = fakeDisplay,
                thumbnailInteractor = screenCaptureThumbnailInteractor,
            )
        }

    @Test
    fun constructor_initializesFields() =
        kosmos.runTest {
            // Arrange

            // Act
            val viewModel = viewModel

            // Assert
            with(viewModel) {
                assertThat(model).isEqualTo(fakeDisplay)
                assertThat(icon?.isFailure).isTrue()
                assertThat(label?.getOrNull()).isEqualTo("FakeLabel")
                assertThat(thumbnail).isNull()
            }
        }

    @Test
    fun onActivated_loadsThumbnail() =
        kosmos.runTest {
            // Arrange
            val fakeThumbnail = createBitmap(200, 100)
            mockImageCapture.stub {
                on { captureDisplay(any(), anyOrNull(), any()) } doReturn fakeThumbnail
            }
            with(viewModel) {
                assertThat(model).isEqualTo(fakeDisplay)
                assertThat(icon?.isFailure).isTrue()
                assertThat(label?.getOrNull()).isEqualTo("FakeLabel")
                assertThat(thumbnail).isNull()
            }

            // Act
            viewModel.activateIn(testScope)

            // Assert
            with(viewModel) {
                assertThat(model).isEqualTo(fakeDisplay)
                assertThat(icon?.isFailure).isTrue()
                assertThat(label?.getOrNull()).isEqualTo("FakeLabel")
                assertThat(thumbnail?.getOrNull()?.sameAs(fakeThumbnail)).isTrue()
            }
        }

    @Test
    fun updateModel_doesNotFlicker_preservesOldThumbnailUntilNewOneLoads() =
        kosmos.runTest {
            // Arrange
            val initialThumbnail = createBitmap(10, 10)
            val updatedThumbnail = createBitmap(20, 20)
            val initialDisplay = ScreenCaptureDisplay(1, "Display 1")
            val updatedDisplay = ScreenCaptureDisplay(2, "Display 2")

            mockImageCapture.stub {
                on { captureDisplay(any(), anyOrNull(), any()) }
                    .thenAnswer { invocation ->
                        val displayId = invocation.arguments[0] as Int
                        when (displayId) {
                            1 -> initialThumbnail
                            2 -> updatedThumbnail
                            else -> null
                        }
                    }
            }

            val viewModel = DisplayViewModel(initialDisplay, screenCaptureThumbnailInteractor)
            viewModel.activateIn(testScope)

            // Record all states the thumbnail takes
            val thumbnailStates = mutableListOf<Result<Bitmap>?>()
            val job =
                backgroundScope.launch {
                    snapshotFlow { viewModel.thumbnail }
                        .collect { state -> thumbnailStates.add(state) }
                }
            thumbnailStates.clear()

            // Act
            viewModel.updateModel(updatedDisplay)

            // Assert
            // 1. The label updated immediately
            assertThat(viewModel.label?.getOrNull()).isEqualTo("Display 2")

            // 2. The thumbnail updated to the new one (synchronously in unconfined test)
            assertThat(viewModel.thumbnail?.getOrNull()?.sameAs(updatedThumbnail)).isTrue()

            // 3. CRITICAL: The thumbnail never became null or transitioned through an empty state.
            assertThat(thumbnailStates.all { it != null && it.isSuccess }).isTrue()

            job.cancel()
        }
}
