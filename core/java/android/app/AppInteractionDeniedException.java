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
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Bundle;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Exception thrown when an app interaction is denied. */
@android.ravenwood.annotation.RavenwoodKeepWholeClass
@FlaggedApi(FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
public class AppInteractionDeniedException extends AppInteractionException {
    /** Unknown reason for denied. */
    public static final int REASON_UNKNOWN = 0;

    /**
     * User denied the interaction.
     *
     * <p>This means that the user was shown a dialog and explicitly denied the access.
     */
    public static final int REASON_USER_DENIED = 1;

    /**
     * Auto denied the interaction.
     *
     * <p>This means that the user was not shown a dialog and the interaction was denied by the
     * system automatically. This could happen because the user has previously denied the interaction
     * already.
     */
    public static final int REASON_AUTO_DENIED = 2;

    @IntDef(
            prefix = {"REASON_"},
            value = {
                REASON_UNKNOWN,
                REASON_USER_DENIED,
                REASON_AUTO_DENIED,
            })
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface Reason {}

    private final int mReason;

    /**
     * Constructor for {@link AppInteractionDeniedException}.
     *
     * @param message The error message.
     * @param reason The reason for interaction denied.
     */
    public AppInteractionDeniedException(
            @Nullable String message, @Reason int reason) {
        super(message);
        mReason = reason;
    }

    /**
     * Constructor for {@link AppInteractionDeniedException}.
     *
     * @param message The error message.
     * @param reason The reason for interaction denied.
     * @param extras Additional metadata.
     */
    public AppInteractionDeniedException(
            @Nullable String message, @Reason int reason, @NonNull Bundle extras) {
        super(message, extras);
        mReason = reason;
    }

    /**
     * Returns the reason for interaction denied.
     *
     * @return The reason for interaction denied.
     */
    public @Reason int getReason() {
        return mReason;
    }
}
