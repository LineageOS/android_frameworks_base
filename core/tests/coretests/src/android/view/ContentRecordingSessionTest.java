/*
 * Copyright (C) 2022 The Android Open Source Project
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

package android.view;

import static android.view.ContentRecordingSession.RECORD_CONTENT_DISPLAY;
import static android.view.ContentRecordingSession.RECORD_CONTENT_TASK;
import static android.view.ContentRecordingSession.TASK_ID_UNKNOWN;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.Display.INVALID_DISPLAY;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link ContentRecordingSession} class.
 *
 * Build/Install/Run:
 * atest FrameworksCoreTests:ContentRecordingSessionTest
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class ContentRecordingSessionTest {
    private static final int DISPLAY_ID = 1;
    private static final int TASK_ID = 123;
    private static final int UID = 1234;
    private static final IBinder WINDOW_TOKEN = new Binder("DisplayContentWindowToken");

    @Test
    public void testParcelable() {
        ContentRecordingSession session = ContentRecordingSession.createTaskSession(WINDOW_TOKEN);
        session.setVirtualDisplayId(DISPLAY_ID);

        Parcel parcel = Parcel.obtain();
        session.writeToParcel(parcel, 0 /* flags */);
        parcel.setDataPosition(0);
        ContentRecordingSession session2 = ContentRecordingSession.CREATOR.createFromParcel(parcel);
        assertThat(session).isEqualTo(session2);
        parcel.recycle();
    }

    @Test
    public void testTaskConstructor() {
        ContentRecordingSession session = ContentRecordingSession.createTaskSession(WINDOW_TOKEN);
        assertThat(session.getContentToRecord()).isEqualTo(RECORD_CONTENT_TASK);
        assertThat(session.getTokenToRecord()).isEqualTo(WINDOW_TOKEN);
        assertThat(session.getTaskId()).isEqualTo(TASK_ID_UNKNOWN);
    }

    @Test
    public void testSecondaryTaskConstructor() {
        ContentRecordingSession session =
                ContentRecordingSession.createTaskSession(WINDOW_TOKEN, TASK_ID);
        assertThat(session.getContentToRecord()).isEqualTo(RECORD_CONTENT_TASK);
        assertThat(session.getTokenToRecord()).isEqualTo(WINDOW_TOKEN);
        assertThat(session.getTaskId()).isEqualTo(TASK_ID);
    }

    @Test
    public void testDisplayConstructor() {
        ContentRecordingSession session = ContentRecordingSession.createDisplaySession(
                DEFAULT_DISPLAY);
        assertThat(session.getContentToRecord()).isEqualTo(RECORD_CONTENT_DISPLAY);
        assertThat(session.getTokenToRecord()).isNull();
        assertThat(session.getTaskId()).isEqualTo(TASK_ID_UNKNOWN);
    }

    @Test
    public void isValid_displaySession_validSession() {
        ContentRecordingSession displaySession = ContentRecordingSession.createDisplaySession(
                DEFAULT_DISPLAY);
        displaySession.setVirtualDisplayId(DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isValid(displaySession)).isTrue();
    }

    @Test
    public void isValid_displaySession_unsetVirtualDisplayId() {
        ContentRecordingSession displaySession = ContentRecordingSession.createDisplaySession(
                DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isValid(displaySession)).isFalse();
    }

    @Test
    public void isValid_displaySession_invalidVirtualDisplayId() {
        ContentRecordingSession displaySession = ContentRecordingSession.createDisplaySession(
                DEFAULT_DISPLAY);
        displaySession.setVirtualDisplayId(INVALID_DISPLAY);
        assertThat(ContentRecordingSession.isValid(displaySession)).isFalse();
    }

    @Test
    public void isValid_displaySession_invalidDisplayToRecord() {
        ContentRecordingSession displaySession = ContentRecordingSession.createDisplaySession(
                INVALID_DISPLAY);
        displaySession.setVirtualDisplayId(DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isValid(displaySession)).isFalse();
    }

    @Test
    public void isValid_taskSession_validSession() {
        ContentRecordingSession taskSession = ContentRecordingSession.createTaskSession(
                WINDOW_TOKEN);
        taskSession.setVirtualDisplayId(DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isValid(taskSession)).isTrue();
    }

    @Test
    public void isValid_taskSession_unsetVirtualDisplayId() {
        ContentRecordingSession taskSession = ContentRecordingSession.createTaskSession(
                WINDOW_TOKEN);
        assertThat(ContentRecordingSession.isValid(taskSession)).isFalse();
    }

    @Test
    public void isValid_taskSession_invalidVirtualDisplayId() {
        ContentRecordingSession taskSession = ContentRecordingSession.createTaskSession(
                WINDOW_TOKEN);
        taskSession.setVirtualDisplayId(INVALID_DISPLAY);
        assertThat(ContentRecordingSession.isValid(taskSession)).isFalse();
    }

    @Test
    public void isValid_taskSession_nullToken() {
        ContentRecordingSession taskSession = ContentRecordingSession.createTaskSession(null);
        taskSession.setVirtualDisplayId(DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isValid(taskSession)).isFalse();
    }

    @Test
    public void isValid_taskSession_setTokenToRecordNull() {
        ContentRecordingSession taskSession = ContentRecordingSession.createTaskSession(
                WINDOW_TOKEN);
        taskSession.setVirtualDisplayId(DEFAULT_DISPLAY);
        taskSession.setTokenToRecord(null);
        assertThat(ContentRecordingSession.isValid(taskSession)).isFalse();
    }

    @Test
    public void isValid_overlaySession_validSession() {
        ContentRecordingSession overlaySession = ContentRecordingSession.createOverlaySession(
                DISPLAY_ID, UID, null /* recordingOverlayToken */);
        overlaySession.setVirtualDisplayId(DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isValid(overlaySession)).isTrue();
    }

    @Test
    public void isValid_overlaySession_invalidDisplayToMirror() {
        ContentRecordingSession overlaySession = ContentRecordingSession.createOverlaySession(
                INVALID_DISPLAY, UID, null /* recordingOverlayToken */);
        overlaySession.setVirtualDisplayId(DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isValid(overlaySession)).isFalse();
    }

    @Test
    public void isValid_overlaySession_invalidDisplayToRecord() {
        ContentRecordingSession overlaySession = ContentRecordingSession.createOverlaySession(
                DISPLAY_ID, UID, null /* recordingOverlayToken */);
        overlaySession.setVirtualDisplayId(DEFAULT_DISPLAY);
        overlaySession.setDisplayToRecord(INVALID_DISPLAY);
        assertThat(ContentRecordingSession.isValid(overlaySession)).isFalse();
    }

    @Test
    public void isValid_overlaySession_initiallyInvalidDisplayId_thenSetToValidDisplayId() {
        ContentRecordingSession overlaySession = ContentRecordingSession.createOverlaySession(
                INVALID_DISPLAY, UID, null /* recordingOverlayToken */);
        overlaySession.setVirtualDisplayId(DEFAULT_DISPLAY);
        overlaySession.setDisplayToRecord(DISPLAY_ID);
        assertThat(ContentRecordingSession.isValid(overlaySession)).isTrue();
    }

    @Test
    public void isValid_overlaySession_invalidUid() {
        ContentRecordingSession overlaySession = ContentRecordingSession.createOverlaySession(
                DISPLAY_ID, Process.INVALID_UID, null /* recordingOverlayToken */);
        overlaySession.setVirtualDisplayId(DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isValid(overlaySession)).isFalse();
    }

    @Test
    public void isValid_overlaySession_invalidRecordingOwnerUid() {
        ContentRecordingSession overlaySession = ContentRecordingSession.createOverlaySession(
                DISPLAY_ID, UID, null /* recordingOverlayToken */);
        overlaySession.setVirtualDisplayId(DEFAULT_DISPLAY);
        overlaySession.setRecordingOwnerUid(Process.INVALID_UID);
        assertThat(ContentRecordingSession.isValid(overlaySession)).isFalse();
    }

    @Test
    public void isValid_overlaySession_initiallyInvalidUid_thenSetToValid() {
        ContentRecordingSession overlaySession = ContentRecordingSession.createOverlaySession(
                DISPLAY_ID, Process.INVALID_UID, null /* recordingOverlayToken */);
        overlaySession.setVirtualDisplayId(DEFAULT_DISPLAY);
        overlaySession.setRecordingOwnerUid(UID);
        assertThat(ContentRecordingSession.isValid(overlaySession)).isTrue();
    }

    @Test
    public void isValid_overlaySession_validWithLowestExcludedLayer() {
        final IWindowId lowestExcludedLayer = mock(IWindowId.class);
        ContentRecordingSession overlaySession = ContentRecordingSession.createOverlaySession(
                DISPLAY_ID, UID, lowestExcludedLayer);
        overlaySession.setVirtualDisplayId(DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isValid(overlaySession)).isTrue();
    }

    @Test
    public void testIsProjectionOnSameDisplay() {
        assertThat(ContentRecordingSession.isProjectionOnSameDisplay(null, null)).isFalse();
        ContentRecordingSession session = ContentRecordingSession.createDisplaySession(
                DEFAULT_DISPLAY);
        session.setVirtualDisplayId(DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isProjectionOnSameDisplay(session, null)).isFalse();

        ContentRecordingSession incomingSession = ContentRecordingSession.createDisplaySession(
                DEFAULT_DISPLAY);
        incomingSession.setVirtualDisplayId(DEFAULT_DISPLAY);
        assertThat(ContentRecordingSession.isProjectionOnSameDisplay(session,
                incomingSession)).isTrue();

        incomingSession.setVirtualDisplayId(DEFAULT_DISPLAY + 1);
        assertThat(ContentRecordingSession.isProjectionOnSameDisplay(session,
                incomingSession)).isFalse();
    }

    @Test
    public void testEquals() {
        ContentRecordingSession session = ContentRecordingSession.createTaskSession(WINDOW_TOKEN);
        session.setVirtualDisplayId(DISPLAY_ID);

        ContentRecordingSession session2 = ContentRecordingSession.createTaskSession(WINDOW_TOKEN);
        session2.setVirtualDisplayId(DISPLAY_ID);
        assertThat(session).isEqualTo(session2);
    }
}
