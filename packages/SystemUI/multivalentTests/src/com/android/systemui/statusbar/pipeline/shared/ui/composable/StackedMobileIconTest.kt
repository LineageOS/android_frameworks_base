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

package com.android.systemui.statusbar.pipeline.shared.ui.composable

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.util.TypedValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.SignalIcon.MobileIconGroup
import com.android.settingslib.mobile.MobileMappings
import com.android.systemui.SysuiTestCase
import com.android.systemui.kairos.runKairosTest
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.res.R
import com.android.systemui.statusbar.connectivity.ui.mobileContextProvider
import com.android.systemui.statusbar.pipeline.mobile.StatusBarMobileIconKairos
import com.android.systemui.statusbar.pipeline.mobile.data.model.ResolvedNetworkType
import com.android.systemui.statusbar.pipeline.mobile.data.model.SubscriptionModel
import com.android.systemui.statusbar.pipeline.mobile.data.repository.fake
import com.android.systemui.statusbar.pipeline.mobile.data.repository.fakeMobileConnectionsRepositoryKairos
import com.android.systemui.statusbar.pipeline.mobile.data.repository.mobileConnectionsRepositoryKairos
import com.android.systemui.statusbar.pipeline.mobile.domain.interactor.fakeMobileIconsInteractor
import com.android.systemui.statusbar.pipeline.mobile.domain.model.NetworkTypeIconModel.DefaultIcon
import com.android.systemui.statusbar.pipeline.mobile.domain.model.SignalIconModel
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.StackedMobileIconViewModel
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.StackedMobileIconViewModelImpl
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.stackedMobileIconViewModelFactoryImpl
import com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.stackedMobileIconViewModelKairos
import com.android.systemui.statusbar.pipeline.shared.connectivityConstants
import com.android.systemui.testKosmos
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class StackedMobileIconTest : SysuiTestCase() {

    @get:Rule val composeTestRule = createComposeRule()

    private val kosmos =
        testKosmos().useUnconfinedTestDispatcher().apply {
            connectivityConstants.shouldShowActivityConfig = true
            mobileConnectionsRepositoryKairos = fakeMobileConnectionsRepositoryKairos
        }

    private val Kosmos.viewModel: StackedMobileIconViewModelImpl by Fixture {
        stackedMobileIconViewModelFactoryImpl.create()
    }

    @Test
    @DisableFlags(StatusBarMobileIconKairos.FLAG_NAME)
    fun stackedMobileIcon_mobileContextSwaps_reloadsRealResources() =
        kosmos.runTest {
            viewModel.activateIn(testScope)

            runMobileContextSwapsTest(
                viewModel = viewModel,
                setupPreconditions = {
                    fakeMobileIconsInteractor.isStackable.value = true
                    fakeMobileIconsInteractor.filteredSubscriptions.value = listOf(SUB_1, SUB_2)

                    val intr1 =
                        fakeMobileIconsInteractor.getMobileConnectionInteractorForSubId(
                            SUB_1.subscriptionId
                        )
                    val intr2 =
                        fakeMobileIconsInteractor.getMobileConnectionInteractorForSubId(
                            SUB_2.subscriptionId
                        )

                    intr1.signalLevelIcon.value =
                        SignalIconModel.CellularTypeIconModel.Cellular(1, 5, false, false)
                    intr2.signalLevelIcon.value =
                        SignalIconModel.CellularTypeIconModel.Cellular(2, 5, false, false)

                    intr1.alwaysShowDataRatIcon.value = true
                    intr2.alwaysShowDataRatIcon.value = true
                },
                configureCustomGroup = { customGroup ->
                    val intr1 =
                        fakeMobileIconsInteractor.getMobileConnectionInteractorForSubId(
                            SUB_1.subscriptionId
                        )
                    val intr2 =
                        fakeMobileIconsInteractor.getMobileConnectionInteractorForSubId(
                            SUB_2.subscriptionId
                        )
                    intr1.networkTypeIconGroup.value = DefaultIcon(customGroup)
                    intr2.networkTypeIconGroup.value = DefaultIcon(customGroup)
                },
                swapActiveSim = { subId ->
                    fakeMobileIconsInteractor.activeMobileDataSubscriptionId.value = subId
                },
            )
        }

    @Test
    @EnableFlags(StatusBarMobileIconKairos.FLAG_NAME)
    fun stackedMobileIcon_mobileContextSwaps_reloadsRealResources_kairos() =
        kosmos.runKairosTest {
            val kairosVm = kosmos.stackedMobileIconViewModelKairos
            kairosVm.activateIn(testScope)

            runMobileContextSwapsTest(
                viewModel = kairosVm,
                setupPreconditions = {
                    mobileConnectionsRepositoryKairos.fake.subscriptions.setValue(
                        listOf(SUB_1, SUB_2)
                    )

                    val conn1 =
                        mobileConnectionsRepositoryKairos.fake.mobileConnectionsBySubId
                            .sample()[SUB_1.subscriptionId]!!
                    val conn2 =
                        mobileConnectionsRepositoryKairos.fake.mobileConnectionsBySubId
                            .sample()[SUB_2.subscriptionId]!!

                    conn1.primaryLevel.setValue(1)
                    conn2.primaryLevel.setValue(2)

                    mobileConnectionsRepositoryKairos.fake.defaultDataSubRatConfig.setValue(
                        MobileMappings.Config().apply { alwaysShowDataRatIcon = true }
                    )
                },
                configureCustomGroup = { customGroup ->
                    val conn1 =
                        mobileConnectionsRepositoryKairos.fake.mobileConnectionsBySubId
                            .sample()[SUB_1.subscriptionId]!!
                    val conn2 =
                        mobileConnectionsRepositoryKairos.fake.mobileConnectionsBySubId
                            .sample()[SUB_2.subscriptionId]!!

                    val defaultNetworkType = ResolvedNetworkType.DefaultNetworkType("CUSTOM")
                    conn1.resolvedNetworkType.setValue(defaultNetworkType)
                    conn2.resolvedNetworkType.setValue(defaultNetworkType)

                    mobileConnectionsRepositoryKairos.fake.defaultMobileIconMapping.setValue(
                        mapOf("CUSTOM" to customGroup)
                    )
                },
                swapActiveSim = { subId ->
                    mobileConnectionsRepositoryKairos.fake.setActiveMobileDataSubscriptionId(subId)
                },
            )
        }

    /** Common test helper executing the dual sim context/resource swap verification. */
    private suspend fun runMobileContextSwapsTest(
        viewModel: StackedMobileIconViewModel,
        setupPreconditions: suspend () -> Unit,
        configureCustomGroup: suspend (MobileIconGroup) -> Unit,
        swapActiveSim: suspend (Int) -> Unit,
    ) =
        kosmos.run {
            val (resources1, context1) = createMockResourceAndContext()
            val (resources2, context2) = createMockResourceAndContext()

            // Mock the MobileContextProvider to return our custom contexts
            whenever(mobileContextProvider.getMobileContextForSub(eq(SUB_1.subscriptionId), any()))
                .thenReturn(context1)
            whenever(mobileContextProvider.getMobileContextForSub(eq(SUB_2.subscriptionId), any()))
                .thenReturn(context2)

            setupPreconditions()

            // Configure a custom MobileIconGroup using our string/drawable resources
            val customGroup = MobileIconGroup("CUSTOM_RAT", 0, RES_ID)
            configureCustomGroup(customGroup)

            // Set active SIM 1
            swapActiveSim(SUB_1.subscriptionId)

            composeTestRule.setContent { StackedMobileIcon(viewModel) }
            composeTestRule.waitForIdle()

            // Verify context1 was used to load drawable
            verify(resources1).getDrawable(eq(RES_ID), anyOrNull())
            verify(resources2, never()).getDrawable(eq(RES_ID), anyOrNull())

            // Set active SIM 2
            swapActiveSim(SUB_2.subscriptionId)
            composeTestRule.waitForIdle()

            // Verify context2 was used to load drawable
            verify(resources2).getDrawable(eq(RES_ID), anyOrNull())
        }

    private fun createMockResourceAndContext(): Pair<Resources, Context> {
        val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val drawable = BitmapDrawable(context.resources, bitmap)

        val mockResources = mock(Resources::class.java)
        whenever(mockResources.getDrawable(eq(RES_ID), anyOrNull())).thenReturn(drawable)

        val mockContext = mock(Context::class.java)
        whenever(mockContext.resources).thenReturn(mockResources)

        doAnswer {
                (it.arguments[1] as TypedValue).string = RES_PATH
                null
            }
            .whenever(mockResources)
            .getValue(eq(RES_ID), anyOrNull(), anyOrNull())

        return mockResources to mockContext
    }

    companion object {
        private val RES_ID = R.drawable.ic_android
        private const val RES_PATH = "res/drawable/ic_5g_plus_mobiledata.png"

        private val SUB_1 =
            SubscriptionModel(
                subscriptionId = 1,
                isOpportunistic = false,
                carrierName = "Carrier 1",
                profileClass = android.telephony.SubscriptionManager.PROFILE_CLASS_UNSET,
            )
        private val SUB_2 =
            SubscriptionModel(
                subscriptionId = 2,
                isOpportunistic = false,
                carrierName = "Carrier 2",
                profileClass = android.telephony.SubscriptionManager.PROFILE_CLASS_UNSET,
            )
    }
}
