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

package com.android.systemui.keyguard.data.quickaffordance

/**
 * Represents a user-configured app or app shortcut quick affordance.
 *
 * Contains the metadata needed to launch the application or a specific deep-linked activity
 * shortcut from the lock screen.
 */
data class AppLaunchShortcutInfo(
    /**
     * The unique quick affordance slot configuration key (e.g. "app_launch_0" or "app_launch_9").
     */
    val key: String,
    /** The package name of the target application (e.g. "com.android.chrome"). */
    val packageName: String,
    /**
     * The specific class name of the target activity component to launch, if launching a specific
     * activity.
     */
    val className: String?,
    /**
     * The unique ID of the LauncherApps shortcut (e.g., manifest shortcut or dynamic shortcut ID).
     */
    val appShortcutId: String?,
)
