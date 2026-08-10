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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.os.IBinder;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.VisualHierarchyWrapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Handles state data for a conversation session, including node-specific data and task-level
 * details. This class is designed to be a central point of access for state within the annotators.
 * It also manages a cached index of VisualNodes grouped by ViewType.
 *
 * <p>Methods are synchronized to ensure thread-safe access to the underlying mutable state.
 */
public final class ConversationSessionState {
    private static final String TAG = "ccapiConvSessionState";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    @GuardedBy("this")
    private final NodeAttributeStore mNodeAttributeStore;

    @GuardedBy("this")
    private final Context mContext;

    @GuardedBy("this")
    private UIState mUIState;

    @GuardedBy("this")
    private int mSessionId;

    @GuardedBy("this")
    @Nullable
    private String mPackageName;

    @GuardedBy("this")
    @Nullable
    private String mActivityName;

    @GuardedBy("this")
    @Nullable
    private String mLocusId;

    @GuardedBy("this")
    @Nullable
    private IBinder mWindowToken;

    @GuardedBy("this")
    @Nullable
    private VisualHierarchy mVisualHierarchy;

    @GuardedBy("this")
    private VisualHierarchyWrapper mVisualHierarchyWrapper;

    @GuardedBy("this")
    @Nullable
    private Map<Integer, List<VisualNode>> mCollectionIndex;

    private ConversationSessionState(
            ContentCaptureProcessingSessionMetadata metadata,
            @Nullable VisualHierarchy visualHierarchy,
            @NonNull Context context) {
        mNodeAttributeStore = new NodeAttributeStore();
        mUIState = new UIState();
        mVisualHierarchy = visualHierarchy;
        mVisualHierarchyWrapper =
                visualHierarchy != null ? VisualHierarchyWrapper.create(visualHierarchy) : null;
        mCollectionIndex = null; // Initialize cache as null
        mContext = Objects.requireNonNull(context);
        updateMetadata(metadata);
    }

  /** Creates a new ConversationSessionState instance. */
    public static ConversationSessionState create(
            ContentCaptureProcessingSessionMetadata metadata,
            @Nullable VisualHierarchy visualHierarchy,
            @NonNull Context context) {
        if (DEBUG) {
            Log.d(TAG, "created: metadata");
        }
        return new ConversationSessionState(metadata, visualHierarchy, context);
    }

  /**
     * Updates session metadata (e.g., session ID, package name, activity name, window token).
     *
     * @param metadata The updated session metadata.
     */
    public synchronized void updateMetadata(ContentCaptureProcessingSessionMetadata metadata) {
        Objects.requireNonNull(metadata);
        mSessionId = metadata.sessionId;
        if (metadata.context != null && metadata.context.getActivityComponent() != null) {
            mPackageName = metadata.context.getActivityComponent().getPackageName();
            mActivityName = metadata.context.getActivityComponent().getClassName();
        } else {
            mPackageName = null;
            mActivityName = null;
        }
        if (metadata.context != null && metadata.context.getLocusId() != null) {
            mLocusId = metadata.context.getLocusId().getId();
        } else {
            mLocusId = null;
        }
        if (metadata.context != null) {
            mWindowToken = metadata.context.getWindowToken();
        } else {
            mWindowToken = null;
        }
    }

  /**
     * Updates the visual hierarchy associated with this session, wrapping it and invalidating the
     * cached collections index.
     *
     * @param visualHierarchy The new visual hierarchy to set, or null.
     */
    public synchronized void updateVisualHierarchy(@Nullable VisualHierarchy visualHierarchy) {
        mVisualHierarchy = visualHierarchy;
        mVisualHierarchyWrapper = VisualHierarchyWrapper.create(visualHierarchy);
        mCollectionIndex = null; // Invalidate the cache
        if (DEBUG) {
            Log.d(
                    TAG,
                    "updateVisualHierarchy: Updated VisualHierarchy and invalidated "
                            + "collection index.");
        }
    }

