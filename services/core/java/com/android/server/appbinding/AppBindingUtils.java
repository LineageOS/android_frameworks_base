/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.server.appbinding;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Intent;
import android.content.pm.IPackageManager;
import android.content.pm.ParceledListSlice;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.RemoteException;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Utility class to find a persistent bound service within an app.
 */
public class AppBindingUtils {
    private static final String TAG = "AppBindingUtils";
    private AppBindingUtils() {
    }

    @Nullable
    public static ServiceInfo findService(
            @NonNull String packageName,
            int userId,
            String serviceAction,
            String servicePermission,
            Class<?> serviceClassForLogging,
            IPackageManager ipm,
            StringBuilder errorMessage) {
        return findService(
                packageName,
                userId,
                serviceAction,
                servicePermission,
                serviceClassForLogging,
                ipm,
                errorMessage,
                false);
    }

    /**
     * Finds the unique service matching the criteria described in {@link #findServicesInternal}.
     *
     * @return the service if exactly one is found; returns {@code null} if no matching service is
     *     found, if multiple services match, or if the found service is not protected with the
     *     permission {@code servicePermission}
     */
    @Nullable
    public static ServiceInfo findService(
            @NonNull String packageName,
            int userId,
            String serviceAction,
            String servicePermission,
            Class<?> serviceClassForLogging,
            IPackageManager ipm,
            StringBuilder errorMessage,
            boolean requiresPcc) {
        final List<ServiceInfo> services =
                findServicesInternal(
                        packageName,
                        userId,
                        serviceAction,
                        ipm,
                        requiresPcc);
        final String simpleClassName = serviceClassForLogging.getSimpleName();
        errorMessage.setLength(0);

        if (services.isEmpty()) {
            errorMessage.append("Service with ").append(serviceAction).append(" not found.");
            return null;
        }

        if (services.size() > 1) {
            errorMessage.append("More than one ")
                    .append(simpleClassName)
                    .append("'s found in package ")
                    .append(packageName)
                    .append(".  They'll all be ignored.");
            Log.e(TAG, errorMessage.toString());
            return null;
        }

        final ServiceInfo service = services.get(0);
        if (!servicePermission.equals(service.permission)) {
            errorMessage.append(simpleClassName)
                    .append(" ")
                    .append(service.getComponentName().flattenToShortString())
                    .append(" must be protected with ")
                    .append(servicePermission)
                    .append(".");
            Log.e(TAG, errorMessage.toString());
            return null;
        }
        return service;
    }

    /**
     * Finds all services in the package {@code packageName} that match the given action and PCC
     * requirement. If PCC is required, returns PCC-flagged services only. Otherwise, prioritizes
     * standard services or falls back to sandboxed ones if they are the only options available.
     *
     * @return a list of matching services, or an empty list if no matches are found
     */
    @NonNull
    private static List<ServiceInfo> findServicesInternal(
            @NonNull String packageName,
            int userId,
            String serviceAction,
            IPackageManager ipm,
            boolean requiresPcc) {
        final Intent intent = new Intent(serviceAction);
        intent.setPackage(packageName);

        try {
            final ParceledListSlice<ResolveInfo> pls =
                    ipm.queryIntentServices(intent, null, /* flags= */ 0, userId);
            if (pls == null || pls.getList().isEmpty()) {
                return Collections.emptyList();
            }

            final List<ServiceInfo> pccServices = new ArrayList<>();
            final List<ServiceInfo> nonPccServices = new ArrayList<>();

            for (ResolveInfo ri : pls.getList()) {
                final ServiceInfo si = ri.serviceInfo;
                if ((si.flags & ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX) != 0) {
                    pccServices.add(si);
                } else {
                    nonPccServices.add(si);
                }
            }

            if (requiresPcc || nonPccServices.isEmpty()) {
                return Collections.unmodifiableList(pccServices);
            } else {
                return Collections.unmodifiableList(nonPccServices);
            }
        } catch (RemoteException e) {
            // Shouldn't happen
        }
        return Collections.emptyList();
    }
}
