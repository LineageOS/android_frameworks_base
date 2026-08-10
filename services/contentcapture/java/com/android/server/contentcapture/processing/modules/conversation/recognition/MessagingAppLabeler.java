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

package com.android.server.contentcapture.processing.modules.conversation.recognition;

import android.annotation.Nullable;
import android.graphics.RectF;
import android.os.Bundle;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.ScreenRule.ActivityMappingStrategy;
import android.service.contentcapture.conversation.ViewRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.text.TextUtils;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.RuleMatcher;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.VisualHierarchyWrapper;
import com.android.server.contentcapture.processing.modules.conversation.aggregators.util.VisualNodeExtractor;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Utility class for labeling activities and views based on a set of rules for a specific messaging
 * app.
 */
public class MessagingAppLabeler {

    private final String mPackageName;
    private final Map<String, Integer> mActivityFeatures;
    private final Map<Integer, java.util.Set<ViewRule>> mViewFeatures;

    private MessagingAppLabeler(
            String packageName,
            Map<String, Integer> activityFeatures,
            Map<Integer, java.util.Set<ViewRule>> viewFeatures) {
        mPackageName = packageName;
        mActivityFeatures = activityFeatures;
        mViewFeatures = viewFeatures;
    }

    /** Creates a new MessagingAppLabeler instance for the given conversation rule. */
    public static MessagingAppLabeler create(ConversationRule rules) {
        return new MessagingAppLabeler(
                rules.getAppScope().getPackageName(),
                createActivityMappingStrategys(rules),
                createViewRules(rules));
    }

    private static Map<Integer, java.util.Set<ViewRule>> createViewRules(ConversationRule rules) {
        Map<Integer, java.util.Set<ViewRule>> viewRuleMap = new HashMap<>();
        rules.getScreenRule()
                .getActivityMappingStrategies()
                .forEach(
                        a ->
                                viewRuleMap.put(
                                        a.getAppliedActivityType(),
                                        new java.util.LinkedHashSet<>(a.getViewRules())));
        return Collections.unmodifiableMap(viewRuleMap);
    }

    private static Map<String, Integer> createActivityMappingStrategys(ConversationRule rules) {
        Map<String, Integer> activityRuleMap = new HashMap<>();
        for (ActivityMappingStrategy activityMapping :
                rules.getScreenRule().getActivityMappingStrategies()) {
            for (String activityName : activityMapping.getActivityClassNames()) {
                activityRuleMap.put(activityName, activityMapping.getAppliedActivityType());
            }
        }
        return Collections.unmodifiableMap(activityRuleMap);
    }

    /** Determines the ActivityType for a given package and activity name. */
    public int forPackageActivity(String packageName, String activityName) {
        if (!mPackageName.equals(packageName)) {
            return ScreenRule.ACTIVITY_TYPE_UNKNOWN;
        }

        return mActivityFeatures.getOrDefault(
                activityName, ScreenRule.ACTIVITY_TYPE_UNKNOWN);
    }

    /** Determines the ViewType for a given VisualNode within a package and activity. */
    public int forPackageActivityResource(
            String packageName,
            String activityName,
            VisualNode node,
            VisualHierarchyWrapper wrapper,
            RectF windowRectangle,
            ConversationRule ruleSet) {
        int activityType = forPackageActivity(packageName, activityName);
        if (activityType == ScreenRule.ACTIVITY_TYPE_UNKNOWN
                || !mViewFeatures.containsKey(activityType)) {
            return ViewType.VIEW_TYPE_UNKNOWN;
        }
        String resourceId = getResourceId(node, ruleSet);
        String parentResourceId = getParentResourceId(node, wrapper);
        // There may be a parent rule to match the resource id
        if (TextUtils.isEmpty(resourceId) && !TextUtils.isEmpty(parentResourceId)) {
            resourceId = parentResourceId;
        }
        final String viewTypeMatchId = resourceId;

        return mViewFeatures.get(activityType).stream()
                .filter(
                        viewRule ->
                                viewRule.getRectangleRules().stream()
                                        .anyMatch(
                                                rectangleRule -> {
                                                    boolean matchResId =
                                                            RuleMatcher.matchRuleToResourceIds(
                                                                    rectangleRule,
                                                                    viewTypeMatchId,
                                                                    node.getText());
                                                    boolean matchRect =
                                                            RuleMatcher.matchRectangleRule(
                                                                    rectangleRule,
                                                                    node,
                                                                    wrapper,
                                                                    viewRule,
                                                                    ruleSet,
                                                                    windowRectangle);
                                                    boolean matches = matchResId && matchRect;
                                                    boolean matchClass =
                                                            RuleMatcher.matchRuleToClassNames(
                                                                    rectangleRule, node);
                                                    boolean matchRes =
                                                            RuleMatcher
                                                                    .matchAncestorRuleToResourceIds(
                                                                            rectangleRule,
                                                                            node,
                                                                            wrapper);
                                                    boolean matchAncestors =
                                                            RuleMatcher
                                                                    .matchAncestorRuleToClassNames(
                                                                            rectangleRule,
                                                                            node,
                                                                            wrapper);
                                                    return matches
                                                            && matchClass
                                                            && matchRes
                                                            && matchAncestors;
                                                }))
                .findFirst()
                .map(ViewRule::getViewType)
                .orElse(ViewType.VIEW_TYPE_UNKNOWN);
    }

    public String getPackageName() {
        return mPackageName;
    }

    int forActivity(String activityName) {
        return mActivityFeatures.getOrDefault(
                activityName, ScreenRule.ACTIVITY_TYPE_UNKNOWN);
    }

    @Nullable
    private String getResourceId(VisualNode node, ConversationRule ruleSet) {
        String resourceId = VisualNodeExtractor.resourceId(node).orElse(null);
        if (node.getVisualPropertySet() != null
                && node.getVisualPropertySet().getExtras() != null
                && !TextUtils.isEmpty(
                        ruleSet.getNodeExtraMetadataSpec().getResourceIdExtrasKey())) {
            Bundle extras = node.getVisualPropertySet().getExtras();
            if (extras != null) {
                String extrasResourceId =
                        extras.getString(
                                ruleSet.getNodeExtraMetadataSpec().getResourceIdExtrasKey());
                if (!TextUtils.isEmpty(extrasResourceId)) {
                    resourceId = extrasResourceId;
                }
            }
        }
        return resourceId;
    }

    @Nullable
    private String getParentResourceId(VisualNode node, VisualHierarchyWrapper wrapper) {
        AutofillId parentNodeId = node.getParentAutofillId();
        if (parentNodeId != null) {
            VisualNode parentNode = wrapper.getNode(parentNodeId);
            if (parentNode != null) {
                return VisualNodeExtractor.resourceId(parentNode).orElse(null);
            }
        }
        return null;
    }
}
