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

package com.android.server.content;

import android.app.ActivityManager;
import android.app.ActivityManager.ProcessState;
import android.app.ActivityManagerInternal;
import android.content.ContentResolver;
import android.database.IContentObserver;
import android.net.Uri;
import android.os.RemoteException;
import android.text.format.DateUtils;
import android.util.ArrayMap;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Collection of detected change notifications that should be delivered.
 * <p>
 * To help reduce Binder transaction overhead, this class clusters together
 * multiple {@link Uri} where all other arguments are identical.
 * <p>
 * <b>Note:</b> This class is <i>not</i> thread-safe. It is designed to be used
 * as a short-lived, thread-confined local helper object per notification dispatch
 * call (e.g. inside {@code ContentService.notifyChange()}). If an instance is shared
 * across threads, callers must provide external synchronization.
 */
@VisibleForTesting
public class ContentObserverCollector {
    private static volatile long sBackgroundObserverDelay = 10 * DateUtils.SECOND_IN_MILLIS;

    private final ArrayMap<Key, List<Uri>> mCollected = new ArrayMap<>();

    private static class Key {
        final IContentObserver mObserver;
        final int mUid;
        final boolean mSelfChange;
        final int mFlags;
        final int mUserId;

        Key(IContentObserver observer, int uid, boolean selfChange, int flags, int userId) {
            mObserver = observer;
            mUid = uid;
            mSelfChange = selfChange;
            mFlags = flags;
            mUserId = userId;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) {
                return false;
            }
            final Key other = (Key) o;
            return Objects.equals(mObserver, other.mObserver)
                    && (mUid == other.mUid)
                    && (mSelfChange == other.mSelfChange)
                    && (mFlags == other.mFlags)
                    && (mUserId == other.mUserId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mObserver, mUid, mSelfChange, mFlags, mUserId);
        }
    }

    /**
     * Collects a change notification event to be dispatched.
     */
    public void collect(IContentObserver observer, int uid, boolean selfChange, Uri uri,
            int flags, int userId) {
        final Key key = new Key(observer, uid, selfChange, flags, userId);
        List<Uri> value = mCollected.get(key);
        if (value == null) {
            value = new ArrayList<>();
            mCollected.put(key, value);
        }
        value.add(uri);
    }

    /**
     * Returns the number of collected observer entries.
     */
    public int getObserverCount() {
        return mCollected.size();
    }

    /**
     * Dispatches all collected change notifications to their observers.
     */
    public void dispatch() {
        for (int i = 0; i < mCollected.size(); i++) {
            final Key key = mCollected.keyAt(i);
            final List<Uri> value = mCollected.valueAt(i);

            // Immediately dispatch notifications to foreground apps that
            // are important to the user; all other background observers are
            // delayed to avoid stampeding
            final boolean noDelay = (key.mFlags & ContentResolver.NOTIFY_NO_DELAY) != 0;
            @ProcessState final int procState = LocalServices.getService(
                            ActivityManagerInternal.class)
                    .getUidProcessState(key.mUid);
            if (procState <= ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND || noDelay) {
                try {
                    key.mObserver.onChangeEtc(key.mSelfChange,
                            value.toArray(new Uri[value.size()]), key.mFlags, key.mUserId);
                } catch (RemoteException ignored) {
                }
            } else {
                final Runnable task = () -> {
                    try {
                        key.mObserver.onChangeEtc(key.mSelfChange,
                                value.toArray(new Uri[value.size()]), key.mFlags, key.mUserId);
                    } catch (RemoteException ignored) {
                    }
                };
                BackgroundThread.getHandler().postDelayed(task, sBackgroundObserverDelay);
            }
        }
    }

    /**
     * Sets the delay for background observer dispatches for testing purposes.
     */
    @VisibleForTesting
    static void setBackgroundObserverDelayForTesting(long delayMs) {
        sBackgroundObserverDelay = delayMs;
    }
}
