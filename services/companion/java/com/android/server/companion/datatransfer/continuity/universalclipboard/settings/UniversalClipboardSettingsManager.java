/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.companion.datatransfer.continuity.universalclipboard.settings;

import android.annotation.NonNull;
import android.app.admin.DevicePolicyManager;
import android.app.admin.policy.DataLeakPrevention;
import android.content.Context;
import android.os.UserHandle;

/** Manages settings and policy enforcement for Universal Clipboard across users. */
public class UniversalClipboardSettingsManager {

    private final Context mContext;

    public UniversalClipboardSettingsManager(@NonNull Context context) {
        mContext = context;
    }

    /**
     * Checks if the Universal Clipboard policy is allowed for the given user.
     *
     * @param userId The ID of the user to check the policy for.
     * @return True if Universal Clipboard is allowed or not explicitly disallowed, false otherwise.
     */
    public boolean isUniversalClipboardAllowed(int userId) {
        Context userContext = mContext.createContextAsUser(UserHandle.of(userId), /* flags= */ 0);
        DevicePolicyManager dpm = userContext.getSystemService(DevicePolicyManager.class);

        if (dpm != null) {
            Integer policyValue =
                    dpm.getResolvedPerUserPolicy(DataLeakPrevention.UNIVERSAL_CLIPBOARD);
            return policyValue == null
                    || policyValue != DataLeakPrevention.UNIVERSAL_CLIPBOARD_DISALLOWED;
        }
        return true;
    }
}
