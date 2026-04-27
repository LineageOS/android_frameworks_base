/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.input

import android.content.Context
import android.content.pm.PackageManager
import android.platform.test.annotations.Presubmit
import android.testing.TestableContext
import android.testing.TestableResources
import androidx.test.core.app.ApplicationProvider
import com.android.internal.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.MockitoJUnitRunner
import org.xmlpull.v1.XmlPullParserException

/** Build/Install/Run: atest InputTests:AllowedPeripheralAppsManagerTest */
@Presubmit
@RunWith(MockitoJUnitRunner::class)
class AllowedPeripheralAppsManagerTest {
    companion object {
        private const val TEST_VID_1 = 0x1A2B
        private const val TEST_VID_2 = 0x3C4D

        private const val TEST_UID = 10123

        private const val TEST_PACKAGE = "com.test.peripheral.app"
        private const val WRONG_PACKAGE = "com.wrong.package"
    }

    @get:Rule val testableContext = TestableContext(ApplicationProvider.getApplicationContext())

    @Mock private lateinit var packageManager: PackageManager
    @Mock private lateinit var context: Context

    private lateinit var testableResources: TestableResources
    private lateinit var manager: AllowedPeripheralAppsManager

    @Before
    fun setUp() {
        `when`(context.packageManager).thenReturn(packageManager)

        testableResources = testableContext.orCreateTestableResources
        val testPeripheralAppsXml =
            testableContext.resources.getXml(
                com.android.test.input.R.xml.test_peripheral_customization_apps
            )
        testableResources.addOverride(R.xml.peripheral_customization_apps, testPeripheralAppsXml)
        `when`(context.resources).thenReturn(testableContext.resources)

        manager = AllowedPeripheralAppsManager(context)
    }

    @Test
    fun isAppAllowed_Success() {
        `when`(packageManager.getPackagesForUid(TEST_UID)).thenReturn(arrayOf(TEST_PACKAGE))
        `when`(
                packageManager.hasSigningCertificate(
                    eq(TEST_UID),
                    any(),
                    eq(PackageManager.CERT_INPUT_SHA256),
                )
            )
            .thenReturn(true)

        assertTrue(manager.isAppAllowed(TEST_VID_1, TEST_UID))
    }

    @Test
    fun isAppAllowed_VidNotFound_ReturnsFalse() {
        assertFalse(manager.isAppAllowed(0x1234, TEST_UID))
    }

    @Test
    fun isAppAllowed_PackageMismatch_ReturnsFalse() {
        `when`(packageManager.getPackagesForUid(TEST_UID)).thenReturn(arrayOf(WRONG_PACKAGE))

        assertFalse(manager.isAppAllowed(TEST_VID_1, TEST_UID))
    }

    @Test
    fun isAppAllowed_NoPackagesForUid_ReturnsFalse() {
        `when`(packageManager.getPackagesForUid(TEST_UID)).thenReturn(null)

        assertFalse(manager.isAppAllowed(TEST_VID_1, TEST_UID))
    }

    @Test
    fun isAppAllowed_DigestMismatch_ReturnsFalse() {
        `when`(packageManager.getPackagesForUid(TEST_UID)).thenReturn(arrayOf(TEST_PACKAGE))
        `when`(
                packageManager.hasSigningCertificate(
                    eq(TEST_UID),
                    any(),
                    eq(PackageManager.CERT_INPUT_SHA256),
                )
            )
            .thenReturn(false)

        assertFalse(manager.isAppAllowed(TEST_VID_2, TEST_UID))
    }

    @Test
    fun isAppAllowed_invalidConfigMissingDigest_throws() {
        val testPeripheralAppsXml =
            testableContext.resources.getXml(
                com.android.test.input.R.xml.test_peripheral_customization_apps_invalid
            )
        testableResources.addOverride(R.xml.peripheral_customization_apps, testPeripheralAppsXml)

        val exception =
            assertThrows(RuntimeException::class.java) {
                manager.isAppAllowed(TEST_VID_1, TEST_UID)
            }
        assertTrue(exception.cause is XmlPullParserException)
    }
}
