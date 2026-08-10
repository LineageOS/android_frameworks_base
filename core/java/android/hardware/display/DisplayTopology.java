/*
 * Copyright (C) 2024 The Android Open Source Project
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

package android.hardware.display;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.Nullable;
import android.annotation.TestApi;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.DisplayMetrics;
import android.util.IndentingPrintWriter;
import android.util.MathUtils;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;
import android.view.Display;

import androidx.annotation.NonNull;

import com.android.internal.annotations.VisibleForTesting;

import java.io.StringWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Represents the relative placement of extended displays.
 * Does not support concurrent calls, so a lock should be held when calling into this class.
 */

public final class DisplayTopology implements Parcelable {
    private static final String TAG = "DisplayTopology";
    private static final float EPSILON = 0.0001f;
    private static final float MAX_GAP = 5;

    // Constants denoting position of a display relative to another display.

    @TestApi
    public static final int POSITION_LEFT = 0;

    @TestApi
    public static final int POSITION_TOP = 1;

    @TestApi
    public static final int POSITION_RIGHT = 2;

    @TestApi
    public static final int POSITION_BOTTOM = 3;

    @Hide
    @IntDef(prefix = { "POSITION_" }, value = {
            POSITION_LEFT, POSITION_TOP, POSITION_RIGHT, POSITION_BOTTOM
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Position{}

    @android.annotation.NonNull
    public static final Creator<DisplayTopology> CREATOR =
            new Creator<>() {
                @Override
                public DisplayTopology createFromParcel(Parcel source) {
                    return new DisplayTopology(source);
                }

                @Override
                public DisplayTopology[] newArray(int size) {
                    return new DisplayTopology[size];
                }
            };

    /**
     * @param px The value in logical pixels
     * @param dpi The logical density of the display
     * @return The value in density-independent pixels
     */
    @Hide
    public static float pxToDp(float px, int dpi) {
        return px * DisplayMetrics.DENSITY_DEFAULT / dpi;
    }

    /**
     * @param dp The value in density-independent pixels
     * @param dpi The logical density of the display
     * @return The value in logical pixels
     */
    @Hide
    public static float dpToPx(float dp, int dpi) {
        return dp * dpi / DisplayMetrics.DENSITY_DEFAULT;
    }

    /**
     * The topology tree
     */
    @Nullable
    private TreeNode mRoot;

    /**
     * The logical display ID of the primary display that will show certain UI elements.
     * This is not necessarily the same as the default display.
     */
    private int mPrimaryDisplayId = Display.INVALID_DISPLAY;

    private @Position int mDefaultPositionOfSecondDisplay = POSITION_TOP;

    @Hide
    public DisplayTopology() {}

    /**
     * Set the default position of the external display.
     */
    @Hide
    public void setDefaultPosition(@Position int defaultPosition) {
        mDefaultPositionOfSecondDisplay = defaultPosition;
    }

    @Hide
    public DisplayTopology(@Nullable TreeNode root, int primaryDisplayId) {
        makeRoot(root);
        mPrimaryDisplayId = primaryDisplayId;
    }

    private DisplayTopology(@Nullable TreeNode root, int primaryDisplayId,
            @Position int defaultPosition) {
        this(root, primaryDisplayId);
        mDefaultPositionOfSecondDisplay = defaultPosition;
    }

    @Hide
    public DisplayTopology(Parcel source) {
        this(source.readTypedObject(TreeNode.CREATOR), source.readInt(), source.readInt());
    }

    @Hide
    @Nullable
    public TreeNode getRoot() {
        return mRoot;
    }

    private void makeRoot(@Nullable TreeNode node) {
        mRoot = node;
        if (mRoot != null) {
            // Set mRoot's position and offset to predictable values, just so we don't leak state
            // from some previous arrangement the node was used in, or leak arbitrary values passed
            // to the TreeNode constructor. The position and offset don't mean anything because
            // mRoot doesn't have a parent.
            mRoot.mPosition = POSITION_LEFT;
            mRoot.mOffset = 0f;
        }
    }

    @Hide
    public int getPrimaryDisplayId() {
        return mPrimaryDisplayId;
    }

    /**
     * Set the primary display.
     * @param displayId The ID of the new primary display. It needs to be present in the topology.
     */
    @Hide
    public void setPrimaryDisplayId(int displayId) {
        if (!containsDisplay(displayId)) {
            throw new IllegalArgumentException("Display " + displayId + " is not in the topology");
        }
        mPrimaryDisplayId = displayId;
    }

    @Hide
    public boolean isEmpty() {
        return mRoot == null;
    }

    @Hide
    public boolean hasMultipleDisplays() {
        return mRoot != null && mRoot.mChildren != null && !mRoot.mChildren.isEmpty();
    }

    /**
     * Add a display to the topology.
     * If this is the second display in the topology, it will be placed above the first display.
     * Subsequent displays will be places to the left or right of the second display.
     * @param displayId The logical display ID
     * @param logicalWidth The new width
     * @param logicalHeight The new height
     * @param logicalDensity The new density in dpi
     */
    @Hide
    public void addDisplay(
            int displayId, int logicalWidth, int logicalHeight, int logicalDensity) {
        if (containsDisplay(displayId)) {
            return;
        }
        if (displayId == Display.DEFAULT_DISPLAY) {
            mPrimaryDisplayId = displayId;
        }
        if (mRoot == null) {
            mRoot = new TreeNode(displayId, logicalWidth, logicalHeight, logicalDensity);
            mPrimaryDisplayId = displayId;
        } else if (mRoot.mChildren.isEmpty()) {
            // This is the 2nd display. Align the middles of the top and bottom edges,
            // or the left and right edges, depending on the default position.
            float offset;
            if (mDefaultPositionOfSecondDisplay == POSITION_TOP
                    || mDefaultPositionOfSecondDisplay == POSITION_BOTTOM) {
                float width = pxToDp(logicalWidth, logicalDensity);
                offset = mRoot.getWidth() / 2 - width / 2;
            } else {
                float height = pxToDp(logicalHeight, logicalDensity);
                offset = mRoot.getHeight() / 2 - height / 2;
            }
            TreeNode display = new TreeNode(
                    displayId, logicalWidth, logicalHeight, logicalDensity,
                    mDefaultPositionOfSecondDisplay, offset);
            mRoot.mChildren.add(display);
        } else {
            TreeNode rightMostDisplay = findRightMostDisplay(mRoot, mRoot.getWidth()).first;
            TreeNode newDisplay = new TreeNode(
                    displayId, logicalWidth, logicalHeight, logicalDensity, POSITION_RIGHT,
                    /* offset= */ 0);
            rightMostDisplay.mChildren.add(newDisplay);
        }
    }

    /**
     * Update the size of a display and normalize the topology.
     * @param displayId The logical display ID
     * @param logicalWidth The new width
     * @param logicalHeight The new height
     * @param logicalDensity The new density in dpi
     * @return True if the topology has changed.
     */
    @Hide
    public boolean updateDisplay(int displayId, int logicalWidth, int logicalHeight,
            int logicalDensity) {
        TreeNode display = findDisplay(displayId);
        if (display == null) {
            return false;
        }
        if (display.mLogicalWidth == logicalWidth && display.mLogicalHeight == logicalHeight
                && display.mLogicalDensity == logicalDensity) {
            return false;
        }
        display.mLogicalWidth = logicalWidth;
        display.mLogicalHeight = logicalHeight;
        display.mLogicalDensity = logicalDensity;
        normalize();
        Slog.i(TAG, "Display with ID " + displayId + " updated, new logical width: " + logicalWidth
                + ", new logicalHeight: " + logicalHeight + ", new density: " + logicalDensity);
        return true;
    }

    /**
     * Remove a display from the topology.
     * If removing the root, the first child of the root will become the new root, and the
     * remaining children will become the children of the new root.
     * If not removing the root, the children of the display will simply be linked to the parent.
     *
     * @param displayId The logical display ID
     * @return True if the display was present in the topology and removed.
     */
    @Hide
    public boolean removeDisplay(int displayId) {
        var displayAndParent = findDisplayAndParent(displayId);
        if (displayAndParent == null) {
            return false;
        }

        if (mRoot.mDisplayId == displayId) {
            if (mRoot.mChildren.isEmpty()) {
                mRoot = null;
            } else {
                List<TreeNode> children = mRoot.mChildren;

                // Make the first child the root.
                TreeNode firstChild = children.getFirst();
                makeRoot(firstChild);

                // Add the remaining children as the children of the new root and normalize.
                children.remove(firstChild);
                firstChild.mChildren.addAll(children);
                normalize();
            }
        } else {
            // If not removing the root, simply link the children to the parent and normalize.
            displayAndParent.second.mChildren.remove(displayAndParent.first);
            displayAndParent.second.mChildren.addAll(displayAndParent.first.mChildren);
            normalize();
        }

        if (mPrimaryDisplayId == displayId) {
            if (mRoot != null) {
                mPrimaryDisplayId = mRoot.mDisplayId;
            } else {
                mPrimaryDisplayId = Display.INVALID_DISPLAY;
            }
        }
        return true;
    }

    /**
     * Rearranges the topology toward the positions given for each display. The width and height of
     * each display, as well as the primary display, are not changed by this call.
     * <p>
     * Upon returning, the topology will be valid and normalized with each display as close to the
     * requested positions as possible.
     *
     * @param newPos the desired positions (upper-left corner) of each display. The keys in the map
     *               are the display IDs.
     * @throws IllegalArgumentException if the keys in {@code positions} are not the exact display
     *                                  IDs in this topology, no more, no less
     */
    @Hide
    public void rearrange(Map<Integer, PointF> newPos) {
        if (mRoot == null) {
            return;
        }
        var availableParents = new ArrayList<TreeNode>();

        availableParents.addLast(mRoot);

        var needsParent = allNodesIdMap();

        // In the case of missing items, if this check doesn't detect it, a NPE will be thrown
        // later.
        if (needsParent.size() != newPos.size()) {
            throw new IllegalArgumentException("newPos has wrong number of entries: " + newPos);
        }

        mRoot.mChildren.clear();
        for (TreeNode n : needsParent.values()) {
            n.mChildren.clear();
        }

        needsParent.remove(mRoot.mDisplayId);
        // Start with a root island and add children to it one-by-one until the island consists of
        // all the displays. The root island begins with only the root node, which has no
        // parent. Then we greedily choose an optimal pairing of two nodes, consisting of a node
        // from the island and a node not yet in the island. This is repeating until all nodes are
        // in the island.
        //
        // The optimal pair is the pair which has the smallest deviation. The deviation consists of
        // an x-axis component and a y-axis component, called xDeviation and yDeviation.
        //
        // The deviations are like distances but a little different. When they are calculated, each
        // dimension is treated differently, depending on which edges (left+right or top+bottom) are
        // attached.
        while (!needsParent.isEmpty()) {
            double bestDist = Double.POSITIVE_INFINITY;
            TreeNode bestChild = null, bestParent = null;

            for (var child : needsParent.values()) {
                PointF childPos = newPos.get(child.mDisplayId);
                float childRight = childPos.x + child.getWidth();
                float childBottom = childPos.y + child.getHeight();
                for (var parent : availableParents) {
                    PointF parentPos = newPos.get(parent.mDisplayId);
                    float parentRight = parentPos.x + parent.getWidth();
                    float parentBottom = parentPos.y + parent.getHeight();

                    // The "amount of overlap" indicates how much of one display is within the other
                    // (considering one axis only). It's zero if they only share an edge and
                    // negative if they're away from each other.
                    // A zero or negative overlap does not make a parenting ineligible, because we
                    // allow for attaching at the corner and for floating point error.
                    float xOverlap =
                            Math.min(parentRight, childRight) - Math.max(parentPos.x, childPos.x);
                    float yOverlap =
                            Math.min(parentBottom, childBottom) - Math.max(parentPos.y, childPos.y);
                    float xDeviation, yDeviation;

                    float offset;
                    int pos;
                    if (xOverlap > yOverlap) {
                        // Deviation in each dimension is a penalty in the potential parenting. In
                        // the next line, a negative xOverlap (no shared coverage in the x axis)
                        // results in an xDeviation (a penalty) but a non-negative xOverlap does
                        // not. A non-negative xOverlap indicates no horizontal shifting is needed
                        // to obtain a POSITION_TOP or POSITION_BOTTOM attachment.
                        //
                        // The Y deviation is simply the distance from the clamping edges.
                        //
                        // Treatment of the X and Y deviations are swapped for
                        // POSITION_LEFT/POSITION_RIGHT attachments in the "else" block below.
                        xDeviation = Math.min(xOverlap, 0);
                        if (childPos.y < parentPos.y) {
                            yDeviation = childBottom - parentPos.y;
                            pos = POSITION_TOP;
                        } else {
                            yDeviation = parentBottom - childPos.y;
                            pos = POSITION_BOTTOM;
                        }
                        offset = childPos.x - parentPos.x;
                    } else {
                        yDeviation = Math.min(yOverlap, 0);
                        if (childPos.x < parentPos.x) {
                            xDeviation = childRight - parentPos.x;
                            pos = POSITION_LEFT;
                        } else {
                            xDeviation = parentRight - childPos.x;
                            pos = POSITION_RIGHT;
                        }
                        offset = childPos.y - parentPos.y;
                    }

                    double dist = Math.hypot(xDeviation, yDeviation);
                    if (dist >= bestDist) {
                        continue;
                    }

                    bestDist = dist;
                    bestChild = child;
                    bestParent = parent;
                    // Eagerly update the child's parenting info, even though we may not use it, in
                    // which case it will be overwritten later.
                    bestChild.mPosition = pos;
                    bestChild.mOffset = offset;
                }
            }

            assert bestParent != null & bestChild != null;

            bestParent.addChild(bestChild);
            if (null == needsParent.remove(bestChild.mDisplayId)) {
                throw new IllegalStateException("child not in pending set! " + bestChild);
            }
            availableParents.add(bestChild);
        }

        // The conversion may have introduced an intersection of two display rects. If they are
        // bigger than our error tolerance, this function will remove them.
        normalize();
    }

    /**
     * Clamp offsets and remove any overlaps between displays.
     */
    @Hide
    public void normalize() {
        if (mRoot == null) {
            return;
        }
        clampOffsets(mRoot);

        List<NodeDerivedInfo> infoList = getInfo();

        // Sort the displays first by their depth in the tree, then by the distance of their top
        // left point from the root display's origin (0, 0). This way we process the displays
        // starting at the root and we push out a display if necessary.
        Comparator<NodeDerivedInfo> comparator = (info1, info2) -> {
            if (info1 == info2) {
                return 0;
            }

            int compareDepths = Integer.compare(info1.depth, info2.depth);
            if (compareDepths != 0) {
                return compareDepths;
            }

            return Double.compare(Math.hypot(info1.left, info1.top),
                    Math.hypot(info2.left, info2.top));
        };
        infoList.sort(comparator);

        for (int i = 1; i < infoList.size(); i++) {
            NodeDerivedInfo target = infoList.get(i);
            TreeNode targetDisplay = target.node;
            RectF targetBounds = target.absoluteBounds();
            NodeDerivedInfo lastIntersectingSourceDisplay = null;
            float lastOffsetX = 0;
            float lastOffsetY = 0;

            for (int j = 0; j < i; j++) {
                var source = infoList.get(j);
                RectF sourceBounds = source.absoluteBounds();

                if (!RectF.intersects(sourceBounds, targetBounds)) {
                    continue;
                }

                // Find the offset by which to move the display. Pick the smaller one among the x
                // and y axes.
                float offsetX = targetBounds.left >= 0
                        ? sourceBounds.right - targetBounds.left
                        : sourceBounds.left - targetBounds.right;
                float offsetY = targetBounds.top >= 0
                        ? sourceBounds.bottom - targetBounds.top
                        : sourceBounds.top - targetBounds.bottom;
                if (Math.abs(offsetX) <= Math.abs(offsetY)) {
                    targetBounds.left += offsetX;
                    targetBounds.right += offsetX;
                    // We need to also update the offset in the tree
                    if (targetDisplay.mPosition == POSITION_TOP
                            || targetDisplay.mPosition == POSITION_BOTTOM) {
                        targetDisplay.mOffset += offsetX;
                    }
                    offsetY = 0;
                } else {
                    targetBounds.top += offsetY;
                    targetBounds.bottom += offsetY;
                    // We need to also update the offset in the tree
                    if (targetDisplay.mPosition == POSITION_LEFT
                            || targetDisplay.mPosition == POSITION_RIGHT) {
                        targetDisplay.mOffset += offsetY;
                    }
                    offsetX = 0;
                }

                lastIntersectingSourceDisplay = source;
                lastOffsetX = offsetX;
                lastOffsetY = offsetY;
            }

            // Now re-parent the target display to the last intersecting source display if it no
            // longer touches its parent.
            if (lastIntersectingSourceDisplay == null) {
                // There was no overlap.
                continue;
            }
            NodeDerivedInfo parent = target.parent;
            RectF parentBounds = parent.absoluteBounds();
            if (parent == lastIntersectingSourceDisplay) {
                // The displays are moved in such a way that they're adjacent to the intersecting
                // display. If the last intersecting display happens to be the parent then we
                // already know that the display is adjacent to its parent.
                continue;
            }

            RectF childBounds = targetBounds;
            // Check that the edges are on the same line
            boolean areTouching = switch (targetDisplay.mPosition) {
                case POSITION_LEFT -> floatEquals(parentBounds.left, childBounds.right);
                case POSITION_RIGHT -> floatEquals(parentBounds.right, childBounds.left);
                case POSITION_TOP -> floatEquals(parentBounds.top, childBounds.bottom);
                case POSITION_BOTTOM -> floatEquals(parentBounds.bottom, childBounds.top);
                default -> throw new IllegalStateException(
                        "Unexpected value: " + targetDisplay.mPosition);
            };
            // Check that the offset is within bounds
            areTouching &= switch (targetDisplay.mPosition) {
                case POSITION_LEFT, POSITION_RIGHT ->
                        childBounds.bottom + EPSILON > parentBounds.top
                                && childBounds.top < parentBounds.bottom + EPSILON;
                case POSITION_TOP, POSITION_BOTTOM ->
                        childBounds.right + EPSILON > parentBounds.left
                                && childBounds.left < parentBounds.right + EPSILON;
                default -> throw new IllegalStateException(
                        "Unexpected value: " + targetDisplay.mPosition);
            };

            if (!areTouching) {
                // Re-parent the display.
                parent.node.mChildren.remove(targetDisplay);
                RectF lastIntersectingSourceDisplayBounds =
                        lastIntersectingSourceDisplay.absoluteBounds();
                lastIntersectingSourceDisplay.node.mChildren.add(targetDisplay);

                if (lastOffsetX != 0) {
                    targetDisplay.mPosition = lastOffsetX > 0 ? POSITION_RIGHT : POSITION_LEFT;
                    targetDisplay.mOffset =
                            childBounds.top - lastIntersectingSourceDisplayBounds.top;
                } else if (lastOffsetY != 0) {
                    targetDisplay.mPosition = lastOffsetY > 0 ? POSITION_BOTTOM : POSITION_TOP;
                    targetDisplay.mOffset =
                            childBounds.left - lastIntersectingSourceDisplayBounds.left;
                }
            }
        }

        // Sort children lists by display ID.
        final Comparator<TreeNode> idComparator = (d1, d2) -> {
            return Integer.compare(d1.mDisplayId, d2.mDisplayId);
        };
        for (NodeDerivedInfo info : infoList) {
            info.node.mChildren.sort(idComparator);
        }
    }

    /**
     * @return A deep copy of the topology that will not be modified by the system.
     */
    @Hide
    public DisplayTopology copy() {
        TreeNode rootCopy = mRoot == null ? null : mRoot.copy();
        return new DisplayTopology(
                rootCopy, mPrimaryDisplayId, mDefaultPositionOfSecondDisplay);
    }

    /**
     * Assign absolute bounds in dp to each display. The top-left corner of the root is at position
     * (0, 0).
     * @return Map from logical display ID to the display's absolute bounds in dp
     */
    @NonNull
    public SparseArray<RectF> getAbsoluteBounds() {
        List<NodeDerivedInfo> infoList = getInfo();
        SparseArray<RectF> boundsById = new SparseArray<>();
        for (NodeDerivedInfo info : infoList) {
            boundsById.append(info.node.mDisplayId, info.absoluteBounds());
        }
        return boundsById;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mRoot, flags);
        dest.writeInt(mPrimaryDisplayId);
        dest.writeInt(mDefaultPositionOfSecondDisplay);
    }

    /**
     * Print the object's state and debug information into the given stream.
     * @param pw The stream to dump information to.
     */
    @Hide
    public void dump(IndentingPrintWriter pw) {
        pw.println("DisplayTopology:");
        pw.println("--------------------");
        pw.increaseIndent();

        pw.println("mPrimaryDisplayId: " + mPrimaryDisplayId);

        pw.println("Topology tree:");
        if (mRoot != null) {
            pw.increaseIndent();
            mRoot.dump(pw);
            pw.decreaseIndent();
        }

        pw.decreaseIndent();
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof DisplayTopology)) {
            return false;
        }
        return obj.toString().equals(toString());
    }

    @Override
    public int hashCode() {
        return toString().hashCode();
    }

    @Override
    public String toString() {
        StringWriter out = new StringWriter();
        dump(new IndentingPrintWriter(out));
        return out.toString();
    }

    /**
     * @param display The display from which the search should start.
     * @param xPos The x position of the right edge of that display.
     * @return The display that is the furthest to the right and the x position of the right edge
     * of that display
     */
    private static Pair<TreeNode, Float> findRightMostDisplay(TreeNode display, float xPos) {
        Pair<TreeNode, Float> result = new Pair<>(display, xPos);
        for (TreeNode child : display.mChildren) {
            // The x position of the right edge of the child
            float childXPos;
            switch (child.mPosition) {
                case POSITION_LEFT -> childXPos = xPos - display.getWidth();
                case POSITION_TOP, POSITION_BOTTOM ->
                        childXPos = xPos - display.getWidth() + child.mOffset + child.getWidth();
                case POSITION_RIGHT -> childXPos = xPos + child.getWidth();
                default -> throw new IllegalStateException("Unexpected value: " + child.mPosition);
            }

            // Recursive call - find the rightmost display starting from the child
            Pair<TreeNode, Float> childResult = findRightMostDisplay(child, childXPos);
            // Check if the one found is further right
            if (childResult.second > result.second) {
                result = new Pair<>(childResult.first, childResult.second);
            }
        }
        return result;
    }

    /**
     * True if the logical display ID is present in the topology.
     */
    @Hide
    public boolean containsDisplay(int displayId) {
        return findDisplay(displayId) != null;
    }

    /**
     * Get the tree node for the given logical display ID.
     */
    @Hide
    @Nullable
    public TreeNode findDisplay(int displayId) {
        var displayAndParent = findDisplayAndParent(displayId);
        return displayAndParent != null ? displayAndParent.first : null;
    }

    /**
     * Return a pair of the tree node with the given ID and its parent.
     */
    @Nullable
    private Pair<TreeNode, TreeNode> findDisplayAndParent(int displayId) {
        return findDisplayAndParent(displayId, mRoot, /* startingNodeParent= */ null);
    }

    @Nullable
    private static Pair<TreeNode, TreeNode> findDisplayAndParent(int displayId,
            @Nullable TreeNode startingNode, @Nullable TreeNode startingNodeParent) {
        if (startingNode == null) {
            return null;
        }
        if (startingNode.mDisplayId == displayId) {
            return new Pair<>(startingNode, startingNodeParent);
        }
        for (TreeNode child : startingNode.mChildren) {
            var displayAndParent = findDisplayAndParent(displayId, child, startingNode);
            if (displayAndParent != null) {
                return displayAndParent;
            }
        }
        return null;
    }

    private record NodeDerivedInfo(
            TreeNode node, float left, float top, @Nullable NodeDerivedInfo parent, int depth) {
        RectF absoluteBounds() {
            return new RectF(left, top, left + node.getWidth(), top + node.getHeight());
        }
    }

    /**
     * Derives information about each node of the topology. Assigns positions to each display to
     * compute the bounds. The root is at position (0, 0).
     */
    private List<NodeDerivedInfo> getInfo() {
        List<NodeDerivedInfo> info = new ArrayList<>();
        if (mRoot != null) {
            NodeDerivedInfo rootInfo = new NodeDerivedInfo(
                    mRoot, /* left= */ 0f, /* top= */ 0f, /* parent= */ null, /* depth= */ 0);
            getSubTreeInfo(info, rootInfo);
        }
        return info;
    }

    /**
     * Get information about a part of the topology rooted at the given start node. This method will
     * add the start node to the {@code info} list automatically.
     * @param info the list to store all node information
     * @param startNode the starting node
     */
    private static void getSubTreeInfo(List<NodeDerivedInfo> info, NodeDerivedInfo startNode) {
        info.add(startNode);
        for (TreeNode child : startNode.node.mChildren) {
            float xDiff = switch (child.mPosition) {
                case POSITION_LEFT -> -child.getWidth();
                case POSITION_RIGHT -> startNode.node.getWidth();
                default -> child.mOffset;
            };
            float yDiff = switch (child.mPosition) {
                case POSITION_TOP -> -child.getHeight();
                case POSITION_BOTTOM -> startNode.node.getHeight();
                default -> child.mOffset;
            };
            var childInfo = new NodeDerivedInfo(child, startNode.left + xDiff,
                    startNode.top + yDiff, startNode, startNode.depth + 1);
            getSubTreeInfo(info, childInfo);
        }
    }

    /**
     * Check if two displays are touching.
     * If the gap between two edges is <= {@link MAX_GAP}, they are still considered adjacent.
     * The position indicates where the second display is touching the first one and the offset
     * indicates where along the first display the second display is located.
     * @param bounds1 The bounds of the first display
     * @param bounds2 The bounds of the second display
     * @return Empty list if the displays are not adjacent;
     * List of one Pair(position, offset) if the displays are adjacent but not by a corner;
     * List of two Pair(position, offset) if the displays are adjacent by a corner.
     */
    private List<Pair<Integer, Float>> findDisplayPlacements(RectF bounds1, RectF bounds2) {
        List<Pair<Integer, Float>> placements = new ArrayList<>();
        if (bounds1.top <= bounds2.bottom + MAX_GAP && bounds2.top <= bounds1.bottom + MAX_GAP) {
            if (MathUtils.abs(bounds1.left - bounds2.right) <= MAX_GAP) {
                placements.add(new Pair<>(POSITION_LEFT, bounds2.top - bounds1.top));
            }
            if (MathUtils.abs(bounds1.right - bounds2.left) <= MAX_GAP) {
                placements.add(new Pair<>(POSITION_RIGHT, bounds2.top - bounds1.top));
            }
        }
        if (bounds1.left <= bounds2.right + MAX_GAP && bounds2.left <= bounds1.right + MAX_GAP) {
            if (MathUtils.abs(bounds1.top - bounds2.bottom) < MAX_GAP) {
                placements.add(new Pair<>(POSITION_TOP, bounds2.left - bounds1.left));
            }
            if (MathUtils.abs(bounds1.bottom - bounds2.top) < MAX_GAP) {
                placements.add(new Pair<>(POSITION_BOTTOM, bounds2.left - bounds1.left));
            }
        }
        return placements;
    }

    @TestApi
    public @NonNull DisplayTopologyGraph getGraph() {
        // Sort the displays by position
        List<NodeDerivedInfo> infoList = getInfo();
        Comparator<NodeDerivedInfo> byPosition = (display1, display2) -> {
            int compareX = Float.compare(display1.left, display2.left);
            if (compareX != 0) {
                return compareX;
            }
            return Float.compare(display1.top, display2.top);
        };
        infoList.sort(byPosition);

        // DisplayNode objects are not final yet, adjacentEdges will be populated at a later stage
        DisplayTopologyGraph.DisplayNode[] nodes =
                new DisplayTopologyGraph.DisplayNode[infoList.size()];
        for (int i = 0; i < infoList.size(); i++) {
            NodeDerivedInfo info = infoList.get(i);
            nodes[i] = new DisplayTopologyGraph.DisplayNode(info.node.mDisplayId,
                    info.node.mLogicalDensity, info.absoluteBounds());
        }

        List<DisplayTopologyGraph.AdjacentEdge>[] adjacentEdges = new List[infoList.size()];
        for (int i = 0; i < infoList.size(); i++) {
            adjacentEdges[i] = new ArrayList<>(Math.min(10, infoList.size()));
        }

        // Find touching displays
        for (int i = 0; i < infoList.size(); i++) {
            DisplayTopologyGraph.DisplayNode node1 = nodes[i];
            RectF bounds1 = infoList.get(i).absoluteBounds();
            List<DisplayTopologyGraph.AdjacentEdge> adjacentEdges1 = adjacentEdges[i];
            for (int j = i + 1; j < infoList.size(); j++) {
                DisplayTopologyGraph.DisplayNode node2 = nodes[j];
                RectF bounds2 = infoList.get(j).absoluteBounds();
                List<DisplayTopologyGraph.AdjacentEdge> adjacentEdges2 = adjacentEdges[j];

                for (Pair<Integer, Float> placement : findDisplayPlacements(bounds1, bounds2)) {
                    adjacentEdges1.add(new DisplayTopologyGraph.AdjacentEdge(node2, /* position= */
                            placement.first, /* offsetDp= */ placement.second));
                }
                for (Pair<Integer, Float> placement : findDisplayPlacements(bounds2, bounds1)) {
                    adjacentEdges2.add(new DisplayTopologyGraph.AdjacentEdge(node1, /* position= */
                            placement.first, /* offsetDp= */ placement.second));
                }
                if (bounds2.left >= bounds1.right + EPSILON) {
                    // This and the subsequent displays are already too far away
                    break;
                }
            }
        }

        for (int i = 0; i < nodes.length; i++) {
            nodes[i].setAdjacentEdges(
                    adjacentEdges[i].toArray(new DisplayTopologyGraph.AdjacentEdge[0]));
        }
        return new DisplayTopologyGraph(mPrimaryDisplayId, nodes);
    }

    /**
     * Calculates a direction vector from one display to another in the global DP space.
     *
     *   @param fromDisplayId The ID of the starting display.
     *   @param toDisplayId The ID of the destination display.
     *   @param fromWindowBoundsPx Optional local bounds (in pixels) of a window on the starting
     *                             display. If set, the vector starts at the center of these bounds.
     *                             If null, the vector starts at the center of the display.
     *   @param toWindowBoundsPx Optional local bounds (in pixels) of a window on the destination
     *                           display. If set, the vector ends at the center of these bounds.
     *                           If null, the vector ends at the center of the display.
     *   @return A {@link PointF} vector in DP. Returns a zero vector if one of the displays does
     *   not exist.
     *   @throws IllegalArgumentException if one of the displays is not in the topology
     */
    @Hide
    public @NonNull PointF calculateRelativeDirection(int fromDisplayId, int toDisplayId,
            @Nullable Rect fromWindowBoundsPx, @Nullable Rect toWindowBoundsPx) {
        SparseArray<RectF> absoluteDisplayBoundsDp = getAbsoluteBounds();
        RectF fromDisplayRectDp = absoluteDisplayBoundsDp.get(fromDisplayId);
        RectF toDisplayRectDp = absoluteDisplayBoundsDp.get(toDisplayId);
        if (fromDisplayRectDp == null || toDisplayRectDp == null) {
            throw new IllegalArgumentException("One of the displays is not part of the display "
                    + "topology.");
        }
        PointF sourceDp = getDpCenterPosition(fromDisplayId, fromDisplayRectDp,
                fromWindowBoundsPx);
        PointF targetDp = getDpCenterPosition(toDisplayId, toDisplayRectDp, toWindowBoundsPx);
        return new PointF(targetDp.x - sourceDp.x, targetDp.y - sourceDp.y);
    }

    /**
     * Helper method to calculate the center of window or center of display in the global DP space.
     *
     * @param displayId     The ID of the display.
     * @param displayRectDp The absolute bounds of the display in DP.
     * @param windowBoundsPx Optional local bounds of a window in pixels. If provided, the center
     *                       of these bounds is converted to DP and offset from the display's
     *                       top-left corner. If null, the center of the display is returned.
     * @return The center position in the global DP space.
     */
    private @NonNull PointF getDpCenterPosition(int displayId, RectF displayRectDp,
            @Nullable Rect windowBoundsPx) {
        if (windowBoundsPx != null) {
            TreeNode displayNode = findDisplay(displayId);
            if (displayNode != null) {
                PointF positionDp = new PointF(displayRectDp.left, displayRectDp.top);
                final int density = displayNode.getLogicalDensity();
                positionDp.offset(pxToDp(windowBoundsPx.centerX(), density),
                        pxToDp(windowBoundsPx.centerY(), density));
                return positionDp;
            }
        }
        return new PointF(displayRectDp.centerX(), displayRectDp.centerY());
    }

    /**
     * Tests whether two float values are within a small enough tolerance of each other.
     * @param a first float to compare
     * @param b second float to compare
     * @return whether the two values are within a small enough tolerance value
     */
    private static boolean floatEquals(float a, float b) {
        return a == b || (Float.isNaN(a) && Float.isNaN(b)) || Math.abs(a - b) < EPSILON;
    }

    /**
     * Returns a map of all TreeNodes indexed by the display ID.
     */
    @Hide
    @NonNull
    public Map<Integer, TreeNode> allNodesIdMap() {
        var found = new HashMap<Integer, TreeNode>();

        if (mRoot == null) {
            return found;
        }

        var pend = new ArrayDeque<TreeNode>();
        pend.push(mRoot);

        do {
            TreeNode node = pend.pop();
            found.put(node.mDisplayId, node);
            pend.addAll(node.mChildren);
        } while (!pend.isEmpty());

        return found;
    }

    /**
     * Ensure that the offsets of all displays within the given tree are within bounds.
     * @param display The starting node
     */
    private void clampOffsets(@Nullable TreeNode display) {
        if (display == null) {
            return;
        }
        for (TreeNode child : display.mChildren) {
            // Ensure cursor can cross display by forcing parent-child displays to overlap by 1px
            float parentPixelDp = pxToDp(1, display.mLogicalDensity);
            float childPixelDp = pxToDp(1, child.mLogicalDensity);
            float minOverlap = Math.max(parentPixelDp, childPixelDp);

            if (child.mPosition == POSITION_LEFT || child.mPosition == POSITION_RIGHT) {
                child.mOffset = MathUtils.constrain(
                        child.mOffset,
                        -child.getHeight() + minOverlap,
                        display.getHeight() - minOverlap);
            } else if (child.mPosition == POSITION_TOP || child.mPosition == POSITION_BOTTOM) {
                child.mOffset = MathUtils.constrain(
                        child.mOffset,
                        -child.getWidth() + minOverlap,
                        display.getWidth() - minOverlap);
            }
            clampOffsets(child);
        }
    }

    @Hide
    public static final class TreeNode implements Parcelable {

        @android.annotation.NonNull
        public static final Creator<TreeNode> CREATOR =
                new Creator<>() {
                    @Override
                    public TreeNode createFromParcel(Parcel source) {
                        return new TreeNode(source);
                    }

                    @Override
                    public TreeNode[] newArray(int size) {
                        return new TreeNode[size];
                    }
                };

        /**
         * The logical display ID
         */
        private final int mDisplayId;

        /**
         * The logical width of the display in pixels.
         */
        private int mLogicalWidth;

        /**
         * The logical height of the display in pixels.
         */
        private int mLogicalHeight;

        /**
         * The logical display density which is the basis for density-independent pixels.
         */
        private int mLogicalDensity;

        /**
         * The position of this display relative to its parent.
         */
        @Position
        private int mPosition;

        /**
         * The distance from the top edge of the parent display to the top edge of this display (in
         * case of POSITION_LEFT or POSITION_RIGHT) or from the left edge of the parent display
         * to the left edge of this display (in case of POSITION_TOP or POSITION_BOTTOM). The unit
         * used is density-independent pixels (dp).
         */
        private float mOffset;

        private final List<TreeNode> mChildren;

        private TreeNode(int displayId, int logicalWidth, int logicalHeight, int logicalDensity) {
            this(displayId, logicalWidth, logicalHeight, logicalDensity,
                    POSITION_LEFT, /* offset= */ 0, List.of());
        }

        @VisibleForTesting
        public TreeNode(int displayId, int logicalWidth, int logicalHeight, int logicalDensity,
                        @Position int position, float offset) {
            this(displayId, logicalWidth, logicalHeight, logicalDensity, position, offset,
                    List.of());
        }

        public TreeNode(int displayId, int logicalWidth, int logicalHeight, int logicalDensity,
                        @Position int position, float offset, List<TreeNode> children) {
            mDisplayId = displayId;
            mLogicalWidth = logicalWidth;
            mLogicalHeight = logicalHeight;
            mLogicalDensity = logicalDensity;
            mPosition = position;
            mOffset = offset;
            mChildren = new ArrayList<>(children);
        }

        public TreeNode(Parcel source) {
            this(source.readInt(), source.readInt(), source.readInt(), source.readInt(),
                    source.readInt(), source.readFloat());
            source.readTypedList(mChildren, CREATOR);
        }

        public int getDisplayId() {
            return mDisplayId;
        }

        /**
         * Width of the display in device-independent pixels.
         */
        public float getWidth() {
            return pxToDp(mLogicalWidth, mLogicalDensity);
        }

        /**
         * Height of the display in device-independent pixels.
         */
        public float getHeight() {
            return pxToDp(mLogicalHeight, mLogicalDensity);
        }

        public int getLogicalWidth() {
            return mLogicalWidth;
        }

        public int getLogicalHeight() {
            return mLogicalHeight;
        }

        public int getLogicalDensity() {
            return mLogicalDensity;
        }

        public int getPosition() {
            return mPosition;
        }

        public void setPosition(@Position int position) {
            mPosition = position;
        }

        public float getOffset() {
            return mOffset;
        }

        public List<TreeNode> getChildren() {
            return Collections.unmodifiableList(mChildren);
        }

        /**
         * @return A deep copy of the node that will not be modified by the system.
         */
        public TreeNode copy() {
            TreeNode copy = new TreeNode(
                    mDisplayId, mLogicalWidth, mLogicalHeight, mLogicalDensity, mPosition, mOffset);
            for (TreeNode child : mChildren) {
                copy.mChildren.add(child.copy());
            }
            return copy;
        }

        @Override
        public String toString() {
            return "Display {id=" + mDisplayId + ", logical width=" + mLogicalWidth
                    + ", logical height=" + mLogicalHeight + ", logical density=" + mLogicalDensity
                    + ", position=" + positionToString(mPosition) + ", offset=" + mOffset + "}";
        }

        /**
         * @param position The position
         * @return The string representation
         */
        public static String positionToString(@Position int position) {
            return switch (position) {
                case POSITION_LEFT -> "left";
                case POSITION_TOP -> "top";
                case POSITION_RIGHT -> "right";
                case POSITION_BOTTOM -> "bottom";
                default -> throw new IllegalStateException("Unexpected value: " + position);
            };
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeInt(mDisplayId);
            dest.writeInt(mLogicalWidth);
            dest.writeInt(mLogicalHeight);
            dest.writeInt(mLogicalDensity);
            dest.writeInt(mPosition);
            dest.writeFloat(mOffset);
            dest.writeTypedList(mChildren);
        }

        /**
         * Print the object's state and debug information into the given stream.
         * @param ipw The stream to dump information to.
         */
        public void dump(IndentingPrintWriter ipw) {
            ipw.println(this);
            ipw.increaseIndent();
            for (TreeNode child : mChildren) {
                child.dump(ipw);
            }
            ipw.decreaseIndent();
        }

        /**
         * @param child The child to add
         */
        @VisibleForTesting
        public void addChild(TreeNode child) {
            mChildren.add(child);
        }
    }
}
