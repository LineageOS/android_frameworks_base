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

package com.android.server.companion.virtual.computercontrol.allowlist;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.provider.DeviceConfig;
import android.util.Pair;
import android.util.Slog;

import java.io.File;

/**
 * Represents a remote allowlist/denylist from DeviceConfig, automatically handles persistence of
 * valid snapshots.
 */
final class DeviceConfigRemoteList extends SignedPackageList {
    private static final String TAG = "ComputerControlDeviceConfigRemoteList";
    private static final String COMPUTER_CONTROL_NAMESPACE = "computer_control";

    private final ValueStorage mStorage;
    private final String mDeviceConfigKey;

    DeviceConfigRemoteList(@NonNull File file, @NonNull String deviceConfigKey) {
        mStorage = new ValueStorage(file);
        mDeviceConfigKey = deviceConfigKey;
    }

    @Override
    void monitor() {
        super.monitor();
        mStorage.monitor();
    }

    /**
     * Updates the list from DeviceConfig or from persisted storage.
     */
    @Override
    void update() {
        final Pair<String, SignedPackages> parsedValueAndSignedPackages = readDeviceConfig();
        if (parsedValueAndSignedPackages != null) {
            if (isSameSignedPackagesObject(parsedValueAndSignedPackages.second)) {
                // If the parsed value is same as what we already have right now,
                // then nothing to do.
                return;
            }
            // Persist the parsed value;
            mStorage.writeValue(parsedValueAndSignedPackages.first);
            // Update the cached value in memory.
            setSignedPackages(parsedValueAndSignedPackages.second);
            return;
        }

        // Read last persisted value, if we didn't find a valid value in DeviceConfig.
        final SignedPackages storedSignedPackages = mStorage.readPersistedValue();
        if (storedSignedPackages == null) {
            Slog.w(TAG, "No persisted value found for key " + mDeviceConfigKey);
            return;
        }

        Slog.v(TAG, "Using previously stored value " + storedSignedPackages + " for key "
                + mDeviceConfigKey);
        // Update the cached value in memory.
        setSignedPackages(storedSignedPackages);
    }

    @SuppressLint("MissingPermission")
    @Nullable
    private Pair<String, SignedPackages> readDeviceConfig() {
        try {
            final String value = DeviceConfig.getString(COMPUTER_CONTROL_NAMESPACE,
                    mDeviceConfigKey, null /* defaultValue */);
            Slog.v(TAG, "Read value from DeviceConfig: " + value + " for key "
                    + mDeviceConfigKey);
            if (value == null) {
                return null;
            }
            final SignedPackages signedPackages = AllowlistParser.parseList(value);
            return new Pair<>(value, signedPackages);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to parse value from DeviceConfig for key "
                    + mDeviceConfigKey);
        }
        return null;
    }
}
