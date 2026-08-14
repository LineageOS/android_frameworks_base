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

package com.android.server.devicepolicy.engine;

import android.annotation.NonNull;
import android.app.admin.PolicyKey;

import java.util.Objects;

/**
 * Represents a unique target for policy resolution, consisting of a resource and a policy key. This
 * record is used to identify a specific policy on a specific resource that needs to be resolved.
 */
public record ResolutionTarget(@NonNull Resource resource, @NonNull PolicyKey policyKey) {
    public ResolutionTarget {
        Objects.requireNonNull(resource);
        Objects.requireNonNull(policyKey);
    }
}
