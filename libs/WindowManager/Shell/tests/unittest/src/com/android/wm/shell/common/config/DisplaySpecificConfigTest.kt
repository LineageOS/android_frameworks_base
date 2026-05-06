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

package com.android.wm.shell.common.config

import android.content.Context
import android.hardware.display.DisplayManager
import android.testing.AndroidTestingRunner
import android.view.Display
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any // Added import
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidTestingRunner::class)
class DisplaySpecificConfigTest : ShellTestCase() {

    private val mockContext: Context = mock()
    private val mockDisplayManager: DisplayManager = mock()
    private val mockDisplay: Display = mock()
    private val mockDisplayContext: Context = mock()

    private lateinit var testConfig: TestDisplaySpecificConfig

    private val DISPLAY_ID = 5
    private val DEFAULT_DISPLAY_VALUE = "default_display_value"
    private val OTHER_DISPLAY_VALUE = "other_display_value"

    // Concrete class for testing
    class TestDisplaySpecificConfig(
        private val outerContext: Context,
        displayManager: DisplayManager,
        private val defaultVal: String,
        private val otherVal: String,
    ) : DisplaySpecificConfig(outerContext, displayManager) { // No type argument
        var loadMockValueCallCount = 0

        // Simulate loading different values based on context
        private fun loadMockValue(displayContext: Context): String {
            loadMockValueCallCount++
            return if (displayContext == outerContext) defaultVal else otherVal
        }

        fun getDefaultValue(displayId: Int): String {
            return getDisplaySpecificValue(displayId, "default_key") { ctx -> loadMockValue(ctx) }
        }

        fun getOtherValue(displayId: Int): String {
            return getDisplaySpecificValue(displayId, "other_key") { ctx -> loadMockValue(ctx) }
        }
    }

    @Before
    fun setUp() {
        whenever(mockContext.getSystemService(DisplayManager::class.java)) doReturn
            mockDisplayManager
        whenever(mockDisplayManager.getDisplay(eq(DISPLAY_ID))) doReturn mockDisplay
        whenever(mockContext.createDisplayContext(eq(mockDisplay))) doReturn mockDisplayContext

        testConfig =
            TestDisplaySpecificConfig(
                mockContext,
                mockDisplayManager,
                DEFAULT_DISPLAY_VALUE,
                OTHER_DISPLAY_VALUE,
            )
    }

    @Test
    fun getDisplaySpecificValue_defaultDisplay_usesBaseContext() {
        val value = testConfig.getDefaultValue(Display.DEFAULT_DISPLAY)
        assertThat(value).isEqualTo(DEFAULT_DISPLAY_VALUE)
        verify(mockContext, never()).createDisplayContext(any())
    }

    @Test
    fun getDisplaySpecificValue_specificDisplay_createsAndUsesDisplayContext() {
        val value = testConfig.getDefaultValue(DISPLAY_ID)
        assertThat(value).isEqualTo(OTHER_DISPLAY_VALUE)
        verify(mockContext, times(1)).createDisplayContext(eq(mockDisplay))
    }

    @Test
    fun getDisplaySpecificValue_cachesValuePerDisplayAndKey() {
        val value1 = testConfig.getDefaultValue(DISPLAY_ID)
        val value2 = testConfig.getDefaultValue(DISPLAY_ID)
        assertThat(value1).isEqualTo(OTHER_DISPLAY_VALUE)
        assertThat(value2).isEqualTo(value1)
        assertThat(testConfig.loadMockValueCallCount)
            .isEqualTo(1) // Loader called only once for this key

        val valueOtherKey = testConfig.getOtherValue(DISPLAY_ID)
        assertThat(valueOtherKey).isEqualTo(OTHER_DISPLAY_VALUE)
        assertThat(testConfig.loadMockValueCallCount).isEqualTo(2) // Called again for different key

        val valueDefaultDisplay = testConfig.getDefaultValue(Display.DEFAULT_DISPLAY)
        assertThat(valueDefaultDisplay).isEqualTo(DEFAULT_DISPLAY_VALUE)
        assertThat(testConfig.loadMockValueCallCount)
            .isEqualTo(3) // Called again for different display
    }

    @Test
    fun invalidateDisplayCaches_clearsCache() {
        testConfig.getDefaultValue(DISPLAY_ID)
        assertThat(testConfig.loadMockValueCallCount).isEqualTo(1)

        testConfig.invalidateDisplayCaches()

        testConfig.getDefaultValue(DISPLAY_ID)
        assertThat(testConfig.loadMockValueCallCount).isEqualTo(2)
    }
}
