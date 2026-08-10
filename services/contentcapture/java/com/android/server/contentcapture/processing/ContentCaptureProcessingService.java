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
package com.android.server.contentcapture.processing;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.annotation.WorkerThread;
import android.content.ComponentName;
import android.content.ContentCaptureOptions;
import android.content.Context;
import android.content.pm.ParceledListSlice;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import android.service.contentcapture.ActivityEvent;
import android.service.contentcapture.ContentCaptureAllowlistEntry;
import android.service.contentcapture.IContentCaptureServiceCallback;
import android.service.contentcapture.IDataShareCallback;
import android.service.contentcapture.SnapshotData;
import android.service.personalcontext.hint.ContextHint;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;
import android.view.contentcapture.ContentCaptureContext;
import android.view.contentcapture.ContentCaptureEvent;
import android.view.contentcapture.ContentCaptureSession;
import android.view.contentcapture.DataRemovalRequest;
import android.view.contentcapture.DataShareRequest;
import android.view.contentcapture.IContentCaptureDirectManager;
import android.view.contentcapture.flags.Flags;

import com.android.internal.os.BackgroundThread;
import com.android.internal.os.IResultReceiver;
import com.android.server.LocalServices;
import com.android.server.contentcapture.ContentCaptureConfigurationFetcher;
import com.android.server.contentcapture.ContentCaptureProcessingRuleSet;
import com.android.server.contentcapture.processing.ephemeral_memory.EphemeralMemoryModule;
import com.android.server.contentcapture.processing.modules.conversation.recognition.ConversationProcessingModule;
import com.android.server.personalcontext.PersonalContextManagerInternal;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ContentCaptureProcessingService {
    private static final String TAG = ContentCaptureProcessingService.class.getSimpleName();
    private static final boolean DEBUG = false;
    private final Context mContext;
    private final int mUserId;
    private final SparseArray<ContentCaptureProcessingSession> mSessions = new SparseArray<>();
    private final List<ContentCaptureProcessingModule> mModules = new ArrayList<>();
    private final Handler mHandler;
    private final ContentCaptureProcessingModule.HintCallback mHintCallback =
            new ContentCaptureProcessingModule.HintCallback() {
                @Override
                public void sendHint(@NonNull TargetedHint hint) {
                    mHandler.post(() -> dispatchHint(hint));
                }

                @Override
                public void sendHints(@NonNull List<TargetedHint> hints) {
                    mHandler.post(() -> dispatchHints(hints));
                }
            };
    private PersonalContextManagerInternal mPersonalContextManagerInternal;
    private static final List<String> TEMPORARY_ALLOWLIST = List.of();
    private final IContentCaptureDirectManager.Stub mDirectManager =
            new IContentCaptureDirectManager.Stub() {
                @RequiresNoPermission
                @Override
                public void sendEvents(
                        ParceledListSlice eventsListSlice,
                        int reason,
                        ContentCaptureOptions options) {
                    if (eventsListSlice == null) {
                        Slog.w(TAG, "sendEvents: eventsListSlice is null");
                        return;
                    }
                    final List<?> events = eventsListSlice.getList();
                    if (events == null) {
                        Slog.w(TAG, "sendEvents: events is null");
                        return;
                    }
                    final int callingUid = Binder.getCallingUid();
                    mHandler.post(() -> processEvents(events, callingUid));
                }

                @RequiresNoPermission
                @Override
                public void sendSharedMemory(ParcelFileDescriptor fd, int size, int sessionId) {
                    try {
                        fd.close();
                    } catch (IOException e) {
                        Log.w(TAG, "Error closing ParcelFileDescriptor", e);
                    }
                }

                @RequiresNoPermission
                @Override
                public void onContentCaptureFrameCommit(int sessionId) {
                    // No-op for processing service
                }
            };
    private final ContentCaptureConfigurationFetcher mConfigurationFetcher;
    private final IContentCaptureServiceCallback mCallback;

    public ContentCaptureProcessingService(
            @NonNull Context context,
            int userId,
            @Nullable IContentCaptureServiceCallback callback) {
        mContext = context;
        mUserId = userId;
        mCallback = callback;
        mHandler = new Handler(BackgroundThread.get().getLooper());
        registerModules();
        Slog.d(TAG, "ContentCaptureProcessingService initialized for userId: " + userId);
        if (Flags.enableContentCaptureProcessingService()) {
            Slog.d(TAG, "Starting ContentCaptureConfigurationFetcher");
            mConfigurationFetcher = new ContentCaptureConfigurationFetcher(context, userId);
            mConfigurationFetcher.setListener(() -> mHandler.post(this::updateWhitelist));
            mConfigurationFetcher.start();
        } else {
            mConfigurationFetcher = null;
        }
    }

    public void notifyContentCaptureProcessingConfigurationChanged(@NonNull String packageName) {
        mHandler.post(
                () -> {
                    if (mConfigurationFetcher != null) {
                        mConfigurationFetcher.refetchConfiguration(packageName);
                    }
                });
    }

    private void registerModules() {
        mModules.add(new EphemeralMemoryModule(mHandler, mHintCallback));
        mModules.add(new ConversationProcessingModule(mContext, mHandler, mHintCallback));
    }

    @WorkerThread
    private void updateWhitelist() {
        Slog.d(
                TAG,
                "ContentCaptureConfigurationFetcher listener invoked" + " onConfigurationFetched");
        if (mCallback != null) {
            Set<ContentCaptureAllowlistEntry> entries = mConfigurationFetcher.getAllowlist();
            if (entries != null) {
                List<String> packages = new ArrayList<>();
                List<ComponentName> components = new ArrayList<>();
                for (ContentCaptureAllowlistEntry entry : entries) {
                    if (entry.isWholePackage()) {
                        packages.add(entry.getPackageName());
                    } else if (entry.getComponentName() != null) {
                        components.add(entry.getComponentName());
                    }
                }
                try {
                    mCallback.setContentCaptureWhitelist(
                            packages.isEmpty() ? null : packages,
                            components.isEmpty() ? null : components);
                } catch (RemoteException e) {
                    // Ignored for local unified callbacks
                }
            }
        }
    }

    @WorkerThread
    private void processEvents(@NonNull List<?> events, int callingUid) {
        if (DEBUG) {
            Slog.d(TAG, "processEvents: received " + events.size() + " events");
        }
        for (int i = 0; i < events.size(); i++) {
            final Object obj;
            try {
                obj = events.get(i);
            } catch (ClassCastException e) {
                Slog.w(TAG, "processEvents: ClassCastException getting event at index " + i, e);
                continue;
            }
            if (obj == null) {
                Slog.w(TAG, "processEvents: null event at index " + i);
                continue;
            }
            if (!(obj instanceof ContentCaptureEvent)) {
                Slog.w(
                        TAG,
                        "processEvents: event at index "
                                + i
                                + " is not a ContentCaptureEvent: "
                                + obj.getClass().getName());
                continue;
            }
            final ContentCaptureEvent event = (ContentCaptureEvent) obj;
            processEvent(event, callingUid);
        }
    }

    @WorkerThread
    private void processEvent(@NonNull ContentCaptureEvent event, int callingUid) {
        final int sessionId = event.getSessionId();
        final ContentCaptureProcessingSession session = mSessions.get(sessionId);
        if (session == null) {
            Slog.w(TAG, "Received event for unknown session: " + sessionId);
            return;
        }
        if (callingUid != Process.SYSTEM_UID && callingUid != session.getUid()) {
            Slog.w(
                    TAG,
                    "Rejecting event for session "
                            + sessionId
                            + " from unauthorized calling UID: "
                            + callingUid);
            return;
        }
        if (DEBUG) {
            Slog.d(TAG, "processEvent: processing event in visual hierarchy, type=" + event.getType());
        }
        session.processEvent(event);
        final ContentCaptureProcessingSessionMetadata metadata = session.getMetadata();
        final VisualHierarchy visualHierarchy = session.getVisualHierarchy();

        for (int k = 0; k < mModules.size(); k++) {
            final ContentCaptureProcessingModule module = mModules.get(k);
            if (DEBUG) {
                Slog.d(TAG, "processEvent: calling module: " + module.getClass().getSimpleName());
            }
            module.processEvent(metadata, event, visualHierarchy);
        }
    }

    private PersonalContextManagerInternal getPersonalContextManagerInternal() {
        if (mPersonalContextManagerInternal == null) {
            mPersonalContextManagerInternal =
                    LocalServices.getService(PersonalContextManagerInternal.class);
        }
        return mPersonalContextManagerInternal;
    }

    @WorkerThread
    private void dispatchHint(@NonNull TargetedHint targetedHint) {
        if (targetedHint.isTargetedForACE()) {
            sendHintToACE(targetedHint.getHint());
        }
        if (targetedHint.isTargetedForSystemUIIntelligence()) {
            // TODO: Handle SYSTEM_UI_INTELLIGENCE destinations
        }
    }

    @WorkerThread
    private void dispatchHints(@NonNull List<TargetedHint> targetedHints) {
        for (int i = 0; i < targetedHints.size(); i++) {
            TargetedHint targetedHint = targetedHints.get(i);
            if (targetedHint.isTargetedForACE()) {
                sendHintToACE(targetedHint.getHint());
            }
            if (targetedHint.isTargetedForSystemUIIntelligence()) {
                // TODO: Handle SYSTEM_UI_INTELLIGENCE destinations
            }
        }
    }

    @WorkerThread
    private void sendHintToACE(@NonNull ContextHint hint) {
        if (DEBUG) {
            Slog.d(TAG, "sendHintToACE: sending hint of type: " + hint.getClass().getSimpleName());
        }
        PersonalContextManagerInternal managerInternal = getPersonalContextManagerInternal();
        if (managerInternal != null) {
            try {
                Set<ContextHint> hints = new HashSet<>();
                hints.add(hint);
                managerInternal.publishTriggeringHint(hints, Collections.emptySet(), mUserId);
            } catch (Exception e) {
                Slog.e(TAG, "Error sending hint to ACE", e);
            }
        } else {
            Slog.e(TAG, "PersonalContextManagerInternal is null");
        }
    }

    public IBinder getDirectManagerBinder() {
        return mDirectManager.asBinder();
    }

    public void onSessionStarted(
            @Nullable ContentCaptureContext context,
            int sessionId,
            int uid,
            @NonNull IResultReceiver clientReceiver,
            int initialState) {
        mHandler.post(
                () -> handleSessionStarted(context, sessionId, uid, clientReceiver, initialState));
    }

    @WorkerThread
    private void handleSessionStarted(
            @Nullable ContentCaptureContext context,
            int sessionId,
            int uid,
            @NonNull IResultReceiver clientReceiver,
            int initialState) {
        Slog.d(TAG, "onSessionStarted() called for session " + sessionId);
        List<ContentCaptureProcessingRuleSet> ruleSets =
                mConfigurationFetcher != null
                        ? mConfigurationFetcher.getRuleSets()
                        : Collections.emptyList();
        ContentCaptureProcessingSession session =
                new ContentCaptureProcessingSession(sessionId, uid, context, ruleSets);
        mSessions.put(sessionId, session);
        ContentCaptureProcessingSessionMetadata metadata = session.getMetadata();
        for (int i = 0; i < mModules.size(); i++) {
            mModules.get(i).onSessionStarted(metadata);
        }
        try {
            final Bundle extras = new Bundle();
            extras.putBinder(ContentCaptureSession.EXTRA_BINDER, mDirectManager.asBinder());
            clientReceiver.send(initialState, extras);
        } catch (RemoteException e) {
            Slog.w(TAG, "Error async reporting result to client: " + e);
        }
    }

    public void onSessionFinished(int sessionId) {
        mHandler.post(() -> handleSessionFinished(sessionId));
    }

    @WorkerThread
    private void handleSessionFinished(int sessionId) {
        Slog.d(TAG, "onSessionFinished() called for session " + sessionId);
        ContentCaptureProcessingSession session = mSessions.get(sessionId);
        if (session != null) {
            ContentCaptureProcessingSessionMetadata metadata = session.getMetadata();
            for (int i = 0; i < mModules.size(); i++) {
                mModules.get(i).onSessionFinished(metadata);
            }
        }
        mSessions.remove(sessionId);
    }

    public void onActivitySnapshotRequest(int sessionId, @NonNull SnapshotData snapshotData) {
        mHandler.post(() -> handleActivitySnapshotRequest(sessionId, snapshotData));
    }

    @WorkerThread
    private void handleActivitySnapshotRequest(int sessionId, @NonNull SnapshotData snapshotData) {
        Slog.d(TAG, "onActivitySnapshotRequest() called for session " + sessionId);
        ContentCaptureProcessingSession session = mSessions.get(sessionId);
        if (session == null) {
            Slog.w(TAG, "onActivitySnapshotRequest: unknown session " + sessionId);
            return;
        }
        ContentCaptureProcessingSessionMetadata metadata = session.getMetadata();
        for (int i = 0; i < mModules.size(); i++) {
            mModules.get(i).onActivitySnapshotRequest(metadata, snapshotData);
        }
    }

    public void onDataRemovalRequest(@NonNull DataRemovalRequest request) {
        mHandler.post(() -> handleDataRemovalRequest(request));
    }

    @WorkerThread
    private void handleDataRemovalRequest(@NonNull DataRemovalRequest request) {
        Slog.d(TAG, "onDataRemovalRequest() called");
        for (int i = 0; i < mSessions.size(); i++) {
            ContentCaptureProcessingSession session = mSessions.valueAt(i);
            ContentCaptureProcessingSessionMetadata metadata = session.getMetadata();
            for (int j = 0; j < mModules.size(); j++) {
                mModules.get(j).onDataRemovalRequest(metadata, request);
            }
        }
    }

    public void onDataShareRequest(
            @NonNull DataShareRequest request, @NonNull IDataShareCallback.Stub dataShareCallback) {
        mHandler.post(() -> handleDataShareRequest(request, dataShareCallback));
    }

    @WorkerThread
    private void handleDataShareRequest(
            @NonNull DataShareRequest request, @NonNull IDataShareCallback.Stub dataShareCallback) {
        // TODO(b/508133031): Implement after integration with ACE.
        Slog.d(TAG, "onDataShareRequest() called");
    }

    public void onActivityLifecycleEvent(@NonNull ActivityEvent event) {
        mHandler.post(() -> handleActivityLifecycleEvent(event));
    }

    @WorkerThread
    private void handleActivityLifecycleEvent(@NonNull ActivityEvent event) {
        Slog.d(TAG, "onActivityLifecycleEvent() called");
        for (int i = 0; i < mModules.size(); i++) {
            mModules.get(i).onActivityLifecycleEvent(event);
        }
    }

    public void destroy() {
        mHandler.post(() -> handleDestroy());
    }

    @WorkerThread
    private void handleDestroy() {
        Slog.d(TAG, "destroy() called");
        if (mConfigurationFetcher != null) {
            mConfigurationFetcher.destroy();
        }
        for (int i = 0; i < mSessions.size(); i++) {
            ContentCaptureProcessingSession session = mSessions.valueAt(i);
            ContentCaptureProcessingSessionMetadata metadata = session.getMetadata();
            for (int j = 0; j < mModules.size(); j++) {
                mModules.get(j).onSessionFinished(metadata);
            }
        }
        mSessions.clear();
    }
}
