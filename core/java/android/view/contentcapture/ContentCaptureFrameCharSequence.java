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
package android.view.contentcapture;

import static android.view.contentcapture.flags.Flags.FLAG_CCAPI_NEXT_ENABLED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;

import com.android.internal.annotations.VisibleForTesting;

import java.nio.ByteBuffer;

/**
 * An allocation-free {@link CharSequence} implementation that reads text data directly from
 * the shared memory buffer of a {@link ContentCaptureFrame}.
 *
 * <p>To avoid memory allocation and garbage collection overhead during tree traversal, this
 * sequence points directly to UTF-16 encoded string payloads stored within the shared memory.
 *
 * <p><b>Lifecycle and Thread Safety:</b>
 * <ul>
 *   <li>Instances of this class are linked to the lifecycle of their parent
 *       {@link ContentCaptureFrame}. Reading from this sequence (e.g. calling
 *       {@link #length()}, {@link #charAt(int)}, or {@link #toString()}) after the parent frame
 *       has been closed will throw an {@link IllegalStateException}.</li>
 *   <li>If you need to retain the text data beyond the lifecycle of the frame, you must copy
 *       it into an immutable heap object by calling {@link CharSequence#toString()}.</li>
 *   <li>This class is <b>not thread-safe</b>. All access must be on the same thread as the
 *       parent {@link ContentCaptureFrame}.</li>
 * </ul>
 */
@FlaggedApi(FLAG_CCAPI_NEXT_ENABLED)
@SystemApi
public final class ContentCaptureFrameCharSequence implements CharSequence {

    private static final int MAX_STRING_LENGTH_BYTES = 500_000;

    /**
     * Creates an uninitialized, empty sequence.
     *
     * <p>This constructor creates a sequence container that does not yet point to any buffer
     * memory. Prior to being associated with a node's text by calling
     * {@link ContentCaptureFrame.Cursor#getText(ContentCaptureFrameCharSequence)} or
     * {@link ContentCaptureFrame.Cursor#getContentDescription(ContentCaptureFrameCharSequence)},
     * any reading operations (such as {@link #length()}, {@link #charAt(int)}, or
     * {@link #toString()}) on this instance will throw an {@link IllegalStateException}.
     */
    public ContentCaptureFrameCharSequence() {
        mLength = 0;
        mStartOffset = 0;
    }

    /**
     * The parent frame to validate active state.
     */
    private ContentCaptureFrame mFrame;

    /**
     * The shared memory buffer containing the string data.
     */
    private ByteBuffer mBuffer;

    /**
     * The start offset of the string data (excluding the header) in the ByteBuffer.
     */
    private int mStartOffset;

    /**
     * The number of characters in the string.
     */
    private int mLength;

    /**
     * Associates this sequence with a specific string payload in the frame's memory buffer.
     *
     * <p>This method updates the internal offsets of this sequence to point directly to the
     * UTF-16 characters stored in the buffer, without copying the characters or allocating
     * any new heap memory.
     *
     * @param frame The parent frame containing the memory buffer.
     * @param buffer The backing byte buffer containing the string payload.
     * @param offset The physical offset where the string starts in the buffer.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @Hide
    public void pointTo(@NonNull ContentCaptureFrame frame, @NonNull ByteBuffer buffer,
            int offset) {
        mFrame = frame;
        mBuffer = buffer;
        if (offset <= 0 || offset + 4 > buffer.capacity()) {
            mLength = 0;
            mStartOffset = 0;
            return;
        }
        int remainingCapacity = buffer.capacity() - (offset + 4);
        int sizeBytes = buffer.getInt(offset);
        if (sizeBytes < 0 || sizeBytes > remainingCapacity || sizeBytes > MAX_STRING_LENGTH_BYTES) {
            mLength = 0;
            mStartOffset = 0;
            return;
        }
        mLength = sizeBytes / 2;
        mStartOffset = offset + 4;
    }

    private void checkIsActive() {
        if (mFrame == null) {
            throw new IllegalStateException("ContentCaptureFrameCharSequence is not initialized");
        }
        mFrame.checkIsActive();
    }

    /**
     * @return the number of characters in this sequence.
     * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is closed or
     *                               if this sequence has not been initialized yet.
     */
    @Override
    public int length() {
        checkIsActive();
        return mLength;
    }

    /**
     * @param index the index of the character to retrieve.
     * @return the character at the specified index.
     * @throws IndexOutOfBoundsException if the index is out of range.
     * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is closed or
     *                               if this sequence has not been initialized yet.
     */
    @Override
    public char charAt(int index) {
        checkIsActive();
        if (index < 0 || index >= mLength) {
            throw new IndexOutOfBoundsException();
        }
        // UTF-16 is 2 bytes per char
        return mBuffer.getChar(mStartOffset + (index * 2));
    }

    /**
     * @param start the start index, inclusive.
     * @param end the end index, exclusive.
     * @return a new {@link CharSequence} that is a subsequence of this sequence.
     * @throws IndexOutOfBoundsException if the start or end index is out of range.
     * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is closed or
     *                               if this sequence has not been initialized yet.
     */
    @Override
    @NonNull
    public CharSequence subSequence(int start, int end) {
        return toString().subSequence(start, end);
    }

    /**
     * @return an immutable {@link String} representation of this sequence.
     * @throws IllegalStateException if the parent {@link ContentCaptureFrame} is closed or
     *                               if this sequence has not been initialized yet.
     */
    @Override
    @NonNull
    public String toString() {
        checkIsActive();
        if (mLength == 0) return "";
        char[] chars = new char[mLength];
        int offset = mStartOffset;
        for (int i = 0; i < mLength; i++) {
            chars[i] = mBuffer.getChar(offset);
            offset += 2;
        }
        return new String(chars);
    }
}
