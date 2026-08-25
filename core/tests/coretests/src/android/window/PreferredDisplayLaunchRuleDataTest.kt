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
import android.window.PreferredDisplayLaunchRuleData.MAX_RESOLVER
import android.window.PreferredDisplayLaunchRuleData.MIN_RESOLVER
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK
import android.window.PreferredDisplayLaunchRuleData.RESOLVER_TARGET_TASK_TDA
import android.window.PreferredDisplayLaunchRuleData.resolverToString
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.KotlinTestParameters.testValues
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests for [PreferredDisplayLaunchRuleData].
 *
 * Build/Install/Run:
 *  atest FrameworksCoreTestsRavenwood:PreferredDisplayLaunchRuleDataTest
 *  atest FrameworksCoreTests:PreferredDisplayLaunchRuleDataTest
 */
@SmallTest
@Presubmit
@RunWith(TestParameterInjector::class)
class PreferredDisplayLaunchRuleDataTest {

    @Test
    fun testConstructor_invalidResolverId_throwsIllegalArgumentException(
        @TestParameter invalidResolverId: Int = testValues(-1, MAX_RESOLVER + 1)
    ) {
        assertFailsWith<IllegalArgumentException> {
            PreferredDisplayLaunchRuleData(intArrayOf(invalidResolverId))
        }
    }

    @Test
    fun testGetResolvers_returnsInitializedValues() {
        val resolvers = intArrayOf(RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN, RESOLVER_TARGET_TASK_TDA)
        val data = PreferredDisplayLaunchRuleData(resolvers)

        assertThat(data.resolvers).isEqualTo(resolvers)
        assertThat(data.shouldResolveAsFinal()).isFalse()
    }

    @Test
    fun testShouldResolveAsFinal_returnsInitializedValue() {
        val resolvers = intArrayOf(RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN, RESOLVER_TARGET_TASK_TDA)
        val data = PreferredDisplayLaunchRuleData(resolvers, true /* resolveAsFinal */)

        assertThat(data.shouldResolveAsFinal()).isTrue()
    }

    @Test
    fun testToString_containsResolvers() {
        val resolvers = (MIN_RESOLVER..MAX_RESOLVER).toList().toIntArray()
        val resolversString = resolvers.joinToString(", ") { resolverToString(it) }
        val data = PreferredDisplayLaunchRuleData(resolvers, true /* resolveAsFinal */)

        val str = data.toString()

        assertThat(str).contains("resolveAsFinal = true")
        assertThat(str).contains("resolvers = [$resolversString]")
    }

    @Test
    fun testDescribeContents_returnsZero() {
        val data = PreferredDisplayLaunchRuleData(intArrayOf())

        assertThat(data.describeContents()).isEqualTo(0)
    }

    @Test
    fun testHashCode_isEqualForEqualObjects() {
        val resolvers = intArrayOf(RESOLVER_SOURCE_ACTIVITY_TDA_EXCEPT_VISIBLE_TASK)
        val data1 = PreferredDisplayLaunchRuleData(resolvers)
        val data2 = PreferredDisplayLaunchRuleData(resolvers)

        assertThat(data1.hashCode()).isEqualTo(data2.hashCode())
    }

    @Test
    fun testWriteToParcel_recreatesEqualObject() {
        val resolvers = intArrayOf(RESOLVER_ACTIVITY_OPTIONS_TDA_TOKEN, RESOLVER_TARGET_TASK_TDA)
        val original = PreferredDisplayLaunchRuleData(resolvers, true /* resolveAsFinal */)

        val copy = original.recreateFromParcel(PreferredDisplayLaunchRuleData.CREATOR)

        assertThat(copy).isEqualTo(original)
    }

    @Test
    fun testCreatorNewArray_returnsArrayOfGivenSize() {
        val array = PreferredDisplayLaunchRuleData.CREATOR.newArray(3)

        assertThat(array).hasLength(3)
    }
}
