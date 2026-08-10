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
import android.os.Bundle;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ViewRule;
import android.service.contentcapture.conversation.ViewRule.ClassNameRule;
import android.service.contentcapture.conversation.ViewRule.RectangleRule;
import android.service.contentcapture.conversation.ViewRule.ResourceIdRule;
import android.text.TextUtils;

import com.android.server.contentcapture.processing.VisualNode;

import java.util.List;

/** Utility class to match layout nodes against conversational processing rules. */
public final class RuleMatcher {

    private RuleMatcher() {}

    /** Matches a node's resource ID or text against the resource ID rules in the RectangleRule. */
    public static boolean matchRuleToResourceIds(
            RectangleRule rule, @Nullable String resourceId, @Nullable CharSequence nodeText) {
        if (rule == null) {
            return false;
        }
        List<String> resourceIds = rule.getResourceIds();
        switch (rule.getResourceIdMatchRule()) {
            case RectangleRule.RESOURCE_ID_MATCH_RULE_ANY:
                return true;
            case RectangleRule.RESOURCE_ID_MATCH_RULE_UNKNOWN:
            case RectangleRule.RESOURCE_ID_MATCH_RULE_CONTAINS:
            default:
                if (resourceIds.isEmpty() && rule.getParentRule() != null) {
                    return matchParentRuleToResourceIds(rule, resourceId, nodeText);
                }
                if (!TextUtils.isEmpty(resourceId)) {
                    for (String ruleRid : resourceIds) {
                        if (resourceId.contains(ruleRid)) {
                            return true;
                        }
                    }
                    return false;
                } else {
                    return resourceIds.isEmpty();
                }
            case RectangleRule.RESOURCE_ID_MATCH_RULE_EQUALS:
                if (!TextUtils.isEmpty(resourceId)) {
                    return resourceIds.contains(resourceId);
                }
                return false;
        }
    }

