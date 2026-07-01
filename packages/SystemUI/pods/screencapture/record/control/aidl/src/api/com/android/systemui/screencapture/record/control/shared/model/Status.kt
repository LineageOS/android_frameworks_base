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

package com.android.systemui.screencapture.record.control.shared.model

import android.net.Uri
import android.os.Parcel
import android.os.Parcelable

sealed class Status(protected val status: Int) : Parcelable {

    object Stopped : Status(STATUS_STOPPED)

    object Cancelled : Status(STATUS_CANCELLED)

    object Started : Status(STATUS_STARTED)

    data class Saved(val uri: Uri) : Status(STATUS_SAVED) {
        override fun writeToParcel(dest: Parcel, flags: Int) {
            super.writeToParcel(dest, flags)
            dest.writeParcelable(uri, flags)
        }
    }

    object NotSaved : Status(STATUS_NOT_SAVED)

    private object Hidden : Status(STATUS_HIDDEN)

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(status)
    }

    override fun describeContents(): Int = 0

    companion object {
        private const val STATUS_HIDDEN = 0
        private const val STATUS_STOPPED = 1
        private const val STATUS_CANCELLED = 2
        private const val STATUS_STARTED = 3
        private const val STATUS_SAVED = 5
        private const val STATUS_NOT_SAVED = 6

        @JvmField
        val CREATOR =
            object : Parcelable.Creator<Status> {
                override fun createFromParcel(source: Parcel): Status? {
                    val statusValue: Int = source.readInt()
                    return when (statusValue) {
                        STATUS_STOPPED -> Stopped
                        STATUS_CANCELLED -> Cancelled
                        STATUS_STARTED -> Started
                        STATUS_SAVED -> {
                            val uri =
                                source.readParcelable(Uri::class.java.classLoader, Uri::class.java)
                            uri?.let { Saved(it) }
                        }
                        STATUS_NOT_SAVED -> NotSaved
                        else -> null
                    }
                }

                override fun newArray(size: Int): Array<Status?> = arrayOfNulls(size)
            }
    }
}
