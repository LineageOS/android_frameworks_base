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

package com.android.systemui.notifications.stack.shared

import android.annotation.IntDef

/**
 * For now, declare the available notification buckets (sections) here so that other presentation
 * code can decide what to do based on an entry's buckets
 */
@Retention(AnnotationRetention.SOURCE)
@IntDef(
    prefix = ["BUCKET_"],
    value =
        [
            BUCKET_UNKNOWN,
            BUCKET_MEDIA_CONTROLS,
            BUCKET_TOP_ONGOING,
            BUCKET_HEADS_UP,
            BUCKET_TOP_UNSEEN,
            BUCKET_FOREGROUND_SERVICE,
            BUCKET_PRIORITY_PEOPLE,
            BUCKET_PEOPLE,
            BUCKET_ALERTING,
            BUCKET_NEWS,
            BUCKET_SOCIAL,
            BUCKET_RECS,
            BUCKET_PROMO,
            BUCKET_SILENT,
            BUCKET_HIGHLIGHTS,
            BUCKET_DYNAMIC_BUNDLE,
        ],
)
annotation class PriorityBucket {
    companion object {
        fun getAllInOrder(): IntArray =
            intArrayOf(
                BUCKET_MEDIA_CONTROLS,
                BUCKET_TOP_ONGOING,
                BUCKET_HEADS_UP,
                BUCKET_TOP_UNSEEN,
                BUCKET_FOREGROUND_SERVICE,
                BUCKET_HIGHLIGHTS,
                BUCKET_PRIORITY_PEOPLE,
                BUCKET_PEOPLE,
                BUCKET_ALERTING,
                BUCKET_NEWS,
                BUCKET_SOCIAL,
                BUCKET_RECS,
                BUCKET_PROMO,
                BUCKET_SILENT,
                BUCKET_DYNAMIC_BUNDLE,
            )
    }
}

const val BUCKET_UNKNOWN = 0
const val BUCKET_MEDIA_CONTROLS = 1
const val BUCKET_TOP_ONGOING = 8
const val BUCKET_HEADS_UP = 2
const val BUCKET_TOP_UNSEEN = 9
const val BUCKET_FOREGROUND_SERVICE = 3
const val BUCKET_PRIORITY_PEOPLE = 7
const val BUCKET_PEOPLE = 4
const val BUCKET_ALERTING = 5
const val BUCKET_NEWS = 10
const val BUCKET_SOCIAL = 11
const val BUCKET_RECS = 12
const val BUCKET_PROMO = 13
const val BUCKET_SILENT = 6
const val BUCKET_HIGHLIGHTS = 14
const val BUCKET_DYNAMIC_BUNDLE = 15
const val BUCKET_RULE_BUNDLE = 16