  /** Gets the {@link NodeAttributeStore}. */
    public synchronized NodeAttributeStore getNodeAttributeStore() {
        return mNodeAttributeStore;
    }

  /** Gets the {@link UIState}. */
    public synchronized UIState getUIState() {
        return mUIState;
    }

  /** Clears the {@link UIState}. */
    public synchronized void clearUIState() {
        mUIState = new UIState();
    }

  /** Returns the session ID. */
    public synchronized int getSessionId() {
        return mSessionId;
    }

  /** Returns the locus ID from the active task. */
    @Nullable
    public synchronized String getActiveTaskLocusId() {
        return mLocusId;
    }

  /** Returns the package name of the active task. */
    @Nullable
    public synchronized String getActiveTaskPackageName() {
        return mPackageName;
    }

  /** Returns the class name of the activity in the active task. */
    @Nullable
    public synchronized String getActiveTaskActivityName() {
        return mActivityName;
    }

  /** Returns the window token of the active task. */
    @Nullable
    public synchronized IBinder getWindowToken() {
        return mWindowToken;
    }

  /**
     * Returns the active {@link VisualHierarchy} for this session, if present.
     *
     * @return The visual hierarchy, or null.
     */
    @Nullable
    public synchronized VisualHierarchy getVisualHierarchy() {
        return mVisualHierarchy;
    }

  /** Gets the {@link VisualHierarchyWrapper}. */
    public synchronized VisualHierarchyWrapper getVisualHierarchyWrapper() {
        return mVisualHierarchyWrapper;
    }

  /**
     * Returns an unmodifiable list of {@link VisualNode} instances labeled with the given type. The
     * order of the list is undefined. The result is cached for subsequent calls. The cache is
     * invalidated when the VisualHierarchy is updated.
     *
     * @param viewType The ViewType.Type to filter nodes by.
     */
    public synchronized List<VisualNode> getCollection(int viewType) {
        if (mCollectionIndex == null) {
            if (DEBUG) {
                Log.d(TAG, "getCollection: Initializing collection index.");
            }
            if (mVisualHierarchy == null) {
                mCollectionIndex = Collections.emptyMap();
                Log.i(TAG, "getCollection: VisualHierarchy is null, returned empty list.");
                return Collections.emptyList();
            }
            NodeAttributeStore nat = getNodeAttributeStore();
            Map<Integer, List<VisualNode>> groupedNodes =
                    mVisualHierarchy.getAllNodes().stream()
                            .filter(
                                    (node) -> {
                                        boolean hasAutofillId = node.getAutofillId() != null;
                                        boolean hasTypeData =
                                                nat.isViewTypeDataForNodeAvailable(node);

                                        int type = hasTypeData ? nat.getNodeViewType(node) : 0;
                                        String className =
                                                node.getVisualPropertySet() != null
                                                        ? node.getVisualPropertySet()
                                                                .getClassName()
                                                        : null;
                                        String resourceId =
                                                node.getVisualPropertySet() != null
                                                        ? node.getVisualPropertySet()
                                                                .getResourceId()
                                                        : null;

                                        if (!hasAutofillId) {
                                            return false;
                                        }

                                        if (!hasTypeData) {
                                            return false;
                                        }
                                        return type != ViewType.VIEW_TYPE_EXITED_VIEW;
                                    })
                            .collect(
                                    Collectors.groupingBy(
                                            node -> getNodeAttributeStore().getNodeViewType(node),
                                            HashMap::new,
                                            Collectors.toCollection(ArrayList::new)));
            // Make the lists within the map unmodifiable
            groupedNodes.forEach(
                    (key, value) -> groupedNodes.put(key, Collections.unmodifiableList(value)));
            mCollectionIndex = Collections.unmodifiableMap(groupedNodes);
        }
        List<VisualNode> result = mCollectionIndex.getOrDefault(viewType, Collections.emptyList());
        Log.i(
                TAG,
                "getCollection returning "
                        + result.size()
                        + " nodes for "
                        + viewTypeToString(viewType));
        return result;
    }

