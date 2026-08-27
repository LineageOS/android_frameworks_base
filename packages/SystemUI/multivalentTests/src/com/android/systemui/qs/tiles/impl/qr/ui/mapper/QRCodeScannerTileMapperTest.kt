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

package com.android.systemui.qs.tiles.impl.qr.ui.mapper

import android.content.Intent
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
import com.android.systemui.qs.tiles.impl.qr.domain.model.QRCodeScannerTileModel
import com.android.systemui.qs.tiles.impl.qr.qsQRCodeScannerTileConfig
import com.android.systemui.res.R
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.mock
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class QRCodeScannerTileMapperTest(flags: FlagsParameterization) : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val config = kosmos.qsQRCodeScannerTileConfig

    private lateinit var mapper: QRCodeScannerTileMapper

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Before
    fun setup() {
        mapper =
            QRCodeScannerTileMapper(
                context.orCreateTestableResources
                    .apply { addOverride(R.drawable.ic_qr_code_scanner, TestStubDrawable()) }
                    .resources,
                context.theme,
            )
    }

    @Test
    fun availableModel() {
        val mockIntent = mock<Intent>()
        val inputModel = QRCodeScannerTileModel.Available(mockIntent)

        val outputState = mapper.map(config, inputModel)

        val expectedState = createQRCodeScannerTileState(QSTileState.ActivationState.INACTIVE, null)
        QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
    }

    @Test
    fun temporarilyUnavailableModel() {
        val inputModel = QRCodeScannerTileModel.TemporarilyUnavailable

        val outputState = mapper.map(config, inputModel)

        val expectedState =
            createQRCodeScannerTileState(
                QSTileState.ActivationState.UNAVAILABLE,
                context.getString(
                    com.android.systemui.res.R.string.qr_code_scanner_updating_secondary_label
                ),
            )
        QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
    }

    private fun createQRCodeScannerTileState(
        activationState: QSTileState.ActivationState,
        secondaryLabel: String?,
    ): QSTileState {
        val label = context.getString(R.string.qr_code_scanner_title)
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
            Icon.Loaded(
                context.getDrawable(R.drawable.ic_qr_code_scanner)!!,
                null,
                R.drawable.ic_qr_code_scanner,
            ),
            label,
            activationState,
            secondaryLabel,
            setOf(QSTileState.UserAction.CLICK),
            contentDescription = contentDescription,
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
