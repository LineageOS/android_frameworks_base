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

package com.android.server.companion.datatransfer.continuity.internal;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.testing.AndroidTestingRunner;

import com.android.server.companion.datatransfer.continuity.MultiUserResourceCache;
import com.android.server.companion.datatransfer.continuity.handoff.HandoffController;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(AndroidTestingRunner.class)
public class TaskContinuityManagerServiceInternalImplTest {

    private static final int USER_ID = 1;
    private static final int ASSOCIATION_ID = 2;
    private static final int TASK_ID = 3;

    @Mock private MultiUserResourceCache<HandoffController> mHandoffControllerCache;
    @Mock private HandoffController mHandoffController;

    private TaskContinuityManagerServiceInternalImpl mImpl;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mHandoffControllerCache.getOrCreateResource(USER_ID)).thenReturn(mHandoffController);

        mImpl = new TaskContinuityManagerServiceInternalImpl(mHandoffControllerCache);
    }

    @Test
    public void testPushTaskToAssociation() {
        mImpl.pushTaskToAssociation(USER_ID, ASSOCIATION_ID, TASK_ID);

        verify(mHandoffControllerCache).getOrCreateResource(USER_ID);
        verify(mHandoffController).pushTaskToAssociation(ASSOCIATION_ID, TASK_ID);
    }
}
