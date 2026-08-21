/*
 * Copyright (C) 2006 The Android Open Source Project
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

import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.platform.test.ravenwood.RavenwoodExperimentalApiChecker.onExperimentalApiCalledAutoDetectMethod;

import android.content.Context;
import android.content.IContentProvider;
import android.content.Intent;
import android.os.Bundle;
import android.os.FileUtils;
import android.os.SystemProperties;
import android.os.UserManager.ContextIssueType;
import android.platform.test.ravenwood.RavenwoodExperimentalApiChecker;
import android.view.Display;

import java.io.File;

public class ContextImpl_ravenwood {
    private static final String TAG = "ContextImpl_ravenwood";

    private static final String IS_SYSTEM_OR_SYSUI_PROP =
            "ravenwood.android.app.ContextImpl.isSystemOrSystemUI";

    static boolean isSystemOrSystemUI(Context context) {
        return SystemProperties.getBoolean(IS_SYSTEM_OR_SYSUI_PROP, false);
    }

    /**
     * Implements {@link Context#getDisplayNoVerify()}.
     *
     * It's exposed as an exp-API, but unlike others, it returns null even if exp-APIs are
     * disabled, just like @RavenwoodIgnore.
     */
    static Display getDisplayNoVerify(ContextImpl context) {
        if (RavenwoodExperimentalApiChecker.isExperimentalApiEnabled()) {
            return context.getDisplayNoVerifyInner();
        }
        return null;
    }

    static int checkPermission(ContextImpl ctx, String permission, int pid, int uid) {
        return PERMISSION_DENIED;
    }

    static File ensurePrivateDirExists(ContextImpl ctx, File file, int mode, int gid,
            String xattr, @ContextIssueType int issueType) {
        if (!file.exists()) {
            final String path = file.getAbsolutePath();
            file.mkdirs();

            // setPermissions() may fail and return an error status, but we just ignore
            // it just like the real method ignores exceptions.
            // setPermissions() does a log though.
            FileUtils.setPermissions(path, mode, -1, -1);
        }
        return file;
    }

    static File ensurePrivateDirExists(ContextImpl ctx, File file, int mode, int gid,
            String xattr, @ContextIssueType int issueType, boolean logIssues) {
        return ensurePrivateDirExists(ctx, file, mode, gid, xattr, issueType);
    }

    /**
     * Handle {@link Context#startActivity} as experimental. Note it's missing some (or probably
     * more like "a lot") of stuff done by the original API -- e.g. there's no
     * `FLAG_ACTIVITY_NEW_TASK` check, etc.
     */
    static void startActivity(ContextImpl ctx, Intent intent) {
        onExperimentalApiCalledAutoDetectMethod();
        startActivity(ctx, intent, null);
    }

    /** See the javadoc on {@link #startActivity(ContextImpl, Intent)}   */
    static void startActivity(ContextImpl ctx, Intent intent, Bundle options) {
        onExperimentalApiCalledAutoDetectMethod();
        Instrumentation_ravenwood.startActivitySyncInner(intent, options);
    }

    public static class ContentResolver {

        static IContentProvider acquireProvider(
                ContextImpl.ApplicationContentResolver self, Context context, String auth) {
            return RavenwoodAppDriver.getInstance().getProvider(context, auth);
        }

        static IContentProvider acquireExistingProvider(
                ContextImpl.ApplicationContentResolver self, Context context, String auth) {
            return acquireProvider(self, context, auth);
        }

        static IContentProvider acquireUnstableProvider(
                ContextImpl.ApplicationContentResolver self, Context context, String auth) {
            return acquireProvider(self, context, auth);
        }
    }
}
