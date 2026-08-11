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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.entities;

import android.annotation.Nullable;

import java.util.Objects;
import java.util.Optional;

/**
 * A single aligned pair.
 *
 * <p>If both values are present, this represents a match, change, or fuzzy match. If one value is
 * absent, it represents an insertion or deletion. The exact interpretation depends on the algorithm
 * that produced the alignment.
 *
 * @param <T> the type of element to align
 */
public final class AlignedPair<T> {

    private final Optional<T> mLeft;
    private final Optional<T> mRight;

    private AlignedPair(Optional<T> left, Optional<T> right) {
        this.mLeft = Objects.requireNonNull(left);
        this.mRight = Objects.requireNonNull(right);
    }

  /**
     * Creates an AlignedPair from two Optional values.
     *
     * @param left The Optional left element.
     * @param right The Optional right element.
     * @param <T> The type of the elements.
     * @return A new AlignedPair instance.
     */
    public static <T> AlignedPair<T> of(Optional<T> left, Optional<T> right) {
        return new AlignedPair<>(left, right);
    }

  /**
     * Creates an AlignedPair from two nullable elements.
     *
     * @param left The left element, or null.
     * @param right The right element, or null.
     * @param <T> The type of the elements.
     * @return A new AlignedPair instance.
     */
    public static <T> AlignedPair<T> create(@Nullable T left, @Nullable T right) {
        return new AlignedPair<>(Optional.ofNullable(left), Optional.ofNullable(right));
    }

  /**
     * Creates an AlignedPair with both left and right elements absent.
     *
     * @param <T> The type of the elements.
     * @return A new empty AlignedPair instance.
     */
    public static <T> AlignedPair<T> empty() {
        return new AlignedPair<>(Optional.empty(), Optional.empty());
    }

  /** Returns the left element, if present. */
    public Optional<T> getLeft() {
        return mLeft;
    }

  /** Returns the right element, if present. */
    public Optional<T> getRight() {
        return mRight;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AlignedPair)) {
            return false;
        }
        AlignedPair<?> that = (AlignedPair<?>) o;
        return mLeft.equals(that.mLeft) && mRight.equals(that.mRight);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mLeft, mRight);
    }

    @Override
    public String toString() {
        return "AlignedPair{" + "mLeft=" + mLeft + ", mRight=" + mRight + '}';
    }
}
