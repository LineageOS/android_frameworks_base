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

import android.annotation.AnyThread;
import android.annotation.BinderThread;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UiThread;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.IBinder;
import android.service.autofill.Dataset;
import android.service.autofill.FillEventHistory;
import android.service.autofill.FillResponse;
import android.service.autofill.SaveInfo;
import android.service.autofill.ValueFinder;
import android.view.KeyEvent;
import android.view.autofill.AutofillId;
import android.view.autofill.IAutofillWindowPresenter;

import com.android.server.autofill.PresentationStatsEventLogger;
import com.android.server.autofill.SaveEventLogger;

import java.io.PrintWriter;

/**
 * Abstraction layer for presenting Autofill suggestions and Save dialogs. Isolates the rendering
 * pipeline (implemented by {@link AutoFillUI}) from the core {@code Session} state machine.
 *
 * <p>User actions and rendering requests are routed back to the session through the
 * {@link PresenterCallback}.
 *
 * <p><b>Threading:</b> the rendering methods below are {@link AnyThread} because the implementation
 * ({@link AutoFillUI}) immediately marshals every request onto the system_server UI thread
 * ({@code android.ui}) via its {@link com.android.server.UiThread} handler; the {@code Session}
 * invokes them from a binder thread (client-driven calls) or the main thread (Autofill service
 * results). The two synchronous state reads, {@link #isFillDialogShowing()} and
 * {@link #dump(PrintWriter)}, are {@link BinderThread}: they run inline on the binder/dump path.
 * Conversely, every {@link PresenterCallback} method is {@link UiThread}, invoked by the presenter
 * from the UI thread.
 */
public interface AutofillUiPresenter {

    /** Binds (or refreshes) the active callback before an operation. */
    @AnyThread
    void setCallback(@NonNull PresenterCallback callback);

    /** Clears the active callback if it matches the given one. */
    @AnyThread
    void clearCallback(@NonNull PresenterCallback callback);

    /** Shows a generic error message from a string resource. */
    @AnyThread
    void showError(int resId, @NonNull PresenterCallback callback);

    /** Shows a generic error message. */
    @AnyThread
    void showError(@Nullable CharSequence message, @NonNull PresenterCallback callback);

    /** Hides the fill UI (dropdown), keeping other UI intact. */
    @AnyThread
    void hideFillDropdown(@NonNull PresenterCallback callback);

    /** Hides all fill UI: the fill UI (dropdown) and the fill dialog. */
    @AnyThread
    void hideAllFillUi(@NonNull PresenterCallback callback);

    /** Filters the fill UI (dropdown) as the user types. */
    @AnyThread
    void setDropdownFilterText(@Nullable String filterText, @NonNull PresenterCallback callback);

    /** Shows the fill UI (dropdown). */
    @AnyThread
    void showFillDropdown(@NonNull AutofillId focusedId, @NonNull FillResponse response,
            @Nullable String filterText, @Nullable String servicePackageName,
            @NonNull ComponentName componentName, @NonNull CharSequence serviceLabel,
            @NonNull Drawable serviceIcon, @NonNull PresenterCallback callback,
            @NonNull Context context, int sessionId, boolean compatMode,
            int maxInputLengthForAutofill);

    /** Shows the Save UI. */
    @AnyThread
    void showSaveUi(@NonNull CharSequence serviceLabel, @NonNull Drawable serviceIcon,
            @Nullable String servicePackageName, @NonNull SaveInfo info,
            @NonNull ValueFinder valueFinder, @NonNull ComponentName componentName,
            @NonNull PresenterCallback callback, @NonNull Context context,
            @NonNull PendingUi pendingSaveUi, boolean isUpdate, boolean compatMode,
            boolean showServiceIcon, @Nullable SaveEventLogger saveEventLogger);

