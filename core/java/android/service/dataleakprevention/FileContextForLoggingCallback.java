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
import android.os.RemoteException;

import java.util.Objects;

/** Callback for Data Leak Prevention (DLP) file context resolution. */
@Hide
public final class FileContextForLoggingCallback {
    private final IFileContextForLoggingCallback mCallback;

    /** @hide */
    public FileContextForLoggingCallback(@NonNull IFileContextForLoggingCallback callback) {
        mCallback = Objects.requireNonNull(callback, "callback cannot be null");
    }

    /** Called when the target file has been opened successfully. */
    public void onFileOpened() {
        try {
            mCallback.onFileOpened();
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /**
     * Called when file context resolution completes successfully.
     *
     * @param result file context metadata including content hash and MIME type
     */
    public void onResult(@NonNull FileContextForLoggingResult result) {
        Objects.requireNonNull(result, "result cannot be null");
        try {
            mCallback.onResult(result);
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }

    /**
     * Called when file context resolution fails.
     *
     * @param error error details describing the failure reason
     */
    public void onError(@NonNull FileContextForLoggingError error) {
        Objects.requireNonNull(error, "error cannot be null");
        try {
            mCallback.onError(error);
        } catch (RemoteException e) {
            e.rethrowFromSystemServer();
        }
    }
}
