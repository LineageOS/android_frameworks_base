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

package com.android.server.companion.datatransfer.continuity.shell;

import android.annotation.NonNull;
import android.annotation.RequiresNoPermission;
import android.companion.datatransfer.continuity.IHandoffRequestCallback;
import android.companion.datatransfer.continuity.TaskContinuityManager;

import java.io.PrintWriter;
import java.util.Objects;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Callback for Handoff shell command request. */
public class OnHandoffShellRequestCallback extends IHandoffRequestCallback.Stub {
    private final PrintWriter mOut;
    private final PrintWriter mErr;
    private final CountDownLatch mLatch = new CountDownLatch(1);
    private int mResultCode;

    public OnHandoffShellRequestCallback(@NonNull PrintWriter out, @NonNull PrintWriter err) {
        mOut = Objects.requireNonNull(out);
        mErr = Objects.requireNonNull(err);
    }

    @RequiresNoPermission
    @Override
    public void onHandoffRequestFinished(int assocId, int taskId, int resultCode) {
        if (resultCode == TaskContinuityManager.HANDOFF_REQUEST_RESULT_SUCCESS) {
            mOut.println("Handoff request succeeded for association "
                    + assocId + " and task " + taskId + ".");
        } else {
            mErr.println("Handoff request failed for association "
                    + assocId + " and task " + taskId + " with code: " + resultCode);
        }
        mResultCode = resultCode;
        mLatch.countDown();
    }

    public int getResultCode() {
        return mResultCode;
    }

    /** Waits for the callback to finish. */
    public boolean await(long timeout, TimeUnit unit) throws InterruptedException {
        return mLatch.await(timeout, unit);
    }

    /** Factory for creating OnHandoffShellRequestCallback. */
    public static class Factory {
        /** Creates a new instance of OnHandoffShellRequestCallback. */
        public OnHandoffShellRequestCallback create(PrintWriter out, PrintWriter err) {
            return new OnHandoffShellRequestCallback(out, err);
        }
    }
}
