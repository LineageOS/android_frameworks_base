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
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Exception thrown when cross-device authentication fails. */
@SystemApi
@FlaggedApi(FLAG_AGENT_AUTH_XDEVICE_TOKEN)
public final class CrossDeviceAuthenticationException extends Exception implements Parcelable {

    /** @hide */
    @IntDef(prefix = {"ERROR_"}, value = {
            ERROR_UNKNOWN,
            ERROR_DECRYPTION_FAILED,
            ERROR_INVALID_PACKAGE,
            ERROR_INVALID_TIMESTAMP,
            ERROR_SERIALIZATION_FAILED
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface ErrorCode {
    }

    /** Unknown error occurred. */
    public static final int ERROR_UNKNOWN = 0;

    /** Decryption of the payload failed. */
    public static final int ERROR_DECRYPTION_FAILED = 1;

    /** The calling package is invalid or not allowlisted. */
    public static final int ERROR_INVALID_PACKAGE = 2;

    /** The request timestamp is invalid. */
    public static final int ERROR_INVALID_TIMESTAMP = 3;

    /** Serialization or deserialization of the request failed. */
    public static final int ERROR_SERIALIZATION_FAILED = 4;

    @ErrorCode
    private final int mErrorCode;

    public CrossDeviceAuthenticationException(@ErrorCode int errorCode) {
        super("Authentication failed with error code: " + errorCode);
        mErrorCode = errorCode;
    }

    public CrossDeviceAuthenticationException(@ErrorCode int errorCode, @NonNull String message) {
        super(message);
        mErrorCode = errorCode;
    }

    public CrossDeviceAuthenticationException(@ErrorCode int errorCode, @NonNull String message,
            @NonNull Throwable cause) {
        super(message, cause);
        mErrorCode = errorCode;
    }

    private CrossDeviceAuthenticationException(Parcel in) {
        super(in.readString());
        mErrorCode = in.readInt();
    }

    /** Returns the error code associated with this exception. */
    @ErrorCode
    public int getErrorCode() {
        return mErrorCode;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString8(getMessage());
        dest.writeInt(mErrorCode);
    }

    @NonNull
    @FlaggedApi(FLAG_AGENT_AUTH_XDEVICE_TOKEN)
    public static final Creator<CrossDeviceAuthenticationException> CREATOR =
            new Creator<CrossDeviceAuthenticationException>() {
                @Override
                public CrossDeviceAuthenticationException createFromParcel(Parcel in) {
                    return new CrossDeviceAuthenticationException(in);
                }

                @Override
                public CrossDeviceAuthenticationException[] newArray(int size) {
                    return new CrossDeviceAuthenticationException[size];
                }
            };
}
