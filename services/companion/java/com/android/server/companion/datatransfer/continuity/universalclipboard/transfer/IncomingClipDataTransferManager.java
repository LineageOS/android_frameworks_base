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

import com.android.internal.annotations.GuardedBy;
import com.android.server.companion.datatransfer.continuity.universalclipboard.ClipDataEncoder;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipData;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

/** Manages active data transfers for Universal Clipboard. */
public class IncomingClipDataTransferManager {
    private static final String TAG = IncomingClipDataTransferManager.class.getSimpleName();

    private final int mMaxChunkSize;
    private final int mMaxChunkCount;
    private final ClipDataEncoder mClipDataEncoder;
    private final TimeoutManager mTimeoutManager;

    @GuardedBy("mActiveTransfers")
    private final Map<String, byte[][]> mActiveTransfers = new ArrayMap<>();

    public IncomingClipDataTransferManager(
            @NonNull ClipDataEncoder clipDataEncoder,
            int maxChunkSize,
            int maxChunkCount,
            @NonNull TimeoutManager timeoutManager) {
        mClipDataEncoder = Objects.requireNonNull(clipDataEncoder);
        mMaxChunkSize = maxChunkSize;
        mMaxChunkCount = maxChunkCount;
        mTimeoutManager = Objects.requireNonNull(timeoutManager);
    }

    /**
     * Starts a new data transfer.
     *
     * @param transferId The ID of the transfer.
     * @param expectedChunkCount The expected number of chunks.
     * @return true if the transfer was started successfully, false if a transfer with the same ID
     *     already exists.
     */
    public boolean startTransfer(@NonNull String transferId, int expectedChunkCount) {
        Objects.requireNonNull(transferId);

        if (expectedChunkCount <= 0) {
            Slog.w(TAG, "Metadata indicates no chunks to transfer.");
            return false;
        }

        if (expectedChunkCount > mMaxChunkCount) {
            Slog.w(TAG, "Metadata indicates more chunks than allowed.");
            return false;
        }
        synchronized (mActiveTransfers) {
            if (mActiveTransfers.containsKey(transferId)) {
                Slog.w(TAG, "Transfer already exists for ID: " + transferId);
                return false;
            }

            mActiveTransfers.put(transferId, new byte[expectedChunkCount][]);
            resetTimer(transferId);
        }
        return true;
    }

    private void resetTimer(String transferId) {
        mTimeoutManager.resetTimer(
                transferId,
                () -> {
                    synchronized (mActiveTransfers) {
                        if (mActiveTransfers.containsKey(transferId)) {
                            Slog.w(
                                    TAG,
                                    "Timeout waiting for transfer to complete for " + transferId);
                            mActiveTransfers.remove(transferId);
                        }
                    }
                });
    }

    /**
     * Processes a chunk of data for an active transfer.
     *
     * @param transferId The ID of the transfer.
     * @param chunkId The ID of the chunk.
     * @param chunk The chunk of data to process.
     * @return The completed {@link ClipData} if the transfer is finished, null otherwise.
     */
    @Nullable
    public ClipData processChunk(@NonNull String transferId, int chunkId, @NonNull byte[] chunk) {
        Objects.requireNonNull(transferId);
        Objects.requireNonNull(chunk);

        byte[][] chunks;
        synchronized (mActiveTransfers) {
            chunks = mActiveTransfers.get(transferId);
            if (chunks == null) {
                Slog.w(TAG, "No active transfer found for ID: " + transferId);
                return null;
            }

            if (chunkId < 0 || chunkId >= chunks.length) {
                Slog.w(TAG, "Invalid chunk ID: " + chunkId);
                return null;
            }

            if (chunk.length > mMaxChunkSize) {
                Slog.w(TAG, "Chunk size is larger than allowed.");
                return null;
            }

            if (chunks[chunkId] != null) {
                Slog.w(TAG, "Duplicate chunk ID: " + chunkId);
                return null;
            }

            chunks[chunkId] = chunk;

            for (byte[] bytes : chunks) {
                if (bytes == null) {
                    resetTimer(transferId);
                    return null;
                }
            }

            Slog.i(TAG, "Transfer completed for ID: " + transferId);
            mActiveTransfers.remove(transferId);
            mTimeoutManager.cancelTimer(transferId);
        }

        try {
            EncodedClipData encodedClipData =
                    new EncodedClipData.Builder().readFromChunks(Arrays.asList(chunks)).build();
            if (encodedClipData != null) {
                return mClipDataEncoder.decode(
                        encodedClipData.description(), encodedClipData.items());
            }
        } catch (IOException e) {
            Slog.e(TAG, "Failed to decode ClipData from chunks", e);
            return null;
        }
        return null;
    }
}
