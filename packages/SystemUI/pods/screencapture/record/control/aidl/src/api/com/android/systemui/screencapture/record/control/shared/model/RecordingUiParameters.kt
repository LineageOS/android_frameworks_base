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

/** Parameters for customizing the screen recording UI. */
data class RecordingUiParameters(
    val selfie: BooleanSetting = BooleanSetting(),
    val markup: BooleanSetting = BooleanSetting(),
    val touches: BooleanSetting = BooleanSetting(),
    val micAudio: BooleanSetting = BooleanSetting(),
    val deviceAudio: BooleanSetting = BooleanSetting(),
    val isScreenshotAllowed: Boolean = true,
    val shouldShowPostRecording: Boolean = true,
    val recordingTargets: Set<Int> =
        setOf(RecordingTarget.ENTIRE_SCREEN, RecordingTarget.SINGLE_APP),
    @param:RecordingTarget @field:RecordingTarget val defaultRecordingTarget: Int? = null,
    val outputUri: Uri? = null,
) : Parcelable {

    init {
        require(recordingTargets.isNotEmpty()) {
            "At least one recording target must be available for recording"
        }
        require(defaultRecordingTarget == null || defaultRecordingTarget in recordingTargets) {
            "defaultRecordingTarget must be from recordingTargets when set"
        }
    }

    constructor(
        parcel: Parcel
    ) : this(
        selfie = parcel.getParcelable<BooleanSetting>() ?: BooleanSetting(),
        markup = parcel.getParcelable<BooleanSetting>() ?: BooleanSetting(),
        touches = parcel.getParcelable<BooleanSetting>() ?: BooleanSetting(),
        micAudio = parcel.getParcelable<BooleanSetting>() ?: BooleanSetting(),
        deviceAudio = parcel.getParcelable<BooleanSetting>() ?: BooleanSetting(),
        isScreenshotAllowed = parcel.readBoolean(),
        shouldShowPostRecording = parcel.readBoolean(),
        recordingTargets = parcel.createIntArray()?.toSet() ?: emptySet(),
        defaultRecordingTarget = if (parcel.readBoolean()) parcel.readInt() else null,
        outputUri = if (parcel.readBoolean()) parcel.getParcelable<Uri>() else null,
    )

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeParcelable(selfie, flags)
        dest.writeParcelable(markup, flags)
        dest.writeParcelable(touches, flags)
        dest.writeParcelable(micAudio, flags)
        dest.writeParcelable(deviceAudio, flags)
        dest.writeBoolean(isScreenshotAllowed)
        dest.writeBoolean(shouldShowPostRecording)
        dest.writeIntArray(recordingTargets.toIntArray())
        dest.writeBoolean(defaultRecordingTarget != null)
        if (defaultRecordingTarget != null) dest.writeInt(defaultRecordingTarget)
        dest.writeBoolean(outputUri != null)
        if (outputUri != null) dest.writeParcelable(outputUri, flags)
    }

    companion object {
        @JvmField
        val CREATOR =
            object : Parcelable.Creator<RecordingUiParameters> {
                override fun createFromParcel(parcel: Parcel): RecordingUiParameters {
                    return RecordingUiParameters(parcel)
                }

                override fun newArray(size: Int): Array<RecordingUiParameters?> = arrayOfNulls(size)
            }
    }
}

private inline fun <reified T> Parcel.getParcelable(
    classLoader: ClassLoader = T::class.java.classLoader!!
): T? {
    return readParcelable(classLoader, T::class.java)
}
