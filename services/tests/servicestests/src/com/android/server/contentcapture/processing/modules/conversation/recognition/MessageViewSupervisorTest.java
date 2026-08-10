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

import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationEventsTrigger;
import com.android.server.contentcapture.processing.modules.conversation.pecan.ConversationReconstructionConnector;
import com.android.server.contentcapture.processing.modules.conversation.rules.reader.ConversationRulesWrapper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class MessageViewSupervisorTest {

    private ConversationReconstructionConnector mMockConnector;
    private ConversationEventsTrigger mMockTrigger;

    @Before
    public void setUp() {
        mMockConnector = mock(ConversationReconstructionConnector.class);
        mMockTrigger = mock(ConversationEventsTrigger.class);
    }

    @Test
    public void create_validArguments_returnsSupervisor() {
        ConversationRulesWrapper rulesReader = new ConversationRulesWrapper(List.of(), null);
        MessageViewSupervisor supervisor = MessageViewSupervisor.create(
                mMockConnector, mMockTrigger, rulesReader);
        assertThat(supervisor).isNotNull();
    }
}
