/*
 * Copyright 2026 The Android Open Source Project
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

package android.service.personalcontext.embedded;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.PendingIntent;
import android.app.personalcontext.understander.FeedbackRequest;
import android.content.Context;
import android.content.Intent;
import android.os.Parcel;
import android.os.Parcelable;
import android.service.personalcontext.Flags;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.ContextInsightWrapper;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.service.personalcontext.understander.UnderstandResult;
import android.widget.RemoteViews;

import java.util.Objects;

/**
 * Class representing interactive actions attached to a view in a visualization generated in {@link
 * InsightVisualizerSession#createRemoteViewsForHints}.
 *
 * <p>Visualizers wanting to add interactivity to the {@link RemoteViews} they produced must use
 * this class. Multiple actions can be run on a single interaction using the {@link Builder}.
 * Actions can be attached to the UI with {@link #attach} or by directly attaching the intent
 * generated from {@link #createIntent} to a view using {@link RemoteViews#setOnClickResponse}.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class VisualizerViewAction implements Parcelable {
    /**
     * Extra key used to store and retrieve the click {@link VisualizerViewAction} inside an {@link
     * Intent}.
     */
    @Hide
    public static final String EXTRA_ON_CLICK_ACTION =
            "android.service.personalcontext.embedded.extra.ON_CLICK_ACTION";

    /**
     * Extra key used to store and retrieve the long-click {@link VisualizerViewAction} inside an
     * {@link Intent}.
     */
    @Hide
    public static final String EXTRA_ON_LONG_CLICK_ACTION =
            "android.service.personalcontext.embedded.extra.ON_LONG_CLICK_ACTION";

    @Nullable private final ContextInsight mEgressInsight;
    @Nullable private final ContextInsight mAttributionInsight;
    @Nullable private final FeedbackRequest mFeedbackRequest;
    private final boolean mShouldCloseSessionOnTriggered;

    private VisualizerViewAction(
            @Nullable ContextInsight egressInsight,
            @Nullable ContextInsight attributionInsight,
            @Nullable FeedbackRequest feedbackRequest,
            boolean shouldCloseSessionOnTriggered) {
        mEgressInsight = egressInsight;
        mAttributionInsight = attributionInsight;
        mFeedbackRequest = feedbackRequest;
        mShouldCloseSessionOnTriggered = shouldCloseSessionOnTriggered;
    }

    /**
     * Attaches the specified short-click and/or long-click actions to the target view inside a
     * {@link RemoteViews} hierarchy.
     *
     * @param context The {@link Context} used to create the underlying {@link PendingIntent}.
     * @param remoteViews The {@link RemoteViews} hierarchy containing the target view.
     * @param viewId The resource ID of the view that should trigger these actions when clicked.
     * @param onClickAction The action to execute when the target view is clicked, or null if none.
     * @param onLongClickAction The action to execute when the target view is long-pressed, or null
     *     if none.
     * @throws IllegalArgumentException if both onClickAction and onLongClickAction are null.
     */
    public static void attach(
            @NonNull Context context,
            @NonNull RemoteViews remoteViews,
            int viewId,
            @Nullable VisualizerViewAction onClickAction,
            @Nullable VisualizerViewAction onLongClickAction) {
        Objects.requireNonNull(context, "context cannot be null");
        Objects.requireNonNull(remoteViews, "remoteViews cannot be null");
        final Intent intent = createIntent(onClickAction, onLongClickAction);
        final PendingIntent pendingIntent =
                PendingIntent.getBroadcast(
                        context,
                        viewId,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        remoteViews.setOnClickPendingIntent(viewId, pendingIntent);
        // Cancel PendingIntent to release resources as we never actually send it.
        pendingIntent.cancel();
        // Fill-in intent is used for collection items and is a no-op otherwise.
        remoteViews.setOnClickFillInIntent(viewId, intent);
    }

    /**
     * Converts the specified actions into an {@link Intent} intended for use with {@link
     * RemoteViews#setOnClickPendingIntent(int, PendingIntent)}.
     *
     * @param onClickAction The action to execute when the target view is clicked, or null if none.
     * @param onLongClickAction The action to execute when the target view is long-pressed, or null
     *     if none.
     * @return An {@link Intent} containing the actions parceled as extras.
     * @throws IllegalArgumentException if both onClickAction and onLongClickAction are null.
     */
    @NonNull
    public static Intent createIntent(
            @Nullable VisualizerViewAction onClickAction,
            @Nullable VisualizerViewAction onLongClickAction) {
        if (onClickAction == null && onLongClickAction == null) {
            throw new IllegalArgumentException(
                    "At least one of onClickAction or onLongClickAction must be non-null.");
        }
        final Intent intent = new Intent();
        if (onClickAction != null) {
            intent.putExtra(EXTRA_ON_CLICK_ACTION, onClickAction);
        }
        if (onLongClickAction != null) {
            intent.putExtra(EXTRA_ON_LONG_CLICK_ACTION, onLongClickAction);
        }
        return intent;
    }

    /**
     * Returns the {@link ContextInsight} configured to be egressed to the client app when
     * triggered, or null if this action does not perform egress.
     */
    @Nullable
    public ContextInsight getEgressInsight() {
        return mEgressInsight;
    }

    /**
     * Returns the {@link ContextInsight} configured to report an attribution event when triggered,
     * or null if this action does not perform attribution.
     */
    @Nullable
    public ContextInsight getAttributionInsight() {
        return mAttributionInsight;
    }

    /**
     * Returns the {@link FeedbackRequest} configured to be provided to the feedback activity when
     * triggered, or null if this action does not perform feedback.
     *
     * <p>When the feedback activity is launched, this {@link FeedbackRequest} is delivered as a
     * Parcelable extra under {@link
     * android.service.personalcontext.PersonalContextManager#EXTRA_FEEDBACK_REQUEST}.
     *
     * @see Builder#setFeedbackRequest(FeedbackRequest)
     */
    @Nullable
    public FeedbackRequest getFeedbackRequest() {
        return mFeedbackRequest;
    }

    /**
     * Returns whether triggering this action will end the visualization session, causing the
     * visualization to stop displaying.
     *
     * <p>The visualizer session will receive the {@link InsightVisualizerSession#close(int)}
     * callback when this action is triggered.
     *
     * @see Builder#setShouldCloseSessionOnTriggered(boolean)
     */
    public boolean shouldCloseSessionOnTriggered() {
        return mShouldCloseSessionOnTriggered;
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        VisualizerViewAction that = (VisualizerViewAction) o;
        return mShouldCloseSessionOnTriggered == that.mShouldCloseSessionOnTriggered
                && Objects.equals(getEgressInsight(), that.getEgressInsight())
                && Objects.equals(getAttributionInsight(), that.getAttributionInsight())
                && Objects.equals(getFeedbackRequest(), that.getFeedbackRequest());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                getEgressInsight(),
                getAttributionInsight(),
                getFeedbackRequest(),
                mShouldCloseSessionOnTriggered);
    }

    @Override
    public String toString() {
        return "VisualizerViewAction{"
                + "mEgressInsight="
                + mEgressInsight
                + ", mAttributionInsight="
                + mAttributionInsight
                + ", mFeedbackRequest="
                + mFeedbackRequest
                + ", mShouldCloseSessionOnTriggered="
                + mShouldCloseSessionOnTriggered
                + '}';
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        if (mEgressInsight != null) {
            dest.writeBoolean(true);
            new ContextInsightWrapper(mEgressInsight).writeToParcel(dest, flags);
        } else {
            dest.writeBoolean(false);
        }
        if (mAttributionInsight != null) {
            dest.writeBoolean(true);
            new ContextInsightWrapper(mAttributionInsight).writeToParcel(dest, flags);
        } else {
            dest.writeBoolean(false);
        }
        if (mFeedbackRequest != null) {
            dest.writeBoolean(true);
            dest.writeParcelable(mFeedbackRequest, flags);
        } else {
            dest.writeBoolean(false);
        }
        dest.writeBoolean(mShouldCloseSessionOnTriggered);
    }

    @NonNull
    public static final Creator<VisualizerViewAction> CREATOR =
            new Creator<>() {
                @Override
                public VisualizerViewAction createFromParcel(@NonNull Parcel source) {
                    final ContextInsight egressInsight =
                            source.readBoolean()
                                    ? ContextInsightWrapper.CREATOR
                                            .createFromParcel(source)
                                            .getContextInsight()
                                    : null;
                    final ContextInsight attributionInsight =
                            source.readBoolean()
                                    ? ContextInsightWrapper.CREATOR
                                            .createFromParcel(source)
                                            .getContextInsight()
                                    : null;
                    final FeedbackRequest feedbackRequest =
                            source.readBoolean()
                                    ? source.readParcelable(
                                            FeedbackRequest.class.getClassLoader(),
                                            FeedbackRequest.class)
                                    : null;
                    final boolean shouldCloseSessionOnTriggered = source.readBoolean();
                    return new VisualizerViewAction(
                            egressInsight,
                            attributionInsight,
                            feedbackRequest,
                            shouldCloseSessionOnTriggered);
                }

                @Override
                public VisualizerViewAction[] newArray(int size) {
                    return new VisualizerViewAction[size];
                }
            };

    /**
     * Builder for creating {@link VisualizerViewAction} instances.
     *
     * <p>At most one action (egress, attribution, or feedback) can be configured. Any action can
     * also optionally close the session when triggered.
     */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    public static final class Builder {
        private ContextInsight mEgressInsight = null;
        private ContextInsight mAttributionInsight = null;
        private FeedbackRequest mFeedbackRequest = null;
        private boolean mShouldCloseSessionOnTriggered = false;

        /** If true, an action has been set on this builder already. */
        private boolean mActionSet = false;

        /**
         * Creates a new {@link Builder} that defaults to not closing the visualization session on
         * trigger.
         */
        public Builder() {}

        /**
         * Configures an action to egress an insight to the client app.
         *
         * <p>This action will also report an insight event to the understander's {@link
         * android.service.personalcontext.understander.ContextUnderstanderService#onHandleEvent}
         * method with event type {@link InsightEvent#EVENT_USER_EGRESS_REQUESTED} when triggered.
         *
         * @param insight The {@link ContextInsight} to egress.
         * @return this {@link Builder} instance.
         */
        @NonNull
        public Builder setEgressInsight(@NonNull ContextInsight insight) {
            if (mActionSet) {
                throw new IllegalStateException("Only one action can be attached.");
            }
            mEgressInsight = Objects.requireNonNull(insight, "insight cannot be null");
            mActionSet = true;
            return this;
        }

        /**
         * Configures an action that starts attribution for the given insight when triggered.
         *
         * <p>This action also reports an insight event to the understander's {@link
         * android.service.personalcontext.understander.ContextUnderstanderService#onHandleEvent}
         * method with event type {@link InsightEvent#EVENT_USER_ATTRIBUTION_REQUESTED} when
         * triggered.
         *
         * @param insight The {@link ContextInsight} for attribution.
         * @return this {@link Builder} instance.
         */
        @NonNull
        public Builder setAttributionInsight(@NonNull ContextInsight insight) {
            if (mActionSet) {
                throw new IllegalStateException("Only one action can be attached.");
            }
            mAttributionInsight = Objects.requireNonNull(insight, "insight cannot be null");
            mActionSet = true;
            return this;
        }

        /**
         * Configures an action to launch the feedback activity when triggered, providing the
         * specified {@link FeedbackRequest}.
         *
         * <p>The visualization session will use the feedback activity provided in same {@link
         * UnderstandResult} that the session was part of, using {@link
         * UnderstandResult.Builder#setFeedbackActivity}. If a feedback activity was not provided,
         * this action will not have any effect.
         *
         * @param feedbackRequest The {@link FeedbackRequest} containing feedback details.
         * @return this {@link Builder} instance.
         */
        @NonNull
        public Builder setFeedbackRequest(@NonNull FeedbackRequest feedbackRequest) {
            if (mActionSet) {
                throw new IllegalStateException("Only one action can be attached.");
            }
            mFeedbackRequest =
                    Objects.requireNonNull(feedbackRequest, "feedbackRequest cannot be null");
            mActionSet = true;
            return this;
        }

        /**
         * Sets whether triggering this action should end the visualization session, causing the
         * visualization to stop displaying.
         *
         * <p>The visualizer session will receive the {@link InsightVisualizerSession#close(int)}
         * callback with reason {@link InsightVisualizerSession#CLOSE_REASON_USER_BUTTON_PRESS} when
         * this action is triggered.
         *
         * @return this {@link Builder} instance.
         */
        @NonNull
        public Builder setShouldCloseSessionOnTriggered(boolean shouldCloseSessionOnTriggered) {
            mShouldCloseSessionOnTriggered = shouldCloseSessionOnTriggered;
            return this;
        }

        /**
         * Builds a new {@link VisualizerViewAction} from this builder's configuration.
         *
         * @throws IllegalStateException if more than one action (egress, attribution, or feedback)
         *     is set, or if no actions and no session closure have been configured.
         */
        @NonNull
        public VisualizerViewAction build() {
            if (!mActionSet && !mShouldCloseSessionOnTriggered) {
                throw new IllegalStateException(
                        "At least one action or session closure must be configured.");
            }
            return new VisualizerViewAction(
                    mEgressInsight,
                    mAttributionInsight,
                    mFeedbackRequest,
                    mShouldCloseSessionOnTriggered);
        }
    }
}
