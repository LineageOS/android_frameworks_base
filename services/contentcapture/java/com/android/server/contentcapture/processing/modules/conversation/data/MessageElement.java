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
package com.android.server.contentcapture.processing.modules.conversation.data;

import android.annotation.Nullable;
import android.graphics.RectF;

import com.android.server.contentcapture.processing.VisualNode;

import java.util.Objects;
import java.util.Optional;

/**
 * Carrier of an extracted string, a containing node ID, and a bounding box for an element of a
 * message. This is an immutable value class.
 */
public final class MessageElement {
    /** Represents an unknown or uninitialized MessageElement. */
    public static final MessageElement UNKNOWN = MessageElement.create("UNKNOWN");

    /** Node containing the found element. */
    private final Optional<VisualNode> mNode;

    /** User-facing string extracted from the message. */
    private final String mValue;

    /** Index of the message in the conversation. -1 if not set. */
    private final int mIndex;

    /** Scaled region of the screen the message was found in. */
    private final Optional<RectF> mNormalizedBoundingBox;

    /**
     * Private constructor to enforce usage of static factory methods or the {@link Builder}.
     *
     * @param builder The builder containing populated fields.
     */
    private MessageElement(Builder builder) {
        this.mNode = builder.mNode;
        this.mValue = builder.mValue;
        this.mIndex = builder.mIndex;
        this.mNormalizedBoundingBox = builder.mNormalizedBoundingBox;
    }

    /**
     * Creates a {@link MessageElement} from a node, value, bounding box, and index.
     *
     * @param node The VisualNode containing the element.
     * @param value The string value extracted.
     * @param normalizedBoundingBox The normalized bounding box of the element.
     * @param index The index of the message in the conversation.
     */
    public static MessageElement create(
            VisualNode node, String value, RectF normalizedBoundingBox, int index) {
        Objects.requireNonNull(node);
        Objects.requireNonNull(value);
        Objects.requireNonNull(normalizedBoundingBox);
        return new Builder()
                .setNode(Optional.of(node))
                .setValue(value)
                .setNormalizedBoundingBox(Optional.of(normalizedBoundingBox))
                .setIndex(index)
                .build();
    }

    /**
     * Creates a {@link MessageElement} with a default index (-1).
     *
     * @param node The VisualNode containing the element.
     * @param value The string value extracted.
     * @param normalizedBoundingBox The normalized bounding box of the element.
     */
    public static MessageElement create(
            VisualNode node, String value, RectF normalizedBoundingBox) {
        Objects.requireNonNull(node);
        Objects.requireNonNull(value);
        Objects.requireNonNull(normalizedBoundingBox);
        return new Builder()
                .setNode(Optional.of(node))
                .setValue(value)
                .setNormalizedBoundingBox(Optional.of(normalizedBoundingBox))
                .setIndex(-1)
                .build();
    }

    /**
     * Creates a minimally viable {@link MessageElement} from just a value. Node and
     * NormalizedBoundingBox will be empty, index will be -1.
     *
     * @param value The string value extracted.
     */
    public static MessageElement create(String value) {
        Objects.requireNonNull(value);
        return new Builder()
                .setValue(value)
                .setNode(Optional.empty())
                .setNormalizedBoundingBox(Optional.empty())
                .setIndex(-1)
                .build();
    }

    /** Returns a new Builder for creating {@link MessageElement} instances. */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the VisualNode containing the found element.
     *
     * @return An Optional wrapping the VisualNode, or empty if absent.
     */
    public Optional<VisualNode> node() {
        return mNode;
    }

    /**
     * Returns the user facing string extracted from the message.
     *
     * @return Extracted String literal.
     */
    public String value() {
        return mValue;
    }

    /**
     * Returns the index of the message in the conversation.
     *
     * @return integer index, or -1 if uninitialized.
     */
    public int index() {
        return mIndex;
    }

    /**
     * Returns the scaled region of the screen where the message was found.
     *
     * @return An Optional wrapping the RectF, or empty if absent.
     */
    public Optional<RectF> normalizedBoundingBox() {
        return mNormalizedBoundingBox;
    }

    /**
     * Returns a new {@link MessageElement} instance with the value updated.
     *
     * @param newValue The replacement String.
     * @return Fresh immutable MessageElement.
     */
    public MessageElement updateValue(String newValue) {
        Objects.requireNonNull(newValue);
        return toBuilder().setValue(newValue).build();
    }

    /** Creates a Builder instance initialized with the current MessageElement's values. */
    public Builder toBuilder() {
        return new Builder()
                .setNode(this.mNode)
                .setValue(this.mValue)
                .setNormalizedBoundingBox(this.mNormalizedBoundingBox)
                .setIndex(this.mIndex);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MessageElement)) {
            return false;
        }
        MessageElement that = (MessageElement) o;
        return mIndex == that.mIndex
                && mNode.equals(that.mNode)
                && mValue.equals(that.mValue)
                && mNormalizedBoundingBox.equals(that.mNormalizedBoundingBox);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mNode, mValue, mIndex, mNormalizedBoundingBox);
    }

    @Override
    public String toString() {
        return "MessageElement{"
                + "index="
                + mIndex
                + ", normalizedBoundingBox="
                + mNormalizedBoundingBox
                + '}';
    }

    /** Builder for creating {@link MessageElement} instances. */
    public static final class Builder {
        private Optional<VisualNode> mNode = Optional.empty();
        private String mValue;
        private Optional<RectF> mNormalizedBoundingBox = Optional.empty();
        private int mIndex = -1;

        public Builder() {}

        /**
         * Sets the VisualNode containing the found element.
         *
         * @param node The VisualNode containing the element.
         * @return This Builder instance for chaining.
         */
        public Builder setNode(VisualNode node) {
            this.mNode = Optional.of(Objects.requireNonNull(node));
            return this;
        }

        /**
         * Sets the VisualNode containing the found element.
         *
         * @param node An Optional wrapping the VisualNode.
         * @return This Builder instance for chaining.
         */
        public Builder setNode(Optional<VisualNode> node) {
            this.mNode = Objects.requireNonNull(node);
            return this;
        }

        /**
         * Sets the user facing string extracted from the message.
         *
         * @param value The extracted string literal.
         * @return This Builder instance for chaining.
         */
        public Builder setValue(String value) {
            this.mValue = Objects.requireNonNull(value);
            return this;
        }

        /**
         * Sets the scaled region of the screen where the message was found.
         *
         * @param box The normalized bounding box.
         * @return This Builder instance for chaining.
         */
        public Builder setNormalizedBoundingBox(RectF box) {
            this.mNormalizedBoundingBox = Optional.of(Objects.requireNonNull(box));
            return this;
        }

        /**
         * Sets the scaled region of the screen where the message was found.
         *
         * @param box An Optional wrapping the normalized bounding box.
         * @return This Builder instance for chaining.
         */
        public Builder setNormalizedBoundingBox(Optional<RectF> box) {
            this.mNormalizedBoundingBox = Objects.requireNonNull(box);
            return this;
        }

        /**
         * Sets the index of the message in the conversation.
         *
         * @param index The integer index.
         * @return This Builder instance for chaining.
         */
        public Builder setIndex(int index) {
            this.mIndex = index;
            return this;
        }

        /**
         * Builds a new {@link MessageElement} instance using the set fields.
         *
         * @return A fully constructed MessageElement.
         * @throws NullPointerException if required fields (like value) are missing.
         */
        public MessageElement build() {
            Objects.requireNonNull(mValue, "Value is required");
            return new MessageElement(this);
        }
    }
}
