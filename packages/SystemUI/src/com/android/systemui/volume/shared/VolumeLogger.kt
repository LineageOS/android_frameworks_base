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

package com.android.systemui.volume.shared

import android.media.session.MediaController
import com.android.settingslib.volume.shared.AudioLogger
import com.android.settingslib.volume.shared.AudioSharingLogger
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.log.dagger.VolumeLog
import com.android.systemui.volume.Util
import com.android.systemui.volume.panel.component.mediaoutput.domain.model.PreloadedMediaController
import com.android.systemui.volume.panel.component.mediaoutput.shared.model.MediaDeviceSession
import javax.inject.Inject
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

private const val TAG = "SysUI_Volume"

/** Logs general System UI volume events. */
@SysUISingleton
class VolumeLogger(
    private val logBuffer: LogBuffer,
    currentAudioDeviceLogger: CurrentAudioDeviceLogger,
    audioLogger: AudioLogger,
) :
    ExclusiveActivatable(),
    AudioLogger by audioLogger,
    AudioSharingLogger,
    CurrentAudioDeviceLogger by currentAudioDeviceLogger {
    @Inject
    constructor(
        @VolumeLog logBuffer: LogBuffer
    ) : this(
        logBuffer = logBuffer,
        currentAudioDeviceLogger = CurrentAudioDeviceLoggerImpl(logBuffer = logBuffer, tag = TAG),
        audioLogger = AudioLoggerImpl(logBuffer, TAG),
    )

    private val showVolumeDialogParameters: Channel<ShowVolumeDialogParameters?> =
        Channel(capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override suspend fun onActivated(): Unit = coroutineScope {
        showVolumeDialogParameters
            .consumeAsFlow()
            .distinctUntilChanged()
            .onEach { params ->
                params ?: return@onEach
                logBuffer.log(
                    TAG,
                    LogLevel.DEBUG,
                    {
                        str1 = params.source
                        str2 = Util.audioManagerFlagsToString(params.flags)
                        int2 = params.wakefulness
                        bool1 = params.deviceInteractive
                    },
                    {
                        "should show volume dialog: " +
                            "source=$str1 " +
                            "wakefulness=$int2 " +
                            "deviceInteractive=$bool1" +
                            "flags=$str2 "
                    },
                )
            }
            .launchIn(this)
    }

    fun resetVolumeDialogShow() {
        showVolumeDialogParameters.trySend(null)
    }

    fun shouldShowVolumeDialog(
        source: String,
        currentlyActiveStream: Int,
        invokingStream: Int,
        flags: Int,
        wakefulness: Int,
        deviceInteractive: Boolean,
    ) {
        showVolumeDialogParameters.trySend(
            ShowVolumeDialogParameters(
                currentlyActiveStream = currentlyActiveStream,
                invokingStream = invokingStream,
                source = source,
                flags = flags,
                wakefulness = wakefulness,
                deviceInteractive = deviceInteractive,
            )
        )
    }

    override fun onAudioSharingStateChanged(state: Boolean) {
        logBuffer.log(
            TAG,
            LogLevel.DEBUG,
            { bool1 = state },
            { "Audio sharing state update: state=$bool1" },
        )
    }

    override fun onSecondaryGroupIdChanged(groupId: Int) {
        logBuffer.log(
            TAG,
            LogLevel.DEBUG,
            { int1 = groupId },
            { "Secondary group id in audio sharing update: groupId=$int1" },
        )
    }

    override fun onVolumeMapChanged(map: Map<Int, Int>) {
        logBuffer.log(
            TAG,
            LogLevel.DEBUG,
            { str1 = map.toString() },
            { "Volume map update: map=$str1" },
        )
    }

    override fun onSetDeviceVolumeRequested(volume: Int) {
        logBuffer.log(TAG, LogLevel.DEBUG, { int1 = volume }, { "Set device volume: volume=$int1" })
    }

    override fun onAudioSharingAvailabilityRequestedError(requestFrom: String, e: String) {
        logBuffer.log(
            TAG,
            LogLevel.WARNING,
            {
                str1 = requestFrom
                str1 = e
            },
            { "$str1, fail to check audio sharing availability: e=$str2" },
        )
    }

    fun onMediaSessionsChanged(sessions: Iterable<PreloadedMediaController>) {
        logBuffer.log(
            TAG,
            LogLevel.DEBUG,
            {
                str1 =
                    sessions.joinToString("\n") { session ->
                        " * ${session.packageName}: " +
                            "${session.playbackInfo.playbackType.toTypeString()} " +
                            "${session.playbackState?.isActive?.toActiveString()} "
                    }
            },
            { "Sessions:\n$str1" },
        )
    }

    fun onDefaultActiveMediaSessionChanged(session: MediaDeviceSession?) {
        logBuffer.log(
            TAG,
            LogLevel.DEBUG,
            {
                bool1 = session == null
                bool2 = session?.canAdjustVolume ?: false
                str1 = session?.packageName
            },
            {
                "Default active session: ${
                    if (bool1) {
                        "none"
                    } else {
                        "$str1: canAdjustVolume=$bool2"
                    }
                }"
            },
        )
    }
}

private data class ShowVolumeDialogParameters(
    // changes in stream will trigger logs
    val currentlyActiveStream: Int,
    val invokingStream: Int,
    val source: String,
    val flags: Int,
    val wakefulness: Int,
    val deviceInteractive: Boolean,
)

fun Boolean.toActiveString(): String = if (this) "active" else "inactive"

fun Int.toTypeString(): String =
    when (this) {
        MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE -> "remote"
        MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL -> "local"
        else -> "unknown:$this"
    }
