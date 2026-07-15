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

package android.app.privatecompute;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.privatecompute.flags.Flags;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Exception thrown when an asynchronous Private Compute Sandbox operation fails. */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PCC_AUDITABILITY_UPDATES)
public class PccAuditException extends Exception {
    /** Operation failed due to an unspecified or internal system error. */
    public static final int ERROR_UNKNOWN = 1;

    /** Operation failed because the service or storage is unavailable. */
    public static final int ERROR_UNAVAILABLE = 2;

    @Hide
    @IntDef(
            prefix = {"ERROR_"},
            value = {ERROR_UNKNOWN, ERROR_UNAVAILABLE})
    @Retention(RetentionPolicy.SOURCE)
    public @interface ErrorCode {}

    private final @ErrorCode int mErrorCode;

    /**
     * Creates an exception thrown when an asynchronous Private Compute Sandbox operation fails.
     *
     * @param errorCode The error code associated with this exception.
     * @param message The detail message.
     */
    public PccAuditException(@ErrorCode int errorCode, @Nullable String message) {
        super(message);
        mErrorCode = errorCode;
    }

    /**
     * Creates an exception thrown when an asynchronous Private Compute Sandbox operation fails.
     *
     * @param message The detail message.
     */
    public PccAuditException(@Nullable String message) {
        super(message);
        mErrorCode = ERROR_UNKNOWN;
    }

    /**
     * Creates an exception thrown when an asynchronous Private Compute Sandbox operation fails.
     *
     * @param errorCode The error code associated with this exception.
     * @param message The detail message.
     * @param cause The cause of this exception.
     */
    public PccAuditException(
            @ErrorCode int errorCode, @Nullable String message, @Nullable Throwable cause) {
        super(message, cause);
        mErrorCode = errorCode;
    }

    /** Returns the error code associated with this exception. */
    @ErrorCode
    public int getErrorCode() {
        return mErrorCode;
    }
}
