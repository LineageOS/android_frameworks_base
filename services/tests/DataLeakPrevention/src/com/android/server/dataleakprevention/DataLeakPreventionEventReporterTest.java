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

package com.android.server.dataleakprevention;

import static com.google.common.truth.Truth.assertThat;

import android.app.admin.SecurityLog;
import android.app.admin.dataleakprevention.AppDestinationMatcher;
import android.app.admin.dataleakprevention.AppMatcher;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.app.admin.dataleakprevention.DestinationMatcher;
import android.app.admin.dataleakprevention.EnforcementAction;
import android.app.admin.dataleakprevention.TransferActionMatcher;
import android.app.admin.dataleakprevention.reporting.AppDestination;
import android.app.admin.dataleakprevention.reporting.AppEntity;
import android.app.admin.dataleakprevention.reporting.AppSource;
import android.app.admin.dataleakprevention.reporting.DataLeakPreventionEvent;
import android.app.admin.dataleakprevention.reporting.DataTransferItem;
import android.app.admin.dataleakprevention.reporting.DataTransferPayload;
import android.app.admin.dataleakprevention.reporting.Destination;
import android.app.admin.dataleakprevention.reporting.Enforcement;
import android.app.admin.dataleakprevention.reporting.FileItem;
import android.app.admin.dataleakprevention.reporting.Payload;
import android.app.admin.dataleakprevention.reporting.PlainTextItem;
import android.app.admin.dataleakprevention.reporting.ScreenCaptureImagePayload;
import android.app.admin.dataleakprevention.reporting.ScreenCaptureItem;
import android.app.admin.dataleakprevention.reporting.ScreenCaptureVideoPayload;
import android.app.admin.dataleakprevention.reporting.Source;
import android.app.admin.dataleakprevention.reporting.TransferAction;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Intent;
import android.net.Uri;
import android.os.PersistableBundle;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.server.dataleakprevention.DataLeakPreventionEventReporter.MatchedRuleInfoForScreenCaptureReporting;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public class DataLeakPreventionEventReporterTest {

    private DataLeakPreventionEventReporter mReporter;
    private ExecutorService mExecutor;
    private MockitoSession mMockitoSession;
    private AtomicInteger mEventReportedCount;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mMockitoSession =
                ExtendedMockito.mockitoSession()
                        .strictness(Strictness.LENIENT)
                        .mockStatic(SecurityLog.class)
                        .spyStatic(DataLeakPreventionEventReporter.class)
                        .startMocking();

        mEventReportedCount = new AtomicInteger(0);
        ExtendedMockito.doAnswer(
                        invocation -> {
                            mEventReportedCount.incrementAndGet();
                            return 0; // return required int for writeEvent
                        })
                .when(() -> SecurityLog.writeDataLeakPreventionEvent(Mockito.any()));

        mExecutor = Executors.newSingleThreadExecutor();
        mReporter = new DataLeakPreventionEventReporter(mExecutor);
    }

    @After
    public void tearDown() throws Exception {
        if (mExecutor != null) {
            mExecutor.shutdown();
        }
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
    }

    @Test
    public void testBuildAndReportEvent_executesEventBuilderOnExecutorThread() throws Exception {
        ExtendedMockito.doReturn(true)
                .when(() -> DataLeakPreventionEventReporter.isReportingEnabled());

        CountDownLatch latch = new CountDownLatch(1);
        final boolean[] executed = {false};
        final Thread[] executionThread = {null};

        DataLeakPreventionEventReporter.EventBuilder builder =
                () -> {
                    executed[0] = true;
                    executionThread[0] = Thread.currentThread();
                    latch.countDown();
                    return null;
                };

        mReporter.buildAndReportEvent(builder);

        boolean completed = latch.await(2, TimeUnit.SECONDS);
        assertThat(completed).isTrue();
        assertThat(executed[0]).isTrue();
        assertThat(executionThread[0]).isNotEqualTo(Thread.currentThread());
    }

    @Test
    public void testBuildAndReportEvent_loggingDisabled_doesNotExecute() throws Exception {
        ExtendedMockito.doReturn(false)
                .when(() -> DataLeakPreventionEventReporter.isReportingEnabled());

        CountDownLatch latch = new CountDownLatch(1);
        final boolean[] executed = {false};

        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(
                                "r",
                                new EnforcementAction(EnforcementAction.VERDICT_BLOCKED, false))
                        .build();
        DataLeakPreventionEvent dummyEvent =
                DataLeakPreventionEventReporter.buildClipboardEvent(
                        0,
                        0,
                        Instant.now(),
                        rule,
                        "source",
                        "dest",
                        ClipData.newPlainText("l", "t"),
                        null);

        DataLeakPreventionEventReporter.EventBuilder builder =
                () -> {
                    executed[0] = true;
                    latch.countDown();
                    return dummyEvent;
                };

        mReporter.buildAndReportEvent(builder);

        // It should return early without executing the executor.
        boolean completed = latch.await(100, TimeUnit.MILLISECONDS);
        assertThat(completed).isFalse();
        assertThat(executed[0]).isFalse();
        assertThat(mEventReportedCount.get()).isEqualTo(0);
    }

    @Test
    public void testBuildAndReportEvent_securityLogThrows_handledGracefully() throws Exception {
        ExtendedMockito.doReturn(true)
                .when(() -> DataLeakPreventionEventReporter.isReportingEnabled());
        ExtendedMockito.doThrow(new IllegalArgumentException("Failed to serialize"))
                .when(() -> SecurityLog.writeDataLeakPreventionEvent(Mockito.any()));

        CountDownLatch latch = new CountDownLatch(1);
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(
                                "r",
                                new EnforcementAction(EnforcementAction.VERDICT_BLOCKED, false))
                        .build();
        DataLeakPreventionEvent dummyEvent =
                DataLeakPreventionEventReporter.buildClipboardEvent(
                        0,
                        0,
                        Instant.now(),
                        rule,
                        "source",
                        "dest",
                        ClipData.newPlainText("l", "t"),
                        null);

        DataLeakPreventionEventReporter.EventBuilder builder =
                () -> {
                    latch.countDown();
                    return dummyEvent;
                };

        mReporter.buildAndReportEvent(builder);

        boolean completed = latch.await(2, TimeUnit.SECONDS);
        assertThat(completed).isTrue();
    }

    @Test
    public void testBuildClipboardEvent_correctlyPopulatesDlpEvent() {
        EnforcementAction action = new EnforcementAction(EnforcementAction.VERDICT_BLOCKED, true);
        DestinationMatcher destMatcher =
                new AppDestinationMatcher(
                        new int[] {DestinationMatcher.USER_AFFILIATED_STATE_SELF},
                        new AppMatcher(Arrays.asList("com.example.target")));
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder("rule123", action)
                        .setDestinationMatcher(destMatcher)
                        .build();

        Instant eventTime = Instant.ofEpochMilli(123456789);
        ClipData clipData = ClipData.newPlainText("label", "hello world");

        DataLeakPreventionEvent event =
                DataLeakPreventionEventReporter.buildClipboardEvent(
                        42,
                        42,
                        eventTime,
                        rule,
                        "com.example.source",
                        "com.example.target",
                        clipData,
                        null);

        assertThat(event).isNotNull();
        assertThat(event.getUserId()).isEqualTo(42);
        assertThat(event.getTimestamp()).isEqualTo(eventTime);
        assertThat(event.getRuleId()).isEqualTo("rule123");

        // Verify Source
        Source source = event.getSource();
        assertThat(source).isNotNull();
        assertThat(source).isInstanceOf(AppSource.class);
        List<AppEntity> sourceApps = ((AppSource) source).getAppEntities();
        assertThat(sourceApps).hasSize(1);
        assertThat(sourceApps.get(0).getPackageName()).isEqualTo("com.example.source");

        // Verify Destination
        Destination destination = event.getDestination();
        assertThat(destination).isNotNull();
        assertThat(destination).isInstanceOf(AppDestination.class);
        assertThat(destination.getUserAffiliatedState())
                .isEqualTo(Destination.USER_AFFILIATED_STATE_SELF);
        assertThat(((AppDestination) destination).getAppEntity().getPackageName())
                .isEqualTo("com.example.target");

        // Verify TransferAction
        TransferAction transferAction = event.getTransferAction();
        assertThat(transferAction).isNotNull();
        assertThat(transferAction.getActionType()).isEqualTo(TransferAction.ACTION_TYPE_COPY_PASTE);

        // Verify Enforcement
        Enforcement enforcement = event.getEnforcement();
        assertThat(enforcement).isNotNull();
        assertThat(enforcement.getVerdict()).isEqualTo(Enforcement.VERDICT_BLOCKED);

        // Verify Payload
        Payload payload = event.getPayload();
        assertThat(payload).isNotNull();
        assertThat(payload).isInstanceOf(DataTransferPayload.class);
        DataTransferPayload dataTransfer = (DataTransferPayload) payload;
        assertThat(dataTransfer.getItems()).hasSize(1);
    }

    @Test
    public void testComputeClipDataTransferPayload_withPlainText_computesHashAndSize()
            throws Exception {
        String testText = "hello world";
        ClipData clipData = ClipData.newPlainText("label", testText);

        DataTransferPayload payload =
                DataLeakPreventionEventReporter.computeClipDataTransferPayload(clipData, null);

        assertThat(payload).isNotNull();
        List<DataTransferItem> items = payload.getItems();
        assertThat(items).hasSize(1);

        DataTransferItem item = items.get(0);
        assertThat(item).isInstanceOf(PlainTextItem.class);

        PlainTextItem textItem = (PlainTextItem) item;
        assertThat(textItem).isNotNull();

        byte[] bytes = testText.getBytes(StandardCharsets.UTF_8);
        assertThat(textItem.getSizeBytes()).isEqualTo(bytes.length);
        assertThat(textItem.getSha256Hash())
                .isEqualTo(MessageDigest.getInstance("SHA-256").digest(bytes));
        assertThat(textItem.isSensitive()).isFalse();
    }

    @Test
    public void testComputeClipDataTransferPayload_withSensitivePlainText_flagsSensitive()
            throws Exception {
        String testText = "hello world";
        ClipData clipData = ClipData.newPlainText("label", testText);
        ClipDescription description = clipData.getDescription();
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        description.setExtras(extras);

        DataTransferPayload payload =
                DataLeakPreventionEventReporter.computeClipDataTransferPayload(clipData, null);

        assertThat(payload).isNotNull();
        List<DataTransferItem> items = payload.getItems();
        assertThat(items).hasSize(1);

        DataTransferItem item = items.get(0);
        assertThat(item).isInstanceOf(PlainTextItem.class);

        PlainTextItem textItem = (PlainTextItem) item;
        assertThat(textItem).isNotNull();
        assertThat(textItem.isSensitive()).isTrue();
        assertThat(textItem.getSha256Hash()).isEmpty();
    }

    @Test
    public void testComputeClipDataTransferPayload_withUri_populatesUri() {
        Uri uri = Uri.parse("content://media/external/images/media/1");
        ClipData clipData = ClipData.newRawUri("label", uri);

        DataTransferPayload payload =
                DataLeakPreventionEventReporter.computeClipDataTransferPayload(clipData, null);

        assertThat(payload).isNotNull();
        List<DataTransferItem> items = payload.getItems();
        assertThat(items).hasSize(1);

        DataTransferItem item = items.get(0);
        assertThat(item).isInstanceOf(FileItem.class);

        FileItem fileItem = (FileItem) item;
        assertThat(fileItem).isNotNull();
        assertThat(fileItem.getUri()).isEqualTo(uri);
    }

    @Test
    public void testComputeClipDataTransferPayload_withIntent_populatesIntentDataUri() {
        Uri uri = Uri.parse("content://media/external/images/media/2");
        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
        ClipData clipData = ClipData.newIntent("label", intent);

        DataTransferPayload payload =
                DataLeakPreventionEventReporter.computeClipDataTransferPayload(clipData, null);

        assertThat(payload).isNotNull();
        List<DataTransferItem> items = payload.getItems();
        assertThat(items).hasSize(1);

        DataTransferItem item = items.get(0);
        assertThat(item).isInstanceOf(FileItem.class);

        FileItem fileItem = (FileItem) item;
        assertThat(fileItem).isNotNull();
        assertThat(fileItem.getUri()).isEqualTo(uri);
    }

    @Test
    public void testBuildScreenCaptureEvent_screenshot_createsImagePayload() {
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(
                                "rule_screen",
                                new EnforcementAction(EnforcementAction.VERDICT_BLOCKED, true))
                        .build();
        MatchedRuleInfoForScreenCaptureReporting matched =
                new MatchedRuleInfoForScreenCaptureReporting(rule);
        matched.sourcePackages().add("com.example.source");

        Instant eventTime = Instant.ofEpochMilli(1000);
        DataLeakPreventionEvent event =
                DataLeakPreventionEventReporter.buildScreenCaptureEvent(
                        42,
                        42,
                        eventTime,
                        matched,
                        "com.example.target",
                        /* isRecording= */ false,
                        /* sessionState= */ null);

        assertThat(event).isNotNull();
        assertThat(event.getTransferAction().getActionType())
                .isEqualTo(TransferAction.ACTION_TYPE_SCREEN_CAPTURE_IMAGE);

        Payload payload = event.getPayload();
        assertThat(payload).isInstanceOf(ScreenCaptureImagePayload.class);
        ScreenCaptureImagePayload imagePayload = (ScreenCaptureImagePayload) payload;
        List<ScreenCaptureItem> items = imagePayload.getItems();
        assertThat(items).hasSize(1);
        assertThat(items.get(0).getPackageName()).isEqualTo("com.example.source");
        assertThat(items.get(0).isRedacted()).isFalse();
    }

    @Test
    public void testBuildScreenCaptureEvent_screenRecord_createsVideoPayload() {
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(
                                "rule_screen",
                                new EnforcementAction(EnforcementAction.VERDICT_BLOCKED, true))
                        .build();
        MatchedRuleInfoForScreenCaptureReporting matched =
                new MatchedRuleInfoForScreenCaptureReporting(rule);
        matched.sourcePackages().add("com.example.source");

        Instant eventTime = Instant.ofEpochMilli(1000);
        DataLeakPreventionEvent event =
                DataLeakPreventionEventReporter.buildScreenCaptureEvent(
                        42,
                        42,
                        eventTime,
                        matched,
                        "com.example.target",
                        /* isRecording= */ true,
                        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_START);

        assertThat(event).isNotNull();
        assertThat(event.getTransferAction().getActionType())
                .isEqualTo(TransferAction.ACTION_TYPE_SCREEN_CAPTURE_VIDEO);

        Payload payload = event.getPayload();
        assertThat(payload).isInstanceOf(ScreenCaptureVideoPayload.class);
        ScreenCaptureVideoPayload videoPayload = (ScreenCaptureVideoPayload) payload;
        assertThat(videoPayload.getEventType())
                .isEqualTo(ScreenCaptureVideoPayload.SESSION_EVENT_TYPE_START);
        List<ScreenCaptureItem> items = videoPayload.getItems();
        assertThat(items).hasSize(1);
        assertThat(items.get(0).getPackageName()).isEqualTo("com.example.source");
    }

    @Test
    public void testBuildScreenCaptureEvent_screenRecord_eventTypeMapping() {
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(
                                "rule_screen",
                                new EnforcementAction(EnforcementAction.VERDICT_BLOCKED, true))
                        .build();
        MatchedRuleInfoForScreenCaptureReporting matched =
                new MatchedRuleInfoForScreenCaptureReporting(rule);
        matched.sourcePackages().add("com.example.source");
        Instant eventTime = Instant.ofEpochMilli(1000);

        DataLeakPreventionEvent updateEvent =
                DataLeakPreventionEventReporter.buildScreenCaptureEvent(
                        42,
                        42,
                        eventTime,
                        matched,
                        "com.example.target",
                        /* isRecording= */ true,
                        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_UPDATE);
        assertThat(((ScreenCaptureVideoPayload) updateEvent.getPayload()).getEventType())
                .isEqualTo(ScreenCaptureVideoPayload.SESSION_EVENT_TYPE_UPDATE);

        DataLeakPreventionEvent stopEvent =
                DataLeakPreventionEventReporter.buildScreenCaptureEvent(
                        42,
                        42,
                        eventTime,
                        matched,
                        "com.example.target",
                        /* isRecording= */ true,
                        ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_STOP);
        assertThat(((ScreenCaptureVideoPayload) stopEvent.getPayload()).getEventType())
                .isEqualTo(ScreenCaptureVideoPayload.SESSION_EVENT_TYPE_STOP);
    }

    @Test
    public void testBuildScreenCaptureEvent_withRedactedPackages_marksItemsRedacted() {
        DataLeakPreventionRule rule =
                new DataLeakPreventionRule.Builder(
                                "rule_screen",
                                new EnforcementAction(EnforcementAction.VERDICT_REDACTED, true))
                        .setTransferActionMatcher(
                                new TransferActionMatcher(
                                        Arrays.asList(
                                                new android.app.admin.dataleakprevention
                                                        .TransferAction(
                                                        android.app.admin.dataleakprevention
                                                                .TransferAction
                                                                .ACTION_TYPE_SCREEN_CAPTURE))))
                        .build();
        MatchedRuleInfoForScreenCaptureReporting matched =
                new MatchedRuleInfoForScreenCaptureReporting(rule);
        matched.sourcePackages().add("com.example.source1");
        matched.sourcePackages().add("com.example.source2");
        matched.redactedPackages().add("com.example.source1");

        Instant eventTime = Instant.ofEpochMilli(1000);
        DataLeakPreventionEvent event =
                DataLeakPreventionEventReporter.buildScreenCaptureEvent(
                        42,
                        42,
                        eventTime,
                        matched,
                        "com.example.target",
                        /* isRecording= */ false,
                        /* sessionState= */ null);

        ScreenCaptureImagePayload imagePayload = (ScreenCaptureImagePayload) event.getPayload();
        List<ScreenCaptureItem> items = imagePayload.getItems();
        assertThat(items).hasSize(2);

        for (ScreenCaptureItem item : items) {
            if ("com.example.source1".equals(item.getPackageName())) {
                assertThat(item.isRedacted()).isTrue();
            } else if ("com.example.source2".equals(item.getPackageName())) {
                assertThat(item.isRedacted()).isFalse();
            }
        }
    }
}
