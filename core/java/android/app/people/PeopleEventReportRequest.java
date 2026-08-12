/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.people;

import static com.android.internal.util.Preconditions.checkNotNull;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.people.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Request for reporting a list of {@link PeopleEvent}s in an event session identified by {@link
 * PeopleEventSessionId}.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
public final class PeopleEventReportRequest implements Parcelable {
    @NonNull private final PeopleEventSessionId mSessionId;
    @NonNull private final List<PeopleEvent> mEvents;

    private PeopleEventReportRequest(@NonNull Builder builder) {
        this.mSessionId = builder.mSessionId;
        this.mEvents = builder.mEvents;
    }

    private PeopleEventReportRequest(@NonNull Parcel in) {
        this.mSessionId =
                checkNotNull(
                        in.readTypedObject(PeopleEventSessionId.CREATOR),
                        "Session ID cannot be null");
        this.mEvents =
                ParcelUtils.readTypedList(
                        in, /* depth= */ 0, (d, p) -> PeopleEvent.CREATOR.createFromParcel(p));
    }

    /** Returns the {@link PeopleEventSessionId} of this event report request. */
    @NonNull
    public PeopleEventSessionId getSessionId() {
        return mSessionId;
    }

    /** Returns the {@link PeopleEvent}s to be reported for this session. */
    @NonNull
    public List<PeopleEvent> getEvents() {
        return mEvents;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o != null && o instanceof PeopleEventReportRequest other) {
            return Objects.equals(mSessionId, other.mSessionId)
                    && Objects.equals(mEvents, other.mEvents);
        }
        return false;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mSessionId, mEvents);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mSessionId, flags);
        dest.writeTypedList(mEvents, flags);
    }

    @NonNull
    public static final Parcelable.Creator<PeopleEventReportRequest> CREATOR =
            new Parcelable.Creator<PeopleEventReportRequest>() {
                @Override
                public PeopleEventReportRequest createFromParcel(@NonNull Parcel in) {
                    return new PeopleEventReportRequest(in);
                }

                @Override
                public PeopleEventReportRequest[] newArray(int size) {
                    return new PeopleEventReportRequest[size];
                }
            };

    /** Builder for {@link PeopleEventReportRequest}. */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
    public static final class Builder {
        @NonNull private final PeopleEventSessionId mSessionId;
        @NonNull private List<PeopleEvent> mEvents = Collections.emptyList();

        /**
         * Creates a new {@link Builder} for constructing a {@link PeopleEventReportRequest}.
         *
         * @param sessionId The {@link PeopleEventSessionId} of the event session.
         */
        public Builder(@NonNull PeopleEventSessionId sessionId) {
            mSessionId = checkNotNull(sessionId, "Session ID cannot be null");
        }

        /**
         * Sets the events to be reported for this session.
         *
         * @param events The events to be reported.
         * @return The {@link Builder} for chaining.
         */
        @NonNull
        public Builder setEvents(@NonNull List<PeopleEvent> events) {
            mEvents = checkNotNull(events, "Events cannot be null");
            return this;
        }

        /**
         * Builds the {@link PeopleEventReportRequest}.
         *
         * @return The {@link PeopleEventReportRequest} built from this {@link Builder}.
         */
        @NonNull
        public PeopleEventReportRequest build() {
            return new PeopleEventReportRequest(this);
        }
    }
}
