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

package android.widget

import android.content.Context
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.view.ContextThemeWrapper
import android.view.flags.Flags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4::class)
@SmallTest
class TimePickerTest {
    @get:Rule
    val mSetFlagsRule = SetFlagsRule()

    private lateinit var mContext: Context

    @Before
    fun setUp() {
        mContext = InstrumentationRegistry.getInstrumentation().targetContext
    }

    @Test
    @EnableFlags(Flags.FLAG_TIME_PICKER_FOCUSED_HINT_COLOR_FIX)
    fun testTimePickerClockHeaderTextColor() {
        // Create context wrapped with Theme.Material.Light
        val themeContext = ContextThemeWrapper(mContext, android.R.style.Theme_Material_Light)

        // Instantiate TimePicker with wrapped context
        val timePicker = TimePicker(themeContext)

        // The test is only applicable for Clock mode
        if (timePicker.mode != TimePicker.MODE_CLOCK) {
            return
        }

        // Get the hour and minute views, which are exposed via @TestApi
        val hourView = timePicker.hourView as? TextView
        val minuteView = timePicker.minuteView as? TextView

        assertNotNull("Hour view should not be null", hourView)
        assertNotNull("Minute view should not be null", minuteView)

        // Verify that the hint text colors are set and match the text colors
        val hourTextColors = hourView!!.textColors
        val hourHintColors = hourView.hintTextColors
        assertNotNull("Hour text colors should not be null", hourTextColors)
        assertNotNull("Hour hint text colors should not be null", hourHintColors)
        assertEquals("Hour hint text color should match text color", hourTextColors, hourHintColors)

        val minuteTextColors = minuteView!!.textColors
        val minuteHintColors = minuteView.hintTextColors
        assertNotNull("Minute text colors should not be null", minuteTextColors)
        assertNotNull("Minute hint text colors should not be null", minuteHintColors)
        assertEquals("Minute hint text color should match text color", minuteTextColors, minuteHintColors)
    }
}
