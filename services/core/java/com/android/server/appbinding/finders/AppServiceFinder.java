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

package com.android.server.appbinding.finders;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.pm.IPackageManager;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.IInterface;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.server.appbinding.AppBindingConstants;
import com.android.server.appbinding.AppBindingService;
import com.android.server.appbinding.AppBindingUtils;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Baseclss that finds "persistent" service from a type of an app.
 *
 * @param <TServiceType> Type of the target service class.
 * @param <TServiceInterfaceType> Type of the IInterface class used by TServiceType.
 */
public abstract class AppServiceFinder<TServiceType, TServiceInterfaceType extends IInterface> {
    protected static final String TAG = AppBindingService.TAG;
    protected static final boolean DEBUG = AppBindingService.DEBUG;

    protected final Context mContext;
    protected final BiConsumer<AppServiceFinder, Integer> mListener;
    protected final Handler mHandler;

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final SparseArray<HashMap<String, TargetServiceInfo>> mServiceInfos =
            new SparseArray(4);

    /**
     * Helper class to store the ServiceInfo and the last message related to it.
     */
    private static class TargetServiceInfo {
        @Nullable
        public final ServiceInfo serviceInfo;
        @Nullable
        public final String lastMessage;

        TargetServiceInfo(@Nullable ServiceInfo serviceInfo, @Nullable String lastMessage) {
            this.serviceInfo = serviceInfo;
            this.lastMessage = lastMessage;
        }
    }

    public AppServiceFinder(Context context,
            BiConsumer<AppServiceFinder, Integer> listener,
            Handler callbackHandler) {
        mContext = context;
        mListener = listener;
        mHandler = callbackHandler;
    }

    /** Whether this service should really be enabled. */
    protected boolean isEnabled(AppBindingConstants constants, int userId) {
        return true;
    }

    /**
     * Returns whether the Private Compute Core (PCC) sandbox is mandated for a service to be bound.
     *
     * @param userId the user ID
     * @return {@code true} if the sandbox is mandated, or {@code false} otherwise; default is
     *     {@code false} (no sandbox required)
     */
    protected boolean requiresPcc(int userId) {
        return false;
    }

    /** Human readable description of the type of apps; e.g. [Default SMS app] */
    @NonNull
    public abstract String getAppDescription();

    /** Start monitoring apps. (e.g. Start watching the default SMS app changes.) */
    public void startMonitoring() {
    }

    /** Called when a user is removed. */
    public void onUserRemoved(int userId) {
        synchronized (mLock) {
            mServiceInfos.delete(userId);
        }
    }

    /**
     * Called when the persistent connection to the service is established or re-established.
     *
     * @param userId The user ID of the connected service.
     * @param packageName The package name of the connected service.
     */
    public void onConnected(int userId, String packageName) {
    }

    /**
     * Called when the persistent connection to the service is disconnected.
     *
     * @param userId The user ID of the disconnected service.
     * @param packageName The package name of the disconnected service.
     */
    public void onDisconnected(int userId, String packageName) {
    }

    /**
     * Find the target service from the target app on a given user.
     */
    @Nullable
    public final ServiceInfo findService(int userId, IPackageManager ipm,
            AppBindingConstants constants, String targetPackage) {
        synchronized (mLock) {
            HashMap<String, TargetServiceInfo> currServiceInfo = mServiceInfos.get(userId);
            if (currServiceInfo == null) {
                currServiceInfo = new HashMap<>();
                mServiceInfos.put(userId, currServiceInfo);
            }
            if (DEBUG) {
                Slog.d(TAG, getAppDescription() + " package=" + targetPackage);
            }

            if (!isEnabled(constants, userId)) {
                final String message = "feature disabled";
                currServiceInfo.put(null, new TargetServiceInfo(null, message));
                Slog.i(TAG, getAppDescription() + " " + message);
                return null;
            }
            if (!getTargetPackages(userId).contains(targetPackage)) {
                return null;
            }

            final StringBuilder errorMessage = new StringBuilder();
            final boolean requiresPcc = requiresPcc(userId);
            final ServiceInfo service = AppBindingUtils.findService(
                    targetPackage,
                    userId,
                    getServiceAction(),
                    getServicePermission(),
                    getServiceClass(),
                    ipm,
                    errorMessage,
                    requiresPcc);

            if (service == null) {
                final String message = errorMessage.toString();
                currServiceInfo.put(targetPackage, new TargetServiceInfo(null, message));
                if (DEBUG) {
                    Slog.w(TAG, getAppDescription() + " package " + targetPackage + " u" + userId
                            + " " + message);
                }
                return null;
            }
            final String error = validateService(service);
            if (error != null) {
                currServiceInfo.put(targetPackage, new TargetServiceInfo(null, error));
                Log.e(TAG, error);
                return null;
            }

            currServiceInfo.put(targetPackage, new TargetServiceInfo(service,
                    "Valid service found"));
            return service;
        }
    }

