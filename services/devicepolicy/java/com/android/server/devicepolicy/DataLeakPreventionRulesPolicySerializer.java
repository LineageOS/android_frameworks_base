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

package com.android.server.devicepolicy;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.admin.PolicyValue;
import android.app.admin.dataleakprevention.AppDestinationMatcher;
import android.app.admin.dataleakprevention.AppMatcher;
import android.app.admin.dataleakprevention.AppSourceMatcher;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.app.admin.dataleakprevention.DataLeakPreventionRules;
import android.app.admin.dataleakprevention.DataLeakPreventionRulesPolicyValue;
import android.app.admin.dataleakprevention.DestinationMatcher;
import android.app.admin.dataleakprevention.EnforcementAction;
import android.app.admin.dataleakprevention.PortableStorageMatcher;
import android.app.admin.dataleakprevention.SharedStorageMatcher;
import android.app.admin.dataleakprevention.SourceMatcher;
import android.app.admin.dataleakprevention.StorageDestinationMatcher;
import android.app.admin.dataleakprevention.StorageMatcher;
import android.app.admin.dataleakprevention.TransferAction;
import android.app.admin.dataleakprevention.TransferActionMatcher;
import android.util.Log;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class DataLeakPreventionRulesPolicySerializer
        implements PolicySerializer<DataLeakPreventionRules> {

    private static final String TAG = "DataLeakPreventionRulesPolicySerializer";

    private static final String TAG_RULE = "rule";
    private static final String ATTR_RULE_ID = "rule-id";
    private static final String TAG_SOURCE_MATCHER = "source-matcher";
    private static final String TAG_APP_SOURCE_MATCHER = "app-source-matcher";
    private static final String TAG_DESTINATION_MATCHER = "destination-matcher";
    private static final String TAG_APP_DESTINATION_MATCHER = "app-destination-matcher";
    private static final String TAG_STORAGE_DESTINATION_MATCHER = "storage-destination-matcher";
    private static final String TAG_APP_MATCHER = "app-matcher";
    private static final String TAG_SHARED_STORAGE_MATCHER = "shared-storage-matcher";
    private static final String TAG_PORTABLE_STORAGE_MATCHER = "portable-storage-matcher";
    private static final String TAG_PACKAGE = "package";
    private static final String ATTR_PACKAGE_NAME = "name";
    private static final String TAG_USER_AFFILIATED_STATES = "user-affiliated-states";
    private static final String TAG_USER_AFFILIATED_STATE = "user-affiliated-state";
    private static final String ATTR_STATE = "state";
    private static final String TAG_TRANSFER_ACTION_MATCHER = "transfer-action-matcher";
    private static final String TAG_ACTION = "action";
    private static final String ATTR_ACTION_TYPE = "type";
    private static final String TAG_ENFORCEMENT_ACTION = "enforcement-action";
    private static final String TAG_VERDICT = "verdict";
    private static final String ATTR_VERDICT_VALUE = "value";
    private static final String TAG_REPORTING = "reporting";
    private static final String ATTR_REPORTING_ENABLED = "enabled";
    private static final String TAG_HELP_MESSAGE_BRIEF = "help-message-brief";
    private static final String ATTR_HELP_MESSAGE_BRIEF_VALUE = "value";
    private static final String TAG_HELP_MESSAGE_DETAILED = "help-message-detailed";
    private static final String ATTR_HELP_MESSAGE_DETAILED_VALUE = "value";

    @Override
    public void saveToXml(TypedXmlSerializer serializer, @NonNull DataLeakPreventionRules policy)
            throws IOException {
        Objects.requireNonNull(policy);
        for (DataLeakPreventionRule rule : policy.getRules()) {
            serializer.startTag(null, TAG_RULE);
            serializer.attribute(null, ATTR_RULE_ID, rule.getRuleId());

            if (rule.getSourceMatcher() != null) {
                serializer.startTag(null, TAG_SOURCE_MATCHER);
                if (rule.getSourceMatcher() instanceof AppSourceMatcher appSourceMatcher) {
                    serializer.startTag(null, TAG_APP_SOURCE_MATCHER);
                    saveAppMatcher(serializer, appSourceMatcher.getAppMatcher());
                    serializer.endTag(null, TAG_APP_SOURCE_MATCHER);
                }
                serializer.endTag(null, TAG_SOURCE_MATCHER);
            }

            if (rule.getDestinationMatcher() != null) {
                serializer.startTag(null, TAG_DESTINATION_MATCHER);
                if (rule.getDestinationMatcher()
                        instanceof AppDestinationMatcher appDestinationMatcher) {
                    serializer.startTag(null, TAG_APP_DESTINATION_MATCHER);
                    saveUserAffiliatedStates(
                            serializer, appDestinationMatcher.getUserAffiliatedStates());
                    saveAppMatcher(serializer, appDestinationMatcher.getAppMatcher());
                    serializer.endTag(null, TAG_APP_DESTINATION_MATCHER);
                } else if (rule.getDestinationMatcher()
                        instanceof StorageDestinationMatcher storageDestinationMatcher) {
                    serializer.startTag(null, TAG_STORAGE_DESTINATION_MATCHER);
                    StorageMatcher storageMatcher = storageDestinationMatcher.getStorageMatcher();
                    if (storageMatcher instanceof SharedStorageMatcher sharedStorageMatcher) {
                        serializer.startTag(null, TAG_SHARED_STORAGE_MATCHER);
                        saveUserAffiliatedStates(
                                serializer, sharedStorageMatcher.getUserAffiliatedStates());
                        serializer.endTag(null, TAG_SHARED_STORAGE_MATCHER);
                    } else if (storageMatcher instanceof PortableStorageMatcher) {
                        serializer.startTag(null, TAG_PORTABLE_STORAGE_MATCHER);
                        serializer.endTag(null, TAG_PORTABLE_STORAGE_MATCHER);
                    }
                    serializer.endTag(null, TAG_STORAGE_DESTINATION_MATCHER);
                }
                serializer.endTag(null, TAG_DESTINATION_MATCHER);
            }

            if (rule.getTransferActionMatcher() != null) {
                serializer.startTag(null, TAG_TRANSFER_ACTION_MATCHER);
                for (TransferAction action : rule.getTransferActionMatcher().getTransferActions()) {
                    serializer.startTag(null, TAG_ACTION);
                    serializer.attributeInt(null, ATTR_ACTION_TYPE, action.getActionType());
                    serializer.endTag(null, TAG_ACTION);
                }
                serializer.endTag(null, TAG_TRANSFER_ACTION_MATCHER);
            }

            saveEnforcementAction(serializer, rule.getEnforcementAction());

            serializer.endTag(null, TAG_RULE);
        }
    }

    private void saveUserAffiliatedStates(TypedXmlSerializer serializer, int[] userAffiliatedStates)
            throws IOException {
        if (userAffiliatedStates == null) {
            return;
        }
        serializer.startTag(null, TAG_USER_AFFILIATED_STATES);
        for (int userAffiliatedState : userAffiliatedStates) {
            serializer.startTag(null, TAG_USER_AFFILIATED_STATE);
            serializer.attributeInt(null, ATTR_STATE, userAffiliatedState);
            serializer.endTag(null, TAG_USER_AFFILIATED_STATE);
        }
        serializer.endTag(null, TAG_USER_AFFILIATED_STATES);
    }

    private void saveAppMatcher(TypedXmlSerializer serializer, AppMatcher appMatcher)
            throws IOException {
        if (appMatcher == null) {
            return;
        }
        serializer.startTag(null, TAG_APP_MATCHER);
        for (String pkg : appMatcher.getPackageNames()) {
            serializer.startTag(null, TAG_PACKAGE);
            serializer.attribute(null, ATTR_PACKAGE_NAME, pkg);
            serializer.endTag(null, TAG_PACKAGE);
        }
        serializer.endTag(null, TAG_APP_MATCHER);
    }

    private void saveEnforcementAction(
            TypedXmlSerializer serializer, EnforcementAction enforcementAction) throws IOException {
        if (enforcementAction == null) {
            return;
        }
        serializer.startTag(null, TAG_ENFORCEMENT_ACTION);

        serializer.startTag(null, TAG_VERDICT);
        serializer.attributeInt(null, ATTR_VERDICT_VALUE, enforcementAction.getVerdict());
        serializer.endTag(null, TAG_VERDICT);

        serializer.startTag(null, TAG_REPORTING);
        serializer.attributeBoolean(
                null, ATTR_REPORTING_ENABLED, enforcementAction.isReportingEnabled());
        serializer.endTag(null, TAG_REPORTING);

        if (enforcementAction.getBriefHelpMessage() != null) {
            serializer.startTag(null, TAG_HELP_MESSAGE_BRIEF);
            serializer.attribute(
                    null, ATTR_HELP_MESSAGE_BRIEF_VALUE, enforcementAction.getBriefHelpMessage());
            serializer.endTag(null, TAG_HELP_MESSAGE_BRIEF);
        }

        if (enforcementAction.getDetailedHelpMessage() != null) {
            serializer.startTag(null, TAG_HELP_MESSAGE_DETAILED);
            serializer.attribute(
                    null,
                    ATTR_HELP_MESSAGE_DETAILED_VALUE,
                    enforcementAction.getDetailedHelpMessage());
            serializer.endTag(null, TAG_HELP_MESSAGE_DETAILED);
        }

        serializer.endTag(null, TAG_ENFORCEMENT_ACTION);
    }

    @Override
    @Nullable
    public DataLeakPreventionRulesPolicyValue readFromXml(TypedXmlPullParser parser) {
        List<DataLeakPreventionRule> rules = new ArrayList<>();
        try {
            int outerDepth = parser.getDepth();
            int type;
            while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                    && (type != XmlPullParser.END_TAG || parser.getDepth() > outerDepth)) {
                if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                    continue;
                }
                String tagName = parser.getName();
                if (TAG_RULE.equals(tagName)) {
                    DataLeakPreventionRule rule = readRule(parser);
                    if (rule != null) {
                        rules.add(rule);
                    }
                }
            }
            return new DataLeakPreventionRulesPolicyValue(new DataLeakPreventionRules(rules));
        } catch (XmlPullParserException | IOException | IllegalArgumentException e) {
            Log.e(TAG, "Error parsing DataLeakPreventionRules policy value", e);
            return null;
        }
    }

    private DataLeakPreventionRule readRule(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        String ruleId = parser.getAttributeValue(null, ATTR_RULE_ID);
        SourceMatcher sourceMatcher = null;
        DestinationMatcher destinationMatcher = null;
        TransferActionMatcher transferActionMatcher = null;
        EnforcementAction enforcement = null;

        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_SOURCE_MATCHER.equals(tagName)) {
                sourceMatcher = readSourceMatcher(parser);
            } else if (TAG_DESTINATION_MATCHER.equals(tagName)) {
                destinationMatcher = readDestinationMatcher(parser);
            } else if (TAG_TRANSFER_ACTION_MATCHER.equals(tagName)) {
                transferActionMatcher = readTransferActionMatcher(parser);
            } else if (TAG_ENFORCEMENT_ACTION.equals(tagName)) {
                enforcement = readEnforcement(parser);
            }
        }
        if (ruleId == null || enforcement == null) {
            return null;
        }
        return new DataLeakPreventionRule.Builder(ruleId, enforcement)
                .setSourceMatcher(sourceMatcher)
                .setDestinationMatcher(destinationMatcher)
                .setTransferActionMatcher(transferActionMatcher)
                .build();
    }

    private SourceMatcher readSourceMatcher(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_APP_SOURCE_MATCHER.equals(tagName)) {
                return readAppSourceMatcher(parser);
            }
        }
        return null;
    }

    private AppSourceMatcher readAppSourceMatcher(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        AppMatcher appMatcher = null;
        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_APP_MATCHER.equals(tagName)) {
                appMatcher = readAppMatcher(parser);
            }
        }
        if (appMatcher == null) {
            return null;
        }
        return new AppSourceMatcher(appMatcher);
    }

    private DestinationMatcher readDestinationMatcher(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_APP_DESTINATION_MATCHER.equals(tagName)) {
                return readAppDestinationMatcher(parser);
            } else if (TAG_STORAGE_DESTINATION_MATCHER.equals(tagName)) {
                return readStorageDestinationMatcher(parser);
            }
        }
        return null;
    }

    private AppDestinationMatcher readAppDestinationMatcher(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        int[] userAffiliatedStates = null;
        AppMatcher appMatcher = null;
        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_USER_AFFILIATED_STATES.equals(tagName)) {
                userAffiliatedStates = readUserAffiliatedStates(parser);
            } else if (TAG_APP_MATCHER.equals(tagName)) {
                appMatcher = readAppMatcher(parser);
            }
        }
        if (appMatcher == null) {
            return null;
        }
        if (userAffiliatedStates == null) {
            userAffiliatedStates = new int[0];
        }
        return new AppDestinationMatcher(userAffiliatedStates, appMatcher);
    }

    private StorageDestinationMatcher readStorageDestinationMatcher(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        StorageMatcher storageMatcher = null;
        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_SHARED_STORAGE_MATCHER.equals(tagName)) {
                storageMatcher = readSharedStorageMatcher(parser);
            } else if (TAG_PORTABLE_STORAGE_MATCHER.equals(tagName)) {
                storageMatcher = readPortableStorageMatcher(parser);
            }
        }
        if (storageMatcher == null) {
            return null;
        }
        return new StorageDestinationMatcher(storageMatcher);
    }

    private PortableStorageMatcher readPortableStorageMatcher(TypedXmlPullParser parser) {
        return new PortableStorageMatcher();
    }

    private SharedStorageMatcher readSharedStorageMatcher(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        int[] userAffiliatedStates = null;
        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_USER_AFFILIATED_STATES.equals(tagName)) {
                userAffiliatedStates = readUserAffiliatedStates(parser);
            }
        }
        if (userAffiliatedStates == null) {
            userAffiliatedStates = new int[0];
        }
        return new SharedStorageMatcher(userAffiliatedStates);
    }

    private int[] readUserAffiliatedStates(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        List<Integer> userAffiliatedStates = new ArrayList<>();
        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_USER_AFFILIATED_STATE.equals(tagName)) {
                userAffiliatedStates.add(parser.getAttributeInt(null, ATTR_STATE));
            }
        }
        int[] result = new int[userAffiliatedStates.size()];
        for (int i = 0; i < userAffiliatedStates.size(); i++) {
            result[i] = userAffiliatedStates.get(i);
        }
        return result;
    }

    private AppMatcher readAppMatcher(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        List<String> packages = new ArrayList<>();
        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_PACKAGE.equals(tagName)) {
                packages.add(parser.getAttributeValue(null, ATTR_PACKAGE_NAME));
            }
        }
        return new AppMatcher(packages);
    }

    private TransferActionMatcher readTransferActionMatcher(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        List<TransferAction> actions = new ArrayList<>();
        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_ACTION.equals(tagName)) {
                actions.add(new TransferAction(parser.getAttributeInt(null, ATTR_ACTION_TYPE)));
            }
        }
        return new TransferActionMatcher(actions);
    }

    private EnforcementAction readEnforcement(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        int verdict = EnforcementAction.VERDICT_ALLOWED;
        boolean reportingEnabled = false;
        String displayableHelpMessageBrief = null;
        String displayableHelpMessageDetailed = null;

        int depth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > depth)) {
            if (type == XmlPullParser.END_TAG || type == XmlPullParser.TEXT) {
                continue;
            }
            String tagName = parser.getName();
            if (TAG_VERDICT.equals(tagName)) {
                verdict = parser.getAttributeInt(null, ATTR_VERDICT_VALUE);
            } else if (TAG_REPORTING.equals(tagName)) {
                reportingEnabled = parser.getAttributeBoolean(null, ATTR_REPORTING_ENABLED);
            } else if (TAG_HELP_MESSAGE_BRIEF.equals(tagName)) {
                displayableHelpMessageBrief =
                        parser.getAttributeValue(null, ATTR_HELP_MESSAGE_BRIEF_VALUE);
            } else if (TAG_HELP_MESSAGE_DETAILED.equals(tagName)) {
                displayableHelpMessageDetailed =
                        parser.getAttributeValue(null, ATTR_HELP_MESSAGE_DETAILED_VALUE);
            }
        }
        return new EnforcementAction(
                verdict,
                reportingEnabled,
                displayableHelpMessageBrief,
                displayableHelpMessageDetailed);
    }

    @Override
    public PolicyValue<DataLeakPreventionRules> makePolicyValue(DataLeakPreventionRules value) {
        return new DataLeakPreventionRulesPolicyValue(value);
    }
}
