/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.screenrecord

import android.os.Parcel
import android.os.Parcelable
import androidx.annotation.StringRes
import com.android.systemui.res.R

data class RecordingServiceStrings(
    @param:StringRes val titleResId: Int = R.string.screenrecord_title,
    @param:StringRes
    val notificationChannelDescriptionResId: Int = R.string.screenrecord_channel_description,
    @param:StringRes val startErrorResId: Int = R.string.screenrecord_start_error,
    @param:StringRes val saveErrorResId: Int = R.string.screenrecord_save_error,
    @param:StringRes val ongoingRecordingResId: Int = R.string.screenrecord_ongoing_screen_only,
    @param:StringRes
    val ongoingRecordingWithAudioResId: Int = R.string.screenrecord_ongoing_screen_and_audio,
    @param:StringRes
    val backgroundProcessingLabelResId: Int = R.string.screenrecord_background_processing_label,
    @param:StringRes val saveTitleResId: Int = R.string.screenrecord_save_title,
    @param:StringRes val saveTextResId: Int = R.string.screenrecord_save_text,
    @param:StringRes val stopLabelResId: Int = R.string.screenrecord_stop_label,
    @param:StringRes val shareLabelResId: Int = R.string.screenrecord_share_label,
) : Parcelable {

    private constructor(
        parcel: Parcel
    ) : this(
        titleResId = parcel.readInt(),
        notificationChannelDescriptionResId = parcel.readInt(),
        startErrorResId = parcel.readInt(),
        saveErrorResId = parcel.readInt(),
        ongoingRecordingResId = parcel.readInt(),
        ongoingRecordingWithAudioResId = parcel.readInt(),
        backgroundProcessingLabelResId = parcel.readInt(),
        saveTitleResId = parcel.readInt(),
        saveTextResId = parcel.readInt(),
        stopLabelResId = parcel.readInt(),
        shareLabelResId = parcel.readInt(),
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeInt(titleResId)
        parcel.writeInt(notificationChannelDescriptionResId)
        parcel.writeInt(startErrorResId)
        parcel.writeInt(saveErrorResId)
        parcel.writeInt(ongoingRecordingResId)
        parcel.writeInt(ongoingRecordingWithAudioResId)
        parcel.writeInt(backgroundProcessingLabelResId)
        parcel.writeInt(saveTitleResId)
        parcel.writeInt(saveTextResId)
        parcel.writeInt(stopLabelResId)
        parcel.writeInt(shareLabelResId)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<RecordingServiceStrings> {
        override fun createFromParcel(parcel: Parcel): RecordingServiceStrings {
            return RecordingServiceStrings(parcel)
        }

        override fun newArray(size: Int): Array<RecordingServiceStrings?> {
            return arrayOfNulls(size)
        }
    }
}
