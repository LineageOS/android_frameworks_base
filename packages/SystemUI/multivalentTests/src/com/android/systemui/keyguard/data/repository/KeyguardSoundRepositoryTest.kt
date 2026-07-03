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

import android.media.SoundPool
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.data.source.SoundPoolFactory
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmos
import com.android.systemui.util.settings.fakeGlobalSettings
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class KeyguardSoundRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val underTest by lazy { kosmos.keyguardSoundRepository }

    @Mock private lateinit var soundPoolFactory: SoundPoolFactory
    @Mock private lateinit var mockSoundPool: SoundPool

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        kosmos.soundPoolFactory = soundPoolFactory

        mContext.orCreateTestableResources.addOverride(
            com.android.internal.R.integer.config_lockSoundVolumeDb,
            VOLUME_DB,
        )

        kosmos.fakeGlobalSettings.putString(Settings.Global.LOCK_SOUND, LOCK_SOUND_PATH)
        kosmos.fakeGlobalSettings.putString(Settings.Global.UNLOCK_SOUND, UNLOCK_SOUND_PATH)
        kosmos.fakeGlobalSettings.putString(Settings.Global.TRUSTED_SOUND, TRUSTED_SOUND_PATH)

        whenever(soundPoolFactory.create(any(), any())).thenReturn(mockSoundPool)
        whenever(mockSoundPool.load(eq(LOCK_SOUND_PATH), any())).thenReturn(LOCK_SOUND_ID)
        whenever(mockSoundPool.load(eq(UNLOCK_SOUND_PATH), any())).thenReturn(UNLOCK_SOUND_ID)
        whenever(mockSoundPool.load(eq(TRUSTED_SOUND_PATH), any())).thenReturn(TRUSTED_SOUND_ID)
    }

    @Test
    fun loadSounds_populatesSoundIdsAndVolume() = kosmos.runTest {
        underTest.loadSounds()

        val config = underTest.getSoundConfig()
        assertThat(config.lockSounds).isEqualTo(mockSoundPool)
        assertThat(config.lockSoundId).isEqualTo(LOCK_SOUND_ID)
        assertThat(config.unlockSoundId).isEqualTo(UNLOCK_SOUND_ID)
        assertThat(config.trustedSoundId).isEqualTo(TRUSTED_SOUND_ID)
        assertThat(config.soundVolume).isWithin(0.001f).of(EXPECTED_VOLUME)
    }

    companion object {
        private const val LOCK_SOUND_PATH = "test_lock"
        private const val UNLOCK_SOUND_PATH = "test_unlock"
        private const val TRUSTED_SOUND_PATH = "test_trusted"

        private const val LOCK_SOUND_ID = 1
        private const val UNLOCK_SOUND_ID = 2
        private const val TRUSTED_SOUND_ID = 3

        private const val VOLUME_DB = -20
        private const val EXPECTED_VOLUME = 0.1f // 10.0f.pow(-20 / 20) = 0.1f
    }
}
