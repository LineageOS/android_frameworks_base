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
package com.android.systemui.screencapture.record.smallscreen.player.ui.viewmodel

import android.content.applicationContext
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.media.FakeMediaPlayer
import com.android.systemui.screencapture.common.ui.viewmodel.drawableLoaderViewModel
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class VideoPlayerControlsViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val mediaPlayer = FakeMediaPlayer()

    private val underTest: VideoPlayerControlsViewModel by lazy {
        VideoPlayerControlsViewModel(
                mediaPlayer = mediaPlayer,
                context = kosmos.applicationContext,
                drawableLoaderViewModel = kosmos.drawableLoaderViewModel,
            )
            .apply { activateIn(kosmos.testScope) }
    }

    @Test
    fun initialCanPlay_isTrue() =
        kosmos.runTest {
            underTest.playing = true

            assertThat(mediaPlayer.isPlaying).isTrue()
        }

    @Test
    fun canPlay_whenSetToFalse_pausesIfPlaying() =
        kosmos.runTest {
            underTest.playing = true
            assertThat(mediaPlayer.isPlaying).isTrue()

            underTest.canPlay = false

            assertThat(mediaPlayer.isPlaying).isFalse()
        }

    @Test
    fun canPlay_whenBecomingTrue_startsPlayingIfWantsToPlay() =
        kosmos.runTest {
            underTest.canPlay = false
            underTest.playing = true
            assertThat(mediaPlayer.isPlaying).isFalse()

            underTest.canPlay = true

            assertThat(mediaPlayer.isPlaying).isTrue()
        }
}
