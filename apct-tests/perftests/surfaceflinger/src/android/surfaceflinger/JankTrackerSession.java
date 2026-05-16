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

package android.surfaceflinger;

import android.view.SurfaceControl;
import android.view.SurfaceControl.JankData;
import android.view.SurfaceControl.OnJankDataListener;
import android.view.SurfaceControl.OnJankDataListenerRegistration;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A session manager for tracking missed and total frames using SurfaceControl's JankTracker.
 */
public class JankTrackerSession implements AutoCloseable, OnJankDataListener {
    private static final String TAG = "JankTrackerSession";


    private final List<OnJankDataListenerRegistration> mRegistrations = new ArrayList<>();
    private final Object mLock = new Object();
    private int mMissedFrames = 0;
    private int mTotalFrames = 0;
    private double mWeightedJank = 0.0;
    private long mAnimationTimeNanos = 0;
    private CountDownLatch mLastFrameLatch = new CountDownLatch(1);
    private long mMinVsyncId = Long.MAX_VALUE;
    private long mMaxVsyncId = -1;
    private long mMaxReceivedVsyncId = -1;

    @Override
    public void onJankDataAvailable(List<JankData> jankDataList) {
        synchronized (mLock) {
            for (JankData jankData : jankDataList) {
                long vsyncId = jankData.getVsyncId();
                if (mMinVsyncId == Long.MAX_VALUE || mMaxVsyncId == -1) {
                    continue;
                }
                if (vsyncId < mMinVsyncId || vsyncId > mMaxVsyncId) {
                    continue;
                }
                mMaxReceivedVsyncId = Math.max(mMaxReceivedVsyncId, vsyncId);
                mTotalFrames++;
                long frameInterval = jankData.getFrameIntervalNanos();
                long presentDelay = jankData.getPresentDelayNanos();
                int jankType = jankData.getJankType();
                if (jankType != JankData.JANK_NONE) {
                    mMissedFrames++;
                    mWeightedJank += jankData.getJankScore();
                    mAnimationTimeNanos += frameInterval + Math.max(presentDelay, 0);
                } else {
                    mAnimationTimeNanos += frameInterval;
                }
                if (vsyncId == mMaxVsyncId) {
                    mLastFrameLatch.countDown();
                }
            }
        }
    }

    public JankTrackerSession(List<SurfaceControl> surfaceControls) {
        for (SurfaceControl sc : surfaceControls) {
            mRegistrations.add(sc.addOnJankDataListener(this));
        }
    }

    public static class Result {
        public final int mMissedFrames;
        public final int mTotalFrames;
        public final double mWeightedJankPerSec;

        public Result(int missedFrames, int totalFrames, double weightedJankPerSec) {
            mMissedFrames = missedFrames;
            mTotalFrames = totalFrames;
            mWeightedJankPerSec = weightedJankPerSec;
        }
    }

    Result getResult() {
        synchronized (mLock) {
            double scorePerSecond = 0.0;
            if (mAnimationTimeNanos != 0) {
                double durationSeconds = (double) mAnimationTimeNanos / TimeUnit.SECONDS.toNanos(1);
                scorePerSecond = mWeightedJank / durationSeconds;
            }
            return new Result(mMissedFrames, mTotalFrames, scorePerSecond);
        }
    }

    void recordVsyncId(long vsyncId) {
        synchronized (mLock) {
            mMinVsyncId = Math.min(mMinVsyncId, vsyncId);
            mMaxVsyncId = Math.max(mMaxVsyncId, vsyncId);
        }
    }

    void reset() {
        synchronized (mLock) {
            mMissedFrames = 0;
            mTotalFrames = 0;
            mWeightedJank = 0.0;
            mAnimationTimeNanos = 0;
            mMinVsyncId = Long.MAX_VALUE;
            mMaxVsyncId = -1;
            mMaxReceivedVsyncId = -1;
            mLastFrameLatch = new CountDownLatch(1);
        }
    }

    Result flushAndWaitForResult() {
        for (OnJankDataListenerRegistration reg : mRegistrations) {
            reg.flush();
        }
        try {
            mLastFrameLatch.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        return getResult();
    }

    @Override
    public void close() {
        // Flush any pending jank data
        for (OnJankDataListenerRegistration reg : mRegistrations) {
            reg.flush();
        }
        // Wait for asynchronous binder callbacks to be delivered up to the last VSync ID
        try {
            mLastFrameLatch.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }

        for (OnJankDataListenerRegistration reg : mRegistrations) {
            reg.release();
        }
        mRegistrations.clear();
    }
}
