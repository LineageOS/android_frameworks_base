/*
 * Copyright (C) 2023 The Android Open Source Project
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

package android.view.contentcapture;

import static android.view.contentcapture.ContentCaptureEvent.TYPE_SESSION_FLUSH;
import static android.view.contentcapture.ContentCaptureEvent.TYPE_SESSION_STARTED;
import static android.view.contentcapture.ContentCaptureEvent.TYPE_VIEW_TEXT_CHANGED;
import static android.view.contentcapture.ContentCaptureSession.FLUSH_REASON_TEXT_CHANGE_TIMEOUT;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.ContentCaptureOptions;
import android.content.Context;
import android.content.pm.ParceledListSlice;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.SharedMemory;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;
import android.util.ArrayMap;
import android.util.SparseArray;
import android.view.View;
import android.view.autofill.AutofillId;
import android.view.contentcapture.flags.Flags;
import android.view.contentprotection.ContentProtectionEventProcessor;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Test for {@link MainContentCaptureSession}.
 *
 * <p>Run with: {@code atest
 * FrameworksCoreTests:android.view.contentcapture.MainContentCaptureSessionTest}
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidTestingRunner.class)
@SmallTest
@TestableLooper.RunWithLooper
public class MainContentCaptureSessionTest {

    private static final int BUFFER_SIZE = 100;

    private static final int REASON = 123;

    private static final ContentCaptureEvent EVENT =
            new ContentCaptureEvent(/* sessionId= */ 0, TYPE_SESSION_STARTED);

    private static final ComponentName COMPONENT_NAME =
            new ComponentName("com.test.package", "TestClass");

    private static final Context sContext = ApplicationProvider.getApplicationContext();

    private static final ContentCaptureManager.StrippedContext sStrippedContext =
            new ContentCaptureManager.StrippedContext(sContext);

    private TestableLooper mTestableLooper;
    private FakeFrameScheduler mFakeFrameScheduler;

    @Rule public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private IContentCaptureManager mMockSystemServerInterface;

    @Mock private ContentProtectionEventProcessor mMockContentProtectionEventProcessor;

    @Mock private IContentCaptureDirectManager mMockContentCaptureDirectManager;

    @Mock private IBinder mMockBinder;

    @Before
    public void setup() {
        mTestableLooper = TestableLooper.get(this);
        when(mMockContentCaptureDirectManager.asBinder()).thenReturn(mMockBinder);
        when(mMockBinder.queryLocalInterface(any())).thenReturn(mMockContentCaptureDirectManager);
    }

    @Test
    public void onSessionStarted_contentProtectionEnabled_processorCreated() {
        MainContentCaptureSession session = createSession();
        assertThat(session.mContentProtectionEventProcessor).isNull();

        session.onSessionStarted(/* resultCode= */ 0, /* binder= */ null);
        mTestableLooper.processAllMessages();

        assertThat(session.mContentProtectionEventProcessor).isNotNull();
    }

    @Test
    public void onSessionStarted_contentProtectionDisabled_processorNotCreated() {
        MainContentCaptureSession session =
                createSession(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ false);
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;

        session.onSessionStarted(/* resultCode= */ 0, /* binder= */ null);
        mTestableLooper.processAllMessages();

        assertThat(session.mContentProtectionEventProcessor).isNull();
        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
    }

    @Test
    public void onSessionStarted_contentProtectionNoBuffer_processorNotCreated() {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        new ContentCaptureOptions.ContentProtectionOptions(
                                /* enableReceiver= */ true,
                                -BUFFER_SIZE,
                                /* requiredGroups= */ List.of(List.of("a")),
                                /* optionalGroups= */ Collections.emptyList(),
                                /* optionalGroupsThreshold= */ 0));
        MainContentCaptureSession session = createSession(options);
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;

        session.onSessionStarted(/* resultCode= */ 0, /* binder= */ null);
        mTestableLooper.processAllMessages();

        assertThat(session.mContentProtectionEventProcessor).isNull();
        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
    }

    @Test
    public void onSessionStarted_contentProtectionNoGroups_processorNotCreated() {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        new ContentCaptureOptions.ContentProtectionOptions(
                                /* enableReceiver= */ true,
                                BUFFER_SIZE,
                                /* requiredGroups= */ Collections.emptyList(),
                                /* optionalGroups= */ Collections.emptyList(),
                                /* optionalGroupsThreshold= */ 0));
        MainContentCaptureSession session = createSession(options);
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;

        session.onSessionStarted(/* resultCode= */ 0, /* binder= */ null);
        mTestableLooper.processAllMessages();

        assertThat(session.mContentProtectionEventProcessor).isNull();
        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
    }

    @Test
    public void onSessionStarted_noComponentName_processorNotCreated() {
        MainContentCaptureSession session = createSession();
        session.mComponentName = null;

        session.onSessionStarted(/* resultCode= */ 0, /* binder= */ null);
        mTestableLooper.processAllMessages();

        assertThat(session.mContentProtectionEventProcessor).isNull();
    }

    @Test
    public void sendEvent_contentCaptureDisabled_contentProtectionDisabled() {
        MainContentCaptureSession session =
                createSession(
                        /* enableContentCaptureReceiver= */ false,
                        /* enableContentProtectionReceiver= */ false);
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;

        session.sendEvent(EVENT);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mEvents).isNull();
    }

    @Test
    public void sendEvent_contentCaptureDisabled_contentProtectionEnabled() {
        MainContentCaptureSession session =
                createSession(
                        /* enableContentCaptureReceiver= */ false,
                        /* enableContentProtectionReceiver= */ true);
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;

        session.sendEvent(EVENT);
        mTestableLooper.processAllMessages();

        verify(mMockContentProtectionEventProcessor).processEvent(EVENT);
        assertThat(session.mEvents).isNull();
    }

    @Test
    public void sendEvent_contentCaptureEnabled_contentProtectionDisabled() {
        MainContentCaptureSession session =
                createSession(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ false);
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;

        session.sendEvent(EVENT);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mEvents).isNotNull();
        assertThat(session.mEvents).containsExactly(EVENT);
    }

    @Test
    public void sendEvent_contentCaptureEnabled_contentProtectionEnabled() {
        MainContentCaptureSession session = createSession();
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;

        session.sendEvent(EVENT);
        mTestableLooper.processAllMessages();

        verify(mMockContentProtectionEventProcessor).processEvent(EVENT);
        assertThat(session.mEvents).isNotNull();
        assertThat(session.mEvents).containsExactly(EVENT);
    }

    @Test
    public void sendEvent_contentProtectionEnabled_processorNotCreated() {
        MainContentCaptureSession session =
                createSession(
                        /* enableContentCaptureReceiver= */ false,
                        /* enableContentProtectionReceiver= */ true);

        session.sendEvent(EVENT);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mEvents).isNull();
    }

    @Test
    public void flush_contentCaptureDisabled_contentProtectionDisabled() throws Exception {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ false,
                        /* enableContentProtectionReceiver= */ false);
        MainContentCaptureSession session = createSession(options);
        session.mEvents = new ArrayList<>(Arrays.asList(EVENT));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        session.flush(REASON);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
        assertThat(session.mEvents).containsExactly(EVENT);
    }

    @Test
    public void flush_contentCaptureDisabled_contentProtectionEnabled() {
        MainContentCaptureSession session =
                createSession(
                        /* enableContentCaptureReceiver= */ false,
                        /* enableContentProtectionReceiver= */ true);
        session.mEvents = new ArrayList<>(Arrays.asList(EVENT));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        session.flush(REASON);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
        assertThat(session.mEvents).containsExactly(EVENT);
    }

    @Test
    public void flush_contentCaptureEnabled_contentProtectionDisabled() throws Exception {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ false);
        MainContentCaptureSession session = createSession(options);
        session.mEvents = new ArrayList<>(Arrays.asList(EVENT));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        session.flush(REASON);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mEvents).isEmpty();
        assertEventFlushedContentCapture(options);
    }

    @Test
    public void flush_contentCaptureEnabled_contentProtectionEnabled() throws Exception {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ true);
        MainContentCaptureSession session = createSession(options);
        session.mEvents = new ArrayList<>(Arrays.asList(EVENT));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        session.flush(REASON);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mEvents).isEmpty();
        assertEventFlushedContentCapture(options);
    }

    @Test
    public void destroySession() throws Exception {
        MainContentCaptureSession session = createSession();
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;

        session.destroySession();
        mTestableLooper.processAllMessages();

        verify(mMockSystemServerInterface).finishSession(anyInt());
        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mDirectServiceInterface).isNull();
        assertThat(session.mContentProtectionEventProcessor).isNull();
    }

    @Test
    public void resetSession() {
        MainContentCaptureSession session = createSession();
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;

        session.resetSession(/* newState= */ 0);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockSystemServerInterface);
        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mDirectServiceInterface).isNull();
        assertThat(session.mContentProtectionEventProcessor).isNull();
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void notifyContentCaptureEvents_notStarted_ContentCaptureDisabled_ProtectionDisabled() {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ false,
                        /* enableContentProtectionReceiver= */ false);
        MainContentCaptureSession session = createSession(options);

        notifyContentCaptureEvents(session);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mEvents).isNull();
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void notifyContentCaptureEvents_started_ContentCaptureDisabled_ProtectionDisabled() {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ false,
                        /* enableContentProtectionReceiver= */ false);
        MainContentCaptureSession session = createSession(options);

        session.onSessionStarted(0x2, null);
        notifyContentCaptureEvents(session);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mEvents).isNull();
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void notifyContentCaptureEvents_notStarted_ContentCaptureEnabled_ProtectionEnabled() {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ true);
        MainContentCaptureSession session = createSession(options);
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;

        notifyContentCaptureEvents(session);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mEvents).isNull();
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void notifyContentCaptureEvents_started_ContentCaptureEnabled_ProtectionEnabled_Flush()
            throws RemoteException {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ true);
        MainContentCaptureSession session = createSession(options);
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        session.onSessionStarted(0x2, null);
        // Override the processor for interaction verification.
        session.mContentProtectionEventProcessor = mMockContentProtectionEventProcessor;
        notifyContentCaptureEvents(session);
        mTestableLooper.processAllMessages();

        // Force flush will happen only once when flag enabled.
        verify(mMockContentCaptureDirectManager, times(1))
                .sendEvents(any(), anyInt(), any());
        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
        // 5 view events + 2 view tree events + 1 flush event
        verify(mMockContentProtectionEventProcessor, times(8)).processEvent(any());
        assertThat(session.mEvents).isEmpty();
    }

    @Test
    public void notifyViewAppearedBelowMaximumBufferSize() throws RemoteException {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ true);
        MainContentCaptureSession session = createSession(options);
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        session.onSessionStarted(0x2, null);
        for (int i = 0; i < BUFFER_SIZE - 1; i++) {
            View view = prepareView(session);
            session.notifyViewAppeared(session.newViewStructure(view));
        }
        mTestableLooper.processAllMessages();

        verify(mMockContentCaptureDirectManager, times(0))
                .sendEvents(any(), anyInt(), any());
        assertThat(session.mEvents).isNull();
        assertThat(session.mEventProcessQueue).hasSize(BUFFER_SIZE - 1);
    }

    @Test
    public void notifyViewAppearedExactAsMaximumBufferSize() throws RemoteException {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ true);
        MainContentCaptureSession session = createSession(options);
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        session.onSessionStarted(0x2, null);
        for (int i = 0; i < BUFFER_SIZE; i++) {
            View view = prepareView(session);
            session.notifyViewAppeared(session.newViewStructure(view));
        }
        mTestableLooper.processAllMessages();

        verify(mMockContentCaptureDirectManager, times(1))
                .sendEvents(any(), anyInt(), any());
        assertThat(session.mEvents).isEmpty();
        assertThat(session.mEventProcessQueue).isEmpty();
    }

    @Test
    public void notifyViewAppearedAboveMaximumBufferSize() throws RemoteException {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ true);
        MainContentCaptureSession session = createSession(options);
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        session.onSessionStarted(0x2, null);
        for (int i = 0; i < BUFFER_SIZE * 2 + 1; i++) {
            View view = prepareView(session);
            session.notifyViewAppeared(session.newViewStructure(view));
        }
        mTestableLooper.processAllMessages();

        verify(mMockContentCaptureDirectManager, times(2))
                .sendEvents(any(), anyInt(), any());
        assertThat(session.mEvents).isEmpty();
        assertThat(session.mEventProcessQueue).hasSize(1);
    }

    @Test
    public void notifyViewsAppeared() throws RemoteException {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ false);
        MainContentCaptureSession session = createSession(options);
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;
        session.onSessionStarted(0x2, null);
        View view = prepareView(session);

        session.notifyViewsAppeared(List.of(session.newViewStructure(view)));
        mTestableLooper.processAllMessages();

        // No events should be sent to the service.
        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
    }

    @Test
    @EnableFlags(Flags.FLAG_FLUSH_ON_NON_EMPTY_TEXT)
    public void sendEvent_textChanged_emptyToNonEmpty_flushesImmediately() throws Exception {
        ContentCaptureOptions options =
                createOptions(
                        /* enableContentCaptureReceiver= */ true,
                        /* enableContentProtectionReceiver= */ false);
        MainContentCaptureSession session = createSession(options);
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;
        session.onSessionStarted(0x2, null);

        AutofillId autofillId = new AutofillId(42);
        ContentCaptureEvent event1 =
                new ContentCaptureEvent(session.getId(), TYPE_VIEW_TEXT_CHANGED)
                        .setAutofillId(autofillId)
                        .setText("");
        session.sendEvent(event1);

        ContentCaptureEvent event2 =
                new ContentCaptureEvent(session.getId(), TYPE_VIEW_TEXT_CHANGED)
                        .setAutofillId(autofillId)
                        .setText("text");
        session.sendEvent(event2);
        mTestableLooper.processAllMessages();

        verify(mMockContentCaptureDirectManager, times(1)).sendEvents(any(), anyInt(), any());
    }

    @Test
    public void notifyViewTextChanged_scheduledFlush() throws Exception {
        // Arrange
        int textChangeFlushFrequencyMs = 123;
        ContentCaptureOptions options = new ContentCaptureOptions(
                /* loggingLevel= */ 0,
                BUFFER_SIZE,
                /* idleFlushingFrequencyMs= */ 1000,
                textChangeFlushFrequencyMs,
                /* logHistorySize= */ 0,
                /* enableContentCaptureReceiver= */ true,
                ContentCaptureSession.VERSION_1,
                new ContentCaptureOptions.ContentProtectionOptions(
                        /* enableReceiver= */ false,
                        BUFFER_SIZE,
                        /* requiredGroups= */ Collections.emptyList(),
                        /* optionalGroups= */ Collections.emptyList(),
                        /* optionalGroupsThreshold= */ 0),
                /* whitelistedComponents= */  null,
                /* componentNameVersionMapping= */ new ArrayMap<>());
        MainContentCaptureSession session = createSession(options);
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;
        session.onSessionStarted(0x2, null);

        AutofillId autofillId = new AutofillId(42);

        // Act
        session.notifyViewTextChanged(autofillId, "text");
        // Process the initial enqueue and scheduleFlush
        mTestableLooper.processAllMessages();

        // Advance time significantly to guarantee the delayed flush triggers.
        // Moving time forward by a larger margin avoids TestableLooper edge-case rounding limits.
        mTestableLooper.moveTimeForward(textChangeFlushFrequencyMs + 1000);
        mTestableLooper.processAllMessages();

        // Assert
        // Capture the arguments passed to sendEvents
        ArgumentCaptor<ParceledListSlice> captor = ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(mMockContentCaptureDirectManager, times(1))
                .sendEvents(captor.capture(), eq(FLUSH_REASON_TEXT_CHANGE_TIMEOUT), eq(options));
        // Assert the events correspond to the text change and the session flush
        List<ContentCaptureEvent> flushedEvents = captor.getValue().getList();
        assertThat(flushedEvents).isNotNull();
        assertThat(flushedEvents).hasSize(2);
        // Event 0: TYPE_VIEW_TEXT_CHANGED
        ContentCaptureEvent textChangedEvent = flushedEvents.get(0);
        assertThat(textChangedEvent.getType()).isEqualTo(TYPE_VIEW_TEXT_CHANGED);
        assertThat(textChangedEvent.getText().toString()).isEqualTo("text");
        // Event 1: TYPE_SESSION_FLUSH
        ContentCaptureEvent flushEvent = flushedEvents.get(1);
        assertThat(flushEvent.getType()).isEqualTo(TYPE_SESSION_FLUSH);
        assertThat(flushEvent.getSessionId()).isEqualTo(session.getId());
    }

    @Test
    public void flush_version1Disabled() {
        MainContentCaptureSession session = createSession(
                createApiVersionOptions(ContentCaptureSession.VERSION_2)
        );
        session.onSessionStarted(/* resultCode= */ 0, /* binder= */ null);

        session.flush(REASON);

        mTestableLooper.processAllMessages();
        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
    }

    @Test
    public void flush_version1Enabled() throws Exception {
        ContentCaptureOptions options = createApiVersionOptions(ContentCaptureSession.VERSION_1);
        MainContentCaptureSession session = createSession(options);
        session.mEvents = new ArrayList<>(Arrays.asList(EVENT));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        session.flush(REASON);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentProtectionEventProcessor);
        assertThat(session.mEvents).isEmpty();
        assertEventFlushedContentCapture(options);
    }

    @Test
    public void notifyWindowBoundsChanged_version1Disabled() {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        session.onSessionStarted(/* resultCode= */ 0, /* binder= */ null);

        session.notifyWindowBoundsChanged(session.getId(), new Rect());

        mTestableLooper.processAllMessages();
        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
    }

    @Test
    public void notifyWindowBoundsChanged_version1Enabled() {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_1));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;
        session.onSessionStarted(/* resultCode= */ 0, /* binder= */ null);

        session.notifyWindowBoundsChanged(session.getId(), new Rect());

        mTestableLooper.processAllMessages();
        assertThat(session.mEventProcessQueue).hasSize(1);
    }

    @Test
    public void getContentCaptureVersion_defaultToV1() {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_1));
        assertThat(session.getContentCaptureVersion() == ContentCaptureSession.VERSION_1).isTrue();
    }

    @Test
    public void getContentCaptureVersion_v2DisabledByDefault() {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_1));
        assertThat(session.getContentCaptureVersion() == ContentCaptureSession.VERSION_2).isFalse();
    }

    @Test
    public void notifyContentCaptureEvents_version1Disabled() {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        session.onSessionStarted(/* resultCode= */ 0, /* binder= */ null);

        notifyContentCaptureEvents(session);

        mTestableLooper.processAllMessages();
        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
    }

    @Test
    @EnableFlags(Flags.FLAG_CCAPI_NEXT_ENABLED)
    public void onSessionStarted_version2_initializesSharedMemory() throws Exception {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        session.onSessionStarted(/* resultCode= */ 0, mMockBinder);
        mTestableLooper.processAllMessages();

        assertThat(session.mSharedMemory).isNotNull();
        assertThat(session.mMappedSharedMemoryBuffer).isNotNull();
        assertThat(session.mContentCaptureFrameDoubleBuffer).isNotNull();
        verify(mMockContentCaptureDirectManager).sendSharedMemory(any(), anyInt(),
                eq(session.getId()));
    }

    @Test
    @EnableFlags(Flags.FLAG_CCAPI_NEXT_ENABLED)
    public void onDestroy_version2_cleansUpSharedMemoryAndCancelsCommit() throws Exception {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;
        session.onSessionStarted(/* resultCode= */ 0, mMockBinder);
        mTestableLooper.processAllMessages();

        assertThat(session.mSharedMemory).isNotNull();

        session.destroy();
        mTestableLooper.processAllMessages();

        assertThat(session.mSharedMemory).isNull();
        assertThat(session.mMappedSharedMemoryBuffer).isNull();
        assertThat(session.mContentCaptureFrameDoubleBuffer).isNull();
    }

    @Test
    public void onSessionStarted_raceCondition_doesNotReinitIfDestroyed() throws Exception {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;

        // Simulate onSessionStarted being called (which posts to UI thread)
        session.onSessionStarted(/* resultCode= */ 0, mMockBinder);

        // Immediately destroy the session before processing UI thread messages
        session.destroy();

        // Now process all messages (including the posted init)
        mTestableLooper.processAllMessages();

        // Verify it was NOT initialized because it was already destroyed
        assertThat(session.mSharedMemory).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_CCAPI_NEXT_ENABLED)
    public void notifyNodeAppearedOrChanged_version2_schedulesCommit() throws Exception {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;
        session.onSessionStarted(/* resultCode= */ 0, mMockBinder);
        mTestableLooper.processAllMessages();

        AutofillId id = new AutofillId(1);
        ContentCaptureNodeProperties properties = new ContentCaptureNodeProperties();
        properties.setText("test");

        session.notifyNodeAppearedOrChanged(id, properties);

        // Should not commit immediately
        verify(mMockContentCaptureDirectManager, times(0))
                .onContentCaptureFrameCommit(eq(session.getId()));

        // Advance virtual time and scheduler time
        mFakeFrameScheduler.mFrameTime = 1250L;
        mTestableLooper.moveTimeForward(250);
        mTestableLooper.processAllMessages();

        verify(mMockContentCaptureDirectManager, times(1))
                .onContentCaptureFrameCommit(eq(session.getId()));
    }

    @Test
    @EnableFlags(Flags.FLAG_CCAPI_NEXT_ENABLED)
    public void notifyNodeDisappeared_version2_removesNodeAndSchedulesCommit() throws Exception {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;
        session.onSessionStarted(/* resultCode= */ 0, mMockBinder);
        mTestableLooper.processAllMessages();

        AutofillId id = new AutofillId(1);
        ContentCaptureNodeProperties properties = new ContentCaptureNodeProperties();
        properties.setText("test");

        // 1. Add the node first (1st frame)
        session.notifyNodeAppearedOrChanged(id, properties);

        // Advance time to commit the "appear"
        mFakeFrameScheduler.mFrameTime = 1250L;
        mTestableLooper.moveTimeForward(250);
        mTestableLooper.processAllMessages();

        verify(mMockContentCaptureDirectManager, times(1))
                .onContentCaptureFrameCommit(eq(session.getId()));

        // 2. Now disappear the node (2nd frame)
        session.notifyNodeDisappeared(id);

        // Should not commit immediately (still 1 commit total)
        verify(mMockContentCaptureDirectManager, times(1))
                .onContentCaptureFrameCommit(eq(session.getId()));

        // Advance time to trigger second Choreographer callback
        mFakeFrameScheduler.mFrameTime = 1500L;
        mTestableLooper.moveTimeForward(250);
        mTestableLooper.processAllMessages();

        // Verify it was committed again (total 2 times)
        verify(mMockContentCaptureDirectManager, times(2))
                .onContentCaptureFrameCommit(eq(session.getId()));
    }

    @Test
    @EnableFlags(Flags.FLAG_CCAPI_NEXT_ENABLED)
    public void commitFrame_version2_resizesOnOom() throws Exception {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;
        session.onSessionStarted(/* resultCode= */ 0, mMockBinder);
        mTestableLooper.processAllMessages();

        SharedMemory sharedMemory = session.mSharedMemory;
        // Initial size should be 16KB (8KB per buffer in double buffer)
        int initialSize = sharedMemory.getSize();
        assertThat(initialSize).isEqualTo(16 * 1024);

        // Create a text that is > 8KB but < 16KB (including overhead) to trigger OOM on initial
        // but fit in resize. 2000 chars of "a" is 4000 bytes (~3.9KB) in UTF-16.
        StringBuilder sb = new StringBuilder();
        sb.repeat("a", 2000);

        AutofillId id = new AutofillId(1);
        ContentCaptureNodeProperties properties = new ContentCaptureNodeProperties();
        properties.setText(sb.toString());

        session.notifyNodeAppearedOrChanged(id, properties);

        // Advance time to trigger Choreographer callback
        mFakeFrameScheduler.mFrameTime = 1250L;
        mTestableLooper.moveTimeForward(250);
        mTestableLooper.processAllMessages();

        // Verify that sendSharedMemory was called again (indicating a resize)
        // Once for init (16KB), once for resize (32KB)
        verify(mMockContentCaptureDirectManager, times(2))
                .sendSharedMemory(any(), anyInt(), eq(session.getId()));

        // Verify it was committed
        verify(mMockContentCaptureDirectManager, times(1))
                .onContentCaptureFrameCommit(eq(session.getId()));

        SharedMemory newSharedMemory = session.mSharedMemory;
        // New size should be 32KB
        assertThat(newSharedMemory.getSize()).isEqualTo(32 * 1024);
    }

    @Test
    public void commitFrame_concurrentNulling_doesNotNPE() throws Exception {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        session.mDirectServiceInterface = mMockContentCaptureDirectManager;
        session.onSessionStarted(/* resultCode= */ 0, mMockBinder);
        mTestableLooper.processAllMessages();

        AutofillId id = new AutofillId(1);
        ContentCaptureNodeProperties properties = new ContentCaptureNodeProperties();
        properties.setText("test");

        session.notifyNodeAppearedOrChanged(id, properties);

        // Null the interface concurrently (simulating resetSession on CC thread)
        // before the Choreographer callback runs
        session.mDirectServiceInterface = null;

        // Advance virtual time and scheduler time
        mFakeFrameScheduler.mFrameTime = 1250L;
        mTestableLooper.moveTimeForward(250);
        mTestableLooper.processAllMessages();
    }

    @Test
    @EnableFlags(Flags.FLAG_CCAPI_NEXT_ENABLED)
    public void onSessionStarted_version2_nullBinder_cleansUpSharedMemory() throws Exception {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));

        session.onSessionStarted(/* resultCode= */ 0, /* binder= */ null);
        mTestableLooper.processAllMessages();

        assertThat(session.mSharedMemory).isNull();
        assertThat(session.mMappedSharedMemoryBuffer).isNull();
        assertThat(session.mContentCaptureFrameDoubleBuffer).isNull();
    }

    @Test
    @EnableFlags(Flags.FLAG_CCAPI_NEXT_ENABLED)
    public void resizeSharedMemory_version2_nullDirectInterface_doesNotResize() throws Exception {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        // Leave mDirectServiceInterface as null to simulate STATE_WAITING_FOR_SERVER

        SharedMemory sharedMemory = session.mSharedMemory;
        int initialSize = sharedMemory.getSize();

        StringBuilder sb = new StringBuilder();
        sb.repeat("a", 2000);

        AutofillId id = new AutofillId(1);
        ContentCaptureNodeProperties properties = new ContentCaptureNodeProperties();
        properties.setText(sb.toString());

        // Fill buffer to force OOM
        session.notifyNodeAppearedOrChanged(id, properties);

        // Verify shared memory was NOT resized because mDirectServiceInterface is null
        assertThat(session.mSharedMemory.getSize()).isEqualTo(initialSize);
    }

    @Test
    @EnableFlags(Flags.FLAG_CCAPI_NEXT_ENABLED)
    public void commitFrame_version2_nullDirectInterface_skipsWithoutError() throws Exception {
        MainContentCaptureSession session =
                createSession(createApiVersionOptions(ContentCaptureSession.VERSION_2));
        // Leave mDirectServiceInterface as null

        AutofillId id = new AutofillId(1);
        ContentCaptureNodeProperties properties = new ContentCaptureNodeProperties();
        properties.setText("test");

        session.notifyNodeAppearedOrChanged(id, properties);

        mFakeFrameScheduler.mFrameTime = 1250L;
        mTestableLooper.moveTimeForward(250);
        mTestableLooper.processAllMessages();

        verifyNoMoreInteractions(mMockContentCaptureDirectManager);
    }



    private void notifyContentCaptureEvents(final MainContentCaptureSession session) {
        final ArrayList<Object> events = new ArrayList<>(
                List.of(
                        prepareView(session),
                        prepareView(session),
                        new AutofillId(0),
                        prepareView(session),
                        Insets.of(0, 0, 0, 0)
                )
        );

        final SparseArray<ArrayList<Object>> contentCaptureEvents = new SparseArray<>();
        contentCaptureEvents.set(session.getId(), events);

        session.notifyContentCaptureEvents(contentCaptureEvents);
    }

    private View prepareView(final MainContentCaptureSession session) {
        final View view = new View(sContext);
        view.setContentCaptureSession(session);
        return view;
    }

    private static ContentCaptureOptions createOptions(
            boolean enableContentCaptureReceiver,
            ContentCaptureOptions.ContentProtectionOptions contentProtectionOptions) {
        return new ContentCaptureOptions(
                /* loggingLevel= */ 0,
                BUFFER_SIZE,
                /* idleFlushingFrequencyMs= */ 0,
                /* textChangeFlushingFrequencyMs= */ 0,
                /* logHistorySize= */ 0,
                enableContentCaptureReceiver,
                ContentCaptureSession.VERSION_1,
                contentProtectionOptions,
                /* whitelistedComponents= */ null,
                /* componentNameVersionMapping= */ new ArrayMap<>());
    }

    private static ContentCaptureOptions createApiVersionOptions(int version) {
        return new ContentCaptureOptions(
                /* loggingLevel= */ 0,
                BUFFER_SIZE,
                /* idleFlushingFrequencyMs= */ 0,
                /* textChangeFlushingFrequencyMs= */ 0,
                /* logHistorySize= */ 0,
                /* enableReceiver= */ true,
                version,
                new ContentCaptureOptions.ContentProtectionOptions(
                        /* enableContentProtectionReceiver= */ true,
                        BUFFER_SIZE,
                        /* requiredGroups= */ List.of(List.of("a")),
                        /* optionalGroups= */ Collections.emptyList(),
                        /* optionalGroupsThreshold= */ 0),
                /* whitelistedComponents= */ null,
                /* componentNameVersionMapping= */ new ArrayMap<>());
    }

    private static ContentCaptureOptions createOptions(
            boolean enableContentCaptureReceiver, boolean enableContentProtectionReceiver) {
        return createOptions(
                enableContentCaptureReceiver,
                new ContentCaptureOptions.ContentProtectionOptions(
                        enableContentProtectionReceiver,
                        BUFFER_SIZE,
                        /* requiredGroups= */ List.of(List.of("a")),
                        /* optionalGroups= */ Collections.emptyList(),
                        /* optionalGroupsThreshold= */ 0));
    }

    private ContentCaptureManager createManager(ContentCaptureOptions options) {
        return new ContentCaptureManager(sContext, mMockSystemServerInterface, options);
    }

    private MainContentCaptureSession createSession(ContentCaptureManager manager) {
        final Handler testHandler = Handler.createAsync(mTestableLooper.getLooper());
        mFakeFrameScheduler = new FakeFrameScheduler(testHandler);
        MainContentCaptureSession session =
                new MainContentCaptureSession(
                        sStrippedContext,
                        manager,
                        testHandler,
                        testHandler,
                        mMockSystemServerInterface,
                        mFakeFrameScheduler);
        session.mComponentName = COMPONENT_NAME;
        return session;
    }

    private static class FakeFrameScheduler implements ContentCaptureFrameScheduler {
        private final Handler mHandler;
        long mFrameTime = 1000L;
        long mDifferenceNanos = 0L;

        FakeFrameScheduler(Handler handler) {
            mHandler = handler;
        }

        @Override
        public void postCallbackDelayed(Runnable action, long delayMillis) {
            mHandler.postDelayed(action, delayMillis);
        }

        @Override
        public void removeCallbacks(Runnable action) {
            mHandler.removeCallbacks(action);
        }

        @Override
        public long getFrameTime() {
            return mFrameTime;
        }

        @Override
        public long getLastFrameTimeNanos() {
            return (mFrameTime * 1000000L) + mDifferenceNanos;
        }
    }

    private MainContentCaptureSession createSession(ContentCaptureOptions options) {
        return createSession(createManager(options));
    }

    private MainContentCaptureSession createSession(
            boolean enableContentCaptureReceiver, boolean enableContentProtectionReceiver) {
        return createSession(
                createOptions(enableContentCaptureReceiver, enableContentProtectionReceiver));
    }

    private MainContentCaptureSession createSession() {
        return createSession(
                /* enableContentCaptureReceiver= */ true,
                /* enableContentProtectionReceiver= */ true);
    }

    private void assertEventFlushedContentCapture(ContentCaptureOptions options) throws Exception {
        ArgumentCaptor<ParceledListSlice> captor = ArgumentCaptor.forClass(ParceledListSlice.class);
        verify(mMockContentCaptureDirectManager)
                .sendEvents(captor.capture(), eq(REASON), eq(options));

        assertThat(captor.getValue()).isNotNull();
        List<ContentCaptureEvent> actual = captor.getValue().getList();
        assertThat(actual).isNotNull();
        assertThat(actual).containsExactly(EVENT);
    }
}
