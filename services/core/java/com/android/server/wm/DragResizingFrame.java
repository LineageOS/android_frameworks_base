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

package com.android.server.wm;

import static android.os.Trace.TRACE_TAG_WINDOW_MANAGER;

import android.annotation.NonNull;
import android.os.IBinder;
import android.os.Trace;
import android.util.Slog;
import android.view.SurfaceControl;

/**
 * Used to wait for the callers (the client and the window decoration) to provide the transactions
 * of a specific frame. Once it collects both transactions, it will apply them.
 */
class DragResizingFrame {
    private static final String TAG = "DragResizingFrame";

    static final int CLIENT = 0;
    static final int DECOR = 1;
    private static final int SIZE = DECOR + 1;

    private IBinder mWindow = null;
    private int mSeqId = Integer.MIN_VALUE;

    private final SurfaceControl.Transaction[] mTransactions =
            new SurfaceControl.Transaction[SIZE];
    private int mTransactionCount = 0;

    DragResizingFrame(@NonNull IBinder window, int seqId) {
        mWindow = window;
        mSeqId = seqId;
        for (int i = 0; i < SIZE; i++) {
            Trace.asyncTraceBegin(TRACE_TAG_WINDOW_MANAGER, toTraceString(i), seqId);
        }
    }

    boolean isWaitingForTransactions() {
        return mWindow != null;
    }

    void stopWaiting() {
        if (mWindow == null) {
            return;
        }
        for (int i = 0; i < SIZE; i++) {
            if (mTransactions[i] != null) {
                mTransactions[i] = null;
            } else {
                Trace.asyncTraceEnd(TRACE_TAG_WINDOW_MANAGER, toTraceString(i), mSeqId);
            }
        }
        mWindow = null;
        mSeqId = Integer.MIN_VALUE;
        mTransactionCount = 0;
    }

    IBinder getWindow() {
        return mWindow;
    }

    int getSeqId() {
        return mSeqId;
    }

    boolean checkOrApplyTransactions() {
        if (mTransactionCount < SIZE) {
            return false;
        }
        applyTransactions();
        return true;
    }

    void applyTransactions() {
        SurfaceControl.Transaction transaction = null;
        for (SurfaceControl.Transaction t : mTransactions) {
            if (t == null) {
                continue;
            }
            if (transaction == null) {
                transaction = t;
            } else {
                transaction.merge(t);
            }
        }
        if (transaction != null) {
            transaction.apply();
        }
    }

    boolean setTransaction(int caller, SurfaceControl.Transaction t) {
        if (mTransactions[caller] == null) {
            mTransactions[caller] = t;
            Trace.asyncTraceEnd(TRACE_TAG_WINDOW_MANAGER, toTraceString(caller), mSeqId);
            mTransactionCount++;
            return checkOrApplyTransactions();
        } else {
            Slog.w(TAG, callerToString(caller) + " is sending another transaction for " + this);
            mTransactions[caller].merge(t);
        }
        return false;
    }

    @Override
    public String toString() {
        final StringBuilder sb = new StringBuilder("DragResizingFrame{id=").append(mSeqId)
                .append(" count=").append(mTransactionCount);
        for (int i = 0; i < SIZE; i++) {
            sb.append(" ").append(callerToString(i)).append("=")
                    .append(mTransactions[i] != null ? mTransactions[i].getId() : 0L);
        }
        return sb.append("}").toString();
    }

    static String callerToString(int caller) {
        return switch (caller) {
            case CLIENT -> "client";
            case DECOR -> "decor";
            default -> "unknown";
        };
    }

    static String toTraceString(int which) {
        return "frame_" + callerToString(which);
    }
}
