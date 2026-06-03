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

package com.android.systemui.media.dialog.ui.viewmodel

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.os.UserHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.media.LocalMediaManager.MediaDeviceState
import com.android.systemui.SysuiTestCase
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.media.dialog.data.model.MediaDeviceModel
import com.android.systemui.media.dialog.data.model.MediaMetadata
import com.android.systemui.media.dialog.data.model.MediaSessionState
import com.android.systemui.media.dialog.data.model.NotificationIcons
import com.android.systemui.media.dialog.data.repository.InputDeviceRepository
import com.android.systemui.media.dialog.data.repository.MediaNotificationRepository
import com.android.systemui.media.dialog.data.repository.MediaSessionRepository
import com.android.systemui.media.dialog.ui.model.MediaItem
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaOutputViewModelTest : SysuiTestCase() {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val packageName = "com.test.pkg"
    private val userHandle = UserHandle.of(0)
    private val token = MediaSession.Token(0, mock {})

    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val testDispatcher = kosmos.testDispatcher

    private val mediaSessionRepository = mock<MediaSessionRepository>()
    private val mediaNotificationRepository = mock<MediaNotificationRepository>()
    private val inputDeviceRepository = mock<InputDeviceRepository>()
    private val inputDeviceRepositoryFactory =
        mock<InputDeviceRepository.Factory> {
            on { create(any(), any(), any(), any()) } doReturn inputDeviceRepository
        }

    private val repositoryFlow =
        MutableStateFlow(MediaSessionState(metadata = null, isStopped = false))
    private val iconsFlow = MutableStateFlow(NotificationIcons(null, null))
    private val inputDeviceFlow = MutableStateFlow<List<MediaDeviceModel>>(emptyList())

    private lateinit var mediaOutputViewModel: MediaOutputViewModel

    @Before
    fun setUp() {
        mediaSessionRepository.stub {
            on { getMediaSessionState(packageName, token, userHandle) } doReturn repositoryFlow
        }
        mediaNotificationRepository.stub {
            on { getNotificationIconsFlow(packageName, userHandle) } doReturn iconsFlow
        }
        inputDeviceRepository.stub { on { inputDeviceFlow } doReturn inputDeviceFlow }

        mediaOutputViewModel =
            MediaOutputViewModel(
                context = context,
                packageName = packageName,
                token = token,
                userHandle = userHandle,
                mediaSessionRepository = mediaSessionRepository,
                mediaNotificationRepository = mediaNotificationRepository,
                inputDeviceRepositoryFactory = inputDeviceRepositoryFactory,
                backgroundDispatcher = testDispatcher,
            )
    }

    @Test
    fun uiStateFlow_initialState_isCorrect() =
        testScope.runTest {
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()

            assertThat(uiState?.metadata).isNull()
            assertThat(uiState?.isStopped).isFalse()
            assertThat(uiState?.mediaItemList).isEmpty()
            assertThat(uiState?.quickAccessShelfButtonList).isEmpty()
        }

    @Test
    fun uiStateFlow_activeSessionEmitted_mapsMetadataCorrectly() =
        testScope.runTest {
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()
            val metadata =
                MediaMetadata(title = "Test Title", subtitle = "Test Artist", albumArt = null)

            repositoryFlow.tryEmit(MediaSessionState(metadata, isStopped = false))
            runCurrent()

            assertThat(uiState?.metadata?.title).isEqualTo("Test Title")
            assertThat(uiState?.metadata?.subtitle).isEqualTo("Test Artist")
            assertThat(uiState?.isStopped).isFalse()
        }

    @Test
    fun createUiState_isStoppedTrueEmitted_mapsToIsStoppedTrue() =
        testScope.runTest {
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()
            val metadata =
                MediaMetadata(title = "Test Title", subtitle = "Test Artist", albumArt = null)

            repositoryFlow.tryEmit(MediaSessionState(metadata, isStopped = true))
            runCurrent()

            assertThat(uiState?.isStopped).isTrue()
        }

    @Test
    fun createUiState_sessionDestroyedEmitted_mapsToIsStoppedTrueWithNullMetadata() =
        testScope.runTest {
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()

            repositoryFlow.tryEmit(MediaSessionState(metadata = null, isStopped = true))
            runCurrent()

            assertThat(uiState?.metadata).isNull()
            assertThat(uiState?.isStopped).isTrue()
        }

    @Test
    fun mapToUiMetadata_notificationIconsEmitted_mapsIconsCorrectly() =
        testScope.runTest {
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            val metadata = MediaMetadata(title = "Title", subtitle = "Artist", albumArt = null)
            val mockSmallIcon = mock<Icon>()
            val mockLargeIcon = mock<Icon>()
            repositoryFlow.tryEmit(MediaSessionState(metadata, isStopped = false))
            runCurrent()

            iconsFlow.tryEmit(NotificationIcons(mockSmallIcon, mockLargeIcon))
            runCurrent()

            assertThat(uiState?.metadata?.appIcon).isEqualTo(mockSmallIcon)
            assertThat(uiState?.metadata?.albumArt).isEqualTo(mockLargeIcon)
        }

    @Test
    fun mapToMediaItemList_inputDeviceFlowEmitted_mapsCorrectly() =
        testScope.runTest {
            val uiState by collectLastValue(mediaOutputViewModel.uiStateFlow)
            runCurrent()
            val mockIcon = mock<Drawable>()
            val deviceModel =
                MediaDeviceModel(
                    id = "device_1",
                    name = "Test Speaker",
                    icon = mockIcon,
                    isSelectable = true,
                    isSelected = false,
                    state = MediaDeviceState.STATE_CONNECTED,
                )

            inputDeviceFlow.tryEmit(listOf(deviceModel))
            runCurrent()

            assertThat(uiState?.mediaItemList).isNotEmpty()
            val mappedItem = uiState?.mediaItemList?.first() as MediaItem.DeviceMediaItem
            assertThat(mappedItem.id).isEqualTo("device_1")
            assertThat(mappedItem.title).isEqualTo("Test Speaker")
            assertThat(mappedItem.icon).isEqualTo(mockIcon)
            assertThat(mappedItem.isSelectable).isTrue()
            assertThat(mappedItem.isSelected).isFalse()
            assertThat(mappedItem.isConnected).isTrue()
        }

    @Test
    fun selectDeviceById_callsInputDeviceRepositorySelectDeviceById() =
        testScope.runTest {
            val testDeviceId = "bt_device_456"

            mediaOutputViewModel.selectDeviceById(testDeviceId)
            runCurrent()

            verify(inputDeviceRepository).selectDeviceById(eq(testDeviceId))
        }
}
