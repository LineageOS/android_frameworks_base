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

package com.android.systemui.keyguard.domain.interactor

import android.media.AudioManager
import android.media.SoundPool
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.data.model.SoundConfigModel
import com.android.systemui.keyguard.data.repository.KeyguardSoundRepository
import com.android.systemui.keyguard.data.repository.keyguardSoundRepository
import com.android.systemui.kosmos.audio.FakeAudioManager
import com.android.systemui.kosmos.audio.audioManager
import com.android.systemui.kosmos.runTest
import com.android.systemui.settings.userTracker
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.fakeSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class KeyguardSoundInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val settings = kosmos.fakeSettings
    private val underTest by lazy { kosmos.keyguardSoundInteractor }

    @Mock private lateinit var repository: KeyguardSoundRepository
    @Mock private lateinit var audioManager: FakeAudioManager

    @Mock private lateinit var mockSoundPool: SoundPool

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        whenever(audioManager.uiSoundsStreamType).thenReturn(AudioManager.STREAM_SYSTEM)
        whenever(audioManager.isStreamMute(any())).thenReturn(false)

        kosmos.audioManager = audioManager
        kosmos.keyguardSoundRepository = repository

        val config =
            SoundConfigModel(
                lockSounds = mockSoundPool,
                lockSoundId = LOCK_SOUND_ID,
                unlockSoundId = UNLOCK_SOUND_ID,
                trustedSoundId = TRUSTED_SOUND_ID,
                soundVolume = SOUND_VOLUME,
            )
        runBlocking { whenever(repository.getSoundConfig()).thenReturn(config) }
    }

    @Test
    @EnableFlags(Flags.FLAG_PLAY_KEYGUARD_SOUNDS_IN_FLEXIGLASS)
    fun playLockSound_playsWhenSettingEnabled() = kosmos.runTest {
        settings.putIntForUser(
            Settings.System.LOCKSCREEN_SOUNDS_ENABLED,
            1,
            kosmos.userTracker.userId,
        )

        underTest.playLockSound()

        verify(mockSoundPool)
            .play(eq(LOCK_SOUND_ID), eq(SOUND_VOLUME), eq(SOUND_VOLUME), any(), any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_PLAY_KEYGUARD_SOUNDS_IN_FLEXIGLASS)
    fun playLockSound_doesNotPlayWhenSettingDisabled() = kosmos.runTest {
        settings.putIntForUser(
            Settings.System.LOCKSCREEN_SOUNDS_ENABLED,
            0,
            kosmos.userTracker.userId,
        )

        underTest.playLockSound()

        verify(mockSoundPool, never()).play(any(), any(), any(), any(), any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_PLAY_KEYGUARD_SOUNDS_IN_FLEXIGLASS)
    fun playLockSound_doesNotPlayWhenMuted() = kosmos.runTest {
        settings.putIntForUser(
            Settings.System.LOCKSCREEN_SOUNDS_ENABLED,
            1,
            kosmos.userTracker.userId,
        )
        whenever(audioManager.isStreamMute(any())).thenReturn(true)

        underTest.playLockSound()

        verify(mockSoundPool, never()).play(any(), any(), any(), any(), any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_PLAY_KEYGUARD_SOUNDS_IN_FLEXIGLASS)
    fun playUnlockSound() = kosmos.runTest {
        settings.putIntForUser(
            Settings.System.LOCKSCREEN_SOUNDS_ENABLED,
            1,
            kosmos.userTracker.userId,
        )

        underTest.playUnlockSound()

        verify(mockSoundPool)
            .play(eq(UNLOCK_SOUND_ID), eq(SOUND_VOLUME), eq(SOUND_VOLUME), any(), any(), any())
    }

    @Test
    @EnableFlags(Flags.FLAG_PLAY_KEYGUARD_SOUNDS_IN_FLEXIGLASS)
    fun playTrustedSound() = kosmos.runTest {
        settings.putIntForUser(
            Settings.System.LOCKSCREEN_SOUNDS_ENABLED,
            1,
            kosmos.userTracker.userId,
        )

        underTest.playTrustedSound()

        verify(mockSoundPool)
            .play(eq(TRUSTED_SOUND_ID), eq(SOUND_VOLUME), eq(SOUND_VOLUME), any(), any(), any())
    }

    companion object {
        private const val LOCK_SOUND_ID = 1
        private const val UNLOCK_SOUND_ID = 2
        private const val TRUSTED_SOUND_ID = 3
        private const val SOUND_VOLUME = 0.5f
    }
}
