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

package com.android.server.contentcapture.processing.modules.conversation.state;

import android.annotation.Nullable;
import android.graphics.RectF;

import java.util.Objects;

/**
 * A mutable data class holding information about a node, including its bounding box and label data.
 * Instances of this class are not thread-safe.
 */
final class NodeAttributes {

    @Nullable private RectF mBoundingBox;
    @Nullable private ViewLabelData mViewLabelData;

  /**
     * Constructs a NodeAttributes instance.
     *
     * @param boundingBox The normalized bounding box of the node.
     * @param viewLabelData The label data associated with the node.
     */
    NodeAttributes(@Nullable RectF boundingBox, @Nullable ViewLabelData viewLabelData) {
        this.mBoundingBox = boundingBox;
        this.mViewLabelData = viewLabelData;
    }

  /** Returns the normalized bounding box of the node. */
    @Nullable
    public RectF boundingBox() {
        return mBoundingBox;
    }

  /** Returns the label data associated with the node. */
    @Nullable
    public ViewLabelData viewLabelData() {
        return mViewLabelData;
    }

  /** Sets or clears the normalized bounding box. */
    public void setBoundingBox(@Nullable RectF boundingBox) {
        this.mBoundingBox = boundingBox;
    }

  /** Sets or clears the view label data. */
    public void setViewLabelData(@Nullable ViewLabelData viewLabelData) {
        this.mViewLabelData = viewLabelData;
    }

  /** Returns true if both boundingBox and viewLabelData are null. */
    public boolean isEmpty() {
        return mBoundingBox == null && mViewLabelData == null;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof NodeAttributes)) {
            return false;
        }
        NodeAttributes nodeAttributes = (NodeAttributes) o;
        return Objects.equals(mBoundingBox, nodeAttributes.mBoundingBox)
                && Objects.equals(mViewLabelData, nodeAttributes.mViewLabelData);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mBoundingBox, mViewLabelData);
    }

    @Override
    public String toString() {
        return "NodeAttributes{"
                + "mBoundingBox="
                + mBoundingBox
                + ", mViewLabelData="
                + mViewLabelData
                + '}';
    }

  /**
     * Mutable data class containing label information for a node. Instances of this class are not
     * thread-safe.
     */
    public static final class ViewLabelData {
        private int mViewType;
        private boolean mIsNew;

    /**
         * Constructs a ViewLabelData instance.
         *
         * @param viewType The type of the view.
         * @param isNew Whether the node is considered new.
         */
        ViewLabelData(int viewType, boolean isNew) {
            this.mViewType = viewType;
            this.mIsNew = isNew;
        }

    /** Returns the type of the view. */
        public int viewType() {
            return mViewType;
        }

    /** Returns true if the node is considered new. */
        public boolean isNew() {
            return mIsNew;
        }

    /** Sets the view type. */
        public void setViewType(int viewType) {
            this.mViewType = viewType;
        }

    /** Sets the new status of the node. */
        public void setIsNew(boolean isNew) {
            this.mIsNew = isNew;
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof ViewLabelData)) {
                return false;
            }
            ViewLabelData that = (ViewLabelData) o;
            return mIsNew == that.mIsNew && mViewType == that.mViewType;
        }

        @Override
        public int hashCode() {
            return Objects.hash(mViewType, mIsNew);
        }

        @Override
        public String toString() {
            return "ViewLabelData{" + "mViewType=" + mViewType + ", mIsNew=" + mIsNew + '}';
        }
    }
}
