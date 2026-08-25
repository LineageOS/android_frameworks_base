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

package com.android.systemui.supervision.shared.model

/** Defines the types of active supervision restrictions enforced on the device. */
enum class RestrictionMode {
    /** No supervision restriction is active. Device behaves normally. */
    NONE,
    /** Device is currently locked due to bed/sleep time setup. */
    DOWNTIME,
    /** Daily device screen-time limit has been reached. */
    DAILY_LIMIT,
    /** Device is locked during designated school/study hours. */
    SCHOOL_TIME,
    /** Temporary pause or break lock enforced by parent. */
    BREAK,
}
