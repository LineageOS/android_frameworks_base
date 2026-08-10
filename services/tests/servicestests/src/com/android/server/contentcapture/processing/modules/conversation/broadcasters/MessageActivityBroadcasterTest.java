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

package com.android.server.contentcapture.processing.modules.conversation.broadcasters;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import android.app.assist.ActivityId;
import android.content.ComponentName;
import android.content.Context;
import android.content.LocusId;
import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.ConversationRule;
import android.service.contentcapture.conversation.AppScope;
import android.service.contentcapture.conversation.ScreenRule;
import android.service.contentcapture.conversation.ScreenRule.ActivityMappingStrategy;
import android.view.contentcapture.ContentCaptureContext;
import android.view.contentcapture.ContentCaptureEvent;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector;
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
public final class MessageActivityBroadcasterTest {

    private static final String PACKAGE_NAME = "com.example.chat";
    private static final String ACTIVITY_NAME = "com.example.chat.ConversationActivity";

    private ConversationReconstructionConnector mMockConnector;
    private Context mMockContext;
    private ContentCaptureProcessingSessionMetadata mMetadata;
    private ConversationSessionState mSessionState;
    private UpdateEvent mUpdateEvent;

    @Before
    public void setUp() {
        mMockConnector = mock(ConversationReconstructionConnector.class);
        mMockContext = mock(Context.class);

        ContentCaptureContext clientContext = new ContentCaptureContext.Builder(
                new LocusId("session_100")).build();
        ContentCaptureContext captureContext = new ContentCaptureContext(
                clientContext,
                new ActivityId(1, null),
                new ComponentName(PACKAGE_NAME, ACTIVITY_NAME),
                0,
                null,
                0);
        mMetadata = new ContentCaptureProcessingSessionMetadata(100, captureContext);
        mSessionState = ConversationSessionState.create(mMetadata, null, mMockContext);

        ContentCaptureEvent event =
                new ContentCaptureEvent(100, ContentCaptureEvent.TYPE_SESSION_STARTED);
        mUpdateEvent = new UpdateEvent(mMetadata, event);
    }

    @Test
    public void create_validArguments_returnsBroadcaster() {
        ConversationRulesWrapper rulesReader = new ConversationRulesWrapper(List.of(), null);
        MessageActivityBroadcaster broadcaster =
                MessageActivityBroadcaster.create(mMockConnector, rulesReader);
        assertThat(broadcaster).isNotNull();
    }

    @Test
    public void process_unknownActivityType_doesNotBroadcast() {
        ConversationRulesWrapper rulesReader = new ConversationRulesWrapper(List.of(), null);
        MessageActivityBroadcaster broadcaster =
                MessageActivityBroadcaster.create(mMockConnector, rulesReader);

        broadcaster.process(mUpdateEvent, mSessionState, ScreenRule.ACTIVITY_TYPE_UNKNOWN);

        verifyNoInteractions(mMockConnector);
    }

    @Test
    public void process_listActivityType_doesNotBroadcast() {
        ConversationRulesWrapper rulesReader = new ConversationRulesWrapper(List.of(), null);
        MessageActivityBroadcaster broadcaster =
                MessageActivityBroadcaster.create(mMockConnector, rulesReader);

        broadcaster.process(
                mUpdateEvent, mSessionState, ScreenRule.ACTIVITY_TYPE_CONVERSATION_LIST);

        verifyNoInteractions(mMockConnector);
    }

    @Test
    public void process_conversationViewActivityType_validRule_broadcastsEvent() {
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
        MessageActivityBroadcaster broadcaster =
                MessageActivityBroadcaster.create(mMockConnector, rulesReader);

        broadcaster.process(
                mUpdateEvent, mSessionState, ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW);

        verify(mMockConnector).onConversationEntered(any());
    }
}
