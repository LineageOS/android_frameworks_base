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
import android.content.ClipData;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ClipDataEncoder;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;

import java.util.List;
import java.util.Objects;

/** Manages active data transfers for Universal Clipboard. */
public class IncomingClipDataTransferManager {
    private static final String TAG = IncomingClipDataTransferManager.class.getSimpleName();

    private final ClipDataEncoder mClipDataEncoder;
    private final TaskContinuityMessenger mTaskContinuityMessenger;

    @GuardedBy("this")
    private IncomingClipDataTransfer mActiveTransfer = null;

    public IncomingClipDataTransferManager(
            @NonNull ClipDataEncoder clipDataEncoder,
            @NonNull TaskContinuityMessenger taskContinuityMessenger) {
        mClipDataEncoder = Objects.requireNonNull(clipDataEncoder);
        mTaskContinuityMessenger = Objects.requireNonNull(taskContinuityMessenger);
    }

    /**
     * Starts a new transfer if the incoming clip is newer than the active transfer.
     *
     * @param associationId The ID of the association.
     * @param encodedClipDescription The encoded clip description.
     * @param itemCount The number of items in the clip.
     */
    public void maybeStartTransfer(
            int associationId,
            @NonNull EncodedClipDescription encodedClipDescription,
            int itemCount) {
        if (itemCount <= 0) {
            Slog.i(TAG, "Ignoring clip changed message as it has no items.");
            return;
        }
        synchronized (this) {
            long timestamp = encodedClipDescription.timestampMs();
            if (mActiveTransfer != null
                    && mActiveTransfer.getClipDescription().timestampMs() >= timestamp) {
                Slog.i(TAG, "Ignoring clip changed message as active transfer is newer.");
                return;
            } else if (mActiveTransfer != null) {
                cancelActiveTransfer();
            }

            mActiveTransfer =
                    new IncomingClipDataTransfer(associationId, encodedClipDescription, itemCount);

            int nextItemId = mActiveTransfer.getNextClipDataItemToRequest();
            if (nextItemId != -1) {
                sendRequestMessage(nextItemId);
            } else {
                cancelActiveTransfer();
            }
        }
    }

    /**
     * Processes a clip item response for the active transfer.
     *
     * @param associationId The ID of the association.
     * @param message The UniversalClipboardClipItemRequestResponseMessage.
     * @return The completed {@link ClipData} if the transfer is finished, null otherwise.
     */
    @Nullable
    public ClipData processClipItemResponse(
            int associationId, @NonNull UniversalClipboardClipItemRequestResponseMessage message) {
        synchronized (this) {
            if (mActiveTransfer == null) {
                Slog.w(TAG, "No active transfer to process clip item response.");
                return null;
            }

            if (mActiveTransfer.getAssociationId() != associationId) {
                Slog.w(TAG, "Active transfer association ID does not match item response association ID.");
                return null;
            }

            if (mActiveTransfer.getClipDescription().timestampMs()
                    != message.description().timestampMs()) {
                Slog.w(TAG, "Active transfer timestamp does not match item response timestamp.");
                return null;
            }

            EncodedClipDataItem item = message.item();
            if (item == null) {
                Slog.w(TAG, "Received null clip data in response.");
                cancelActiveTransfer();
                return null;
            }

            mActiveTransfer.addClipItem(message.itemId(), item);

            ClipData newClipToSet = null;
            if (mActiveTransfer.isFinished()) {
                List<EncodedClipDataItem> items = mActiveTransfer.getItems();
                if (items != null) {
                    newClipToSet =
                            mClipDataEncoder.decode(mActiveTransfer.getClipDescription(), items);
                }
                mActiveTransfer = null;
            } else {
                int nextItemId = mActiveTransfer.getNextClipDataItemToRequest();
                if (nextItemId != -1) {
                    sendRequestMessage(nextItemId);
                } else {
                    cancelActiveTransfer();
                }
            }

            return newClipToSet;
        }
    }

    private void cancelActiveTransfer() {
        synchronized (this) {
            mActiveTransfer = null;
        }
    }

    @GuardedBy("this")
    private void sendRequestMessage(int itemId) {
        synchronized (this) {
            if (mActiveTransfer == null) {
                return;
            }
            EncodedClipDescription desc = mActiveTransfer.getClipDescription();
            UniversalClipboardClipItemRequestMessage message =
                    new UniversalClipboardClipItemRequestMessage.Builder()
                            .setDescription(desc)
                            .setItemId(itemId)
                            .build();

            mTaskContinuityMessenger.sendMessage(
                    mActiveTransfer.getAssociationId(),
                    new TaskContinuityMessage.Builder().setData(message).build());
        }
    }
}
