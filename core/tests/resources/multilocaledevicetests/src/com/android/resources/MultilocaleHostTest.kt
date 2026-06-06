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
package com.android.resources

import com.android.tradefed.testtype.DeviceJUnit4ClassRunner
import com.android.tradefed.testtype.junit4.BaseHostJUnit4Test
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.runner.RunWith
import org.junit.Test

@RunWith(DeviceJUnit4ClassRunner::class)
class MultilocaleHostTest : BaseHostJUnit4Test() {
    companion object {
        private const val TARGET_PACKAGE = "com.android.resources.multilocaleapp"
        private var mOriginalLocales: String? = null
    }

    @Before
    @Throws(Exception::class)
    fun setup() {
        mOriginalLocales = getDevice().executeShellCommand("cmd locale get-to").trim()
    }

    @After
    @Throws(Exception::class)
    fun teardown() {
        if (mOriginalLocales != null) {
            getDevice().executeShellCommand("cmd locale set-to $mOriginalLocales")
        }
    }

    @Test
    @Throws(Exception::class)
    fun testPreferredLocalesItThenDe() {
        setDeviceLocales("it-IT,de-DE")
        assertTrue(runDeviceTests(TARGET_PACKAGE, "com.android.resources.targetapp.MultilocaleDeviceTest", "testPreferredItThenDe"))
    }

    @Test
    @Throws(Exception::class)
    fun testPreferredLocalesFrThenIt() {
        setDeviceLocales("fr-FR,it-IT")
        assertTrue(runDeviceTests(TARGET_PACKAGE, "com.android.resources.targetapp.MultilocaleDeviceTest", "testPreferredFrThenIt"))
    }

    @Test
    @Throws(Exception::class)
    fun testPreferredLocalesFrThenDeThenIt() {
        setDeviceLocales("fr-FR,de-DE,it-IT")
        assertTrue(runDeviceTests(TARGET_PACKAGE, "com.android.resources.targetapp.MultilocaleDeviceTest", "testPreferredFrThenDeThenIt"))
    }

    @Throws(Exception::class)
    private fun setDeviceLocales(locales: String) {
        getDevice().executeShellCommand("cmd locale set-to $locales")
    }
}
