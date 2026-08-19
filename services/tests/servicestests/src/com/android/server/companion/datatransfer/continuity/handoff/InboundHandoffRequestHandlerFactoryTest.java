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

package com.android.server.companion.datatransfer.continuity.handoff;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;

import java.util.function.Consumer;

public class InboundHandoffRequestHandlerFactoryTest extends TaskContinuityTest {

    private InboundHandoffRequestHandlerFactory mFactory;
    @Mock private Consumer<InboundHandoffRequestHandler> mOnFinished;

    @Before
    public void setUp() {
        mFactory = new InboundHandoffRequestHandlerFactory(mMockSystemDataTransportMessenger);
    }

    @Test
    public void startRequest_startsNewHandler() {
        int associationId = 1;
        int taskId = 2;

        InboundHandoffRequestHandler handler =
                mFactory.startRequest(associationId, taskId, mOnFinished);

        assertThat(handler).isNotNull();
        verify(mMockActivityTaskManagerInternal).requestHandoffTaskData(eq(taskId), eq(handler));
    }
}
