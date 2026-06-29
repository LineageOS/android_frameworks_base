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

import android.graphics.Rect;
import android.view.autofill.AutofillId;

import java.nio.ByteBuffer;

/**
 * Helper class for content capture core tests to inspect buffer contents
 * without relying on consumer-side APIs like ContentCaptureBufferWindow or Cursor.
 */
public class ContentCaptureTestHelper {

    /**
     * Finds the offset of a node with the given AutofillId inside a ContentCaptureDoubleBuffer.
     *
     * @param doubleBuffer The double buffer to search.
     * @param targetId The AutofillId of the target node.
     * @return The physical offset of the node, or 0 if not found.
     */
    public static int findNodeOffset(ContentCaptureDoubleBuffer doubleBuffer, AutofillId targetId) {
        final int[] result = new int[1];
        doubleBuffer.readFrame(buffer -> {
            result[0] = findNodeOffset(buffer, targetId);
        });
        return result[0];
    }

    /**
     * Finds the offset of a node with the given AutofillId inside a ContentCaptureSingleBuffer.
     *
     * @param buffer The single buffer to search.
     * @param targetId The AutofillId of the target node.
     * @return The physical offset of the node, or 0 if not found.
     */
    public static int findNodeOffset(ContentCaptureSingleBuffer buffer, AutofillId targetId) {
        ByteBuffer byteBuffer = buffer.getBuffer();
        int rootHead = byteBuffer.getInt(
                ContentCaptureSingleBufferMemoryManager.ALLOCATOR_HEADER_SIZE
                + ContentCaptureSingleBuffer.ROOT_NODE_OFFSET_LIST_HEAD);
        if (rootHead == 0) return 0;
        int count = byteBuffer.getInt(rootHead + 4);
        for (int i = 0; i < count; i++) {
            int rootOffset = byteBuffer.getInt(rootHead + 8 + i * 4);
            int offset = findNodeOffsetInSubtree(buffer, rootOffset, targetId);
            if (offset != 0) {
                return offset;
            }
        }
        return 0;
    }

    private static int findNodeOffsetInSubtree(
            ContentCaptureSingleBuffer buffer, int nodeOffset, AutofillId targetId) {
        ByteBuffer byteBuffer = buffer.getBuffer();
        AutofillId id = ContentCaptureSingleBuffer.readAutofillId(byteBuffer, nodeOffset);
        if (id.equals(targetId)) {
            int flags = byteBuffer.getInt(nodeOffset + ContentCaptureSingleBuffer.OFF_FLAGS);
            if ((flags & ContentCaptureSingleBuffer.CHANGE_REMOVED) != 0) {
                return 0;
            }
            return nodeOffset;
        }
        int firstChildOffset = byteBuffer.getInt(
                nodeOffset + ContentCaptureSingleBuffer.OFF_FIRST_CHILD_OFFSET);
        int currentChildOffset = firstChildOffset;
        while (currentChildOffset != 0) {
            int offset = findNodeOffsetInSubtree(buffer, currentChildOffset, targetId);
            if (offset != 0) {
                return offset;
            }
            currentChildOffset = byteBuffer.getInt(
                    currentChildOffset + ContentCaptureSingleBuffer.OFF_NEXT_SIBLING_OFFSET);
        }
        return 0;
    }

    /**
     * Retrieves the AutofillId of the parent node for a given node offset.
     *
     * @param doubleBuffer The double buffer.
     * @param nodeOffset The offset of the node.
     * @return The AutofillId of the parent node, or null if it has no parent or is root.
     */
    public static AutofillId getParentId(ContentCaptureDoubleBuffer doubleBuffer, int nodeOffset) {
        final AutofillId[] result = new AutofillId[1];
        doubleBuffer.readFrame(buffer -> {
            ByteBuffer byteBuffer = buffer.getBuffer();
            int parentOffset = byteBuffer.getInt(
                    nodeOffset + ContentCaptureSingleBuffer.OFF_PARENT_OFFSET);
            if (parentOffset != 0) {
                result[0] = ContentCaptureSingleBuffer.readAutofillId(byteBuffer, parentOffset);
            }
        });
        return result[0];
    }

    /**
     * Retrieves the layout bounds of a node.
     *
     * @param doubleBuffer The double buffer.
     * @param nodeOffset The offset of the node.
     * @return A Rect containing the bounds of the node relative to the screen.
     */
    public static Rect getBounds(ContentCaptureDoubleBuffer doubleBuffer, int nodeOffset) {
        final Rect result = new Rect();
        doubleBuffer.readFrame(buffer -> {
            ByteBuffer byteBuffer = buffer.getBuffer();
            result.left = byteBuffer.getInt(
                    nodeOffset + ContentCaptureSingleBuffer.OFF_BOUNDS_LEFT);
            result.top = byteBuffer.getInt(
                    nodeOffset + ContentCaptureSingleBuffer.OFF_BOUNDS_TOP);
            result.right = byteBuffer.getInt(
                    nodeOffset + ContentCaptureSingleBuffer.OFF_BOUNDS_RIGHT);
            result.bottom = byteBuffer.getInt(
                    nodeOffset + ContentCaptureSingleBuffer.OFF_BOUNDS_BOTTOM);
        });
        return result;
    }

    /**
     * Retrieves the text content of a node.
     *
     * @param doubleBuffer The double buffer.
     * @param nodeOffset The offset of the node.
     * @return The text content string of the node, or null if not set.
     */
    public static String getText(ContentCaptureDoubleBuffer doubleBuffer, int nodeOffset) {
        final String[] result = new String[1];
        doubleBuffer.readFrame(buffer -> {
            ByteBuffer byteBuffer = buffer.getBuffer();
            int textPtr = byteBuffer.getInt(nodeOffset + ContentCaptureSingleBuffer.OFF_TEXT_PTR);
            if (textPtr != 0) {
                int sizeBytes = byteBuffer.getInt(textPtr);
                int charCount = sizeBytes / 2;
                char[] chars = new char[charCount];
                for (int i = 0; i < charCount; i++) {
                    chars[i] = byteBuffer.getChar(textPtr + 4 + i * 2);
                }
                result[0] = new String(chars);
            }
        });
        return result[0];
    }

    /**
     * Retrieves the content description of a node.
     *
     * @param doubleBuffer The double buffer.
     * @param nodeOffset The offset of the node.
     * @return The content description string of the node, or null if not set.
     */
    public static String getContentDescription(
            ContentCaptureDoubleBuffer doubleBuffer, int nodeOffset) {
        final String[] result = new String[1];
        doubleBuffer.readFrame(buffer -> {
            ByteBuffer byteBuffer = buffer.getBuffer();
            int cdPtr = byteBuffer.getInt(
                    nodeOffset + ContentCaptureSingleBuffer.OFF_CONTENT_DESCRIPTION_PTR);
            if (cdPtr != 0) {
                int sizeBytes = byteBuffer.getInt(cdPtr);
                int charCount = sizeBytes / 2;
                char[] chars = new char[charCount];
                for (int i = 0; i < charCount; i++) {
                    chars[i] = byteBuffer.getChar(cdPtr + 4 + i * 2);
                }
                result[0] = new String(chars);
            }
        });
        return result[0];
    }
}
