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
import android.content.ClipDescription;
import android.content.Context;
import android.content.IClipboard;
import android.os.Binder;
import android.util.Slog;
import com.android.internal.R;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ClipDataEncoder;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ToastPresenter;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipData;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDataItem;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferChunkMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferStartMessage;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Manages sending the local primary clipboard data to other connected associations. */
public class OutgoingClipDataTransferManager {

    private static final String TAG = OutgoingClipDataTransferManager.class.getSimpleName();

    private final Context mContext;
    private final int mUserId;
    private final int mMaxChunkSize;
    private final int mMaxChunkCount;
    private final TaskContinuityMessenger mTaskContinuityMessenger;
    private final ClipDataEncoder mClipDataEncoder;
    private final ToastPresenter mToastPresenter;

    public OutgoingClipDataTransferManager(
            @NonNull Context context,
            int userId,
            int maxChunkSize,
            int maxChunkCount,
            @NonNull TaskContinuityMessenger taskContinuityMessenger,
            @NonNull ClipDataEncoder clipDataEncoder,
            @NonNull ToastPresenter toastPresenter) {
        mContext = Objects.requireNonNull(context);
        mUserId = userId;
        mMaxChunkSize = maxChunkSize;
        mMaxChunkCount = maxChunkCount;
        mTaskContinuityMessenger = Objects.requireNonNull(taskContinuityMessenger);
        mClipDataEncoder = Objects.requireNonNull(clipDataEncoder);
        mToastPresenter = Objects.requireNonNull(toastPresenter);
    }

    /** Sends the current primary clip details structure. */
    public void sendCurrentClip() {
        String transferId = UUID.randomUUID().toString();
        ClipData clipData = getPrimaryClip();
        if (clipData == null) {
            return;
        }

        EncodedClipData encodedClipData = mClipDataEncoder.encode(clipData);
        List<byte[]> chunks;
        try {
            chunks = Proto.toChunkedBytes(encodedClipData, mMaxChunkSize);
        } catch (IOException e) {
            Slog.e(TAG, "Failed to encode clip data", e);
            return;
        }

        if (chunks.size() > mMaxChunkCount) {
            Slog.w(
                    TAG,
                    "Clip size exceeds the maximum chunk count "
                            + mMaxChunkCount
                            + ". Found "
                            + chunks.size()
                            + " chunks.");
            return;
        }

        UniversalClipboardClipTransferStartMessage metadata =
                new UniversalClipboardClipTransferStartMessage.Builder()
                        .setTransferId(transferId)
                        .setDeviceId(String.valueOf(mContext.getDeviceId()))
                        .setExpectedChunkCount(chunks.size())
                        .build();

        TaskContinuityMessage metadataMessage =
                new TaskContinuityMessage.Builder().setData(metadata).build();
        TaskContinuityMessenger.SendMessageResult sendMessageResult =
                mTaskContinuityMessenger.sendMessage(metadataMessage);
        if (sendMessageResult != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
            Slog.e(
                    TAG,
                    "Failed to send clip metadata due to "
                            + (sendMessageResult != null
                                    ? sendMessageResult.name()
                                    : "null result"));
            return;
        }

        for (int i = 0; i < chunks.size(); i++) {
            UniversalClipboardClipTransferChunkMessage chunk =
                    new UniversalClipboardClipTransferChunkMessage.Builder()
                            .setTransferId(transferId)
                            .setChunkId(i)
                            .setChunkContent(chunks.get(i))
                            .build();

            TaskContinuityMessage chunkMessage =
                    new TaskContinuityMessage.Builder().setData(chunk).build();

            TaskContinuityMessenger.SendMessageResult result =
                    mTaskContinuityMessenger.sendMessage(chunkMessage);

            if (result != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
                Slog.e(
                        TAG,
                        "Failed to send chunk " + chunk.chunkId() + " for transfer " + transferId);
                return;
            }
        }

        mToastPresenter.showToast(
                mContext.getText(R.string.universal_clipboard_transferred_to_nearby_devices));
    }

    /** Sends the requested clip item to the specific association if it matches the current clip. */
    public void sendClipItemToAssociation(
            int associationId, @NonNull EncodedClipDescription encodedDescription, int itemId) {
        Objects.requireNonNull(encodedDescription);

        ClipData clipData = getPrimaryClip();
        if (clipData == null) {
            sendClipItemRequestResponse(
                    associationId,
                    encodedDescription,
                    itemId,
                    null,
                    UniversalClipboardClipItemRequestResponseMessage.FailureCode
                            .CURRENT_CLIP_DOES_NOT_MATCH);
            return;
        }

        ClipDescription description = clipData.getDescription();
        if (description == null) {
            sendClipItemRequestResponse(
                    associationId,
                    encodedDescription,
                    itemId,
                    null,
                    UniversalClipboardClipItemRequestResponseMessage.FailureCode
                            .CURRENT_CLIP_DOES_NOT_MATCH);
            return;
        }

        String label = description.getLabel() != null ? description.getLabel().toString() : null;
        if (description.getTimestamp() != encodedDescription.timestampMs()
                || !Objects.equals(label, encodedDescription.label())) {
            sendClipItemRequestResponse(
                    associationId,
                    encodedDescription,
                    itemId,
                    null,
                    UniversalClipboardClipItemRequestResponseMessage.FailureCode
                            .CURRENT_CLIP_DOES_NOT_MATCH);
            return;
        }

        if (itemId < 0 || itemId >= clipData.getItemCount()) {
            sendClipItemRequestResponse(
                    associationId,
                    encodedDescription,
                    itemId,
                    null,
                    UniversalClipboardClipItemRequestResponseMessage.FailureCode.ITEM_ID_NOT_FOUND);
            return;
        }

        sendClipItemRequestResponse(
                associationId,
                encodedDescription,
                itemId,
                mClipDataEncoder.encode(clipData.getItemAt(itemId)),
                null);
    }

    private void sendClipItemRequestResponse(
            int associationId,
            @NonNull EncodedClipDescription encodedDescription,
            int itemId,
            @Nullable EncodedClipDataItem item,
            @Nullable UniversalClipboardClipItemRequestResponseMessage.FailureCode failureCode) {
        Objects.requireNonNull(encodedDescription);

        UniversalClipboardClipItemRequestResponseMessage messageData =
                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                        .setDescription(encodedDescription)
                        .setItemId(itemId)
                        .setItem(item)
                        .setFailureCode(failureCode)
                        .build();

        TaskContinuityMessage message =
                new TaskContinuityMessage.Builder().setData(messageData).build();

        TaskContinuityMessenger.SendMessageResult result =
                mTaskContinuityMessenger.sendMessage(associationId, message);
        if (result != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
            Slog.e(
                    TAG,
                    "Failed to send clip item response to association "
                            + associationId
                            + " due to "
                            + (result != null ? result.name() : "null result"));
        }
    }

    @Nullable
    private ClipData getPrimaryClip() {
        final long ident = Binder.clearCallingIdentity();
        try {
            IClipboard clipboard =
                    (IClipboard) mContext.getSystemService(Context.CLIPBOARD_SERVICE);
            return clipboard.getPrimaryClip(
                    mContext.getOpPackageName(),
                    mContext.getAttributionTag(),
                    mUserId,
                    mContext.getDeviceId());
        } catch (Exception e) {
            Slog.e(TAG, "Error when trying to get primary clip", e);
            return null;
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }
}
