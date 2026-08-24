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
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Strongly-typed final {@link SafetyEvent} dispatched when an AppFunction execution response is
 * received from {@link android.app.appfunctions.AppFunctionManager#executeAppFunction} and
 * requires safety evaluation before being delivered to the caller.
 */
public final class ExecuteAppFunctionResponseSafetyEvent extends SafetyEvent implements Parcelable {

    @NonNull private final String mCallingPackageName;
    @NonNull private final String mTargetPackageName;
    @NonNull private final ExecuteAppFunctionResponse mExecuteAppFunctionResponse;

    ExecuteAppFunctionResponseSafetyEvent(
            @NonNull String eventId,
            long timestampNanos,
            @EventFlags int flags,
            @NonNull String callingPackageName,
            @NonNull String targetPackageName,
            @NonNull ExecuteAppFunctionResponse executeAppFunctionResponse) {
        super(eventId, timestampNanos, EVENT_TYPE_APP_FUNCTION_EXECUTE_RESPONSE, flags);
        this.mCallingPackageName = Objects.requireNonNull(callingPackageName);
        this.mTargetPackageName = Objects.requireNonNull(targetPackageName);
        this.mExecuteAppFunctionResponse =
                Objects.requireNonNull(executeAppFunctionResponse);
    }

    private ExecuteAppFunctionResponseSafetyEvent(@NonNull Parcel in) {
        super(in, EVENT_TYPE_APP_FUNCTION_EXECUTE_RESPONSE);
        String callingPackageName = in.readString8();
        this.mCallingPackageName = callingPackageName != null ? callingPackageName : "";
        String targetPackageName = in.readString8();
        this.mTargetPackageName = targetPackageName != null ? targetPackageName : "";
        this.mExecuteAppFunctionResponse =
                Objects.requireNonNull(in.readTypedObject(ExecuteAppFunctionResponse.CREATOR));
    }

    static ExecuteAppFunctionResponseSafetyEvent createFromParcelBody(@NonNull Parcel in) {
        return new ExecuteAppFunctionResponseSafetyEvent(in);
    }

    /** Returns the package name of the caller receiving the AppFunction execution response. */
    @NonNull
    public String getCallingPackageName() {
        return mCallingPackageName;
    }

    /** Returns the package name of the target providing the AppFunction execution response. */
    @NonNull
    public String getTargetPackageName() {
        return mTargetPackageName;
    }

    /** Returns the {@link ExecuteAppFunctionResponse} for the AppFunction execution. */
    @NonNull
    public ExecuteAppFunctionResponse getExecuteAppFunctionResponse() {
        return mExecuteAppFunctionResponse;
    }

    @Override
    public void close() {}

    @Override
    public int describeContents() {
        return mExecuteAppFunctionResponse.describeContents();
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        super.writeToParcel(dest, flags);
        dest.writeString8(mCallingPackageName);
        dest.writeString8(mTargetPackageName);
        dest.writeTypedObject(mExecuteAppFunctionResponse, flags);
    }

    @NonNull
    public static final Parcelable.Creator<ExecuteAppFunctionResponseSafetyEvent> CREATOR =
            new Parcelable.Creator<>() {
                @Override
                public ExecuteAppFunctionResponseSafetyEvent createFromParcel(Parcel in) {
                    int eventType = in.readInt();
                    if (eventType != EVENT_TYPE_APP_FUNCTION_EXECUTE_RESPONSE) {
                        throw new IllegalArgumentException(
                                "Invalid event type for ExecuteAppFunctionResponseSafetyEvent: "
                                        + eventType);
                    }
                    return createFromParcelBody(in);
                }

                @Override
                public ExecuteAppFunctionResponseSafetyEvent[] newArray(int size) {
                    return new ExecuteAppFunctionResponseSafetyEvent[size];
                }
            };

    /** Builder for constructing {@link ExecuteAppFunctionResponseSafetyEvent} instances. */
    public static final class Builder extends SafetyEvent.Builder<Builder> {
        @NonNull private final String mCallingPackageName;
        @NonNull private final String mTargetPackageName;
        @NonNull private final ExecuteAppFunctionResponse mExecuteAppFunctionResponse;

        /**
         * Creates a new {@link Builder} with mandatory calling package name, target package name,
         * and {@link ExecuteAppFunctionResponse}.
         *
         * @param callingPackageName The package name of the caller receiving the execution
         *     response.
         * @param targetPackageName The package name of the target providing the execution response.
         * @param executeAppFunctionResponse The response from executing the app function.
         */
        public Builder(
                @NonNull String callingPackageName,
                @NonNull String targetPackageName,
                @NonNull ExecuteAppFunctionResponse executeAppFunctionResponse) {
            this.mCallingPackageName = Objects.requireNonNull(callingPackageName);
            this.mTargetPackageName = Objects.requireNonNull(targetPackageName);
            this.mExecuteAppFunctionResponse =
                    Objects.requireNonNull(executeAppFunctionResponse);
        }

        /** Builds and returns the immutable {@link ExecuteAppFunctionResponseSafetyEvent}. */
        @NonNull
        @Override
        public ExecuteAppFunctionResponseSafetyEvent build() {
            return new ExecuteAppFunctionResponseSafetyEvent(
                    mEventId,
                    mTimestampNanos,
                    mFlags,
                    mCallingPackageName,
                    mTargetPackageName,
                    mExecuteAppFunctionResponse);
        }
    }
}
