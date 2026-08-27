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

package com.android.server.companion.datatransfer.continuity.universalclipboard.transfer;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Represents an active incoming data transfer for Universal Clipboard. */
public class IncomingClipDataTransfer {
    private static final String TAG = IncomingClipDataTransfer.class.getSimpleName();

    public static final int MAX_ITEM_COUNT = 100;

    private final int mAssociationId;
    private final EncodedClipDescription mEncodedClipDescription;
    private final int mItemCount;
    private final long mReceivedTimestampMs;

    @GuardedBy("this")
    private boolean mIsCancelled = false;

    @GuardedBy("this")
    private final List<EncodedClipDataItem> mItems = new ArrayList<>();

    public IncomingClipDataTransfer(
            int associationId,
            @NonNull EncodedClipDescription encodedClipDescription,
            int itemCount) {
        mAssociationId = associationId;
        mEncodedClipDescription = Objects.requireNonNull(encodedClipDescription);
        mItemCount = itemCount;
        mReceivedTimestampMs = System.currentTimeMillis();
        if (mItemCount > MAX_ITEM_COUNT) {
            mIsCancelled = true;
        }
    }

    public long getReceivedTimestampMs() {
        return mReceivedTimestampMs;
    }

    public boolean isFinished() {
        synchronized (this) {
            return !mIsCancelled && mItems.size() == mItemCount;
        }
    }

    public int getAssociationId() {
        return mAssociationId;
    }

    @NonNull
    public EncodedClipDescription getClipDescription() {
        return mEncodedClipDescription;
    }

    @Nullable
    public List<EncodedClipDataItem> getItems() {
        synchronized (this) {
            if (!isFinished()) {
                return null;
            }
            return new ArrayList<>(mItems);
        }
    }

    /**
     * Returns the index of the next clip data item to request. If the transfer is done, returns -1.
     */
    public int getNextClipDataItemToRequest() {
        synchronized (this) {
            if (isFinished() || mIsCancelled) {
                return -1;
            }
            return mItems.size();
        }
    }

    public void addClipItem(int index, @NonNull EncodedClipDataItem item) {
        synchronized (this) {
            Objects.requireNonNull(item);

            if (getNextClipDataItemToRequest() != index) {
                Slog.w(
                        TAG,
                        "Item index mismatch. Expected: " + mItems.size() + ", but got: " + index);
                mIsCancelled = true;
                return;
            }

            mItems.add(item);
        }
    }
}
