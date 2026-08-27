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

package com.android.server.security.weaver;

import android.annotation.Nullable;
import android.hardware.weaver.IWeaver;
import android.os.IBinder;
import android.os.RemoteException;

import java.time.Duration;

/**
 * A testable version of {@link WeaverConnection} that uses a {@link MockWeaverService}. It starts
 * in the disabled state and can be enabled with either the AIDL or HIDL interfaces.
 */
public class WeaverConnectionTestable extends WeaverConnection {
    private @Nullable MockWeaverService mWeaverService;
    private @Nullable MockWeaverService mAidlService;
    private @Nullable android.hardware.weaver.V1_0.IWeaver mHidlService;

    public WeaverConnectionTestable(PasswordSlotManagerTestable passwordSlotManager) {
        super(passwordSlotManager);
    }

    public boolean isEnabled() {
        return mWeaverService != null;
    }

    public void enableAidl() {
        mWeaverService = new MockWeaverService();
        mAidlService = mWeaverService;
    }

    public void enableHidl() {
        mWeaverService = new MockWeaverService();
        mHidlService = mWeaverService.asHidl();
    }

    @Override
    @Nullable
    protected IWeaver getWeaverAidlService() {
        return mAidlService;
    }

    @Override
    @Nullable
    protected android.hardware.weaver.V1_0.IWeaver getWeaverHidlService() {
        return mHidlService;
    }

    public IBinder getMockBinder() {
        return mWeaverService.asBinder();
    }

    public int getSumOfFailureCounters() {
        return mWeaverService.getSumOfFailureCounters();
    }

    public MockWeaverService.WeaverSlot[] getSlots() {
        return mWeaverService.getSlots();
    }

    public void injectGetConfigException(RemoteException e) {
        mWeaverService.injectGetConfigException(e);
    }

    public void injectReadResponse(int status, Duration timeout) {
        mWeaverService.injectReadResponse(status, timeout);
    }

    public void injectTimeout(Duration timeout) {
        mWeaverService.injectTimeout(timeout);
    }
}
