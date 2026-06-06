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

package com.android.wm.shell.shared

import android.os.Parcelable
import android.util.SparseArray
import androidx.core.util.keyIterator
import kotlinx.parcelize.Parcelize

/** A wrapper for a map of task IDs to their corresponding [ExtraTaskInfo]. */
@Parcelize
data class TaskIdToExtraInfo(val info: SparseArray<ExtraTaskInfo>) : Parcelable {
    /** Returns a set of all task IDs tracked in this extra info wrapper. */
    fun getTaskIds(): Set<Int> = info.keyIterator().asSequence().toSet()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TaskIdToExtraInfo) return false

        return info.contentEquals(other.info)
    }

    override fun hashCode(): Int = info.contentHashCode()
}
