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

package android.app;

import android.content.Intent;
import android.app.ReceiverInfo;
import android.content.IIntentReceiver;
import android.os.Bundle;

/**
 * Data representing a self-broadcast to be executed on the client side.
 * @hide
 */
parcelable SelfBroadcastData {
    Intent intent;
    List<ReceiverInfo> receivers;
    boolean ordered;
    int resultCode;
    String resultData;
    Bundle resultExtras;
    IIntentReceiver resultTo;
    int userId;
    /**
     * Unique cookie used to correlate server-side redirection and client-side execution
     * in traces. Populated with the hash code of the BroadcastRecord on the server side
     * and used as the Atrace cookie on the client side.
     */
    int traceCookie;
}
