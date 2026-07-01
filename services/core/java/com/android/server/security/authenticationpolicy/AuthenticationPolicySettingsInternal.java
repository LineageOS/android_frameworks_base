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

package com.android.server.security.authenticationpolicy;

import android.annotation.Hide;
import android.os.UserHandle;

/**
 * Internal interface for accessing AuthenticationPolicyService settings.
 */
@Hide
public interface AuthenticationPolicySettingsInternal {
    /** Gets the cross-device message validity interval in minutes for the given user. */
    int getCrossDeviceMessageValidityIntervalMinutes(UserHandle user);

    /** Sets the cross-device message validity interval in minutes for the given user. */
    void setCrossDeviceMessageValidityIntervalMinutes(UserHandle user, int minutes);

    /** Gets the cross-device last strong authentication interval in minutes for the given user. */
    int getCrossDeviceLastStrongAuthenticationIntervalMinutes(UserHandle user);

    /** Sets the cross-device last strong authentication interval in minutes for the given user. */
    void setCrossDeviceLastStrongAuthenticationIntervalMinutes(UserHandle user, int minutes);

    /** Gets the backup payload for the given user. */
    byte[] getBackupPayload(UserHandle user);

    /** Applies the restored payload for the given user. */
    void applyRestoredPayload(byte[] payload, UserHandle user);
}
