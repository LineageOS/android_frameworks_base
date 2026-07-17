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

package com.android.server.companion;

import android.Manifest;
import android.annotation.NonNull;

import android.companion.CompanionDeviceManager;
import android.companion.CompanionMessageService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Bundle;
import android.os.Trace;
import android.os.UserHandle;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.content.PackageMonitor;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Maintains a catalog of CompanionMessageService components declared by companion apps.
 */
final class CompanionMessageServiceCatalog {
    private static final String TAG = "CDM_MsgServiceCatalog";

    static final String META_DATA_RECEIVING_MESSAGE_TYPE =
            "receiving_message_type";

    // Maps MessageType -> Required Permission String
    private static final Map<Integer, String> PERMITTED_MESSAGE_TYPE_TO_PERMISSION =
            Map.of(
                    CompanionDeviceManager.MESSAGE_ONEWAY_PCC,
                    Manifest.permission.ACCESS_COMPANION_MESSAGE_PCC);

    // Map Message String -> MessageType Integer
    private static final Map<String, Integer> MESSAGE_STR_TO_TYPE =
            Map.of("MESSAGE_ONEWAY_PCC", CompanionDeviceManager.MESSAGE_ONEWAY_PCC);

    private final PackageManager mPackageManager;

    private final SparseArray<ArraySet<ComponentName>> mMessageTypeToComponents =
            new SparseArray<>();

    public CompanionMessageServiceCatalog(Context context) {
        mPackageManager = context.getPackageManager();
    }

    /** Returns the set of message types that are permitted to be received by companion apps. */
    Set<Integer> getPermittedMessageTypes() {
        return PERMITTED_MESSAGE_TYPE_TO_PERMISSION.keySet();
    }

    /**
     * Returns a set of {@link ComponentName}s for services that are registered to receive the
     * given {@code messageType}.
     *
     * @param messageType The type of message to look up services for. Restricts lookups to
     *                    {@link android.companion.CompanionDeviceManager.MessageType} boundaries.
     * @return An unmodifiable set of matching components, or an empty set if none are found.
     */
    public Set<ComponentName> getServicesForMessageType(
            @CompanionDeviceManager.MessageType int messageType) {
        synchronized (mMessageTypeToComponents) {
            ArraySet<ComponentName> components = mMessageTypeToComponents.get(messageType);
            return components != null
                    ? Collections.unmodifiableSet(components)
                    : Collections.emptySet();
        }
    }

    /**
     * Scans the system for services matching the intent action and adds them to the cache.
     * Restricts scanning to a specific package.
     *
     * <p>Note: Only permitted message types (defined in {@code PERMITTED_MESSAGE_TYPES}) will be
     * indexed.
     */
    public void registerComponentsForPackage(@NonNull String packageName) {
        if (packageName == null) {
            throw new IllegalArgumentException("packageName cannot be null");
        }
        Intent intent = new Intent(CompanionMessageService.SERVICE_INTERFACE);
        intent.setPackage(packageName);
        registerComponents(intent);
    }

    /**
     * Scans the system for services matching the intent action and adds them to the cache.
     * Scans all packages on the device.
     *
     * <p>Note: Only permitted message types (defined in {@code PERMITTED_MESSAGE_TYPES}) will be
     * indexed.
     */
    public void registerComponentsForAllPackages() {
        Intent intent = new Intent(CompanionMessageService.SERVICE_INTERFACE);
        registerComponents(intent);
    }

    private void registerComponents(Intent intent) {
        Trace.traceBegin(Trace.TRACE_TAG_SYSTEM_SERVER, "CDM_CatalogRegisterComponents");
        try {
            List<ResolveInfo> resolveInfos =
                    mPackageManager.queryIntentServices(
                            intent, PackageManager.GET_META_DATA | PackageManager.GET_SERVICES);

            synchronized (mMessageTypeToComponents) {
                for (ResolveInfo resolveInfo : resolveInfos) {
                    ServiceInfo serviceInfo = resolveInfo.serviceInfo;
                    if (serviceInfo == null) continue;

                    if (!Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE.equals(
                            serviceInfo.permission)) {
                        Slog.w(
                                TAG,
                                "Service "
                                        + serviceInfo.packageName
                                        + "/"
                                        + serviceInfo.name
                                        + " does not require "
                                        + Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE);
                        continue;
                    }

                    Bundle metaData = serviceInfo.metaData;
                    if (metaData == null
                            || !metaData.containsKey(META_DATA_RECEIVING_MESSAGE_TYPE)) {
                        Slog.w(
                                TAG,
                                "Service "
                                        + serviceInfo.packageName
                                        + "/"
                                        + serviceInfo.name
                                        + " is missing meta-data "
                                        + META_DATA_RECEIVING_MESSAGE_TYPE);
                        continue;
                    }

                    String messageTypeStr = metaData.getString(META_DATA_RECEIVING_MESSAGE_TYPE);
                    int messageType = MESSAGE_STR_TO_TYPE.getOrDefault(messageTypeStr, -1);

                    if (!PERMITTED_MESSAGE_TYPE_TO_PERMISSION.containsKey(messageType)) {
                        Slog.w(
                                TAG,
                                "Service "
                                        + serviceInfo.packageName
                                        + "/"
                                        + serviceInfo.name
                                        + " does not have the allowed message type: "
                                        + messageTypeStr);
                        continue;
                    }

                    String requiredPermission =
                            PERMITTED_MESSAGE_TYPE_TO_PERMISSION.get(messageType);
                    if (requiredPermission == null) {
                        Slog.e(
                                TAG,
                                "CRITICAL ERROR: No permission mapped for permitted message"
                                        + " type: "
                                        + messageTypeStr);
                        continue;
                    }

                    if (mPackageManager.checkPermission(
                                    requiredPermission, serviceInfo.packageName)
                            != PackageManager.PERMISSION_GRANTED) {
                        Slog.w(
                                TAG,
                                "Service "
                                        + serviceInfo.packageName
                                        + "/"
                                        + serviceInfo.name
                                        + " requests to receive "
                                        + messageTypeStr
                                        + " but is missing required permission: "
                                        + requiredPermission);
                        continue;
                    }

                    ComponentName componentName =
                            new ComponentName(serviceInfo.packageName, serviceInfo.name);

                    ArraySet<ComponentName> components =
                            mMessageTypeToComponents.get(messageType);
                    if (components == null) {
                        components = new ArraySet<>();
                        mMessageTypeToComponents.put(messageType, components);
                    }

                    components.add(componentName);
                }
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_SYSTEM_SERVER);
        }
    }



    /** Removes all components associated with the given package from the in-memory cache. */
    public void unregisterComponentsForPackage(@NonNull String packageName) {
        if (packageName == null) {
            throw new IllegalArgumentException("packageName cannot be null");
        }

        synchronized (mMessageTypeToComponents) {
            for (int i = 0; i < mMessageTypeToComponents.size(); i++) {
                ArraySet<ComponentName> components = mMessageTypeToComponents.valueAt(i);

                components.removeIf(component -> component.getPackageName().equals(packageName));
            }
        }
    }
}
