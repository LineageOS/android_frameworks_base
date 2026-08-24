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

package com.android.wm.shell.common

import android.content.Context
import android.os.Looper
import android.platform.test.annotations.EnableFlags
import androidx.test.filters.SmallTest
import com.android.window.flags.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestHandler
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.atLeastOnce
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for {@link ThemedCustomPointerIconManager}.
 *
 * Build/Install/Run:
 * atest WMShellUnitTests:ThemedCustomPointerIconManagerTest
 */
@SmallTest
class ThemedCustomPointerIconManagerTest : ShellTestCase() {

    private val testHandler = TestHandler(Looper.getMainLooper())

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_NO_RESIZE_CURSOR)
    fun testThemedCustomPointerIconManager_registersSettingsObservers() {
        val mockContext = mock<Context>()
        val mockContentResolver = mock<android.content.ContentResolver>()
        whenever(mockContext.contentResolver).thenReturn(mockContentResolver)

        ThemedCustomPointerIconManager(
            mockContext,
            testHandler,
        )

        verify(mockContentResolver)
            .registerContentObserver(
                eq(
                    android.provider.Settings.System.getUriFor(
                        android.provider.Settings.System.POINTER_SCALE
                    )
                ),
                eq(false),
                any(),
                any(),
            )
        verify(mockContentResolver)
            .registerContentObserver(
                eq(
                    android.provider.Settings.System.getUriFor(
                        android.provider.Settings.System.POINTER_FILL_STYLE
                    )
                ),
                eq(false),
                any(),
                any(),
            )
        verify(mockContentResolver)
            .registerContentObserver(
                eq(
                    android.provider.Settings.System.getUriFor(
                        android.provider.Settings.System.POINTER_STROKE_STYLE
                    )
                ),
                eq(false),
                any(),
                any(),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_NO_RESIZE_CURSOR)
    fun testThemedCustomPointerIconManager_onChangeClearsCache() {
        val mockContext = mock<Context>()
        val mockContentResolver = mock<android.content.ContentResolver>()
        whenever(mockContext.contentResolver).thenReturn(mockContentResolver)

        val manager =
            ThemedCustomPointerIconManager(
                mockContext,
                testHandler,
            )

        val observerCaptor = argumentCaptor<android.database.ContentObserver>()
        verify(mockContentResolver, atLeastOnce())
            .registerContentObserver(any(), any(), observerCaptor.capture(), any())

        // Trigger onChange
        observerCaptor.firstValue.onChange(false)

        assertThat(manager.isCacheEmpty).isTrue()
    }
}
