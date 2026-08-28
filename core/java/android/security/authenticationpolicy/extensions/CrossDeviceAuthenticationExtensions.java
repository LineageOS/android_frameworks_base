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

import static android.hardware.biometrics.Flags.agentAuthXdeviceTokenNoCcChecks;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * Specifies the set of protected service extensions, if any, that are required to be verified when
 * parsing a cross-device authentication request.
 *
 * <p>All services that guard access to their functionality via the cross-device authentication
 * framework include a standard set of checks that are always enforced. Services may extend this to
 * implement additional checks by implementing a {@link ProtectedServiceExtensions} or by adding
 * their own logic after calling {@link
 * AuthenticationPolicyManager#parseCrossDeviceAuthenticationRequest(byte[], String, Executor,
 * OutcomeReceiver)} returns a successful result. Using an extensions is typically easier if the
 * logic needs to be evaluated on the sending device when the request is created.
 */
@Hide
public final class CrossDeviceAuthenticationExtensions implements Parcelable {

    private final boolean mRequiresComputerControl;

    private CrossDeviceAuthenticationExtensions(boolean requiresComputerControl) {
        mRequiresComputerControl = requiresComputerControl;
    }

    private CrossDeviceAuthenticationExtensions(Parcel in) {
        mRequiresComputerControl = in.readBoolean();
    }

    /** Returns whether the computer control extension checks are required. */
    public boolean requiresComputerControl() {
        if (agentAuthXdeviceTokenNoCcChecks()) {
            return false;
        }
        return mRequiresComputerControl;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CrossDeviceAuthenticationExtensions that = (CrossDeviceAuthenticationExtensions) o;
        return mRequiresComputerControl == that.mRequiresComputerControl;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mRequiresComputerControl);
    }

    @Override
    public String toString() {
        return "CrossDeviceAuthenticationExtensions{"
                + "requiresComputerControl="
                + mRequiresComputerControl
                + '}';
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeBoolean(mRequiresComputerControl);
    }

    @NonNull
    public static final Creator<CrossDeviceAuthenticationExtensions> CREATOR =
            new Creator<CrossDeviceAuthenticationExtensions>() {
                @Override
                public CrossDeviceAuthenticationExtensions createFromParcel(Parcel in) {
                    return new CrossDeviceAuthenticationExtensions(in);
                }

                @Override
                public CrossDeviceAuthenticationExtensions[] newArray(int size) {
                    return new CrossDeviceAuthenticationExtensions[size];
                }
            };

    /** Builder for {@link CrossDeviceAuthenticationExtensions}. */
    public static final class Builder {
        private boolean mRequiresComputerControl = false;

        public Builder() {}

        /** Sets whether the computer control extension checks are required. */
        @NonNull
        public Builder setRequiresComputerControl(boolean requiresComputerControl) {
            mRequiresComputerControl = requiresComputerControl;
            return this;
        }

        /** Builds the {@link CrossDeviceAuthenticationExtensions} instance. */
        @NonNull
        public CrossDeviceAuthenticationExtensions build() {
            return new CrossDeviceAuthenticationExtensions(mRequiresComputerControl);
        }
    }
}
