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

package com.android.server.companion.datatransfer.continuity.universalclipboard;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.IClipboard;
import android.os.Binder;
import android.util.Slog;

import com.android.internal.R;
import com.android.server.companion.datatransfer.continuity.FeatureController;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.Proto;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipData;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipChangedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferChunkMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferStartMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.IncomingClipDataTransferManager;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public class UniversalClipboardController extends FeatureController {

    private final Context mContext;

    private final IncomingClipDataTransferManager mIncomingClipDataTransferManager;
    private final ClipDataEncoder mClipDataEncoder;

    private final IClipboard mClipboard;
    private final int mMaxChunkSize;
    private final int mMaxChunkCount;
    private final ToastPresenter mToastPresenter;

    public UniversalClipboardController(
            @NonNull Context context,
            int userId,
            int maxChunkSize,
            int maxChunkCount,
            @NonNull TaskContinuityMessenger taskContinuityMessenger,
            IClipboard clipboard,
            @NonNull IncomingClipDataTransferManager incomingClipDataTransferManager,
            @NonNull ClipDataEncoder clipDataEncoder,
            @NonNull ToastPresenter toastPresenter) {
        super(userId, taskContinuityMessenger);
        mContext = Objects.requireNonNull(context);
        mIncomingClipDataTransferManager = Objects.requireNonNull(incomingClipDataTransferManager);
        mClipDataEncoder = Objects.requireNonNull(clipDataEncoder);
        mClipboard = clipboard;
        mMaxChunkSize = maxChunkSize;
        mMaxChunkCount = maxChunkCount;
        mToastPresenter = Objects.requireNonNull(toastPresenter);
    }

    public void sendClip(@Nullable ClipData clipData) {
        if (!isEnabled()) {
            return;
        }

        if (clipData == null || isClipRemote(clipData)) {
            return;
        }

        if (mTaskContinuityMessenger.getConnectedAssociations().isEmpty()) {
            Slog.i(getTag(), "No enabled associations available");
            return;
        }

        EncodedClipData encodedClipData = mClipDataEncoder.encode(clipData);
        List<byte[]> chunks;
        try {
            chunks = Proto.toChunkedBytes(encodedClipData, mMaxChunkSize);
        } catch (IOException e) {
            Slog.e(getTag(), "Failed to encode clip data", e);
            return;
        }

        if (chunks.size() > mMaxChunkCount) {
            Slog.w(
                    getTag(),
                    "Clip size exceeds the maximum chunk count "
                            + mMaxChunkCount
                            + ". Found "
                            + chunks.size()
                            + " chunks.");
            return;
        }

        String transferId = UUID.randomUUID().toString();
        UniversalClipboardClipTransferStartMessage metadata =
                new UniversalClipboardClipTransferStartMessage.Builder()
                        .setTransferId(transferId)
                        .setDeviceId(String.valueOf(mContext.getDeviceId()))
                        .setExpectedChunkCount(chunks.size())
                        .build();

        TaskContinuityMessage metadataMessage =
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipTransferStartMessage(metadata)
                        .build();
        TaskContinuityMessenger.SendMessageResult sendMessageResult =
                mTaskContinuityMessenger.sendMessage(metadataMessage);
        if (sendMessageResult != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
            Slog.e(
                    getTag(),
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
                    new TaskContinuityMessage.Builder()
                            .setUniversalClipboardClipTransferChunkMessage(chunk)
                            .build();

            TaskContinuityMessenger.SendMessageResult result =
                    mTaskContinuityMessenger.sendMessage(chunkMessage);

            if (result != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
                Slog.e(
                        getTag(),
                        "Failed to send chunk " + chunk.chunkId() + " for transfer " + transferId);
                return;
            }
        }

        UniversalClipboardClipChangedMessage clipChangedMessage =
                new UniversalClipboardClipChangedMessage.Builder()
                        .setCreationTimestampMs(clipData.getDescription().getTimestamp())
                        .build();

        TaskContinuityMessenger.SendMessageResult sendChangedMessageResult =
                mTaskContinuityMessenger.sendMessage(
                        new TaskContinuityMessage.Builder()
                                .setUniversalClipboardClipChangedMessage(clipChangedMessage)
                                .build());

        if (sendChangedMessageResult != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
            Slog.e(getTag(), "Failed to send clip changed message");
            return;
        }

        mToastPresenter.showToast(
                mContext.getText(R.string.universal_clipboard_transferred_to_nearby_devices));
    }

    @Override
    protected void onUniversalClipboardClipTransferStartMessageReceived(
            int associationId, @NonNull UniversalClipboardClipTransferStartMessage metadata) {

        Slog.i(getTag(), "Received Universal Clipboard metadata from " + associationId);
        mIncomingClipDataTransferManager.startTransfer(
                metadata.transferId(), metadata.expectedChunkCount());
    }

    @Override
    protected void onUniversalClipboardClipTransferChunkMessageReceived(
            int associationId, @NonNull UniversalClipboardClipTransferChunkMessage chunkData) {

        ClipData newClipToSet =
                mIncomingClipDataTransferManager.processChunk(
                        chunkData.transferId(), chunkData.chunkId(), chunkData.chunkContent());

        if (newClipToSet == null) {
            return;
        }

        final long ident = Binder.clearCallingIdentity();
        try {

            ClipDescription localClipDescription =
                    mClipboard.getPrimaryClipDescription(
                            mContext.getOpPackageName(),
                            mContext.getAttributionTag(),
                            mUserId,
                            mContext.getDeviceId());
            if (localClipDescription != null
                    && localClipDescription.getTimestamp()
                            >= newClipToSet.getDescription().getTimestamp()) {
                Slog.i(
                        getTag(),
                        "Received clip is copied later than local clip, ignore the new clip and"
                                + " keep local clip");
            } else {
                mClipboard.setPrimaryClip(
                        newClipToSet,
                        mContext.getOpPackageName(),
                        mContext.getAttributionTag(),
                        mUserId,
                        mContext.getDeviceId());
                Slog.i(getTag(), "Successfully set new remote clip");
            }
        } catch (Exception e) {
            Slog.e(getTag(), "Error when trying to set primary clip", e);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @NonNull
    @Override
    protected String getTag() {
        return UniversalClipboardController.class.getSimpleName();
    }

    private boolean isClipRemote(ClipData clipData) {
        return clipData.getDescription() != null
                && clipData.getDescription().getExtras() != null
                && clipData.getDescription()
                        .getExtras()
                        .getBoolean(ClipDescription.EXTRA_IS_REMOTE_DEVICE, false);
    }
}
