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

package android.app.appfunctions;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;

/** Callback for AppFunctionSession operations. */
@Hide
@FlaggedApi(android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
public interface AppFunctionSessionLifecycleCallback {
    /** Called when the session has been created. */
    void onSessionCreated(@NonNull AppFunctionSession session);

    /** Called when an error occurs during session creation. */
    void onError(@NonNull Exception exception);

    /** Called when the session has been closed. */
    void onSessionClosed();
}
