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
import android.os.PersistableBundle;
import android.text.Html;

import com.android.framework.protobuf.ByteString;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Handles the transfer of ClipData in chunks for Universal Clipboard.
 */
public class ClipDataTransfer {
    public enum State {
        TRANSFERRING,
        FAILED,
        COMPLETED
    }

    @NonNull
    private final String mLabel;
    @NonNull
    private final String mMimeType;
    private final boolean mIsSensitive;
    private final long mTimestamp;
    private final int mExpectedChunkCount;
    @NonNull
    private final List<ByteString> mChunks;
    @NonNull
    private State mState = State.TRANSFERRING;
    private int mReceivedChunkCount = 0;

    public ClipDataTransfer(@NonNull String label, @NonNull String mimeType, boolean isSensitive,
            long timestamp, int expectedChunkCount) {
        mLabel = Objects.requireNonNull(label);
        mMimeType = Objects.requireNonNull(mimeType);
        mIsSensitive = isSensitive;
        mTimestamp = timestamp;
        mExpectedChunkCount = expectedChunkCount;
        mChunks = new ArrayList<>(Collections.nCopies(expectedChunkCount, null));
        if (expectedChunkCount == 0) {
            mState = State.COMPLETED;
        }
    }

    /**
     * Adds a chunk to the transfer.
     *
     * @param chunkId the ID of the chunk (0-indexed).
     * @param content the content of the chunk.
     */
    public void addChunk(int chunkId, @Nullable ByteString content) {
        if (mState != State.TRANSFERRING || content == null) {
            return;
        }

        if (chunkId < 0 || chunkId >= mExpectedChunkCount || mChunks.get(chunkId) != null) {
            mState = State.FAILED;
            return;
        }

        mChunks.set(chunkId, content);
        mReceivedChunkCount++;

        if (mReceivedChunkCount == mExpectedChunkCount) {
            mState = State.COMPLETED;
        }
    }

    @NonNull
    public State getState() {
        return mState;
    }

    /**
     * Returns the combined ClipData if the transfer is COMPLETED, null otherwise.
     */
    @Nullable
    public ClipData getClipData() {
        if (mState != State.COMPLETED) {
            return null;
        }

        int totalSize = 0;
        for (ByteString chunk : mChunks) {
            totalSize += chunk.size();
        }

        ByteBuffer buffer = ByteBuffer.allocate(totalSize);
        for (ByteString chunk : mChunks) {
            buffer.put(chunk.asReadOnlyByteBuffer());
        }

        byte[] combinedBytes = buffer.array();
        String content = new String(combinedBytes, StandardCharsets.UTF_8);

        ClipData clipData = null;
        if (ClipDescription.MIMETYPE_TEXT_HTML.equals(mMimeType)) {
            clipData = ClipData.newHtmlText(
                    mLabel,
                    Html.fromHtml(content, Html.FROM_HTML_MODE_COMPACT),
                    content);
        } else if (ClipDescription.MIMETYPE_TEXT_PLAIN.equals(mMimeType)) {
            clipData = ClipData.newPlainText(mLabel, content);
        }

        if (clipData != null) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, mIsSensitive);
            extras.putBoolean(ClipDescription.EXTRA_IS_REMOTE_DEVICE, true);
            clipData.getDescription().setExtras(extras);
            clipData.getDescription().setTimestamp(mTimestamp);
        }

        return clipData;
    }
}
