/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.personalcontext;

import android.app.assist.ActivityId;
import android.service.personalcontext.insight.destination.RemoteAutofillDestinationSpec;
import android.view.autofill.AutofillId;

import java.util.UUID;

/**
 * ContextSurface for Remote Autofill (floating suggestions).
 */
public class RemoteAutofillSurface extends ContextSurface {
    private final AutofillId mAutofillId;
    private final ActivityId mActivityId;

    public RemoteAutofillSurface(UUID componentId, AutofillId autofillId, ActivityId activityId) {
        super(componentId, RemoteAutofillDestinationSpec.INSTANCE);
        mAutofillId = autofillId;
        mActivityId = activityId;
    }

    /** Gets the autofill ID. */
    public AutofillId getAutofillId() {
        return mAutofillId;
    }

    /** Gets the activity ID. */
    public ActivityId getActivityId() {
        return mActivityId;
    }
}
