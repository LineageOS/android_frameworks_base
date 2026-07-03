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
import android.provider.Settings
import com.android.systemui.Flags
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.keyguard.data.model.SoundConfigModel
import com.android.systemui.keyguard.data.repository.KeyguardSoundRepository
import com.android.systemui.settings.UserTracker
import com.android.systemui.util.settings.SystemSettings
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@SysUISingleton
class KeyguardSoundInteractor
@Inject
constructor(
    private val repository: KeyguardSoundRepository,
    private val systemSettings: SystemSettings,
    private val userTracker: UserTracker,
    private val audioManager: AudioManager,
    @Background private val bgDispatcher: CoroutineDispatcher,
) {
    suspend fun loadSounds() {
        repository.loadSounds()
    }

    suspend fun playLockSound() {
        playSound { it.lockSoundId }
    }

    suspend fun playUnlockSound() {
        playSound { it.unlockSoundId }
    }

    suspend fun playTrustedSound() {
        playSound { it.trustedSoundId }
    }

    private suspend fun playSound(soundIdSelector: (SoundConfigModel) -> Int) {
        if (!Flags.playKeyguardSoundsInFlexiglass()) return

        withContext(bgDispatcher) {
            val config = repository.getSoundConfig()
            val soundId = soundIdSelector(config)
            if (soundId == 0) return@withContext

            val lockscreenSoundsEnabled =
                systemSettings.getIntForUser(
                    Settings.System.LOCKSCREEN_SOUNDS_ENABLED,
                    1,
                    userTracker.userId,
                )
            if (lockscreenSoundsEnabled != 1) return@withContext

            val uiSoundsStreamType = audioManager.uiSoundsStreamType
            if (audioManager.isStreamMute(uiSoundsStreamType)) return@withContext

            val volume = config.soundVolume
            config.lockSounds.play(
                soundId,
                /* leftVolume= */ volume,
                /* rightVolume= */ volume,
                /* priority= */ 1,
                /* loop= */ 0,
                /* rate= */ 1.0f,
            )
        }
    }
}
