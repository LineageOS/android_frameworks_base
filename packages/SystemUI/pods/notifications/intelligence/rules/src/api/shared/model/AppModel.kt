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

package com.android.systemui.notifications.intelligence.rules.shared.model

/** Represents an app installed on the device. */
data class AppModel(
    /** The UID for this app. */
    val uid: Int,
    /** The user-facing display label for the app. */
    val label: String,
    /** The app's package name. */
    val packageName: String,
) {
    val uniqueId: String = "$uid-$packageName"
}

/** Represents a set of apps that are included or excluded as part of a notification rule filter. */
data class AppsListModel(val apps: List<AppModel>) {
    init {
        require(apps.isNotEmpty()) { "Apps list cannot be empty" }
    }
}
