/*
 * Copyright (C) 2017 The Android Open Source Project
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

package android.companion;

import android.companion.AssociationInfo;
import android.companion.ActionRequest;
import android.companion.DevicePresenceEvent;
import android.content.IntentSender;
import android.os.ParcelUuid;

/** @hide */
oneway interface ICompanionDeviceService {
    void onDeviceAppeared(in AssociationInfo associationInfo);
    void onDeviceDisappeared(in AssociationInfo associationInfo);
    void onDevicePresenceEvent(in DevicePresenceEvent event);
    void onActionRequested(in AssociationInfo associationInfo, in ActionRequest request);
    void onTrustPairingResponsePending(in AssociationInfo associationInfo,
        in IntentSender intentSender);
    void onDeviceTrusted(in AssociationInfo associationInfo);
    void onTrustPairingCanceledFromRemote(in AssociationInfo associationInfo,
        in IntentSender cancelIntentSender);
    void onTrustPairingFailure(in AssociationInfo associationInfo, int errorCode);
}
