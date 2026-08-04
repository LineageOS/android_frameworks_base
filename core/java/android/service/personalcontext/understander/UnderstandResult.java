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

package android.service.personalcontext.understander;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.annotation.TestApi;
import android.app.PendingIntent;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.embedded.InsightVisualizerSession;
import android.service.personalcontext.insight.ContextInsight;
import android.util.SparseArray;

/** Result data for {@link ContextUnderstanderService#onUnderstand}. */
@SystemApi
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class UnderstandResult {
    private final UnderstandRequest mRequest;
    private final SparseArray<ContextInsight> mInsightMapping = new SparseArray<>();
    private @Nullable PendingIntent mFeedbackActivity;
    private @Nullable InsightVisualizerSession mVisualizerSession;

    /** Constructs a new {@link UnderstandResult} for the given request. */
    public UnderstandResult(@NonNull UnderstandRequest request) {
        mRequest = request;
    }

    /**
     * Sets the {@link PendingIntent} that can be used to launch the feedback activity.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @NonNull
    public UnderstandResult setFeedbackActivity(@Nullable PendingIntent feedbackActivity) {
        mFeedbackActivity = feedbackActivity;
        return this;
    }

    /**
     * Gets the {@link PendingIntent} that can be used to launch the feedback activity.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @Nullable
    public PendingIntent getFeedbackActivity() {
        return mFeedbackActivity;
    }

    /** Sets the response insight for the given destination. */
    @NonNull
    public UnderstandResult setResponseForDestination(
            @PersonalContextManager.Destination int destination, @NonNull ContextInsight insight) {
        if ((mRequest.getDestinations() & destination) == 0) {
            throw new IllegalArgumentException("Destination was not requested: " + destination);
        }
        mInsightMapping.put(destination, insight);
        return this;
    }

    /**
     * Sets an {@link InsightVisualizerSession} to provide interactive visualizations to a client
     * app.
     *
     * <p>This is only allowed when {@link PersonalContextManager#DESTINATION_EMBEDDED} was
     * requested in the {@link UnderstandRequest}.
     *
     * @param session the visualization session to handle requests for this client
     * @return this {@link UnderstandResult} instance
     * @throws IllegalArgumentException if {@link PersonalContextManager#DESTINATION_EMBEDDED} was
     *     not requested
     */
    @NonNull
    public UnderstandResult setVisualizerSession(@Nullable InsightVisualizerSession session) {
        if ((mRequest.getDestinations() & PersonalContextManager.DESTINATION_EMBEDDED) == 0) {
            throw new IllegalArgumentException(
                    "DESTINATION_EMBEDDED wasn't requested, visualizer session cannot be provided");
        }
        mVisualizerSession = session;
        return this;
    }

    /** Internal method for getting the insights back out. */
    @Hide
    @NonNull
    SparseArray<ContextInsight> getInsightMapping() {
        return mInsightMapping;
    }

    @TestApi
    @Nullable
    public InsightVisualizerSession getVisualizerSession() {
        return mVisualizerSession;
    }
}
