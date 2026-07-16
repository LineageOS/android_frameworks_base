/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.companion.datatransfer.continuity;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.Presubmit;
import android.testing.AndroidTestingRunner;

import com.android.server.companion.datatransfer.continuity.connectivity.TaskContinuityMessenger;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.HandoffRequestResultMessage;
import com.android.server.companion.datatransfer.continuity.handoff.messages.TaskStackBroadcastMessage;
import com.android.server.companion.datatransfer.continuity.messages.TaskContinuityMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.EncodedClipDescription;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipChangedMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipItemRequestResponseMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferChunkMessage;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipTransferStartMessage;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;

@Presubmit
@RunWith(AndroidTestingRunner.class)
public class FeatureControllerTest {

    public static final int USER_ID = 1;

    @Mock private TaskContinuityMessenger mMockTaskContinuityMessenger;

    private FakeFeatureController mFakeFeatureController;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mFakeFeatureController = new FakeFeatureController(USER_ID, mMockTaskContinuityMessenger);
    }

    @Test
    public void testEnable_changesStateAndCallsOnEnabled() {
        assertFalse(mFakeFeatureController.isEnabled());
        mFakeFeatureController.enable();
        assertTrue(mFakeFeatureController.isEnabled());
        assertThat(mFakeFeatureController.mOnEnabledCallCount).isEqualTo(1);
    }

    @Test
    public void testDisable_changesStateAndCallsOnDisabled() {
        mFakeFeatureController.enable();
        assertTrue(mFakeFeatureController.isEnabled());
        mFakeFeatureController.disable();
        assertFalse(mFakeFeatureController.isEnabled());
        assertThat(mFakeFeatureController.mOnDisabledCallCount).isEqualTo(1);
    }

    @Test
    public void testDisable_alreadyDisabled_noOp() {
        assertFalse(mFakeFeatureController.isEnabled());
        mFakeFeatureController.disable();
        assertFalse(mFakeFeatureController.isEnabled());
        assertThat(mFakeFeatureController.mOnDisabledCallCount).isEqualTo(0);
    }

    @Test
    public void testEnable_alreadyEnabled_noOp() {
        mFakeFeatureController.enable();
        assertTrue(mFakeFeatureController.isEnabled());
        mFakeFeatureController.enable();
        assertTrue(mFakeFeatureController.isEnabled());
        assertThat(mFakeFeatureController.mOnEnabledCallCount).isEqualTo(1);
    }

    @Test
    public void testOnAssociationsChanged_callsOnAssociationsChanged() {
        mFakeFeatureController.onAssociationsChanged(Collections.emptyList());
    }

    @Test
    public void
            testOnMessageReceived_taskStackBroadcastMessage_callsOnTaskStackBroadcastMessageReceived() {
        mFakeFeatureController.onMessageReceived(
                /* associationId= */ 1,
                new TaskContinuityMessage.Builder()
                        .setData(new TaskStackBroadcastMessage.Builder().build())
                        .build());
        assertThat(mFakeFeatureController.mTaskStackBroadcastMessages).hasSize(1);
    }

    @Test
    public void testOnMessageReceived_handoffRequest_callsOnHandoffRequestMessageReceived() {
        mFakeFeatureController.onMessageReceived(
                /* associationId= */ 1,
                new TaskContinuityMessage.Builder().setData(new HandoffRequestMessage(0)).build());
        assertThat(mFakeFeatureController.mHandoffRequestMessages).hasSize(1);
    }

    @Test
    public void
            testOnMessageReceived_handoffRequestResult_callsOnHandoffRequestResultMessageReceived() {
        mFakeFeatureController.onMessageReceived(
                /* associationId= */ 1,
                new TaskContinuityMessage.Builder()
                        .setData(new HandoffRequestResultMessage(0, 0, Collections.emptyList()))
                        .build());
        assertThat(mFakeFeatureController.mHandoffRequestResultMessages).hasSize(1);
    }

    @Test
    public void
            testOnMessageReceived_universalClipboardClipTransferStartMessage_callsOnUniversalClipboardClipTransferStartMessageReceived() {
        mFakeFeatureController.onMessageReceived(
                /* associationId= */ 1,
                new TaskContinuityMessage.Builder()
                        .setData(
                                new UniversalClipboardClipTransferStartMessage.Builder()
                                        .setTransferId("123")
                                        .build())
                        .build());
        assertThat(mFakeFeatureController.mUniversalClipboardClipTransferStartMessage).hasSize(1);
    }

    @Test
    public void
            testOnMessageReceived_universalClipboardClipTransferChunkMessage_callsOnUniversalClipboardClipTransferChunkMessageReceived() {
        mFakeFeatureController.onMessageReceived(
                /* associationId= */ 1,
                new TaskContinuityMessage.Builder()
                        .setData(
                                new UniversalClipboardClipTransferChunkMessage.Builder()
                                        .setTransferId("123")
                                        .setChunkId(0)
                                        .setChunkContent(new byte[] {1, 2, 3, 4})
                                        .build())
                        .build());
        assertThat(mFakeFeatureController.mUniversalClipboardClipTransferChunkMessage).hasSize(1);
    }

    @Test
    public void
            testOnMessageReceived_universalClipboardClipChangedMessage_callsOnUniversalClipboardClipChangedMessageReceived() {
        mFakeFeatureController.onMessageReceived(
                /* associationId= */ 1,
                new TaskContinuityMessage.Builder()
                        .setData(
                                new UniversalClipboardClipChangedMessage.Builder()
                                        .setDescription(
                                                new EncodedClipDescription.Builder()
                                                        .setTimestampMs(12345L)
                                                        .build())
                                        .build())
                        .build());
        assertThat(mFakeFeatureController.mUniversalClipboardClipChangedMessages).hasSize(1);
        assertThat(
                        mFakeFeatureController
                                .mUniversalClipboardClipChangedMessages
                                .get(0)
                                .description()
                                .timestampMs())
                .isEqualTo(12345L);
    }

    @Test
    public void
            testOnMessageReceived_universalClipboardClipItemRequestResponseMessage_callsOnUniversalClipboardClipItemRequestResponseMessageReceived() {
        mFakeFeatureController.onMessageReceived(
                /* associationId= */ 1,
                new TaskContinuityMessage.Builder()
                        .setData(
                                new UniversalClipboardClipItemRequestResponseMessage.Builder()
                                        .setDescription(
                                                new EncodedClipDescription.Builder()
                                                        .setTimestampMs(12345L)
                                                        .build())
                                        .build())
                        .build());
        assertThat(mFakeFeatureController.mUniversalClipboardClipItemRequestResponseMessages)
                .hasSize(1);
        assertThat(
                        mFakeFeatureController
                                .mUniversalClipboardClipItemRequestResponseMessages
                                .get(0)
                                .description()
                                .timestampMs())
                .isEqualTo(12345L);
    }
}
