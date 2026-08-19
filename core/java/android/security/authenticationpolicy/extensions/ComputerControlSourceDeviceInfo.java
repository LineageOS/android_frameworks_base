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

package android.security.authenticationpolicy.extensions;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/** Represents evaluation results for the ComputerControl extension on the originating device. */
@Hide
// LINT.IfChange
public final class ComputerControlSourceDeviceInfo implements Parcelable {
    private final boolean mAllowsComputerControl;
    @Nullable private final String mErrorMessage;

    private ComputerControlSourceDeviceInfo(
            boolean allowsComputerControl, @Nullable String errorMessage) {
        mAllowsComputerControl = allowsComputerControl;
        mErrorMessage = errorMessage;
    }

    private ComputerControlSourceDeviceInfo(@NonNull Parcel in) {
        mAllowsComputerControl = in.readBoolean();
        mErrorMessage = in.readString();
    }

    /** Returns whether computer control is allowed. */
    public boolean allowsComputerControl() {
        return mAllowsComputerControl;
    }

    /** Returns the error message explaining why computer control was not allowed, if any. */
    @Nullable
    public String getErrorMessage() {
        return mErrorMessage;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ComputerControlSourceDeviceInfo that = (ComputerControlSourceDeviceInfo) o;
        return mAllowsComputerControl == that.mAllowsComputerControl
                && Objects.equals(mErrorMessage, that.mErrorMessage);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mAllowsComputerControl, mErrorMessage);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeBoolean(mAllowsComputerControl);
        dest.writeString(mErrorMessage);
    }

    @NonNull
    public static final Creator<ComputerControlSourceDeviceInfo> CREATOR =
            new Creator<ComputerControlSourceDeviceInfo>() {
                @Override
                public ComputerControlSourceDeviceInfo createFromParcel(Parcel in) {
                    return new ComputerControlSourceDeviceInfo(in);
                }

                @Override
                public ComputerControlSourceDeviceInfo[] newArray(int size) {
                    return new ComputerControlSourceDeviceInfo[size];
                }
            };

    /** Builder for {@link ComputerControlSourceDeviceInfo}. */
    public static final class Builder {
        private boolean mAllowsComputerControl = false;
        @Nullable private String mErrorMessage = null;

        public Builder() {}

        /** Sets whether computer control is allowed. */
        @NonNull
        public Builder setAllowsComputerControl(boolean allowsComputerControl) {
            mAllowsComputerControl = allowsComputerControl;
            if (allowsComputerControl) {
                mErrorMessage = null;
            }
            return this;
        }

        /** Sets the error message explaining why computer control is not allowed. */
        @NonNull
        public Builder setErrorMessage(@Nullable String errorMessage) {
            if (errorMessage != null) {
                mAllowsComputerControl = false;
            }
            mErrorMessage = errorMessage;
            return this;
        }

        /** Builds the {@link ComputerControlSourceDeviceInfo} instance. */
        @NonNull
        public ComputerControlSourceDeviceInfo build() {
            return new ComputerControlSourceDeviceInfo(mAllowsComputerControl, mErrorMessage);
        }
    }
}
// LINT.ThenChange(/core/proto/android/server/cross_device_authenticated_payload.proto)
