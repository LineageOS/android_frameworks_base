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

package com.android.systemui.notifications.content.icon

import android.app.Notification.BridgedNotificationMetadata
import android.content.Context
import android.graphics.drawable.Drawable

/** Provides drawables for bridged notifications. */
interface BridgedIconProvider {
    /** Returns a drawable that represents a bridged notification. */
    fun getBridgedIcon(context: Context, bridgedMetadata: BridgedNotificationMetadata): Drawable?
}
