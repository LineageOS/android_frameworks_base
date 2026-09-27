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

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.PendingIntent;
import android.app.personalcontext.insight.ContextInsight;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.embedded.InsightVisualizerSession;
import android.util.SparseArray;

import java.util.Objects;

/**
 * Result for {@link ContextUnderstanderService#onUnderstand(UnderstandRequest)}.
 *
 * <p>In response to an {@link UnderstandRequest}, the understander can provide a {@link
 * ContextInsight} for each destination specified in {@link UnderstandRequest#getDestinations()},
 * along with a feedback activity that will be invoked when the user provides feedback for an
 * insight.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class UnderstandResult {
    private final UnderstandRequest mRequest;
    private final SparseArray<ContextInsight> mInsightMapping;
    private final @Nullable PendingIntent mFeedbackActivity;
    private final @Nullable InsightVisualizerSession mVisualizerSession;

    private UnderstandResult(@NonNull Builder builder) {
        mRequest = builder.mRequest;
        mInsightMapping = builder.mInsightMapping.clone();
        mFeedbackActivity = builder.mFeedbackActivity;
        mVisualizerSession = builder.mVisualizerSession;
    }

    /** Gets the {@link PendingIntent} that can be used to launch the feedback activity. */
    @Nullable
    public PendingIntent getFeedbackActivity() {
        return mFeedbackActivity;
    }

    /** Gets the response insight for the given destination, if any. */
    @Nullable
    public ContextInsight getResponseForDestination(
            @PersonalContextManager.Destination int destination) {
        return mInsightMapping.get(destination);
    }

    /**
     * Gets the {@link InsightVisualizerSession} to provide interactive visualizations to a client
     * app, if any.
     */
    @Nullable
    public InsightVisualizerSession getVisualizerSession() {
        return mVisualizerSession;
    }

    /** Internal method for getting the insights back out. */
    @Hide
    @NonNull
    SparseArray<ContextInsight> getInsightMapping() {
        return mInsightMapping;
    }

    /** Builder for creating an {@link UnderstandResult}. */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final class Builder {
        private final UnderstandRequest mRequest;
        private final SparseArray<ContextInsight> mInsightMapping = new SparseArray<>();
        private @Nullable PendingIntent mFeedbackActivity;
        private @Nullable InsightVisualizerSession mVisualizerSession;

        /**
         * Creates a new builder for an {@link UnderstandResult} for the given request.
         *
         * @param request the request for which an understand result is being built
         */
        public Builder(@NonNull UnderstandRequest request) {
            mRequest = Objects.requireNonNull(request, "request cannot be null");
        }

        /**
         * Sets the {@link PendingIntent} that can be used to launch the feedback activity.
         *
         * <p>This activity will be used for feedback for all insights or embedded visualizations
         * displayed from this request.
         *
         * @see FeedbackRequest for more information on the request details that will be included on
         *     the intent sent to the feedback activity
         */
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        @NonNull
        public Builder setFeedbackActivity(@Nullable PendingIntent feedbackActivity) {
            mFeedbackActivity = feedbackActivity;
            return this;
        }

        /**
         * Sets the response insight for the given destination.
         *
         * <p>Up to one insight can be provided for each destination.
         *
         * @param destination single destination for which an insight is being provided
         * @param insight generated insight to provide to that destination
         * @return this {@link Builder} instance
         * @throws IllegalArgumentException if an insight was not requested for the given
         *     destination
         */
        @NonNull
        public Builder setResponseForDestination(
                @PersonalContextManager.Destination int destination,
                @NonNull ContextInsight insight) {
            Objects.requireNonNull(insight, "insight cannot be null");
            if ((mRequest.getDestinations() & destination) == 0) {
                throw new IllegalArgumentException("Destination was not requested: " + destination);
            }
            if (Integer.bitCount(destination) != 1) {
                throw new IllegalArgumentException(
                        "Only one destination should be provided: " + destination);
            }
            mInsightMapping.put(destination, insight);
            return this;
        }

        /**
         * Sets an {@link InsightVisualizerSession} to provide interactive visualizations to a
         * client app.
         *
         * <p>This is only allowed when {@link PersonalContextManager#DESTINATION_EMBEDDED} was
         * requested in the {@link UnderstandRequest}.
         *
         * @param session the visualization session to handle requests for this client
         * @return this {@link Builder} instance
         * @throws IllegalArgumentException if {@link PersonalContextManager#DESTINATION_EMBEDDED}
         *     was not requested
         */
        @NonNull
        public Builder setVisualizerSession(@Nullable InsightVisualizerSession session) {
            if ((mRequest.getDestinations() & PersonalContextManager.DESTINATION_EMBEDDED) == 0) {
                throw new IllegalArgumentException(
                        "Embedded destination (DESTINATION_EMBEDDED) was not requested in the"
                                + " UnderstandRequest.");
            }
            mVisualizerSession = session;
            return this;
        }

        /**
         * Builds and returns a new {@link UnderstandResult} instance.
         *
         * @return a new {@link UnderstandResult} instance
         */
        @NonNull
        public UnderstandResult build() {
            return new UnderstandResult(this);
        }
    }
}
