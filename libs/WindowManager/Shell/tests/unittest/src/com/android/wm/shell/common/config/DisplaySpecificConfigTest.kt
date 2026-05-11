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
import android.testing.AndroidTestingRunner
import android.view.Display
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.common.DisplayController
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidTestingRunner::class)
class DisplaySpecificConfigTest : ShellTestCase() {

    private val mockContext: Context = mock()
    private val mockDisplayController: DisplayController = mock()
    private val mockDisplayContext: Context = mock()

    private lateinit var configHelper: DisplaySpecificConfig

    private val DISPLAY_ID = 5
    private val DEFAULT_DISPLAY_VALUE = "default_display_value"
    private val OTHER_DISPLAY_VALUE = "other_display_value"

    @Before
    fun setUp() {
        whenever(mockDisplayController.getDisplayContext(eq(Display.DEFAULT_DISPLAY))) doReturn
            mockContext
        whenever(mockDisplayController.getDisplayContext(eq(DISPLAY_ID))) doReturn
            mockDisplayContext

        configHelper = DisplaySpecificConfig(mockContext, mockDisplayController)
    }

    @Test
    fun getDisplaySpecificValue_defaultDisplay_usesBaseContext() {
        var loadCount = 0
        val value =
            configHelper.getDisplaySpecificValue(Display.DEFAULT_DISPLAY, "key") { ctx ->
                loadCount++
                if (ctx == mockContext) DEFAULT_DISPLAY_VALUE else OTHER_DISPLAY_VALUE
            }
        assertThat(value).isEqualTo(DEFAULT_DISPLAY_VALUE)
        assertThat(loadCount).isEqualTo(1)
        verify(mockDisplayController).getDisplayContext(eq(Display.DEFAULT_DISPLAY))
    }

    @Test
    fun getDisplaySpecificValue_specificDisplay_usesDisplayContextFromController() {
        var loadCount = 0
        val value =
            configHelper.getDisplaySpecificValue(DISPLAY_ID, "key") { ctx ->
                loadCount++
                if (ctx == mockDisplayContext) OTHER_DISPLAY_VALUE else DEFAULT_DISPLAY_VALUE
            }
        assertThat(value).isEqualTo(OTHER_DISPLAY_VALUE)
        assertThat(loadCount).isEqualTo(1)
        verify(mockDisplayController).getDisplayContext(eq(DISPLAY_ID))
    }

    @Test
    fun getDisplaySpecificValue_fallbackToBaseContextIfControllerReturnsNull() {
        whenever(mockDisplayController.getDisplayContext(eq(DISPLAY_ID))) doReturn null

        var loadCount = 0
        val value =
            configHelper.getDisplaySpecificValue(DISPLAY_ID, "key") { ctx ->
                loadCount++
                if (ctx == mockContext) DEFAULT_DISPLAY_VALUE else OTHER_DISPLAY_VALUE
            }
        assertThat(value).isEqualTo(DEFAULT_DISPLAY_VALUE)
        assertThat(loadCount).isEqualTo(1)
        verify(mockDisplayController).getDisplayContext(eq(DISPLAY_ID))
    }

    @Test
    fun getDisplaySpecificValue_cachesValuePerDisplayAndKey() {
        var loadCount = 0
        val loader: (Context) -> String = { ctx ->
            loadCount++
            if (ctx == mockDisplayContext) OTHER_DISPLAY_VALUE else DEFAULT_DISPLAY_VALUE
        }

        // Load default key for DISPLAY_ID
        val val1 = configHelper.getDisplaySpecificValue(DISPLAY_ID, "default_key", loader)
        val val2 = configHelper.getDisplaySpecificValue(DISPLAY_ID, "default_key", loader)
        assertThat(val1).isEqualTo(OTHER_DISPLAY_VALUE)
        assertThat(val2).isEqualTo(val1)
        assertThat(loadCount).isEqualTo(1) // Cached!

        // Load different key for DISPLAY_ID
        val valOtherKey = configHelper.getDisplaySpecificValue(DISPLAY_ID, "other_key", loader)
        assertThat(valOtherKey).isEqualTo(OTHER_DISPLAY_VALUE)
        assertThat(loadCount).isEqualTo(2) // Loaded again for different key

        // Load default key for DEFAULT_DISPLAY
        val valDefaultDisplay =
            configHelper.getDisplaySpecificValue(Display.DEFAULT_DISPLAY, "default_key", loader)
        assertThat(valDefaultDisplay).isEqualTo(DEFAULT_DISPLAY_VALUE)
        assertThat(loadCount).isEqualTo(3) // Loaded again for different display
    }

    @Test
    fun invalidateDisplayCaches_clearsCache() {
        var loadCount = 0

        configHelper.getDisplaySpecificValue(DISPLAY_ID, "key") {
            loadCount++
            OTHER_DISPLAY_VALUE
        }
        assertThat(loadCount).isEqualTo(1)

        configHelper.invalidateDisplayCaches()

        configHelper.getDisplaySpecificValue(DISPLAY_ID, "key") {
            loadCount++
            OTHER_DISPLAY_VALUE
        }
        assertThat(loadCount).isEqualTo(2) // Re-loaded after invalidate
    }
}
