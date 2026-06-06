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

open class RecordingServiceStrings(
    @param:StringRes val titleResId: Int,
    @param:StringRes val notificationChannelDescriptionResId: Int,
    @param:StringRes val startErrorResId: Int,
    @param:StringRes val saveErrorResId: Int,
    @param:StringRes val ongoingRecordingResId: Int,
    @param:StringRes val ongoingRecordingWithAudioResId: Int,
    @param:StringRes val backgroundProcessingLabelResId: Int,
    @param:StringRes val saveTitleResId: Int,
    @param:StringRes val saveTextResId: Int,
    @param:StringRes val stopLabelResId: Int,
    @param:StringRes val shareLabelResId: Int,
) : Parcelable {

    constructor() :
        this(
            titleResId = R.string.screenrecord_title,
            notificationChannelDescriptionResId = R.string.screenrecord_channel_description,
            startErrorResId = R.string.screenrecord_start_error,
            saveErrorResId = R.string.screenrecord_save_error,
            ongoingRecordingResId = R.string.screenrecord_ongoing_screen_only,
            ongoingRecordingWithAudioResId = R.string.screenrecord_ongoing_screen_and_audio,
            backgroundProcessingLabelResId = R.string.screenrecord_background_processing_label,
            saveTitleResId = R.string.screenrecord_save_title,
            saveTextResId = R.string.screenrecord_save_text,
            stopLabelResId = R.string.screenrecord_stop_label,
            shareLabelResId = R.string.screenrecord_share_label,
        )

    protected constructor(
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
