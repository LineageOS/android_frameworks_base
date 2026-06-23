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

package com.android.systemui

import android.app.Instrumentation
import android.os.Bundle
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

/**
 * A Rule that preserves the original Instrumentation instance and restores it after each test (and
 * before the class runs) to prevent spied/mocked Instrumentation from leaking to subsequent tests
 * if a test crashes and bypasses normal teardown.
 */
class InstrumentationPreservationRule : ExternalResource() {

    override fun before() {
        if (!SysuiTestCase.isOnDevice()) return
        if (originalInstrumentation == null) {
            originalInstrumentation = InstrumentationRegistry.getInstrumentation()
            originalArguments = InstrumentationRegistry.getArguments()
            Log.i(TAG, "Captured original instrumentation: $originalInstrumentation")
        } else {
            restore()
        }
    }

    override fun after() {
        restore()
    }

    private fun restore() {
        val original = originalInstrumentation ?: return
        val current = InstrumentationRegistry.getInstrumentation()
        if (current != original) {
            Log.i(TAG, "Restoring original instrumentation. Current: $current, Original: $original")
            InstrumentationRegistry.registerInstance(original, originalArguments)
        }
    }

    companion object {
        private const val TAG = "InstrumentationPreservationRule"

        private var originalInstrumentation: Instrumentation? = null
        private var originalArguments: Bundle? = null
    }
}
