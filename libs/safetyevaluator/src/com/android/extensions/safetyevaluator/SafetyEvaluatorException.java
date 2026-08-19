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

package com.android.extensions.safetyevaluator;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.Nullable;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Exception thrown when a safety evaluation pipeline failure occurs before a policy decision can be
 * produced.
 */
public class SafetyEvaluatorException extends Exception {

    /** Unspecified error code. */
    public static final int ERROR_UNSPECIFIED = 0;

    /** The safety evaluator host service is unavailable, missing, or unbound. */
    public static final int ERROR_EVALUATOR_UNAVAILABLE = 1;

    /**
     * The safety evaluator host failed to return an evaluation verdict within the timeout window.
     */
    public static final int ERROR_EVALUATOR_TIMEOUT = 2;

    /** An internal system server error or IPC failure occurred. */
    public static final int ERROR_INTERNAL = 3;

    /** The safety evaluation request was cancelled by the caller or framework before completion. */
    public static final int ERROR_CANCELLED = 4;

    @IntDef(
            prefix = "ERROR_",
            value = {
                ERROR_UNSPECIFIED,
                ERROR_EVALUATOR_UNAVAILABLE,
                ERROR_EVALUATOR_TIMEOUT,
                ERROR_INTERNAL,
                ERROR_CANCELLED,
            })
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface ErrorCode {}

    private final int mErrorCode;

    /**
     * Constructs a new {@link SafetyEvaluatorException} with an error code and detail message.
     *
     * @param errorCode The {@link ErrorCode} representing the failure reason.
     * @param message Detailed error description.
     */
    @Hide
    public SafetyEvaluatorException(@ErrorCode int errorCode, @Nullable String message) {
        super(message);
        mErrorCode = errorCode;
    }

    /**
     * Constructs a new {@link SafetyEvaluatorException} with an error code, message, and cause.
     *
     * @param errorCode The {@link ErrorCode} representing the failure reason.
     * @param message Detailed error description.
     * @param cause Underlying exception cause.
     */
    @Hide
    public SafetyEvaluatorException(
            @ErrorCode int errorCode, @Nullable String message, @Nullable Throwable cause) {
        super(message, cause);
        mErrorCode = errorCode;
    }

    /**
     * Returns the specific {@link ErrorCode} associated with this safety evaluation exception.
     *
     * @return The integer error code.
     */
    @ErrorCode
    public int getErrorCode() {
        return mErrorCode;
    }
}
