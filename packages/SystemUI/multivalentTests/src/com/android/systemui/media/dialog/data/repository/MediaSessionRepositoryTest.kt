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

package com.android.systemui.media.dialog.data.repository

import android.content.Context
import android.media.MediaMetadata as FrameworkMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.UserHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testCase
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.kosmos.testScope
import com.android.systemui.media.controls.util.FakeMediaControllerFactory
import com.android.systemui.media.controls.util.fakeMediaControllerFactory
import com.android.systemui.media.dialog.data.model.MediaMetadata
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.atLeastOnce
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaSessionRepositoryTest : SysuiTestCase() {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val mPackageName = "com.test.pkg"
    private val TEST_TITLE = "Test Title"
    private val NEW_TEST_TITLE = "New Title"
    private val TEST_ARTIST = "Test Artist"

    private val kosmos = Kosmos()
    private val testDispatcher = kosmos.testDispatcher
    private val testHandler = mock<Handler>()
    private val testScope = kosmos.testScope
    private val userHandle = UserHandle.of(0)
    private val session = MediaSession(context, "TestSession")
    private val token = session.sessionToken
    private val mediaController =
        mock<MediaController> {
            on { packageName } doReturn mPackageName
            on { sessionToken } doReturn token
        }
    private val mediaSessionManager = mock<MediaSessionManager>()

    private lateinit var mediaControllerFactory: FakeMediaControllerFactory
    private lateinit var mediaSessionRepository: MediaSessionRepository

    @Before
    fun setUp() {
        kosmos.testCase = this

        mediaControllerFactory = kosmos.fakeMediaControllerFactory
        mediaControllerFactory.setControllerForToken(token, mediaController)

        mediaSessionRepository =
            MediaSessionRepository(
                mediaSessionManager = mediaSessionManager,
                mediaControllerFactory = mediaControllerFactory,
                backgroundDispatcher = testDispatcher,
                backgroundHandler = testHandler,
            )
    }

    @After
    fun tearDown() {
        session.release()
    }

    @Test
    fun getMediaSessionState_withToken_performsInitialFetch() =
        testScope.runTest {
            val metadata =
                FrameworkMetadata.Builder()
                    .putString(FrameworkMetadata.METADATA_KEY_TITLE, TEST_TITLE)
                    .putString(FrameworkMetadata.METADATA_KEY_ARTIST, TEST_ARTIST)
                    .build()
            val playbackState =
                PlaybackState.Builder()
                    .setState(
                        PlaybackState.STATE_PLAYING,
                        /* position= */ 0L,
                        /* playbackSpeed = */ 1f,
                    )
                    .build()
            mediaController.stub {
                on { getMetadata() }.doReturn(metadata)
                on { getPlaybackState() }.doReturn(playbackState)
            }
            var latestMetadata: MediaMetadata? = null

            backgroundScope.launch {
                mediaSessionRepository
                    .getMediaSessionState(mPackageName, token, userHandle)
                    .collect { latestMetadata = it }
            }
            runCurrent()

            assertThat(latestMetadata?.title).isEqualTo(TEST_TITLE)
            assertThat(latestMetadata?.subtitle).isEqualTo(TEST_ARTIST)
            assertThat(latestMetadata?.isPlaying).isTrue()
        }

    @Test
    fun getMediaSessionState_nullTokenAndPackage_returnsNullAndCloses() =
        testScope.runTest {
            val firstMetadata =
                mediaSessionRepository
                    .getMediaSessionState(packageName = null, token = null, userHandle = userHandle)
                    .first()

            assertThat(firstMetadata).isNull()
        }

    @Test
    fun getMediaSessionState_noToken_findsControllerFromManager() =
        testScope.runTest {
            val otherUserHandle = UserHandle.of(10)
            mediaSessionManager.stub {
                on { getActiveSessionsForUser(anyOrNull(), eq(otherUserHandle)) }
                    .doReturn(listOf(mediaController))
            }

            val metadata =
                FrameworkMetadata.Builder()
                    .putString(FrameworkMetadata.METADATA_KEY_TITLE, TEST_TITLE)
                    .putString(FrameworkMetadata.METADATA_KEY_DISPLAY_TITLE, TEST_TITLE)
                    .putString(FrameworkMetadata.METADATA_KEY_ARTIST, TEST_ARTIST)
                    .putString(FrameworkMetadata.METADATA_KEY_DISPLAY_SUBTITLE, TEST_ARTIST)
                    .build()
            val playbackState =
                PlaybackState.Builder()
                    .setState(
                        PlaybackState.STATE_PLAYING,
                        /* position= */ 0L,
                        /* playbackSpeed = */ 1f,
                    )
                    .build()
            mediaController.stub {
                on { getMetadata() }.doReturn(metadata)
                on { getPlaybackState() }.doReturn(playbackState)
            }
            var latestMetadata: MediaMetadata? = null

            backgroundScope.launch {
                mediaSessionRepository
                    .getMediaSessionState(mPackageName, token = null, otherUserHandle)
                    .collect { latestMetadata = it }
            }
            runCurrent()

            assertThat(latestMetadata?.title).isEqualTo(TEST_TITLE)
            assertThat(latestMetadata?.isPlaying).isTrue()
        }

    @Test
    fun onMetadataChanged_emitsNewMetadata() =
        testScope.runTest {
            val callbackCaptor = argumentCaptor<MediaController.Callback>()
            val metadata =
                FrameworkMetadata.Builder()
                    .putString(FrameworkMetadata.METADATA_KEY_TITLE, TEST_TITLE)
                    .putString(FrameworkMetadata.METADATA_KEY_ARTIST, TEST_ARTIST)
                    .build()
            mediaController.stub { on { getMetadata() }.doReturn(metadata) }
            var latestMetadata: MediaMetadata? = null
            backgroundScope.launch {
                mediaSessionRepository
                    .getMediaSessionState(mPackageName, token, userHandle)
                    .collect { latestMetadata = it }
            }
            runCurrent()
            verify(mediaController).registerCallback(callbackCaptor.capture(), any())
            val capturedCallback = callbackCaptor.firstValue
            val newMetadata =
                FrameworkMetadata.Builder()
                    .putString(FrameworkMetadata.METADATA_KEY_TITLE, NEW_TEST_TITLE)
                    .build()

            capturedCallback.onMetadataChanged(newMetadata)
            runCurrent()

            assertThat(latestMetadata?.title).isEqualTo(NEW_TEST_TITLE)
        }

    @Test
    fun onPlaybackStateChanged_emitsNewPlaybackState() =
        testScope.runTest {
            val callbackCaptor = argumentCaptor<MediaController.Callback>()
            val playbackState =
                PlaybackState.Builder()
                    .setState(
                        PlaybackState.STATE_PLAYING,
                        /* position= */ 0L,
                        /* playbackSpeed = */ 1f,
                    )
                    .build()
            mediaController.stub { on { getPlaybackState() }.doReturn(playbackState) }
            var latestMetadata: MediaMetadata? = null
            backgroundScope.launch {
                mediaSessionRepository
                    .getMediaSessionState(mPackageName, token, userHandle)
                    .collect { latestMetadata = it }
            }
            runCurrent()
            verify(mediaController).registerCallback(callbackCaptor.capture(), any())
            val capturedCallback = callbackCaptor.firstValue
            val pausedState =
                PlaybackState.Builder()
                    .setState(
                        PlaybackState.STATE_PAUSED,
                        /* position= */ 0L,
                        /* playbackSpeed = */ 1f,
                    )
                    .build()
            mediaController.stub { on { getPlaybackState() } doReturn pausedState }

            capturedCallback.onPlaybackStateChanged(pausedState)
            runCurrent()

            assertThat(latestMetadata?.isPlaying).isFalse()
        }

    @Test
    fun onPlaybackStateChanged_duplicateState_doesNotEmit() =
        testScope.runTest {
            val callbackCaptor = argumentCaptor<MediaController.Callback>()
            val playbackState =
                PlaybackState.Builder()
                    .setState(
                        PlaybackState.STATE_PLAYING,
                        /* position= */ 0L,
                        /* playbackSpeed = */ 1f,
                    )
                    .build()
            mediaController.stub { on { getPlaybackState() }.doReturn(playbackState) }
            var emitCount = 0
            backgroundScope.launch {
                mediaSessionRepository
                    .getMediaSessionState(mPackageName, token, userHandle)
                    .collect { emitCount++ }
            }
            runCurrent()
            verify(mediaController).registerCallback(callbackCaptor.capture(), any())
            val capturedCallback = callbackCaptor.firstValue
            val initialCount = emitCount
            val duplicateState =
                PlaybackState.Builder()
                    .setState(
                        PlaybackState.STATE_PLAYING,
                        /* position= */ 0L,
                        /* playbackSpeed = */ 1f,
                    )
                    .build()
            mediaController.stub { on { getPlaybackState() } doReturn duplicateState }

            capturedCallback.onPlaybackStateChanged(duplicateState)
            runCurrent()

            assertThat(emitCount).isEqualTo(initialCount)
        }

    @Test
    fun cancelingCollection_unregistersCallback() =
        testScope.runTest {
            val callbackCaptor = argumentCaptor<MediaController.Callback>()
            val collectionJob = launch {
                mediaSessionRepository
                    .getMediaSessionState(mPackageName, token, userHandle)
                    .collect {}
            }
            runCurrent()
            verify(mediaController).registerCallback(callbackCaptor.capture(), any())
            val capturedCallback = callbackCaptor.firstValue

            collectionJob.cancel()
            runCurrent()

            verify(mediaController, atLeastOnce()).unregisterCallback(capturedCallback)
        }
}
