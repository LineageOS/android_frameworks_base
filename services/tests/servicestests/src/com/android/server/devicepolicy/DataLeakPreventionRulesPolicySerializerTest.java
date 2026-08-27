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

import static com.google.common.truth.Truth.assertThat;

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
import android.app.admin.dataleakprevention.TransferAction;
import android.app.admin.dataleakprevention.TransferActionMatcher;
import android.util.Xml;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class DataLeakPreventionRulesPolicySerializerTest {

    private final DataLeakPreventionRulesPolicySerializer mSerializer =
            new DataLeakPreventionRulesPolicySerializer();

    @Test
    public void testSerialization_fullPolicy() throws Exception {
        DataLeakPreventionRules policy = createFullPolicy();
        DataLeakPreventionRules deserialized = serializeAndDeserialize(policy);
        assertThat(deserialized).isEqualTo(policy);
    }

    @Test
    public void testSerialization_emptyPolicy() throws Exception {
        DataLeakPreventionRules policy = new DataLeakPreventionRules(Collections.emptyList());
        DataLeakPreventionRules deserialized = serializeAndDeserialize(policy);
        assertThat(deserialized).isEqualTo(policy);
    }

    @Test
    public void testSerialization_ruleWithMissingOptionalFields() throws Exception {
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(
                                "rule_2",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .setTransferActionMatcher(
                                new TransferActionMatcher(Collections.emptyList()))
                        .build();
        DataLeakPreventionRules policy = new DataLeakPreventionRules(Arrays.asList(rule));
        DataLeakPreventionRules deserialized = serializeAndDeserialize(policy);
        assertThat(deserialized).isEqualTo(policy);
    }

    @Test
    public void testSerialization_storageDestinationMatcher_sharedStorage() throws Exception {
        DestinationMatcher destMatcher =
                new StorageDestinationMatcher(
                        new SharedStorageMatcher(
                                new int[] {DestinationMatcher.USER_AFFILIATED_STATE_OTHER}));
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(
                                "rule_shared_storage",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_BLOCKED,
                                        /* reportingEnabled= */ true))
                        .setDestinationMatcher(destMatcher)
                        .build();
        DataLeakPreventionRules policy = new DataLeakPreventionRules(Arrays.asList(rule));
        DataLeakPreventionRules deserialized = serializeAndDeserialize(policy);
        assertThat(deserialized).isEqualTo(policy);
    }

    @Test
    public void testSerialization_storageDestinationMatcher_portableStorage() throws Exception {
        DestinationMatcher destMatcher =
                new StorageDestinationMatcher(new PortableStorageMatcher());
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(
                                "rule_portable_storage",
                                new EnforcementAction(
                                        EnforcementAction.VERDICT_ALLOWED,
                                        /* reportingEnabled= */ false))
                        .setDestinationMatcher(destMatcher)
                        .build();
        DataLeakPreventionRules policy = new DataLeakPreventionRules(Arrays.asList(rule));
        DataLeakPreventionRules deserialized = serializeAndDeserialize(policy);
        assertThat(deserialized).isEqualTo(policy);
    }

    @Test
    public void testMakePolicyValue() {
        DataLeakPreventionRules policy = createFullPolicy();
        PolicyValue<DataLeakPreventionRules> result = mSerializer.makePolicyValue(policy);
        assertThat(result.getValue()).isEqualTo(policy);
    }

    @Test
    public void testMakePolicyValue_emptyPolicy() {
        DataLeakPreventionRules policy = new DataLeakPreventionRules(Collections.emptyList());
        PolicyValue<DataLeakPreventionRules> result = mSerializer.makePolicyValue(policy);
        assertThat(result.getValue()).isEqualTo(policy);
    }

    private DataLeakPreventionRules createFullPolicy() {
        SourceMatcher sourceMatcher =
                new AppSourceMatcher(new AppMatcher(Arrays.asList("com.source")));
        DestinationMatcher destMatcher =
                new AppDestinationMatcher(
                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                        new AppMatcher(Arrays.asList("com.dest")));
        TransferActionMatcher transferMatcher =
                new TransferActionMatcher(
                        Arrays.asList(
                                new TransferAction(TransferAction.ACTION_TYPE_DATA_TRANSFER)));
        EnforcementAction enforcement =
                new EnforcementAction(
                        EnforcementAction.VERDICT_BLOCKED,
                        /* reportingEnabled= */ true,
                        "brief_msg",
                        "detailed_msg");
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder("rule_1", enforcement)
                        .setSourceMatcher(sourceMatcher)
                        .setDestinationMatcher(destMatcher)
                        .setTransferActionMatcher(transferMatcher)
                        .build();
        return new DataLeakPreventionRules(Arrays.asList(rule));
    }

    private DataLeakPreventionRules serializeAndDeserialize(DataLeakPreventionRules policy)
            throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.newFastSerializer();
        serializer.setOutput(out, StandardCharsets.UTF_8.name());
        serializer.startDocument(null, true);
        serializer.startTag(null, "policy");
        mSerializer.saveToXml(serializer, policy);
        serializer.endTag(null, "policy");
        serializer.endDocument();
        serializer.flush();

        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        TypedXmlPullParser parser = Xml.newFastPullParser();
        parser.setInput(in, StandardCharsets.UTF_8.name());

        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT) {
            if (type == XmlPullParser.START_TAG && "policy".equals(parser.getName())) {
                break;
            }
        }

        DataLeakPreventionRulesPolicyValue value = mSerializer.readFromXml(parser);
        return value.getValue();
    }
}
