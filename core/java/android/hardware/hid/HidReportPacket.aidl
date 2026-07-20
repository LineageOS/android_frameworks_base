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

package android.hardware.hid;

/**
 * Fixed-size chunking structure required to transmit variable-length HID input reports across FMQ.
 * @hide
 */
@JavaDerive(equals = true, toString = true)
@FixedSize
parcelable HidReportPacket {
    /** Fixed-size byte buffer containing raw report chunk data. */
    byte[64] payload;
    /**
     * Number of valid bytes residing within the payload buffer.
     * Must be between 0 and 64 (inclusive).
     */
    int payloadSize;
    /**
     * The 0-based sequence index of this segment within a multi-chunk report.
     * Must be between 0 and totalChunks - 1 (inclusive).
     */
    int currentChunk;
    /**
     * Total number of segments comprising the reassembled input report.
     * Must be between 1 and 256 (inclusive), assuming a maximum HID report size of 16KB.
     */
    int totalChunks;
}
