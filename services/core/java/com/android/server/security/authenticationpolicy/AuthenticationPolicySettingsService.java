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
import android.content.Context;
import android.os.PersistableBundle;
import android.os.UserHandle;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.SystemService.TargetUser;
import android.annotation.NonNull;
import static com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsStore.DEFAULT_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES;
import static com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsStore.DEFAULT_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES;
import static com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsStore.KEY_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES;
import static com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsStore.KEY_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES;

/**
 * Service that manages AuthenticationPolicyService related settings.
 */
@Hide
public class AuthenticationPolicySettingsService extends SystemService
        implements AuthenticationPolicySettingsInternal {
    private final AuthenticationPolicySettingsStore mStore;

    public AuthenticationPolicySettingsService(@NonNull Context context) {
        super(context);

        mStore = new AuthenticationPolicySettingsStore();
    }

    @VisibleForTesting
    AuthenticationPolicySettingsService(@NonNull Context context,
            @NonNull AuthenticationPolicySettingsStore store) {
        super(context);

        mStore = store;
    }

    @Override
    public void onStart() {
        LocalServices.addService(AuthenticationPolicySettingsInternal.class, this);
    }

    @Override
    public void onUserStarting(@NonNull TargetUser user) {
        mStore.preloadData(user.getUserIdentifier());
    }

    @Override
    public int getCrossDeviceMessageValidityIntervalMinutes(UserHandle user) {
        return mStore.readData(user.getIdentifier()).getInt(
                KEY_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES,
                DEFAULT_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES);
    }

    @Override
    public void setCrossDeviceMessageValidityIntervalMinutes(UserHandle user, int minutes) {
        final int userId = user.getIdentifier();
        final PersistableBundle bundle = mStore.readData(userId);
        bundle.putInt(KEY_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES, minutes);
        mStore.writeData(userId, bundle);
    }

    @Override
    public int getCrossDeviceLastStrongAuthenticationIntervalMinutes(UserHandle user) {
        return mStore.readData(user.getIdentifier()).getInt(
                KEY_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES,
                DEFAULT_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES);
    }

    @Override
    public void setCrossDeviceLastStrongAuthenticationIntervalMinutes(
            UserHandle user, int minutes) {
        final int userId = user.getIdentifier();
        final PersistableBundle bundle = mStore.readData(userId);
        bundle.putInt(KEY_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES, minutes);
        mStore.writeData(userId, bundle);
    }

    @Override
    public byte[] getBackupPayload(UserHandle user) {
        return mStore.getBackupPayload(user.getIdentifier());
    }

    @Override
    public void applyRestoredPayload(byte[] payload, UserHandle user) {
        mStore.restoreFromPayload(user.getIdentifier(), payload);
    }
}
