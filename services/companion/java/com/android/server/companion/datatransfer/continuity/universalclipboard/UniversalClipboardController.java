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
import com.android.server.companion.datatransfer.continuity.FeatureController;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipChangedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferChunkMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferStartMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.IncomingClipDataTransferManager;
import com.android.server.companion.datatransfer.continuity.universalclipboard.transfer.OutgoingClipDataTransferManager;
import java.util.Objects;

public class UniversalClipboardController extends FeatureController {

    private final Context mContext;

    private final IncomingClipDataTransferManager mIncomingClipDataTransferManager;
    private final OutgoingClipDataTransferManager mOutgoingClipDataTransferManager;

    public UniversalClipboardController(
            @NonNull Context context,
            int userId,
            @NonNull TaskContinuityMessenger taskContinuityMessenger,
            @NonNull IncomingClipDataTransferManager incomingClipDataTransferManager,
            @NonNull OutgoingClipDataTransferManager outgoingClipDataTransferManager) {
        super(userId, taskContinuityMessenger);
        mContext = Objects.requireNonNull(context);
        mIncomingClipDataTransferManager = Objects.requireNonNull(incomingClipDataTransferManager);
        mOutgoingClipDataTransferManager = Objects.requireNonNull(outgoingClipDataTransferManager);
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

        mOutgoingClipDataTransferManager.sendCurrentClip();

        EncodedClipDescription description =
                new EncodedClipDescription.Builder()
                        .setLabel(
                                clipData.getDescription().getLabel() != null
                                        ? clipData.getDescription().getLabel().toString()
                                        : null)
                        .setIsSensitive(
                                clipData.getDescription().getExtras() != null
                                        && clipData.getDescription()
                                                .getExtras()
                                                .getBoolean(
                                                        ClipDescription.EXTRA_IS_SENSITIVE, false))
                        .setTimestampMs(clipData.getDescription().getTimestamp())
                        .build();

        UniversalClipboardClipChangedMessage clipChangedMessage =
                new UniversalClipboardClipChangedMessage.Builder()
                        .setDescription(description)
                        .setItemCount(clipData.getItemCount())
                        .build();

        TaskContinuityMessenger.SendMessageResult sendChangedMessageResult =
                mTaskContinuityMessenger.sendMessage(
                        new TaskContinuityMessage.Builder().setData(clipChangedMessage).build());

        if (sendChangedMessageResult != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
            Slog.e(getTag(), "Failed to send clip changed message");
            return;
        }
    }

    @Override
    protected void onUniversalClipboardClipTransferStartMessageReceived(
            int associationId, @NonNull UniversalClipboardClipTransferStartMessage metadata) {

        Slog.i(getTag(), "Received Universal Clipboard metadata from " + associationId);
        mIncomingClipDataTransferManager.startTransfer(
                metadata.transferId(), metadata.expectedChunkCount());
    }

    @Override
    protected void onUniversalClipboardClipItemRequestMessageReceived(
            int associationId, @NonNull UniversalClipboardClipItemRequestMessage message) {
        Slog.i(getTag(), "Received Universal Clipboard clip item request from " + associationId);
        mOutgoingClipDataTransferManager.sendClipItemToAssociation(
                associationId, message.description(), message.itemId());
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
            IClipboard clipboard =
                    (IClipboard) mContext.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipDescription localClipDescription =
                    clipboard.getPrimaryClipDescription(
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
                clipboard.setPrimaryClip(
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
