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

package android.security.authenticationpolicy;

import static android.hardware.biometrics.Flags.FLAG_AGENT_AUTH_XDEVICE_TOKEN;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SuppressLint;
import android.annotation.SystemApi;
import android.app.KeyguardManager;
import android.app.role.RoleManager;
import android.companion.DeviceId;
import android.content.pm.SigningDetails;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.UserHandle;
import android.util.ArraySet;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Represents the state of the source (originating) device at the moment a cross-device request
 * was initiated.
 *
 * <p>This message is parsed and verified on the target device, and contains the source device's
 * {@link DeviceId} as recognized by the target device.
 */
@SystemApi
@FlaggedApi(FLAG_AGENT_AUTH_XDEVICE_TOKEN)
public final class CrossDeviceAuthenticatedMessage implements Parcelable {

    private final DeviceId mDeviceId;

    private final boolean mIsDeviceSecure;
    private final boolean mIsDeviceLocked;
    private final Instant mTimestamp;
    private final CallingPackage mCallingPackage;
    private final boolean mCallingPackageIsInForeground;

    /** See {@link CrossDeviceAuthenticatedMessage.Builder}. */
    private CrossDeviceAuthenticatedMessage(@NonNull DeviceId deviceId,
            boolean isDeviceSecure, boolean isDeviceLocked, @NonNull Instant timestamp,
            @NonNull CallingPackage callingPackage, boolean callingPackageIsInForeground) {
        mDeviceId = Objects.requireNonNull(deviceId);
        mIsDeviceSecure = isDeviceSecure;
        mIsDeviceLocked = isDeviceLocked;
        mTimestamp = Objects.requireNonNull(timestamp);
        mCallingPackage = Objects.requireNonNull(callingPackage);
        mCallingPackageIsInForeground = callingPackageIsInForeground;
    }

    private CrossDeviceAuthenticatedMessage(@NonNull Parcel in) {
        mDeviceId = in.readTypedObject(DeviceId.CREATOR);
        mIsDeviceSecure = in.readBoolean();
        mIsDeviceLocked = in.readBoolean();
        mTimestamp = Instant.ofEpochMilli(in.readLong());
        mCallingPackage = in.readTypedObject(CallingPackage.CREATOR);
        mCallingPackageIsInForeground = in.readBoolean();
    }

    /**
     * Returns if the source device has a secure lock screen as defined by
     * {@link KeyguardManager#isDeviceSecure()} for the user associated with this request.
     */
    public boolean isDeviceSecure() {
        return mIsDeviceSecure;
    }

    /**
     * Returns if the source device is currently locked as defined by
     * {@link KeyguardManager#isDeviceLocked()} for the user associated with this request.
     */
    public boolean isDeviceLocked() {
        return mIsDeviceLocked;
    }

    /**
     * Returns the timestamp that this request was created at according to the source device's
     * {@link System#currentTimeMillis()} clock.
     */
    @NonNull
    public Instant getTimestamp() {
        return mTimestamp;
    }

    /**
     * Returns information about the app on the source device that is requesting authentication
     * for some action on a remote device.
     */
    @NonNull
    public CallingPackage getCallingPackage() {
        return mCallingPackage;
    }

    /**
     * Returns if the app on the source device had some visible UI in the foreground at the time
     * of the request.
     */
    public boolean isCallingPackageInForeground() {
        return mCallingPackageIsInForeground;
    }

