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
package com.android.server.input.data;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.hardware.input.CustomizationAction;
import android.hardware.input.CustomizationTrigger;
import android.util.ArrayMap;

import java.util.Map;

/**
 * A container for holding the customizations (e.g., key remappings, future gestures)
 * for a specific peripheral input device.
 */
@Hide
public record PeripheralCustomizationRecord(
        // TODO(b/494449948): Add gesture map parameter when implementing gesture customization.
        int vendorId,
        int productId,
        String packageName,
        Map<CustomizationTrigger, CustomizationAction> keyRemappingMap) {

    /**
     * A copy constructor to create a deep copy of an {@link PeripheralCustomizationRecord}
     * object.
     *
     * @param original The object to create a copy of.
     */
    public PeripheralCustomizationRecord(@NonNull PeripheralCustomizationRecord original) {
        this(original.vendorId(),
                original.productId(),
                original.packageName(),
                deepCopy(original.keyRemappingMap()));
    }

    private static @Nullable ArrayMap<CustomizationTrigger, CustomizationAction> deepCopy(
            @Nullable Map<CustomizationTrigger, CustomizationAction> original) {
        if (original == null) {
            return null;
        }
        ArrayMap<CustomizationTrigger, CustomizationAction> copy = new ArrayMap<>();
        copy.putAll(original);
        return copy;
    }
}
