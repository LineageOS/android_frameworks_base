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

package com.android.settingslib.metadata

import android.os.Build

/**
 * Constants representing the Android version in which a preference was introduced.
 */
object IntroducedVersion {
    /** Android 16 (Baklava, API 36) */
    const val API_BAKLAVA = "api_${Build.VERSION_CODES.BAKLAVA}"

    /** Android 17 (Cinnamon Bun, API 37) */
    const val API_CINNAMON_BUN = "api_${Build.VERSION_CODES.CINNAMON_BUN}"
}
