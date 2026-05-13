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

package com.android.extensions.computercontrol;

import android.graphics.Rect;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * A read-only snapshot of the UI structure of the screen.
 *
 * <p>This structure provides a hierarchical and categorical representation of the current UI state,
 * containing the windows and their respective UI hierarchies.</p>
 */
public final class ComputerControlUiSnapshot {

    private final List<WindowNode> mWindows;

    ComputerControlUiSnapshot(@NonNull android.companion.virtual.computercontrol
            .ComputerControlUiSnapshot snapshot) {
        Objects.requireNonNull(snapshot);
        List<WindowNode> windows = new ArrayList<>(snapshot.getWindows().size());
        for (var coreWindow : snapshot.getWindows()) {
            if (coreWindow != null) {
                windows.add(new WindowNode(coreWindow));
            }
        }
        mWindows = Collections.unmodifiableList(windows);
    }

    /**
     * Returns the list of window nodes present on the screen.
     */
    @NonNull
    public List<WindowNode> getWindows() {
        return mWindows;
    }

    /**
     * Represents a window in the UI structure snapshot.
     */
    public static final class WindowNode {
        private final android.companion.virtual.computercontrol.ComputerControlUiSnapshot
                .WindowNode mCoreWindowNode;
        @Nullable
        private final UiNode mRoot;

        WindowNode(@NonNull android.companion.virtual.computercontrol.ComputerControlUiSnapshot
                .WindowNode coreWindowNode) {
            mCoreWindowNode = Objects.requireNonNull(coreWindowNode);
            var coreRoot = coreWindowNode.getRoot();
            mRoot = coreRoot != null ? new UiNode(coreRoot) : null;
        }

        /**
         * Returns the bounding box of the window in screen pixels.
         */
        @NonNull
        public Rect getBounds() {
            return mCoreWindowNode.getBounds();
        }

        /**
         * Returns the title of the window, if available.
         */
        @Nullable
        public String getTitle() {
            return mCoreWindowNode.getTitle();
        }

        /**
         * Returns the root UI node of the window's UI hierarchy, if available.
         */
        @Nullable
        public UiNode getRoot() {
            return mRoot;
        }
    }

    /**
     * Represents a UI element (node) within a window in the UI structure snapshot.
     */
    public static final class UiNode {
        private final android.companion.virtual.computercontrol.ComputerControlUiSnapshot
                .UiNode mCoreUiNode;
        @GuardedBy("mCoreUiNode")
        private List<UiNode> mChildren;

        UiNode(@NonNull android.companion.virtual.computercontrol.ComputerControlUiSnapshot
                .UiNode coreUiNode) {
            mCoreUiNode = Objects.requireNonNull(coreUiNode);
        }

        /**
         * Returns the bounding box in screen pixels.
         */
        @NonNull
        public Rect getBounds() {
            return mCoreUiNode.getBounds();
        }

        /**
         * Returns child UI nodes of this element in the UI hierarchy.
         */
        @NonNull
        public List<UiNode> getChildren() {
            synchronized (mCoreUiNode) {
                if (mChildren == null) {
                    var coreChildren = mCoreUiNode.getChildren();
                    if (coreChildren.isEmpty()) {
                        mChildren = Collections.emptyList();
                    } else {
                        List<UiNode> children = new ArrayList<>(coreChildren.size());
                        for (var coreChild : coreChildren) {
                            if (coreChild != null) {
                                children.add(new UiNode(coreChild));
                            }
                        }
                        mChildren = Collections.unmodifiableList(children);
                    }
                }
                return mChildren;
            }
        }

        /**
         * Returns primary text content.
         */
        @Nullable
        public String getText() {
            return mCoreUiNode.getText();
        }

        /**
         * Returns accessibility description or alternate text.
         */
        @Nullable
        public String getContentDescription() {
            return mCoreUiNode.getContentDescription();
        }

        /**
         * Returns placeholder or instructional hint text.
         */
        @Nullable
        public String getHintText() {
            return mCoreUiNode.getHintText();
        }

        /**
         * Returns the UI component's class identifier.
         */
        @Nullable
        public String getClassName() {
            return mCoreUiNode.getClassName();
        }

        /**
         * Returns the application package hosting the element.
         */
        @Nullable
        public String getPackageName() {
            return mCoreUiNode.getPackageName();
        }

        /**
         * Returns the element's unique resource identifier.
         */
        @Nullable
        public String getEntryId() {
            return mCoreUiNode.getEntryId();
        }

        /**
         * Returns whether element accepts standard click interactions.
         */
        public boolean isClickable() {
            return mCoreUiNode.isClickable();
        }

        /**
         * Returns whether element accepts press-and-hold interactions.
         */
        public boolean isLongClickable() {
            return mCoreUiNode.isLongClickable();
        }

        /**
         * Returns whether element supports toggling checked states (e.g., checkboxes).
         */
        public boolean isCheckable() {
            return mCoreUiNode.isCheckable();
        }

        /**
         * Returns whether element is currently checked.
         */
        public boolean isChecked() {
            return mCoreUiNode.isChecked();
        }

        /**
         * Returns whether element can receive input focus.
         */
        public boolean isFocusable() {
            return mCoreUiNode.isFocusable();
        }

        /**
         * Returns whether element currently holds input focus.
         */
        public boolean isFocused() {
            return mCoreUiNode.isFocused();
        }

        /**
         * Returns whether element allows user text modification.
         */
        public boolean isEditable() {
            return mCoreUiNode.isEditable();
        }

        /**
         * Returns whether element acts as a scrollable container.
         */
        public boolean isScrollable() {
            return mCoreUiNode.isScrollable();
        }

        /**
         * Returns whether element is active and responsive to user input.
         */
        public boolean isEnabled() {
            return mCoreUiNode.isEnabled();
        }

        /**
         * Returns whether element contains masked text for secure entry.
         */
        public boolean isPassword() {
            return mCoreUiNode.isPassword();
        }

        /**
         * Returns whether element is currently highlighted or selected.
         */
        public boolean isSelected() {
            return mCoreUiNode.isSelected();
        }
    }
}
