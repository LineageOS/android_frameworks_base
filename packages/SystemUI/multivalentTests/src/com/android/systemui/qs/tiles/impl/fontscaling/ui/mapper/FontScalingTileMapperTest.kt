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

package com.android.systemui.qs.tiles.impl.fontscaling.ui.mapper

import android.graphics.drawable.TestStubDrawable
import android.platform.test.flag.junit.FlagsParameterization
import android.widget.Button
import android.widget.Switch
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.flags.QsTilesAccessibilityImprovements
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.base.ui.model.QSTileStateSubject
import com.android.systemui.qs.tiles.impl.fontscaling.domain.model.FontScalingTileModel
import com.android.systemui.qs.tiles.impl.fontscaling.qsFontScalingTileConfig
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class FontScalingTileMapperTest(flags: FlagsParameterization) : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val fontScalingTileConfig = kosmos.qsFontScalingTileConfig

    private val mapper by lazy {
        FontScalingTileMapper(
            context.orCreateTestableResources
                .apply { addOverride(R.drawable.ic_qs_font_scaling, TestStubDrawable()) }
                .resources,
            context.theme,
        )
    }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Test
    fun activeStateMatchesEnabledModel() {
        val inputModel = FontScalingTileModel

        val outputState = mapper.map(fontScalingTileConfig, inputModel)

        val expectedState = createFontScalingTileState()
        QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
    }

    private fun createFontScalingTileState(): QSTileState =
        QSTileState(
            Icon.Loaded(
                context.getDrawable(R.drawable.ic_qs_font_scaling)!!,
                null,
                R.drawable.ic_qs_font_scaling,
            ),
            context.getString(R.string.quick_settings_font_scaling_label),
            QSTileState.ActivationState.ACTIVE,
            null,
            setOf(QSTileState.UserAction.CLICK, QSTileState.UserAction.LONG_CLICK),
            contentDescription = context.getString(R.string.quick_settings_font_scaling_label),
            stateDescription = null,
            QSTileState.SideViewIcon.Chevron,
            QSTileState.EnabledState.ENABLED,
            expandedAccessibilityClassName =
                if (QsTilesAccessibilityImprovements.isEnabled) {
                    Button::class.qualifiedName
                } else {
                    Switch::class.qualifiedName
                },
        )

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
