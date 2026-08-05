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

package com.android.server.wm;

import android.annotation.NonNull;

/**
 * Calculates display and params for activity launches by the registered rules.
 *
 * TODO(b/424359358): Implement rules registration and evaluation.
 */
class LaunchParamsControllerV2 {
    private final ActivityTaskManagerService mService;

    LaunchParamsControllerV2(@NonNull ActivityTaskManagerService service) {
        mService = service;
        registerDefaultRules();
    }

    /**
     * Adds default registered rules before IPC from Shell is called.
     */
    private void registerDefaultRules() {
        // TODO(b/424359358): Register default launch rules.
    }
}
