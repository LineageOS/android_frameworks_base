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

package com.android.server.dataleakprevention;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.admin.dataleakprevention.DataLeakPrevention;
import android.content.ClipData;
import android.content.Context;
import com.android.server.SystemService;

/**
 * Central service for handling policy changes, evaluation, reporting for Data Leak
 * Prevention (DLP).
 *
 */
public final class DataLeakPreventionService {
    @SuppressWarnings("UnusedVariable")
    private final Context mContext;

    private final DataLeakPreventionManagerInternal mLocalService =
            new DataLeakPreventionManagerInternalImpl();

    public DataLeakPreventionService(@NonNull Context context) {
        mContext = context;
    }

    private final class DataLeakPreventionManagerInternalImpl
            extends DataLeakPreventionManagerInternal {
        @Override
        public void onDataLeakPreventionPolicyChanged(
                int userId, @NonNull DataLeakPrevention policy) {
            // TODO: Implement policy change handling.
        }

        @Override
        public boolean isDragAndDropAllowed(
                int sourceUid, int targetUid, @Nullable ClipData clipData) {
            // TODO: Implement drag/drop handling.
            return true;
        }
    }

    /**
     * Lifecycle class for the {@link DataLeakPreventionService}.
     */
    public static class Lifecycle extends SystemService {
        private final DataLeakPreventionService mService;

        public Lifecycle(@NonNull Context context) {
            super(context);
            mService = new DataLeakPreventionService(context);
        }

        @Override
        public void onStart() {
            publishLocalService(
                    DataLeakPreventionManagerInternal.class, mService.mLocalService);
        }
    }
}
