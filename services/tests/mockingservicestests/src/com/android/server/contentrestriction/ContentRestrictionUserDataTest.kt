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

package com.android.server.contentrestriction

import android.util.IndentingPrintWriter
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.io.StringWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Unit tests for [ContentRestrictionUserData].
 *
 * Build/Install/Run: atest
 * FrameworksMockingServicesTests:com.android.server.contentrestriction.ContentRestrictionUserDataTest
 */
@RunWith(AndroidJUnit4::class)
class ContentRestrictionUserDataTest {

    @Test
    fun constructor_initializesFieldsWithDefaults() {
        val userData = ContentRestrictionUserData(10)

        assertEquals(10, userData.userId)
        assertFalse(userData.contentRestrictionEnabled)
        assertThat(userData.contentRestrictionPackages).isEmpty()
    }

    @Test
    fun dump_printsUserDataState() {
        val userData = ContentRestrictionUserData(0)
        userData.contentRestrictionEnabled = true
        userData.contentRestrictionPackages["source1"] = listOf("pkg1", "pkg2")

        val stringWriter = StringWriter()
        val indentingPrintWriter = IndentingPrintWriter(stringWriter, "  ")

        userData.dump(indentingPrintWriter)
        indentingPrintWriter.flush()

        val dumpOutput = stringWriter.toString()
        assertTrue(dumpOutput.contains("User 0:"))
        assertTrue(dumpOutput.contains("contentRestrictionEnabled: true"))
        assertTrue(dumpOutput.contains("contentRestrictionPackages: {source1=[pkg1, pkg2]}"))
    }
}
