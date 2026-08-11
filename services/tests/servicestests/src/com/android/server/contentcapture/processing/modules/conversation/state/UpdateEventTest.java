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

import android.view.contentcapture.ContentCaptureEvent;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Unit tests for {@link UpdateEvent}.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class UpdateEventTest {

    @Test
    public void testNullEvent_returnsDefaults() {
        UpdateEvent updateEvent = new UpdateEvent(null, null);

        assertThat(updateEvent.getType()).isEqualTo(-1);
        assertThat(updateEvent.getAutofillId()).isNull();
        assertThat(updateEvent.getTimestampMillis()).isEqualTo(0);
        assertThat(updateEvent.getActivityId()).isNull();
        assertThat(updateEvent.getInsets()).isNull();
    }

    @Test
    public void testIsSessionEvent() {
        assertThat(UpdateEvent.isSessionEvent(ContentCaptureEvent.TYPE_SESSION_STARTED)).isTrue();
        assertThat(UpdateEvent.isSessionEvent(ContentCaptureEvent.TYPE_SESSION_RESUMED)).isTrue();
        assertThat(UpdateEvent.isSessionEvent(ContentCaptureEvent.TYPE_SESSION_PAUSED)).isTrue();
        assertThat(UpdateEvent.isSessionEvent(ContentCaptureEvent.TYPE_SESSION_FINISHED)).isTrue();
        assertThat(UpdateEvent.isSessionEvent(ContentCaptureEvent.TYPE_VIEW_APPEARED)).isFalse();
        assertThat(UpdateEvent.isSessionEvent(ContentCaptureEvent.TYPE_VIEW_DISAPPEARED)).isFalse();
    }

    @Test
    public void testEventDelegation() {
        ContentCaptureEvent realEvent = new ContentCaptureEvent(
                100, ContentCaptureEvent.TYPE_VIEW_APPEARED, 123456789L);

        UpdateEvent updateEvent = new UpdateEvent(null, realEvent);

        assertThat(updateEvent.getType()).isEqualTo(ContentCaptureEvent.TYPE_VIEW_APPEARED);
        assertThat(updateEvent.getTimestampMillis()).isEqualTo(123456789L);
    }
}