    private static boolean matchParentRuleToResourceIds(
            RectangleRule rule, @Nullable String resourceId, @Nullable CharSequence text) {
        ResourceIdRule parentRule = rule.getParentRule();
        if (parentRule == null) {
            return false;
        }
        List<String> parentResourceIds = parentRule.getParentResourceIds();
        List<String> skipPrefixes = parentRule.getSkipPrefixes();
        if (!TextUtils.isEmpty(resourceId) && !TextUtils.isEmpty(text)) {
            boolean matchedParent = false;
            for (String targetId : parentResourceIds) {
                if (resourceId.contains(targetId)) {
                    matchedParent = true;
                    break;
                }
            }
            if (!matchedParent) {
                return false;
            }
            String textStr = text.toString();
            for (String prefix : skipPrefixes) {
                if (textStr.startsWith(prefix)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    /** Matches a node's class name against the RectangleRule. */
    public static boolean matchRuleToClassNames(RectangleRule rule, VisualNode node) {
        if (rule == null || node == null || node.getVisualPropertySet() == null) {
            return false;
        }
        List<String> classNames = rule.getClassNames();
        if (classNames.isEmpty()) {
            return true;
        }
        String nodeClass = node.getVisualPropertySet().getClassName();
        if (TextUtils.isEmpty(nodeClass)) {
            return false;
        }
        for (String name : classNames) {
            if (nodeClass.equals(name) || nodeClass.endsWith(name)) {
                return true;
            }
        }
        return false;
    }

    /** Matches a node against the bounding box rectangle defined in the RectangleRule. */
    public static boolean matchRectangleRule(
            RectangleRule rule,
            VisualNode node,
            VisualHierarchyWrapper wrapper,
            ViewRule viewRule,
            ConversationRule ruleSet,
            RectF windowRectangle) {
        if (rule == null || node == null || wrapper == null) {
            android.util.Log.d(
                    "ccapiMessagingAppLab",
                    "[matchRectangleRule] FAILED due to null args: rule="
                            + rule
                            + ", node="
                            + node
                            + ", wrapper="
                            + wrapper);
            return false;
        }
        RectF ruleRect = rule.getBoundingRect();
        if (ruleRect == null) {
            return true;
        }
        RectF boundingBox =
                GeometryUtils.generateRectangle(node, wrapper, viewRule.getOverrideRule());
        if (boundingBox == null) {
            android.util.Log.d(
                    "ccapiMessagingAppLab",
                    "[matchRectangleRule] NodeId="
                            + node.getAutofillId()
                            + " FAILED: bounding box is null");
            return false;
        }
        RectF normalizedBox = GeometryUtils.normalizeBoundingBox(boundingBox, windowRectangle);
        float exactCenterX = normalizedBox.centerX();
        float exactCenterY = normalizedBox.centerY();

        boolean isRtl =
                android.text.TextUtils.getLayoutDirectionFromLocale(java.util.Locale.getDefault())
                                == android.view.View.LAYOUT_DIRECTION_RTL
                        && ruleSet.getTurnClusteringRule().isApplyRtlAdjustments();
        if (isRtl) {
            exactCenterX = 1.0f - exactCenterX;
        }

        float left = ruleRect.left;
        float top = ruleRect.top;
        float right = ruleRect.right == 0.0f ? 1.0f : ruleRect.right;
        float bottom = ruleRect.bottom == 0.0f ? 1.0f : ruleRect.bottom;

        boolean matched =
                exactCenterX >= left
                        && exactCenterX <= right
                        && exactCenterY >= top
                        && exactCenterY <= bottom;

        android.util.Log.d(
                "ccapiMessagingAppLab",
                "[matchRectangleRule] NodeId="
                        + node.getAutofillId()
                        + ", ViewType="
                        + viewRule.getViewType()
                        + ", isRtl="
                        + isRtl
                        + ", NodeCenter=("
                        + exactCenterX
                        + ", "
                        + exactCenterY
                        + ")"
                        + ", RuleRect=[L="
                        + left
                        + ", T="
                        + top
                        + ", R="
                        + right
                        + ", B="
                        + bottom
                        + "]"
                        + " -> MATCHED="
                        + matched);

        return matched;
    }

    /** Evaluates if the node's ancestors match the ancestor resource ID rule. */
    public static boolean matchAncestorRuleToResourceIds(
            RectangleRule rule, VisualNode node, VisualHierarchyWrapper wrapper) {
        return matchAncestorRuleToResourceIds(rule, node, wrapper, null);
    }

    /** Evaluates if the node's ancestors match the ancestor resource ID rule. */
    public static boolean matchAncestorRuleToResourceIds(
            RectangleRule rule,
            VisualNode node,
            VisualHierarchyWrapper wrapper,
            @Nullable ConversationRule ruleSet) {
        if (rule == null || node == null || wrapper == null) {
            return false;
        }
        ResourceIdRule ancestorRule = rule.getAncestorResourceIdRule();
        if (ancestorRule == null) {
            return true;
        }
        List<String> parentResourceIds = ancestorRule.getParentResourceIds();
        if (parentResourceIds.isEmpty()) {
            return true;
        }
        int lookupDepth = ancestorRule.getLookupDepth();
        VisualNode currentNode = node;
        for (int depth = 1; depth <= lookupDepth; depth++) {
            android.view.autofill.AutofillId parentId = currentNode.getParentAutofillId();
            if (parentId == null) {
                break;
            }
            currentNode = wrapper.getNode(parentId);
            if (currentNode == null) {
                break;
            }
            String resourceId = null;
            if (ruleSet != null
                    && ruleSet.getNodeExtraMetadataSpec().getResourceIdExtrasKey() != null) {
                Bundle extras =
                        currentNode.getVisualPropertySet() != null
                                ? currentNode.getVisualPropertySet().getExtras()
                                : null;
                if (extras != null) {
                    resourceId =
                            extras.getString(
                                    ruleSet.getNodeExtraMetadataSpec().getResourceIdExtrasKey());
                }
            }
            if (TextUtils.isEmpty(resourceId)) {
                resourceId = VisualNodeExtractor.resourceId(currentNode).orElse(null);
            }
            if (resourceId != null) {
                for (String targetId : parentResourceIds) {
                    if (resourceId.contains(targetId)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Evaluates if the node's ancestors match the ancestor class name rule. */
    public static boolean matchAncestorRuleToClassNames(
            RectangleRule rule, VisualNode node, VisualHierarchyWrapper wrapper) {
        if (rule == null || node == null || wrapper == null) {
            return false;
        }
        ClassNameRule classRule = rule.getAncestorClassNameRule();
        if (classRule == null) {
            return true;
        }
        List<String> parentClassNames = classRule.getParentClassNames();
        if (parentClassNames.isEmpty()) {
            return true;
        }
        int lookupDepth = classRule.getLookupDepth();
        VisualNode ancestorNode = getAncestorNode(node, wrapper, lookupDepth);
        if (ancestorNode == null) {
            return false;
        }
        if (ancestorNode.getVisualPropertySet() != null) {
            String className = ancestorNode.getVisualPropertySet().getClassName();
            if (className != null) {
                for (String name : parentClassNames) {
                    if (className.equals(name) || className.endsWith(name)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static @Nullable VisualNode getAncestorNode(
            VisualNode node, VisualHierarchyWrapper wrapper, int lookupDepth) {
        if (lookupDepth < 0) {
            return null;
        }
        VisualNode currentNode = node;
        for (int i = 0; i < lookupDepth; i++) {
            android.view.autofill.AutofillId parentId = currentNode.getParentAutofillId();
            if (parentId == null) {
                return null;
            }
            currentNode = wrapper.getNode(parentId);
            if (currentNode == null) {
                return null;
            }
        }
        return currentNode;
    }
}
