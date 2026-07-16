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
import android.view.Display
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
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
import com.android.systemui.screencapture.common.ui.viewmodel.CaptureItemViewModel.CaptureIcon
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

    private val Kosmos.fakeDisplay by Kosmos.Fixture {
        ScreenCaptureDisplay(displayId = 123, label = "FakeLabel", type = Display.TYPE_INTERNAL)
    }
    private val Kosmos.viewModel by Kosmos.Fixture {
        DisplayViewModel(
            initialCaptureItem = fakeDisplay,
            thumbnailInteractor = screenCaptureThumbnailInteractor,
        )
    }

    @Test
    fun constructor_initializesFields() {
        kosmos.runTest {
            // Arrange

            // Act
            val viewModel = viewModel

            // Assert
            with(viewModel) {
                assertThat(captureItem).isEqualTo(fakeDisplay)
                assertThat(icon).isInstanceOf(CaptureIcon.ImageVectorIcon::class.java)
                val vectorIcon = icon as CaptureIcon.ImageVectorIcon
                assertThat(vectorIcon.imageVector).isEqualTo(Icons.Default.Computer)
                assertThat(vectorIcon.style).isEqualTo(CaptureIcon.IconStyle.Pictogram)
                assertThat(label?.isSuccess).isTrue()
                assertThat(label?.getOrNull()).isEqualTo("FakeLabel")
                assertThat(thumbnail).isNull()
                assertThat(backgroundColorOpaque).isEqualTo(Color.Black)
            }
        }
    }

    @Test
    fun onActivated_loadsThumbnail() {
        kosmos.runTest {
            // Arrange
            val fakeThumbnail = createBitmap(200, 100)
            mockImageCapture.stub {
                on { captureDisplay(any(), anyOrNull(), any()) } doReturn fakeThumbnail
            }
            with(viewModel) {
                assertThat(captureItem).isEqualTo(fakeDisplay)
                assertThat(icon).isInstanceOf(CaptureIcon.ImageVectorIcon::class.java)
            }

            // Act
            viewModel.activateIn(testScope)

            // Assert
            with(viewModel) {
                assertThat(captureItem).isEqualTo(fakeDisplay)
                assertThat(icon).isInstanceOf(CaptureIcon.ImageVectorIcon::class.java)
                val vectorIcon = icon as CaptureIcon.ImageVectorIcon
                assertThat(vectorIcon.imageVector).isEqualTo(Icons.Default.Computer)
                assertThat(thumbnail?.getOrNull()?.sameAs(fakeThumbnail)).isTrue()
            }
        }
    }

    @Test
    fun updateCaptureItem_doesNotFlicker_preservesOldThumbnailUntilNewOneLoads() {
        kosmos.runTest {
            // Arrange
            val initialThumbnail = createBitmap(10, 10)
            val updatedThumbnail = createBitmap(20, 20)
            val initialDisplay = ScreenCaptureDisplay(1, "Display 1", Display.TYPE_INTERNAL)
            val updatedDisplay = ScreenCaptureDisplay(2, "Display 2", Display.TYPE_EXTERNAL)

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

            val viewModel =
                DisplayViewModel(
                    initialCaptureItem = initialDisplay,
                    thumbnailInteractor = screenCaptureThumbnailInteractor,
                )
            viewModel.activateIn(testScope)

            // Record all states the thumbnail takes
            val thumbnailStates = mutableListOf<Result<Bitmap>?>()
            val job = backgroundScope.launch {
                snapshotFlow { viewModel.thumbnail }.collect { state -> thumbnailStates.add(state) }
            }
            thumbnailStates.clear()

            // Act
            viewModel.updateCaptureItem(updatedDisplay)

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

    @Test
    fun updateCaptureItem_updatesIcon() {
        kosmos.runTest {
            // Arrange
            val display1 = ScreenCaptureDisplay(1, "Display 1", Display.TYPE_INTERNAL)
            val display2 = ScreenCaptureDisplay(2, "Display 2", Display.TYPE_EXTERNAL)
            val display3 = ScreenCaptureDisplay(3, "Display 3", Display.TYPE_UNKNOWN)
            val viewModel =
                DisplayViewModel(
                    initialCaptureItem = display1,
                    thumbnailInteractor = screenCaptureThumbnailInteractor,
                )

            // Assert initial
            assertThat((viewModel.icon as CaptureIcon.ImageVectorIcon).imageVector)
                .isEqualTo(Icons.Default.Computer)

            // Act 1
            viewModel.updateCaptureItem(display2)
            // Assert 1
            assertThat((viewModel.icon as CaptureIcon.ImageVectorIcon).imageVector)
                .isEqualTo(Icons.Default.Monitor)

            // Act 2
            viewModel.updateCaptureItem(display3)
            // Assert 2
            assertThat((viewModel.icon as CaptureIcon.ImageVectorIcon).imageVector)
                .isEqualTo(Icons.Default.Devices)
        }
    }
}
