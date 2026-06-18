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

package com.android.server.companion.datatransfer.continuity.universalclipboard.messages;

import android.annotation.NonNull;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import com.android.server.companion.datatransfer.continuity.messages.Proto;

import java.io.IOException;
import java.util.Arrays;
import java.util.Objects;

public record UniversalClipboardClipTransferChunkMessage(
        @NonNull String transferId, int chunkId, @NonNull byte[] chunkContent) implements Proto {

    public UniversalClipboardClipTransferChunkMessage {
        Objects.requireNonNull(transferId);
        Objects.requireNonNull(chunkContent);
    }

    public static class Builder extends Proto.Builder<UniversalClipboardClipTransferChunkMessage> {
        private String transferId = "";
        private int chunkId = 0;
        private byte[] chunkContent = new byte[0];

        public UniversalClipboardClipTransferChunkMessage.Builder setTransferId(
                @NonNull String transferId) {
            this.transferId = Objects.requireNonNull(transferId);
            return this;
        }

        public UniversalClipboardClipTransferChunkMessage.Builder setChunkId(int chunkId) {
            this.chunkId = chunkId;
            return this;
        }

        public UniversalClipboardClipTransferChunkMessage.Builder setChunkContent(
                @NonNull byte[] chunkContent) {
            this.chunkContent = Objects.requireNonNull(chunkContent);
            return this;
        }

        @Override
        protected void processField(@NonNull ProtoInputStream pis, int fieldNumber)
                throws IOException {
            switch (fieldNumber) {
                case (int)
                                android.companion.UniversalClipboardClipTransferChunkMessage
                                        .TRANSFER_ID -> {
                    setTransferId(
                            pis.readString(
                                    android.companion.UniversalClipboardClipTransferChunkMessage
                                            .TRANSFER_ID));
                }
                case (int)
                                android.companion.UniversalClipboardClipTransferChunkMessage
                                        .CHUNK_ID -> {
                    setChunkId(
                            pis.readInt(
                                    android.companion.UniversalClipboardClipTransferChunkMessage
                                            .CHUNK_ID));
                }
                case (int)
                                android.companion.UniversalClipboardClipTransferChunkMessage
                                        .CHUNK_CONTENT -> {
                    setChunkContent(
                            pis.readBytes(
                                    android.companion.UniversalClipboardClipTransferChunkMessage
                                            .CHUNK_CONTENT));
                }
            }
        }

        @Override
        public UniversalClipboardClipTransferChunkMessage build() {
            return new UniversalClipboardClipTransferChunkMessage(
                    transferId, chunkId, chunkContent);
        }
    }

    @Override
    public void write(@NonNull ProtoOutputStream pos) throws IOException {
        Objects.requireNonNull(pos);

        pos.write(
                android.companion.UniversalClipboardClipTransferChunkMessage.TRANSFER_ID,
                transferId());
        pos.write(android.companion.UniversalClipboardClipTransferChunkMessage.CHUNK_ID, chunkId());
        pos.write(
                android.companion.UniversalClipboardClipTransferChunkMessage.CHUNK_CONTENT,
                chunkContent());
    }

    @Override
    public int hashCode() {
        return Objects.hash(transferId, chunkId, Arrays.hashCode(chunkContent));
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof UniversalClipboardClipTransferChunkMessage)) {
            return false;
        }

        UniversalClipboardClipTransferChunkMessage other =
                (UniversalClipboardClipTransferChunkMessage) o;

        return Objects.equals(transferId, other.transferId)
                && chunkId == other.chunkId
                && Arrays.equals(chunkContent, other.chunkContent);
    }
}
