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

package com.android.systemui.qs.tiles.impl.camera.domain.interactor

import android.app.StatusBarManager
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_QS_NEW_TILES
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.runTest
import com.android.systemui.qs.tiles.base.domain.model.QSTileInputTestKtx.click
import com.android.systemui.qs.tiles.base.domain.model.QSTileInputTestKtx.longClick
import com.android.systemui.qs.tiles.base.domain.model.QSTileInputTestKtx.toggleClick
import com.android.systemui.qs.tiles.impl.camera.domain.model.CameraTileModel
import com.android.systemui.shade.CameraLauncher
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.testKosmosNew
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.mockito.kotlin.whenever
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableFlags(FLAG_QS_NEW_TILES)
class CameraTileUserActionInteractorTest : SysuiTestCase() {

    @get:Rule val mockito: MockitoRule = MockitoJUnit.rule()

    private val kosmos = testKosmosNew()
    @Mock private lateinit var cameraLauncher: CameraLauncher
    @Mock private lateinit var shadeInteractor: ShadeInteractor
    private lateinit var underTest: CameraTileUserActionInteractor

    @Before
    fun setup() {
        whenever(shadeInteractor.isAnyExpanded).thenReturn(MutableStateFlow(true))
        underTest = CameraTileUserActionInteractor(cameraLauncher, shadeInteractor)
    }

    @Test
    fun handleClick_delegatesToCameraLauncher() =
        kosmos.runTest {
            underTest.handleInput(click(CameraTileModel(enabled = true)))

            verify(cameraLauncher)
                .launchCamera(eq(StatusBarManager.CAMERA_LAUNCH_SOURCE_QS_TILE), eq(false))
        }

    @Test
    fun handleToggleClick_doesNothing() =
        kosmos.runTest {
            underTest.handleInput(toggleClick(CameraTileModel(enabled = true)))

            verifyNoInteractions(cameraLauncher)
        }

    @Test
    fun handleLongClick_doesNothing() =
        kosmos.runTest {
            underTest.handleInput(longClick(CameraTileModel(enabled = true)))

            verifyNoInteractions(cameraLauncher)
        }
}