    /**
     * Returns the {@link DeviceId} of the source (originating) device that initiated the request,
     * as recognized by the local (target) device.
     */
    @NonNull
    public DeviceId getSourceDeviceId() {
        return mDeviceId;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mDeviceId, flags);
        dest.writeBoolean(mIsDeviceSecure);
        dest.writeBoolean(mIsDeviceLocked);
        dest.writeLong(mTimestamp.toEpochMilli());
        dest.writeTypedObject(mCallingPackage, flags);
        dest.writeBoolean(mCallingPackageIsInForeground);
    }

    @NonNull
    public static final Creator<CrossDeviceAuthenticatedMessage> CREATOR =
            new Creator<CrossDeviceAuthenticatedMessage>() {
                @Override
                public CrossDeviceAuthenticatedMessage createFromParcel(Parcel in) {
                    return new CrossDeviceAuthenticatedMessage(in);
                }

                @Override
                public CrossDeviceAuthenticatedMessage[] newArray(int size) {
                    return new CrossDeviceAuthenticatedMessage[size];
                }
            };

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CrossDeviceAuthenticatedMessage that)) return false;
        return mIsDeviceSecure == that.mIsDeviceSecure
                && mIsDeviceLocked == that.mIsDeviceLocked
                && mCallingPackageIsInForeground == that.mCallingPackageIsInForeground
                && Objects.equals(mDeviceId, that.mDeviceId)
                && Objects.equals(mTimestamp, that.mTimestamp)
                && Objects.equals(mCallingPackage, that.mCallingPackage);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mDeviceId, mIsDeviceSecure, mIsDeviceLocked, mTimestamp,
                mCallingPackage, mCallingPackageIsInForeground);
    }

    /**
     * Builder for {@link CrossDeviceAuthenticatedMessage}.
     */
    @FlaggedApi(FLAG_AGENT_AUTH_XDEVICE_TOKEN)
    public static final class Builder {
        private final DeviceId mDeviceId;
        private boolean mIsDeviceSecure;
        private boolean mIsDeviceLocked;
        private Instant mTimestamp = Instant.now();
        private CallingPackage mCallingPackage;
        private boolean mCallingPackageIsInForeground;

        /**
         * Creates a new {@link CrossDeviceAuthenticatedMessage.Builder} with the given
         * {@link DeviceId} of the source (originating) device.
         *
         * @param deviceId The {@link DeviceId} of the source device
         * @return This builder
         */
        public Builder(@NonNull DeviceId deviceId) {
            mDeviceId = Objects.requireNonNull(deviceId);
        }

        /**
         * Sets whether the source device has a secure lockscreen.
         *
         * @param isDeviceSecure {@code true} if the device is secure, {@code false} otherwise
         * @return This builder
         */
        @NonNull
        public Builder setDeviceSecure(boolean isDeviceSecure) {
            mIsDeviceSecure = isDeviceSecure;
            return this;
        }

        /**
         * Sets whether the source device is currently locked.
         *
         * @param isDeviceLocked {@code true} if the device is locked, {@code false} otherwise
         * @return This builder
         */
        @NonNull
        public Builder setDeviceLocked(boolean isDeviceLocked) {
            mIsDeviceLocked = isDeviceLocked;
            return this;
        }

        /**
         * Sets the timestamp this request was created.
         *
         * @param timestamp The creation timestamp
         * @return This builder
         */
        @NonNull
        public Builder setTimestamp(@NonNull Instant timestamp) {
            mTimestamp = Objects.requireNonNull(timestamp);
            return this;
        }

        /**
         * Sets information about the app on the source device that is requesting authentication.
         *
         * @param callingPackage The calling package information
         * @return This builder
         */
        @NonNull
        public Builder setCallingPackage(@NonNull CallingPackage callingPackage) {
            mCallingPackage = Objects.requireNonNull(callingPackage);
            return this;
        }

        /**
         * Sets whether the app on the source device had some visible UI in the foreground.
         *
         * @param callingPackageInForeground {@code true} if the app was in the foreground,
         *                                      {@code false} otherwise
         * @return This builder
         */
        @NonNull
        public Builder setCallingPackageInForeground(boolean callingPackageInForeground) {
            mCallingPackageIsInForeground = callingPackageInForeground;
            return this;
        }

        /**
         * Builds the {@link CrossDeviceAuthenticatedMessage}.
         *
         * @return The built {@link CrossDeviceAuthenticatedMessage}
         */
        @NonNull
        public CrossDeviceAuthenticatedMessage build() {
            return new CrossDeviceAuthenticatedMessage(mDeviceId, mIsDeviceSecure, mIsDeviceLocked,
                    mTimestamp, mCallingPackage, mCallingPackageIsInForeground);
        }
    }

    /**
     * Represents the calling application for a {@link CrossDeviceAuthenticatedMessage}.
     */
    @SystemApi
    @FlaggedApi(FLAG_AGENT_AUTH_XDEVICE_TOKEN)
    public static final class CallingPackage implements Parcelable {
        /**
         * Set of Android roles that are queried and included in {@link CallingPackage}.
         */
        @Hide
        @NonNull
        public static final Set<String> SUPPORTED_ROLES = Set.of(RoleManager.ROLE_ASSISTANT);

        private final String mPackageName;
        private final SigningDetails mSigningDetails;
        private final Set<String> mRoles;
        private final UserHandle mUserHandle;

        /**
         * Creates a new {@link CallingPackage} without signing details.
         *
         * @param packageName The package name of the app
         */
        public CallingPackage(@NonNull String packageName) {
            this(packageName, SigningDetails.UNKNOWN, UserHandle.of(UserHandle.USER_NULL),
                    Collections.emptySet());
        }

        /**
         * Creates a new {@link CallingPackage}.
         *
         * @param packageName The package name of the app
         * @param signingDetails The signing details of the app
         * @param userId The user handle of the calling user on the source device
         */
        @Hide
        public CallingPackage(@NonNull String packageName,
                @NonNull SigningDetails signingDetails,
                @NonNull UserHandle userId) {
            this(packageName, signingDetails, userId, Collections.emptySet());
        }

        /**
         * Creates a new {@link CallingPackage}.
         *
         * @param packageName The package name of the app
         * @param signingDetails The signing details of the app
         * @param userId The id of the calling user on the source device
         * @param roles The Android roles held by the calling package
         */
        @Hide
        public CallingPackage(@NonNull String packageName,
                @NonNull SigningDetails signingDetails,
                @NonNull UserHandle userId,
                @NonNull Set<String> roles) {
            mPackageName = Objects.requireNonNull(packageName);
            mSigningDetails = Objects.requireNonNull(signingDetails);
            mUserHandle = Objects.requireNonNull(userId);
            Objects.requireNonNull(roles);
            final Set<String> filteredRoles = new ArraySet<>();
            for (String role : roles) {
                if (role != null && SUPPORTED_ROLES.contains(role)) {
                    filteredRoles.add(role);
                }
            }
            mRoles = Collections.unmodifiableSet(filteredRoles);
        }

        private CallingPackage(Parcel in) {
            this(Objects.requireNonNull(in.readString8()),
                 Objects.requireNonNull(in.readTypedObject(SigningDetails.CREATOR)),
                 Objects.requireNonNullElse(
                         in.readTypedObject(UserHandle.CREATOR),
                         UserHandle.of(UserHandle.USER_NULL)),
                 new ArraySet<>(Objects.requireNonNull(in.createStringArrayList())));
        }

        /**
         * Returns the package name of the app.
         */
        @NonNull
        public String getPackageName() {
            return mPackageName;
        }

        /**
         * Returns the signing details of the app.
         */
        @Hide
        @NonNull
        public SigningDetails getSigningDetails() {
            return mSigningDetails;
        }

        /**
         * Returns the Android roles held by the calling package.
         *
         * <p>Only roles listed in {@link #SUPPORTED_ROLES} are queried and returned by the
         * platform.
         */
        @Hide
        @NonNull
        public Set<String> getRoles() {
            return mRoles;
        }

        /**
         * Returns the {@link UserHandle} of the user on the source device that initiated the
         * request.
         */
        @Hide
        @NonNull
        public UserHandle getUser() {
            return mUserHandle;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeString8(mPackageName);
            dest.writeTypedObject(mSigningDetails, flags);
            dest.writeTypedObject(mUserHandle, flags);
            dest.writeStringList(new ArrayList<>(mRoles));
        }

        @NonNull
        public static final Creator<CallingPackage> CREATOR = new Creator<CallingPackage>() {
            @Override
            public CallingPackage createFromParcel(Parcel in) {
                return new CallingPackage(in);
            }

            @Override
            public CallingPackage[] newArray(int size) {
                return new CallingPackage[size];
            }
        };

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof CallingPackage that)) return false;
            return Objects.equals(mPackageName, that.mPackageName)
                    && Objects.equals(mSigningDetails, that.mSigningDetails)
                    && Objects.equals(mUserHandle, that.mUserHandle)
                    && Objects.equals(mRoles, that.mRoles);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mPackageName, mSigningDetails, mUserHandle, mRoles);
        }
    }
}
