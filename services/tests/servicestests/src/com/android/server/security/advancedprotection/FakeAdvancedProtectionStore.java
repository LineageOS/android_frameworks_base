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

package com.android.server.security.advancedprotection;

import android.content.Context;
import android.security.advancedprotection.AdvancedProtectionManager.FeatureId;

import java.util.HashMap;
import java.util.Map;

/** A fake implementation of {@link AdvancedProtectionStore} for testing. */
public class FakeAdvancedProtectionStore extends AdvancedProtectionStore {

    private boolean mAdvancedProtectionModeEnabled = false;
    private boolean mUsbDataProtectionEnabled = false;
    private final Map<Integer, Boolean> mFeatureIdToAdminProvisioned = new HashMap<>();
    private final Map<Integer, Boolean> mFeatureIdToAdbProvisioned = new HashMap<>();

    public FakeAdvancedProtectionStore(Context context) {
        super(context);
    }

    @Override
    void saveAdvancedProtectionModeEnabled(boolean enabled) {
        mAdvancedProtectionModeEnabled = enabled;
    }

    @Override
    boolean retrieveAdvancedProtectionModeEnabled() {
        return mAdvancedProtectionModeEnabled;
    }

    @Override
    void saveUsbDataProtectionEnabled(boolean enabled) {
        mUsbDataProtectionEnabled = enabled;
    }

    @Override
    boolean retrieveUsbDataProtectionEnabled() {
        return mUsbDataProtectionEnabled;
    }

    @Override
    void saveFeatureAdminProvisioned(@FeatureId int featureId, boolean isProvisioned) {
        mFeatureIdToAdminProvisioned.put(featureId, isProvisioned);
    }

    @Override
    Boolean retrieveFeatureAdminProvisioned(@FeatureId int featureId) {
        return mFeatureIdToAdminProvisioned.get(featureId);
    }

    @Override
    void saveFeatureAdbProvisioned(@FeatureId int featureId, boolean isProvisioned) {
        mFeatureIdToAdbProvisioned.put(featureId, isProvisioned);
    }

    @Override
    Boolean retrieveFeatureAdbProvisioned(@FeatureId int featureId) {
        return mFeatureIdToAdbProvisioned.get(featureId);
    }

    @Override
    void removeFeatureAdbProvisioning(@FeatureId int featureId) {
        mFeatureIdToAdbProvisioned.remove(featureId);
    }

    @Override
    void saveEnabledChangeTime(long value) {
        // Do nothing
    }

    @Override
    long retrieveEnabledChangeTime() {
        return 0;
    }

    @Override
    void saveDialogShown(int featureId, int type, boolean learnMoreClicked, int hoursSinceEnabled) {
        // Do nothing
    }

    @Override
    int retrieveLastDialogFeatureId() {
        return -1;
    }

    @Override
    int retrieveLastDialogType() {
        return -1;
    }

    @Override
    boolean retrieveLastDialogLearnMoreClicked() {
        return false;
    }

    @Override
    int retrieveLastDialogHoursSinceEnabled() {
        return -1;
    }
}
