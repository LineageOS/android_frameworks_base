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
package com.android.systemui.qs.tiles.impl.hearingdevices.ui.mapper

import android.graphics.drawable.TestStubDrawable
import android.platform.test.flag.junit.FlagsParameterization
import android.text.TextUtils
import android.widget.Button
import android.widget.Switch
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.flags.QsTilesAccessibilityImprovements
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.base.ui.model.QSTileStateSubject
import com.android.systemui.qs.tiles.impl.hearingdevices.domain.model.HearingDevicesTileModel
import com.android.systemui.qs.tiles.impl.hearingdevices.qsHearingDevicesTileConfig
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class HearingDevicesTileMapperTest(flags: FlagsParameterization) : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val qsTileConfig = kosmos.qsHearingDevicesTileConfig
    private val mapper by lazy {
        HearingDevicesTileMapper(
            context.orCreateTestableResources
                .apply { addOverride(R.drawable.qs_hearing_devices_icon, TestStubDrawable()) }
                .resources,
            context.theme,
        )
    }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Test
    fun map_anyActiveHearingDevice_anyPairedHearingDevice_activeState() {
        val tileState: QSTileState =
            mapper.map(
                qsTileConfig,
                HearingDevicesTileModel(
                    isAnyActiveHearingDevice = true,
                    isAnyPairedHearingDevice = true,
                ),
            )
        val expectedState =
            createHearingDevicesTileState(
                QSTileState.ActivationState.ACTIVE,
                context.getString(R.string.quick_settings_hearing_devices_connected),
            )
        QSTileStateSubject.assertThat(tileState).isEqualTo(expectedState)
    }

    @Test
    fun map_noActiveHearingDevice_anyPairedHearingDevice_inactiveState() {
        val tileState: QSTileState =
            mapper.map(
                qsTileConfig,
                HearingDevicesTileModel(
                    isAnyActiveHearingDevice = false,
                    isAnyPairedHearingDevice = true,
                ),
            )
        val expectedState =
            createHearingDevicesTileState(
                QSTileState.ActivationState.INACTIVE,
                context.getString(R.string.quick_settings_hearing_devices_disconnected),
            )
        QSTileStateSubject.assertThat(tileState).isEqualTo(expectedState)
    }

    @Test
    fun map_noActiveHearingDevice_noPairedHearingDevice_inactiveState() {
        val tileState: QSTileState =
            mapper.map(
                qsTileConfig,
                HearingDevicesTileModel(
                    isAnyActiveHearingDevice = false,
                    isAnyPairedHearingDevice = false,
                ),
            )
        val expectedState =
            createHearingDevicesTileState(QSTileState.ActivationState.INACTIVE, secondaryLabel = "")
        QSTileStateSubject.assertThat(tileState).isEqualTo(expectedState)
    }

    private fun createHearingDevicesTileState(
        activationState: QSTileState.ActivationState,
        secondaryLabel: String,
    ): QSTileState {
        val label = context.getString(R.string.quick_settings_hearing_devices_label)
        val iconRes = R.drawable.qs_hearing_devices_icon
        val contentDescription =
            if (QsTilesAccessibilityImprovements.isEnabled && !TextUtils.isEmpty(secondaryLabel)) {
                "$label, $secondaryLabel"
            } else {
                label
            }
        val accessibilityClassName =
            if (QsTilesAccessibilityImprovements.isEnabled) {
                Button::class.java.name
            } else {
                Switch::class.java.name
            }
        return QSTileState(
            Icon.Loaded(context.getDrawable(iconRes)!!, null, iconRes),
            label,
            activationState,
            secondaryLabel,
            setOf(QSTileState.UserAction.CLICK, QSTileState.UserAction.LONG_CLICK),
            contentDescription,
            stateDescription = null,
            QSTileState.SideViewIcon.Chevron,
            QSTileState.EnabledState.ENABLED,
            expandedAccessibilityClassName = accessibilityClassName,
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
