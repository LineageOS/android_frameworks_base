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

package com.android.server.inputmethod;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.view.InputChannel;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.inputmethod.IInputMethodSession;
import com.android.server.SystemService;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class InputMethodManagerServiceSessionTest extends InputMethodManagerServiceTestBase {
    @Test
    public void testOnSessionCreated_abandonedSession_general_finishesSession() throws Exception {
        final InputChannel[] channels = InputChannel.openInputChannelPair("abandoned_session");
        final InputChannel serverChannel = channels[0];
        final InputChannel clientChannel = channels[1];

        final IInputMethodSession session = mock(IInputMethodSession.class);

        try {
            mInputMethodManagerService.onSessionCreated(
                    null /* ime */, session, serverChannel, mUserId);
            verify(session).finishSession();
        } finally {
            serverChannel.dispose();
            clientChannel.dispose();
        }
    }

    @Test
    public void testOnSessionCreated_abandonedSession_duringUserSwitch_finishesSession()
            throws Exception {
        // In concurrent multi-user environments (like Android Automotive), user switching is a
        // no-op and does not schedule a user switch task. Skip this test in such environments.
        Assume.assumeFalse(InputMethodManagerService.shouldEnableConcurrentMultiUserMode(mContext));

        final InputChannel[] channels = InputChannel.openInputChannelPair("abandoned_session");
        final InputChannel serverChannel = channels[0];
        final InputChannel clientChannel = channels[1];

        try {
            final IInputMethodSession session = mock(IInputMethodSession.class);

            // Trigger a user switch to a different user ID using the lifecycle API.
            final InputMethodManagerService.Lifecycle lifecycle =
                    new InputMethodManagerService.Lifecycle(mContext, mInputMethodManagerService);
            final SystemService.TargetUser targetUser = mock(SystemService.TargetUser.class);
            when(targetUser.getUserIdentifier()).thenReturn(mUserId + 1);
            lifecycle.onUserSwitching(null, targetUser);

            mInputMethodManagerService.onSessionCreated(
                    mMockInputMethodInvoker, session, serverChannel, mUserId);
            verify(session).finishSession();
        } finally {
            serverChannel.dispose();
            clientChannel.dispose();
        }
    }
}
