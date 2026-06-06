/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.wm.shell.windowdecor.additionalviewcontainer

import android.content.res.CompatibilityInfo
import android.os.Looper
import android.testing.AndroidTestingRunner
import android.view.Display
import android.view.DisplayAdjustments
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.test.filters.SmallTest
import com.android.wm.shell.ShellTestCase
import com.google.common.truth.Truth.assertThat
import java.util.function.Supplier
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Answers.RETURNS_SELF
import org.mockito.ArgumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Tests for [AdditionalViewHostViewContainer].
 *
 * Build/Install/Run: atest WMShellUnitTests:AdditionalViewHostViewContainerTest
 */
@SmallTest
@RunWith(AndroidTestingRunner::class)
class AdditionalViewHostViewContainerTest : ShellTestCase() {
    private val mockTransactionSupplier = mock<Supplier<SurfaceControl.Transaction>>()
    private val mockTransaction = mock<SurfaceControl.Transaction>(defaultAnswer = RETURNS_SELF)
    private val mockSurface = mock<SurfaceControl>()
    private val mockViewHost = mock<SurfaceControlViewHost>()
    private lateinit var viewContainer: AdditionalViewHostViewContainer

    @Before
    fun setUp() {
        whenever(mockTransactionSupplier.get()).thenReturn(mockTransaction)
    }

    @Test
    fun testReleaseView_ViewRemoved() {
        viewContainer =
            AdditionalViewHostViewContainer(mockSurface, mockViewHost, mockTransactionSupplier)
        viewContainer.releaseView()
        verify(mockViewHost).release()
        verify(mockTransaction).remove(mockSurface)
        verify(mockTransaction).apply()
    }

    @Test
    fun testCreate() {
        // Prepare a looper without looping so handlers can be created in this thread
        Looper.prepare()

        val layer = 9064
        val x = 100
        val y = 200
        val width = 300
        val height = 400

        val mockDisplayAdjustments = mock<DisplayAdjustments>()
        whenever(mockDisplayAdjustments.compatibilityInfo).thenReturn(mock<CompatibilityInfo>())
        val mockDisplay = mock<Display>()
        whenever(mockDisplay.displayAdjustments).thenReturn(mockDisplayAdjustments)

        val mockView = mock<View>()
        val elevation = 10f

        whenever(mockView.z).thenReturn(elevation)
        viewContainer =
            AdditionalViewHostViewContainer.create(
                context = context,
                windowSurface = mockSurface,
                surfaceLayer = layer,
                x = x,
                y = y,
                width = width,
                height = height,
                flags = 0,
                display = mockDisplay,
                rootView = mockView,
                transactionSupplier = mockTransactionSupplier,
                callSite = "",
            )

        val lpCaptor = ArgumentCaptor.forClass(ViewGroup.LayoutParams::class.java)
        verify(mockView).layoutParams = lpCaptor.capture()
        assertThat(lpCaptor.value).isNotNull()
        val layoutParams = lpCaptor.value as WindowManager.LayoutParams

        assertThat(layoutParams.width).isEqualTo(width)
        assertThat(layoutParams.height).isEqualTo(height)
        assertThat(
                layoutParams.privateFlags and
                    WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY
            )
            .isNotEqualTo(0)

        val surfaceInsets = layoutParams.surfaceInsets
        assertThat(surfaceInsets.left).isGreaterThan(0)
        assertThat(surfaceInsets.top).isGreaterThan(0)
        assertThat(surfaceInsets.right).isGreaterThan(0)
        assertThat(surfaceInsets.bottom).isGreaterThan(0)

        verify(mockTransaction)
            .setPosition(
                mockSurface,
                x.toFloat() - surfaceInsets.left,
                y.toFloat() - surfaceInsets.top,
            )
        verify(mockTransaction)
            .setCrop(
                mockSurface,
                0f,
                0f,
                width.toFloat() + surfaceInsets.left + surfaceInsets.right,
                height.toFloat() + surfaceInsets.top + surfaceInsets.bottom,
            )
        verify(mockTransaction).show(mockSurface)
        verify(mockTransaction).apply()
    }
}
