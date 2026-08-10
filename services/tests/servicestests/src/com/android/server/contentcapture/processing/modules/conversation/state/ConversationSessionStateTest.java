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

package com.android.server.contentcapture.processing.modules.conversation.state;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Context;
import android.content.LocusId;
import android.content.res.Resources;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.contentcapture.ContentCaptureContext;

import com.android.server.contentcapture.processing.ContentCaptureProcessingSessionMetadata;
import com.android.server.contentcapture.processing.VisualHierarchy;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class ConversationSessionStateTest {

    private VisualHierarchy mMockVisualHierarchy;
    private ContentCaptureProcessingSessionMetadata mMockMetadata;
    private ContentCaptureContext mMockContext;
    private Context mMockAndroidContext;

    @Before
    public void setUp() {
        mMockVisualHierarchy = mock(VisualHierarchy.class);
        mMockContext = new ContentCaptureContext.Builder(new LocusId("locus")).build();
        mMockMetadata = new ContentCaptureProcessingSessionMetadata(123, mMockContext);

        mMockAndroidContext = mock(Context.class);
        Resources mockResources = mock(Resources.class);
        DisplayMetrics mockMetrics = new DisplayMetrics();
        mockMetrics.widthPixels = 1080;
        mockMetrics.heightPixels = 1920;
        when(mMockAndroidContext.getResources()).thenReturn(mockResources);
        when(mockResources.getDisplayMetrics()).thenReturn(mockMetrics);
    }

    @Test
    public void testConstructor_initializesFields() {
        ComponentName component = new ComponentName("pkg", "Activity");
        LocusId locusId = new LocusId("locus");
        IBinder windowToken = mock(IBinder.class);

        // Activity component, locus ID and window token are set via context builder or are
        // implicitly tested via what's inside mMockMetadata/mMockContext. Wait,
        // ContentCaptureContext.Builder doesn't easily set ComponentName. Let's just create a
        // new context with the required values if possible, or verify what the builder provides.

        ConversationSessionState handler =
                ConversationSessionState.create(
                        mMockMetadata, mMockVisualHierarchy, mMockAndroidContext);

        assertThat(handler.getSessionId()).isEqualTo(123);
        assertThat(handler.getActiveTaskPackageName()).isNull();
        assertThat(handler.getActiveTaskActivityName()).isNull();
        assertThat(handler.getActiveTaskLocusId()).isEqualTo("locus");
        assertThat(handler.getWindowToken()).isNull();
        assertThat(handler.getVisualHierarchy()).isEqualTo(mMockVisualHierarchy);
        assertThat(handler.getDisplayWidthPixels()).isEqualTo(1080);
        assertThat(handler.getDisplayHeightPixels()).isEqualTo(1920);
        assertThat(handler.getNodeAttributeStore()).isNotNull();
        assertThat(handler.getUIState()).isNotNull();
    }

    @Test
    public void testUpdateMetadata_updatesFields() {
        ConversationSessionState handler =
                ConversationSessionState.create(
                        mMockMetadata, mMockVisualHierarchy, mMockAndroidContext);

        ContentCaptureContext newContext =
                new ContentCaptureContext.Builder(new LocusId("new.locus")).build();

        ContentCaptureProcessingSessionMetadata newMetadata =
                new ContentCaptureProcessingSessionMetadata(456, newContext);

        handler.updateMetadata(newMetadata);

        assertThat(handler.getSessionId()).isEqualTo(456);
        assertThat(handler.getActiveTaskPackageName()).isNull();
        assertThat(handler.getActiveTaskActivityName()).isNull();
        assertThat(handler.getActiveTaskLocusId()).isEqualTo("new.locus");
        assertThat(handler.getWindowToken()).isNull();
    }

    @Test
    public void testUpdateVisualHierarchy_updatesHierarchy() {
        ConversationSessionState handler =
                ConversationSessionState.create(
                        mMockMetadata, mMockVisualHierarchy, mMockAndroidContext);
        VisualHierarchy newHierarchy = mock(VisualHierarchy.class);

        handler.updateVisualHierarchy(newHierarchy);

        assertThat(handler.getVisualHierarchy()).isEqualTo(newHierarchy);
    }

    @Test
    public void testClearUIState_replacesUIState() {
        ConversationSessionState handler =
                ConversationSessionState.create(
                        mMockMetadata, mMockVisualHierarchy, mMockAndroidContext);
        UIState firstUIState = handler.getUIState();

        handler.clearUIState();

        UIState secondUIState = handler.getUIState();
        assertThat(secondUIState).isNotNull();
        assertThat(secondUIState).isNotSameInstanceAs(firstUIState);
    }

    @Test
    public void testClearStateData_resetsEverything() {
        ConversationSessionState handler =
                ConversationSessionState.create(
                        mMockMetadata, mMockVisualHierarchy, mMockAndroidContext);
        UIState firstUIState = handler.getUIState();

        handler.clearStateData();

        assertThat(handler.getSessionId()).isEqualTo(-1);
        assertThat(handler.getActiveTaskPackageName()).isNull();
        assertThat(handler.getActiveTaskActivityName()).isNull();
        assertThat(handler.getActiveTaskLocusId()).isNull();
        assertThat(handler.getWindowToken()).isNull();
        assertThat(handler.getVisualHierarchy()).isNull();
        assertThat(handler.getUIState()).isNotSameInstanceAs(firstUIState);
        // NodeAttributeStore doesn't have a public way to check if it's cleared other than
        // by behavior, but we can verify it's not null.
        assertThat(handler.getNodeAttributeStore()).isNotNull();
    }

    @Test
    public void testHasKeys_withNullHierarchy_returnsFalse() {
        ConversationSessionState handler =
                ConversationSessionState.create(
                        mMockMetadata, null, mMockAndroidContext);

        assertThat(handler.hasKeys(new int[]{1, 2})).isFalse();
    }
}
