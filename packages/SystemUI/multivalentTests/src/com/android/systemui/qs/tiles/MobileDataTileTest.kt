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

package com.android.systemui.qs.tiles

import android.app.admin.DevicePolicyManager
import android.app.admin.EnforcingAdmin
import android.app.admin.PolicyEnforcementInfo
import android.app.admin.policy.DeviceConnectivityManagement.MobileNetworks
import android.os.Handler
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import android.testing.TestableLooper.RunWithLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.MetricsLogger
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.Expandable
import com.android.systemui.classifier.FalsingManagerFake
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.logging.QSLogger
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.base.shared.logging.QSTileLogger
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfigProvider
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfigTestBuilder
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.base.shared.model.QSTileUIConfig
import com.android.systemui.qs.tiles.dialog.InternetDetailsViewModel
import com.android.systemui.qs.tiles.impl.cell.domain.interactor.MobileDataTileDataInteractor
import com.android.systemui.qs.tiles.impl.cell.domain.interactor.MobileDataTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.cell.domain.model.MobileDataTileModel
import com.android.systemui.qs.tiles.impl.cell.ui.mapper.MobileDataTileMapper
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import com.android.systemui.user.data.repository.fakeUserRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mock
import org.mockito.Mockito.mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
@OptIn(ExperimentalCoroutinesApi::class)
class MobileDataTileTest : SysuiTestCase() {
    private val kosmos = testKosmos()

    @Mock private lateinit var host: QSHost
    @Mock private lateinit var uiEventLogger: QsEventLogger
    @Mock private lateinit var metricsLogger: MetricsLogger
    @Mock private lateinit var statusBarStateController: StatusBarStateController
    @Mock private lateinit var activityStarter: ActivityStarter
    @Mock private lateinit var qsLogger: QSLogger
    @Mock private lateinit var qsTileConfigProvider: QSTileConfigProvider

    // Mocks for the new-arch components
    @Mock private lateinit var dataInteractor: MobileDataTileDataInteractor
    @Mock private lateinit var tileMapper: MobileDataTileMapper
    @Mock private lateinit var userActionInteractor: MobileDataTileUserActionInteractor
    @Mock private lateinit var internetDetailsViewModelFactory: InternetDetailsViewModel.Factory
    @Mock private lateinit var qsTileLogger: QSTileLogger

    private val userRepository = kosmos.fakeUserRepository
    private lateinit var testableLooper: TestableLooper
    private lateinit var underTest: MobileDataTile
    private val tileDataFlow =
        MutableStateFlow<MobileDataTileModel>(
            MobileDataTileModel(
                isSimActive = false,
                isEnabled = false,
                isAirplaneModeEnabled = false,
            )
        )

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        testableLooper = TestableLooper.get(this)

        // Mock host context for resource loading and user
        whenever(host.context).thenReturn(context)
        whenever(host.userContext).thenReturn(context)
        whenever(host.userId).thenReturn(0)

        // Mock the data interactor to return our controllable flow
        whenever(dataInteractor.tileData()).thenReturn(tileDataFlow)

        // Mock tileMapper.map to return a default QSTileState with valid activation state,
        // supported actions, and icon
        val defaultTileState =
            mock(QSTileState::class.java).apply {
                whenever(activationState).thenReturn(QSTileState.ActivationState.ACTIVE)
                whenever(supportedActions)
                    .thenReturn(
                        setOf(
                            QSTileState.UserAction.CLICK,
                            QSTileState.UserAction.TOGGLE_CLICK,
                            QSTileState.UserAction.LONG_CLICK,
                        )
                    )
                whenever(icon)
                    .thenReturn(
                        Icon.Resource(
                            R.drawable.ic_signal_strength_zero_bar_no_internet,
                            ContentDescription.Loaded(""),
                        )
                    )
            }
        whenever(tileMapper.map(any(), any())).thenReturn(defaultTileState)

        // Provide a default config
        whenever(qsTileConfigProvider.getConfig(MobileDataTile.TILE_SPEC))
            .thenReturn(
                QSTileConfigTestBuilder.build {
                    uiConfig =
                        QSTileUIConfig.Resource(
                            iconRes = R.drawable.ic_signal_strength_zero_bar_no_internet,
                            labelRes = R.string.quick_settings_cellular_detail_title,
                        )
                }
            )

        underTest =
            MobileDataTile(
                host,
                uiEventLogger,
                testableLooper.looper,
                Handler(testableLooper.looper),
                userRepository,
                FalsingManagerFake(),
                metricsLogger,
                statusBarStateController,
                activityStarter,
                qsLogger,
                qsTileConfigProvider,
                dataInteractor,
                tileMapper,
                userActionInteractor,
                internetDetailsViewModelFactory,
                qsTileLogger,
            )

