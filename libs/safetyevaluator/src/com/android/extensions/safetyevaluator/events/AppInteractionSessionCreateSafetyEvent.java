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
 * android.app.AppInteractionSession} creation initiated via {@link
 * android.app.AppInteractionManager#createSession} is being evaluated.
 */
public final class AppInteractionSessionCreateSafetyEvent extends SafetyEvent
        implements Parcelable {

    @NonNull private final String mCallingPackageName;
    @NonNull private final List<String> mRequestedTargetPackages;
    @NonNull private final Bundle mExtras;

    AppInteractionSessionCreateSafetyEvent(
            @NonNull String eventId,
            long timestampNanos,
            @EventFlags int flags,
            @NonNull String callingPackageName,
            @NonNull List<String> requestedTargetPackages,
            @NonNull Bundle extras) {
        super(eventId, timestampNanos, EVENT_TYPE_SESSION_CREATE, flags);
        this.mCallingPackageName = Objects.requireNonNull(callingPackageName);
        this.mRequestedTargetPackages = Objects.requireNonNull(requestedTargetPackages);
        this.mExtras = Objects.requireNonNull(extras);
    }

    private AppInteractionSessionCreateSafetyEvent(@NonNull Parcel in) {
        super(in, EVENT_TYPE_SESSION_CREATE);
        String callingPackageName = in.readString8();
        this.mCallingPackageName = callingPackageName != null ? callingPackageName : "";
        List<String> requestedTargetPackages = in.createStringArrayList();
        this.mRequestedTargetPackages =
                requestedTargetPackages != null ? requestedTargetPackages : Collections.emptyList();
        Bundle extras =
                in.readBundle(AppInteractionSessionCreateSafetyEvent.class.getClassLoader());
        this.mExtras = extras != null ? extras : Bundle.EMPTY;
    }

    static AppInteractionSessionCreateSafetyEvent createFromParcelBody(@NonNull Parcel in) {
        return new AppInteractionSessionCreateSafetyEvent(in);
    }

    /** Returns the package name of the caller initiating the session creation. */
    @NonNull
    public String getCallingPackageName() {
        return mCallingPackageName;
    }

    /** Returns the requested target packages for the session creation. */
    @NonNull
    public List<String> getRequestedTargetPackages() {
        return mRequestedTargetPackages;
    }

    /** Returns the extra data associated with the session creation. */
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
        dest.writeStringList(mRequestedTargetPackages);
        dest.writeBundle(mExtras);
    }

    @NonNull
    public static final Parcelable.Creator<AppInteractionSessionCreateSafetyEvent> CREATOR =
            new Parcelable.Creator<>() {
                @Override
                public AppInteractionSessionCreateSafetyEvent createFromParcel(Parcel in) {
                    int eventType = in.readInt();
                    if (eventType != EVENT_TYPE_SESSION_CREATE) {
                        throw new IllegalArgumentException(
                                "Invalid event type for AppInteractionSessionCreateSafetyEvent: "
                                        + eventType);
                    }
                    return createFromParcelBody(in);
                }

                @Override
                public AppInteractionSessionCreateSafetyEvent[] newArray(int size) {
                    return new AppInteractionSessionCreateSafetyEvent[size];
                }
            };

    /** Builder for constructing {@link AppInteractionSessionCreateSafetyEvent} instances. */
    public static final class Builder extends SafetyEvent.Builder<Builder> {
        @NonNull private final String mCallingPackageName;
        @NonNull private final List<String> mRequestedTargetPackages;
        private Bundle mExtras = Bundle.EMPTY;

        /**
         * Constructs a new {@link Builder} with mandatory calling package name and requested
         * target packages.
         *
         * @param callingPackageName The package name of the caller initiating the session.
         * @param requestedTargetPackages The list of requested target packages for the session.
         */
        public Builder(
                @NonNull String callingPackageName,
                @NonNull List<String> requestedTargetPackages) {
            this.mCallingPackageName = Objects.requireNonNull(callingPackageName);
            this.mRequestedTargetPackages = Objects.requireNonNull(requestedTargetPackages);
        }

        /** Sets the extra data for this event. */
        @NonNull
        public Builder setExtras(@NonNull Bundle extras) {
            this.mExtras = Objects.requireNonNull(extras);
            return this;
        }

        /** Builds and returns the immutable {@link AppInteractionSessionCreateSafetyEvent}. */
        @NonNull
        @Override
        public AppInteractionSessionCreateSafetyEvent build() {
            return new AppInteractionSessionCreateSafetyEvent(
                    mEventId,
                    mTimestampNanos,
                    mFlags,
                    mCallingPackageName,
                    mRequestedTargetPackages,
                    mExtras);
        }
    }
}
