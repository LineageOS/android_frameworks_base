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

package com.android.systemui.qs.tiles.impl.display.wireless.ui.mapper

import android.platform.test.flag.junit.FlagsParameterization
import android.widget.Button
import android.widget.Switch
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.qs.flags.QsTilesAccessibilityImprovements
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.base.shared.model.QSTileState.ActivationState.ACTIVE
import com.android.systemui.qs.tiles.base.shared.model.QSTileState.ActivationState.INACTIVE
import com.android.systemui.qs.tiles.base.ui.model.QSTileStateSubject
import com.android.systemui.qs.tiles.impl.display.wireless.domain.model.WirelessDisplaysTileModel
import com.android.systemui.qs.tiles.impl.display.wireless.wirelessConnectedDisplaysTileConfig
import com.android.systemui.testKosmosNew
import kotlin.test.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class WirelessDisplaysTileMapperTest(flags: FlagsParameterization) : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { wirelessDisplaysTileMapper }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Test
    fun map_wirelessDisplayConnected_activationStateIsActive() = kosmos.runTest {
        val qsTileState =
            underTest.map(
                wirelessConnectedDisplaysTileConfig,
                WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = true),
            )

        QSTileStateSubject.assertThat(qsTileState).isEqualTo(createTileState(ACTIVE))
    }

    @Test
    fun map_noWirelessDisplayConnected_activationStateIsInactive() = kosmos.runTest {
        val qsTileState =
            underTest.map(
                wirelessConnectedDisplaysTileConfig,
                WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = false),
            )

        QSTileStateSubject.assertThat(qsTileState).isEqualTo(createTileState(INACTIVE))
    }

    private fun Kosmos.createTileState(activationState: QSTileState.ActivationState): QSTileState {
        val config = wirelessConnectedDisplaysTileConfig
        val label = context.getString(config.uiConfig.labelRes)
        val contentDescription =
            if (QsTilesAccessibilityImprovements.isEnabled) {
                label
            } else {
                null
            }
        val accessibilityClassName =
            if (QsTilesAccessibilityImprovements.isEnabled) {
                Button::class.java.name
            } else {
                Switch::class.java.name
            }
        return QSTileState(
            icon =
                Icon.Loaded(
                    drawable = context.getDrawable(config.uiConfig.iconRes)!!,
                    contentDescription = null,
                    resId = config.uiConfig.iconRes,
                    packageName = null,
                ),
            label = label,
            activationState = activationState,
            secondaryLabel = null,
            supportedActions = setOf(QSTileState.UserAction.CLICK),
            contentDescription = contentDescription,
            stateDescription = null,
            sideViewIcon = QSTileState.SideViewIcon.None,
            enabledState = QSTileState.EnabledState.ENABLED,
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
