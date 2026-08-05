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

package android.window

import android.os.test.recreateFromParcel
import android.platform.test.annotations.Presubmit
import android.window.FallbackDisplayLaunchRuleData.FALLBACK_REAL_CALLING_PROCESS_TDA
import android.window.FallbackDisplayLaunchRuleData.FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA
import android.window.FallbackDisplayLaunchRuleData.FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA
import android.window.FallbackDisplayLaunchRuleData.MAX_FALLBACK
import android.window.FallbackDisplayLaunchRuleData.MIN_FALLBACK
import android.window.FallbackDisplayLaunchRuleData.fallbackToString
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.KotlinTestParameters.testValues
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests for [FallbackDisplayLaunchRuleData].
 *
 * Build/Install/Run:
 *  atest FrameworksCoreTestsRavenwood:FallbackDisplayLaunchRuleDataTest
 *  atest FrameworksCoreTests:FallbackDisplayLaunchRuleDataTest
 */
@SmallTest
@Presubmit
@RunWith(TestParameterInjector::class)
class FallbackDisplayLaunchRuleDataTest {

    @Test
    fun testConstructor_invalidFallbackId_throwsIllegalArgumentException(
        @TestParameter invalidFallbackId: Int = testValues(-1, MAX_FALLBACK + 1)
    ) {
        assertFailsWith<IllegalArgumentException> {
            FallbackDisplayLaunchRuleData(intArrayOf(invalidFallbackId))
        }
    }

    @Test
    fun testGetFallbacks_returnsInitializedValues() {
        val fallbacks = intArrayOf(
            FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA,
            FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA,
        )
        val data = FallbackDisplayLaunchRuleData(fallbacks)

        assertThat(data.fallbacks).isEqualTo(fallbacks)
        assertThat(data.shouldResolveAsFinal()).isFalse()
    }

    @Test
    fun testShouldResolveAsFinal_returnsInitializedValue() {
        val fallbacks = intArrayOf(
            FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA,
            FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA,
        )
        val data = FallbackDisplayLaunchRuleData(fallbacks, true /* resolveAsFinal */)

        assertThat(data.shouldResolveAsFinal()).isTrue()
    }

    @Test
    fun testToString_containsFallbacks() {
        val fallbacks = (MIN_FALLBACK..MAX_FALLBACK).toList().toIntArray()
        val fallbacksString = fallbacks.joinToString(", ") { fallbackToString(it) }
        val data = FallbackDisplayLaunchRuleData(fallbacks, true /* resolveAsFinal */)

        val str = data.toString()

        assertThat(str).contains("resolveAsFinal = true")
        assertThat(str).contains("fallbacks = [$fallbacksString]")
    }

    @Test
    fun testDescribeContents_returnsZero() {
        val data = FallbackDisplayLaunchRuleData(intArrayOf())

        assertThat(data.describeContents()).isEqualTo(0)
    }

    @Test
    fun testHashCode_isEqualForEqualObjects() {
        val fallbacks = intArrayOf(FALLBACK_REAL_CALLING_PROCESS_TDA)
        val data1 = FallbackDisplayLaunchRuleData(fallbacks)
        val data2 = FallbackDisplayLaunchRuleData(fallbacks)

        assertThat(data1.hashCode()).isEqualTo(data2.hashCode())
    }

    @Test
    fun testWriteToParcel_recreatesEqualObject() {
        val fallbacks = intArrayOf(
            FALLBACK_TARGET_ACTIVITY_LAUNCHED_FROM_PROCESS_TDA,
            FALLBACK_TOP_FOCUSED_OR_ROOT_DEFAULT_TDA,
        )
        val original = FallbackDisplayLaunchRuleData(fallbacks, true /* resolveAsFinal */)

        val copy = original.recreateFromParcel(FallbackDisplayLaunchRuleData.CREATOR)

        assertThat(copy).isEqualTo(original)
    }

    @Test
    fun testCreatorNewArray_returnsArrayOfGivenSize() {
        val array = FallbackDisplayLaunchRuleData.CREATOR.newArray(3)

        assertThat(array).hasLength(3)
    }
}
