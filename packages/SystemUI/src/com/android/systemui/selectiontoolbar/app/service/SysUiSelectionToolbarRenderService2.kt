/*
 * Copyright (C) 2025 The Android Open Source Project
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

import android.os.IBinder
import android.os.LocaleList
import android.service.selectiontoolbar.SelectionToolbarRenderCallback
import android.service.selectiontoolbar.SelectionToolbarRenderService2
import android.util.IndentingPrintWriter
import android.util.Log
import android.util.Slog
import android.view.selectiontoolbar.ShowInfo
import com.android.systemui.selectiontoolbar.app.ui.SelectionToolbarActionInflater
import com.android.systemui.selectiontoolbar.domain.interactor.SelectionToolbarInteractor
import com.android.systemui.selectiontoolbar.ui.session.SelectionToolbarSession
import com.android.systemui.selectiontoolbar.ui.viewmodel.SelectionToolbarViewModel
import java.io.FileDescriptor
import java.io.PrintWriter
import javax.inject.Inject

open class SysUiSelectionToolbarRenderService2
@Inject
constructor(
    private val interactor: SelectionToolbarInteractor,
    private val viewModelFactory: SelectionToolbarViewModel.Factory,
    private val selectionToolbarActionInflater: SelectionToolbarActionInflater,
) : SelectionToolbarRenderService2() {

    // Map of sessionToken to active session
    private val sessions = mutableMapOf<IBinder, SelectionToolbarSession>()

    override fun onShow(
        client: IBinder,
        uid: Int,
        showInfo: ShowInfo,
        callback: SelectionToolbarRenderCallback,
    ) {
        val existingSession = sessions[client]
        if (existingSession != null) {
            verboseLog("Reshow for existing toolbar for token: $client")
            existingSession.onUpdate(showInfo)
        } else {
            verboseLog("Show new toolbar for token: $client")
            val session =
                SelectionToolbarSession(
                    this,
                    threadHandler,
                    uid,
                    showInfo,
                    callback,
                    ::onPasteAction,
                    interactor,
                    viewModelFactory,
                    selectionToolbarActionInflater,
                )
            sessions[client] = session
        }
    }

    override fun onUpdate(client: IBinder, showInfo: ShowInfo) {
        val session = sessions[client]
        if (session != null) {
            verboseLog("onUpdate() for token: $client")
            session.onUpdate(showInfo)
        }
    }

    override fun onHide(client: IBinder) {
        val session = sessions[client]
        if (session != null) {
            verboseLog("onHide() for token: $client")
            session.onHide()
        }
    }

    override fun onSelectText(
        client: IBinder,
        text: CharSequence,
        start: Int,
        end: Int,
        locales: LocaleList,
    ) {
        verboseLog("onSelectText() for token: $client, text: $text")
        val session = sessions[client]
        if (session != null) {
            session.onSelectText(text, start, end, locales)
        }
    }

    override fun onClearTextSelection(client: IBinder) {
        verboseLog("onClearTextSelection() for token: $client")
        val session = sessions[client]
        if (session != null) {
            session.onClearTextSelection()
        }
    }

    override fun onClose(client: IBinder) {
        verboseLog("onClose() for token: $client")
        removeAndDismissSession(client)
    }

    private fun removeAndDismissSession(client: IBinder) {
        val session = sessions[client]
        if (session != null) {
            session.onDismiss()
            sessions -= client
        }
    }

    override fun dump(fd: FileDescriptor, pw: PrintWriter, args: Array<String>) {
        val ipw = IndentingPrintWriter(pw)
        ipw.print("number selectionToolbar sessions: ")
        ipw.println(sessions.size)
        ipw.increaseIndent()
        sessions.forEach { (token, session) ->
            ipw.print("token: ")
            ipw.println(token)
            ipw.print("uid: ")
            ipw.println(session.hostUid)
            session.dump(ipw)
            ipw.println()
        }
        ipw.decreaseIndent()
    }

    companion object {
        private const val TAG = "SysUiSelectionToolbarRenderService2"

        private val VERBOSE_LOG = Log.isLoggable(TAG, Log.VERBOSE)
        private val WARN_LOG = Log.isLoggable(TAG, Log.WARN)

        private fun verboseLog(message: String) {
            if (VERBOSE_LOG) {
                Slog.v(TAG, message)
            }
        }

        private fun warnLog(message: String) {
            if (WARN_LOG) {
                Slog.w(TAG, message)
            }
        }
    }
}
