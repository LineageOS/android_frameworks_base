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

import android.os.Parcel
import android.os.Parcelable

/** Boolean setting for UI customization. */
data class BooleanSetting(val isAllowed: Boolean = true, val isEnabled: Boolean = false) :
    Parcelable {
    constructor(
        parcel: Parcel
    ) : this(isAllowed = parcel.readBoolean(), isEnabled = parcel.readBoolean())

    init {
        require(isAllowed || !isEnabled) { "Can't enable a setting that isn't allowed" }
    }

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeBoolean(isAllowed)
        dest.writeBoolean(isEnabled)
    }

    companion object {
        @JvmField
        val CREATOR =
            object : Parcelable.Creator<BooleanSetting> {
                override fun createFromParcel(parcel: Parcel): BooleanSetting {
                    return BooleanSetting(parcel)
                }

                override fun newArray(size: Int): Array<BooleanSetting?> = arrayOfNulls(size)
            }
    }
}
