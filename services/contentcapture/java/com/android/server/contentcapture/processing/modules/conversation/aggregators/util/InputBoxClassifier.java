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

import android.graphics.RectF;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.ScreenRule.ActivityMappingStrategy;
import android.service.contentcapture.conversation.ViewRule;
import android.service.contentcapture.conversation.ViewRule.RectangleRule;
import android.service.contentcapture.conversation.ViewRule.ViewType;
import android.text.TextUtils;

import com.android.server.contentcapture.processing.VisualNode;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;

/** Utility class to identify and label input box nodes in messaging apps. */
public final class InputBoxClassifier {

    private InputBoxClassifier() {}

    /** Checks if the given node is already annotated as an input box. */
    public static boolean isInputBoxNode(
            VisualNode node, ConversationSessionState stateDataHandler) {
        if (node == null || stateDataHandler == null) {
            return false;
        }
        return stateDataHandler.getNodeAttributeStore().isViewTypeDataForNodeAvailable(node)
                && stateDataHandler.getNodeAttributeStore().getNodeViewType(node) == 23;
    }

    /** Evaluates if the given node matches input box specifications and labels it if so. */
    public static boolean checkAndLabelInputBoxNode(
            VisualNode node,
            ConversationRule ruleSet,
            RectF windowRectangle,
            ConversationSessionState stateDataHandler) {
        if (node == null || stateDataHandler == null) {
            return false;
        }

        boolean isInputBox = isInputBoxNode(node, stateDataHandler);
        if (isInputBox) {
            return true;
        }

        if (ruleSet != null && windowRectangle != null) {
            VisualHierarchyWrapper wrapper =
                    VisualHierarchyWrapper.create(stateDataHandler.getVisualHierarchy());
            for (ActivityMappingStrategy activityRule :
                    ruleSet.getScreenRule().getActivityMappingStrategies()) {
                if (activityRule.getAppliedActivityType()
                        != ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW) {
                    continue;
                }
                for (ViewRule viewRule : activityRule.getViewRules()) {
                    if (viewRule.getViewType() == ViewType.VIEW_TYPE_INPUT_BOX) {
                        for (RectangleRule rectRule : viewRule.getRectangleRules()) {
                            String resourceId = VisualNodeExtractor.resourceId(node).orElse(null);
                            String text = VisualNodeExtractor.text(node).orElse(null);
                            boolean matches =
                                    RuleMatcher.matchRuleToResourceIds(rectRule, resourceId, text)
                                            && RuleMatcher.matchRectangleRule(
                                                    rectRule,
                                                    node,
                                                    wrapper,
                                                    viewRule,
                                                    ruleSet,
                                                    windowRectangle)
                                            && RuleMatcher.matchRuleToClassNames(rectRule, node)
                                            && RuleMatcher.matchAncestorRuleToResourceIds(
                                                    rectRule, node, wrapper, ruleSet)
                                            && RuleMatcher.matchAncestorRuleToClassNames(
                                                    rectRule, node, wrapper);
                            if (matches) {
                                stateDataHandler
                                        .getNodeAttributeStore()
                                        .updateNodeViewLabelData(
                                                node, ViewType.VIEW_TYPE_INPUT_BOX, true);
                                stateDataHandler
                                        .getUIState()
                                        .setInputBoxAutofillId(node.getAutofillId());
                                stateDataHandler
                                        .getUIState()
                                        .setInputBoxText(text != null ? text : "");
                                return true;
                            }
                        }
                    }
                }
            }
        }

        // Fallback: Check if class name is EditText
        boolean isEditText = false;
        if (node.getVisualPropertySet() != null) {
            String className = node.getVisualPropertySet().getClassName();
            if (!TextUtils.isEmpty(className) && className.endsWith("EditText")) {
                isEditText = true;
            }
        }

        if (isEditText) {
            // Annotate as input box
            stateDataHandler
                    .getNodeAttributeStore()
                    .updateNodeViewLabelData(node, ViewType.VIEW_TYPE_INPUT_BOX, true);
            stateDataHandler.getUIState().setInputBoxAutofillId(node.getAutofillId());
            String inputText = VisualNodeExtractor.text(node).orElse("");
            stateDataHandler.getUIState().setInputBoxText(inputText);
            return true;
        }
        return false;
    }
}
