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
package com.android.resources.targetapp

import android.content.res.Configuration
import android.content.res.Resources
import android.util.TypedValue
import androidx.test.InstrumentationRegistry
import androidx.test.filters.SmallTest
import androidx.test.runner.AndroidJUnit4
import com.android.resources.hostflagtargetapp.R
import java.util.Locale.US
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SmallTest
class HostFlagDeviceTest {
    private lateinit var mResources: Resources

    @Before
    @Throws(Exception::class)
    fun setUp() {
        val defaultLocaleConfiguration = Configuration()
        defaultLocaleConfiguration.setLocale(US)
        mResources = InstrumentationRegistry
            .getInstrumentation()
            .getContext()
            .createConfigurationContext(defaultLocaleConfiguration)
            .getResources()
    }

    @Test
    fun style_flagDisabled_resolvesToDefaultValues() {
        val theme = mResources.newTheme().apply { applyStyle(R.style.style1, true) }
        assertEquals(0, theme.resolve(R.attr.myEnabled).data) // false in resource is 0
        assertEquals(TypedValue.TYPE_DIMENSION, theme.resolve(R.attr.mySize).type)
    }

    @Test
    fun styleOverride_flagDisabled_fallsBackToUnflaggedValue() {
        val theme = mResources.newTheme().apply { applyStyle(R.style.style_override, true) }
        assertEquals(0, theme.resolve(R.attr.myEnabled).data) // false
    }

    @Test
    fun styleInheritance_flagDisabled_resolvesInheritedValues() {
        val theme = mResources.newTheme().apply { applyStyle(R.style.style2, true) }
        assertEquals(0xffff0000.toInt(), theme.resolve(R.attr.myColor).data) // inherits red
        assertEquals(TypedValue.TYPE_DIMENSION, theme.resolve(R.attr.mySize).type)
        assertEquals(0, theme.resolve(R.attr.myEnabled).data) // false from style1
    }

    @Test
    fun array_flagDisabled_removesFlaggedItems() {
        val array = mResources.getStringArray(R.array.array1)
        assertArrayEquals(arrayOf("item1", "item3", "item4"), array)
    }

    @Test
    fun style_flagEnabled_resolvesToFlaggedValues() {
        val theme = mResources.newTheme().apply { applyStyle(R.style.style1, true) }
        assertEquals(-1, theme.resolve(R.attr.myEnabled).data) // true in resource is -1
    }

    @Test
    fun styleOverride_flagEnabled_overridesWithFlaggedValue() {
        val theme = mResources.newTheme().apply { applyStyle(R.style.style_override, true) }
        assertEquals(-1, theme.resolve(R.attr.myEnabled).data) // true
    }

    @Test
    fun styleInheritance_flagEnabled_resolvesOverriddenInheritedValues() {
        val theme = mResources.newTheme().apply { applyStyle(R.style.style2, true) }
        assertEquals(0xff00ff00.toInt(), theme.resolve(R.attr.myColor).data) // green override
        assertEquals(TypedValue.TYPE_DIMENSION, theme.resolve(R.attr.mySize).type)
        assertEquals(-1, theme.resolve(R.attr.myEnabled).data) // true from style1
    }

    @Test
    fun array_flagEnabled_removesUnflaggedItems() {
        val array = mResources.getStringArray(R.array.array1)
        assertArrayEquals(arrayOf("item1", "item2", "item4"), array)
    }

    private fun Resources.Theme.resolve(resId: Int): TypedValue {
        val value = TypedValue()
        assertTrue(resolveAttribute(resId, value, true))
        return value
    }
}
