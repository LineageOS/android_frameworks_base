/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.os;

import static android.platform.test.ravenwood.RavenwoodProxyHelper.newProxy;
import static android.platform.test.ravenwood.RavenwoodProxyHelper.sNotImplementedHandler;

import android.platform.test.ravenwood.RavenwoodAwareTestRunner;
import android.platform.test.ravenwood.RavenwoodErrorHandler;
import android.util.ArrayMap;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;

import java.util.Collections;
import java.util.Map;

public class ServiceManager_ravenwood {
    private ServiceManager_ravenwood() {
    }

    private static final Object sLock = new Object();

    @GuardedBy("sLock")
    private static final ArrayMap<String, IBinder> sCache = new ArrayMap<>();

    @GuardedBy("sLock")
    private static Map<String, String> sDescriptorMap = Collections.emptyMap();

    static IBinder getService(String name) {
        synchronized (sLock) {
            // The reason why we use indexOfKey here is to actually distinguish between
            // a missing value vs a null value. It's possible that createStubBinderService
            // returns null, and we do not want to go through lazy initialization again.
            int idx = sCache.indexOfKey(name);
            if (idx < 0) {
                // Attempt to lazy initialize the service
                var svc = createStubBinderService(name);
                sCache.put(name, svc);
                return svc;
            }
            return sCache.valueAt(idx);
        }
    }

    static void addService(String name, IBinder service, boolean allowIsolated,
            int dumpPriority) {
        synchronized (sLock) {
            sCache.put(name, service);
        }
    }

    public static void setDescriptorMap(Map<String, String> descriptorMap) {
        synchronized (sLock) {
            sDescriptorMap = descriptorMap;
        }
    }

    @GuardedBy("sLock")
    private static IBinder createStubBinderService(String name) {
        String descriptor = sDescriptorMap.get(name);
        if (descriptor == null) {
            return null;
        }
        try {
            var clz = Class.forName(descriptor);
            if (IInterface.class.isAssignableFrom(clz)) {
                // Double check that the class implements IInterface
                var proxy = newProxy((Class<? extends IInterface>) clz, descriptor,
                        sNotImplementedHandler);
                Log.w(RavenwoodAwareTestRunner.TAG, "Stub binder service generated: " + descriptor);
                return proxy.asBinder();
            }
        } catch (ClassNotFoundException e) {
            // Someone requested this service, but we don't have the class. This may mean
            // ravenwood-runtime is missing classes, so let's show a warning.
            // In some cases, this may be expected. In that case, we'll hardcode the service
            // names here to avoid false-alarming.
            RavenwoodErrorHandler.onWarningDetected(
                    "Failed generating binder service stub: " + name + " " + descriptor);
        }
        return null;
    }
}
