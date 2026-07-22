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

package android.platform.test.ravenwood;

import android.content.Context;
import android.os.PermissionEnforcer;
import android.test.mock.MockContext;

/**
 * Fake Context used during early Ravenwood bootstrapping to instantiate PlatformCompat
 * for process-local compat ID setup.
 */
public class RavenwoodBootstrapContext extends MockContext {
    private final PermissionEnforcer mPermissionEnforcer = new RavenwoodPermissionEnforcer();

    @Override
    public Object getSystemService(String name) {
        if (Context.PERMISSION_ENFORCER_SERVICE.equals(name)) {
            return mPermissionEnforcer;
        }
        throw new UnsupportedOperationException(
                "System service not supported on bootstrap context: " + name);
    }

    @Override
    public String getSystemServiceName(Class<?> serviceClass) {
        if (PermissionEnforcer.class.equals(serviceClass)) {
            return Context.PERMISSION_ENFORCER_SERVICE;
        }
        throw new UnsupportedOperationException(
                "System service not supported on bootstrap context: " + serviceClass.getName());
    }
}
