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
package com.android.server.contentcapture.processing.ephemeral_memory;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ComponentName;
import android.graphics.Rect;
import android.service.contentcapture.ActivityEvent;
import android.service.contentcapture.ContentCaptureProcessingRule;
import com.android.server.contentcapture.ContentCaptureProcessingRuleSet;
import android.service.contentcapture.MemoryRecentViewRule;
import android.service.contentcapture.MemoryUserInputRule;
import android.service.personalcontext.hint.CapturedText;
import android.service.personalcontext.hint.RecentViewHint;
import android.service.personalcontext.hint.UserInputHint;
import android.service.personalcontext.hint.UserInputText;
import android.util.Slog;
import android.view.autofill.AutofillId;
import android.view.contentcapture.ContentCaptureEvent;
import com.android.server.contentcapture.processing.ContentCaptureProcessingModule;
import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.TargetedHint;
import com.android.server.contentcapture.processing.VisualHierarchy;
import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.VisualPropertySet;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import android.os.Handler;

/** Module responsible for Ephemeral Memory features (RecentViewHint and UserInputHint). */
public final class EphemeralMemoryModule extends ContentCaptureProcessingModule {
    private static final String TAG = EphemeralMemoryModule.class.getSimpleName();
    private final Map<Integer, VisualHierarchy> mSessionHierarchies = new HashMap<>();
    private final Map<Integer, ComponentName> mSessionComponents = new HashMap<>();
    private final Map<Integer, List<ContentCaptureProcessingRuleSet>> mSessionRuleSets =
            new HashMap<>();
    private final Map<Integer, Map<AutofillId, VisualPropertySet>> mSessionSeenNodes =
            new HashMap<>();
    static final int MAX_TRACKED_PACKAGES = 20;
    static final int MAX_HISTORY_PER_PACKAGE = 10;
    static final long TTL_MILLIS = 5 * 60 * 1000; // 5 minutes

    public EphemeralMemoryModule(@NonNull Handler handler, @NonNull HintCallback hintCallback) {
        super(handler, hintCallback);
    }

    static class CapturedDataSession {
        final List<CapturedText> capturedTexts;
        final long timestampMillis;
        final int sessionId;

        CapturedDataSession(List<CapturedText> capturedTexts, long timestampMillis, int sessionId) {
            this.capturedTexts = capturedTexts;
            this.timestampMillis = timestampMillis;
            this.sessionId = sessionId;
        }
    }

