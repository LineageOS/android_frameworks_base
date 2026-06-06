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

package com.android.server.companion.datatransfer.continuity.universalclipboard;

import android.content.Context;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.android.server.UiThread;

import java.util.Objects;

/** Class for presenting toast messages. */
public class ToastPresenter {
    private final Context mContext;

    public ToastPresenter(@NonNull Context context) {
        mContext = Objects.requireNonNull(context);
    }

    /** Shows a toast message. */
    public void showToast(@NonNull CharSequence message) {
        UiThread.getHandler()
                .post(() -> Toast.makeText(mContext, message, Toast.LENGTH_LONG).show());
    }
}
