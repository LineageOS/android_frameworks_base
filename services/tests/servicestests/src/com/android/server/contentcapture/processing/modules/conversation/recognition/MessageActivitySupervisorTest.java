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

import android.content.Context;
import android.content.LocusId;
import android.os.Handler;
import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.AppScope;
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.ScreenRule.ActivityMappingStrategy;
import android.view.contentcapture.ContentCaptureContext;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationEventsTrigger;
import com.android.server.contentcapture.processing.modules.conversation.rules.reader.ConversationRulesWrapper;
import com.android.server.contentcapture.processing.modules.conversation.state.ConversationSessionState;
import com.android.server.contentcapture.processing.modules.conversation.state.UpdateEvent;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class MessageActivitySupervisorTest {

    private static final String PACKAGE_NAME = "com.example.chat";
    private static final String ACTIVITY_NAME = "com.example.chat.ConversationActivity";

    private Handler mMockHandler;
    private ConversationEventsTrigger.HintSender mMockHintSender;
    private Context mMockContext;
    private ContentCaptureProcessingSessionMetadata mMetadata;
    private ConversationSessionState mSessionState;
    private UpdateEvent mUpdateEvent;

    @Before
    public void setUp() {
        mMockHandler = mock(Handler.class);
        mMockHintSender = mock(ConversationEventsTrigger.HintSender.class);
        mMockContext = mock(Context.class);

        ContentCaptureContext captureContext = new ContentCaptureContext.Builder(
                new LocusId("session_100")).build();
        mMetadata = new ContentCaptureProcessingSessionMetadata(100, captureContext);
        mSessionState = ConversationSessionState.create(mMetadata, null, mMockContext);
        mUpdateEvent = new UpdateEvent(mMetadata, null);
    }

    @Test
    public void create_validArguments_returnsSupervisor() {
        ConversationRulesWrapper rulesReader = new ConversationRulesWrapper(List.of(), null);
        MessageActivitySupervisor supervisor = MessageActivitySupervisor.create(
                rulesReader, mMockHandler, mMockHintSender, 0, "session_100");
        assertThat(supervisor).isNotNull();
    }

    @Test
    public void processEvent_nullPackageName_doesNotThrow() {
        ContentCaptureProcessingSessionMetadata metadata =
                new ContentCaptureProcessingSessionMetadata(100, null);
        ConversationSessionState nullSessionState =
                ConversationSessionState.create(metadata, null, mMockContext);

        ConversationRulesWrapper rulesReader = new ConversationRulesWrapper(List.of(), null);
        MessageActivitySupervisor supervisor = MessageActivitySupervisor.create(
                rulesReader, mMockHandler, mMockHintSender, 0, "session_100");

        supervisor.processEvent(nullSessionState, mUpdateEvent);
    }

    @Test
    public void processEvent_noMatchingRules_doesNotThrow() {
        ConversationRulesWrapper rulesReader = new ConversationRulesWrapper(List.of(), null);
        MessageActivitySupervisor supervisor = MessageActivitySupervisor.create(
                rulesReader, mMockHandler, mMockHintSender, 0, "session_100");

        supervisor.processEvent(mSessionState, mUpdateEvent);
    }

    @Test
    public void processEvent_validMatchingRule_executesWithoutError() {
        ActivityMappingStrategy conversationMapping =
                new ActivityMappingStrategy(
                        List.of(ACTIVITY_NAME),
                        List.of(),
                        ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW);
        ScreenRule screenRule = new ScreenRule(List.of(conversationMapping));
        AppScope appScope = new AppScope(PACKAGE_NAME);
        ConversationRule rule = new ConversationRule.Builder()
                .setAppScope(appScope)
                .setScreenRule(screenRule)
                .build();

        ConversationRulesWrapper rulesReader = new ConversationRulesWrapper(List.of(rule), null);
        MessageActivitySupervisor supervisor = MessageActivitySupervisor.create(
                rulesReader, mMockHandler, mMockHintSender, 0, "session_100");

        supervisor.processEvent(mSessionState, mUpdateEvent);
    }
}
