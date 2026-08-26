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

package android.app.admin.dataleakprevention;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.RequiresPermission;
import android.annotation.SystemApi;
import android.annotation.SystemService;
import android.annotation.UserHandleAware;
import android.content.Context;
import android.os.IpcDataCache;
import android.os.RemoteException;
import android.print.PrintJobInfo;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import com.android.internal.util.Preconditions;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/** Client-facing manager class for interacting with the Data Leak Prevention (DLP) framework. */
@SystemApi
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@SystemService(Context.DATA_LEAK_PREVENTION_SERVICE)
@RavenwoodKeepWholeClass
public final class DataLeakPreventionManager {
    private static final String TAG = "DataLeakPreventionManager";
    private static final String IS_DLP_ENABLED_API = "isDataLeakPreventionEnabled";

    /**
     * UI handling modes for Data Leak Prevention checks.
     *
     * <p>Defines how UI is presented when evaluating content URI accesses and operations:
     *
     * <ul>
     *   <li>{@link #UI_HANDLING_MODE_SYSTEM_OWNED}: The OS triggers and manages displaying the UI
     *       on behalf of the client.
     *   <li>{@link #UI_HANDLING_MODE_CALLER_OWNED}: The OS suppresses its UI and delegates UI
     *       responsibility to the caller, providing relevant context in the returned verdict so the
     *       caller can display custom UI or aggregate results.
     *   <li>{@link #UI_HANDLING_MODE_SILENT}: The OS suppresses its UI and will not provide
     *       UI-related context in the returned verdict, intended for silent or headless execution.
     * </ul>
     */
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({UI_HANDLING_MODE_SILENT, UI_HANDLING_MODE_SYSTEM_OWNED, UI_HANDLING_MODE_CALLER_OWNED})
    public @interface UiHandlingMode {}

    /**
     * Suppresses all UI.
     *
     * <p>When specified, the system will not show any UI for this operation regardless of the
     * evaluated verdict. Unlike {@link #UI_HANDLING_MODE_CALLER_OWNED}, the system will not provide
     * UI-related context in the returned verdict for displaying UI. This is intended for silent,
     * headless, or background operations where no UI should be displayed.
     */
    public static final int UI_HANDLING_MODE_SILENT = 0;

    /**
     * The OS handles displaying the UI.
     *
     * <p>When specified, the system service triggers and manages displaying the appropriate UI on
     * behalf of the client (for example, showing a dialog when an operation is blocked).
     */
    public static final int UI_HANDLING_MODE_SYSTEM_OWNED = 1;

    /**
     * The calling application handles displaying the UI.
     *
     * <p>When specified, the system service will not display UI on behalf of the client. Instead,
     * the caller is responsible for handling and displaying any necessary UI to the user based on
     * the returned verdict (for example, displaying a custom in-app error message or aggregating
     * multiple blocked items into a single consolidated dialog during bulk file operations). Unlike
     * {@link #UI_HANDLING_MODE_SILENT}, the system may provide UI-related context in the returned
     * verdict to assist the caller in presenting the UI.
     */
    public static final int UI_HANDLING_MODE_CALLER_OWNED = 2;

    private final IDataLeakPreventionManager mService;
    private final Context mContext;
    private final IpcDataCache<Integer, Boolean> mIsDataLeakPreventionEnabledCache =
            new IpcDataCache<>(
                    /* maxEntries= */ 1,
                    IpcDataCache.MODULE_SYSTEM,
                    IS_DLP_ENABLED_API,
                    IS_DLP_ENABLED_API,
                    new IpcDataCache.QueryHandler<Integer, Boolean>() {
                        @Override
                        public Boolean apply(Integer userId) {
                            try {
                                return mService.isDataLeakPreventionEnabledForUser(userId);
                            } catch (RemoteException e) {
                                throw e.rethrowFromSystemServer();
                            }
                        }
                    });

    /** Invalidates the IPC Data caches. */
    @Hide
    public static void invalidateBinderCaches() {
        IpcDataCache.invalidateCache(IpcDataCache.MODULE_SYSTEM, IS_DLP_ENABLED_API);
    }

