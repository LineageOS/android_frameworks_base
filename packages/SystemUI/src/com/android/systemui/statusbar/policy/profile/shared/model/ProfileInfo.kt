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

package com.android.systemui.statusbar.policy.profile.shared.model

import android.graphics.drawable.Drawable

/**
 * Data class representing information about a managed profile. Used to display an associated icon
 * in the status bar.
 */
data class ProfileInfo(
    val userId: Int,
    val iconDrawable: Drawable?,
    val contentDescription: String?,
)
