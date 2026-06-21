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

package com.android.server.am;

import static com.google.common.truth.Truth.assertThat;

import android.app.ActivityManager;
import android.app.ActivityManager.ProcessState;
import android.app.UidObserver;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * This class stands in for the UidObserver framework in ActivityManagerService.  It knows
 * about a set of TestApps; if one of the TestApps changes its proc state, the group is notified,
 * and the group may notify any registered UidObservers.
 */
class TestGroup extends LimiterTarget {

    static final String TAG = "MemoryLimiterTest";

    // The global list of TestGroups, indexed by uid.  This ensures that there is a single TestGroup
    // for each uid.  The list is cleared by reset().
    private static HashMap<Integer, TestGroup> sGroups = new HashMap<>();

    // The global list of UidObservers.  This list is cleared by reset().
    private static final ArrayList<UidObserver> sObservers = new ArrayList<>();

    // The set of TestApps that live inside this group.
    final ArrayList<TestApp> mApps = new ArrayList<>();

    // The last process state of this group.
    @ProcessState int mState = ActivityManager.MAX_PROCESS_STATE;

    // The sequence number of the next state change for this uid.
    int mSeqNum = 0;

    private TestGroup(int uid) {
        super(uid);
        sGroups.put(uid, this);
    }

    // Return the TestGroup for the uid.  One is created if it does not already exist.
    static TestGroup getTestGroup(int uid) {
        TestGroup result = sGroups.get(uid);
        if (result == null) {
            result = new TestGroup(uid);
        }
        return result;
    }

    // Add or remove a TestApp.  The app must not already be registered in the group.
    void add(TestApp app) {
        assertThat(mApps.contains(app)).isFalse();
        mApps.add(app);
    }

    // Conditionally change the process state.  This simply computes the new state over all known
    // processes.  It may not be very efficient but this is test code.
    void onProcStateChange() {
        @ProcessState int newState = ActivityManager.MAX_PROCESS_STATE;
        for (TestApp app : mApps) {
            int appState = app.getProcState();
            Log.i(TAG, String.format("comparing app state %d to new state %d", appState, newState));
            newState = Math.min(newState, appState);
        }
        if (newState != mState) {
            Log.i(TAG, String.format("notifying uid observers of state change %d -> %d",
                            mState, newState));
            mState = newState;
            for (UidObserver o : sObservers) {
                o.onUidStateChanged(mUid, mState, mSeqNum, 0);
            }
            mSeqNum++;
        } else {
            Log.i(TAG, "no state change");
        }
    }

    // Register a UidObserver to be notified when the process state change occurs.
    static void registerUidObserver(UidObserver o) {
        Log.i(TAG, "registered observer");
        sObservers.add(o);
    }

    // Unregister a UidObserver.  It's not clear if this is really important for testing, but the
    // hook exists and by coding this now, its absence won't cause a problem if it is needed in
    // the future.
    static void unRegisterUidObserver(UidObserver o) {
        sObservers.remove(o);
    }

    // Clear the global lists.
    static void reset() {
        sGroups.clear();
        sObservers.clear();
    }
}
