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

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.IClipboard;
import android.os.Binder;
import android.os.PersistableBundle;
import android.os.ServiceManager;
import android.text.Html;
import android.util.ArrayMap;
import android.util.Slog;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;

import com.android.framework.protobuf.ByteString;
import com.android.server.companion.datatransfer.continuity.FeatureController;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipChunkData;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipMetadata;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

public class UniversalClipboardController extends FeatureController {

    private static final int CHUNK_SIZE = 512 * 1024; // 512KB for a single chunk

    private final Context mContext;

    private final ArrayMap<String, ActiveTransfer> mActiveTransfers = new ArrayMap<>();

    private final IClipboard mClipboard;

    private final Object mLock = new Object();

    public UniversalClipboardController(
            @NonNull Context context,
            int userId,
            @NonNull TaskContinuityMessenger taskContinuityMessenger) {
        super(userId, taskContinuityMessenger);
        mContext = Objects.requireNonNull(context);

        mClipboard = (IClipboard) ServiceManager.getService(Context.CLIPBOARD_SERVICE);
    }

    @VisibleForTesting
    UniversalClipboardController(
            @NonNull Context context,
            int userId,
            @NonNull TaskContinuityMessenger taskContinuityMessenger,
            IClipboard clipboard) {
        super(userId, taskContinuityMessenger);
        mContext = Objects.requireNonNull(context);

        mClipboard = clipboard;
    }

    public void sendClip(ClipData clipData) {
        int[] connectedAssociationsWithUniversalClipboardEnabled =
                mTaskContinuityMessenger.getConnectedAssociations().stream()
                        .filter(
                                associationInfo ->
                                        (associationInfo.getSystemDataSyncFlags()
                                                        & CompanionDeviceManager
                                                                .FLAG_UNIVERSAL_CLIPBOARD)
                                                != 0)
                        .mapToInt(AssociationInfo::getId)
                        .toArray();
        if (connectedAssociationsWithUniversalClipboardEnabled.length == 0) {
            Slog.i(getTag(), "No enabled associations available");
            return;
        }

        String contentToSend = null;
        String mimeType = null;
        for (int i = 0; i < clipData.getItemCount(); i++) {
            if (clipData.getItemAt(i).getHtmlText() != null
                    && !clipData.getItemAt(i).getHtmlText().isBlank()) {
                contentToSend = clipData.getItemAt(i).getHtmlText();
                mimeType = ClipDescription.MIMETYPE_TEXT_HTML;
                break;
            } else if (clipData.getItemAt(i).getText() != null
                    && !clipData.getItemAt(i).getText().isEmpty()) {
                contentToSend = clipData.getItemAt(i).getText().toString();
                mimeType = ClipDescription.MIMETYPE_TEXT_PLAIN;
                break;
            }
        }

        if (contentToSend == null) {
            Slog.w(getTag(), "Unsupported clip data type. Aborting.");
            return;
        }

        String transferId = UUID.randomUUID().toString();
        ClipDescription description = clipData.getDescription();
        byte[] textBytes = contentToSend.getBytes(StandardCharsets.UTF_8);
        boolean isSensitive =
                description != null
                        && description.getExtras() != null
                        && description
                                .getExtras()
                                .getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false);
        long timestamp =
                description == null ? System.currentTimeMillis() : description.getTimestamp();
        UniversalClipboardClipMetadata metadata =
                new UniversalClipboardClipMetadata.Builder()
                        .setTransferId(transferId)
                        .setSensitive(isSensitive)
                        .setMimeType(mimeType)
                        .setTotalSize(textBytes.length)
                        .setTimestampWhenCopiedMs(timestamp)
                        .build();

        TaskContinuityMessage metadataMessage =
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipMetadata(metadata)
                        .build();
        TaskContinuityMessenger.SendMessageResult sendMessageResult =
                mTaskContinuityMessenger.sendMessage(
                        connectedAssociationsWithUniversalClipboardEnabled, metadataMessage);
        if (sendMessageResult != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
            Slog.e(getTag(), "Failed to send clip metadata due to " + sendMessageResult.name());
            return;
        }

        int totalChunks = (int) Math.ceil((double) textBytes.length / CHUNK_SIZE);

