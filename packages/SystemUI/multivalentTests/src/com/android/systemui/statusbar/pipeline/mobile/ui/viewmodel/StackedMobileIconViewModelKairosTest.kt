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

package com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.telephony.SubscriptionManager.PROFILE_CLASS_UNSET
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.Flags
import com.android.systemui.flags.fake
import com.android.systemui.flags.featureFlagsClassic
import com.android.systemui.kairos.KairosTestScope
import com.android.systemui.kairos.runKairosTest
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.statusbar.core.NewStatusBarIcons
import com.android.systemui.statusbar.pipeline.mobile.NewSatelliteIcon
import com.android.systemui.statusbar.pipeline.mobile.data.model.SubscriptionModel
import com.android.systemui.statusbar.pipeline.mobile.data.repository.fake
import com.android.systemui.statusbar.pipeline.mobile.data.repository.fakeMobileConnectionsRepositoryKairos
import com.android.systemui.statusbar.pipeline.mobile.data.repository.mobileConnectionsRepositoryKairos
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class StackedMobileIconViewModelKairosTest : SysuiTestCase() {
    private val kosmos by lazy {
        testKosmos().useUnconfinedTestDispatcher().apply {
            mobileConnectionsRepositoryKairos = fakeMobileConnectionsRepositoryKairos
            featureFlagsClassic.fake.apply {
                setDefault(Flags.FILTER_PROVISIONING_NETWORK_SUBSCRIPTIONS)
            }
        }
    }

    private val Kosmos.underTest: StackedMobileIconViewModelKairos by
        Kosmos.Fixture { stackedMobileIconViewModelKairos.apply { activateIn(testScope) } }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME)
    fun dualSim_filtersOutNonDualConnections() =
        kosmos.runKairosTest {
            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf())
            assertThat(underTest.dualSim).isNull()

            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1))
            assertThat(underTest.dualSim).isNull()

            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(
                listOf(SUB_1, SUB_2, SUB_3)
            )
            assertThat(underTest.dualSim).isNull()

            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1, SUB_2))
            assertThat(underTest.dualSim).isNotNull()
        }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME, NewSatelliteIcon.FLAG_NAME)
    fun dualSim_includesNewSatelliteIcons() =
        kosmos.runKairosTest {
            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1))
            assertThat(underTest.dualSim).isNull()

            mobileConnectionsRepositoryKairos.fake.mobileConnectionsBySubId
                .sample()[SUB_1.subscriptionId]!!
                .apply {
                    isNonTerrestrial.setValue(true)
                    satelliteLevel.setValue(0)
                }

            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1, SUB_2))
            assertThat(underTest.dualSim).isNotNull()
        }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME)
    @DisableFlags(NewSatelliteIcon.FLAG_NAME)
    fun dualSim_filtersOutOldSatelliteIcons() =
        kosmos.runKairosTest {
            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1))
            assertThat(underTest.dualSim).isNull()

            mobileConnectionsRepositoryKairos.fake.mobileConnectionsBySubId
                .sample()[SUB_1.subscriptionId]!!
                .apply {
                    isNonTerrestrial.setValue(true)
                    satelliteLevel.setValue(0)
                }

            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1, SUB_2))
            assertThat(underTest.dualSim).isNull()
        }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME)
    fun dualSim_tracksActiveSubId() =
        kosmos.runKairosTest {
            // Active sub id is null, order is unchanged
            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1, SUB_2))
            setIconLevel(SUB_1.subscriptionId, 1)
            setIconLevel(SUB_2.subscriptionId, 2)

            assertThat(underTest.dualSim!!.primary.level).isEqualTo(1)
            assertThat(underTest.dualSim!!.secondary.level).isEqualTo(2)

            // Active sub is 2, order is swapped
            mobileConnectionsRepositoryKairos.fake.setActiveMobileDataSubscriptionId(
                SUB_2.subscriptionId
            )

            assertThat(underTest.dualSim!!.primary.level).isEqualTo(2)
            assertThat(underTest.dualSim!!.secondary.level).isEqualTo(1)
        }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME)
    fun contentDescription_requiresBothIcons() =
        kosmos.runKairosTest {
            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf())
            assertThat(underTest.contentDescription).isNull()

            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1))
            assertThat(underTest.contentDescription).isNull()

            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(
                listOf(SUB_1, SUB_2, SUB_3)
            )
            assertThat(underTest.contentDescription).isNull()

            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1, SUB_2))
            assertThat(underTest.contentDescription).isNotNull()
        }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME)
    fun contentDescription_tracksBars() =
        kosmos.runKairosTest {
            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1, SUB_2))
            setIconLevel(SUB_1.subscriptionId, 1)
            setIconLevel(SUB_2.subscriptionId, 2)

            assertThat(underTest.contentDescription!!)
                .isEqualTo("default name, one bar. default name, two bars.")

            // Change signal bars
            setIconLevel(SUB_1.subscriptionId, 3)
            setIconLevel(SUB_2.subscriptionId, 1)

            assertThat(underTest.contentDescription!!)
                .isEqualTo("default name, three bars. default name, one bar.")
        }

    @Test
    @EnableFlags(NewStatusBarIcons.FLAG_NAME)
    fun contentDescription_hasActiveIconFirst() =
        kosmos.runKairosTest {
            // Active sub id is null, order is unchanged
            mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(listOf(SUB_1, SUB_2))
            setIconLevel(SUB_1.subscriptionId, 1)
            setIconLevel(SUB_2.subscriptionId, 2)

            assertThat(underTest.contentDescription!!)
                .isEqualTo("default name, one bar. default name, two bars.")

            // Active sub is 2, order is swapped
            mobileConnectionsRepositoryKairos.fake.setActiveMobileDataSubscriptionId(
                SUB_2.subscriptionId
            )

            assertThat(underTest.contentDescription!!)
                .isEqualTo("default name, two bars. default name, one bar.")
        }

    private suspend fun KairosTestScope.setIconLevel(subId: Int, level: Int) {
        mobileConnectionsRepositoryKairos.fake.mobileConnectionsBySubId.sample()[subId]!!.apply {
            isNonTerrestrial.setValue(false)
            isInService.setValue(true)
            inflateSignalStrength.setValue(false)
            isGsm.setValue(true)
            primaryLevel.setValue(level)
        }
    }

    companion object {
        private val SUB_1 =
            SubscriptionModel(
                subscriptionId = 1,
                isOpportunistic = false,
                carrierName = "Carrier 1",
                profileClass = PROFILE_CLASS_UNSET,
            )
        private val SUB_2 =
            SubscriptionModel(
                subscriptionId = 2,
                isOpportunistic = false,
                carrierName = "Carrier 2",
                profileClass = PROFILE_CLASS_UNSET,
            )
        private val SUB_3 =
            SubscriptionModel(
                subscriptionId = 3,
                isOpportunistic = false,
                carrierName = "Carrier 3",
                profileClass = PROFILE_CLASS_UNSET,
            )
    }
}
