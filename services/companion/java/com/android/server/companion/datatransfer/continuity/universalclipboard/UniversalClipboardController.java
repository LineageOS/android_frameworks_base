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
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.server.companion.datatransfer.continuity.FeatureController;
import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipChunkData;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipMetadata;
import com.android.server.companion.datatransfer.continuity.universalclipboard.parser.ClipDataParser;
import com.android.server.companion.datatransfer.continuity.universalclipboard.parser.ParsedClipData;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public class UniversalClipboardController extends FeatureController {

    private static final int CHUNK_SIZE = 512 * 1024; // 512KB for a single chunk

    private final Context mContext;

    private final ClipDataParser mClipDataParser;

    private final ArrayMap<String, ActiveTransfer> mActiveTransfers = new ArrayMap<>();

    private final IClipboard mClipboard;

    private final Object mLock = new Object();

    public UniversalClipboardController(
            @NonNull Context context,
            int userId,
            @NonNull TaskContinuityMessenger taskContinuityMessenger,
            @NonNull ClipDataParser clipDataParser) {
        super(userId, taskContinuityMessenger);
        mContext = Objects.requireNonNull(context);
        mClipDataParser = Objects.requireNonNull(clipDataParser);

        mClipboard = (IClipboard) ServiceManager.getService(Context.CLIPBOARD_SERVICE);
    }

    @VisibleForTesting
    UniversalClipboardController(
            @NonNull Context context,
            int userId,
            @NonNull TaskContinuityMessenger taskContinuityMessenger,
            IClipboard clipboard,
            @NonNull ClipDataParser clipDataParser) {
        super(userId, taskContinuityMessenger);
        mContext = Objects.requireNonNull(context);
        mClipDataParser = Objects.requireNonNull(clipDataParser);

        mClipboard = clipboard;
    }

    public void sendClip(@Nullable ClipData clipData) {
        if (clipData == null || isClipRemote(clipData)) {
            return;
        }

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

        ParsedClipData parsedClipData = mClipDataParser.parse(clipData, CHUNK_SIZE);
        if (parsedClipData == null) {
            Slog.w(getTag(), "Unsupported clip data type. Aborting.");
            return;
        }

        TaskContinuityMessage metadataMessage =
                new TaskContinuityMessage.Builder()
                        .setUniversalClipboardClipMetadata(parsedClipData.metadata())
                        .build();
        TaskContinuityMessenger.SendMessageResult sendMessageResult =
                mTaskContinuityMessenger.sendMessage(
                        connectedAssociationsWithUniversalClipboardEnabled, metadataMessage);
        if (sendMessageResult != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
            Slog.e(getTag(), "Failed to send clip metadata due to " + sendMessageResult.name());
            return;
        }

        for (UniversalClipboardClipChunkData chunk : parsedClipData.chunks()) {
            TaskContinuityMessage chunkMessage =
                    new TaskContinuityMessage.Builder()
                            .setUniversalClipboardClipChunkData(chunk)
                            .build();

            TaskContinuityMessenger.SendMessageResult result =
                    mTaskContinuityMessenger.sendMessage(
                            connectedAssociationsWithUniversalClipboardEnabled, chunkMessage);

            if (result != TaskContinuityMessenger.SendMessageResult.SUCCESS) {
                Slog.e(
                        getTag(),
                        "Failed to send chunk "
                                + chunk.chunkId()
                                + " for transfer "
                                + parsedClipData.metadata().transferId());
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
                                    transfer.metadata.label(),
                                    Html.fromHtml(htmlContent, Html.FROM_HTML_MODE_COMPACT),
                                    htmlContent);
                } else if (transfer.metadata
                        .mimeType()
                        .equals(ClipDescription.MIMETYPE_TEXT_PLAIN)) {
                    newClipToSet =
                            ClipData.newPlainText(
                                    transfer.metadata.label(),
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

    private boolean isClipRemote(ClipData clipData) {
        return clipData.getDescription() != null
                && clipData.getDescription().getExtras() != null
                && clipData.getDescription()
                        .getExtras()
                        .getBoolean(ClipDescription.EXTRA_IS_REMOTE_DEVICE, false);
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
