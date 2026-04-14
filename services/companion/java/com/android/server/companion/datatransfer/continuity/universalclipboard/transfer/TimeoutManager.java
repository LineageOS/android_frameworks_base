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

package com.android.server.companion.datatransfer.continuity.universalclipboard.transfer;

import android.annotation.NonNull;
import android.os.Handler;

import java.util.Objects;

/** Manages timeouts for Universal Clipboard data transfers. */
public class TimeoutManager {
    private static final int TRANSFER_TIMEOUT_IN_SECOND = 15;

    private final Handler mHandler;

    public TimeoutManager(@NonNull Handler handler) {
        mHandler = Objects.requireNonNull(handler);
    }

    public void resetTimer(@NonNull String transferId, @NonNull Runnable timeoutAction) {
        Objects.requireNonNull(transferId);
        Objects.requireNonNull(timeoutAction);
        cancelTimer(transferId);

        mHandler.postDelayed(timeoutAction, transferId, TRANSFER_TIMEOUT_IN_SECOND * 1000);
    }

    public void cancelTimer(@NonNull String transferId) {
        Objects.requireNonNull(transferId);
        mHandler.removeCallbacksAndMessages(transferId);
    }
}
