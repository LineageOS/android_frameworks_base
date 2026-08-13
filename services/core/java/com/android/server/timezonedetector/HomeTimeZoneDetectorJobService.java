/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.timezonedetector;

import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.os.Environment;
import android.telephony.TelephonyManager;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;

import java.io.File;

public class HomeTimeZoneDetectorJobService extends JobService {
    private static final String TAG = "HomeTimeZoneDetectorJobService";
    private volatile HomeTimeZoneDetector mDetector;
    private volatile boolean mIsStopped = false;

    @Override
    public boolean onStartJob(JobParameters params) {
        Slog.d(TAG, "Starting HomeTimeZoneDetector...");
        runDetection(params);
        return true;
    }

    private void runDetection(JobParameters params) {
        mDetector =
                new HomeTimeZoneDetectorImpl(
                        this,
                        getSystemService(TelephonyManager.class),
                        () -> onDetectionFinished(params),
                        getDataDirectory());

        BackgroundThread.getExecutor()
                .execute(
                        () -> {
                            HomeTimeZoneDetector detector = mDetector;
                            if (detector != null) {
                                detector.runDetection();
                            }
                        });
    }

    @VisibleForTesting
    protected File getDataDirectory() {
        return Environment.getDataSystemDirectory();
    }

    private void onDetectionFinished(JobParameters params) {
        Slog.d(TAG, "Detection finished.");
        if (TimeZoneDetectorService.isHomeTimeZoneSet(this)
                || TimeZoneDetectorService.isHomeTimeZoneOptOut(this)) {
            JobScheduler js = getSystemService(JobScheduler.class);
            if (js != null) {
                js.cancel(TimeZoneDetectorService.HTZ_JOB_ID);
                Slog.i(TAG, "Home time zone found, cancelling job.");
            }
        }
        if (!mIsStopped) {
            callJobFinished(params, false);
        }
        mDetector = null;
    }

    @VisibleForTesting
    protected void callJobFinished(JobParameters params, boolean needsReschedule) {
        jobFinished(params, needsReschedule);
    }

    @VisibleForTesting
    void setDetectorForTests(HomeTimeZoneDetector detector) {
        mDetector = detector;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        mIsStopped = true;
        HomeTimeZoneDetector detector = mDetector;
        if (detector != null) {
            Slog.d(TAG, "Stopping HomeTimeZoneDetector job");
            detector.cancel();
            mDetector = null;
        }
        return false;
    }
}
