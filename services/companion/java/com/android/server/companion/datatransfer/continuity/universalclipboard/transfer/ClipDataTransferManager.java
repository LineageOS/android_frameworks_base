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
import android.util.ArrayMap;
import android.util.Slog;

import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipChunkData;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipMetadata;

import java.util.Objects;

/** Manages active data transfers for Universal Clipboard. */
public class ClipDataTransferManager {
    private static final String TAG = ClipDataTransferManager.class.getSimpleName();

    private final ArrayMap<String, ClipDataTransfer> mActiveTransfers = new ArrayMap<>();

    /**
     * Starts a new data transfer.
     *
     * @param metadata The metadata for the new transfer.
     * @return true if the transfer was started successfully, false if a transfer with the same ID
     *     already exists.
     */
    public boolean startDataTransfer(@NonNull UniversalClipboardClipMetadata metadata) {
        Objects.requireNonNull(metadata);
        String transferId = metadata.transferId();
        synchronized (mActiveTransfers) {
            if (mActiveTransfers.containsKey(transferId)) {
                Slog.w(TAG, "Transfer already exists for ID: " + transferId);
                return false;
            }
            mActiveTransfers.put(
                    transferId,
                    new ClipDataTransfer(
                            metadata.label(),
                            metadata.mimeType(),
                            metadata.isSensitive(),
                            metadata.timestampWhenCopiedMs(),
                            metadata.expectedChunkCount()));
        }
        return true;
    }

    /**
     * Processes a chunk of data for an active transfer.
     *
     * @param chunk The chunk of data to process.
     * @return The completed {@link ClipData} if the transfer is finished, null otherwise.
     */
    @Nullable
    public ClipData processChunk(@NonNull UniversalClipboardClipChunkData chunk) {
        Objects.requireNonNull(chunk);
        String transferId = chunk.transferId();
        synchronized (mActiveTransfers) {
            ClipDataTransfer transfer = mActiveTransfers.get(transferId);
            if (transfer == null) {
                Slog.w(TAG, "No active transfer found for ID: " + transferId);
                return null;
            }

            transfer.addChunk(chunk.chunkId(), chunk.chunkContent());

            if (transfer.getState() != ClipDataTransfer.State.TRANSFERRING) {
                Slog.i(
                        TAG,
                        "Transfer " + transferId + " completed with state: " + transfer.getState());
                mActiveTransfers.remove(transferId);
            }

            return transfer.getClipData();
        }
    }
}
