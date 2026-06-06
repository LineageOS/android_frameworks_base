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

package com.android.wm.shell.pip2.phone;

import android.content.Context;
import android.graphics.Color;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.SeekBar;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.annotations.VisibleForTesting;
import com.android.wm.shell.R;

/**
 * A view that shows a media scrubber for PiP UMO.
 */
public class MediaScrubberView extends FrameLayout {
    @VisibleForTesting
    final SeekBar mSeekBar;
    private final Handler mHandler;
    private final SquigglyProgress mSquigglyProgress;
    @Nullable private PlaybackState mPlaybackState;
    private boolean mIsDragging;

    private final Runnable mUpdateProgressRunnable = this::updateProgress;

    @VisibleForTesting
    final SeekBar.OnSeekBarChangeListener mOnSeekBarChangeListener =
            new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                    mIsDragging = true;
                    mSquigglyProgress.setAnimate(false);
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    mIsDragging = false;
                    if (mOnSeekListener != null) {
                        mOnSeekListener.onSeek(seekBar.getProgress());
                    }
                    updateProgress();
                }
            };

    public MediaScrubberView(@NonNull Context context, Handler mainHandler) {
        this(context, null, mainHandler);
    }

    public MediaScrubberView(@NonNull Context context, @Nullable AttributeSet attrs,
            Handler mainHandler) {
        this(context, attrs, 0, mainHandler);
    }

    public MediaScrubberView(@NonNull Context context, @Nullable AttributeSet attrs,
            int defStyleAttr, Handler mainHandler) {
        super(context, attrs, defStyleAttr);
        mHandler = mainHandler;
        mSeekBar = new SeekBar(context);

        mSquigglyProgress = new SquigglyProgress();
        mSquigglyProgress.setWaveLength(getResources()
                .getDimensionPixelSize(R.dimen.pip_umo_seekbar_progress_wavelength));
        mSquigglyProgress.setLineAmplitude(getResources()
                .getDimensionPixelSize(R.dimen.pip_umo_seekbar_progress_amplitude));
        mSquigglyProgress.setPhaseSpeed(getResources()
                .getDimensionPixelSize(R.dimen.pip_umo_seekbar_progress_phase));
        mSquigglyProgress.setStrokeWidth(getResources()
                .getDimensionPixelSize(R.dimen.pip_umo_seekbar_progress_stroke_width));
        mSquigglyProgress.setTint(Color.WHITE);

        mSeekBar.setProgressDrawable(mSquigglyProgress);
        mSeekBar.setThumb(context.getDrawable(R.drawable.pip_umo_seekbar_thumb));
        mSeekBar.setThumbOffset(getResources().getDimensionPixelSize(
                R.dimen.pip_umo_seekbar_progress_stroke_width) / 2);

        int height = getResources().getDimensionPixelSize(R.dimen.pip_umo_seekbar_height);
        mSeekBar.setMaxHeight(height);
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, height);
        lp.gravity = Gravity.CENTER_VERTICAL;
        mSeekBar.setLayoutParams(lp);
        int verticalPadding = (height - getResources().getDimensionPixelSize(
                R.dimen.pip_umo_seekbar_progress_amplitude) * 2) / 2;
        mSeekBar.setPadding(0, verticalPadding, 0, verticalPadding);
        addView(mSeekBar);

        mSeekBar.setOnSeekBarChangeListener(mOnSeekBarChangeListener);
    }

    /** Sets the duration of the media. */
    public void setDuration(long duration) {
        mSeekBar.setMax((int) duration);
        updateProgress();
    }

    /** Sets the playback state of the media. */
    public void setPlaybackState(@Nullable PlaybackState state) {
        mPlaybackState = state;
        updateProgress();
    }

    private void updateProgress() {
        mHandler.removeCallbacks(mUpdateProgressRunnable);
        if (mPlaybackState == null || mIsDragging) {
            return;
        }

        boolean isPlaying = mPlaybackState.getState() == PlaybackState.STATE_PLAYING;
        mSquigglyProgress.setAnimate(isPlaying);

        long currentPosition = mPlaybackState.getPosition();
        if (isPlaying) {
            long lastPositionUpdateTime = mPlaybackState.getLastPositionUpdateTime();
            long currentTime = SystemClock.elapsedRealtime();
            currentPosition += (long) (mPlaybackState.getPlaybackSpeed()
                    * (currentTime - lastPositionUpdateTime));
        }

        mSeekBar.setProgress((int) currentPosition);

        if (isPlaying) {
            mHandler.postDelayed(mUpdateProgressRunnable, 1000);
        }
    }

    /** Listener for seek events. */
    public interface OnSeekListener {
        /** Called when the user seeks to a new position. */
        void onSeek(long position);
    }

    @Nullable private OnSeekListener mOnSeekListener;

    /** Sets the listener for seek events. */
    public void setOnSeekListener(@Nullable OnSeekListener listener) {
        mOnSeekListener = listener;
    }
}
