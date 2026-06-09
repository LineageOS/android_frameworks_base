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

package com.android.server.security.advancedprotection.features;

import static android.security.advancedprotection.AdvancedProtectionManager.FEATURE_ID_DISALLOW_STATE_CHANGE_VIA_ADB;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.content.Context;

import java.util.List;

/**
 * An implementation of {@link AdvancedProtectionProvider} that handles the feature for disallowing
 * changes to the AAPM state via ADB commands. This is exclusively used for Android Enterprise
 * control.
 */
@Hide
public final class DisallowStateChangeViaAdbAdvancedProtectionProvider
        extends AdvancedProtectionProvider {

    @Override
    public @NonNull List<Integer> getFeatureIds(@NonNull Context context) {
        return List.of(FEATURE_ID_DISALLOW_STATE_CHANGE_VIA_ADB);
    }
}
