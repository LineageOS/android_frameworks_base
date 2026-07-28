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

package com.android.systemui.qs.tiles.impl.display.wireless.domain.interactor

import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.animation.Expandable
import com.android.systemui.display.wireless.ui.dialog.mockWirelessDisplaysTileDialogDelegate
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.qs.tiles.base.domain.model.QSTileInput
import com.android.systemui.qs.tiles.base.shared.model.QSTileUserAction
import com.android.systemui.qs.tiles.impl.display.wireless.domain.model.WirelessDisplaysTileModel
import com.android.systemui.qs.tiles.impl.display.wireless.domain.wirelessDisplaysTileUserActionInteractor
import com.android.systemui.testKosmosNew
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class WirelessDisplaysTileUserActionInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture {
        kosmos.wirelessDisplaysTileUserActionInteractor
    }

    @Test
    fun handleInput_actionIsClick_dialogIsShown() = kosmos.runTest {
        val expandable = Expandable.empty()

        underTest.handleInput(
            QSTileInput(
                user = UserHandle.CURRENT,
                action = QSTileUserAction.Click(expandable),
                data = WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = true),
            )
        )

        verify(mockWirelessDisplaysTileDialogDelegate).showDialog(expandable)
    }

    @Test
    fun handleInput_actionIsLongClick_dialogIsNotShown() = kosmos.runTest {
        underTest.handleInput(
            QSTileInput(
                user = UserHandle.CURRENT,
                action = QSTileUserAction.LongClick(Expandable.empty()),
                data = WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = true),
            )
        )

        verify(mockWirelessDisplaysTileDialogDelegate, never()).showDialog(any())
    }

    @Test
    fun handleInput_actionIsToggleClick_dialogIsNotShown() = kosmos.runTest {
        underTest.handleInput(
            QSTileInput(
                user = UserHandle.CURRENT,
                action = QSTileUserAction.ToggleClick(Expandable.empty()),
                data = WirelessDisplaysTileModel(isAnyWirelessDisplayConnected = true),
            )
        )

        verify(mockWirelessDisplaysTileDialogDelegate, never()).showDialog(any())
    }
}
