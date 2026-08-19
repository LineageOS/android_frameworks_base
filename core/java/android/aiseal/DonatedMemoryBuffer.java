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

package android.aiseal;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.RequiresFeature;
import android.annotation.SystemApi;
import android.content.pm.PackageManager;

import java.util.Objects;

/**
 * Represents a memory buffer that has been donated to the AiSeal virtual machine.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_AISEAL_MEMORY_SHARING_API)
@RequiresFeature(PackageManager.FEATURE_AISEAL)
public final class DonatedMemoryBuffer {
    private final String mKey;

    DonatedMemoryBuffer(@NonNull String key) {
        mKey = Objects.requireNonNull(key, "key cannot be null");
    }

    /**
     * Returns the key that represents the donated memory buffer.
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_AISEAL_MEMORY_SHARING_API)
    @NonNull
    public String getKey() {
        return mKey;
    }
}
