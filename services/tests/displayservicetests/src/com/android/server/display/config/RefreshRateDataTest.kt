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

package com.android.server.display.config

import android.content.res.Resources
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.TestableContext
import android.testing.TestableResources
import androidx.test.platform.app.InstrumentationRegistry
import com.android.server.display.feature.flags.Flags
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class RefreshRateDataTest {
  @get:Rule val setFlagRule = SetFlagsRule()

  @get:Rule
  val mContext: TestableContext = TestableContext(
      InstrumentationRegistry.getInstrumentation().context
  )

  private val mTestableResources: TestableResources
      get() = mContext.getOrCreateTestableResources()

  private val mResources: Resources
      get() = mTestableResources.resources

  @Test
  @EnableFlags(Flags.FLAG_ENABLE_GLOBAL_DEFAULT_WORK_DURATIONS)
  fun load_globalDefaultsEnabled_noPerDisplayConfig_usesGlobalDefaults() {
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultLateWorkDuration, 10000000)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultEarlyWorkDuration, 20000000)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultAppWorkDuration, 30000000)

    val refreshRateData = RefreshRateData.load(null, mResources)

    assertThat(refreshRateData.defaults.workDurations).isNotNull()
    assertThat(refreshRateData.defaults.workDurations.minSfDurationNanos).isEqualTo(10000000)
    assertThat(refreshRateData.defaults.workDurations.maxSfDurationNanos).isEqualTo(20000000)
    assertThat(refreshRateData.defaults.workDurations.appDurationNanos).isEqualTo(30000000)
  }

  @Test
  @EnableFlags(Flags.FLAG_ENABLE_GLOBAL_DEFAULT_WORK_DURATIONS)
  fun load_globalDefaultsEnabled_perDisplayConfigPresent_usesPerDisplayConfig() {
    val config = createDisplayConfiguration {
      refreshRateConfigs { defaultWorkDurations("100000000", "200000000", "300000000") }
    }

    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultLateWorkDuration, 10000001)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultEarlyWorkDuration, 20000001)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultAppWorkDuration, 30000001)
    val refreshRateData = RefreshRateData.load(config, mResources)

    assertThat(refreshRateData.defaults.workDurations).isNotNull()
    assertThat(refreshRateData.defaults.workDurations.minSfDurationNanos).isEqualTo(100000000)
    assertThat(refreshRateData.defaults.workDurations.maxSfDurationNanos).isEqualTo(200000000)
    assertThat(refreshRateData.defaults.workDurations.appDurationNanos).isEqualTo(300000000)
  }

  @Test
  @EnableFlags(Flags.FLAG_ENABLE_GLOBAL_DEFAULT_WORK_DURATIONS)
  fun load_globalDefaultsEnabled_noPerDisplayConfig_partialGlobalDefaults_doesNotUseGlobalDefaults() {
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultLateWorkDuration, 10)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultEarlyWorkDuration, -1) // Missing
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultAppWorkDuration, 30)

    val refreshRateData = RefreshRateData.load(null, mResources)

    assertThat(refreshRateData.defaults.workDurations).isNull()
  }
}
