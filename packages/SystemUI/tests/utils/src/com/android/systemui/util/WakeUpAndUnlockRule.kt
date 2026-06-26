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

package com.android.systemui.util

import android.app.KeyguardManager
import android.content.Context
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * A Junit Rule that ensures the device is awake and the keyguard is dismissed before the test runs.
 * Safe to use on host-side tests (e.g. Robolectric) as it will catch and log any errors arising
 * from UiDevice not being available.
 */
class WakeUpAndUnlockRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement {
        return object : Statement() {
            override fun evaluate() {
                try {
                    val instrumentation = InstrumentationRegistry.getInstrumentation()
                    val context = instrumentation.targetContext
                    val keyguardManager =
                        context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                    val device = UiDevice.getInstance(instrumentation)

                    val isScreenOn = device.isScreenOn
                    val isKeyguardLocked = keyguardManager.isKeyguardLocked

                    if (!isScreenOn || isKeyguardLocked) {
                        Log.d(
                            TAG,
                            "Device is locked or screen is off. Waking up and unlocking... " +
                                "(Screen on: $isScreenOn, Keyguard locked: $isKeyguardLocked)",
                        )
                        if (!isScreenOn) {
                            device.wakeUp()
                        }
                        device.executeShellCommand("wm dismiss-keyguard")
                    } else {
                        Log.d(TAG, "Device is already awake and unlocked. Skipping wake-up.")
                    }
                } catch (e: Throwable) {
                    Log.w(TAG, "Failed to wake up/unlock device.", e)
                }
                base.evaluate()
            }
        }
    }

    companion object {
        private const val TAG = "WakeUpAndUnlockRule"
    }
}
