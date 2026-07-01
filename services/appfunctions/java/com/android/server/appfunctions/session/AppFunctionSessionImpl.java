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

package com.android.server.appfunctions.session;

import android.annotation.NonNull;
import android.annotation.RequiresNoPermission;
import android.app.appfunctions.IAppFunctionSession;
import android.app.appfunctions.IAppFunctionSessionLifecycleCallback;
import android.os.IBinder.DeathRecipient;
import android.os.RemoteException;
import android.util.Slog;

import java.lang.ref.WeakReference;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Implementation of the remote AppFunctionSession. */
public final class AppFunctionSessionImpl extends IAppFunctionSession.Stub {
    private static final String TAG = "AppFunctionSessionImpl";

    private final IAppFunctionSessionLifecycleCallback mLifecycleCallback;

    private AtomicBoolean mClosed = new AtomicBoolean(false);

    private final DeathRecipient mDeathRecipient = new SessionDeathRecipient(this);

    public AppFunctionSessionImpl(@NonNull IAppFunctionSessionLifecycleCallback lifecycleCallback) {
        mLifecycleCallback = Objects.requireNonNull(lifecycleCallback);
        try {
            mLifecycleCallback.asBinder().linkToDeath(mDeathRecipient, 0);
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to link to death", e);
        }
    }

    @RequiresNoPermission
    @Override
    public void close() {
        if (!android.permission.flags.Flags.appInteractionAccessControlEnabled()) {
            return;
        }
        if (mClosed.getAndSet(true)) {
            return;
        }
        try {
            mLifecycleCallback.asBinder().unlinkToDeath(mDeathRecipient, 0);
        } catch (NoSuchElementException e) {
            Slog.w(TAG, "Failed to unlink to death", e);
        }
        try {
            mLifecycleCallback.onSessionClosed();
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to report session closed", e);
        }
    }

    @RequiresNoPermission
    @Override
    protected void finalize() throws Throwable {
        try {
            // Handle the case when the instance is GCed to prevent DeathRecipient memory leak.
            close();
        } finally {
            super.finalize();
        }
    }

    private static final class SessionDeathRecipient implements DeathRecipient {
        // Using a weak reference inside a static class to avoid memory leak when developer doesn't
        // call close().
        private final WeakReference<AppFunctionSessionImpl> mSessionWeakRef;

        SessionDeathRecipient(AppFunctionSessionImpl session) {
            mSessionWeakRef = new WeakReference<>(session);
        }

        @Override
        public void binderDied() {
            AppFunctionSessionImpl session = mSessionWeakRef.get();
            if (session != null) {
                session.close();
            }
        }
    }
}
