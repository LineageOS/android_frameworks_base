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

package android.app;

import static android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Bundle;

import java.util.Objects;

/** Exception thrown when an app interaction operation fails. */
@android.ravenwood.annotation.RavenwoodKeepWholeClass
@FlaggedApi(FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
public class AppInteractionException extends Exception {
    @Hide public static final int ERROR_UNKNOWN = 0;
    @Hide public static final int ERROR_ACCESS_DENIED_UNKNOWN = 1;
    @Hide public static final int ERROR_ACCESS_DENIED_USER_DENIED = 2;
    @Hide public static final int ERROR_ACCESS_DENIED_AUTO_DENIED = 3;

    @NonNull
    private final Bundle mExtras;

    /**
     * Creates an {@link AppInteractionException} from the given error code and message.
     *
     * @param errorCode The error code.
     * @param message The error message.
     * @return The {@link AppInteractionException} created from the given error code and message.
     */
    @Hide
    static AppInteractionException create(int errorCode, String message) {
        switch (errorCode) {
            case ERROR_ACCESS_DENIED_UNKNOWN:
                return new AppInteractionDeniedException(
                        message, AppInteractionDeniedException.REASON_UNKNOWN);
            case ERROR_ACCESS_DENIED_USER_DENIED:
                return new AppInteractionDeniedException(
                        message, AppInteractionDeniedException.REASON_USER_DENIED);
            case ERROR_ACCESS_DENIED_AUTO_DENIED:
                return new AppInteractionDeniedException(
                        message, AppInteractionDeniedException.REASON_AUTO_DENIED);
            default:
                return new AppInteractionException(message);
        }
    }

    /**
     * Constructor for {@link AppInteractionException}.
     *
     * @param message The error message.
     */
    AppInteractionException(@Nullable String message) {
        this(message, Bundle.EMPTY);
    }

    /**
     * Constructor for {@link AppInteractionException}.
     *
     * @param message The error message.
     * @param extras Additional metadata.
     */
    AppInteractionException(@Nullable String message, @NonNull Bundle extras) {
        super(message);
        mExtras = Objects.requireNonNull(extras);
    }

    /**
     * Returns the additional metadata for this exception.
     *
     * @return The additional metadata.
     */
    @NonNull
    public Bundle getExtras() {
        return mExtras;
    }
}
