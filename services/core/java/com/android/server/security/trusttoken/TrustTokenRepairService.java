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

package com.android.server.security.trusttoken;

import android.annotation.NonNull;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TrustTokenRepairService extends JobService {
    private static final String TAG = "TrustTokenRepairService";

    private static final String NAMESPACE = "trust_token_repair";

    @VisibleForTesting
    static final ComponentName REPAIR_SERVICE_COMPONENT =
            new ComponentName("android", TrustTokenRepairService.class.getName());

    @VisibleForTesting static final int REPAIR_JOB_ID = 1;

    @NonNull private ExecutorService mExecutorService;
    @NonNull private TrustTokenManagerInternal mInternal;

    @Override
    public void onCreate() {
        mExecutorService = Executors.newSingleThreadExecutor(JobHelper.getThreadFactory(TAG));
        mInternal = LocalServices.getService(TrustTokenManagerInternal.class);
    }

    @Override
    public void onDestroy() {
        mExecutorService.close();
    }

    @Override
    public void onNetworkChanged(JobParameters params) {
        // It's required to override this method.
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Slog.i(TAG, "start job " + params.toString());
        mExecutorService.execute(
                () -> {
                    try {
                        mInternal.repair();
                        Slog.i(TAG, "Repair done.");
                    } catch (RuntimeException e) {
                        Slog.e(TAG, "Failed to repair: " + e);
                    }
                    // It shouldn't fail if there's no bug, so there's not much use retrying.
                    jobFinished(params, /* wantsReschedule= */ false);
                });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Slog.i(TAG, "stop job " + params.toString());
        return true;
    }

    static class Scheduler {
        JobScheduler mJobScheduler;

        Scheduler(Context context) {
            mJobScheduler = context.getSystemService(JobScheduler.class).forNamespace(NAMESPACE);
        }

        void scheduleRepair() {
            if (mJobScheduler.getPendingJob(REPAIR_JOB_ID) != null) {
                Slog.i(TAG, "A repair job already exists. Do nothing.");
                return;
            }
            JobInfo.Builder jobInfo =
                    new JobInfo.Builder(REPAIR_JOB_ID, REPAIR_SERVICE_COMPONENT).setExpedited(true);
            if (mJobScheduler.schedule(jobInfo.build()) == JobScheduler.RESULT_SUCCESS) {
                Slog.i(TAG, "Repair scheduled.");
            } else {
                Slog.e(TAG, "Repair failed to schedule.");
            }
        }
    }
}
