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

package com.android.systemui.selectiontoolbar.ui.session

import android.graphics.Rect
import android.os.Binder
import android.os.Handler
import android.os.Looper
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
import com.android.systemui.selectiontoolbar.app.ui.SelectionToolbarActionInflaterImpl
import com.android.systemui.selectiontoolbar.domain.interactor.SelectionToolbarInteractor
import com.android.systemui.selectiontoolbar.ui.viewmodel.SelectionToolbarViewModel
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
@SmallTest
class SelectionToolbarSessionTest : SysuiTestCase() {

    @get:Rule val setFlagsRule = SetFlagsRule()

    @Mock private lateinit var interactor: SelectionToolbarInteractor
    @Mock private lateinit var viewModelFactory: SelectionToolbarViewModel.Factory
    @Mock private lateinit var viewModel: SelectionToolbarViewModel
    @Mock private lateinit var callbackWrapper: SelectionToolbarRenderCallback
    private val selectionToolbarActionInflater = SelectionToolbarActionInflaterImpl()

    private lateinit var uiHandler: Handler

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        uiHandler = Handler(Looper.getMainLooper())
        whenever(viewModelFactory.create(any())).thenReturn(viewModel)
        whenever(viewModel.showInfo).thenReturn(emptyFlow())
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
    fun init_whenFlagEnabled_instantiatesRemoteSelectionToolbar() {
        var session: SelectionToolbarSession? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            session =
                SelectionToolbarSession(
                    context = context,
                    uiHandler = uiHandler,
                    hostUid = 1000,
                    showInfo = createShowInfo(),
                    callbackWrapper = callbackWrapper,
                    onPasteAction = {},
                    selectionToolbarActionInflater = selectionToolbarActionInflater,
                    interactor = interactor,
                    viewModelFactory = viewModelFactory,
                )
        }

        assertThat(session!!.toolbar).isInstanceOf(RemoteSelectionToolbar::class.java)
    }

    @Test
    @DisableFlags(android.view.flags.Flags.FLAG_FORWARD_TEXT_SELECTION_TO_SYSTEMUI)
    fun init_whenFlagDisabled_instantiatesRemoteSelectionToolbarLegacy() {
        var session: SelectionToolbarSession? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            session =
                SelectionToolbarSession(
                    context = context,
                    uiHandler = uiHandler,
                    hostUid = 1000,
                    showInfo = createShowInfo(),
                    callbackWrapper = callbackWrapper,
                    onPasteAction = {},
                    selectionToolbarActionInflater = selectionToolbarActionInflater,
                    interactor = interactor,
                    viewModelFactory = viewModelFactory,
                )
        }

        assertThat(session!!.toolbar).isInstanceOf(RemoteSelectionToolbarLegacy::class.java)
    }
}
