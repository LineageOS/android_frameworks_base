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

package com.android.systemui.volume.shared

import com.android.settingslib.volume.shared.AudioLogger
import com.android.settingslib.volume.shared.model.AudioStream
import com.android.settingslib.volume.shared.model.AudioStreamModel
import com.android.settingslib.volume.shared.model.RingerMode
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel

/** Use via [VolumeLogger] */
class AudioLoggerImpl(private val logBuffer: LogBuffer, private val tag: String) : AudioLogger {

    override fun onSetVolume(audioStream: AudioStream, from: Int, to: Int) {
        logBuffer.log(
            tag,
            LogLevel.DEBUG,
            {
                str1 = audioStream.toString()
                int1 = from
                int2 = to
            },
            { "Change $str1 volume: from=$int1 to=$int2" },
        )
    }

    override fun onSetMuted(audioStream: AudioStream, isMuted: Boolean) {
        logBuffer.log(
            tag,
            LogLevel.DEBUG,
            {
                str1 = audioStream.toString()
                bool1 = isMuted
            },
            { "Change $str1 muted: to=$bool1" },
        )
    }

    override fun onSetRingerMode(mode: RingerMode) {
        logBuffer.log(
            tag,
            LogLevel.DEBUG,
            { str1 = mode.toString() },
            { "Change ringer mode: to=$str1" },
        )
    }

    override fun onVolumeUpdated(model: AudioStreamModel, resolutionTag: String) {
        logBuffer.log(
            tag,
            LogLevel.DEBUG,
            {
                str1 = model.audioStream.toString()
                str2 = resolutionTag
                int1 = model.volume
                bool1 = model.isAffectedByMute
                bool2 = model.isAffectedByRingerMode
                bool3 = model.isMuted
            },
            {
                "$str1 updated ($str2): vol=$int1 [mutable=$bool1, ringer_mutable=$bool2, muted=$bool3]"
            },
        )
    }
}
