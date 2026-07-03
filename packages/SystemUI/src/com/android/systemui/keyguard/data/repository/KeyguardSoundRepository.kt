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

package com.android.systemui.keyguard.data.repository

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.provider.Settings
import android.util.Log
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.keyguard.data.model.SoundConfigModel
import com.android.systemui.keyguard.data.source.SoundPoolFactory
import com.android.systemui.util.settings.GlobalSettings
import javax.inject.Inject
import kotlin.math.pow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@SysUISingleton
class KeyguardSoundRepository
@Inject
constructor(
    @Application private val applicationContext: Context,
    @Background private val bgDispatcher: CoroutineDispatcher,
    private val soundPoolFactory: SoundPoolFactory,
    private val globalSettings: GlobalSettings,
) {

    private val soundConfigDeferred = CompletableDeferred<SoundConfigModel>()

    /**
     * This waits for [loadSounds] to populate [soundConfigDeferred] before returning the config to
     * the code which tries to play the sounds.
     */
    suspend fun getSoundConfig(): SoundConfigModel = soundConfigDeferred.await()

    suspend fun loadSounds() {
        withContext(bgDispatcher) {
            val sounds =
                soundPoolFactory.create(
                    /* maxStreams= */ 1,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )

            val lockSoundId = loadSound(sounds, Settings.Global.LOCK_SOUND)
            val unlockSoundId = loadSound(sounds, Settings.Global.UNLOCK_SOUND)
            val trustedSoundId = loadSound(sounds, Settings.Global.TRUSTED_SOUND)

            val lockSoundDefaultAttenuation =
                applicationContext.resources.getInteger(
                    com.android.internal.R.integer.config_lockSoundVolumeDb
                )

            // Attenuation is measured in decibels (dB), while SoundPool expects the amplitude:
            // amplitude = 10 ^ (dB / 20)
            // Reference: https://en.wikipedia.org/wiki/Decibel#Conversions.
            val volume = 10.0f.pow(lockSoundDefaultAttenuation / 20.0f)
            soundConfigDeferred.complete(
                SoundConfigModel(
                    lockSounds = sounds,
                    lockSoundId = lockSoundId,
                    unlockSoundId = unlockSoundId,
                    trustedSoundId = trustedSoundId,
                    soundVolume = volume,
                )
            )
        }
    }

    private fun loadSound(sounds: SoundPool, settingsKey: String): Int {
        val path = globalSettings.getString(settingsKey)
        val soundId = if (path != null) sounds.load(path, 1) else 0
        if (path == null || soundId == 0) {
            Log.w(TAG, "failed to load sound for the $settingsKey key")
        }
        return soundId
    }

    companion object {
        private const val TAG = "KeyguardSoundRepository"
    }
}
