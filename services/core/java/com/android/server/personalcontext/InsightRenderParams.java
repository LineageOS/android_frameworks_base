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

package com.android.server.personalcontext;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.PendingIntent;
import android.service.personalcontext.insight.ContextInsight;

/**
 * Container class grouping a {@link ContextInsight} with its optional feedback
 * {@link PendingIntent}.
 */
public final class InsightRenderParams {
    private final ContextInsight mInsight;
    private final PendingIntent mFeedbackActivity;

    public InsightRenderParams(
            @NonNull ContextInsight insight,
            @Nullable PendingIntent feedbackActivity) {
        mInsight = insight;
        mFeedbackActivity = feedbackActivity;
    }

    /** Returns the {@link ContextInsight}. */
    @NonNull
    public ContextInsight getInsight() {
        return mInsight;
    }

    /** Returns the optional {@link PendingIntent} to launch the feedback activity. */
    @Nullable
    public PendingIntent getFeedbackActivity() {
        return mFeedbackActivity;
    }
}
