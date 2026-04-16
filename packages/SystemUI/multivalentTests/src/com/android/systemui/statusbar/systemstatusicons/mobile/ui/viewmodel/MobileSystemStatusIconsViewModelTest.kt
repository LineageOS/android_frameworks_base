/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.statusbar.systemstatusicons.mobile.ui.viewmodel

import android.content.testableContext
import android.platform.test.flag.junit.FlagsParameterization
import android.platform.test.flag.junit.SetFlagsRule
import android.telephony.SubscriptionManager.PROFILE_CLASS_UNSET
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.Flags
import com.android.systemui.flags.fake
import com.android.systemui.flags.featureFlagsClassic
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.statusbar.pipeline.mobile.StatusBarMobileIconKairos
import com.android.systemui.statusbar.pipeline.mobile.data.model.SubscriptionModel
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.FakeMobileIconInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.FakeMobileIconsInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.fakeMobileIconsInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.mobileIconsInteractorKairos
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.mobileIconsInteractorKairosWrapper
import com.android.systemui.statusbar.systemstatusicons.flags.EnableSystemStatusIconsInCompose
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@EnableSystemStatusIconsInCompose
@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class MobileSystemStatusIconsViewModelTest(flags: FlagsParameterization) : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule(flags)

    private val kosmos =
        testKosmos().useUnconfinedTestDispatcher().apply {
            featureFlagsClassic.fake.setDefault(Flags.FILTER_PROVISIONING_NETWORK_SUBSCRIPTIONS)

            if (StatusBarMobileIconKairos.isEnabled) {
                mobileIconsInteractorKairos = mobileIconsInteractorKairosWrapper
            }
        }

    private val Kosmos.underTest: MobileSystemStatusIconsViewModel by
        Kosmos.Fixture {
            mobileSystemStatusIconsViewModelFactory.create(testableContext).apply {
                activateIn(testScope)
            }
        }

    @Test fun visible_default_isFalse() = kosmos.runTest { assertThat(underTest.visible).isFalse() }

    @Test
    fun visible_whenSubsListIsPopulated_isTrue() =
        kosmos.runTest {
            fakeMobileIconsInteractor.setIcons()
            assertThat(underTest.visible).isFalse()

            fakeMobileIconsInteractor.setIcons(SUB_1)
            assertThat(underTest.visible).isTrue()
        }

    @Test
    fun visible_whenSubsListIsCleared_isFalse() =
        kosmos.runTest {
            fakeMobileIconsInteractor.setIcons(SUB_1)
            assertThat(underTest.visible).isTrue()

            fakeMobileIconsInteractor.setIcons()
            assertThat(underTest.visible).isFalse()
        }

    @Test
    fun visible_subscriptionChanges_flipsCorrectly() =
        kosmos.runTest {
            assertThat(underTest.visible).isFalse()

            fakeMobileIconsInteractor.setIcons(SUB_1, SUB_2)
            assertThat(underTest.visible).isTrue()

            fakeMobileIconsInteractor.setIcons(SUB_1, SUB_2, SUB_3)
            assertThat(underTest.visible).isTrue()

            fakeMobileIconsInteractor.setIcons(SUB_1)
            assertThat(underTest.visible).isTrue()

            fakeMobileIconsInteractor.setIcons()
            assertThat(underTest.visible).isFalse()
        }

    private fun FakeMobileIconsInteractor.setIcons(
        vararg filteredSubscriptions: SubscriptionModel
    ) {
        this.filteredSubscriptions.value = filteredSubscriptions.toList()
        icons.value =
            List(filteredSubscriptions.size) { FakeMobileIconInteractor(tableLogBuffer = mock()) }
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun getParams(): List<FlagsParameterization> {
            return FlagsParameterization.allCombinationsOf(StatusBarMobileIconKairos.FLAG_NAME)
        }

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
