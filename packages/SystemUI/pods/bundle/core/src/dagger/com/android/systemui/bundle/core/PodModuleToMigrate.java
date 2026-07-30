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

import com.android.systemui.wallpaper.WallpaperColorsModule;

import dagger.Module;

// Do not convert this file to kotlin. For build speed purposes it should remain Java so we can
// skip the slower kotlin compilation process for this module.

/**
 * These pods need to be migrated out of core and into feature-specific pod bundles.
 */
@Module(
        includes = {
                // go/keep-sorted start
                WallpaperColorsModule.class,
                // go/keep-sorted end
        })
public interface PodModuleToMigrate {
    // Leave this empty
}
