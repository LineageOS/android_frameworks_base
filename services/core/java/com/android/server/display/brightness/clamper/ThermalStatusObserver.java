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

package com.android.server.display.brightness.clamper;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.IThermalEventListener;
import android.os.IThermalService;
import android.os.Handler;
import android.os.RemoteException;
import android.os.Temperature;
import android.util.Slog;

import com.android.server.display.config.SensorData;
import com.android.server.display.utils.SensorUtils;

import java.io.PrintWriter;
import java.util.Objects;
import java.util.function.Supplier;

class ThermalStatusObserver extends IThermalEventListener.Stub {
    private static final String TAG = "ThermalStatusObserver";

    interface ThermalStatusListener {
        void onThermalStatusChanged(int status);
    }

    private final Supplier<IThermalService> mThermalServiceSupplier;
    private final Handler mHandler;
    private final ThermalStatusListener mListener;

    private IThermalService mThermalService;
    private boolean mStarted;
    private SensorData mObserverTempSensor;

    ThermalStatusObserver(Supplier<IThermalService> thermalServiceSupplier, Handler handler,
            ThermalStatusListener listener) {
        mThermalServiceSupplier = thermalServiceSupplier;
        mHandler = handler;
        mListener = listener;
        mStarted = false;
    }

    void registerSensor(SensorData tempSensor) {
        if (!mStarted || mObserverTempSensor == null) {
            mObserverTempSensor = tempSensor;
            registerThermalListener();
            return;
        }

        String curType = mObserverTempSensor.type;
        mObserverTempSensor = tempSensor;
        if (Objects.equals(curType, tempSensor != null ? tempSensor.type : null)) {
            Slog.d(TAG, "Thermal status observer already started");
            return;
        }
        stopObserving();
        registerThermalListener();
    }

    void registerThermalListener() {
        mThermalService = mThermalServiceSupplier.get();
        if (mThermalService == null) {
            Slog.e(TAG, "Could not observe thermal status. Service not available");
            return;
        }
        if (mObserverTempSensor == null) {
            return;
        }
        int temperatureType = SensorUtils.getSensorTemperatureType(mObserverTempSensor);
        try {
            mThermalService.registerThermalEventListenerWithType(this, temperatureType);
            mStarted = true;
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to register thermal status listener", e);
        }
    }

    @Override
    public void notifyThrottling(Temperature temp) {
        if (!mStarted) {
            return;
        }
        Slog.d(TAG, "New thermal throttling status = " + temp.getStatus());
        if (mObserverTempSensor != null && mObserverTempSensor.name != null
                && !mObserverTempSensor.name.equals(temp.getName())) {
            Slog.i(TAG, "Skipping thermal throttling notification as monitored sensor: "
                        + mObserverTempSensor.name
                        + " != notified sensor: "
                        + temp.getName());
            return;
        }
        int status = temp.getStatus();
        mHandler.post(() -> mListener.onThermalStatusChanged(status));
    }

    void stopObserving() {
        if (!mStarted) {
            return;
        }
        try {
            mThermalService.unregisterThermalEventListener(this);
            mStarted = false;
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to unregister thermal status listener", e);
        }
        mThermalService = null;
    }

    void dump(PrintWriter writer) {
        writer.println("  ThermalStatusObserver:");
        writer.println("    mStarted: " + mStarted);
        writer.println("    mObserverTempSensor: " + mObserverTempSensor);
        if (mThermalService != null) {
            writer.println("    ThermalService available");
        } else {
            writer.println("    ThermalService not available");
        }
    }
}
