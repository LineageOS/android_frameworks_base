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

package com.android.systemui.media.remedia.ui.viewmodel

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.accessibility.data.repository.fakeAccessibilityRepository
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.data.repository.keyguardRepository
import com.android.systemui.keyguard.shared.model.KeyguardState.AOD
import com.android.systemui.keyguard.shared.model.KeyguardState.LOCKSCREEN
import com.android.systemui.keyguard.shared.model.TransitionState.FINISHED
import com.android.systemui.keyguard.shared.model.TransitionState.STARTED
import com.android.systemui.keyguard.shared.model.TransitionStep
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.media.controls.util.fakeMediaControllerFactory
import com.android.systemui.media.remedia.data.repository.fakeActiveMediaData
import com.android.systemui.media.remedia.data.repository.setFakeCurrentMediaData
import com.android.systemui.media.remedia.ui.viewmodel.factory.mediaViewModelFactory
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
@UiThreadTest
@EnableSceneContainer
class MediaViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private lateinit var session: MediaSession
    private lateinit var underTest: MediaViewModel

    @Before
    fun setUp() {
        underTest =
            kosmos.mediaViewModelFactory.create(
                context = context,
                carouselVisibility = MediaCarouselVisibility.WhenAnyCardIsActive,
            )
        underTest.activateIn(kosmos.testScope)
        kosmos.keyguardRepository.setAodAvailable(true)
        session = MediaSession(context, "MediaViewModelTest")
        kosmos.setupPlayingMediaSession()
    }

    @After
    fun tearDown() {
        session.release()
    }

    @Test
    fun isSquiggly_playingAndAwake_isTrue() = kosmos.runTest {
        val card = underTest.cards[0]
        val showing = card.navigation as MediaNavigationViewModel.Showing

        assertThat(showing.isSquiggly).isTrue()
    }

    @Test
    fun isSquiggly_whenInAod_isFalse() = kosmos.runTest {
        val cardBefore = underTest.cards[0]
        val showingBefore = cardBefore.navigation as MediaNavigationViewModel.Showing
        assertThat(showingBefore.isSquiggly).isTrue()

        // Transition to AOD
        kosmos.fakeKeyguardTransitionRepository.sendTransitionStep(
            TransitionStep(from = LOCKSCREEN, to = AOD, value = 0f, transitionState = STARTED)
        )
        runCurrent()
        kosmos.fakeKeyguardTransitionRepository.sendTransitionStep(
            TransitionStep(from = LOCKSCREEN, to = AOD, value = 1f, transitionState = FINISHED)
        )
        runCurrent()

        val cardInAod = underTest.cards[0]
        val showingInAod = cardInAod.navigation as MediaNavigationViewModel.Showing
        assertThat(showingInAod.isSquiggly).isFalse()

        // Transition back to LOCKSCREEN
        kosmos.fakeKeyguardTransitionRepository.sendTransitionStep(
            TransitionStep(from = AOD, to = LOCKSCREEN, value = 0f, transitionState = STARTED)
        )
        runCurrent()
        kosmos.fakeKeyguardTransitionRepository.sendTransitionStep(
            TransitionStep(from = AOD, to = LOCKSCREEN, value = 1f, transitionState = FINISHED)
        )
        runCurrent()

        val cardAfter = underTest.cards[0]
        val showingAfter = cardAfter.navigation as MediaNavigationViewModel.Showing
        assertThat(showingAfter.isSquiggly).isTrue()
    }

    @Test
    fun isTouchExplorationEnabled_updatesWithRepository() = kosmos.runTest {
        assertThat(underTest.isTouchExplorationEnabled).isFalse()

        kosmos.fakeAccessibilityRepository.isTouchExplorationEnabled.value = true
        runCurrent()

        assertThat(underTest.isTouchExplorationEnabled).isTrue()
    }

    private fun Kosmos.setupPlayingMediaSession() {
        val token = session.sessionToken
        val controller = mock<MediaController>()
        val metadata = mock<MediaMetadata>()
        val playbackState =
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, 1000L, 1f)
                .setActions(PlaybackState.ACTION_SEEK_TO)
                .build()
        whenever(metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)).thenReturn(60000L)
        whenever(controller.metadata).thenReturn(metadata)
        whenever(controller.playbackState).thenReturn(playbackState)
        fakeMediaControllerFactory.setControllerForToken(token, controller)

        val mediaData = fakeActiveMediaData.copy(isPlaying = true, token = token)
        setFakeCurrentMediaData(listOf(mediaData))
        runCurrent()
    }
}
