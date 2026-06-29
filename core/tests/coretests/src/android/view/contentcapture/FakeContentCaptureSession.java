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

package android.view.contentcapture;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ComponentName;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.IBinder;
import android.util.Pair;
import android.util.SparseArray;
import android.view.autofill.AutofillId;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

// Cannot use @Spy because we need to pass the session id on constructor
public class FakeContentCaptureSession extends ContentCaptureSession {
    public int mVersion = VERSION_1;
    public final List<Pair<AutofillId, ContentCaptureNodeProperties>> mNodeUpdates =
            new ArrayList<>();
    public final List<AutofillId> mNodeDisappearances = new ArrayList<>();
    public final List<Runnable> mCommitListeners = new ArrayList<>();
    public int mInternalNotifyViewTreeEventStartedCount = 0;
    public int mInternalNotifyViewTreeEventFinishedCount = 0;
    public int mInternalNotifyViewAppearedCount = 0;
    public int mInternalNotifyViewDisappearedCount = 0;
    public int mInternalNotifyViewTextChangedCount = 0;
    public int mInternalNotifySessionFlushEventCount = 0;
    public int mInternalNotifyContentInteractionEventCount = 0;
    public int mInternalNotifyViewInsetsChangedCount = 0;

    public Function<ContentCaptureContext, ContentCaptureSession> newChildDelegate =
            (context) -> new ChildContentCaptureSession(this, context);


    public FakeContentCaptureSession(int id) {
        super(id);
    }

    @Override
    public int getContentCaptureVersion() {
        return mVersion;
    }

    @NonNull
    @Override
    protected ContentCaptureSession getMainCaptureSession() {
        return this;
    }

    @Override
    protected void start(@NonNull IBinder token, @NonNull IBinder shareableActivityToken,
            @NonNull ComponentName component, int flags) {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    protected boolean isDisabled() {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    protected boolean setDisabled(boolean disabled) {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    protected ContentCaptureSession newChild(ContentCaptureContext context) {
        return newChildDelegate.apply(context);
    }

    @Override
    protected void flush(int reason) {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    protected void onDestroy() {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    protected void internalNotifyViewAppeared(final int sessionId,
            @NonNull ViewNode.ViewStructureImpl node) {
        mInternalNotifyViewAppearedCount++;
    }

    @Override
    protected void internalNotifyViewDisappeared(final int sessionId, @NonNull AutofillId id) {
        mInternalNotifyViewDisappearedCount++;
    }

    @Override
    protected void internalNotifyViewTextChanged(final int sessionId, @NonNull AutofillId id,
            @Nullable CharSequence text) {
        mInternalNotifyViewTextChangedCount++;
    }

    @Override
    protected void internalNotifyViewTreeEvent(final int sessionId, boolean started) {
        if (started) {
            mInternalNotifyViewTreeEventStartedCount += 1;
        } else {
            mInternalNotifyViewTreeEventFinishedCount += 1;
        }
    }

    @Override
    protected void internalNotifySessionResumed() {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    protected void internalNotifySessionPaused() {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    protected void internalNotifySessionFlushEvent(int sessionId) {
        mInternalNotifySessionFlushEventCount++;
    }

    @Override
    protected void internalNotifyContentInteractionEvent(int sessionId,
            @NonNull AutofillId autofillId) {
        mInternalNotifyContentInteractionEventCount++;
    }

    @Override
    protected void internalNotifyChildSessionStarted(int parentSessionId, int childSessionId,
            @NonNull ContentCaptureContext clientContext) {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    protected void internalNotifyChildSessionFinished(int parentSessionId, int childSessionId) {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    protected void internalNotifyContextUpdated(int sessionId,
            @Nullable ContentCaptureContext context) {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    public void notifyWindowBoundsChanged(int sessionId, @NonNull Rect bounds) {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    public void notifyContentCaptureEvents(
            @NonNull SparseArray<ArrayList<Object>> contentCaptureEvents) {

    }

    @Override
    public void notifyContentCaptureInteractionEvents(
            @NonNull SparseArray<ArrayList<Object>> contentCaptureInteractionEvents) {

    }

    @Override
    protected void internalNotifyViewInsetsChanged(final int sessionId,
            @NonNull Insets viewInsets) {
        mInternalNotifyViewInsetsChangedCount++;
    }

    @Override
    protected void updateContentCaptureContext(@Nullable ContentCaptureContext context) {
        throw new UnsupportedOperationException("should not have been called");
    }

    @Override
    public void internalAddOnNodesCommitListener(@NonNull Runnable listener) {
        mCommitListeners.add(listener);
    }

    @Override
    public void internalRemoveOnNodesCommitListener(@NonNull Runnable listener) {
        mCommitListeners.remove(listener);
    }

    @Override
    public void internalScheduleNodesCommit() {}

    @Override
    public void notifyNodeAppearedOrChanged(@NonNull AutofillId id,
            @Nullable ContentCaptureNodeProperties properties) {
        mNodeUpdates.add(new Pair<>(id, properties));
    }

    @Override
    public void notifyNodeDisappeared(@NonNull AutofillId id) {
        mNodeDisappearances.add(id);
    }
}