    @Hide
    public DataLeakPreventionManager(Context context, IDataLeakPreventionManager service) {
        mContext = context;
        mService = service;
    }

    /**
     * Returns whether Data Leak Prevention (DLP) is enabled for the current context user.
     *
     * <p>This is a lightweight check with client IPC data cache enabled, it's suitable for
     * performance-sensitive paths to determine whether full DLP check is needed or not.
     *
     * @return {@code true} if DLP is enabled for the user, false otherwise.
     */
    @RequiresPermission(android.Manifest.permission.CHECK_DATA_LEAK_PREVENTION)
    @UserHandleAware
    public boolean isDataLeakPreventionEnabled() {
        return mIsDataLeakPreventionEnabledCache.query(mContext.getUser().getIdentifier());
    }

    /**
     * Evaluates whether a specific app (as identified by uid in params) can access the content URI
     * specified in the params.
     *
     * @param params Parameters for the content URI access.
     * @param uiHandlingMode The UI handling mode for this content URI access. One of {@link
     *     #UI_HANDLING_MODE_SILENT}, {@link #UI_HANDLING_MODE_SYSTEM_OWNED}, or {@link
     *     #UI_HANDLING_MODE_CALLER_OWNED}.
     * @return The DataLeakPreventionVerdict.
     */
    @RequiresPermission(android.Manifest.permission.CHECK_DATA_LEAK_PREVENTION)
    @NonNull
    public DataLeakPreventionVerdict checkContentUriAccess(
            @NonNull CheckContentUriAccessParams params, @UiHandlingMode int uiHandlingMode) {
        validateUiHandlingMode(uiHandlingMode);
        Objects.requireNonNull(params, "params must not be null");
        try {
            return mService.checkContentUriAccess(params, uiHandlingMode).getVerdict();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Evaluates whether a content URI operation (e.g., copy/move) is allowed between source URI and
     * destination URI as specified in the params.
     *
     * @param params Parameters for the content URI operation.
     * @param uiHandlingMode The UI handling mode for this content URI operation. One of {@link
     *     #UI_HANDLING_MODE_SILENT}, {@link #UI_HANDLING_MODE_SYSTEM_OWNED}, or {@link
     *     #UI_HANDLING_MODE_CALLER_OWNED}.
     * @return The DataLeakPreventionVerdict.
     */
    @RequiresPermission(android.Manifest.permission.CHECK_DATA_LEAK_PREVENTION)
    @NonNull
    public DataLeakPreventionVerdict checkContentUriOperation(
            @NonNull CheckContentUriOperationParams params, @UiHandlingMode int uiHandlingMode) {
        validateUiHandlingMode(uiHandlingMode);
        Objects.requireNonNull(params, "params must not be null");
        try {
            return mService.checkContentUriOperation(params, uiHandlingMode).getVerdict();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Checks whether a printing action is allowed by Data Leak Prevention policy for the current
     * context user.
     *
     * @param info The {@link PrintJobInfo} containing details about the print job.
     * @return The {@link DataLeakPreventionVerdict}.
     */
    @RequiresPermission(android.Manifest.permission.CHECK_DATA_LEAK_PREVENTION)
    @UserHandleAware
    @NonNull
    public DataLeakPreventionVerdict checkPrintingAction(@NonNull PrintJobInfo info) {
        Objects.requireNonNull(info, "info must not be null");
        try {
            return mService.checkPrintingAction(mContext.getUserId(), info).getVerdict();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    @Hide
    public static void validateUiHandlingMode(int uiHandlingMode) {
        Preconditions.checkArgument(
                uiHandlingMode == UI_HANDLING_MODE_SILENT
                        || uiHandlingMode == UI_HANDLING_MODE_SYSTEM_OWNED
                        || uiHandlingMode == UI_HANDLING_MODE_CALLER_OWNED,
                "Invalid uiHandlingMode: %s",
                uiHandlingMode);
    }
}
