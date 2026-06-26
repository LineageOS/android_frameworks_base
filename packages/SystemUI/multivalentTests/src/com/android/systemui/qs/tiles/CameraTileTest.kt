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

package com.android.systemui.qs.tiles

import android.os.Handler
import android.testing.TestableLooper
import android.testing.TestableLooper.RunWithLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.logging.MetricsLogger
import com.android.systemui.SysuiTestCase
import com.android.systemui.classifier.FalsingManagerFake
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.logging.QSLogger
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfigProvider
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfigTestBuilder
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.base.shared.model.QSTileUIConfig
import com.android.systemui.qs.tiles.impl.camera.domain.interactor.CameraTileDataInteractor
import com.android.systemui.qs.tiles.impl.camera.domain.interactor.CameraTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.camera.domain.model.CameraTileModel
import com.android.systemui.qs.tiles.impl.camera.ui.mapper.CameraTileMapper
import com.android.systemui.res.R
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper(setAsMainLooper = true)
class CameraTileTest : SysuiTestCase() {

    @get:Rule val mockito: MockitoRule = MockitoJUnit.rule()

    @Mock private lateinit var host: QSHost
    @Mock private lateinit var uiEventLogger: QsEventLogger
    @Mock private lateinit var metricsLogger: MetricsLogger
    @Mock private lateinit var statusBarStateController: StatusBarStateController
    @Mock private lateinit var activityStarter: ActivityStarter
    @Mock private lateinit var qsLogger: QSLogger
    @Mock private lateinit var qsTileConfigProvider: QSTileConfigProvider

    @Mock private lateinit var dataInteractor: CameraTileDataInteractor
    @Mock private lateinit var tileMapper: CameraTileMapper
    @Mock private lateinit var userActionInteractor: CameraTileUserActionInteractor

    private lateinit var testableLooper: TestableLooper
    private lateinit var underTest: CameraTile

    @Before
    fun setUp() {
        testableLooper = TestableLooper.get(this)

        whenever(host.context).thenReturn(context)
        whenever(host.userContext).thenReturn(context)
        whenever(host.userId).thenReturn(0)

        whenever(qsTileConfigProvider.getConfig(CameraTile.TILE_SPEC))
            .thenReturn(
                QSTileConfigTestBuilder.build {
                    uiConfig =
                        QSTileUIConfig.Resource(
                            iconRes = R.drawable.ic_camera,
                            labelRes = R.string.quick_settings_camera_tile_label,
                        )
                }
            )

        underTest =
            CameraTile(
                host,
                uiEventLogger,
                testableLooper.looper,
                Handler(testableLooper.looper),
                FalsingManagerFake(),
                metricsLogger,
                statusBarStateController,
                activityStarter,
                qsLogger,
                qsTileConfigProvider,
                dataInteractor,
                tileMapper,
                userActionInteractor,
            )

        underTest.initialize()
        underTest.setTileSpec(CameraTile.TILE_SPEC)
        testableLooper.processAllMessages()
    }

    @After
    fun tearDown() {
        underTest.destroy()
        testableLooper.processAllMessages()
    }

    @Test
    fun isAvailable_fromDataInteractor_isTrue() {
        whenever(dataInteractor.isAvailable()).thenReturn(true)

        assertThat(underTest.isAvailable).isTrue()
    }

    @Test
    fun isAvailable_fromDataInteractor_isFalse() {
        whenever(dataInteractor.isAvailable()).thenReturn(false)

        assertThat(underTest.isAvailable).isFalse()
    }

    @Test
    fun click_callsUserActionInteractor() {
        underTest.click(null)
        testableLooper.processAllMessages()

        verify(userActionInteractor).handleClick()
    }

    @Test
    fun handleUpdateState_callsMapperWithModel() {
        val mockState = QSTileState.build(null, "Camera") {
            label = "Camera"
        }
        whenever(tileMapper.map(any(), any())).thenReturn(mockState)

        val model = CameraTileModel(enabled = true)
        val state = QSTile.State()
        underTest.handleUpdateState(state, model)

        verify(tileMapper).map(any(), eq(model))
    }
}
