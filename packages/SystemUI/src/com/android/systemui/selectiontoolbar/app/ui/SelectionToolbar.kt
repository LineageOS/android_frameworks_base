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

package com.android.systemui.selectiontoolbar.app.ui

import android.os.LocaleList
import android.view.selectiontoolbar.ShowInfo
import java.io.PrintWriter

/** Interface representing a remote text selection toolbar. */
interface SelectionToolbar {
    fun show(showInfo: ShowInfo)

    fun hide(uid: Int)

    fun dismiss(uid: Int)

    fun selectText(text: CharSequence, start: Int, end: Int, locales: LocaleList)

    fun clearTextSelection()

    fun dump(prefix: String, pw: PrintWriter)
}
