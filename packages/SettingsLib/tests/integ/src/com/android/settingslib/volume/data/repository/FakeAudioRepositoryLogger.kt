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

package com.android.settingslib.volume.data.repository

import com.android.settingslib.volume.shared.AudioLogger
import com.android.settingslib.volume.shared.model.AudioStream
import com.android.settingslib.volume.shared.model.AudioStreamModel
import com.android.settingslib.volume.shared.model.RingerMode
import java.util.concurrent.CopyOnWriteArrayList

class FakeAudioRepositoryLogger : AudioLogger {

    private val mutableLogs = CopyOnWriteArrayList<String>()
    val logs: List<String>
        get() = mutableLogs.toList()

    fun reset() {
        mutableLogs.clear()
    }

    override fun onSetMuted(audioStream: AudioStream, isMuted: Boolean) {
        mutableLogs.add("onSetMuted audioStream=$audioStream isMuted=$isMuted")
    }

    override fun onSetRingerMode(mode: RingerMode) {
        mutableLogs.add("onSetRingerMode mode=$mode")
    }

    override fun onSetVolume(audioStream: AudioStream, from: Int, to: Int) {
        mutableLogs.add("onSetVolumeRequested audioStream=$audioStream")
    }

    override fun onVolumeUpdated(model: AudioStreamModel, resolutionTag: String) {
        mutableLogs.add("onVolumeUpdateReceived audioStream=${model.audioStream}")
    }
}
