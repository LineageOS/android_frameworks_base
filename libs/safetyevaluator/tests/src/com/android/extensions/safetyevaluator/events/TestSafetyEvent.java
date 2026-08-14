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

package com.android.extensions.safetyevaluator.events;

import androidx.annotation.NonNull;

import java.util.concurrent.atomic.AtomicBoolean;

/** Test double for {@link SafetyEvent} used in unit and host-side Ravenwood tests. */
public class TestSafetyEvent extends SafetyEvent {

    private final AtomicBoolean mClosed = new AtomicBoolean(false);

    public TestSafetyEvent(@NonNull String eventId, int flags) {
        super(eventId, System.currentTimeMillis() * 1000000L, EVENT_TYPE_UNSPECIFIED, flags);
    }

    public TestSafetyEvent() {
        this("test_event", FLAG_NONE);
    }

    /** Returns whether {@link #close()} has been invoked on this test event. */
    public boolean isClosed() {
        return mClosed.get();
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void close() {
        mClosed.set(true);
    }
}
