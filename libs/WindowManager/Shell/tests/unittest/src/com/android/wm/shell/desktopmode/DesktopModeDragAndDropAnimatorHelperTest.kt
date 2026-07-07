/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.desktopmode

import android.app.ActivityManager
import android.app.WindowConfiguration
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.SystemProperties
import android.platform.test.flag.junit.SetFlagsRule
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.WindowContainerTransaction
import androidx.core.util.Supplier
import androidx.test.internal.runner.junit4.statement.UiThreadStatement.runOnUiThread
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.google.common.truth.Truth.assertThat
import junit.framework.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.mockito.quality.Strictness

class DesktopModeDragAndDropAnimatorHelperTest {

    @get:Rule val setFlagsRule = SetFlagsRule()

    private val context = mock<Context>()
    private val transaction = mock<SurfaceControl.Transaction>()
    private val transactionSupplier = mock<Supplier<SurfaceControl.Transaction>>()

    private lateinit var helper: DesktopModeDragAndDropAnimatorHelper

    @Before
    fun setUp() {
        helper =
            DesktopModeDragAndDropAnimatorHelper(
                context = context,
                transactionSupplier = transactionSupplier,
            )
        whenever(transactionSupplier.get()).thenReturn(transaction)
        whenever(transaction.show(any())).thenReturn(transaction)
        whenever(transaction.setScale(any(), any(), any())).thenReturn(transaction)
        whenever(transaction.setPosition(any(), any(), any())).thenReturn(transaction)
        whenever(transaction.setAlpha(any(), any())).thenReturn(transaction)
    }

    @Test
    fun openTransition_returnsTabTearingAnimator() = runOnUiThread {
        val finishCallback = mock<Function1<WindowContainerTransaction?, Unit>>()

        val springAnimator = helper.createAnimator(OPEN_CHANGE, DRAG_TASK_BOUNDS, finishCallback)

        assertThat(springAnimator).isInstanceOf(DesktopModeDragAndDropSpringAnimator::class.java)
    }

    @Test
    fun propertyValue_returnsSystemPropertyValue() {
        val mockitoSession =
            ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(android.os.SystemProperties::class.java)
                .startMocking()

        val name = "property_name"
        val value = 10f

        whenever(android.os.SystemProperties.getInt(eq(systemPropertiesKey(name)), anyInt()))
            .thenReturn(value.toInt())

        assertEquals(
            "Expects to return system properties stored value",
            /* expected= */ value,
            /* actual= */ DesktopModeDragAndDropAnimatorHelper.propertyValue(name),
        )

        mockitoSession.finishMocking()
    }

    @Test
    fun propertyValue_withScale_returnsScaledSystemPropertyValue() {
        val mockitoSession =
            ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(android.os.SystemProperties::class.java)
                .startMocking()

        val name = "property_name"
        val value = 10f
        val scale = 100f

        whenever(android.os.SystemProperties.getInt(eq(systemPropertiesKey(name)), anyInt()))
            .thenReturn(value.toInt())

        assertEquals(
            "Expects to return scaled system properties stored value",
            /* expected= */ value / scale,
            /* actual= */ DesktopModeDragAndDropAnimatorHelper.propertyValue(name, scale = scale),
        )

        mockitoSession.finishMocking()
    }

    @Test
    fun propertyValue_notSet_returnsDefaultValue() {
        val mockitoSession =
            ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(android.os.SystemProperties::class.java)
                .startMocking()

        val name = "property_name"
        val defaultValue = 50f

        whenever(
                android.os.SystemProperties.getInt(
                    eq(systemPropertiesKey(name)),
                    eq(defaultValue.toInt()),
                )
            )
            .thenReturn(defaultValue.toInt())

        assertEquals(
            "Expects to return the default value",
            /* expected= */ defaultValue,
            /* actual= */ DesktopModeDragAndDropAnimatorHelper.propertyValue(
                name,
                default = defaultValue,
            ),
        )

        mockitoSession.finishMocking()
    }

    @Test
    fun propertyValue_withScaleNotSet_returnsDefaultValue() {
        val mockitoSession =
            ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(android.os.SystemProperties::class.java)
                .startMocking()

        val name = "property_name"
        val defaultValue = 0.5f
        val scale = 100f
        // Default value is multiplied when provided as a default value for [SystemProperties]
        val scaledDefault = (defaultValue * scale).toInt()

        whenever(SystemProperties.getInt(eq(systemPropertiesKey(name)), eq(scaledDefault)))
            .thenReturn(scaledDefault)

        assertEquals(
            "Expects to return the default value",
            /* expected= */ defaultValue,
            /* actual= */ DesktopModeDragAndDropAnimatorHelper.propertyValue(
                name,
                default = defaultValue,
                scale = scale,
            ),
        )

        mockitoSession.finishMocking()
    }

    private fun systemPropertiesKey(name: String) =
        "${DesktopModeDragAndDropAnimatorHelper.SYSTEM_PROPERTIES_GROUP}.$name"

    private companion object {
        val TASK_INFO_FREEFORM =
            ActivityManager.RunningTaskInfo().apply {
                baseIntent =
                    Intent().apply {
                        component = ComponentName("com.example.app", "com.example.app.MainActivity")
                    }
                configuration.windowConfiguration.windowingMode =
                    WindowConfiguration.WINDOWING_MODE_FREEFORM
            }

        val OPEN_CHANGE =
            TransitionInfo.Change(/* container= */ mock(), /* leash= */ mock()).apply {
                mode = WindowManager.TRANSIT_OPEN
                taskInfo = TASK_INFO_FREEFORM
            }

        val DRAG_TASK_BOUNDS = Rect(100, 100, 500, 300)
    }
}
