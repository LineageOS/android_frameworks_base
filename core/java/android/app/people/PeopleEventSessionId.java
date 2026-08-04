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

import android.annotation.CurrentTimeMillisLong;
import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.people.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/** A composite identifier for grouping user events on people inference result {@link Entity}s. */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
public final class PeopleEventSessionId implements Parcelable {
    @NonNull private final String mId;
    @CurrentTimeMillisLong private final long mInferenceTimeMillis;

    /**
     * Creates a new {@link PeopleEventSessionId} corresponding to a {@link ListTopPeopleResponse}.
     *
     * @param id The ID of the event session.
     * @param response The {@link ListTopPeopleResponse} to create the event session ID for.
     */
    public PeopleEventSessionId(@NonNull String id, @NonNull ListTopPeopleResponse response) {
        this.mId = checkNotNull(id, "Session ID cannot be null");
        this.mInferenceTimeMillis = response.getRequestTimeMillis();
    }

    /**
     * Creates a new {@link PeopleEventSessionId} corresponding to a {@link GetPeopleByIdResponse}.
     *
     * @param id The ID of the event session.
     * @param response The {@link GetPeopleByIdResponse} to create the event session ID for.
     */
    public PeopleEventSessionId(@NonNull String id, @NonNull GetPeopleByIdResponse response) {
        this.mId = checkNotNull(id, "Session ID cannot be null");
        this.mInferenceTimeMillis = response.getRequestTimeMillis();
    }

    private PeopleEventSessionId(@NonNull Parcel in) {
        this.mId = in.readString8();
        this.mInferenceTimeMillis = in.readLong();
    }

    /** Returns the ID of this event session. */
    @NonNull
    public String getId() {
        return mId;
    }

    /**
     * Returns the time in milliseconds when the inference was done. This serves as a version
     * identifier of API results for corresponding event sessions to be mapped to.
     */
    @CurrentTimeMillisLong
    public long getInferenceTimeMillis() {
        return mInferenceTimeMillis;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o != null && o instanceof PeopleEventSessionId other) {
            return Objects.equals(mId, other.mId)
                    && mInferenceTimeMillis == other.mInferenceTimeMillis;
        }
        return false;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mId, mInferenceTimeMillis);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString8(mId);
        dest.writeLong(mInferenceTimeMillis);
    }

    @NonNull
    public static final Parcelable.Creator<PeopleEventSessionId> CREATOR =
            new Parcelable.Creator<PeopleEventSessionId>() {
                @Override
                public PeopleEventSessionId createFromParcel(@NonNull Parcel in) {
                    return new PeopleEventSessionId(in);
                }

                @Override
                public PeopleEventSessionId[] newArray(int size) {
                    return new PeopleEventSessionId[size];
                }
            };
}
