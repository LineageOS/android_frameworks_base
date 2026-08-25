/*
 * Copyright (C) 2016 The Android Open Source Project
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

package com.android.server;

import android.annotation.Nullable;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.util.NamedLock;

import java.io.FileDescriptor;
import java.io.PrintWriter;

/**
 * LockGuard is a mechanism to help detect lock inversions inside the system
 * server. It works by requiring each lock acquisition site to follow this
 * pattern:
 *
 * <pre>
 * synchronized (LockGuard.guard(lock)) {
 * }
 * </pre>
 *
 * <pre>
 * $ find services/ -name "*.java" -exec sed -i -r \
 *     's/synchronized.?\((.+?)\)/synchronized \(com.android.server.LockGuard.guard\(\1\)\)/' {} \;
 * </pre>
 *
 * The {@link #guard(Object)} method internally verifies that all locking is
 * done in a consistent order, and will log if any inversion is detected. For
 * example, if the calling thread is trying to acquire the
 * {@code ActivityManager} lock while holding the {@code PackageManager} lock,
 * it will yell.
 * <p>
 * This class requires no prior knowledge of locks or their ordering; it derives
 * all of this data at runtime. However, this means the overhead is
 * <em>substantial</em> and it should not be enabled by default. For example,
 * here are some benchmarked timings:
 * <ul>
 * <li>An unguarded synchronized block takes 40ns.
 * <li>A guarded synchronized block takes 50ns when disabled.
 * <li>A guarded synchronized block takes 460ns per lock checked when enabled.
 * </ul>
 * <p>
 * This class also supports a second simpler mode of operation where well-known
 * locks are explicitly registered and checked via indexes.
 */
public class LockGuard {
    private static final String TAG = "LockGuard";

    /*
     * Well-known locks with a fixed order.
     *
     * <p>Locks must be acquired in increasing order: a lock must never be acquired while holding
     * another lock of a higher index.
     */

    /** {@link android.server.devicepolicy.DevicePolicyManagerService#mLock} */
    public static final int INDEX_DPMS = 0;
    /** {@link android.server.am.ActivityManagerService#mGlobalLock} */
    public static final int INDEX_ACTIVITY = 1;
    /** {@link android.server.am.ActivityManagerService#sProcThreadPriorityBooster} */
    public static final int INDEX_PROC = 2;
    /** {@link android.server.wm.WindowManagerService#mGlobalLock} */
    public static final int INDEX_WINDOW = 3;
    /** {@link com.android.server.media.projection.MediaProjectionManagerService#mLock} */
    public static final int INDEX_MEDIA_PROJECTION = 4;
    /** {@link com.android.server.display.DisplayManagerService#mSyncRoot} */
    public static final int INDEX_DISPLAY_MANAGER_SERVICE = 5;
    /** {@link com.android.server.display.DisplayPowerController#mLock} */
    public static final int INDEX_DISPLAY_POWER_CONTROLLER = 6;
    /** {@link com.android.server.policy.PhoneWindowManager#mLock} */
    public static final int INDEX_PHONE_WINDOW_MANAGER = 7;
    public static final int INDEX_MOUNT_SERVICE_CONNECTOR = 8;
    public static final int INDEX_MOUNT_SERVICE = 9;
    /** {@link com.android.server.StorageManagerService#mLock} */
    public static final int INDEX_STORAGE = 10;
    /** {@link com.android.server.pm.PackageManagerService#mInstallLock} */
    public static final int INDEX_PACKAGE_INSTALL = 11;
    /** {@link com.android.server.pm.PackageManagerService#mLock} */
    public static final int INDEX_PACKAGES = 12;
    /** {@link com.android.server.pm.UserManagerService#mUsersLock} */
    public static final int INDEX_USER = 13;
    /** {@link com.android.server.pm.UserManagerService#mRestrictionsLock} */
    public static final int INDEX_USER_RESTRICTIONS = 14;
    /** {@link com.android.server.pm.UserManagerService#mAppRestrictionsLock} */
    public static final int INDEX_USER_APP_RESTRICTIONS = 15;
    /** {@link com.android.server.power.PowerManagerService#mLock} */
    public static final int INDEX_POWER = 16;
    /** {@link com.android.server.appop.AppOpsService} */
    public static final int INDEX_APP_OPS = 17;
    /** {@link com.android.server.companion.virtual.VirtualDeviceManagerService} */
    public static final int INDEX_VIRTUAL_DEVICE_MANAGER = 18;
    /** {@link com.android.server.companion.virtual.VirtualDeviceImpl#mVirtualDeviceLock} */
    public static final int INDEX_VIRTUAL_DEVICE_MANAGER_DEVICE = 19;
    /** {@link com.android.server.appbinding.AppBindingService#mLock} */
    public static final int INDEX_APP_BINDING = 20;
    /** {@link com.android.server.supervision.SupervisionService#mLockDoNoUseDirectly} */
    public static final int INDEX_SUPERVISION = 21;
    /** {@link com.android.server.dataleakprevention.DataLeakPreventionService#mLock} */
    public static final int INDEX_DATA_LEAK_PREVENTION = 22;

