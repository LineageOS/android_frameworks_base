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

package com.android.server.trust.crossdevice.primary;

import android.annotation.NonNull;
import android.annotation.RequiresFlag;
import android.companion.AssociationInfo;
import android.security.Flags;
import android.service.trust.GrantTrustResult;
import android.service.trust.TrustAgentService;
import android.util.Log;

import com.android.server.trust.crossdevice.primary.messages.CrossDeviceTrustMessage;

import java.util.List;

/**
 * Implementation of TrustAgentService, handles unlock events, such as user trying to unlock, or
 * user requesting unlock, etc.
 */
@RequiresFlag(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
public class CrossDeviceTrustAgentService extends TrustAgentService
        implements SystemDataTransportMessenger.Listener<CrossDeviceTrustMessage> {
    private static final String TAG = "CDT_agent";

    private CrossDeviceTrustMessenger mMessenger;

    // TODO(b/541433098): Remove this once the unlock conditions are implemented.
    private static final boolean DEBUG_ENABLE_TRUST = false;

    @Override
    public void onCreate() {
        super.onCreate();

        Log.i(TAG, "onCreate");
        mMessenger = new CrossDeviceTrustMessenger(this);
        mMessenger.addListener(this);
        setManagingTrust(true);
        bootstrapTrust();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
    }

    private void bootstrapTrust() {
        if (DEBUG_ENABLE_TRUST) {
            // TODO - b/543059082: Make sure the user visible message is translated
            super.grantTrust(
                    /* message= */ "Cross-device Trust Agent bootstrap",
                    /* durationMs= */ 0L,
                    FLAG_GRANT_TRUST_TEMPORARY_AND_RENEWABLE | FLAG_GRANT_TRUST_DISPLAY_MESSAGE,
                    this::onGrantTrustResult);
        }
    }

    private void onGrantTrustResult(GrantTrustResult grantTrustResult) {
        // TODO(b/541435386): Tell AD to show a notification if successfully granted trust.
    }

    @Override
    public void onDeviceLocked() {
        super.onDeviceLocked();
        // TODO(b/541432470): Checks for relocking.
    }

    @Override
    public void onDeviceUnlocked() {
        super.onDeviceUnlocked();
        // TODO(b/541432470): Checks for relocking.
    }

    @Override
    public void onUserMayRequestUnlock() {
        if (DEBUG_ENABLE_TRUST) {
            // TODO - b/543059082: Make sure the user visible message is translated
            super.grantTrust(
                    /* message= */ "CDT onUserMayRequestUnlock",
                    /* durationMs= */ 0L,
                    FLAG_GRANT_TRUST_TEMPORARY_AND_RENEWABLE | FLAG_GRANT_TRUST_DISPLAY_MESSAGE,
                    this::onGrantTrustResult);
        }
    }

    @Override
    public void onUserRequestedUnlock(boolean dismissKeyguard) {
        if (DEBUG_ENABLE_TRUST) {
            // TODO - b/543059082: Make sure the user visible message is translated
            super.grantTrust(
                    /* message= */ "CDT onUserRequestedUnlock",
                    /* durationMs= */ 0L,
                    FLAG_GRANT_TRUST_TEMPORARY_AND_RENEWABLE | FLAG_GRANT_TRUST_DISPLAY_MESSAGE,
                    this::onGrantTrustResult);
        }
    }

    @Override
    public void onAssociationsChanged(List<AssociationInfo> associationInfos) {
        Log.i(
                TAG,
                "onAssociationsChanged (paired and in range) received "
                        + associationInfos.size()
                        + " connections.");
        for (AssociationInfo info : associationInfos) {
            Log.i(
                    TAG,
                    "Paired Device: "
                            + info.getDeviceMacAddress()
                            + ", Name: "
                            + info.getDisplayName());
        }
    }

    @Override
    public void onTransportsChanged(List<AssociationInfo> associationInfos) {
        Log.i(
                TAG,
                "onTransportsChanged (active connection) received "
                        + associationInfos.size()
                        + " connections.");
        for (AssociationInfo info : associationInfos) {
            Log.i(
                    TAG,
                    "Nearby Device: "
                            + info.getDeviceMacAddress()
                            + ", Name: "
                            + info.getDisplayName());
        }
    }

    @Override
    public void onMessageReceived(
            int associationId, @NonNull CrossDeviceTrustMessage message) {
        Log.i(TAG, "onMessageReceived from association: " + associationId);
    }
}
