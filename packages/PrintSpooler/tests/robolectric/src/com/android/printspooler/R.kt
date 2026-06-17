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

package com.android.printspooler

@Suppress("ClassName")
object R {
    object string {
        const val notification_channel_progress = 1
        const val notification_channel_failure = 2
        const val cancel = 3
        const val restart = 4
        const val failed_notification_title_template = 5
        const val blocked_notification_title_template = 6
        const val cancelling_notification_title_template = 7
        const val printing_notification_title_template = 8
        const val completed_notification_title_template = 9
        const val print_completed = 10
        const val print_canceled = 11
    }
    object color {
        const val print_status_queued = 101
        const val print_status_printing = 102
        const val print_status_blocked = 103
        const val print_status_failed = 104
        const val print_status_completed = 105
    }
    object drawable {
        const val ic_clear = 201
    }
}
