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

import android.media.projection.MediaProjectionAppContent
import android.os.UserHandle
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.mediaprojection.data.repository.fakeMediaProjectionRepository
import com.android.systemui.screencapture.common.data.repository.fakeScreenCaptureAppContentRepository
import com.android.systemui.screencapture.common.domain.interactor.screenCaptureAppContentInteractor
import com.android.systemui.screencapture.common.domain.model.ScreenCaptureAppContent
import com.android.systemui.screencapture.common.repository.FakeAppContentProjectionCallback
import com.android.systemui.screencapture.common.ui.viewmodel.CaptureItemViewModel.CaptureIcon
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import java.lang.ref.WeakReference
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class AppContentsViewModelImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val Kosmos.viewModel by Kosmos.Fixture {
        AppContentsViewModelImpl(
            appContentInteractor = screenCaptureAppContentInteractor,
            appContentViewModelFactory = appContentViewModelFactory,
            drawableLoaderViewModel = drawableLoaderViewModel,
            audioSwitchViewModel = audioSwitchViewModel,
            hostPackageName = "FakeBasePackage",
            thumbnailWidthPx = 200,
            thumbnailHeightPx = 100,
            iconSizePx = 50,
        )
    }

    private val Kosmos.fakeThumbnail by Kosmos.Fixture { createBitmap(200, 100) }

    private val Kosmos.fakeMediaProjectionAppContent by Kosmos.Fixture {
        MediaProjectionAppContent.Builder(123)
            .setThumbnail(fakeThumbnail)
            .setTitle("FakeLabel")
            .build()
    }
    private val Kosmos.fakeAppContent by Kosmos.Fixture {
        ScreenCaptureAppContent(
            packageName = "FakeBasePackage",
            contentId = 123,
            label = "FakeLabel",
            thumbnail = fakeThumbnail,
            icon = null,
        )
    }
    private val Kosmos.fakeAppContentViewModel by Kosmos.Fixture {
        appContentViewModelFactory.create(fakeAppContent, 50)
    }

    @Test
    fun items_returnsAppContentsFromRepository_andSetsCallbacks() {
        kosmos.runTest {
            // Arrange
            val fakeCallback = FakeAppContentProjectionCallback(context)
            viewModel.activateIn(testScope)

            // Act
            val result = viewModel.items
            fakeScreenCaptureAppContentRepository.setAppContentSuccess(
                packageName = "FakeBasePackage",
                user = UserHandle.CURRENT,
                listOf(fakeMediaProjectionAppContent),
                WeakReference(fakeCallback),
            )

            // Assert
            assertThat(result.value).containsExactly(fakeAppContent)
            viewModel.setSelectedItemViewModel(fakeAppContentViewModel)
            assertThat(viewModel.projectionCallback.value?.get()).isEqualTo(fakeCallback)
        }
    }

    @Test
    fun items_currentAppContentIsProjected_excludesCurrentAppContent() {
        kosmos.runTest {
            // Arrange
            val fakeCallback = FakeAppContentProjectionCallback(context)

            val content1 = fakeMediaProjectionAppContent
            val content2 =
                MediaProjectionAppContent.Builder(456)
                    .setThumbnail(fakeThumbnail)
                    .setTitle("FakeLabel2")
                    .build()

            val appContent2 =
                ScreenCaptureAppContent(
                    packageName = "FakeBasePackage",
                    contentId = 456,
                    label = "FakeLabel2",
                    thumbnail = fakeThumbnail,
                    icon = null,
                )

            // Set the projectedAppContentId BEFORE creating the view model
            fakeMediaProjectionRepository.projectedAppContentId = 123

            // Send success to populate the channel repository
            fakeScreenCaptureAppContentRepository.setAppContentSuccess(
                packageName = "FakeBasePackage",
                user = UserHandle.CURRENT,
                listOf(content1, content2),
                WeakReference(fakeCallback),
            )

            // Create a fresh view model to simulate the re-instantiation when opening the "Present
            // something else" screen
            val filteredViewModel =
                AppContentsViewModelImpl(
                    appContentInteractor = screenCaptureAppContentInteractor,
                    appContentViewModelFactory = appContentViewModelFactory,
                    drawableLoaderViewModel = drawableLoaderViewModel,
                    audioSwitchViewModel = audioSwitchViewModel,
                    hostPackageName = "FakeBasePackage",
                    thumbnailWidthPx = 200,
                    thumbnailHeightPx = 100,
                    iconSizePx = 50,
                )
            filteredViewModel.activateIn(testScope)

            // Assert: Only appContent2 (id 456) is returned on the filtered view model
            // (fakeAppContent is filtered out)
            assertThat(filteredViewModel.items.value).containsExactly(appContent2)
        }
    }

    @Test
    fun selectedItemViewModel_returnsSelectedItem() {
        kosmos.runTest {
            // Arrange
            viewModel.activateIn(testScope)
            val result by viewModel.selectedItemViewModel
            assertThat(result).isNull()

            // Act
            viewModel.setSelectedItemViewModel(fakeAppContentViewModel)

            // Assert
            assertThat(result).isSameInstanceAs(fakeAppContentViewModel)
        }
    }

    @Test
    fun createViewModelFor_returnsViewModelForAppContent() {
        kosmos.runTest {
            // Arrange
            viewModel.activateIn(testScope)

            // Act
            val result =
                viewModel.createViewModelFor(fakeAppContent).apply { activateIn(testScope) }

            // Assert
            with(result) {
                assertThat(captureItem).isSameInstanceAs(fakeAppContent)
                assertThat(icon).isEqualTo(CaptureIcon.Loading)
                assertThat(label?.getOrNull()).isEqualTo("FakeLabel")
                assertThat(thumbnail?.getOrNull()?.sameAs(fakeThumbnail)).isTrue()
                assertThat(backgroundColorOpaque).isEqualTo(Color.Black)
            }
        }
    }

    @Test
    fun projectionCallback_returnsCallbackForSelectedItem() {
        kosmos.runTest {
            // Arrange
            val fakeCallback = FakeAppContentProjectionCallback(context)

            viewModel.activateIn(testScope)

            // 1. Initial state
            assertThat(viewModel.projectionCallback.value?.get()).isNull()

            // 2. Populate the items
            fakeScreenCaptureAppContentRepository.setAppContentSuccess(
                packageName = "FakeBasePackage",
                user = UserHandle.CURRENT,
                listOf(fakeMediaProjectionAppContent),
                WeakReference(fakeCallback),
            )

            // 3. Select the item
            viewModel.setSelectedItemViewModel(fakeAppContentViewModel)
            assertThat(viewModel.projectionCallback.value?.get()).isEqualTo(fakeCallback)

            // 4. Deselect the item
            viewModel.setSelectedItemViewModel(null)
            assertThat(viewModel.projectionCallback.value?.get()).isNull()
        }
    }
}
