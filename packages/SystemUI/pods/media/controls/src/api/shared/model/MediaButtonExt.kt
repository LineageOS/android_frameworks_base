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

@file:JvmName("MediaButtonExt")

package com.android.systemui.media.controls.shared.model

import com.android.systemui.res.R

fun MediaButton.getActionById(id: Int): MediaAction? {
    return when (id) {
        R.id.actionPlayPause -> playOrPause
        R.id.actionNext -> nextOrCustom
        R.id.actionPrev -> prevOrCustom
        R.id.action0 -> custom0
        R.id.action1 -> custom1
        else -> null
    }
}