    private static final int INDEX_LAST = INDEX_DATA_LEAK_PREVENTION;

    private static Object[] sKnownFixed = new Object[INDEX_LAST + 1];

    private static ArrayMap<Object, LockInfo> sKnown = new ArrayMap<>(0, true);

    private static class LockInfo {
        /** Friendly label to describe this lock */
        public String label;

        /** Child locks that can be acquired while this lock is already held */
        public ArraySet<Object> children = new ArraySet<>(0, true);

        /** If true, do wtf instead of a warning log. */
        public boolean doWtf;
    }

    private static LockInfo findOrCreateLockInfo(Object lock) {
        LockInfo info = sKnown.get(lock);
        if (info == null) {
            info = new LockInfo();
            info.label = "0x" + Integer.toHexString(System.identityHashCode(lock)) + " ["
                    + new Throwable().getStackTrace()[2].toString() + "]";
            sKnown.put(lock, info);
        }
        return info;
    }

    /**
     * Check if the calling thread is holding any locks in an inverted order.
     *
     * @param lock The lock the calling thread is attempting to acquire.
     */
    public static Object guard(Object lock) {
        // If we already hold this lock, ignore
        if (lock == null || Thread.holdsLock(lock)) return lock;

        // Check to see if we're already holding any child locks
        boolean triggered = false;
        final LockInfo info = findOrCreateLockInfo(lock);
        for (int i = 0; i < info.children.size(); i++) {
            final Object child = info.children.valueAt(i);
            if (child == null) continue;

            if (Thread.holdsLock(child)) {
                doLog(lock, "Calling thread " + Thread.currentThread().getName()
                        + " is holding " + lockToString(child) + " while trying to acquire "
                        + lockToString(lock));
                triggered = true;
            }
        }

        if (!triggered) {
            // If no trouble found above, record this lock as being a valid
            // child of all locks currently being held
            for (int i = 0; i < sKnown.size(); i++) {
                final Object test = sKnown.keyAt(i);
                if (test == null || test == lock) continue;

                if (Thread.holdsLock(test)) {
                    sKnown.valueAt(i).children.add(lock);
                }
            }
        }

        return lock;
    }

    /**
     * Yell if any higher-level locks are being held by the calling thread that
     * is about to acquire the given lock.
     */
    public static void guard(int index) {
        for (int i = index + 1; i < sKnownFixed.length; i++) {
            final Object lock = sKnownFixed[i];
            if (lock != null && Thread.holdsLock(lock)) {
                // Note in this case sKnownFixed may not contain a lock at the given index,
                // which is okay and in that case we just don't do a WTF.
                final Object targetMayBeNull = sKnownFixed[index];
                doLog(targetMayBeNull, "Calling thread " + Thread.currentThread().getName()
                        + " is holding " + lockToString(i) + " while trying to acquire "
                        + lockToString(index));
            }
        }
    }

