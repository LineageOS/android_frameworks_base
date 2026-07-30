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

package com.android.server.appfunctions;

import android.annotation.NonNull;
import android.app.appfunctions.AppFunctionService;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.SigningDetails;
import android.os.UserHandle;
import android.util.ArraySet;
import android.util.Slog;

import com.android.server.LocalServices;
import com.android.server.pm.pkg.PackageStateInternal;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public class PackageUtilsImpl implements PackageUtils {
    private static final String TAG = "PackageUtilsImpl";

    private static final String APP_FUNCTION_V2_XML_PROPERTY_NAME = "android.app.appfunctions.v2";
    private static final String APP_FUNCTION_V1_XML_PROPERTY_NAME = "android.app.appfunctions";

    private final Context mContext;
    private final PackageManagerInternal mPmInternal;

    public PackageUtilsImpl(@NonNull Context context) {
        mContext = context;
        mPmInternal = LocalServices.getService(PackageManagerInternal.class);
    }

    @Override
    public boolean isPrivilegedOrKnownSigner(@NonNull String packageName) {
        if (mPmInternal == null) {
            return false;
        }
        PackageStateInternal pkgState = mPmInternal.getPackageStateInternal(packageName);
        if (pkgState == null) {
            return false;
        }
        return pkgState.isPrivileged() || isKnownSigner(pkgState);
    }

    private boolean isKnownSigner(@NonNull PackageStateInternal pkgState) {
        String[] knownSigners =
                mContext.getResources()
                        .getStringArray(
                                com.android.internal.R.array
                                        .config_executeAppFunctionsKnownSigners);
        if (knownSigners == null || knownSigners.length == 0) {
            return false;
        }

        Set<String> knownSignerSet = new ArraySet<>(knownSigners.length);
        for (String signer : knownSigners) {
            knownSignerSet.add(signer.toUpperCase(Locale.US));
        }

        SigningDetails signingDetails = pkgState.getSigningDetails();
        if (signingDetails == null) {
            return false;
        }

        return signingDetails.hasAncestorOrSelfWithDigest(knownSignerSet);
    }

    @Override
    public boolean hasAppFunctions(@NonNull String packageName, int userId) {
        Objects.requireNonNull(packageName);
        Context userContext = mContext.createContextAsUser(UserHandle.of(userId), 0);
        PackageManager pm = userContext.getPackageManager();

        if (hasApplicationProperty(pm, packageName, APP_FUNCTION_V2_XML_PROPERTY_NAME)
                || hasApplicationProperty(pm, packageName, APP_FUNCTION_V1_XML_PROPERTY_NAME)) {
            return true;
        }

        return hasServiceWithAction(pm, packageName, AppFunctionService.SERVICE_INTERFACE);
    }

    private boolean hasApplicationProperty(
            @NonNull PackageManager pm,
            @NonNull String packageName,
            @NonNull String propertyName) {
        try {
            pm.getProperty(propertyName, packageName);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            // Property or package not found.
        } catch (Exception e) {
            Slog.w(TAG, "Failed to get application property " + propertyName + " for " + packageName, e);
        }
        return false;
    }

    private boolean hasServiceWithAction(PackageManager pm, String packageName, String action) {
        Intent intent = new Intent(action);
        intent.setPackage(packageName);
        List<ResolveInfo> services = pm.queryIntentServices(
                intent, PackageManager.ResolveInfoFlags.of(0));
        return services != null && !services.isEmpty();
    }

    @Override
    @NonNull
    public Set<String> getPackagesWithAppFunctions(int userId) {
        Context userContext = mContext.createContextAsUser(UserHandle.of(userId), 0);
        PackageManager pm = userContext.getPackageManager();
        Set<String> packageNames = new ArraySet<>();

        // 1. Query properties
        addPackagesWithProperty(pm, APP_FUNCTION_V2_XML_PROPERTY_NAME, packageNames);
        addPackagesWithProperty(pm, APP_FUNCTION_V1_XML_PROPERTY_NAME, packageNames);

        // 2. Query services
        Intent intent = new Intent(AppFunctionService.SERVICE_INTERFACE);
        List<ResolveInfo> services = pm.queryIntentServices(
                intent, PackageManager.ResolveInfoFlags.of(0));
        if (services != null) {
            for (ResolveInfo resolveInfo : services) {
                if (resolveInfo.serviceInfo != null
                        && resolveInfo.serviceInfo.packageName != null) {
                    packageNames.add(resolveInfo.serviceInfo.packageName);
                }
            }
        }

        return packageNames;
    }

    private void addPackagesWithProperty(
            PackageManager pm, String propertyName, Set<String> packageNames) {
        try {
            List<PackageManager.Property> properties = pm.queryApplicationProperty(propertyName);
            for (PackageManager.Property property : properties) {
                packageNames.add(property.getPackageName());
            }
        } catch (Exception e) {
            Slog.w(TAG, "Failed to query application property " + propertyName, e);
        }
    }
}