        for (int i = 0; i < totalChunks; i++) {
            int offset = i * CHUNK_SIZE;

            int length = Math.min(CHUNK_SIZE, textBytes.length - offset);

            byte[] chunkPayload = Arrays.copyOfRange(textBytes, offset, offset + length);
            boolean isFinalChunk = (i == totalChunks - 1);

            UniversalClipboardClipChunkData chunk =
                    new UniversalClipboardClipChunkData.Builder()
                            .setTransferId(transferId)
                            .setChunkId(i)
                            .setIsFinalChunk(isFinalChunk)
                            .setChunkContent(ByteString.copyFrom(chunkPayload))
                            .build();

            TaskContinuityMessage chunkMessage =
                    new TaskContinuityMessage.Builder()
                            .setUniversalClipboardClipChunkData(chunk)
                            .build();

            TaskContinuityMessenger.SendMessageResult result =
                    mTaskContinuityMessenger.sendMessage(
                            connectedAssociationsWithUniversalClipboardEnabled, chunkMessage);

            if (result != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
                Slog.e(getTag(), "Failed to send chunk " + i + " for transfer " + transferId);
            }
        }
    }

    @Override
    protected void onUniversalClipboardClipMetadataReceived(
            int associationId, @NonNull UniversalClipboardClipMetadata metadata) {

        Slog.i(getTag(), "Received Universal Clipboard metadata from " + associationId);
        startNewTransfer(metadata.transferId(), metadata);
    }

    @Override
    protected void onUniversalClipboardClipChunkDataReceived(
            int associationId, @NonNull UniversalClipboardClipChunkData chunkData) {

        String transferId = chunkData.transferId();
        ActiveTransfer transfer = null;
        ClipData newClipToSet = null;

        synchronized (mLock) {
            transfer = mActiveTransfers.get(transferId);

            if (transfer == null) {
                return;
            }

            if (chunkData.chunkId() != transfer.expectedChunkId) {
                Slog.e(getTag(), "Received out of order chunk data. Ignoring incoming chunks");
                mActiveTransfers.remove(transferId);
                return;
            }

            try {
                transfer.textStream.write(chunkData.chunkContent().toByteArray());
            } catch (IOException e) {
                Slog.e(getTag(), "Error when trying to write to byte stream", e);
                mActiveTransfers.remove(transferId);
                return;
            }

            if (chunkData.isFinalChunk()) {

                if (transfer.metadata.mimeType().equals(ClipDescription.MIMETYPE_TEXT_HTML)) {
                    String htmlContent = transfer.textStream.toString(StandardCharsets.UTF_8);
                    newClipToSet =
                            ClipData.newHtmlText(
                                    "Remote HTML clip",
                                    Html.fromHtml(htmlContent, Html.FROM_HTML_MODE_COMPACT),
                                    htmlContent);
                } else if (transfer.metadata
                        .mimeType()
                        .equals(ClipDescription.MIMETYPE_TEXT_PLAIN)) {
                    newClipToSet =
                            ClipData.newPlainText(
                                    "Remote plain text clip",
                                    transfer.textStream.toString(StandardCharsets.UTF_8));
                }
                mActiveTransfers.remove(transferId);
            } else {
                transfer.expectedChunkId++;
                return;
            }
        }

        if (newClipToSet == null) {
            Slog.e(getTag(), "Received unsupported type of content, aborting");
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
                            >= transfer.metadata.timestampWhenCopiedMs()) {
                Slog.i(
                        getTag(),
                        "Received clip is copied later than local clip, ignore the new clip and keep local clip");

            } else {
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean(
                        ClipDescription.EXTRA_IS_SENSITIVE, transfer.metadata.isSensitive());
                extras.putBoolean(ClipDescription.EXTRA_IS_REMOTE_DEVICE, true);
                newClipToSet.getDescription().setExtras(extras);
                newClipToSet
                        .getDescription()
                        .setTimestamp(transfer.metadata.timestampWhenCopiedMs());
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

    private void startNewTransfer(
            String transferId, UniversalClipboardClipMetadata universalClipboardClipMetadata) {
        synchronized (mLock) {
            mActiveTransfers.put(transferId, new ActiveTransfer(universalClipboardClipMetadata));
        }
    }

    private static class ActiveTransfer {
        final UniversalClipboardClipMetadata metadata;
        final ByteArrayOutputStream textStream;
        int expectedChunkId = 0;

        ActiveTransfer(UniversalClipboardClipMetadata metadata) {
            this.metadata = metadata;
            this.textStream = new ByteArrayOutputStream();
        }
    }
}
