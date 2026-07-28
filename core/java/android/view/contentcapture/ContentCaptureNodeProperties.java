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
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.Rect;
import android.view.autofill.AutofillId;

import java.util.Objects;

/**
 * Properties of a Node for Content Capture.
 *
 * <p>Used to provide changes from a UI node (e.g. a View or a virtual view) to the Content Capture
 * System efficiently. An instance of this class should be reused during view tree traversal to
 * minimize memory allocations.</p>
 *
 * <p>To use this class:
 * <ol>
 *     <li>Obtain the {@link AutofillId} of the node. For virtual views, use
 *         {@link ContentCaptureSession#newAutofillId(AutofillId, long)}.</li>
 *     <li>Set the desired properties on an instance of this class (e.g.,
 *         {@link #setText(CharSequence)}, {@link #setBounds(int, int, int, int)}).</li>
 *     <li>Pass the ID and this properties instance to
 *         {@link ContentCaptureSession#notifyNodeAppearedOrChanged(AutofillId,
 *         ContentCaptureNodeProperties)}.</li>
 *     <li>Call {@link #clear()} to reset the properties before reusing the
 *         instance for the next node.</li>
 * </ol>
 * </p>
 *
 * <p>To track which properties have been modified explicitly this class offers methods like
 * {@link #hasBounds()}, {@link #hasText()} that will return {@code true} only if the corresponding
 * property was explicitly set. Calling {@link #clear()} removes all set fields and brings back this
 * class to its initial state to be reused.</p>
 *
 * <p>Calling a getter method when the corresponding property has not been set (i.e. when
 * {@code has*()} returns {@code false}) will throw an {@link IllegalStateException}. Callers should
 * check {@code has*()} prior to calling the getter.</p>
 */
@FlaggedApi(FLAG_CCAPI_NEXT_ENABLED)
public class ContentCaptureNodeProperties {

    private static final int FLAG_HAS_PARENT_ID = 1;
    private static final int FLAG_HAS_BOUNDS = 1 << 1;
    private static final int FLAG_HAS_TEXT = 1 << 2;
    private static final int FLAG_HAS_CONTENT_DESCRIPTION = 1 << 3;

    private int mSetFlags = 0;

    @Nullable
    private AutofillId mParentId;

    private int mLeft;
    private int mTop;
    private int mRight;
    private int mBottom;

    @Nullable
    private CharSequence mText;

    @Nullable
    private CharSequence mContentDescription;

    // TODO(b/512079516): Add ContentCaptureRole

    public ContentCaptureNodeProperties() {
        // empty
    }

    /**
     * Clears the entire properties object for reuse.
     * This resets all properties to their default unspecified state, meaning all "has*" methods
     * will subsequently return false.
     */
    public void clear() {
        mSetFlags = 0;
        mParentId = null;

        mLeft = 0;
        mTop = 0;
        mRight = 0;
        mBottom = 0;

        mText = null;

        mContentDescription = null;
    }

    /**
     * Sets the parent ID for this node.
     *
     * @param parentId The parent ID to set, or null if the node has no parent.
     */
    public void setParentId(@Nullable AutofillId parentId) {
        mParentId = parentId;
        mSetFlags |= FLAG_HAS_PARENT_ID;
    }

    /**
     * Checks if the parent ID has been explicitly set.
     *
     * @return true if the parent ID was modified, false otherwise.
     */
    public boolean hasParentId() {
        return (mSetFlags & FLAG_HAS_PARENT_ID) != 0;
    }

    /**
     * Gets the parent ID of the node.
     *
     * @return The parent ID of the node, or {@code null} if explicitly set to {@code null}.
     * @throws IllegalStateException if {@link #hasParentId()} is {@code false}.
     */
    @Nullable
    public AutofillId getParentId() {
        if (!hasParentId()) {
            throw new IllegalStateException("Parent ID has not been set");
        }
        return mParentId;
    }

    /**
     * Sets the boundaries for this node relative to the parent node.
     *
     * @param left   left bound
     * @param top    top bound
     * @param right  right bound
     * @param bottom bottom bound
     */
    public void setBounds(int left, int top, int right, int bottom) {
        mLeft = left;
        mTop = top;
        mRight = right;
        mBottom = bottom;
        mSetFlags |= FLAG_HAS_BOUNDS;
    }

    /**
     * Checks if the bounds have been explicitly set.
     *
     * @return true if the bounds were modified, false otherwise.
     */
    public boolean hasBounds() {
        return (mSetFlags & FLAG_HAS_BOUNDS) != 0;
    }

    /**
     * Copies the relative boundaries of this node into the provided {@link Rect}.
     *
     * @param outBounds The mutable {@link Rect} to receive the bounds. Must not be null.
     * @throws IllegalStateException if {@link #hasBounds()} is {@code false}.
     */
    public void getBounds(@NonNull Rect outBounds) {
        Objects.requireNonNull(outBounds, "outBounds cannot be null");
        if (!hasBounds()) {
            throw new IllegalStateException("Bounds have not been set");
        }
        outBounds.set(mLeft, mTop, mRight, mBottom);
    }

    /**
     * Sets the text for this node.
     *
     * @param text The text to set, or null to remove current text.
     */
    public void setText(@Nullable CharSequence text) {
        mText = text;
        mSetFlags |= FLAG_HAS_TEXT;
    }

    /**
     * Checks if the text has been explicitly set.
     *
     * @return true if the text was modified, false otherwise.
     */
    public boolean hasText() {
        return (mSetFlags & FLAG_HAS_TEXT) != 0;
    }

    /**
     * Gets the text of the node.
     *
     * @return the text of the node, or {@code null} if explicitly set to {@code null}.
     * @throws IllegalStateException if {@link #hasText()} is {@code false}.
     */
    @Nullable
    public CharSequence getText() {
        if (!hasText()) {
            throw new IllegalStateException("Text has not been set");
        }
        return mText;
    }

    /**
     * Sets the content description for this node.
     *
     * @param contentDescription The content description to set, or null.
     */
    public void setContentDescription(@Nullable CharSequence contentDescription) {
        mContentDescription = contentDescription;
        mSetFlags |= FLAG_HAS_CONTENT_DESCRIPTION;
    }

    /**
     * Checks if the content description has been explicitly set.
     *
     * @return true if the content description was modified, false otherwise.
     */
    public boolean hasContentDescription() {
        return (mSetFlags & FLAG_HAS_CONTENT_DESCRIPTION) != 0;
    }

    /**
     * Gets the content description of the node.
     *
     * @return the content description of the node, or {@code null} if explicitly set to
     * {@code null}.
     * @throws IllegalStateException if {@link #hasContentDescription()} is {@code false}.
     */
    @Nullable
    public CharSequence getContentDescription() {
        if (!hasContentDescription()) {
            throw new IllegalStateException("Content description has not been set");
        }
        return mContentDescription;
    }
}
