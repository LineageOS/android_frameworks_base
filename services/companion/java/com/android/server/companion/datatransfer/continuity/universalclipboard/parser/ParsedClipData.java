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

import androidx.annotation.NonNull;

import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipChunkData;
import com.android.server.companion.datatransfer.continuity.messages.UniversalClipboardClipMetadata;

import java.util.List;
import java.util.Objects;

/**
 * Represents all of the messages needed to emit a clip data.
 */
public record ParsedClipData(
        @NonNull UniversalClipboardClipMetadata metadata,
        @NonNull List<UniversalClipboardClipChunkData> chunks) {
    public ParsedClipData {
        Objects.requireNonNull(metadata);
        Objects.requireNonNull(chunks);
    }
}
