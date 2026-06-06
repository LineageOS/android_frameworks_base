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

package com.android.systemui.statusbar.phone

import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.dump.DumpPriority
import com.android.systemui.dump.DumpsysEntry
import com.android.systemui.dump.dumpManager
import com.android.systemui.dump.realDumpManager
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.testKosmosNew
import com.android.systemui.util.containsExactly
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
class DarkIconDispatcherImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew().also { it.dumpManager = it.realDumpManager }
    private val transitionsController = mock<LightBarTransitionsController>()
    private val transitionsControllerFactory =
        LightBarTransitionsController.Factory { transitionsController }

    private var displayId = Display.DEFAULT_DISPLAY

    private val Kosmos.underTest by
        Kosmos.Fixture {
            DarkIconDispatcherImpl(displayId, mContext, transitionsControllerFactory, dumpManager)
        }

    @Test
    fun init_defaultDisplay_registersDumpableWithDefaultName() =
        kosmos.runTest {
            displayId = Display.DEFAULT_DISPLAY

            assertThat(
                dumpManager
                    .getDumpables()
                    .containsExactly(
                        DumpsysEntry.DumpableEntry(
                            underTest,
                            "DarkIconDispatcherImpl",
                            DumpPriority.NORMAL,
                        )
                    )
            )
        }

    @Test
    fun init_secondaryDisplay_registersDumpableWithNameAppendedWithId() =
        kosmos.runTest {
            displayId = 123

            assertThat(
                dumpManager
                    .getDumpables()
                    .containsExactly(
                        DumpsysEntry.DumpableEntry(
                            underTest,
                            "DarkIconDispatcherImpl123",
                            DumpPriority.NORMAL,
                        )
                    )
            )
        }

    @Test
    fun stop_unregistersDumpable() =
        kosmos.runTest {
            underTest.stop()

            assertThat(dumpManager.getDumpables().isEmpty())
        }

    @Test
    fun stop_destroysTransitionsController() =
        kosmos.runTest {
            underTest.stop()

            verify(transitionsController).destroy()
        }
}