    /**
     * Find the list of target service from the target apps on a given user.
     */
    @NonNull
    public final List<ServiceInfo> findServices(int userId, IPackageManager ipm,
            AppBindingConstants constants) {
        final Set<String> targetPackages = getTargetPackages(userId);
        synchronized (mLock) {
            mServiceInfos.put(userId, new HashMap<>());

            if (DEBUG) {
                Slog.d(TAG, getAppDescription() + " packages=" + targetPackages);
            }

            if (!isEnabled(constants, userId) || targetPackages.isEmpty()) {
                final String message = (!isEnabled(constants, userId)) ? "feature disabled"
                        : "Target packages not found";
                mServiceInfos.get(userId).put(null, new TargetServiceInfo(null, message));
                Slog.w(TAG, getAppDescription() + " u" + userId + " " + message);
                return new ArrayList<>();
            }
        }

        List<ServiceInfo> services = new ArrayList<>();
        for (String targetPackage: targetPackages) {
            ServiceInfo service = findService(userId, ipm, constants, targetPackage);
            if (service != null) {
                services.add(service);
            }
        }
        return services;
    }

    protected abstract Class<TServiceType> getServiceClass();

    /**
     * Convert a binder reference to a service interface type.
     */
    public abstract TServiceInterfaceType asInterface(IBinder obj);


    /**
     * @return the target packages on a given user.
     */
    public abstract Set<String> getTargetPackages(int userId);

    /**
     * @return the intent action that identifies the target service in the target app.
     */
    @NonNull
    protected abstract String getServiceAction();

    /**
     * @return the permission that the target service must be protected with.
     */
    @NonNull
    protected abstract String getServicePermission();

    /**
     * Subclass can implement it to decide whether to accept a service (by returning null) or not
     * (by returning an error message.)
     */
    protected String validateService(ServiceInfo service) {
        return null;
    }

    /** Return the bind flags for this service. */
    public abstract int getBindFlags(AppBindingConstants constants);

    /** Dumpsys support. */
    public void dump(String prefix, PrintWriter pw) {
        pw.print(prefix);
        pw.print("App type: ");
        pw.print(getAppDescription());
        pw.println();

        synchronized (mLock) {
            for (int i = 0; i < mServiceInfos.size(); i++) {
                final int userId = mServiceInfos.keyAt(i);
                pw.print(prefix);
                pw.print("  User: ");
                pw.print(userId);
                pw.println();
                for (String targetPackage : mServiceInfos.get(userId).keySet()) {
                    pw.print(prefix);
                    pw.print("    Package: ");
                    pw.print(targetPackage);
                    pw.println();

                    pw.print(prefix);
                    pw.print("    Service: ");
                    pw.print(mServiceInfos.get(userId).get(targetPackage).serviceInfo);
                    pw.println();

                    pw.print(prefix);
                    pw.print("    Message: ");
                    pw.print(mServiceInfos.get(userId).get(targetPackage).lastMessage);
                    pw.println();
                }
                pw.println();
            }
        }
    }

    /** Dumpys support */
    public void dumpSimple(PrintWriter pw) {
        synchronized (mLock) {
            for (int i = 0; i < mServiceInfos.size(); i++) {
                final int userId = mServiceInfos.keyAt(i);
                pw.println(String.format("finder,%s,%s", getAppDescription(), userId));
                for (String targetPackage : mServiceInfos.get(userId).keySet()) {
                    pw.println(String.format("finder,%s,%s,%s,%s,%s",
                            getAppDescription(), userId, targetPackage,
                            mServiceInfos.get(userId).get(targetPackage).serviceInfo,
                            mServiceInfos.get(userId).get(targetPackage).lastMessage));
                }
            }
        }
    }
}
