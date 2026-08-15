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
import android.os.RemoteException
import android.print.IPrintDocumentAdapter
import android.print.PrintAttributes
import android.print.PrintDocumentInfo
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.android.printspooler.model.MutexFileProvider
import com.android.printspooler.model.RemotePrintDocument
import com.android.printspooler.model.RemotePrintDocument.RemotePrintDocumentInfo
import com.android.printspooler.util.MediaSizeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class PrintPreviewViewModel(
    private val application: Application,
    documentAdapter: IPrintDocumentAdapter,
    fileProvider: MutexFileProvider,
    deathObserver: RemotePrintDocument.RemoteAdapterDeathObserver,
) : ViewModel(), RemotePrintDocument.UpdateResultCallbacks {

    private val _uiState = MutableStateFlow(PrintUiState())
    val uiState: StateFlow<PrintUiState> = _uiState.asStateFlow()

    private val printedDocument =
        RemotePrintDocument(application, documentAdapter, fileProvider, deathObserver, this)

    // Ensures printedDocument.start() is only called once even if multiple visible events occur.
    private var isDocumentStarted = false

    fun ensureDocumentStarted() {
        if (isDocumentStarted || printedDocument.isDestroyed) {
            return
        }

        isDocumentStarted = true
        printedDocument.start()

        // Kick off an initial layout.  For now, use the default media size for the user's locale.
        // TODO(b/532519497): Use the selected printer's attributes once available.
        val defaultMediaSize = MediaSizeUtils.getDefault(application)
        val tempAttributes =
            PrintAttributes.Builder()
                .setMediaSize(defaultMediaSize)
                .setResolution(PrintAttributes.Resolution("300dpi", "300", 300, 300))
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .build()

        printedDocument.update(tempAttributes, null, true)
    }

    // From ViewModel.
    override fun onCleared() {
        super.onCleared()
        if (printedDocument.isDestroyed) {
            return
        }

        if (isDocumentStarted) {
            if (printedDocument.isUpdating) {
                printedDocument.cancel(true)
            }
            try {
                printedDocument.finish()
            } catch (re: RemoteException) {
                // Ignore if remote adapter is already dead or disconnected.
            }
        }
        printedDocument.destroy()
    }

    // From IPrintDocumentAdapter.
    override fun onUpdateCompleted(document: RemotePrintDocumentInfo) {
        val count = document.info?.pageCount ?: PrintDocumentInfo.PAGE_COUNT_UNKNOWN
        _uiState.update { it.copy(pageCount = count) }
    }

    // From IPrintDocumentAdapter.
    override fun onUpdateCanceled() {
        // TODO(b/532519497): Implement when UI for error state is ready.
    }

    // From IPrintDocumentAdapter.
    override fun onUpdateFailed(error: CharSequence?) {
        // TODO(b/532519497): Implement when UI for error state is ready.
    }

    fun setDocumentTitle(title: String) {
        _uiState.update { it.copy(title = title) }
    }

    companion object {
        fun provideFactory(
            application: Application,
            documentAdapter: IPrintDocumentAdapter,
            fileProvider: MutexFileProvider,
            deathObserver: RemotePrintDocument.RemoteAdapterDeathObserver,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return PrintPreviewViewModel(
                        application,
                        documentAdapter,
                        fileProvider,
                        deathObserver,
                    )
                        as T
                }
            }
    }
}
