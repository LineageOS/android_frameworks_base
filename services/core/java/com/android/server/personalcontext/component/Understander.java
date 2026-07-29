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

package com.android.server.personalcontext.component;
import android.annotation.Hide;
import android.annotation.Nullable;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.service.personalcontext.destination.ContextDestination;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;

import androidx.annotation.NonNull;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Interface to abstract away in-process / service-based refiners.
 */
@Hide
public interface Understander extends Component {
    /** Gets the ComponentName that this component represents. */
    @Nullable
    default ComponentName getComponentName() {
        return null;
    }

    /** Gets a grouping of hints the refiner is interested in. */
    @Nullable
    Set<ContextHint> getInterestedHintClusters(
            @NonNull Set<ContextHint> allContextHints);

    /** Refines hints into more hints. */
    void understand(
            @NonNull Set<ContextHint> inputHints,
            @NonNull Set<ContextDestination> destinations,
            @NonNull UnderstandCallback callback);

    /** Reports an event for logging. */
    void handleEvent(@NonNull String packageName, @NonNull InsightEvent event);

    /** Callback for {@link #understand}. */
    interface UnderstandCallback {
        /** Called when an understander has insights to report. */
        default void accept(UUID componentId, Map<ContextDestination, ContextInsight> insights) {
            accept(componentId, insights, null);
        }

        /**
         * Called when an understander has insights to report with an optional feedback activity.
         */
        void accept(
                UUID componentId,
                Map<ContextDestination, ContextInsight> insights,
                @Nullable PendingIntent feedbackActivity);
    }
}
