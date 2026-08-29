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
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.os.Binder;
import android.util.Slog;

import com.android.server.autofill.Helper;

/**
 * Static helper utilities for the {@link AutofillUiPresenter}.
 */
@Hide
public final class AutofillUiPresenterHelper {

    private static final String TAG = "AutofillUiPresenterHelper";

    private AutofillUiPresenterHelper() {
    }

    /**
     * Returns the {@link ComponentName} of the autofill UI service to bind to, or {@code null} if
     * no suitable service is available.
     *
     * <p>The preferred service ({@code config_autofillUiService}) is tried first, falling back to
     * {@code config_fallbackAutofillUiService} if the preferred one is unavailable.
     */
    @Nullable
    public static ComponentName getAutofillUiServiceNameIfAvailable(@NonNull Context context) {
        final Resources res = context.getResources();

        final String preferred =
                res.getString(com.android.internal.R.string.config_autofillUiService);
        ComponentName componentName = getComponentIfAvailable(context, preferred);
        if (componentName != null) {
            if (Helper.sDebug) {
                Slog.d(TAG, "Using preferred autofill UI service: " + componentName);
            }
            return componentName;
        }

        final String fallback =
                res.getString(com.android.internal.R.string.config_fallbackAutofillUiService);
        componentName = getComponentIfAvailable(context, fallback);
        if (componentName != null) {
            if (Helper.sDebug) {
                Slog.d(TAG, "Using fallback autofill UI service: " + componentName);
            }
            return componentName;
        }

        Slog.i(TAG, "No autofill UI service configured");
        return null;
    }

    @Nullable
    private static ComponentName getComponentIfAvailable(@NonNull Context context,
            @NonNull String compName) {
        if (compName.trim().isEmpty()) {
            return null;
        }
        try {
            final ComponentName component = ComponentName.unflattenFromString(compName);
            if (component == null) {
                Slog.w(TAG, "Invalid autofill UI service in config: " + compName);
                return null;
            }
            if (isComponentAvailable(context, component)) {
                return component;
            }
        } catch (Exception e) {
            Slog.e(TAG, "Error resolving autofill UI service: " + compName, e);
        }
        return null;
    }

    private static boolean isComponentAvailable(@NonNull Context context,
            @NonNull ComponentName component) {
        final PackageManager pm = context.getPackageManager();
        final long token = Binder.clearCallingIdentity();
        try {
            final ServiceInfo info =
                    pm.getServiceInfo(component, PackageManager.MATCH_SYSTEM_ONLY);
            if (!info.exported) {
                Slog.w(TAG, "Autofill UI service not exported: " + component);
                return false;
            }

            // TODO(b/503626198): Once the signature-level
            // android.permission.BIND_AUTOFILL_UI_SERVICE permission is declared (in a
            // follow-up CL), reject any service that is not guarded by it, e.g.:
            //   if (!Manifest.permission.BIND_AUTOFILL_UI_SERVICE.equals(info.permission)) {
            //       return false;
            //   }

            final int state = pm.getComponentEnabledSetting(component);
            if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER) {
                Slog.w(TAG, "Autofill UI service disabled: " + component);
                return false;
            }
            if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                return info.enabled;
            }
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            Slog.w(TAG, "Autofill UI service not found: " + component);
            return false;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }
}
