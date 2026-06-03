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

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.media.session.PlaybackState;
import android.os.Handler;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;
import android.widget.SeekBar;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.ShellTestCase;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Unit test against {@link MediaScrubberView}.
 */
@SmallTest
@TestableLooper.RunWithLooper
@RunWith(AndroidTestingRunner.class)
public class MediaScrubberViewTest extends ShellTestCase {

    private MediaScrubberView mMediaScrubberView;

    @Mock private Handler mMockHandler;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mMediaScrubberView = new MediaScrubberView(mContext, mMockHandler);
    }

    @Test
    public void setDuration_updatesSeekBarMax() {
        mMediaScrubberView.setDuration(1000);
        SeekBar seekBar = getSeekBar();
        assertEquals(1000, seekBar.getMax());
    }

    @Test
    public void setPlaybackState_updatesSeekBarProgress() {
        // Set duration first to avoid progress being capped at default max (100)
        mMediaScrubberView.setDuration(1000);
        PlaybackState state = new PlaybackState.Builder()
                .setState(PlaybackState.STATE_PAUSED, 500, 1.0f)
                .build();
        mMediaScrubberView.setPlaybackState(state);
        SeekBar seekBar = getSeekBar();
        assertEquals(500, seekBar.getProgress());
    }

    @Test
    public void onStopTrackingTouch_dispatchesToSeekListener() {
        MediaScrubberView.OnSeekListener mockListener =
                mock(MediaScrubberView.OnSeekListener.class);
        mMediaScrubberView.setOnSeekListener(mockListener);
        mMediaScrubberView.setDuration(1000);

        SeekBar seekBar = getSeekBar();
        seekBar.setProgress(750);
        // Trigger the listener callback directly via the exposed field.
        mMediaScrubberView.mOnSeekBarChangeListener.onStopTrackingTouch(seekBar);

        verify(mockListener).onSeek(750);
    }

    private SeekBar getSeekBar() {
        return (SeekBar) mMediaScrubberView.getChildAt(0);
    }
}
