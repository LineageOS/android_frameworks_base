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
import android.app.ActivityOptions;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdict;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictAllow;
import android.content.Intent;
import android.os.UserHandle;

import com.android.server.wm.ActivityInterceptorCallback;
import com.android.server.wm.ActivityInterceptorCallback.ActivityInterceptResult;
import com.android.server.wm.ActivityInterceptorCallback.ActivityInterceptorInfo;

import java.util.Objects;

/** Activity interceptor callback for Data Leak Prevention (DLP). */
final class DataLeakPreventionActivityInterceptorCallback implements ActivityInterceptorCallback {

    private final DataLeakPreventionManagerInternal mDataLeakPreventionManagerInternal;

    DataLeakPreventionActivityInterceptorCallback(
            @NonNull DataLeakPreventionManagerInternal dataLeakPreventionManagerInternal) {
        mDataLeakPreventionManagerInternal =
                Objects.requireNonNull(dataLeakPreventionManagerInternal);
    }

    @Nullable
    @Override
    public ActivityInterceptResult onInterceptActivityLaunch(
            @NonNull ActivityInterceptorInfo info) {
        int sourceUserId = UserHandle.getUserId(info.getCallingUid());
        String sourcePackage = info.getCallingPackage();
        int targetUserId = info.getUserId();
        String targetPackage =
                info.getActivityInfo() != null ? info.getActivityInfo().packageName : null;

        DataLeakPreventionVerdict verdict =
                mDataLeakPreventionManagerInternal.checkIntentSharingAction(
                        sourceUserId, sourcePackage, targetUserId, targetPackage, info.getIntent());

        if (verdict instanceof DataLeakPreventionVerdictAllow) {
            return null;
        }

        // TODO: b/519363785 - Replace placeholder redirect activity with actual blocking dialog or
        // redirect.
        return new ActivityInterceptResult(new Intent(), ActivityOptions.makeBasic());
    }
}
