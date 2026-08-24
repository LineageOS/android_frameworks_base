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
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Strongly-typed final {@link SafetyEvent} dispatched when an AppFunction execution is requested
 * via {@link android.app.appfunctions.AppFunctionManager#executeAppFunction} and requires safety
 * evaluation before the function is executed.
 */
public final class ExecuteAppFunctionRequestSafetyEvent extends SafetyEvent implements Parcelable {

    @NonNull private final String mCallingPackageName;
    @NonNull private final ExecuteAppFunctionRequest mExecuteAppFunctionRequest;

    ExecuteAppFunctionRequestSafetyEvent(
            @NonNull String eventId,
            long timestampNanos,
            @EventFlags int flags,
            @NonNull String callingPackageName,
            @NonNull ExecuteAppFunctionRequest executeAppFunctionRequest) {
        super(eventId, timestampNanos, EVENT_TYPE_APP_FUNCTION_EXECUTE_REQUEST, flags);
        this.mCallingPackageName = Objects.requireNonNull(callingPackageName);
        this.mExecuteAppFunctionRequest =
                Objects.requireNonNull(executeAppFunctionRequest);
    }

    private ExecuteAppFunctionRequestSafetyEvent(@NonNull Parcel in) {
        super(in, EVENT_TYPE_APP_FUNCTION_EXECUTE_REQUEST);
        String callingPackageName = in.readString8();
        this.mCallingPackageName = callingPackageName != null ? callingPackageName : "";
        this.mExecuteAppFunctionRequest =
                Objects.requireNonNull(in.readTypedObject(ExecuteAppFunctionRequest.CREATOR));
    }

    static ExecuteAppFunctionRequestSafetyEvent createFromParcelBody(@NonNull Parcel in) {
        return new ExecuteAppFunctionRequestSafetyEvent(in);
    }

    /** Returns the package name of the caller requesting the AppFunction execution. */
    @NonNull
    public String getCallingPackageName() {
        return mCallingPackageName;
    }

    /** Returns the {@link ExecuteAppFunctionRequest} for the AppFunction execution. */
    @NonNull
    public ExecuteAppFunctionRequest getExecuteAppFunctionRequest() {
        return mExecuteAppFunctionRequest;
    }

    @Override
    public void close() {}

    @Override
    public int describeContents() {
        return mExecuteAppFunctionRequest.describeContents();
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        super.writeToParcel(dest, flags);
        dest.writeString8(mCallingPackageName);
        dest.writeTypedObject(mExecuteAppFunctionRequest, flags);
    }

    @NonNull
    public static final Parcelable.Creator<ExecuteAppFunctionRequestSafetyEvent> CREATOR =
            new Parcelable.Creator<>() {
                @Override
                public ExecuteAppFunctionRequestSafetyEvent createFromParcel(Parcel in) {
                    int eventType = in.readInt();
                    if (eventType != EVENT_TYPE_APP_FUNCTION_EXECUTE_REQUEST) {
                        throw new IllegalArgumentException(
                                "Invalid event type for ExecuteAppFunctionRequestSafetyEvent: "
                                        + eventType);
                    }
                    return createFromParcelBody(in);
                }

                @Override
                public ExecuteAppFunctionRequestSafetyEvent[] newArray(int size) {
                    return new ExecuteAppFunctionRequestSafetyEvent[size];
                }
            };

    /** Builder for constructing {@link ExecuteAppFunctionRequestSafetyEvent} instances. */
    public static final class Builder extends SafetyEvent.Builder<Builder> {
        @NonNull private final String mCallingPackageName;
        @NonNull private final ExecuteAppFunctionRequest mExecuteAppFunctionRequest;

        /**
         * Creates a new {@link Builder} with mandatory calling package name and {@link
         * ExecuteAppFunctionRequest}.
         *
         * @param callingPackageName The package name of the caller requesting the execution.
         * @param executeAppFunctionRequest The request to execute the app function.
         */
        public Builder(
                @NonNull String callingPackageName,
                @NonNull ExecuteAppFunctionRequest executeAppFunctionRequest) {
            this.mCallingPackageName = Objects.requireNonNull(callingPackageName);
            this.mExecuteAppFunctionRequest =
                    Objects.requireNonNull(executeAppFunctionRequest);
        }

        /** Builds and returns the immutable {@link ExecuteAppFunctionRequestSafetyEvent}. */
        @NonNull
        @Override
        public ExecuteAppFunctionRequestSafetyEvent build() {
            return new ExecuteAppFunctionRequestSafetyEvent(
                    mEventId,
                    mTimestampNanos,
                    mFlags,
                    mCallingPackageName,
                    mExecuteAppFunctionRequest);
        }
    }
}
