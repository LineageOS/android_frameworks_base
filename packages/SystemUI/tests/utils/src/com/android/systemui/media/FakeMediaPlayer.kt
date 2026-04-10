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

package com.android.systemui.media

import android.media.MediaPlayer

class FakeMediaPlayer : MediaPlayer() {

    private var playing: Boolean = false
    var volumeLeft: Float = 1f
        private set

    var volumeRight: Float = 1f
        private set

    private var videoDuration: Int = 0
    private var position: Int = 0

    private var seekCompleteListener: OnSeekCompleteListener? = null
    private var completionListener: OnCompletionListener? = null

    override fun isPlaying(): Boolean = playing

    override fun start() {
        playing = true
    }

    override fun pause() {
        playing = false
    }

    override fun getCurrentPosition(): Int = position

    override fun getDuration(): Int = videoDuration

    fun setVideoDuration(duration: Int) {
        this.videoDuration = duration
    }

    override fun seekTo(msec: Long, mode: Int) {
        position = msec.toInt()
        seekCompleteListener?.onSeekComplete(this)
    }

    override fun setOnSeekCompleteListener(listener: OnSeekCompleteListener?) {
        seekCompleteListener = listener
    }

    override fun setOnCompletionListener(listener: OnCompletionListener?) {
        completionListener = listener
    }

    fun triggerCompletion() {
        completionListener?.onCompletion(this)
    }

    override fun setVolume(leftVolume: Float, rightVolume: Float) {
        volumeLeft = leftVolume
        volumeRight = rightVolume
    }
}
