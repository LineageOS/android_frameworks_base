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

package com.android.printspooler.ui

import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.printspooler.flags.Flags
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@EnableFlags(Flags.FLAG_NEW_PRINT_PREVIEW)
class PrintPreviewViewModelTest {

    @get:Rule val setFlagsRule = SetFlagsRule()
    private lateinit var viewModel: PrintPreviewViewModel

    @Before
    fun setup() {
        viewModel = PrintPreviewViewModel()
    }

    @Test
    fun initialState_hasCorrectDefaultValues() {
        val state = viewModel.uiState.value
        assertThat(state.title).isNull()
        assertThat(state.pageCount).isEqualTo(0)
    }

    @Test
    fun setDocumentTitle_updatesUiState() {
        viewModel.setDocumentTitle("My Custom PDF")
        val state = viewModel.uiState.value
        assertThat(state.title).isEqualTo("My Custom PDF")
    }

    @Test
    fun factory_createsPrintPreviewViewModel() {
        val createdViewModel =
            PrintPreviewViewModel.Factory.create(
                PrintPreviewViewModel::class.java,
                CreationExtras.Empty,
            )
        assertThat(createdViewModel).isNotNull()
        assertThat(createdViewModel).isInstanceOf(PrintPreviewViewModel::class.java)
    }
}
