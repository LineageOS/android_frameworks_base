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

package com.android.server.privatecompute;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.util.Log;

import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;

/**
 * JobService that performs periodic maintenance for PCC egress, including pruning
 * stale egress validation session data and initializing Content Protection model state.
 */
public final class PccEgressPeriodicService extends JobService {
    private static final String TAG = "PccEgressPeriodicService";

    @Override
    public boolean onStartJob(JobParameters params) {
        Log.d(TAG, "Periodic cleanup job started.");
        final PccSandboxManagerInternal localService =
                LocalServices.getService(PccSandboxManagerInternal.class);
        if (localService != null) {
            BackgroundThread.getExecutor().execute(() -> {
                localService.onPeriodicCleanupJob();
                jobFinished(params, false);
                Log.d(TAG, "Periodic cleanup job finished.");
            });
            return true;
        }
        Log.w(TAG, "PccSandboxManagerInternal instance not found via LocalServices.");
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
