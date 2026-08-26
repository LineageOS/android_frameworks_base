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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.admin.SecurityLog;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.app.admin.dataleakprevention.EnforcementAction;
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
import android.os.Binder;
import android.os.Build;
import android.os.PersistableBundle;
import android.util.ArraySet;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

/** Handles offline background Data Leak Prevention event reporting. */
final class DataLeakPreventionEventReporter {
    private static final String TAG = "DlpEventReporter";
    private static final boolean DEBUG = Build.IS_USERDEBUG || Log.isLoggable(TAG, Log.DEBUG);

    /** Interface that builds a DataLeakPreventionEvent. */
    @FunctionalInterface
    interface EventBuilder {
        DataLeakPreventionEvent build();
    }

    private final Executor mExecutor;

    DataLeakPreventionEventReporter(@NonNull Executor executor) {
        mExecutor = executor;
    }

    @VisibleForTesting
    static boolean isReportingEnabled() {
        // SecurityLog.isLoggingEnabled() will be migrated to per user checking in the future.
        return SecurityLog.isLoggingEnabled();
    }

    /**
     * Builds and reports a Data Leak Prevention event on the background thread.
     *
     * @param eventBuilder the custom functor to build the DataLeakPreventionEvent
     */
    void buildAndReportEvent(@NonNull EventBuilder eventBuilder) {
        if (!isReportingEnabled()) {
            return;
        }
        mExecutor.execute(
                () -> {
                    final long identity = Binder.clearCallingIdentity();
                    try {
                        DataLeakPreventionEvent event = eventBuilder.build();
                        int result = SecurityLog.writeDataLeakPreventionEvent(event);
                        if (result >= 0) {
                            if (DEBUG) {
                                Log.d(
                                        TAG,
                                        "Successfully logged DLP event: ruleId="
                                                + event.getRuleId()
                                                + ", actionType="
                                                + event.getTransferAction().getActionType()
                                                + ", enforcementVerdict="
                                                + event.getEnforcement().getVerdict());
                            }
                        } else {
                            Log.w(
                                    TAG,
                                    "Failed to log DLP event, result="
                                            + result
                                            + ": ruleId="
                                            + event.getRuleId()
                                            + ", actionType="
                                            + event.getTransferAction().getActionType()
                                            + ", enforcementVerdict="
                                            + event.getEnforcement().getVerdict());
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error reporting Data Leak Prevention event", e);
                    } finally {
                        Binder.restoreCallingIdentity(identity);
                    }
                });
    }

    /**
     * Creates an event builder for a clipboard event.
     *
     * @param userId the user ID
     * @param destUserId the destination user ID
     * @param eventTime the eventTime
     * @param rule the rule
     * @param sourcePackage the source package name
     * @param targetPackage the target package name
     * @param clipData the clip data
     * @return the event builder
     */
    static EventBuilder createClipboardEventBuilder(
            @UserIdInt int userId,
            @UserIdInt int destUserId,
            Instant eventTime,
            @NonNull DataLeakPreventionRule rule,
            @NonNull String sourcePackage,
            @NonNull String targetPackage,
            @NonNull ClipData clipData,
            @Nullable ClipboardWriteEvent writeEvent) {
        return () ->
                buildClipboardEvent(
                        userId,
                        destUserId,
                        eventTime,
                        rule,
                        sourcePackage,
                        targetPackage,
                        clipData,
                        writeEvent);
    }

    @VisibleForTesting
    static DataLeakPreventionEvent buildClipboardEvent(
            @UserIdInt int userId,
            @UserIdInt int destUserId,
            Instant eventTime,
            @NonNull DataLeakPreventionRule rule,
            @NonNull String sourcePackage,
            @NonNull String targetPackage,
            @NonNull ClipData clipData,
            @Nullable ClipboardWriteEvent writeEvent) {
        List<AppEntity> sourceAppEntities = new ArrayList<>();
        sourceAppEntities.add(new AppEntity(sourcePackage));
        Source source = new AppSource(sourceAppEntities);
        Destination destination =
                new AppDestination(
                        new AppEntity(targetPackage),
                        userId == destUserId
                                ? Destination.USER_AFFILIATED_STATE_SELF
                                : Destination.USER_AFFILIATED_STATE_OTHER);
        return new DataLeakPreventionEvent.Builder()
                .setTimestamp(eventTime)
                .setUserId(userId)
                .setRuleId(rule.getRuleId())
                .setSource(source)
                .setDestination(destination)
                .setTransferAction(new TransferAction(TransferAction.ACTION_TYPE_COPY_PASTE))
                .setPayload(computeClipDataTransferPayload(clipData, writeEvent))
                .setEnforcement(computeEnforcement(rule.getEnforcementAction()))
                .build();
    }

    /** Creates an event builder for a screen capture event. */
    static EventBuilder createScreenCaptureEventBuilder(
            @UserIdInt int userId,
            @UserIdInt int destUserId,
            Instant eventTime,
            @NonNull MatchedRuleInfoForScreenCaptureReporting matchedRuleInfo,
            @NonNull String targetPackage,
            boolean isRecording,
            @Nullable @ScreenRecordingSessionState Integer sessionState) {
        return () ->
                buildScreenCaptureEvent(
                        userId,
                        destUserId,
                        eventTime,
                        matchedRuleInfo,
                        targetPackage,
                        isRecording,
                        sessionState);
    }

    @VisibleForTesting
    static DataLeakPreventionEvent buildScreenCaptureEvent(
            @UserIdInt int userId,
            @UserIdInt int destUserId,
            Instant eventTime,
            @NonNull MatchedRuleInfoForScreenCaptureReporting matchedRuleInfo,
            @NonNull String targetPackage,
            boolean isRecording,
            @Nullable @ScreenRecordingSessionState Integer sessionState) {
        DataLeakPreventionRule rule = matchedRuleInfo.matchedRule();
        Set<String> sourcePackages = matchedRuleInfo.sourcePackages();
        Set<String> redactedSourcePackages = matchedRuleInfo.redactedPackages();

        List<AppEntity> sourceAppEntities = new ArrayList<>();
        for (String packageName : sourcePackages) {
            sourceAppEntities.add(new AppEntity(packageName));
        }
        Source source = new AppSource(sourceAppEntities);
        Destination destination =
                new AppDestination(
                        new AppEntity(targetPackage),
                        userId == destUserId
                                ? Destination.USER_AFFILIATED_STATE_SELF
                                : Destination.USER_AFFILIATED_STATE_OTHER);

        List<ScreenCaptureItem> items = new ArrayList<>();
        for (String packageName : sourcePackages) {
            items.add(
                    new ScreenCaptureItem.Builder()
                            .setPackageName(packageName)
                            .setElementType(ScreenCaptureItem.ELEMENT_TYPE_APP_WINDOW)
                            .setRedacted(redactedSourcePackages.contains(packageName))
                            .build());
        }

        Payload payload;
        TransferAction transferAction;
        if (isRecording) {
            int eventType = getSessionEventType(sessionState);

            // TODO: b/540718666 - Set sessionId when session tracking is available.
            payload =
                    new ScreenCaptureVideoPayload.Builder()
                            .setItems(items)
                            .setEventType(eventType)
                            .build();
            transferAction = new TransferAction(TransferAction.ACTION_TYPE_SCREEN_CAPTURE_VIDEO);
        } else {
            payload = new ScreenCaptureImagePayload.Builder().setItems(items).build();
            transferAction = new TransferAction(TransferAction.ACTION_TYPE_SCREEN_CAPTURE_IMAGE);
        }

        return new DataLeakPreventionEvent.Builder()
                .setTimestamp(eventTime)
                .setUserId(userId)
                .setRuleId(rule.getRuleId())
                .setSource(source)
                .setDestination(destination)
                .setTransferAction(transferAction)
                .setPayload(payload)
                .setEnforcement(computeEnforcement(rule.getEnforcementAction()))
                .build();
    }

    private static int getSessionEventType(
            @Nullable @ScreenRecordingSessionState Integer sessionState) {
        if (sessionState == null) {
            return ScreenCaptureVideoPayload.SESSION_EVENT_TYPE_UNSPECIFIED;
        }
        return switch (sessionState) {
            case ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_START ->
                    ScreenCaptureVideoPayload.SESSION_EVENT_TYPE_START;
            case ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_UPDATE ->
                    ScreenCaptureVideoPayload.SESSION_EVENT_TYPE_UPDATE;
            case ScreenRecordingSessionState.SCREEN_RECORDING_SESSION_STOP ->
                    ScreenCaptureVideoPayload.SESSION_EVENT_TYPE_STOP;
            default -> ScreenCaptureVideoPayload.SESSION_EVENT_TYPE_UNSPECIFIED;
        };
    }

    /**
     * Holds a matched rule and its associated source packages and redacted packages for screen
     * capture reporting.
     *
     * <p>Note: A BLOCK rule logging event indicates all source apps are blocked (no image
     * captured). For log events during recording, a BLOCK rule causes redaction as well, which are
     * logged in {@code redactedPackages}. An ALLOW rule logging event indicates all source apps are
     * allowed and {@code redactedPackages} will be empty.
     */
    record MatchedRuleInfoForScreenCaptureReporting(
            @NonNull DataLeakPreventionRule matchedRule,
            Set<String> sourcePackages,
            Set<String> redactedPackages) {
        MatchedRuleInfoForScreenCaptureReporting(@NonNull DataLeakPreventionRule matchedRule) {
            this(matchedRule, new ArraySet<>(), new ArraySet<>());
        }
    }

    private static Enforcement computeEnforcement(@NonNull EnforcementAction action) {
        switch (action.getVerdict()) {
            case EnforcementAction.VERDICT_BLOCKED:
                return new Enforcement(Enforcement.VERDICT_BLOCKED);
            case EnforcementAction.VERDICT_REDACTED:
                return new Enforcement(Enforcement.VERDICT_REDACTED);
            default:
                return new Enforcement(Enforcement.VERDICT_ALLOWED);
        }
    }

    @VisibleForTesting
    static DataTransferPayload computeClipDataTransferPayload(
            @NonNull ClipData clipData, @Nullable ClipboardWriteEvent writeEvent) {
        if (writeEvent != null && writeEvent.getPayloadForReporting() != null) {
            return writeEvent.getPayloadForReporting();
        }

        List<DataTransferItem> items = new ArrayList<>();
        ClipDescription description = clipData.getDescription();
        boolean sensitive = false;
        if (description != null) {
            PersistableBundle extras = description.getExtras();
            if (extras != null) {
                sensitive = extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false);
            }
        }

        for (int i = 0; i < clipData.getItemCount(); i++) {
            ClipData.Item item = clipData.getItemAt(i);
            if (item == null) {
                continue;
            }

            if (item.getText() != null) {
                try {
                    byte[] textBytes = item.getText().toString().getBytes(StandardCharsets.UTF_8);
                    byte[] hashBytes = null;
                    if (!sensitive) {
                        hashBytes = MessageDigest.getInstance("SHA-256").digest(textBytes);
                    }
                    items.add(
                            new PlainTextItem.Builder()
                                    .setSizeBytes(textBytes.length)
                                    .setSha256Hash(hashBytes)
                                    .setSensitive(sensitive)
                                    .build());
                } catch (Exception e) {
                    Log.e(TAG, "Failed to build PlainTextItem", e);
                }
            } else if (item.getUri() != null) {
                items.add(new FileItem.Builder().setUri(item.getUri()).build());
            } else if (item.getIntent() != null && item.getIntent().getData() != null) {
                items.add(new FileItem.Builder().setUri(item.getIntent().getData()).build());
            }
        }
        DataTransferPayload payload = new DataTransferPayload(items);
        if (writeEvent != null) {
            writeEvent.setPayloadForReporting(payload);
        }
        return payload;
    }
}
