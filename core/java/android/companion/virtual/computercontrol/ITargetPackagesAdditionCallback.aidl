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

package android.companion.virtual.computercontrol;

import android.content.IntentSender;

/**
 * Callback for target packages addition operation.
 *
 * @hide
 */
oneway interface ITargetPackagesAdditionCallback {

    /**
     * Called when the target packages addition request needs to be approved by the user.
     *
     * @param intentSender an IntentSender which applications should use to launch
     *   the UI for the user to allow the addition.
     */
    void onTargetPackagesAdditionPending(in IntentSender intentSender);

    /** Called when the target packages have been successfully added. */
    void onTargetPackagesAdditionSuccess();

    /**
     * Called when the operation failed.
     *
     * @param errorCode the reason for failure.
     */
    void onTargetPackagesAdditionFailure(int errorCode);
}
