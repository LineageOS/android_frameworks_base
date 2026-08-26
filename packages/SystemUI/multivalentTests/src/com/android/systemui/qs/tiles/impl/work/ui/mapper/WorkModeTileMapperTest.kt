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

package com.android.systemui.qs.tiles.impl.work.ui.mapper

import android.app.admin.DevicePolicyResources
import android.app.admin.DevicePolicyResourcesManager
import android.app.admin.devicePolicyManager
import android.graphics.drawable.Drawable
import android.graphics.drawable.TestStubDrawable
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.FlagsParameterization
import android.service.quicksettings.Tile
import android.text.TextUtils
import android.widget.Switch
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.flags.QsTilesAccessibilityImprovements
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.base.ui.model.QSTileStateSubject
import com.android.systemui.qs.tiles.impl.work.domain.model.WorkModeTileModel
import com.android.systemui.qs.tiles.impl.work.qsWorkModeTileConfig
import com.android.systemui.res.R
import com.android.systemui.shared.Flags
import com.android.systemui.testKosmos
import java.util.function.Supplier
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class WorkModeTileMapperTest(flags: FlagsParameterization) : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val qsTileConfig = kosmos.qsWorkModeTileConfig
    private val devicePolicyManager = kosmos.devicePolicyManager
    private val testLabel = context.getString(R.string.quick_settings_work_mode_label)
    private val devicePolicyResourceManager = mock<DevicePolicyResourcesManager>()
    private lateinit var mapper: WorkModeTileMapper

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Before
    fun setup() {
        whenever(devicePolicyManager.resources).thenReturn(devicePolicyResourceManager)
        whenever(
                devicePolicyResourceManager.getString(
                    eq(DevicePolicyResources.Strings.SystemUi.QS_WORK_PROFILE_LABEL),
                    any(),
                )
            )
            .thenReturn(testLabel)
        whenever(devicePolicyResourceManager.getDrawable(any(), any(), any())).thenAnswer {
            invocation ->
            val supplier = invocation.getArgument<Supplier<*>>(2)
            supplier.get() as Drawable
        }
        mapper =
            WorkModeTileMapper(
                context.orCreateTestableResources
                    .apply {
                        addOverride(
                            com.android.internal.R.drawable.stat_sys_managed_profile_status,
                            TestStubDrawable(),
                        )
                    }
                    .resources,
                context.theme,
                devicePolicyManager,
            )
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DYNAMIC_WORK_PROFILE_ICON_VIA_DPM)
    fun mapsDisabledDataToInactiveState() {
        val isEnabled = false

        val actualState: QSTileState =
            mapper.map(qsTileConfig, WorkModeTileModel.HasActiveProfile(isEnabled))

        val expectedState = createWorkModeTileState(QSTileState.ActivationState.INACTIVE)
        QSTileStateSubject.assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DYNAMIC_WORK_PROFILE_ICON_VIA_DPM)
    fun mapsEnabledDataToActiveState() {
        val isEnabled = true

        val actualState: QSTileState =
            mapper.map(qsTileConfig, WorkModeTileModel.HasActiveProfile(isEnabled))

        val expectedState = createWorkModeTileState(QSTileState.ActivationState.ACTIVE)
        QSTileStateSubject.assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WORK_PROFILE_ICON_VIA_DPM)
    fun mapsDisabledDataToInactiveState_flagEnabled_queriesDpmOffIcon() {
        val isEnabled = false
        val dpmDrawable = TestStubDrawable()
        whenever(
                devicePolicyResourceManager.getDrawable(
                    eq(DevicePolicyResources.Drawables.WORK_PROFILE_OFF_QS_TILE_ICON),
                    eq(DevicePolicyResources.Drawables.Style.SOLID_COLORED),
                    any(),
                )
            )
            .thenReturn(dpmDrawable)

        val actualState: QSTileState =
            mapper.map(qsTileConfig, WorkModeTileModel.HasActiveProfile(isEnabled))

        val expectedState =
            createWorkModeTileState(
                QSTileState.ActivationState.INACTIVE,
                customIcon = Icon.Loaded(dpmDrawable, null, R.drawable.qs_work_mode_icon_off),
            )
        QSTileStateSubject.assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WORK_PROFILE_ICON_VIA_DPM)
    fun mapsEnabledDataToActiveState_flagEnabled_queriesDpmIcon() {
        val isEnabled = true
        val dpmDrawable = TestStubDrawable()
        whenever(
                devicePolicyResourceManager.getDrawable(
                    eq(DevicePolicyResources.Drawables.WORK_PROFILE_ICON),
                    eq(DevicePolicyResources.Drawables.Style.SOLID_COLORED),
                    any(),
                )
            )
            .thenReturn(dpmDrawable)

        val actualState: QSTileState =
            mapper.map(qsTileConfig, WorkModeTileModel.HasActiveProfile(isEnabled))

        val expectedState =
            createWorkModeTileState(
                QSTileState.ActivationState.ACTIVE,
                customIcon = Icon.Loaded(dpmDrawable, null, R.drawable.qs_work_mode_icon_on),
            )
        QSTileStateSubject.assertThat(actualState).isEqualTo(expectedState)
    }

    @Test
    fun mapsNoActiveProfileDataToUnavailableState() {
        val actualState: QSTileState = mapper.map(qsTileConfig, WorkModeTileModel.NoActiveProfile)

        val expectedState = createWorkModeTileState(QSTileState.ActivationState.UNAVAILABLE)
        QSTileStateSubject.assertThat(actualState).isEqualTo(expectedState)
    }

    private fun createWorkModeTileState(
        activationState: QSTileState.ActivationState,
        customIcon: Icon? = null,
    ): QSTileState {
        val label = testLabel
        val iconRes =
            if (activationState == QSTileState.ActivationState.ACTIVE) {
                R.drawable.qs_work_mode_icon_on
            } else {
                R.drawable.qs_work_mode_icon_off
            }
        val icon = customIcon ?: Icon.Loaded(context.getDrawable(iconRes)!!, null, iconRes)
        val secondaryLabel =
            if (activationState == QSTileState.ActivationState.INACTIVE) {
                context.getString(R.string.quick_settings_work_mode_paused_state)
            } else if (activationState == QSTileState.ActivationState.UNAVAILABLE) {
                context.resources.getStringArray(R.array.tile_states_work)[Tile.STATE_UNAVAILABLE]
            } else {
                ""
            }
        val contentDescription =
            if (QsTilesAccessibilityImprovements.isEnabled && !TextUtils.isEmpty(secondaryLabel)) {
                "$label, $secondaryLabel"
            } else {
                label
            }
        return QSTileState(
            icon = icon,
            label = label,
            activationState = activationState,
            secondaryLabel = secondaryLabel,
            supportedActions =
                if (activationState == QSTileState.ActivationState.UNAVAILABLE) {
                    setOf()
                } else {
                    setOf(QSTileState.UserAction.CLICK, QSTileState.UserAction.LONG_CLICK)
                },
            contentDescription = contentDescription,
            stateDescription = null,
            sideViewIcon = QSTileState.SideViewIcon.None,
            enabledState = QSTileState.EnabledState.ENABLED,
            expandedAccessibilityClassName = Switch::class.qualifiedName,
        )
    }

    private companion object {
        @Parameters(name = "{0}")
        @JvmStatic
        fun getFlagsParameterization(): List<FlagsParameterization> {
            return FlagsParameterization.allCombinationsOf(
                QsTilesAccessibilityImprovements.FLAG_NAME
            )
        }
    }
}
