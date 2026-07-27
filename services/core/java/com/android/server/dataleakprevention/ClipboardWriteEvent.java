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

package com.android.server.dataleakprevention;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.admin.dataleakprevention.reporting.DataTransferPayload;
import android.content.ClipData;

import com.android.server.dataleakprevention.policymatcher.FastRule;

import java.time.Instant;
import java.util.List;

/** Represents a clipboard write event and its pre-evaluation result. */
final class ClipboardWriteEvent {
    final @UserIdInt int mUserId;
    final @NonNull Instant mEventTime;
    final @NonNull String mSourcePackage;
    final @NonNull List<FastRule> mRules;
    final @NonNull ClipData mClipData;
    private volatile @Nullable DataTransferPayload mPayloadForReporting = null;

    ClipboardWriteEvent(
            @UserIdInt int userId,
            @NonNull Instant eventTime,
            @NonNull String sourcePackage,
            @NonNull List<FastRule> rules,
            @NonNull ClipData clipData) {
        mUserId = userId;
        mEventTime = eventTime;
        mSourcePackage = sourcePackage;
        mRules = rules;
        mClipData = clipData;
    }

    @Nullable
    DataTransferPayload getPayloadForReporting() {
        return mPayloadForReporting;
    }

    void setPayloadForReporting(@NonNull DataTransferPayload payload) {
        mPayloadForReporting = payload;
    }
}
