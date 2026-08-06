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

package android.service.dataleakprevention;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/**
 * Abstract base service for Data Leak Prevention (DLP) helper functionality.
 *
 * <p>Applications providing DLP helper services must extend this class and declare an {@code
 * <intent-filter>} with the {@link #SERVICE_INTERFACE} action.
 */
@Hide
public abstract class DataLeakPreventionHelperService extends Service {

    private static final String TAG = "DLP_HelperService";

    /** The {@link Intent} action that must be declared as handled by the service. */
    public static final String SERVICE_INTERFACE =
            "android.service.dataleakprevention.DataLeakPreventionHelperService";

    private final Handler mHandler = new Handler(Looper.getMainLooper(), null, true);

    private final IDataLeakPreventionHelperService.Stub mBinder =
            new IDataLeakPreventionHelperService.Stub() {
                @Override
                public void computeContentUriContextForLogging(
                        Uri uri, IFileContextForLoggingCallback callback) {
                    if (uri == null || callback == null) {
                        return;
                    }
                    mHandler.post(() -> onComputeContentUriContextForLogging(
                            uri, new FileContextForLoggingCallback(callback)));
                }
            };

    @Nullable
    @Override
    public final IBinder onBind(@Nullable Intent intent) {
        if (intent == null || !SERVICE_INTERFACE.equals(intent.getAction())) {
            Log.w(TAG, "Wrong action or null intent onBind: "
                    + (intent == null ? null : intent.getAction()));
            return null;
        }
        return mBinder;
    }

    /**
     * Asynchronously computes file context metadata (such as hash and MIME type) for a given
     * content URI.
     *
     * @param uri content URI to resolve
     * @param callback callback to notify of file opened, result, or error
     */
    public abstract void onComputeContentUriContextForLogging(
            @NonNull Uri uri, @NonNull FileContextForLoggingCallback callback);
}
