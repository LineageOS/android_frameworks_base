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

package com.android.systemui.accessibility.accessibilitymenu.menu.domain.interactor

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.hardware.display.BrightnessInfo
import android.media.AudioManager
import android.os.UserManager
import android.view.Display
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.display.BrightnessUtils
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.spy
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class SystemActionsImplTest {

    @Mock private lateinit var service: AccessibilityService
    @Mock private lateinit var proxy: A11yServiceProxy

    private lateinit var context: Context
    private lateinit var audioManager: AudioManager
    private lateinit var keyguardManager: KeyguardManager
    private lateinit var userManager: UserManager
    private lateinit var packageManager: PackageManager

    private lateinit var systemActions: SystemActionsImpl

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        context = ApplicationProvider.getApplicationContext()

        audioManager = spy(context.getSystemService(AudioManager::class.java)!!)
        keyguardManager = spy(context.getSystemService(KeyguardManager::class.java)!!)
        userManager = spy(context.getSystemService(UserManager::class.java)!!)
        packageManager = spy(context.packageManager)

        service.stub {
            on { getSystemServiceName(AudioManager::class.java) } doReturn Context.AUDIO_SERVICE
            on { getSystemService(Context.AUDIO_SERVICE) } doReturn audioManager

            on { getSystemServiceName(KeyguardManager::class.java) } doReturn
                Context.KEYGUARD_SERVICE
            on { getSystemService(Context.KEYGUARD_SERVICE) } doReturn keyguardManager

            on { getSystemServiceName(UserManager::class.java) } doReturn Context.USER_SERVICE
            on { getSystemService(Context.USER_SERVICE) } doReturn userManager

            on { packageManager } doReturn packageManager
        }

        systemActions = SystemActionsImpl(service, proxy)
    }

    @Test
    fun adjustVolume_maxVolumeZero_returnsZero() {
        audioManager.stub {
            on { getStreamMaxVolume(AudioManager.STREAM_MUSIC) } doReturn 0
            on { getStreamVolume(AudioManager.STREAM_MUSIC) } doReturn 10
        }

        val result = systemActions.adjustVolume(1)

        assertThat(result).isEqualTo(0)
    }

    @Test
    fun adjustVolume_validStreamVolume_computesCorrectPercentage() {
        audioManager.stub {
            on { getStreamMaxVolume(AudioManager.STREAM_MUSIC) } doReturn 15
            on { getStreamVolume(AudioManager.STREAM_MUSIC) } doReturn 5
        }

        val result = systemActions.adjustVolume(1)

        // (5 * 100) / 15 = 33
        assertThat(result).isEqualTo(33)
        verify(audioManager)
            .adjustStreamVolume(
                eq(AudioManager.STREAM_MUSIC),
                eq(1),
                eq(AudioManager.FLAG_REMOVE_SOUND_AND_VIBRATE),
            )
    }

    @Test
    fun adjustBrightness_validInfo_computesCorrectBrightnessPercentage() {
        val brightnessInfo =
            BrightnessInfo(
                0.5f,
                0.0f,
                1.0f,
                BrightnessInfo.HIGH_BRIGHTNESS_MODE_OFF,
                1.0f,
                BrightnessInfo.BRIGHTNESS_MAX_REASON_NONE,
            )
        proxy.stub { on { getBrightnessInfo(eq(Display.DEFAULT_DISPLAY)) } doReturn brightnessInfo }
        val increment = 10

        val result = systemActions.adjustBrightness(increment)

        val initialGamma = BrightnessUtils.convertLinearToGammaFloat(0.5f, 0.0f, 1.0f)
        val expectedPercentage =
            (((initialGamma + (increment * BrightnessUtils.GAMMA_SPACE_MAX) / 100) * 100) /
                BrightnessUtils.GAMMA_SPACE_MAX)
        assertThat(result).isNotNull()
        assertThat(result).isEqualTo(expectedPercentage)
        val captor = argumentCaptor<Float>()
        verify(proxy).setBrightness(eq(Display.DEFAULT_DISPLAY), captor.capture())
        assertThat(captor.firstValue).isGreaterThan(0.5f)
    }

    @Test
    fun adjustBrightness_nullInfo_returnsNull() {
        proxy.stub { on { getBrightnessInfo(any()) } doReturn null }

        val result = systemActions.adjustBrightness(10)

        assertThat(result).isNull()
    }

    @Test
    fun isKeyguardLocked_keyguardLocked_returnsTrue() {
        keyguardManager.stub { on { isKeyguardLocked } doReturn true }

        assertThat(systemActions.isKeyguardLocked).isTrue()
    }

    @Test
    fun isKeyguardLocked_keyguardUnlocked_returnsFalse() {
        keyguardManager.stub { on { isKeyguardLocked } doReturn false }

        assertThat(systemActions.isKeyguardLocked).isFalse()
    }

    @Test
    fun isUserRestrictionActive_restrictionPresent_returnsTrue() {
        val restriction = UserManager.DISALLOW_CONFIG_WIFI
        userManager.stub { on { hasUserRestriction(restriction) } doReturn true }

        val result = systemActions.isUserRestrictionActive(restriction)

        assertThat(result).isTrue()
        verify(userManager).hasUserRestriction(restriction)
    }

    @Test
    fun startActivity_activityResolved_launchesActivityAndReturnsTrue() {
        val intent = Intent(INTENT_ACTION)
        val originalFlags = intent.flags
        val mockResolveInfo = ResolveInfo()
        doReturn(listOf(mockResolveInfo))
            .whenever(packageManager)
            .queryIntentActivities(any(), any<PackageManager.ResolveInfoFlags>())

        val result = systemActions.startActivity(intent, Intent.FLAG_ACTIVITY_CLEAR_TOP)

        assertThat(result).isTrue()
        // Verify original intent's flags are untouched (no side-effect mutation)
        assertThat(intent.flags).isEqualTo(originalFlags)
        // Verify started intent copy has expected action and flags
        val captor = argumentCaptor<Intent>()
        verify(service).startActivity(captor.capture())
        assertThat(captor.firstValue.action).isEqualTo(INTENT_ACTION)
        assertThat(captor.firstValue.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP).isNotEqualTo(0)
        assertThat(captor.firstValue.flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
    }

    @Test
    fun startActivity_activityUnresolved_returnsFalse() {
        val intent = Intent(INTENT_ACTION)
        doReturn(emptyList<ResolveInfo>())
            .whenever(packageManager)
            .queryIntentActivities(any(), any<PackageManager.ResolveInfoFlags>())

        val result = systemActions.startActivity(intent, 0)

        assertThat(result).isFalse()
    }

    @Test
    fun performGlobalAction_validAction_delegatesToProxy() {
        val action = 100
        proxy.stub { on { performGlobalAction(action) } doReturn true }

        val result = systemActions.performGlobalAction(action)

        assertThat(result).isTrue()
        verify(proxy).performGlobalAction(action)
    }

    companion object {
        private const val INTENT_ACTION = "TEST_ACTION"
    }
}