    private static void doLog(@Nullable Object lock, String message) {
        if (lock != null && findOrCreateLockInfo(lock).doWtf) {

            // Don't want to call into ActivityManager with any lock held, so let's just call it
            // from a new thread. We don't want to use known threads (e.g. BackgroundThread) either
            // because they may be stuck too.
            final Throwable stackTrace = new RuntimeException(message);
            new Thread(() -> Slog.wtf(TAG, stackTrace)).start();
            return;
        }
        Slog.w(TAG, message, new Throwable());
    }

    /**
     * Report the given lock with a well-known label.
     */
    public static Object installLock(Object lock, String label) {
        final LockInfo info = findOrCreateLockInfo(lock);
        info.label = label;
        return lock;
    }

    /**
     * Report the given lock with a well-known index.
     */
    public static Object installLock(Object lock, int index) {
        return installLock(lock, index, /*doWtf=*/ false);
    }

    /**
     * Report the given lock with a well-known index.
     */
    public static Object installLock(Object lock, int index, boolean doWtf) {
        sKnownFixed[index] = lock;
        final LockInfo info = findOrCreateLockInfo(lock);
        info.doWtf = doWtf;
        info.label = "Lock-" + lockToString(index);
        return lock;
    }

    public static Object installNewLock(int index) {
        return installNewLock(index, /*doWtf=*/ false);
    }

    public static Object installNewLock(int index, boolean doWtf) {
        final Object lock = NamedLock.create(lockToString(index));
        installLock(lock, index, doWtf);
        return lock;
    }

    private static String lockToString(Object lock) {
        final LockInfo info = sKnown.get(lock);
        if (info != null && !TextUtils.isEmpty(info.label)) {
            return info.label;
        } else {
            return "0x" + Integer.toHexString(System.identityHashCode(lock));
        }
    }

    private static String lockToString(int index) {
        switch (index) {
            case INDEX_DPMS: return "DPMS";
            case INDEX_ACTIVITY: return "ACTIVITY";
            case INDEX_PROC: return "PROCESS";
            case INDEX_WINDOW: return "WINDOW";
            case INDEX_MEDIA_PROJECTION: return "MEDIA_PROJECTION";
            case INDEX_DISPLAY_MANAGER_SERVICE: return "DISPLAY";
            case INDEX_DISPLAY_POWER_CONTROLLER: return "DISPLAY_POWER";
            case INDEX_PHONE_WINDOW_MANAGER: return "PHONE_WINDOW";
            case INDEX_MOUNT_SERVICE_CONNECTOR: return "MOUNT_CONNECTOR";
            case INDEX_MOUNT_SERVICE: return "MOUNT_SERVICE";
            case INDEX_STORAGE: return "STORAGE";
            case INDEX_PACKAGE_INSTALL: return "PACKAGE_INSTALL";
            case INDEX_PACKAGES: return "PACKAGES";
            case INDEX_USER: return "USER";
            case INDEX_USER_RESTRICTIONS: return "USER_RESTRICTIONS";
            case INDEX_USER_APP_RESTRICTIONS: return "USER_APP_RESTRICTIONS";
            case INDEX_POWER: return "POWER";
            case INDEX_APP_OPS: return "APP_OPS";
            case INDEX_VIRTUAL_DEVICE_MANAGER: return "VIRTUAL_DEVICE_MANAGER";
            case INDEX_VIRTUAL_DEVICE_MANAGER_DEVICE: return "VIRTUAL_DEVICE_MANAGER_DEVICE";
            case INDEX_APP_BINDING: return "APP_BINDING";
            case INDEX_SUPERVISION: return "SUPERVISION";
            case INDEX_DATA_LEAK_PREVENTION: return "DATA_LEAK_PREVENTION";
            default: return Integer.toString(index);
        }
    }

    public static void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        for (int i = 0; i < sKnown.size(); i++) {
            final Object lock = sKnown.keyAt(i);
            final LockInfo info = sKnown.valueAt(i);
            pw.println("Lock " + lockToString(lock) + ":");
            for (int j = 0; j < info.children.size(); j++) {
                pw.println("  Child " + lockToString(info.children.valueAt(j)));
            }
            pw.println();
        }
    }
}
