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
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.BrightnessInfo
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.UserManager
import android.view.Display
import com.android.settingslib.display.BrightnessUtils
import kotlin.math.max
import kotlin.math.min

/** Interface to abstract system actions performed by the Accessibility Menu. */
interface SystemActions {
    /** Returns whether the keyguard (screen lock) is currently locked. */
    val isKeyguardLocked: Boolean

    /** Returns the user ID associated with the accessibility service. */
    val userId: Int

    /**
     * Performs a global accessibility action.
     *
     * @param action The ID of the global action to perform (e.g.,
     *   [AccessibilityService.GLOBAL_ACTION_HOME]).
     * @return True if the action was performed successfully, false otherwise.
     */
    fun performGlobalAction(action: Int): Boolean

    /**
     * Adjusts the brightness by the given [increment] percentage.
     *
     * @param increment Percentage increment (e.g. +10 or -10).
     * @param displayId The ID of the display to adjust.
     * @return The new brightness percentage, or null if unresolvable.
     */
    fun adjustBrightness(increment: Int, displayId: Int = Display.DEFAULT_DISPLAY): Int?

    /**
     * Adjusts the volume by the given [direction].
     *
     * @param direction Volume adjustment direction (e.g., [AudioManager.ADJUST_RAISE]).
     * @param streamType The stream type to adjust (defaults to [AudioManager.STREAM_MUSIC]).
     * @return The new volume percentage, or null if unresolvable.
     */
    fun adjustVolume(direction: Int, streamType: Int = AudioManager.STREAM_MUSIC): Int?

    /**
     * Starts an Activity for the given [intent] with optional [flags].
     *
     * @param intent Target intent to launch.
     * @param flags Flags to add to the intent.
     * @return True if a matching Activity was resolved and started, false otherwise.
     */
    fun startActivity(intent: Intent, flags: Int): Boolean

    /** Sends the specified broadcast [intent]. */
    fun sendBroadcast(intent: Intent)

    /** Returns whether the given user [restriction] is active. */
    fun isUserRestrictionActive(restriction: String): Boolean
}

/**
 * A testable abstraction for framework operations that cannot be mocked directly (e.g. final
 * classes/methods).
 */
interface A11yServiceProxy {
    fun getBrightnessInfo(displayId: Int = Display.DEFAULT_DISPLAY): BrightnessInfo?

    fun setBrightness(displayId: Int, brightness: Float)

    fun performGlobalAction(action: Int): Boolean
}

/** Real Android framework implementation for production */
class A11yServiceProxyImpl(private val service: AccessibilityService) : A11yServiceProxy {
    private val displayManager by lazy { service.getSystemService(DisplayManager::class.java) }

    override fun getBrightnessInfo(displayId: Int): BrightnessInfo? {
        val display = displayManager?.getDisplay(displayId) ?: return null
        return display.brightnessInfo
    }

    override fun setBrightness(displayId: Int, brightness: Float) {
        displayManager?.setBrightness(displayId, brightness)
    }

    override fun performGlobalAction(action: Int): Boolean {
        return service.performGlobalAction(action)
    }
}

/** Implementation of [SystemActions] using Android system services and [AccessibilityService]. */
class SystemActionsImpl(
    private val service: AccessibilityService,
    private val proxy: A11yServiceProxy = A11yServiceProxyImpl(service),
) : SystemActions {

    private val audioManager by lazy { service.getSystemService(AudioManager::class.java) }
    private val keyguardManager by lazy { service.getSystemService(KeyguardManager::class.java) }
    private val userManager by lazy { service.getSystemService(UserManager::class.java) }

    override val isKeyguardLocked: Boolean
        get() = keyguardManager?.isKeyguardLocked == true

    override val userId: Int
        get() = service.userId

    override fun performGlobalAction(action: Int): Boolean {
        return proxy.performGlobalAction(action)
    }

    override fun adjustBrightness(increment: Int, displayId: Int): Int? {
        val info = proxy.getBrightnessInfo(displayId) ?: return null
        val gamma =
            BrightnessUtils.convertLinearToGammaFloat(
                info.brightness,
                info.brightnessMinimum,
                info.brightnessMaximum,
            )
        val gammaDelta = (increment * BrightnessUtils.GAMMA_SPACE_MAX) / 100
        val targetGamma =
            max(
                BrightnessUtils.GAMMA_SPACE_MIN,
                min(BrightnessUtils.GAMMA_SPACE_MAX, gamma + gammaDelta),
            )

        val brightness =
            BrightnessUtils.convertGammaToLinearFloat(
                targetGamma,
                info.brightnessMinimum,
                info.brightnessMaximum,
            )
        proxy.setBrightness(displayId, brightness)
        return ((targetGamma * 100) / BrightnessUtils.GAMMA_SPACE_MAX).toInt()
    }

    override fun adjustVolume(direction: Int, streamType: Int): Int? {
        val am = audioManager ?: return null
        am.adjustStreamVolume(streamType, direction, AudioManager.FLAG_REMOVE_SOUND_AND_VIBRATE)
        val maxVolume = am.getStreamMaxVolume(streamType)
        val volume = am.getStreamVolume(streamType)
        if (maxVolume <= 0) return 0
        return (volume * 100) / maxVolume
    }

    override fun startActivity(intent: Intent, flags: Int): Boolean {
        val packageManager = service.packageManager
        val activities =
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
            )
        return if (activities.isNotEmpty()) {
            val intentToStart =
                Intent(intent).apply {
                    addFlags(flags)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            service.startActivity(intentToStart)
            true
        } else {
            false
        }
    }

    override fun sendBroadcast(intent: Intent) {
        service.sendBroadcast(intent)
    }

    override fun isUserRestrictionActive(restriction: String): Boolean {
        val um = userManager ?: return false
        return um.hasUserRestriction(restriction)
    }
}
