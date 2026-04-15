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

package com.android.server.companion.datatransfer.continuity.universalclipboard.parser;

import android.content.ClipData;
import android.content.ClipDescription;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.framework.protobuf.ByteString;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipChunkData;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipMetadata;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Parser for {@link ClipData} objects. */
public class ClipDataParser {

    /**
     * Parses a {@link ClipData} object into a {@link ParsedClipData} object.
     *
     * @param clipData The {@link ClipData} to parse.
     * @param chunkSize The size of each chunk.
     * @return The {@link ParsedClipData} or null if the {@link ClipData} is unsupported.
     */
    @Nullable
    public ParsedClipData parse(@NonNull ClipData clipData, int chunkSize) {
        byte[] textBytes = getClipDataBytes(clipData);
        if (textBytes == null) {
            return null;
        }

        String mimeType = getMimeType(clipData);
        Objects.requireNonNull(mimeType);

        String transferId = UUID.randomUUID().toString();

        List<UniversalClipboardClipChunkData> chunks =
                generateChunks(transferId, textBytes, chunkSize);

        ClipDescription description = clipData.getDescription();
        CharSequence labelCs = description != null ? description.getLabel() : null;
        String label = labelCs != null ? labelCs.toString() : "";

        UniversalClipboardClipMetadata metadata =
                generateMetadata(
                        transferId,
                        mimeType,
                        textBytes.length,
                        description,
                        chunks.size(),
                        label);

        return new ParsedClipData(metadata, chunks);
    }

    @Nullable
    private byte[] getClipDataBytes(@NonNull ClipData clipData) {
        for (int i = 0; i < clipData.getItemCount(); i++) {
            ClipData.Item item = clipData.getItemAt(i);
            if (item.getHtmlText() != null && !item.getHtmlText().isBlank()) {
                return item.getHtmlText().getBytes(StandardCharsets.UTF_8);
            }
            if (item.getText() != null && !item.getText().isEmpty()) {
                return item.getText().toString().getBytes(StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    @Nullable
    private String getMimeType(@NonNull ClipData clipData) {
        for (int i = 0; i < clipData.getItemCount(); i++) {
            ClipData.Item item = clipData.getItemAt(i);
            if (item.getHtmlText() != null && !item.getHtmlText().isBlank()) {
                return ClipDescription.MIMETYPE_TEXT_HTML;
            }
            if (item.getText() != null && !item.getText().isEmpty()) {
                return ClipDescription.MIMETYPE_TEXT_PLAIN;
            }
        }
        return null;
    }

    @NonNull
    private static UniversalClipboardClipMetadata generateMetadata(
            @NonNull String transferId,
            @NonNull String mimeType,
            long totalSize,
            @Nullable ClipDescription description,
            int expectedChunkCount,
            @NonNull String label) {
        Objects.requireNonNull(transferId);
        Objects.requireNonNull(mimeType);
        Objects.requireNonNull(label);

        boolean isSensitive =
                description != null
                        && description.getExtras() != null
                        && description
                                .getExtras()
                                .getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false);
        long timestamp =
                description == null ? System.currentTimeMillis() : description.getTimestamp();

        return new UniversalClipboardClipMetadata.Builder()
                .setTransferId(transferId)
                .setSensitive(isSensitive)
                .setMimeType(mimeType)
                .setTotalSize(totalSize)
                .setTimestampWhenCopiedMs(timestamp)
                .setExpectedChunkCount(expectedChunkCount)
                .setLabel(label)
                .build();
    }

    @NonNull
    private static List<UniversalClipboardClipChunkData> generateChunks(
            @NonNull String transferId, @NonNull byte[] textBytes, int chunkSize) {
        Objects.requireNonNull(transferId);
        Objects.requireNonNull(textBytes);

        ByteBuffer buffer = ByteBuffer.wrap(textBytes);
        List<UniversalClipboardClipChunkData> chunks = new ArrayList<>();

        int chunkId = 0;
        while (buffer.hasRemaining()) {
            int length = Math.min(chunkSize, buffer.remaining());
            byte[] chunkPayload = new byte[length];
            buffer.get(chunkPayload);

            UniversalClipboardClipChunkData chunk =
                    new UniversalClipboardClipChunkData.Builder()
                            .setTransferId(transferId)
                            .setChunkId(chunkId++)
                            .setIsFinalChunk(!buffer.hasRemaining())
                            .setChunkContent(ByteString.copyFrom(chunkPayload))
                            .build();
            chunks.add(chunk);
        }

        return chunks;
    }
}
