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

package com.android.server.autofill.ui;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.IBinder;
import android.service.autofill.AutofillUiService;
import android.service.autofill.FillResponse;
import android.service.autofill.IAutofillUiService;
import android.service.autofill.SaveInfo;
import android.service.autofill.ValueFinder;
import android.view.autofill.AutofillId;

import com.android.internal.infra.ServiceConnector;
import com.android.server.autofill.PresentationStatsEventLogger;
import com.android.server.autofill.SaveEventLogger;

import java.io.PrintWriter;

/**
 * Remote UI presenter that coordinates suggestion and save presentations via Binder IPC
 * to the remote presentation service.
 * Manages the {@link ServiceConnector} lifecycle used to bind the remote UI service.
 */
@Hide
public final class RemoteAutofillUiPresenter implements AutofillUiPresenter {

    private final ServiceConnector<IAutofillUiService> mConnector;

    private final Context mContext;
    // Used by the render methods once implemented.
    private final int mSessionId;
    // Used by the render methods once implemented.
    private final int mUserId;

    // Active session callback, bound per-operation via setCallback()/render methods.
    @Nullable private volatile PresenterCallback mCallback;

    public RemoteAutofillUiPresenter(
            Context context,
            ComponentName uiServiceName,
            int sessionId,
            int userId) {
        mContext = context;
        mSessionId = sessionId;
        mUserId = userId;

        mConnector = new AutofillUiServiceConnector(
                context,
                new Intent(AutofillUiService.SERVICE_ACTION).setComponent(uiServiceName),
                userId);
    }

    @Override
    public void setCallback(@NonNull PresenterCallback callback) {
        mCallback = callback;
    }

    @Override
    public void clearCallback(@NonNull PresenterCallback callback) {
        if (mCallback == callback) {
            mCallback = null;
        }
    }

    @Override
    @NonNull
    public Context getContext() {
        return mContext;
    }

    @Override
    public void showFillDropdown(@NonNull AutofillId focusedId, @NonNull FillResponse response,
            @Nullable String filterText, @Nullable String servicePackageName,
            @NonNull ComponentName componentName, @NonNull CharSequence serviceLabel,
            @NonNull Drawable serviceIcon, @NonNull PresenterCallback callback,
            @NonNull Context context, int sessionId, boolean compatMode,
            int maxInputLengthForAutofill) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public void showFillDialog(@NonNull AutofillId focusedId, @NonNull FillResponse response,
            @Nullable String filterText, @Nullable String servicePackageName,
            @NonNull ComponentName componentName, @Nullable Drawable serviceIcon,
            @NonNull PresenterCallback callback, @NonNull Context context, int sessionId,
            boolean compatMode, @Nullable PresentationStatsEventLogger presentationStatsEventLogger,
            @NonNull Object sessionLock) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public void showSaveUi(@NonNull CharSequence serviceLabel, @NonNull Drawable serviceIcon,
            @Nullable String servicePackageName, @NonNull SaveInfo info,
            @NonNull ValueFinder valueFinder, @NonNull ComponentName componentName,
            @NonNull PresenterCallback callback, @NonNull Context context,
            @NonNull PendingUi pendingSaveUi, boolean isUpdate, boolean compatMode,
            boolean showServiceIcon, @Nullable SaveEventLogger saveEventLogger) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public void showError(int resId, @NonNull PresenterCallback callback) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public void showError(@Nullable CharSequence message, @NonNull PresenterCallback callback) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public void onPendingSaveUi(int operation, @NonNull IBinder token) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public void setDropdownFilterText(@Nullable String filterText,
            @NonNull PresenterCallback callback) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public void hideFillDropdown(@NonNull PresenterCallback callback) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public void hideAllFillUi(@NonNull PresenterCallback callback) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public void hideAllUi(@Nullable PresenterCallback callback) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public void destroyAllUi(@Nullable PendingUi pendingSaveUi,
            @Nullable PresenterCallback callback, boolean notifyClient) {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
    }

    @Override
    public boolean isFillDialogShowing() {
        // TODO(b/516389692): Implement when the remote rendering protocol lands.
        return false;
    }

    @Override
    public void dump(@NonNull PrintWriter pw) {
    }

    /** Binds to the remote autofill UI service, auto-disconnecting after a period of idleness. */
    private static final class AutofillUiServiceConnector
            extends ServiceConnector.Impl<IAutofillUiService> {

        // Auto-unbind the remote UI service after this period of idleness.
        private static final long AUTO_DISCONNECT_TIMEOUT_MS = 5000;

        AutofillUiServiceConnector(
                @NonNull Context context, @NonNull Intent intent, int userId) {
            super(context, intent, Context.BIND_AUTO_CREATE, userId,
                    IAutofillUiService.Stub::asInterface);
        }

        @Override
        protected long getAutoDisconnectTimeoutMs() {
            return AUTO_DISCONNECT_TIMEOUT_MS;
        }
    }
}
