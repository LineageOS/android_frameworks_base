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
import android.hardware.display.DisplayManagerInternal.REFRESH_RATE_LIMIT_HIGH_BRIGHTNESS_MODE
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.TestableContext
import android.testing.TestableResources
import android.view.SurfaceControl.RefreshRateRange
import androidx.test.platform.app.InstrumentationRegistry
import com.android.internal.display.BrightnessSynchronizer
import com.android.server.display.feature.flags.Flags
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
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

  // Defaults Tests
  @Test
  fun load_defaultsFromDisplayXml_populatesRates() {
    val config = createDisplayConfiguration {
      refreshRateConfigs {
        element("defaultRefreshRate", "120")
        element("defaultPeakRefreshRate", "90")
        element("defaultRefreshRateInHbmHdr", "80")
        element("defaultRefreshRateInHbmSunlight", "75")
      }
    }

    val refreshRateData = RefreshRateData.load(
      config, mResources, { -1f }, false, null)

    assertThat(refreshRateData.defaultData.refreshRate).isEqualTo(120)
    assertThat(refreshRateData.defaultData.peakRefreshRate).isEqualTo(90)
    assertThat(refreshRateData.defaultData.refreshRateInHbmHdr).isEqualTo(80)
    assertThat(refreshRateData.defaultData.refreshRateInHbmSunlight).isEqualTo(75)
  }

  @Test
  fun load_defaultsFromGlobalXml_noDisplayXml_populatesFromGlobalXml() {
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_defaultRefreshRate, 90)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_defaultPeakRefreshRate, 120)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_defaultRefreshRateInHbmHdr, 85)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_defaultRefreshRateInHbmSunlight, 70)

    val refreshRateData = RefreshRateData.load(
      null, mResources, { -1f }, false, null)

    assertThat(refreshRateData.defaultData.refreshRate).isEqualTo(90)
    assertThat(refreshRateData.defaultData.peakRefreshRate).isEqualTo(120)
    assertThat(refreshRateData.defaultData.refreshRateInHbmHdr).isEqualTo(85)
    assertThat(refreshRateData.defaultData.refreshRateInHbmSunlight).isEqualTo(70)
  }

  @Test
  fun load_defaults_noDisplayXmlNoGlobalXml_usesHardcodedDefaults() {
    val refreshRateData = RefreshRateData.load(
      null, null, { -1f }, false, null)

    assertThat(refreshRateData.defaultData.refreshRate).isEqualTo(60)
    assertThat(refreshRateData.defaultData.peakRefreshRate).isEqualTo(0)
    assertThat(refreshRateData.defaultData.refreshRateInHbmHdr).isEqualTo(0)
    assertThat(refreshRateData.defaultData.refreshRateInHbmSunlight).isEqualTo(0)
  }

  // WorkDurations Tests
  @Test
  @EnableFlags(Flags.FLAG_ENABLE_GLOBAL_DEFAULT_WORK_DURATIONS)
  fun load_globalDefaultsEnabled_noPerDisplayConfig_usesGlobalDefaults() {
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultLateWorkDuration, 10000000)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultEarlyWorkDuration, 20000000)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_globalDefaultAppWorkDuration, 30000000)

    val refreshRateData = RefreshRateData.load(
      null, mResources, { -1f }, true, null)

    assertThat(refreshRateData.defaultData.workDurations).isNotNull()
    assertThat(refreshRateData.defaultData.workDurations.minSfDurationNanos).isEqualTo(10000000)
    assertThat(refreshRateData.defaultData.workDurations.maxSfDurationNanos).isEqualTo(20000000)
    assertThat(refreshRateData.defaultData.workDurations.appDurationNanos).isEqualTo(30000000)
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
    val refreshRateData = RefreshRateData.load(
      config, mResources, { -1f }, true, null)

    assertThat(refreshRateData.defaultData.workDurations).isNotNull()
    assertThat(refreshRateData.defaultData.workDurations.minSfDurationNanos).isEqualTo(100000000)
    assertThat(refreshRateData.defaultData.workDurations.maxSfDurationNanos).isEqualTo(200000000)
    assertThat(refreshRateData.defaultData.workDurations.appDurationNanos).isEqualTo(300000000)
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

    val refreshRateData = RefreshRateData.load(
      null, mResources, { -1f }, true, null)

    assertThat(refreshRateData.defaultData.workDurations).isNull()
  }

  // LowPower Tests
  @Test
  fun load_lowPowerFromDisplayXml_populatesSupportedModesAndDurations() {
    val config = createDisplayConfiguration {
      refreshRateConfigs {
        element("lowPowerSupportedModes") {
          element("point") {
            element("first", "60")
            element("second", "60")
          }
          element("point") {
            element("first", "30")
            element("second", "30")
          }
        }
        lowPowerWorkDurations("10500000", "16600000", "16600000")
      }
    }

    val refreshRateData = RefreshRateData.load(
      config, mResources, { -1f }, false, null)

    assertThat(refreshRateData.lowPowerData.supportedModes).hasSize(2)
    assertThat(refreshRateData.lowPowerData.supportedModes[0].refreshRate).isEqualTo(60f)
    assertThat(refreshRateData.lowPowerData.supportedModes[0].vsyncRate).isEqualTo(60f)
    assertThat(refreshRateData.lowPowerData.supportedModes[1].refreshRate).isEqualTo(30f)
    assertThat(refreshRateData.lowPowerData.supportedModes[1].vsyncRate).isEqualTo(30f)
    assertThat(refreshRateData.lowPowerData.workDurations).isNotNull()
    assertThat(refreshRateData.lowPowerData.workDurations.minSfDurationNanos).isEqualTo(10500000)
    assertThat(refreshRateData.lowPowerData.workDurations.maxSfDurationNanos).isEqualTo(16600000)
    assertThat(refreshRateData.lowPowerData.workDurations.appDurationNanos).isEqualTo(16600000)
  }

  // BlockingZone Tests
  @Test
  fun load_blockingZonesFromDisplayXml_populatesLowerAndHigherZones() {
    val config = createDisplayConfiguration {
      refreshRateConfigs {
        element("lowerBlockingZoneConfigs") {
          element("defaultRefreshRate", "60")
          element("refreshRateThermalThrottlingId", "block_rr_thermal_low")
          element("blockingZoneThreshold") {
            element("displayBrightnessPoint") {
              element("lux", "0")
              element("nits", "2.0")
            }
            element("displayBrightnessPoint") {
              element("lux", "10")
              element("nits", "5.0")
            }
          }
          element("supportedModes") {
            element("point") {
              element("first", "30")
              element("second", "30")
            }
          }
        }
        element("higherBlockingZoneConfigs") {
          element("defaultRefreshRate", "120")
          element("refreshRateThermalThrottlingId", "block_rr_thermal_high")
          element("blockingZoneThreshold") {
            element("displayBrightnessPoint") {
              element("lux", "800")
              element("nits", "400.0")
            }
          }
        }
      }
    }

    val refreshRateData = RefreshRateData.load(
        config, mResources, { nits -> nits / 1000f }, false, null)

    // Lower zone
    assertThat(refreshRateData.lowerBlockingZoneData.defaultRefreshRate).isEqualTo(60)
    assertThat(refreshRateData.lowerBlockingZoneData.thermalMapId).isEqualTo("block_rr_thermal_low")
    assertArrayEquals(
        floatArrayOf(0.002f, 0.005f),
        refreshRateData.lowerBlockingZoneData.displayBrightnessThresholds,
        0.0001f
    )
    assertArrayEquals(
        floatArrayOf(0f, 10f),
        refreshRateData.lowerBlockingZoneData.ambientBrightnessThresholds,
        0.0001f
    )
    assertThat(refreshRateData.lowerBlockingZoneData.supportedModes).hasSize(1)
    assertThat(refreshRateData.lowerBlockingZoneData.supportedModes[0].refreshRate).isEqualTo(30f)

    // Higher zone
    assertThat(refreshRateData.higherBlockingZoneData.defaultRefreshRate).isEqualTo(120)
    assertThat(refreshRateData.higherBlockingZoneData.thermalMapId).isEqualTo("block_rr_thermal_high")
    assertArrayEquals(
        floatArrayOf(0.4f),
        refreshRateData.higherBlockingZoneData.displayBrightnessThresholds,
        0.0001f
    )
    assertArrayEquals(
        floatArrayOf(800f),
        refreshRateData.higherBlockingZoneData.ambientBrightnessThresholds,
        0.0001f
    )
    assertThat(refreshRateData.higherBlockingZoneData.supportedModes).isEmpty()
  }

  @Test
  fun load_blockingZones_negativeValues_preservesNegativeThresholds() {
    val config = createDisplayConfiguration {
      refreshRateConfigs {
        element("lowerBlockingZoneConfigs") {
          element("blockingZoneThreshold") {
            element("displayBrightnessPoint") {
              element("lux", "-10")
              element("nits", "20")
            }
          }
        }
        element("higherBlockingZoneConfigs") {
          element("blockingZoneThreshold") {
            element("displayBrightnessPoint") {
              element("lux", "50")
              element("nits", "-1")
            }
          }
        }
      }
    }

    val refreshRateData = RefreshRateData.load(
        config, mResources, { nits -> nits / 1000f }, false, null)

    assertArrayEquals(
        floatArrayOf(0.02f),
        refreshRateData.lowerBlockingZoneData.displayBrightnessThresholds,
        0.0001f
    )
    assertArrayEquals(
        floatArrayOf(-10f),
        refreshRateData.lowerBlockingZoneData.ambientBrightnessThresholds,
        0.0001f
    )

    assertArrayEquals(
        floatArrayOf(-1f),
        refreshRateData.higherBlockingZoneData.displayBrightnessThresholds,
        0.0001f
    )
    assertArrayEquals(
        floatArrayOf(50f),
        refreshRateData.higherBlockingZoneData.ambientBrightnessThresholds,
        0.0001f
    )
  }

  @Test
  fun load_blockingZonesFromGlobalXml_globalFallback_populatesNormalizedThresholds() {
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_defaultRefreshRateInZone, 45)
    mTestableResources.addOverride(
        com.android.internal.R.integer.config_fixedRefreshRateInHighZone, 90)
    mTestableResources.addOverride(
        com.android.internal.R.array.config_brightnessThresholdsOfPeakRefreshRate,
        intArrayOf(10, -1))
    mTestableResources.addOverride(
        com.android.internal.R.array.config_ambientThresholdsOfPeakRefreshRate,
        intArrayOf(20, 30))
    mTestableResources.addOverride(
        com.android.internal.R.array.config_highDisplayBrightnessThresholdsOfFixedRefreshRate,
        intArrayOf(200))
    mTestableResources.addOverride(
        com.android.internal.R.array.config_highAmbientBrightnessThresholdsOfFixedRefreshRate,
        intArrayOf(500))

    val refreshRateData = RefreshRateData.load(
      null, mResources, { -1f }, true, null)

    assertThat(refreshRateData.lowerBlockingZoneData.defaultRefreshRate).isEqualTo(45)
    assertArrayEquals(
        floatArrayOf(BrightnessSynchronizer.brightnessIntToFloat(10), -1f),
        refreshRateData.lowerBlockingZoneData.displayBrightnessThresholds,
        0.0001f
    )
    assertArrayEquals(
        floatArrayOf(20f, 30f),
        refreshRateData.lowerBlockingZoneData.ambientBrightnessThresholds,
        0.0001f
    )

    assertThat(refreshRateData.higherBlockingZoneData.defaultRefreshRate).isEqualTo(90)
    assertArrayEquals(
        floatArrayOf(BrightnessSynchronizer.brightnessIntToFloat(200)),
        refreshRateData.higherBlockingZoneData.displayBrightnessThresholds,
        0.0001f
    )
    assertArrayEquals(
        floatArrayOf(500f),
        refreshRateData.higherBlockingZoneData.ambientBrightnessThresholds,
        0.0001f
    )
  }

  @Test
  fun load_blockingZones_mismatchedThresholdArrays_throwsException() {
    mTestableResources.addOverride(
        com.android.internal.R.array.config_brightnessThresholdsOfPeakRefreshRate,
        intArrayOf(10, 20))
    mTestableResources.addOverride(
        com.android.internal.R.array.config_ambientThresholdsOfPeakRefreshRate,
        intArrayOf(20)) // Mismatched length

    assertThrows(RuntimeException::class.java) {
      RefreshRateData.load(
        null, mResources, { -1f }, true, null)
    }
  }

  // IdleScreenTimeouts Tests
  @Test
  fun load_idleScreenTimeoutsFromDisplayXml_populatesPoints() {
    val config = createDisplayConfiguration {
      element("idleScreenRefreshRateTimeout") {
        element("luxThresholds") {
          element("point") {
            element("lux", "0")
            element("timeout", "1000")
          }
          element("point") {
            element("lux", "50")
            element("timeout", "500")
          }
        }
      }
    }

    val refreshRateData = RefreshRateData.load(
      config, mResources, { -1f }, false, null)

    assertThat(refreshRateData.idleScreenTimeoutData.thresholds).hasSize(2)
    assertThat(refreshRateData.idleScreenTimeoutData.thresholds[0].lux.toInt()).isEqualTo(0)
    assertThat(refreshRateData.idleScreenTimeoutData.thresholds[0].timeout.toInt()).isEqualTo(1000)
    assertThat(refreshRateData.idleScreenTimeoutData.thresholds[1].lux.toInt()).isEqualTo(50)
    assertThat(refreshRateData.idleScreenTimeoutData.thresholds[1].timeout.toInt()).isEqualTo(500)
  }

  @Test
  fun load_idleScreenTimeouts_nonAscendingLux_throwsException() {
    val config = createDisplayConfiguration {
      element("idleScreenRefreshRateTimeout") {
        element("luxThresholds") {
          element("point") {
            element("lux", "50")
            element("timeout", "1000")
          }
          element("point") {
            element("lux", "20")
            element("timeout", "500")
          }
        }
      }
    }

    val exception = assertThrows(RuntimeException::class.java) {
      RefreshRateData.load(
        config, mResources, { -1f }, false, null)
    }
    assertThat(exception).hasMessageThat().contains("ascending order")
  }

  @Test
  fun load_idleScreenTimeouts_negativeTimeout_throwsException() {
    val config = createDisplayConfiguration {
      element("idleScreenRefreshRateTimeout") {
        element("luxThresholds") {
          element("point") {
            element("lux", "0")
            element("timeout", "-100")
          }
        }
      }
    }

    val exception = assertThrows(RuntimeException::class.java) {
      RefreshRateData.load(
        config, mResources, { -1f }, false, null)
    }
    assertThat(exception).hasMessageThat().contains("cannot be negative")
  }

  // AdaptiveRefreshRate Tests
  @Test
  fun load_arrFromDisplayXml_populatesEnabledAndVelocityMapping() {
    val config = createDisplayConfiguration {
      element("supportsVrr", "true")
      frameRateVelocityDataConfig(listOf(Pair("60", "100"), Pair("120", "200")))
    }

    val refreshRateData = RefreshRateData.load(
      config, mResources, { -1f }, false, null)

    assertThat(refreshRateData.arrData.enabled).isTrue()
    assertThat(refreshRateData.arrData.velocityMapping).hasSize(2)
    assertThat(refreshRateData.arrData.velocityMapping[0].framePerSecond).isEqualTo(60f)
    assertThat(refreshRateData.arrData.velocityMapping[0].dpPerSecond).isEqualTo(100f)
    assertThat(refreshRateData.arrData.velocityMapping[1].framePerSecond).isEqualTo(120f)
    assertThat(refreshRateData.arrData.velocityMapping[1].dpPerSecond).isEqualTo(200f)
  }

  // Profiles Tests
  @Test
  fun load_profilesFromDisplayXml_populatesMap() {
    val config = createDisplayConfiguration {
      refreshRateConfigs {
        element("refreshRateZoneProfiles") {
          element("refreshRateZoneProfile") {
            attribute("", "id", "zone1")
            element("refreshRateRange") {
              element("minimum", "60")
              element("maximum", "120")
            }
          }
          element("refreshRateZoneProfile") {
            attribute("", "id", "zone2")
            element("refreshRateRange") {
              element("minimum", "30")
              element("maximum", "60")
            }
          }
        }
      }
    }

    val refreshRateData = RefreshRateData.load(
      config, mResources, { -1f }, false, null)

    assertThat(refreshRateData.profilesData.map).hasSize(2)
    assertThat(refreshRateData.profilesData.map["zone1"]?.min).isEqualTo(60f)
    assertThat(refreshRateData.profilesData.map["zone1"]?.max).isEqualTo(120f)
    assertThat(refreshRateData.profilesData.map["zone2"]?.min).isEqualTo(30f)
    assertThat(refreshRateData.profilesData.map["zone2"]?.max).isEqualTo(60f)
  }

  @Test
  fun getRefreshRange_withNullOrEmptyId_returnsNull() {
    val config = createDisplayConfiguration {
      refreshRateConfigs {
        element("refreshRateZoneProfiles") {
          element("refreshRateZoneProfile") {
            attribute("", "id", "zone1")
            element("refreshRateRange") {
              element("minimum", "60")
              element("maximum", "120")
            }
          }
        }
      }
    }

    val refreshRateData = RefreshRateData.load(
      config, mResources, { -1f }, false, null)

    assertThat(refreshRateData.profilesData.getRefreshRange(null)).isNull()
    assertThat(refreshRateData.profilesData.getRefreshRange("")).isNull()
    assertThat(refreshRateData.profilesData.getRefreshRange("zone1")?.min).isEqualTo(60f)
  }

  // Limitations Tests
  @Test
  fun load_limitations_withHbmLimit_createsLimitationEntry() {
    val refreshRateLimit = RefreshRateRange(60f, 90f)
    val refreshRateData = RefreshRateData.load(
        null, mResources, { -1f }, false, refreshRateLimit)

    assertThat(refreshRateData.limitationsData.list).hasSize(1)
    assertThat(refreshRateData.limitationsData.list[0].type)
        .isEqualTo(REFRESH_RATE_LIMIT_HIGH_BRIGHTNESS_MODE)
    assertThat(refreshRateData.limitationsData.list[0].range).isEqualTo(refreshRateLimit)
  }

  @Test
  fun load_limitations_nullLimit_returnsEmptyList() {
    val refreshRateData = RefreshRateData.load(
      null, mResources, { -1f }, false, null)

    assertThat(refreshRateData.limitationsData.list).isEmpty()
  }
}
