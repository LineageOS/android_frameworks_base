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

package com.android.extensions.safetyevaluator.events;

import android.annotation.NonNull;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Strongly-typed final {@link SafetyEvent} dispatched when an {@link
 * android.app.AppInteractionSession} update initiated via {@link
 * android.app.AppInteractionSession#update} is being evaluated.
 */
public final class AppInteractionSessionUpdateSafetyEvent extends SafetyEvent
        implements Parcelable {

    @NonNull private final String mCallingPackageName;
    @NonNull private final List<String> mRequestedAdditionalTargetPackages;
    @NonNull private final Bundle mExtras;

    AppInteractionSessionUpdateSafetyEvent(
            @NonNull String eventId,
            long timestampNanos,
            @EventFlags int flags,
            @NonNull String callingPackageName,
            @NonNull List<String> requestedAdditionalTargetPackages,
            @NonNull Bundle extras) {
        super(eventId, timestampNanos, EVENT_TYPE_SESSION_UPDATE, flags);
        this.mCallingPackageName = Objects.requireNonNull(callingPackageName);
        this.mRequestedAdditionalTargetPackages =
                Objects.requireNonNull(requestedAdditionalTargetPackages);
        this.mExtras = Objects.requireNonNull(extras);
    }

    private AppInteractionSessionUpdateSafetyEvent(@NonNull Parcel in) {
        super(in, EVENT_TYPE_SESSION_UPDATE);
        String callingPackageName = in.readString8();
        this.mCallingPackageName = callingPackageName != null ? callingPackageName : "";
        List<String> requestedAdditionalTargetPackages = in.createStringArrayList();
        this.mRequestedAdditionalTargetPackages =
                requestedAdditionalTargetPackages != null
                        ? requestedAdditionalTargetPackages
                        : Collections.emptyList();
        Bundle extras =
                in.readBundle(AppInteractionSessionUpdateSafetyEvent.class.getClassLoader());
        this.mExtras = extras != null ? extras : Bundle.EMPTY;
    }

    static AppInteractionSessionUpdateSafetyEvent createFromParcelBody(@NonNull Parcel in) {
        return new AppInteractionSessionUpdateSafetyEvent(in);
    }

    /** Returns the package name of the caller initiating the session update. */
    @NonNull
    public String getCallingPackageName() {
        return mCallingPackageName;
    }

    /** Returns the requested additional target packages associated with the session update. */
    @NonNull
    public List<String> getRequestedAdditionalTargetPackages() {
        return mRequestedAdditionalTargetPackages;
    }

    /** Returns the extra data associated with the session update. */
    @NonNull
    public Bundle getExtras() {
        return mExtras;
    }

    @Override
    public void close() {}

    @Override
    public int describeContents() {
        return mExtras.describeContents();
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        super.writeToParcel(dest, flags);
        dest.writeString8(mCallingPackageName);
        dest.writeStringList(mRequestedAdditionalTargetPackages);
        dest.writeBundle(mExtras);
    }

    @NonNull
    public static final Parcelable.Creator<AppInteractionSessionUpdateSafetyEvent> CREATOR =
            new Parcelable.Creator<>() {
                @Override
                public AppInteractionSessionUpdateSafetyEvent createFromParcel(Parcel in) {
                    int eventType = in.readInt();
                    if (eventType != EVENT_TYPE_SESSION_UPDATE) {
                        throw new IllegalArgumentException(
                                "Invalid event type for AppInteractionSessionUpdateSafetyEvent: "
                                        + eventType);
                    }
                    return createFromParcelBody(in);
                }

                @Override
                public AppInteractionSessionUpdateSafetyEvent[] newArray(int size) {
                    return new AppInteractionSessionUpdateSafetyEvent[size];
                }
            };

    /** Builder for constructing {@link AppInteractionSessionUpdateSafetyEvent} instances. */
    public static final class Builder extends SafetyEvent.Builder<Builder> {
        @NonNull private final String mCallingPackageName;
        @NonNull private final List<String> mRequestedAdditionalTargetPackages;
        private Bundle mExtras = Bundle.EMPTY;

        /**
         * Constructs a new {@link Builder} with mandatory calling package name and requested
         * additional target packages.
         *
         * @param callingPackageName The package name of the caller initiating the session update.
         * @param requestedAdditionalTargetPackages The list of requested additional target packages
         *     for the session.
         */
        public Builder(
                @NonNull String callingPackageName,
                @NonNull List<String> requestedAdditionalTargetPackages) {
            this.mCallingPackageName = Objects.requireNonNull(callingPackageName);
            this.mRequestedAdditionalTargetPackages =
                    Objects.requireNonNull(requestedAdditionalTargetPackages);
        }

        /** Sets the extra data for this event. */
        @NonNull
        public Builder setExtras(@NonNull Bundle extras) {
            this.mExtras = Objects.requireNonNull(extras);
            return this;
        }

        /** Builds and returns the immutable {@link AppInteractionSessionUpdateSafetyEvent}. */
        @NonNull
        @Override
        public AppInteractionSessionUpdateSafetyEvent build() {
            return new AppInteractionSessionUpdateSafetyEvent(
                    mEventId,
                    mTimestampNanos,
                    mFlags,
                    mCallingPackageName,
                    mRequestedAdditionalTargetPackages,
                    mExtras);
        }
    }
}
