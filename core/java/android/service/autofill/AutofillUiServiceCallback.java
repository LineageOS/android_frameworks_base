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

package android.service.autofill;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;

/**
 * Callback wrapper to communicate responses and UI events from the Autofill UI service
 * back to the system server.
 */
@Hide
@FlaggedApi(Flags.FLAG_AUTOFILL_UI_DECOUPLING)
public final class AutofillUiServiceCallback {
    private final IAutofillUiServiceCallback mCallback;

    AutofillUiServiceCallback(@NonNull IAutofillUiServiceCallback callback) {
        mCallback = callback;
    }

}
