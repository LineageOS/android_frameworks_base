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

import android.content.res.Resources
import androidx.test.InstrumentationRegistry
import androidx.test.filters.SmallTest
import androidx.test.runner.AndroidJUnit4
import com.android.resources.multilocaleapp.R
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests that given a device configured to specific preferred locales that strings resolve to
 * expected values. For example, testPreferredItThenDe assumes that the device is configured to
 * firstly prefer it with a backup preference of de. Then it looks at for example string4 which has
 * translations for fr, de, and it. Given that combination the resultant string should be the it one
 * and so it asserts that the value is it4.
 */
@RunWith(AndroidJUnit4::class)
@SmallTest
class MultilocaleDeviceTest {
    private lateinit var mResources: Resources

    @Before
    fun setUp() {
        mResources = InstrumentationRegistry.getInstrumentation().getTargetContext().getResources()
    }

    @Test
    fun testPreferredItThenDe() {
        // string1 has de and fr (prefers de)
        assertEquals("de1", mResources.getString(R.string.string1))
        // string2 has de and it (prefers it)
        assertEquals("it2", mResources.getString(R.string.string2))
        // string3 has fr and it (prefers it)
        assertEquals("it3", mResources.getString(R.string.string3))
        // string4 has fr, de, it (prefers it)
        assertEquals("it4", mResources.getString(R.string.string4))
    }

    @Test
    fun testPreferredFrThenIt() {
        // string1 has de and fr (prefers fr)
        assertEquals("fr1", mResources.getString(R.string.string1))
        // string2 has de and it (prefers it)
        assertEquals("it2", mResources.getString(R.string.string2))
        // string3 has fr and it (prefers fr)
        assertEquals("fr3", mResources.getString(R.string.string3))
        // string4 has fr, de, it (prefers fr)
        assertEquals("fr4", mResources.getString(R.string.string4))
    }

    @Test
    fun testPreferredFrThenDeThenIt() {
        // string1 has de and fr (prefers fr)
        assertEquals("fr1", mResources.getString(R.string.string1))
        // string2 has de and it (prefers de)
        assertEquals("de2", mResources.getString(R.string.string2))
        // string3 has fr and it (prefers fr)
        assertEquals("fr3", mResources.getString(R.string.string3))
        // string4 has fr, de, it (prefers fr)
        assertEquals("fr4", mResources.getString(R.string.string4))
    }
}
