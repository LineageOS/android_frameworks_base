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
import android.os.Handler;
import android.platform.test.annotations.AppModeFull;

import com.android.server.contentcapture.processing.ContentCaptureProcessingModule.HintCallback;
import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class ConversationProcessingModuleTest {

    private Context mMockContext;
    private Handler mMockHandler;
    private HintCallback mMockHintCallback;
    private ConversationProcessingModule mModule;

    @Before
    public void setUp() {
        mMockContext = mock(Context.class);
        mMockHandler = mock(Handler.class);
        mMockHintCallback = mock(HintCallback.class);

        mModule = new ConversationProcessingModule(mMockContext, mMockHandler, mMockHintCallback);
    }

    @Test
    public void create_validArguments_returnsModule() {
        assertThat(mModule).isNotNull();
    }

    @Test
    public void onSessionStartedAndFinished_executesWithoutException() {
        ContentCaptureProcessingSessionMetadata metadata =
                new ContentCaptureProcessingSessionMetadata(100, null);

        mModule.onSessionStarted(metadata);
        mModule.onSessionFinished(metadata);
    }

    @Test
    public void noOpCallbacks_executesWithoutException() {
        ContentCaptureProcessingSessionMetadata metadata =
                new ContentCaptureProcessingSessionMetadata(100, null);
        mModule.onActivitySnapshotRequest(metadata, null);

        android.content.ComponentName componentName =
                new android.content.ComponentName("com.example", "com.example.MainActivity");
        android.app.assist.ActivityId activityId =
                new android.app.assist.ActivityId(1, null);
        android.service.contentcapture.ActivityEvent activityEvent =
                new android.service.contentcapture.ActivityEvent(
                        activityId, componentName, android.service.contentcapture.ActivityEvent.TYPE_ACTIVITY_STARTED);
        mModule.onActivityLifecycleEvent(activityEvent);
        mModule.onDataRemovalRequest(metadata, null);
    }
}
