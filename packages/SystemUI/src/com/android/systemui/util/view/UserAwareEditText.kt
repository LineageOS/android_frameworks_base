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

package com.android.systemui.util.view

import android.content.Context
import android.util.AttributeSet
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText

/**
 * [EditText] replacement for SystemUI that supports non-system users
 *
 * Because SystemUI's UI is rendered on user 0, in order to support proper inputs when the current
 * foreground user is not the System user, we need to specify the correct user in the [EditorInfo].
 *
 * This class allows to change the user (before the [EditText] is used), so the proper IME will
 * show.
 */
class UserAwareEditText
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.android.internal.R.attr.editTextStyle,
    defStyleRes: Int = 0,
) : EditText(context, attrs, defStyleAttr, defStyleRes) {
    /** Current user for the needed IME. [context]'s user is used by default. */
    var user = context.user

    override fun onCreateInputConnection(editorInfo: EditorInfo?): InputConnection? {
        return super.onCreateInputConnection(editorInfo).also {
            editorInfo?.targetInputMethodUser = user
        }
    }
}
