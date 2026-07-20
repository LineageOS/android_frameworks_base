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
import android.annotation.UserIdInt;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.content.ClipData;
import android.util.Log;

import java.time.Instant;
import java.util.concurrent.Executor;

/** Handles offline background Data Leak Prevention event reporting. */
final class DataLeakPreventionEventReporter {
    private static final String TAG = "DataLeakPreventionEventReporter";

    /** Interface that builds a DataLeakPreventionEvent. */
    @FunctionalInterface
    interface EventBuilder {
        DataLeakPreventionEvent build();
    }

    private final Executor mExecutor;

    DataLeakPreventionEventReporter(@NonNull Executor executor) {
        mExecutor = executor;
    }

    /**
     * Builds and reports a Data Leak Prevention event on the background thread.
     *
     * @param eventBuilder the custom functor to build the DataLeakPreventionEvent
     */
    void buildAndReportEvent(@NonNull EventBuilder eventBuilder) {
        mExecutor.execute(
                () -> {
                    try {
                        DataLeakPreventionEvent event = eventBuilder.build();
                        // TODO: report the event.
                    } catch (Exception e) {
                        Log.e(TAG, "Error reporting Data Leak Prevention event", e);
                    }
                });
    }

    /**
     * Creates an event builder for a clipboard event.
     *
     * @param userId the user ID
     * @param eventTime the eventTime
     * @param rule the rule
     * @param sourcePackage the source package name
     * @param targetPackage the target package name
     * @param clipData the clip data
     * @return the event builder
     */
    static EventBuilder createClipboardEventBuilder(
            @UserIdInt int userId,
            Instant eventTime,
            @NonNull DataLeakPreventionRule rule,
            @NonNull String sourcePackage,
            @NonNull String targetPackage,
            @NonNull ClipData clipData) {
        // TODO: implement this method.
        return () -> null;
    }

    static final class DataLeakPreventionEvent {
        // A place holder for the Data Leak Prevention event.
    }
}
