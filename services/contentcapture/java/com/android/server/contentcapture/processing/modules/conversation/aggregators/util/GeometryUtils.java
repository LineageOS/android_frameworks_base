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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.util;

import android.annotation.Nullable;
import android.graphics.RectF;
import android.service.contentcapture.conversation.ViewRule.ParentNodeRectangleOverrideRule;
import android.util.Log;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

import java.util.List;

/** Utility methods for geometric calculations and operations on {@link RectF} objects. */
public final class GeometryUtils {
    private static final String TAG = "ccapiGeometryUtils";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private GeometryUtils() {}

    private static final String VIEW_FACTORY_HOLDER_CLASSNAME =
            "androidx.compose.ui.viewinterop.ViewFactoryHolder";


    private static boolean isViewFactoryHolder(VisualNode node) {
        return VisualNodeExtractor.className(node).orElse("").equals(VIEW_FACTORY_HOLDER_CLASSNAME);
    }

    /** See {@link #boundingBox(VisualHierarchyWrapper, VisualNode, int, int)}. */
    public static RectF boundingBox(
            VisualHierarchyWrapper visualHierarchyWrapper, VisualNode node) {
        return boundingBox(
                visualHierarchyWrapper,
                node,
                VisualNodeExtractor.width(node),
                VisualNodeExtractor.height(node));
    }

    /**
     * Returns the {@link RectF} of the {@link VisualNode} relative to the root node of the
     * hierarchy.
     */
    public static RectF boundingBox(
            VisualHierarchyWrapper visualHierarchyWrapper, VisualNode node, int width, int height) {
        List<VisualNode> parents = visualHierarchyWrapper.pathToRoot(node);
        int top =
                parents.stream()
                        .filter(n -> !isViewFactoryHolder(n))
                        .mapToInt(VisualNodeExtractor::top)
                        .sum();
        int left =
                parents.stream()
                        .filter(n -> !isViewFactoryHolder(n))
                        .mapToInt(VisualNodeExtractor::left)
                        .sum();
        int bottom = top + height;
        int right = left + width;
        RectF rect = new RectF(left, top, right, bottom);
        return rect;
    }

    /**
     * Returns the {@link RectF} of the {@link VisualNode} relative to the root node of the
     * hierarchy from the session state, or {@code null} if the bounding box is not stored.
     */
    public static @Nullable RectF normalizedBoundingBox(
            VisualNode node, ConversationSessionState sessionState) {
        RectF boundingBox = sessionState.getNodeAttributeStore().getNodeBoundingBox(node);
        return boundingBox;
    }

    /** Returns a {@link RectF} bounding box of the screen of the device. */
    public static RectF windowBoundingBox(ConversationSessionState sessionState) {
        RectF rect =
                new RectF(
                        0,
                        0,
                        sessionState.getDisplayWidthPixels(),
                        sessionState.getDisplayHeightPixels());
        return rect;
    }

    /**
     * Returns a {@link RectF} representing a box normalized by the dimensions of the magnitude
     * RectF. Magnitude must have positive width and height.
     */
    public static RectF normalizeBoundingBox(RectF source, RectF magnitude) {
        float magWidth = magnitude.width();
        float magHeight = magnitude.height();
        if (magHeight == 0 || magWidth == 0) {
            return new RectF();
        }
        float invMagWidth = 1.0f / magWidth;
        float invMagHeight = 1.0f / magHeight;
        RectF result =
                new RectF(
                        source.left * invMagWidth,
                        source.top * invMagHeight,
                        source.right * invMagWidth,
                        source.bottom * invMagHeight);
        return result;
    }

    /**
     * Scales a normalized {@link RectF} to pixel coordinates within the given width and height.
     *
     * @param normalized The normalized RectF (coordinates from 0.0 to 1.0).
     * @param width The target width in pixels.
     * @param height The target height in pixels.
     * @return A {@link RectF} with pixel coordinates.
     */
    public static RectF scaleRectangle(RectF normalized, int width, int height) {
        RectF result =
                new RectF(
                        Math.round(width * normalized.left),
                        Math.round(height * normalized.top),
                        Math.round(width * normalized.right),
                        Math.round(height * normalized.bottom));
        return result;
    }

    /**
     * Generates the effective bounding box for a node, considering potential overrides from
     * ancestor nodes.
     *
     * @return A {@link RectF} representing the final bounding box.
     */
    public static RectF generateRectangle(
            VisualNode node,
            VisualHierarchyWrapper wrapper,
            @Nullable ParentNodeRectangleOverrideRule overrideRule) {
        RectF rectangle = GeometryUtils.boundingBox(wrapper, node);
        if (overrideRule == null
                || overrideRule.getMaxLookupDepth() <= 0
                || overrideRule.getResourceIds().isEmpty()
                || (!overrideRule.shouldInheritVerticalBoundaries()
                        && !overrideRule.shouldInheritHorizontalBoundaries())) {
            if (DEBUG) {
                Log.d(TAG, "generateRectangle: No valid override rule, returning initial bbox.");
            }
            return rectangle;
        }
        VisualNode currentNode = node;
        for (int i = 0; i <= overrideRule.getMaxLookupDepth() && currentNode != null; i++) {
            String resourceId = VisualNodeExtractor.resourceId(currentNode).orElse(null);
            if (resourceId != null && overrideRule.getResourceIds().contains(resourceId)) {
                RectF overrideRectangle = GeometryUtils.boundingBox(wrapper, currentNode);
                float newLeft = rectangle.left;
                float newTop = rectangle.top;
                float newRight = rectangle.right;
                float newBottom = rectangle.bottom;
                // Horizontal means left/right
                if (overrideRule.shouldInheritHorizontalBoundaries()) {
                    newLeft = overrideRectangle.left;
                    newRight = overrideRectangle.right;
                }
                if (overrideRule.shouldInheritVerticalBoundaries()) { // Vertical means top/bottom
                    newTop = overrideRectangle.top;
                    newBottom = overrideRectangle.bottom;
                }
                rectangle = new RectF(newLeft, newTop, newRight, newBottom);
                break;
            }
            AutofillId parentId = currentNode.getParentAutofillId();
            currentNode = parentId != null ? wrapper.getNode(parentId) : null;
        }
        return rectangle;
    }
}