        underTest.initialize()
        underTest.setTileSpec(MobileDataTile.TILE_SPEC)
        underTest.setListening(this, true) // Start listening to trigger data collection
        testableLooper.processAllMessages()
    }

    @After
    fun tearDown() {
        underTest.setListening(this, false)
        underTest.destroy()
        testableLooper.processAllMessages()
    }

    @Test
    fun tileDataChanges_triggersMapperWithNewModel() {
        val model =
            MobileDataTileModel(isSimActive = true, isEnabled = true, isAirplaneModeEnabled = false)
        // Mock a placeholder state to be returned by the mapper
        whenever(tileMapper.map(any(), any())).thenReturn(mock(QSTileState::class.java))

        // Act: Emit a new model from the data source
        tileDataFlow.value = model
        testableLooper.processAllMessages()

        // Assert: Verify the tile passed the model to the mapper
        verify(tileMapper).map(any(), eq(model))
    }

    @Test
    fun click_callsUserActionInteractor() = runTest {
        underTest.state.disabledByPolicy = false

        // Act: Use the public click() method
        underTest.click(mock(Expandable::class.java))
        testableLooper.processAllMessages()
        runCurrent()

        // Assert
        verify(userActionInteractor).handleClick(any())
    }

    @Test
    fun secondaryClick_callsUserActionInteractor() = runTest {
        // Act: Use the public secondaryClick() method
        underTest.secondaryClick(mock(Expandable::class.java))
        testableLooper.processAllMessages()

        // Assert
        verify(userActionInteractor).handleSecondaryClick(any())
    }

    @Test
    fun isAvailable_fromDataInteractor_isTrue() {
        // Arrange
        userRepository.mainUserId = host.userId
        whenever(dataInteractor.isTileSupported()).thenReturn(true)

        // Act & Assert
        assertThat(underTest.isAvailable).isTrue()
    }

    @Test
    fun isAvailable_fromDataInteractor_isFalse() {
        // Arrange
        userRepository.mainUserId = host.userId
        whenever(dataInteractor.isTileSupported()).thenReturn(false)

        // Act & Assert
        assertThat(underTest.isAvailable).isFalse()
    }

    @Test
    fun isAvailable_notMainUser_isFalse() {
        // Arrange
        userRepository.mainUserId = host.userId + 1
        whenever(dataInteractor.isTileSupported()).thenReturn(true)

        // Act & Assert
        assertThat(underTest.isAvailable).isFalse()
    }

    @Test
    @EnableFlags(android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    fun handleUpdateState_policyRestricted_disabledByPolicySet() {
        setupCellularDataUsagePolicyRestricted()

        val state = QSTile.BooleanState()
        val model =
            MobileDataTileModel(isSimActive = true, isEnabled = true, isAirplaneModeEnabled = false)

        val method =
            QSTileImpl::class
                .java
                .getDeclaredMethod("handleUpdateState", QSTile.State::class.java, Any::class.java)
                .apply { isAccessible = true }
        method.invoke(underTest, state, model)

        assertThat(state.disabledByPolicy).isTrue()
    }

    @Test
    @DisableFlags(android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_CELLULAR_DATA_USAGE)
    fun handleUpdateState_policyRestricted_flagDisabled_notAffectedByPolicy() {
        setupCellularDataUsagePolicyRestricted()

        val state = QSTile.BooleanState()
        val model =
            MobileDataTileModel(isSimActive = true, isEnabled = true, isAirplaneModeEnabled = false)

        val method =
            QSTileImpl::class
                .java
                .getDeclaredMethod("handleUpdateState", QSTile.State::class.java, Any::class.java)
                .apply { isAccessible = true }
        method.invoke(underTest, state, model)

        assertThat(state.disabledByPolicy).isFalse()
    }

    private fun setupCellularDataUsagePolicyRestricted() {
        val admin =
            EnforcingAdmin(
                "test.pkg",
                android.app.admin.DpcAuthority.DPC_AUTHORITY,
                UserHandle.of(0),
            )
        val policyState = PolicyEnforcementInfo(listOf(admin))
        val dpm = mock(DevicePolicyManager::class.java)
        context.addMockSystemService(DevicePolicyManager::class.java, dpm)
        whenever(
                dpm.getEnforcingAdminsForPolicy(
                    eq(MobileNetworks.CELLULAR_DATA_USAGE),
                    anyInt(),
                    anyBoolean(),
                )
            )
            .thenReturn(policyState)
    }
}
