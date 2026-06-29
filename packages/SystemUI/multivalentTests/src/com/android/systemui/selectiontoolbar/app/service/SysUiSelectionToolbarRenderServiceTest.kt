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

package com.android.systemui.selectiontoolbar.app.service

import android.content.Context
import android.graphics.Rect
import android.os.Binder
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.service.selectiontoolbar.SelectionToolbarRenderCallback
import android.view.selectiontoolbar.ShowInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import com.android.systemui.SysuiTestCase
import com.android.systemui.selectiontoolbar.app.ui.RemoteSelectionToolbar
import com.android.systemui.selectiontoolbar.app.ui.RemoteSelectionToolbarLegacy
import com.android.systemui.selectiontoolbar.app.ui.SelectionToolbarActionInflater
import com.android.systemui.selectiontoolbar.app.ui.SelectionToolbarActionInflaterImpl
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations

@RunWith(AndroidJUnit4::class)
@SmallTest
class SysUiSelectionToolbarRenderServiceTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    @Mock private lateinit var callback: SelectionToolbarRenderCallback
    private val selectionToolbarActionInflater = SelectionToolbarActionInflaterImpl()

    private lateinit var service: TestSysUiSelectionToolbarRenderService

    class TestSysUiSelectionToolbarRenderService(
        context: Context,
        inflater: SelectionToolbarActionInflater,
    ) : SysUiSelectionToolbarRenderService(inflater) {
        init {
            attachBaseContext(context)
        }
    }

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        service = TestSysUiSelectionToolbarRenderService(context, selectionToolbarActionInflater)
    }

    private fun createShowInfo(): ShowInfo {
        return ShowInfo().apply {
            sequenceNumber = 1
            layoutRequired = true
            menuItems = emptyList()
            contentRect = Rect(0, 0, 100, 50)
            suggestedWidth = 100
            viewPortOnScreen = Rect(0, 0, 500, 1000)
            configuration = context.resources.configuration
            hostInputToken = Binder()
        }
    }

    @Test
    @EnableFlags(android.view.flags.Flags.FLAG_FORWARD_TEXT_SELECTION_TO_SYSTEMUI)
    fun onShow_whenFlagEnabled_instantiatesRemoteSelectionToolbar() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            service.onShow(uid = 1000, showInfo = createShowInfo(), callback = callback)
        }

        val toolbar = service.toolbarCache[1000]
        assertThat(toolbar).isNotNull()
        assertThat(toolbar).isInstanceOf(RemoteSelectionToolbar::class.java)
    }

    @Test
    @DisableFlags(android.view.flags.Flags.FLAG_FORWARD_TEXT_SELECTION_TO_SYSTEMUI)
    fun onShow_whenFlagDisabled_instantiatesRemoteSelectionToolbarLegacy() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            service.onShow(uid = 1000, showInfo = createShowInfo(), callback = callback)
        }

        val toolbar = service.toolbarCache[1000]
        assertThat(toolbar).isNotNull()
        assertThat(toolbar).isInstanceOf(RemoteSelectionToolbarLegacy::class.java)
    }
}
