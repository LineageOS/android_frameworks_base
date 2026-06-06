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
import com.android.server.display.feature.flags.Flags
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations

@RunWith(JUnit4::class)
class RefreshRateDataTest {
  @get:Rule val setFlagRule = SetFlagsRule()

  @Mock private lateinit var mResources: Resources

  @Before
  fun setUp() {
    MockitoAnnotations.openMocks(this)
  }

  @Test
  @EnableFlags(Flags.FLAG_ENABLE_GLOBAL_DEFAULT_WORK_DURATIONS)
  fun loadRefreshRateData_globalDefaultsEnabled_noPerDisplayConfig_usesGlobalDefaults() {
    `when`(mResources.getInteger(com.android.internal.R.integer.config_globalDefaultLateWorkDuration))
        .thenReturn(10000000)
    `when`(mResources.getInteger(com.android.internal.R.integer.config_globalDefaultEarlyWorkDuration))
        .thenReturn(20000000)
    `when`(mResources.getInteger(com.android.internal.R.integer.config_globalDefaultAppWorkDuration))
        .thenReturn(30000000)

    val refreshRateData = RefreshRateData.loadRefreshRateData(null, mResources)

    assertThat(refreshRateData.defaultWorkDurations).isNotNull()
    assertThat(refreshRateData.defaultWorkDurations.minSfDurationNanos).isEqualTo(10000000)
    assertThat(refreshRateData.defaultWorkDurations.maxSfDurationNanos).isEqualTo(20000000)
    assertThat(refreshRateData.defaultWorkDurations.appDurationNanos).isEqualTo(30000000)
  }

  @Test
  @EnableFlags(Flags.FLAG_ENABLE_GLOBAL_DEFAULT_WORK_DURATIONS)
  fun loadRefreshRateData_globalDefaultsEnabled_perDisplayConfigPresent_usesPerDisplayConfig() {
    val config = createDisplayConfiguration {
      refreshRateConfigs { defaultWorkDurations("100000000", "200000000", "300000000") }
    }

    `when`(mResources.getInteger(com.android.internal.R.integer.config_globalDefaultLateWorkDuration))
        .thenReturn(10000001)
    `when`(mResources.getInteger(com.android.internal.R.integer.config_globalDefaultEarlyWorkDuration))
        .thenReturn(20000001)
    `when`(mResources.getInteger(com.android.internal.R.integer.config_globalDefaultAppWorkDuration))
        .thenReturn(30000001)
    val refreshRateData = RefreshRateData.loadRefreshRateData(config, mResources)

    assertThat(refreshRateData.defaultWorkDurations).isNotNull()
    assertThat(refreshRateData.defaultWorkDurations.minSfDurationNanos).isEqualTo(100000000)
    assertThat(refreshRateData.defaultWorkDurations.maxSfDurationNanos).isEqualTo(200000000)
    assertThat(refreshRateData.defaultWorkDurations.appDurationNanos).isEqualTo(300000000)
  }

  @Test
  @EnableFlags(Flags.FLAG_ENABLE_GLOBAL_DEFAULT_WORK_DURATIONS)
  fun loadRefreshRateData_globalDefaultsEnabled_noPerDisplayConfig_partialGlobalDefaults_doesNotUseGlobalDefaults() {
    `when`(mResources.getInteger(com.android.internal.R.integer.config_globalDefaultLateWorkDuration))
        .thenReturn(10)
    `when`(mResources.getInteger(com.android.internal.R.integer.config_globalDefaultEarlyWorkDuration))
        .thenReturn(-1) // Missing
    `when`(mResources.getInteger(com.android.internal.R.integer.config_globalDefaultAppWorkDuration))
        .thenReturn(30)

    val refreshRateData = RefreshRateData.loadRefreshRateData(null, mResources)

    assertThat(refreshRateData.defaultWorkDurations).isNull()
  }
}
