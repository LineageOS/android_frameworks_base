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

package com.android.systemui.qs.tiles.impl.camera.ui.mapper

import android.graphics.drawable.TestStubDrawable
import android.platform.test.annotations.EnableFlags
import android.widget.Button
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_QS_NEW_TILES
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.base.ui.model.QSTileStateSubject
import com.android.systemui.qs.tiles.impl.camera.domain.model.CameraTileModel
import com.android.systemui.qs.tiles.impl.camera.qsCameraTileConfig
import com.android.systemui.res.R
import com.android.systemui.testKosmosNew
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(FLAG_QS_NEW_TILES)
class CameraTileMapperTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val config = kosmos.qsCameraTileConfig

    private val mapper by lazy {
        CameraTileMapper(
            context.orCreateTestableResources
                .apply { addOverride(R.drawable.ic_camera, TestStubDrawable()) }
                .resources,
            context.theme,
        )
    }

    @Test
    fun map_returnsExpectedState() {
        val outputState = mapper.map(config, CameraTileModel(enabled = true))

        val label = context.getString(R.string.quick_settings_camera_tile_label)
        val expectedState =
            QSTileState(
                Icon.Loaded(
                    context.getDrawable(R.drawable.ic_camera)!!,
                    null,
                    R.drawable.ic_camera,
                ),
                label,
                QSTileState.ActivationState.INACTIVE,
                null,
                setOf(QSTileState.UserAction.CLICK),
                label,
                null,
                QSTileState.SideViewIcon.None,
                QSTileState.EnabledState.ENABLED,
                Button::class.qualifiedName,
            )
        QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
    }

    @Test
    fun map_returnsExpectedState_whenDisabled() {
        val outputState = mapper.map(config, CameraTileModel(enabled = false))

        val label = context.getString(R.string.quick_settings_camera_tile_label)
        val expectedState =
            QSTileState(
                Icon.Loaded(
                    context.getDrawable(R.drawable.ic_camera)!!,
                    null,
                    R.drawable.ic_camera,
                ),
                label,
                QSTileState.ActivationState.UNAVAILABLE,
                null,
                setOf(QSTileState.UserAction.CLICK),
                label,
                null,
                QSTileState.SideViewIcon.None,
                QSTileState.EnabledState.ENABLED,
                Button::class.qualifiedName,
            )
        QSTileStateSubject.assertThat(outputState).isEqualTo(expectedState)
    }
}
