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

package com.android.systemui.privacy

import android.location.flags.Flags.FLAG_LOCATION_INDICATORS_ENABLED
import android.location.flags.Flags.FLAG_LOCATION_INDICATORS_OUTLINE
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.dump.DumpManager
import com.android.systemui.res.R
import com.android.systemui.util.DeviceConfigProxy
import com.android.systemui.util.DeviceConfigProxyFake
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.time.FakeSystemClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations

@SmallTest
@RunWith(AndroidJUnit4::class)
class PrivacyConfigTest : SysuiTestCase() {

    private lateinit var privacyConfig: PrivacyConfig

    @Mock private lateinit var callback: PrivacyConfig.Callback
    @Mock private lateinit var dumpManager: DumpManager

    private lateinit var executor: FakeExecutor
    private lateinit var deviceConfigProxy: DeviceConfigProxy

    fun createPrivacyConfig(): PrivacyConfig {
        return PrivacyConfig(mContext, executor, deviceConfigProxy, dumpManager)
    }

    @Before
    fun setup() {
        MockitoAnnotations.initMocks(this)
        executor = FakeExecutor(FakeSystemClock())
        deviceConfigProxy = DeviceConfigProxyFake()

        privacyConfig = createPrivacyConfig()
        privacyConfig.addCallback(callback)

        executor.runAllReady()
    }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    fun getPrivacyColor_locationOnly_locationFlagEnabled_returnsLocationOnlyColor() {
        assertEquals(
            R.color.privacy_chip_location_only_background,
            PrivacyConfig.Companion.getPrivacyColor(mContext, locationOnly = true),
        )
    }

    @Test
    @DisableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    fun getPrivacyColor_locationOnly_locationFlagDisabled_returnsDefaultPrivacyColor() {
        assertEquals(
            R.color.privacy_chip_background,
            PrivacyConfig.Companion.getPrivacyColor(mContext, locationOnly = true),
        )
    }

    @Test
    fun getPrivacyColor_multiplePrivacyItems_returnsDefaultPrivacyColor() {
        assertEquals(
            R.color.privacy_chip_background,
            PrivacyConfig.Companion.getPrivacyColor(mContext, locationOnly = false),
        )
    }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_OUTLINE, FLAG_LOCATION_INDICATORS_ENABLED)
    fun getPrivacyOutlineColor_locationOnly_outlineFlagEnabled_returnsLocationOnlyOutlineColor() {
        assertEquals(
            R.color.privacy_chip_location_only_outline,
            PrivacyConfig.Companion.getPrivacyOutlineColor(mContext, locationOnly = true),
        )
    }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    @DisableFlags(FLAG_LOCATION_INDICATORS_OUTLINE)
    fun getPrivacyOutlineColor_locationOnly_outlineFlagDisabled_returnsTransparent() {
        assertEquals(
            R.color.transparent,
            PrivacyConfig.Companion.getPrivacyOutlineColor(mContext, locationOnly = true),
        )
    }

    @Test
    fun getPrivacyOutlineColor_multiplePrivacyItems_returnsTransparent() {
        assertEquals(
            R.color.transparent,
            PrivacyConfig.Companion.getPrivacyOutlineColor(mContext, locationOnly = false),
        )
    }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_OUTLINE, FLAG_LOCATION_INDICATORS_ENABLED)
    fun getPrivacyOutlineStroke_locationOnly_outlineFlagEnabled_returnsStroke() {
        assertEquals(
            1,
            PrivacyConfig.Companion.getPrivacyOutlineStroke(mContext, locationOnly = true),
        )
    }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    @DisableFlags(FLAG_LOCATION_INDICATORS_OUTLINE)
    fun getPrivacyOutlineStroke_locationOnly_outlineFlagDisabled_returnsNone() {
        assertEquals(
            0,
            PrivacyConfig.Companion.getPrivacyOutlineStroke(mContext, locationOnly = true),
        )
    }

    @Test
    fun getPrivacyOutlineStroke_multiplePrivacyItems_returnsNone() {
        assertEquals(
            0,
            PrivacyConfig.Companion.getPrivacyOutlineStroke(mContext, locationOnly = false),
        )
    }

    @Test
    fun privacyItemsAreLocationOnly_locationOnly_returnsTrue() {
        assertTrue(
            PrivacyConfig.Companion.privacyItemsAreLocationOnly(
                listOf(PrivacyItem(PrivacyType.TYPE_LOCATION, PrivacyApplication("app", 1)))
            )
        )
    }

    @Test
    fun privacyItemsAreLocationOnly_multiplePrivacyItems_returnsFalse() {
        assertFalse(
            PrivacyConfig.Companion.privacyItemsAreLocationOnly(
                listOf(
                    PrivacyItem(PrivacyType.TYPE_CAMERA, PrivacyApplication("app", 1)),
                    PrivacyItem(PrivacyType.TYPE_LOCATION, PrivacyApplication("app", 1)),
                )
            )
        )
    }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    fun testIsLocationIndicatorEnabled_flagEnabled_respectsResource() {
        // Resource is true -> returns true
        mContext.orCreateTestableResources.addOverride(
            R.bool.config_isLocationIndicatorEnabled,
            true,
        )
        assertTrue(PrivacyConfig.isLocationIndicatorEnabled(mContext))

        // Resource is false -> returns false
        mContext.orCreateTestableResources.addOverride(
            R.bool.config_isLocationIndicatorEnabled,
            false,
        )
        assertFalse(PrivacyConfig.isLocationIndicatorEnabled(mContext))
    }

    @Test
    @DisableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    fun testIsLocationIndicatorEnabled_flagDisabled_returnsFalse() {
        // Resource is true, but flag is disabled -> must return false
        mContext.orCreateTestableResources.addOverride(
            R.bool.config_isLocationIndicatorEnabled,
            true,
        )
        assertFalse(PrivacyConfig.isLocationIndicatorEnabled(mContext))
    }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    fun testLocationAvailable_cachesValueOnInitialization() {
        // 1. Resource is true during construction -> caches true
        mContext.orCreateTestableResources.addOverride(
            R.bool.config_isLocationIndicatorEnabled,
            true,
        )
        val testConfig = PrivacyConfig(mContext, executor, deviceConfigProxy, dumpManager)
        assertTrue(testConfig.locationAvailable)

        // 2. Resource changes to false after construction -> property must still return true
        // (cached)
        mContext.orCreateTestableResources.addOverride(
            R.bool.config_isLocationIndicatorEnabled,
            false,
        )
        assertTrue(testConfig.locationAvailable)
    }

    @Test
    @EnableFlags(FLAG_LOCATION_INDICATORS_ENABLED)
    fun testLocationAvailable_cachesFalseOnInitialization() {
        // 1. Resource is false during construction -> caches false
        mContext.orCreateTestableResources.addOverride(
            R.bool.config_isLocationIndicatorEnabled,
            false,
        )
        val testConfig = PrivacyConfig(mContext, executor, deviceConfigProxy, dumpManager)
        assertFalse(testConfig.locationAvailable)

        // 2. Resource changes to true after construction -> property must still return false
        // (cached)
        mContext.orCreateTestableResources.addOverride(
            R.bool.config_isLocationIndicatorEnabled,
            true,
        )
        assertFalse(testConfig.locationAvailable)
    }
}
