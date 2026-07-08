/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.dreams;

import android.app.KeyguardManager;
import android.content.Context;
import android.service.dreams.DreamService;

/**
 * Dream service implementation for unit testing.
 */
public class TestDreamService extends DreamService {
    private KeyguardManager mKeyguardManager;
    private boolean mWakeUpCalled = false;
    private static boolean sInteractive = false;

    public static void setInteractiveStatic(boolean interactive) {
        sInteractive = interactive;
    }

    public TestDreamService() {
        super();
    }

    public TestDreamService(DreamService.Injector injector) {
        super(injector);
    }

    public void setKeyguardManager(KeyguardManager keyguardManager) {
        mKeyguardManager = keyguardManager;
    }

    @Override
    public Object getSystemService(String name) {
        if (Context.KEYGUARD_SERVICE.equals(name)) {
            return mKeyguardManager;
        }
        return super.getSystemService(name);
    }

    @Override
    public String getSystemServiceName(Class<?> serviceClass) {
        if (KeyguardManager.class.equals(serviceClass)) {
            return Context.KEYGUARD_SERVICE;
        }
        return super.getSystemServiceName(serviceClass);
    }

    @Override
    public void onWakeUp() {
        super.onWakeUp();
        mWakeUpCalled = true;
    }

    public boolean wakeUpCalled() {
        return mWakeUpCalled;
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        setInteractive(sInteractive);
    }

    public void resetWakeUpCalled() {
        mWakeUpCalled = false;
    }
}
