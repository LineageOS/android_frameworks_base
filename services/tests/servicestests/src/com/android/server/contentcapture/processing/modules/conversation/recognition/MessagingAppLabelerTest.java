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

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.mock;

import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.AppScope;
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.ScreenRule.ActivityMappingStrategy;
import android.service.contentcapture.conversation.ViewRule;

import com.android.server.contentcapture.processing.VisualNode;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

/**
 * Unit tests for {@link MessagingAppLabeler}.
 */
@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class MessagingAppLabelerTest {

    private static final String PACKAGE_NAME = "com.example.chat";
    private static final String CONVERSATION_ACTIVITY = "com.example.chat.ConversationActivity";
    private static final String LIST_ACTIVITY = "com.example.chat.ListActivity";

    private ConversationRule mRule;

    @Before
    public void setUp() {
        ActivityMappingStrategy conversationMapping =
                new ActivityMappingStrategy(
                        List.of(CONVERSATION_ACTIVITY),
                        List.of(),
                        ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW);

        ActivityMappingStrategy listMapping =
                new ActivityMappingStrategy(
                        List.of(LIST_ACTIVITY),
                        List.of(),
                        ScreenRule.ACTIVITY_TYPE_CONVERSATION_LIST);

        ScreenRule screenRule = new ScreenRule(List.of(conversationMapping, listMapping));
        AppScope appScope = new AppScope(PACKAGE_NAME);

        mRule = new ConversationRule.Builder()
                .setAppScope(appScope)
                .setScreenRule(screenRule)
                .build();
    }

    @Test
    public void create_validRule_createsLabeler() {
        MessagingAppLabeler labeler = MessagingAppLabeler.create(mRule);
        assertThat(labeler).isNotNull();
    }

    @Test
    public void forPackageActivity_matchingPackageAndActivity_returnsMappedType() {
        MessagingAppLabeler labeler = MessagingAppLabeler.create(mRule);

        int conversationType = labeler.forPackageActivity(PACKAGE_NAME, CONVERSATION_ACTIVITY);
        assertThat(conversationType).isEqualTo(ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW);

        int listType = labeler.forPackageActivity(PACKAGE_NAME, LIST_ACTIVITY);
        assertThat(listType).isEqualTo(ScreenRule.ACTIVITY_TYPE_CONVERSATION_LIST);
    }

    @Test
    public void forPackageActivity_packageMismatch_returnsUnknown() {
        MessagingAppLabeler labeler = MessagingAppLabeler.create(mRule);

        int type = labeler.forPackageActivity("com.other.app", CONVERSATION_ACTIVITY);
        assertThat(type).isEqualTo(ScreenRule.ACTIVITY_TYPE_UNKNOWN);
    }

    @Test
    public void forPackageActivity_unmappedActivity_returnsUnknown() {
        MessagingAppLabeler labeler = MessagingAppLabeler.create(mRule);

        int type = labeler.forPackageActivity(PACKAGE_NAME, "com.example.chat.UnknownActivity");
        assertThat(type).isEqualTo(ScreenRule.ACTIVITY_TYPE_UNKNOWN);
    }

    @Test
    public void getPackageName_returnsConfiguredPackageName() {
        MessagingAppLabeler labeler = MessagingAppLabeler.create(mRule);
        assertThat(labeler.getPackageName()).isEqualTo(PACKAGE_NAME);
    }

    @Test
    public void forActivity_returnsMappedType() {
        MessagingAppLabeler labeler = MessagingAppLabeler.create(mRule);
        assertThat(labeler.forActivity(CONVERSATION_ACTIVITY))
                .isEqualTo(ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW);
        assertThat(labeler.forActivity("Unknown")).isEqualTo(ScreenRule.ACTIVITY_TYPE_UNKNOWN);
    }

    @Test
    public void forPackageActivityResource_unmappedActivity_returnsUnknownViewType() {
        MessagingAppLabeler labeler = MessagingAppLabeler.create(mRule);
        VisualNode mockNode = mock(VisualNode.class);
        int viewType = labeler.forPackageActivityResource(
                PACKAGE_NAME, "UnknownActivity", mockNode, null, null, mRule);
        assertThat(viewType).isEqualTo(ViewRule.ViewType.VIEW_TYPE_UNKNOWN);
    }
}