    private static String viewTypeToString(int viewType) {
        switch (viewType) {
            case ViewType.VIEW_TYPE_UNKNOWN:
                return "TYPE_UNKNOWN";
            case ViewType.VIEW_TYPE_SENT_MESSAGE_TEXT:
                return "TYPE_SENT_MESSAGE_TEXT";
            case ViewType.VIEW_TYPE_RECEIVED_MESSAGE_TEXT:
                return "TYPE_RECEIVED_MESSAGE_TEXT";
            case ViewType.VIEW_TYPE_GENERIC_MESSAGE_TEXT:
                return "TYPE_MESSAGE_TEXT";
            case ViewType.VIEW_TYPE_CONTACT_NAME:
                return "TYPE_CONTACT_NAME";
            case ViewType.VIEW_TYPE_DATE:
                return "TYPE_DATE";
            case ViewType.VIEW_TYPE_TIME:
                return "TYPE_TIME";
            case ViewType.VIEW_TYPE_CHROME:
                return "TYPE_CHROME";
            case ViewType.VIEW_TYPE_IMAGE:
                return "TYPE_IMAGE";
            case ViewType.VIEW_TYPE_TITLE:
                return "TYPE_TITLE";
            case ViewType.VIEW_TYPE_CONVERSATION_STATUS:
                return "TYPE_CONVERSATION_STATUS";
            case ViewType.VIEW_TYPE_RECEIVER_QUOTED_TEXT:
                return "TYPE_RECEIVER_QUOTED_TEXT";
            case ViewType.VIEW_TYPE_SENDER_QUOTED_TEXT:
                return "TYPE_SENDER_QUOTED_TEXT";
            case ViewType.VIEW_TYPE_QUOTED_CONTACT_NAME:
                return "TYPE_QUOTED_CONTACT_NAME";
            case ViewType.VIEW_TYPE_EXITED_VIEW:
                return "TYPE_EXITED_VIEW";
            case ViewType.VIEW_TYPE_STATUS_TEXT:
                return "TYPE_STATUS_TEXT";
            case ViewType.VIEW_TYPE_PROFILE_IMAGE:
                return "TYPE_PROFILE_IMAGE";
            case ViewType.VIEW_TYPE_UNSURE_SENT_RECEIVED_TEXT:
                return "TYPE_UNSURE_SENT_RECEIVED_TEXT";
            case ViewType.VIEW_TYPE_INPUT_BOX:
                return "TYPE_INPUT_BOX";
            default:
                return "UNKNOWN(" + viewType + ")";
        }
    }

  /**
     * Returns true if the wrapped {@link VisualHierarchy} has non-empty collections for each of the
     * provider {@link ViewType.Type} keys.
     *
     * @param keys An array of ViewType.Type keys to check.
     */
    public synchronized boolean hasKeys(int[] keys) {
        for (int viewType : keys) {
            if (getCollection(viewType).isEmpty()) {
                return false;
            }
        }
        return true;
    }

  /** Returns the width of the display in pixels. */
    public synchronized int getDisplayWidthPixels() {
        return mContext.getResources().getDisplayMetrics().widthPixels;
    }

  /** Returns the height of the display in pixels. */
    public synchronized int getDisplayHeightPixels() {
        return mContext.getResources().getDisplayMetrics().heightPixels;
    }

  /** Clears all stored state data. */
    public synchronized void clearStateData() {
        if (DEBUG) {
            Log.d(TAG, "clearStateData: Clearing all state.");
        }
        mNodeAttributeStore.clear();
        mUIState = new UIState();
        mSessionId = -1;
        mPackageName = null;
        mActivityName = null;
        mLocusId = null;
        mWindowToken = null;
        mVisualHierarchy = null;
        mVisualHierarchyWrapper = null; // Reset wrapper
        mCollectionIndex = null; // Clear cache
    }
}
