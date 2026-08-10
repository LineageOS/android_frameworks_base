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
import android.util.Log;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.VisualPropertySet;

import java.util.Optional;
import java.util.function.Function;

/** Utility methods for safely extracting properties from {@link VisualNode} objects. */
public final class VisualNodeExtractor {
    private static final String TAG = "VisualNodeExtractor";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private VisualNodeExtractor() {}

    /** Get the top coordinate of a {@link VisualNode} or 0 if it is missing. */
    public static int top(VisualNode node) {
        int val =
                safeVisualProperty(node.getVisualPropertySet(), VisualPropertySet::getTop)
                        .orElse(0);
        return val;
    }

    /** Get the left coordinate of a {@link VisualNode} or 0 if it is missing. */
    public static int left(VisualNode node) {
        int val =
                safeVisualProperty(node.getVisualPropertySet(), VisualPropertySet::getLeft)
                        .orElse(0);
        return val;
    }

    /** Get the width coordinate of a {@link VisualNode} or 0 if it is missing. */
    public static int width(VisualNode node) {
        int val =
                safeVisualProperty(node.getVisualPropertySet(), VisualPropertySet::getWidth)
                        .orElse(0);
        return val;
    }

    /** Get the height coordinate of a {@link VisualNode} or 0 if it is missing. */
    public static int height(VisualNode node) {
        int val =
                safeVisualProperty(node.getVisualPropertySet(), VisualPropertySet::getHeight)
                        .orElse(0);
        return val;
    }

    /** Gets the text of a {@link VisualNode} or an empty optional if it is missing. */
    public static Optional<String> text(@Nullable VisualNode node) {
        Optional<String> text = Optional.ofNullable(node).map(VisualNode::getText);
        return text;
    }

    /**
     * Gets the text of a {@link VisualNode}. If the text is missing, returns the content
     * description. If the content description is also missing, returns an empty optional.
     */
    public static Optional<String> textOrContentDescription(@Nullable VisualNode node) {
        if (node == null) {
            return Optional.empty();
        }
        String text = node.getText();
        if (text != null) {
            return Optional.of(text);
        }
        Optional<String> contentDesc = contentDescription(node).map(CharSequence::toString);
        return contentDesc;
    }

    /**
     * Gets the content description of a {@link VisualNode} or an empty optional if it is missing.
     */
    public static Optional<CharSequence> contentDescription(@Nullable VisualNode node) {
        if (node == null) {
            return Optional.empty();
        }
        Optional<CharSequence> desc =
                safeVisualProperty(
                        node.getVisualPropertySet(), VisualPropertySet::getContentDescription);
        return desc;
    }

    /** Returns the resource id of a {@link VisualNode} or an empty optional if it is missing. */
    public static Optional<String> resourceId(@Nullable VisualNode node) {
        if (node == null) {
            return Optional.empty();
        }
        Optional<String> id =
                safeVisualProperty(node.getVisualPropertySet(), VisualPropertySet::getResourceId);
        return id;
    }

    /** Returns the class name of a {@link VisualNode} or an empty optional if it is missing. */
    public static Optional<String> className(@Nullable VisualNode node) {
        if (node == null) {
            return Optional.empty();
        }
        Optional<String> id =
                safeVisualProperty(node.getVisualPropertySet(), VisualPropertySet::getClassName);
        return id;
    }

    private static <T> Optional<T> safeVisualProperty(
            @Nullable VisualPropertySet propertySet, Function<VisualPropertySet, T> getter) {
        return Optional.ofNullable(propertySet).map(getter);
    }

    /** Helper to get node id string for logging. */
    public static String nodeId(@Nullable VisualNode node) {
        return node == null ? "null" : String.valueOf(node.getAutofillId());
    }
}
