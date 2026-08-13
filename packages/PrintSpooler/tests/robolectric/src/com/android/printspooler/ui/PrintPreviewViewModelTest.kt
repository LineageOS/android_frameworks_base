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

import android.app.Application
import android.os.IBinder
import android.os.Looper
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.print.IPrintDocumentAdapter
import android.print.PrintDocumentInfo
import androidx.lifecycle.ViewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.printspooler.flags.Flags
import com.android.printspooler.model.MutexFileProvider
import com.android.printspooler.model.RemotePrintDocument
import com.android.printspooler.model.RemotePrintDocument.RemotePrintDocumentInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

@RunWith(AndroidJUnit4::class)
@EnableFlags(Flags.FLAG_NEW_PRINT_PREVIEW)
class PrintPreviewViewModelTest {

    @get:Rule val setFlagsRule = SetFlagsRule()
    private lateinit var viewModel: PrintPreviewViewModel

    private val mockApplication: Application = mock(Application::class.java)
    private val mockAdapter: IPrintDocumentAdapter = mock(IPrintDocumentAdapter::class.java)
    private val mockBinder: IBinder = mock(IBinder::class.java)
    private val fileProvider: MutexFileProvider =
        MutexFileProvider(java.io.File.createTempFile("test_print_spooler", ".pdf"))
    private val mockDeathObserver: RemotePrintDocument.RemoteAdapterDeathObserver =
        mock(RemotePrintDocument.RemoteAdapterDeathObserver::class.java)

    @Before
    fun setup() {
        `when`(mockApplication.mainLooper).thenReturn(Looper.getMainLooper())
        `when`(mockAdapter.asBinder()).thenReturn(mockBinder)
        viewModel =
            PrintPreviewViewModel(mockApplication, mockAdapter, fileProvider, mockDeathObserver)
    }

    @Test
    fun initialState_hasCorrectDefaultValues() {
        val state = viewModel.uiState.value
        assertThat(state.title).isNull()
        assertThat(state.pageCount).isEqualTo(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
    }

    @Test
    fun setDocumentTitle_updatesUiState() {
        viewModel.setDocumentTitle("My Custom PDF")
        val state = viewModel.uiState.value
        assertThat(state.title).isEqualTo("My Custom PDF")
    }

    @Test
    fun factory_createsPrintPreviewViewModel() {
        val factory =
            PrintPreviewViewModel.provideFactory(
                mockApplication,
                mockAdapter,
                fileProvider,
                mockDeathObserver,
            )
        val createdViewModel = factory.create(PrintPreviewViewModel::class.java)

        assertThat(createdViewModel).isNotNull()
        assertThat(createdViewModel).isInstanceOf(PrintPreviewViewModel::class.java)
    }

    @Test
    fun onUpdateCompleted_withValidPageCount_updatesUiState() {
        val documentInfo =
            RemotePrintDocumentInfo().apply {
                info = PrintDocumentInfo.Builder("test.pdf").setPageCount(12).build()
            }

        viewModel.onUpdateCompleted(documentInfo)

        assertThat(viewModel.uiState.value.pageCount).isEqualTo(12)
    }

    @Test
    fun onUpdateCompleted_withNullInfo_setsPageCountUnknown() {
        val documentInfo = RemotePrintDocumentInfo().apply { info = null }

        viewModel.onUpdateCompleted(documentInfo)

        assertThat(viewModel.uiState.value.pageCount)
            .isEqualTo(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
    }

    @Test
    fun ensureDocumentStarted_startsDocumentAndTriggersLayoutOnlyOnce() {
        viewModel.ensureDocumentStarted()
        verify(mockAdapter, times(1)).start()
        verify(mockAdapter, times(1)).layout(any(), any(), any(), any(), anyInt())

        // Call again to simulate activity re-starting
        viewModel.ensureDocumentStarted()
        verify(mockAdapter, times(1)).start()
        verify(mockAdapter, times(1)).layout(any(), any(), any(), any(), anyInt())
    }

    @Test
    fun onCleared_finishesAndDestroysDocument() {
        viewModel.ensureDocumentStarted()

        val clearMethod =
            ViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }
        clearMethod.invoke(viewModel)

        verify(mockAdapter).finish()
        verify(mockBinder).unlinkToDeath(any(), eq(0))
    }
}