    final Map<String, List<CapturedDataSession>> mPackageHistory =
            new LinkedHashMap<String, List<CapturedDataSession>>(
                    MAX_TRACKED_PACKAGES, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, List<CapturedDataSession>> eldest) {
                    return size() > MAX_TRACKED_PACKAGES;
                }
            };

    @Override
    public void onSessionStarted(@NonNull ContentCaptureProcessingSessionMetadata metadata) {
        if (metadata.ruleSets != null) {
            mSessionRuleSets.put(metadata.sessionId, metadata.ruleSets);
        }
        if (metadata.context != null && metadata.context.getActivityComponent() != null) {
            mSessionComponents.put(metadata.sessionId, metadata.context.getActivityComponent());
            Slog.d(
                    TAG,
                    "ContentCapture: Session started for component "
                            + metadata.context.getActivityComponent()
                            + " with sessionId "
                            + metadata.sessionId);
        } else {
            Slog.d(
                    TAG,
                    "ContentCapture: No activity component found for sessionId "
                            + metadata.sessionId);
        }
    }

    @Override
    public void onSessionFinished(@NonNull ContentCaptureProcessingSessionMetadata metadata) {
        mSessionHierarchies.remove(metadata.sessionId);
        mSessionComponents.remove(metadata.sessionId);
        mSessionRuleSets.remove(metadata.sessionId);
        mSessionSeenNodes.remove(metadata.sessionId);
    }

    @Override
    public void processEvent(
            @NonNull ContentCaptureProcessingSessionMetadata metadata,
            @NonNull ContentCaptureEvent event,
            @NonNull VisualHierarchy visualHierarchy) {
        // Cache the current session's latest visual hierarchy.
        mSessionHierarchies.put(metadata.sessionId, visualHierarchy);

        // 1. Process and record visual hierarchy content for RecentViewHint generation.
        processRecentViewData(metadata, visualHierarchy);

        // 2. Process text changes to detect and trigger UserInputHint dispatch.
        processUserInput(metadata, event, visualHierarchy);
    }

    /**
     * Extracts text elements from the visual hierarchy and caches them in the package history to
     * support generating {@link RecentViewHint}s when the active activity pauses.
     *
     * @param metadata the metadata of the current session
     * @param visualHierarchy the current visual hierarchy showing on screen
     */
    private void processRecentViewData(
            @NonNull ContentCaptureProcessingSessionMetadata metadata,
            @NonNull VisualHierarchy visualHierarchy) {
        // Retrieve the component name linked to this session.
        ComponentName compName = mSessionComponents.get(metadata.sessionId);
        if (compName == null) {
            Slog.d(
                    TAG,
                    "processRecentViewData: No component name found for session "
                            + metadata.sessionId);
            return;
        }

        String packageName = compName.getPackageName();
        // Dump all eligible text content nodes currently present in the visual hierarchy.
        List<CapturedText> capturedTextList = dumpHierarchy(visualHierarchy, metadata.sessionId);
        if (capturedTextList.isEmpty()) {
            return;
        }

        // Retrieve or initialize the sliding history window for this package.
        List<CapturedDataSession> history = mPackageHistory.get(packageName);
        if (history == null) {
            history = new ArrayList<>();
            mPackageHistory.put(packageName, history);
        }

        // Find if we already have a recorded history for this specific session.
        int existingIndex = -1;
        for (int i = 0; i < history.size(); i++) {
            if (history.get(i).sessionId == metadata.sessionId) {
                existingIndex = i;
                break;
            }
        }

        // Create the new captured data session with the current timestamp.
        CapturedDataSession newSessionData =
                new CapturedDataSession(
                        capturedTextList, System.currentTimeMillis(), metadata.sessionId);

        // Update the existing session data or append a new entry to the history history,
        // maintaining the maximum cap per package.
        if (existingIndex >= 0) {
            history.set(existingIndex, newSessionData);
        } else {
            history.add(newSessionData);
            if (history.size() > MAX_HISTORY_PER_PACKAGE) {
                history.remove(0);
            }
        }
    }

    /**
     * Evaluates text change events and generates a {@link UserInputHint} if the corresponding view
     * ID is configured to be tracked for user input.
     *
     * @param metadata the metadata of the current session
     * @param event the content capture event being processed
     * @param visualHierarchy the current visual hierarchy
     */
    private void processUserInput(
            @NonNull ContentCaptureProcessingSessionMetadata metadata,
            @NonNull ContentCaptureEvent event,
            @NonNull VisualHierarchy visualHierarchy) {
        Slog.d(
                TAG,
                "processUserInput: received event type="
                        + event.getType()
                        + ", id="
                        + event.getId());

        // We only track text change events for user input.
        if (event.getType() != ContentCaptureEvent.TYPE_VIEW_TEXT_CHANGED) {
            return;
        }

        ComponentName componentName = mSessionComponents.get(metadata.sessionId);
        Slog.d(TAG, "processUserInput: componentName=" + componentName);
        if (componentName == null) {
            return;
        }

        String packageName = componentName.getPackageName();
        AutofillId autofillId = event.getId();
        if (autofillId == null) {
            return;
        }

        // Look up the visual node / properties containing the event metadata.
        VisualPropertySet properties =
                getVisualProperties(metadata.sessionId, autofillId, visualHierarchy);
        if (properties == null) {
            return;
        }

        String viewId = properties.getResourceId();
        Slog.d(
                TAG,
                "processUserInput: evaluating viewId=" + viewId + " for package=" + packageName);

        // Check if this specific view has dynamic or static rules enabling user input tracking.
        if (!isUserInputTracked(packageName, viewId, metadata.sessionId)) {
            Slog.d(TAG, "processUserInput: viewId is NOT tracked.");
            return;
        }

        CharSequence text = event.getText();
        Slog.d(
                TAG,
                "processUserInput: viewId is tracked! text length="
                        + (text != null ? text.length() : 0));

        // Generate and dispatch the UserInputHint if the captured text is valid & non-empty.
        if (text != null && !text.toString().trim().isEmpty()) {
            sendUserInputHint(componentName, text, properties);
        }
    }

    /**
     * Retrieves the visual property set for the specified autofill id. Checks the visual hierarchy
     * first, and falls back to session seen nodes.
     *
     * @param sessionId the session identifier
     * @param autofillId the autofill id of the view
     * @param visualHierarchy the current visual hierarchy
     * @return the visual property set if found, null otherwise
     */
    @Nullable
    private VisualPropertySet getVisualProperties(
            int sessionId,
            @NonNull AutofillId autofillId,
            @NonNull VisualHierarchy visualHierarchy) {
        VisualNode node = visualHierarchy.getNode(autofillId);
        Slog.d(TAG, "getVisualProperties: visualNode found=" + (node != null));
        if (node != null) {
            return node.getVisualPropertySet();
        }

        // Fall back to target caching structure if the node is not directly accessible.
        Map<AutofillId, VisualPropertySet> sessionSeen = mSessionSeenNodes.get(sessionId);
        if (sessionSeen != null) {
            VisualPropertySet properties = sessionSeen.get(autofillId);
            Slog.d(
                    TAG,
                    "getVisualProperties: visualNode cache fallback found=" + (properties != null));
            return properties;
        }

        return null;
    }

    /**
     * Constructs and captures a {@link UserInputHint} and dispatches it.
     *
     * @param componentName component name of the active activity
     * @param text the target visual text event
     * @param properties the visual property set of the view
     */
    private void sendUserInputHint(
            @NonNull ComponentName componentName,
            @NonNull CharSequence text,
            @NonNull VisualPropertySet properties) {
        UserInputText userInputText =
                new UserInputText.Builder()
                        .setText(text.toString())
                        .setViewNodeBoundingBox(
                                new Rect(
                                        properties.getLeft(),
                                        properties.getTop(),
                                        properties.getLeft() + properties.getWidth(),
                                        properties.getTop() + properties.getHeight()))
                        .setFieldType(UserInputText.FIELD_TYPE_SEARCH_BOX)
                        .setUserInputTextSource(UserInputText.USER_INPUT_TEXT_SOURCE_TYPED)
                        .build();

        UserInputHint hint =
                new UserInputHint.Builder(userInputText)
                        .setSourceAppActivityComponentName(componentName)
                        .build();

        TargetedHint targetedHint =
                new TargetedHint(
                        hint,
                        EnumSet.of(
                                TargetedHint.Destination.ACE,
                                TargetedHint.Destination.SYSTEM_UI_INTELLIGENCE));

        Slog.d(TAG, "sendUserInputHint: successfully created and dispatched UserInputHint!");
        sendHint(targetedHint);
    }

    @Override
    public void onActivityLifecycleEvent(@NonNull ActivityEvent event) {
        // We only generate RecentViewHints when the user leaves/pauses the target activity.
        if (event.getEventType() != ActivityEvent.TYPE_ACTIVITY_PAUSED) {
            return;
        }
        ComponentName componentName = event.getComponentName();
        String packageName = componentName.getPackageName();

        // Ensure this package has been configured to track recent views.
        if (!isRecentViewTracked(packageName)) {
            Slog.d(
                    TAG,
                    "ContentCapture: RecentViewHint not generated: package not tracked for recent"
                            + " view: "
                            + packageName);
            return;
        }

        // Retrieve historically captured text snapshots for this package.
        List<CapturedDataSession> history = mPackageHistory.get(packageName);
        if (history == null || history.isEmpty()) {
            Slog.d(
                    TAG,
                    "ContentCapture: RecentViewHint not generated: no history found for package "
                            + packageName);
            return;
        }

        // Combine captured segments from all session snapshots that occurred within TTL duration.
        List<CapturedText> capturedTextList = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (CapturedDataSession sessionData : history) {
            if (now - sessionData.timestampMillis <= TTL_MILLIS) {
                capturedTextList.addAll(sessionData.capturedTexts);
            }
        }
        if (capturedTextList.isEmpty()) {
            Slog.d(
                    TAG,
                    "ContentCapture: RecentViewHint not generated: combined captured text list is"
                            + " empty for package "
                            + packageName);
            return;
        }

        // Build the composite RecentViewHint containing all non-obsolete texts retrieved.
        RecentViewHint.Builder hintBuilder = new RecentViewHint.Builder();
        for (CapturedText text : capturedTextList) {
            hintBuilder.addCapturedText(text);
        }
        hintBuilder.setSourceAppActivityComponentName(componentName);
        RecentViewHint hint = hintBuilder.build();
        TargetedHint targetedHint =
                new TargetedHint(
                        hint,
                        EnumSet.of(
                                TargetedHint.Destination.ACE,
                                TargetedHint.Destination.SYSTEM_UI_INTELLIGENCE));
        Slog.d(
                TAG,
                "ContentCapture: RecentViewHint generated successfully for component "
                        + componentName
                        + " with "
                        + capturedTextList.size()
                        + " captured texts.");
        sendHint(targetedHint);
    }

    @Nullable
    private Integer findSessionIdForComponent(ComponentName componentName) {
        for (Map.Entry<Integer, ComponentName> entry : mSessionComponents.entrySet()) {
            if (entry.getValue().getPackageName().equals(componentName.getPackageName())) {
                return entry.getKey();
            }
        }
        return null;
    }

    private List<CapturedText> dumpHierarchy(VisualHierarchy hierarchy, int sessionId) {
        List<CapturedText> result = new ArrayList<>();
        for (VisualNode root : hierarchy.getRootNodes()) {
            traverse(hierarchy, root, result, sessionId);
        }
        return result;
    }

    private void traverse(
            VisualHierarchy hierarchy, VisualNode node, List<CapturedText> result, int sessionId) {
        if (node.getAutofillId() != null && node.getVisualPropertySet() != null) {
            Map<AutofillId, VisualPropertySet> sessionSeen = mSessionSeenNodes.get(sessionId);
            if (sessionSeen == null) {
                sessionSeen = new HashMap<>();
                mSessionSeenNodes.put(sessionId, sessionSeen);
            }
            sessionSeen.put(node.getAutofillId(), node.getVisualPropertySet());
        }
        if (isNodeEligibleForCapture(node)) {
            result.add(createCapturedText(node));
        }
        for (AutofillId childId : node.getChildrenAutofillIds()) {
            VisualNode child = hierarchy.getNode(childId);
            if (child != null) {
                traverse(hierarchy, child, result, sessionId);
            }
        }
    }

    boolean isNodeEligibleForCapture(VisualNode node) {
        String text = node.getText();
        VisualPropertySet properties = node.getVisualPropertySet();
        CharSequence contentDescription =
                properties != null ? properties.getContentDescription() : null;
        return (text != null && !text.trim().isEmpty())
                || (contentDescription != null && !contentDescription.toString().trim().isEmpty());
    }

    private CapturedText createCapturedText(VisualNode node) {
        VisualPropertySet properties = node.getVisualPropertySet();
        CapturedText.Builder builder = new CapturedText.Builder();
        builder.setResourceId(
                properties != null && properties.getResourceId() != null
                        ? properties.getResourceId()
                        : "");
        builder.setViewNodeText(node.getText() != null ? node.getText() : "");
        builder.setViewNodeDescription(
                properties != null && properties.getContentDescription() != null
                        ? properties.getContentDescription().toString()
                        : "");
        builder.setViewId(node.getAutofillId() != null ? node.getAutofillId().toString() : "");
        builder.setViewNodeLastUpdated(Instant.ofEpochMilli(node.getLastUpdateTimestampMillis()));
        Rect bounds =
                properties != null
                        ? new Rect(
                                properties.getLeft(),
                                properties.getTop(),
                                properties.getLeft() + properties.getWidth(),
                                properties.getTop() + properties.getHeight())
                        : new Rect();
        builder.setViewNodeBoundingBox(bounds);
        return builder.build();
    }

    @Override
    public void onDataRemovalRequest(
            @NonNull ContentCaptureProcessingSessionMetadata metadata,
            @NonNull android.view.contentcapture.DataRemovalRequest request) {}

    @Override
    public void onActivitySnapshotRequest(
            @NonNull ContentCaptureProcessingSessionMetadata metadata,
            @NonNull android.service.contentcapture.SnapshotData snapshotData) {}

    /**
     * Checks if the user input event for the specified view belonging to a package is tracked based
     * on rules configured in the current session.
     *
     * @param packageName the package name of the app component
     * @param viewId the resource ID of the target view
     * @param sessionId the unique identifier of the content capture session
     * @return true if the view is tracked for user input; false otherwise
     */
    private boolean isUserInputTracked(
            @NonNull String packageName, @Nullable String viewId, int sessionId) {
        Slog.d(
                TAG,
                "isUserInputTracked: checking for package="
                        + packageName
                        + ", viewId="
                        + viewId
                        + ", sessionId="
                        + sessionId);
        List<ContentCaptureProcessingRuleSet> ruleSets = mSessionRuleSets.get(sessionId);
        if (ruleSets != null) {
            for (ContentCaptureProcessingRuleSet ruleSet : ruleSets) {
                if (ruleSet.getRules() != null) {
                    for (ContentCaptureProcessingRule rule : ruleSet.getRules()) {
                        if (rule instanceof MemoryUserInputRule) {
                            MemoryUserInputRule userInputRule = (MemoryUserInputRule) rule;
                            Slog.d(
                                    TAG,
                                    "isUserInputTracked: comparing against rule package="
                                            + userInputRule.getPackageName()
                                            + ", viewId="
                                            + userInputRule.getViewId());
                            if (packageName.equals(userInputRule.getPackageName())
                                    && viewId != null
                                    && viewId.equals(userInputRule.getViewId())) {
                                Slog.d(TAG, "isUserInputTracked: exact live match!");
                                return true;
                            }
                        }
                    }
                }
            }
        }
        Slog.d(TAG, "isUserInputTracked: no match found.");
        return false;
    }

    /**
     * Checks if the package is tracked for recent view history across any current active content
     * capture session rules.
     *
     * @param packageName the package name of the app component to verify
     * @return true if any active rule tracks recent views for this package; false otherwise
     */
    private boolean isRecentViewTracked(@NonNull String packageName) {
        for (List<ContentCaptureProcessingRuleSet> ruleSets : mSessionRuleSets.values()) {
            if (ruleSets != null) {
                for (ContentCaptureProcessingRuleSet ruleSet : ruleSets) {
                    if (ruleSet.getRules() != null) {
                        for (ContentCaptureProcessingRule rule : ruleSet.getRules()) {
                            if (rule instanceof MemoryRecentViewRule) {
                                MemoryRecentViewRule recentViewRule = (MemoryRecentViewRule) rule;
                                if (packageName.equals(recentViewRule.getPackageName())) {
                                    return true;
                                }
                            }
                        }
                    }
                }
            }
        }
        return false;
    }
}
