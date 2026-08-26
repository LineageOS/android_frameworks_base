/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.qs.tiles.impl.screenrecord.ui.mapper

import android.graphics.drawable.TestStubDrawable
import android.platform.test.flag.junit.FlagsParameterization
import android.text.TextUtils
import android.widget.Button
import android.widget.Switch
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.kosmos.runTest
import com.android.systemui.qs.flags.QsTilesAccessibilityImprovements
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.base.ui.model.QSTileStateSubject
import com.android.systemui.qs.tiles.impl.screenrecord.domain.model.ScreenRecordTileModel
import com.android.systemui.qs.tiles.impl.screenrecord.domain.ui.mapper.ScreenRecordTileMapper
import com.android.systemui.qs.tiles.impl.screenrecord.qsScreenRecordTileConfig
import com.android.systemui.res.R
import com.android.systemui.screenrecord.data.model.ScreenRecordModel
import com.android.systemui.testKosmosNew
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
class ScreenRecordTileMapperTest(flags: FlagsParameterization) : SysuiTestCase() {
    private val kosmos = testKosmosNew()
    private val config = kosmos.qsScreenRecordTileConfig
    private lateinit var mapper: ScreenRecordTileMapper

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Before
    fun setup() {
        mapper =
            ScreenRecordTileMapper(
                context.orCreateTestableResources
                    .apply {
                        addOverride(R.drawable.qs_screen_record_icon_on, TestStubDrawable())
                        addOverride(R.drawable.qs_screen_record_icon_off, TestStubDrawable())
                    }
                    .resources,
                context.theme,
            )
    }

    @Test
    fun activeStateMatchesRecordingDataModel() {
        val inputModel = ScreenRecordTileModel(ScreenRecordModel.Recording)

        val outputState = mapper.map(config, inputModel)

        val expectedState =
            createScreenRecordTileState(
                QSTileState.ActivationState.ACTIVE,
                R.drawable.qs_screen_record_icon_on,
                context.getString(R.string.quick_settings_screen_record_label),
                context.getString(R.string.quick_settings_screen_record_stop),
            )
        QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
    }

    @Test
    fun activeStateMatchesStartingDataModel() {
        val timeLeft = 0L
        val inputModel = ScreenRecordTileModel(ScreenRecordModel.Starting(timeLeft))

        val outputState = mapper.map(config, inputModel)

        val expectedState =
            createScreenRecordTileState(
                QSTileState.ActivationState.ACTIVE,
                R.drawable.qs_screen_record_icon_on,
                context.getString(R.string.quick_settings_screen_record_label),
                String.format("%d...", timeLeft),
            )
        QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
    }

    @Test
    fun inactiveStateMatchesDisabledDataModel() {
        val inputModel = ScreenRecordTileModel(ScreenRecordModel.DoingNothing)

        val outputState = mapper.map(config, inputModel)

        val expectedState =
            createScreenRecordTileState(
                QSTileState.ActivationState.INACTIVE,
                R.drawable.qs_screen_record_icon_off,
                context.getString(R.string.quick_settings_screen_record_label),
                context.getString(R.string.quick_settings_screen_record_start),
            )
        QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
    }

    @Test
    fun activeStateAndRecording_whenLargeScreenRecordingEnabled_hasScreenCaptureLabel() =
        kosmos.runTest {
            val inputModel =
                ScreenRecordTileModel(ScreenRecordModel.Recording, isLargeScreen = true)

            val outputState = mapper.map(config, inputModel)

            val expectedState =
                createScreenRecordTileState(
                    QSTileState.ActivationState.ACTIVE,
                    R.drawable.qs_screen_record_icon_on,
                    context.getString(R.string.quick_settings_screen_capture_label),
                    context.getString(R.string.quick_settings_screen_record_stop),
                )
            QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
        }

    @Test
    fun activeStateAndStarting_whenLargeScreenRecordingEnabled_hasScreenCaptureLabel() =
        kosmos.runTest {
            val timeLeft = 0L
            val inputModel =
                ScreenRecordTileModel(ScreenRecordModel.Starting(timeLeft), isLargeScreen = true)

            val outputState = mapper.map(config, inputModel)

            val expectedState =
                createScreenRecordTileState(
                    QSTileState.ActivationState.ACTIVE,
                    R.drawable.qs_screen_record_icon_on,
                    context.getString(R.string.quick_settings_screen_capture_label),
                    String.format("%d...", timeLeft),
                )
            QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
        }

    @Test
    fun inactiveState_whenLargeScreenRecordingEnabled_hasScreenCaptureLabelAndNoSecondaryLabel() =
        kosmos.runTest {
            val inputModel =
                ScreenRecordTileModel(ScreenRecordModel.DoingNothing, isLargeScreen = true)

            val outputState = mapper.map(config, inputModel)

            val expectedState =
                createScreenRecordTileState(
                    QSTileState.ActivationState.INACTIVE,
                    R.drawable.qs_screen_record_icon_off,
                    context.getString(R.string.quick_settings_screen_capture_label),
                    null,
                )
            QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
        }

    private fun createScreenRecordTileState(
        activationState: QSTileState.ActivationState,
        iconRes: Int,
        label: String,
        secondaryLabel: String?,
    ): QSTileState {
        return QSTileState(
            Icon.Loaded(context.getDrawable(iconRes)!!, null, iconRes),
            label,
            activationState,
            secondaryLabel,
            setOf(QSTileState.UserAction.CLICK),
            if (TextUtils.isEmpty(secondaryLabel)) label
            else TextUtils.concat(label, ", ", secondaryLabel),
            null,
            if (activationState == QSTileState.ActivationState.INACTIVE)
                QSTileState.SideViewIcon.Chevron
            else QSTileState.SideViewIcon.None,
            QSTileState.EnabledState.ENABLED,
            expandedAccessibilityClassName =
                if (QsTilesAccessibilityImprovements.isEnabled) {
                    Button::class.qualifiedName
                } else {
                    Switch::class.qualifiedName
                },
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
