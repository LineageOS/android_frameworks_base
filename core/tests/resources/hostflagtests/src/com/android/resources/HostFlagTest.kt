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

import android.content.res.Flags
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.host.HostFlagsValueProvider
import com.android.tradefed.testtype.DeviceJUnit4ClassRunner
import com.android.tradefed.testtype.junit4.BaseHostJUnit4Test
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Test

@RunWith(DeviceJUnit4ClassRunner::class)
@RequiresFlagsEnabled(Flags.FLAG_BAG_READWRITE_FLAGS)
class HostFlagTest : BaseHostJUnit4Test() {
    @get:Rule
    val checkFlagsRule: CheckFlagsRule =
        HostFlagsValueProvider.createCheckFlagsRule { device }

    companion object {
        private const val TARGET_PACKAGE = "com.android.resources.hostflagtargetapp"
        private const val DEVICE_TEST_CLASS =
            "com.android.resources.targetapp.HostFlagDeviceTest"
        private const val FLAG_NAME = "android.content.res.test_flag_1"
    }

    @Before
    @Throws(Exception::class)
    fun setup() {
        val device = getDevice()
        device.enableAdbRoot()

        // Ensure the device supports read-write resource flagging
        val aflagsList = device.executeShellCommand("aflags list")
        Assume.assumeTrue(
            "Device does not support read-write resource flagging",
            aflagsList.contains(FLAG_NAME) &&
                aflagsList.contains("read-write")
        )

        setFlag(false)
    }

    @After
    @Throws(Exception::class)
    fun teardown() {
        val device = getDevice()
        device.executeShellCommand("aflags unset $FLAG_NAME --immediate")
    }

    @Test
    @Throws(Exception::class)
    fun style_flagDisabled_resolvesToDefaultValues() {
        assertTrue(
            runDeviceTests(
                TARGET_PACKAGE,
                DEVICE_TEST_CLASS,
                "style_flagDisabled_resolvesToDefaultValues"
            )
        )
    }

    @Test
    @Throws(Exception::class)
    fun styleOverride_flagDisabled_fallsBackToUnflaggedValue() {
        assertTrue(
            runDeviceTests(
                TARGET_PACKAGE,
                DEVICE_TEST_CLASS,
                "styleOverride_flagDisabled_fallsBackToUnflaggedValue"
            )
        )
    }

    @Test
    @Throws(Exception::class)
    fun styleInheritance_flagDisabled_resolvesInheritedValues() {
        assertTrue(
            runDeviceTests(
                TARGET_PACKAGE,
                DEVICE_TEST_CLASS,
                "styleInheritance_flagDisabled_resolvesInheritedValues"
            )
        )
    }

    @Test
    @Throws(Exception::class)
    fun array_flagDisabled_removesFlaggedItems() {
        assertTrue(
            runDeviceTests(
                TARGET_PACKAGE,
                DEVICE_TEST_CLASS,
                "array_flagDisabled_removesFlaggedItems"
            )
        )
    }

    @Test
    @Throws(Exception::class)
    fun style_flagEnabled_resolvesToFlaggedValues() {
        setFlag(true)
        assertTrue(
            runDeviceTests(
                TARGET_PACKAGE,
                DEVICE_TEST_CLASS,
                "style_flagEnabled_resolvesToFlaggedValues"
            )
        )
    }

    @Test
    @Throws(Exception::class)
    fun styleOverride_flagEnabled_overridesWithFlaggedValue() {
        setFlag(true)
        assertTrue(
            runDeviceTests(
                TARGET_PACKAGE,
                DEVICE_TEST_CLASS,
                "styleOverride_flagEnabled_overridesWithFlaggedValue"
            )
        )
    }

    @Test
    @Throws(Exception::class)
    fun styleInheritance_flagEnabled_resolvesOverriddenInheritedValues() {
        setFlag(true)
        assertTrue(
            runDeviceTests(
                TARGET_PACKAGE,
                DEVICE_TEST_CLASS,
                "styleInheritance_flagEnabled_resolvesOverriddenInheritedValues"
            )
        )
    }

    @Test
    @Throws(Exception::class)
    fun array_flagEnabled_removesUnflaggedItems() {
        setFlag(true)
        assertTrue(
            runDeviceTests(
                TARGET_PACKAGE,
                DEVICE_TEST_CLASS,
                "array_flagEnabled_removesUnflaggedItems"
            )
        )
    }

    @Throws(Exception::class)
    private fun setFlag(enabled: Boolean) {
        val device = getDevice()
        val expectedState = if (enabled) "enabled" else "disabled"
        val actionStr = if (enabled) "enable" else "disable"
        if (expectedState in device.executeShellCommand("aflags list | grep $FLAG_NAME")) {
            return
        }

        device.enableAdbRoot()
        assertTrue(device.isAdbRoot())
        device.executeShellCommand("aflags $actionStr $FLAG_NAME --immediate")
        assertTrue(expectedState in device.executeShellCommand("aflags list | grep $FLAG_NAME"))
    }
}
