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

package com.android.server.appinteraction;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.app.IAppInteractionSession;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Slog;
import java.lang.ref.WeakReference;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

// TODO(b/526928327): Implement 1 hour timeout.
public final class AppInteractionSessionServer extends IAppInteractionSession.Stub {
    private static final String TAG = "AppInteractionSessionServer";

    private final AtomicBoolean mClosed = new AtomicBoolean(false);

    private final DeathRecipient mDeathRecipient = new SessionDeathRecipient(this);

    private final IBinder mCallerBinder;

    private AppInteractionSessionServer(@NonNull IBinder callerBinder) {
        mCallerBinder = Objects.requireNonNull(callerBinder);
    }

    @Override
    @RequiresNoPermission
    public void close() {
        if (!mClosed.compareAndSet(false, true)) {
            return;
        }
        try {
            mCallerBinder.unlinkToDeath(mDeathRecipient, 0);
        } catch (NoSuchElementException e) {
            Slog.w(TAG, "Failed to unlink to death", e);
        }
    }

    /**
     * Starts an app interaction session server.
     *
     * @param callerBinder The binder of the caller.
     * @return The app interaction session if successful, null otherwise.
     */
    @Nullable
    public static AppInteractionSessionServer startSession(@NonNull IBinder callerBinder) {
        AppInteractionSessionServer session = new AppInteractionSessionServer(callerBinder);
        try {
            callerBinder.linkToDeath(session.mDeathRecipient, 0);
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to link to death", e);
            return null;
        }
        return session;
    }

    private static final class SessionDeathRecipient implements DeathRecipient {
        // Using a weak reference inside a static class to avoid memory leak when developer doesn't
        // call close().
        private final WeakReference<AppInteractionSessionServer> mSessionWeakRef;

        SessionDeathRecipient(AppInteractionSessionServer session) {
            mSessionWeakRef = new WeakReference<>(session);
        }

        @Override
        public void binderDied() {
            AppInteractionSessionServer session = mSessionWeakRef.get();
            if (session != null) {
                session.close();
            }
        }
    }
}
