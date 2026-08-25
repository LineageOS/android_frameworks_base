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

package android.tracing.changelogging;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.util.proto.ProtoOutputStream;

/**
 * The writer used to serialize changelogging data into Protobuf format.
 * <p>
 * This class provides an interface analogous to {@link ProtoOutputStream}, but nested messages are
 * evaluated lazily, and their data is materialized into the stream only when an actual write
 * operation occurs.
 * <p>
 * Efficient fixed-size array-based stacks are used to:
 * <ul>
 * <li>Track pending messages (not materialized yet).</li>
 * <li>Track materialized message tokens, used to end messages.</li>
 * </ul>
 */
@Hide
public final class ChangeLoggingWriter {
    // Fixed capacity of the array-based stacks. Supports up to 256 levels of proto message nesting,
    // which is largely enough for the current use cases.
    private static final int STACK_CAPACITY = 256;

    // Sentinel value to denote that no element is currently being written, hence no element's
    // identifier (identity hash) field must be written into the proto.
    private static final int INVALID_STACK_LEVEL = -1;

    @Nullable
    private ProtoOutputStream mProto;

    // Field IDs of pending messages not materialized/written into the stream yet.
    @NonNull
    private final long[] mStackPendingMessages = new long[STACK_CAPACITY];

    // Tokens of messages materialized/written into the stream. We need to keep them in order to
    // end/close the messages later.
    @NonNull
    private final long[] mStackWrittenMessages = new long[STACK_CAPACITY];
    private int mStackPendingTop = 0;
    private int mStackWrittenTop = 0;

    private long mCurrentElementIdentityHashFieldId;
    private int mCurrentElementIdentityHashValue;
    private int mCurrentElementStackLevel = INVALID_STACK_LEVEL;


    /**
     * Initializes the internals for writing a new patch.
     */
    public void startPatch() {
        mStackPendingTop = 0;
        mStackWrittenTop = 0;
        mCurrentElementStackLevel = INVALID_STACK_LEVEL;

        //TODO(keanmariotti): force emission of default fields and empty messages (b/548616159)
        mProto = new ProtoOutputStream();
    }

    /**
     * Lazily starts an element. Where element is a specially-treated message that, once
     * materialized, it requires an element's identifier (identity hash) to be written into the
     * stream as well. E.g. this is used to trace elements of the WindowManager's hierarchy.
     * The proto message and its identity hash are only written/materialized to the stream when a
     * write operation is performed (writeEmptyMessage() or writeField()).
     */
    public void startElement(long fieldId, long identityHashFieldId, int identityHash) {
        if (mCurrentElementStackLevel != INVALID_STACK_LEVEL) {
            throw new IllegalStateException("Another element is already being written.");
        }

        mCurrentElementIdentityHashFieldId = identityHashFieldId;
        mCurrentElementIdentityHashValue =  identityHash;
        mCurrentElementStackLevel = mStackPendingTop;
        startMessage(fieldId);
    }

    /**
     * Ends the current element.
     */
    public void endElement() {
        endMessage();
        if (mStackPendingTop != mCurrentElementStackLevel) {
            throw new IllegalStateException("Unbalanced start/end message calls.");
        }
        mCurrentElementStackLevel = INVALID_STACK_LEVEL;
    }

    /**
     * Lazily starts a proto message. The message is only written/materialized to the
     * stream when a write operation is performed (writeEmptyMessage() or writeField()).
     */
    public void startMessage(long fieldId) {
        mStackPendingMessages[mStackPendingTop] = fieldId;
        mStackPendingTop++;
    }

    /**
     * Ends the current message.
     */
    public void endMessage() {
        --mStackPendingTop;
        if (mStackWrittenTop > mStackPendingTop) {
            long token = mStackWrittenMessages[mStackPendingTop];
            mProto.end(token);
            mStackWrittenTop = mStackPendingTop;
        }
    }

    /**
     * Writes an empty proto message for the given field ID, materializing any pending parent
     * messages.
     */
    public void writeEmptyMessage(long fieldId) {
        writePendingMessages();
        long token = mProto.start(fieldId);
        mProto.end(token);
    }

    /**
     * Writes an int field, materializing any pending parent messages.
     */
    public void writeField(long fieldId, int newValue) {
        writePendingMessages();
        mProto.write(fieldId, newValue);
    }

    /**
     * Writes a long field, materializing any pending parent messages.
     */
    public void writeField(long fieldId, long newValue) {
        writePendingMessages();
        mProto.write(fieldId, newValue);
    }

    /**
     * Writes a float field, materializing any pending parent messages.
     */
    public void writeField(long fieldId, float newValue) {
        writePendingMessages();
        mProto.write(fieldId, newValue);
    }

    /**
     * Writes a double field, materializing any pending parent messages.
     */
    public void writeField(long fieldId, double newValue) {
        writePendingMessages();
        mProto.write(fieldId, newValue);
    }

    /**
     * Writes a boolean field, materializing any pending messages.
     */
    public void writeField(long fieldId, boolean newValue) {
        writePendingMessages();
        mProto.write(fieldId, newValue);
    }

    /**
     * Writes a String field, materializing any pending parent messages.
     */
    public void writeField(long fieldId, String newValue) {
        writePendingMessages();
        mProto.write(fieldId, newValue);
    }

    /**
     * Finalizes the current patch and returns the generated proto stream.
     * This method should be called only once, when all the logging is finished (started elements
     * and messages have been properly closed).
     */
    public ProtoOutputStream getProto() {
        if (mStackPendingTop != 0 || mStackWrittenTop != 0) {
            throw new IllegalStateException("Started messages haven't been closed.");
        }
        return mProto;
    }

    private void writePendingMessages() {
        while (mStackWrittenTop < mStackPendingTop) {
            int index = mStackWrittenTop;
            long fieldId = mStackPendingMessages[mStackWrittenTop];
            long token = mProto.start(fieldId);
            mStackWrittenMessages[index] = token;
            if (mStackWrittenTop == mCurrentElementStackLevel) {
                mProto.write(mCurrentElementIdentityHashFieldId, mCurrentElementIdentityHashValue);
            }
            mStackWrittenTop++;
        }
    }
}