    /** Shows the fill dialog. */
    @AnyThread
    void showFillDialog(@NonNull AutofillId focusedId, @NonNull FillResponse response,
            @Nullable String filterText, @Nullable String servicePackageName,
            @NonNull ComponentName componentName, @Nullable Drawable serviceIcon,
            @NonNull PresenterCallback callback, @NonNull Context context, int sessionId,
            boolean compatMode, @Nullable PresentationStatsEventLogger presentationStatsEventLogger,
            @NonNull Object sessionLock);

    /** Notifies the presenter that a save UI operation is pending (during Intent redirects). */
    @AnyThread
    void onPendingSaveUi(int operation, @NonNull IBinder token);

    /** Hides all active UI components (fill UI and Save UI) without destroying them. */
    @AnyThread
    void hideAllUi(@Nullable PresenterCallback callback);

    /** Destroys all autofill UIs. */
    @AnyThread
    void destroyAllUi(@Nullable PendingUi pendingSaveUi, @Nullable PresenterCallback callback,
            boolean notifyClient);

    /** Checks whether the fill dialog is currently showing. */
    @BinderThread
    boolean isFillDialogShowing();

    /** Returns the {@link Context} this UI presenter renders in. */
    @AnyThread
    @NonNull
    Context getContext();

    /** Dumps the presenter's internal state for debugging. */
    @BinderThread
    void dump(@NonNull PrintWriter pw);

    /**
     * Callback interface to route user actions and rendering requests back to the Session state
     * machine.
     */
    interface PresenterCallback {
        // All methods below are invoked by the presenter (AutoFillUI) on the system_server UI
        // thread (android.ui); hence each is annotated @UiThread.
        /** Called when the user selects a dataset that must be authenticated before filling. */
        @UiThread
        void onAuthenticate(int requestId, int datasetIndex, @NonNull IntentSender intent,
                @Nullable Bundle extras, int uiType);

        /** Called when the user selects a dataset to autofill the current fields. */
        @UiThread
        void onFill(int requestId, int datasetIndex, @NonNull Dataset dataset,
                @FillEventHistory.Event.UiType int uiType);

        /** Called when the user accepts the Save UI (clicks "Save"). */
        @UiThread
        void onSaveTriggered();

        /** Called when the user dismisses or cancels the Save UI. */
        @UiThread
        void onSaveCancelled();

        /**
         * Requests attaching the dropdown fill UI window to the anchored view in the client app.
         */
        @UiThread
        void requestShowFillUi(AutofillId id, int width, int height,
                IAutofillWindowPresenter presenter);

        /** Requests hiding the dropdown fill UI window currently attached to the client app. */
        @UiThread
        void requestHideFillUi(AutofillId id);

        /**
         * Requests hiding the dropdown fill UI because it is being destroyed, forcing the
         * client to hide it even if the anchored view can no longer be resolved. This is a
         * UI-lifecycle event, not a session-lifecycle one.
         */
        @UiThread
        void requestHideFillDropdownWhenDestroyed(AutofillId id);

        /** Requests starting the given intent sender and then finishing the session. */
        @UiThread
        void startIntentSenderAndFinishSession(IntentSender intentSender);

        /** Requests starting a generic intent sender without finishing the session. */
        @UiThread
        void startIntentSender(IntentSender intentSender, Intent intent);

        /** Routes a key event that the remote service did not handle back to the client. */
        @UiThread
        void dispatchUnhandledKey(AutofillId id, KeyEvent keyEvent);

        /** Requests cancelling the active autofill session. */
        @UiThread
        void cancelSession();

        /** Requests showing the software keyboard for the given view. */
        @UiThread
        void requestShowSoftInput(AutofillId id);

        /** Requests falling back from the Fill Dialog to the normal dropdown fill UI. */
        @UiThread
        void requestFallbackFromFillDialog();

        /**
         * Notifies that a UI of the given type was shown to the user with the given dataset count.
         */
        @UiThread
        void onShown(int uiType, int datasetSize);
    }
}
