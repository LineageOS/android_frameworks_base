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

package android.app.personalcontext.insight;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * An insight that provides information for notifications. Each child insight will be attached to
 * the notification as a separate action chip. Child insights will be rendered as a chip on the
 * notification, but {@link ActionableInsight} children will be tappable and perform the provided
 * action when tapped.
 *
 * @see android.service.personalcontext.PersonalContextManager for a description of the personal
 * context service and the role that insights play in it.
 *
 * @see android.service.personalcontext.hint.NotificationHint for information about the notification
 * that this insight will be attached to.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class NotificationInsight extends ContextInsight {
    private static final String KEY_INSIGHTS = "insights";

    private final List<ContextInsight> mInsights;

    /**
     * Internal constructor only for use by {@link ContextInsight#createInsightFromBundle(Bundle)}
     * and {@link Builder}.
     */
    NotificationInsight(
            @NonNull ConstructorParams baseParams,
            @NonNull Bundle bundle) {
        this(
                baseParams,
                ContextInsightWrapper.unwrapList(List.of(
                        bundle.getParcelableArray(KEY_INSIGHTS, ContextInsightWrapper.class))));
    }

    @Hide
    NotificationInsight(
            @NonNull ConstructorParams baseParams, @NonNull List<ContextInsight> insights) {
        super(baseParams);
        mInsights = Collections.unmodifiableList(insights);
    }

    /** Internal constructor only for use by {@link ContextInsight#readFromParcel}. */
    NotificationInsight(
            @NonNull ConstructorParams baseParams,
            @NonNull Parcel src) {
        this(baseParams, readInsightsFromParcel(src));
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags, boolean includeHints) {
        writeInsightsToParcel(mInsights, dest, flags, includeHints);
    }

    @Override
    @InsightType
    int getInsightType() {
        return INSIGHT_TYPE_NOTIFICATION;
    }

    /** Returns the insights inside the list. */
    @NonNull
    public List<ContextInsight> getChildInsights() {
        return mInsights;
    }

    @Override
    @NonNull
    Bundle toBundleImpl(boolean includeHints) {
        final Bundle result = new Bundle();
        result.putParcelableArray(KEY_INSIGHTS,
                ContextInsightWrapper.wrapList(mInsights).toArray(new ContextInsightWrapper[0]));
        return result;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof NotificationInsight that)) return false;
        if (!super.equals(o)) return false;
        return mInsights.equals(that.mInsights);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), mInsights);
    }

    /** Builder for {@link NotificationInsight}. */
    public static final class Builder {
        private final ConstructorParams.Builder mBaseBuilder = new ConstructorParams.Builder();
        private final List<ContextInsight> mInsights = new ArrayList<>();

        /** Adds an insight to the builder's list of insights. */
        @NonNull
        public Builder addChildInsight(@NonNull DisplayInsight insight) {
            mInsights.add(requireNonNull(insight));
            return this;
        }

        /** Adds an insight to the builder's list of insights. */
        @NonNull
        public Builder addChildInsight(@NonNull ActionableInsight insight) {
            mInsights.add(requireNonNull(insight));
            return this;
        }

        /** Sets branding to show the source of this insight. */
        @NonNull
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        public Builder setBranding(@NonNull InsightBranding branding) {
            mBaseBuilder.setBranding(branding);
            return this;
        }

        /** Create and return a new {@link NotificationInsight}. */
        @NonNull
        public NotificationInsight build() {
            return new NotificationInsight(mBaseBuilder.build(), mInsights);
        }
    }
}
