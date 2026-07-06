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

import android.annotation.NonNull;
import android.annotation.WorkerThread;
import android.os.PersistableBundle;
import android.util.Log;

import java.util.Objects;

/**
 * Helper class that formats and writes egress validation audit logs asynchronously
 * to the PCC sandbox manager.
 */
final class EgressAuditLogger {
    private static final String TAG = "EgressAuditLogger";

    private final EgressValidationHelper mEgressValidationHelper;

    EgressAuditLogger(final EgressValidationHelper egressValidationHelper) {
        mEgressValidationHelper = egressValidationHelper;
    }

    /**
     * Audits an egress event (request or response), resolving and
     * appending all associated hints.
     */
    @WorkerThread
    void writeEgressEventToAuditLog(@NonNull final EgressEvent event) {
        Objects.requireNonNull(event, "event must not be null");

        final PccSandboxManagerInternal pccManager =
                mEgressValidationHelper.mInjector.getPccSandboxManagerInternal();
        if (pccManager == null) {
            Log.w(TAG, "writeEgressEventToAuditLog: PccSandboxManagerInternal not available.");
            return;
        }

        final PersistableBundle bundle = new PersistableBundle();
        event.writeFeatureToBundle(bundle);

        Log.d(TAG, "Auditing egress event for package " + event.getPackageName()
                + ", user " + event.getUserId());
        pccManager.writeToAuditLog(bundle, event.getPackageName(), event.getUserId());
    }
}
