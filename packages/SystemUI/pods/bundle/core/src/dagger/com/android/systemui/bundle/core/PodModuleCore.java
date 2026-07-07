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

package com.android.systemui.bundle.core;

import dagger.Module;

// Do not convert this file to kotlin. For build speed purposes it should remain Java so we can
// skip the slower kotlin compilation process for this module.

/**
 * This module bundles together all pods that must be in _all_ variants of SystemUI.
 *
 * In general, only core infrastructure functionality should be included in this module. Features
 * and other variant-specific code should be added to variant bundles such as PodModulePhone.
 */

@Module(
        includes = {
            // go/keep-sorted start
            PodModuleToMigrate.class,
            // go/keep-sorted end
        })
public interface PodModuleCore {
    // Leave this empty
}
