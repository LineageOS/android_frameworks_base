/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.accessibility;

import android.annotation.CallSuper;
import android.annotation.NonNull;
import android.annotation.RequiresPermission;
import android.content.Context;
import android.hardware.input.InputManager;
import android.hardware.input.VirtualMouse;
import android.hardware.input.VirtualMouseButtonEvent;
import android.hardware.input.VirtualMouseConfig;
import android.hardware.input.VirtualMouseRelativeEvent;
import android.hardware.input.VirtualMouseScrollEvent;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.util.Slog;

import androidx.annotation.VisibleForTesting;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Abstract parent interceptor providing standard VirtualMouse lifecycle and dispatch facilities.
 * Subclasses intercept specialized input sources (such as physical keyboards or gamepads) and call
 * helper transmission functions to drive the virtual cursor across the screen.
 */
public abstract class VirtualMouseInterceptor extends BaseEventStreamTransformation
        implements Handler.Callback, InputManager.InputDeviceListener {
    private static final String LOG_TAG = "VirtualMouseInterceptor";

    private static final AtomicInteger sNextVirtualMouseId = new AtomicInteger(0);

    protected final Context mContext;
    protected final Handler mHandler;
    protected final InputManager mInputManager;
    protected final TimeSource mTimeSource;
    protected final int mUserId;
    protected final int mDisplayId;

    /** Thread to wait for virtual mouse creation to complete */
    @VisibleForTesting
    final Thread mCreateVirtualMouseThread;

    private VirtualMouse mVirtualMouse = null;

    @RequiresPermission(android.Manifest.permission.INJECT_EVENTS)
    public VirtualMouseInterceptor(
            @NonNull Context context,
            Looper looper,
            int displayId,
            TimeSource timeSource,
            int userId,
            @NonNull String virtualDeviceNamePrefix
    ) {
        mContext = context;
        mHandler = new Handler(looper, this);
        mDisplayId = displayId;
        mTimeSource = timeSource;
        mUserId = userId;
        mInputManager = Objects.requireNonNull(context.getSystemService(InputManager.class));
        // Register an input device listener to watch when input devices are
        // added, removed or reconfigured.
        mInputManager.registerInputDeviceListener(this, mHandler);
        // Create the virtual mouse on a separate thread since virtual input device creation
        // should happen on an auxiliary thread, and not from the handler's thread.
        // This is because the handler thread is the same as the main thread,
        // and the main thread will be blocked waiting for the virtual mouse to be created.
        mCreateVirtualMouseThread = new Thread(() -> {
            mVirtualMouse = createVirtualMouse(displayId, virtualDeviceNamePrefix);
        });
        mCreateVirtualMouseThread.start();
    }

    /**
     * Create a virtual mouse using the InputManager.
     *
     * @return The created VirtualMouse.
     */
    @RequiresPermission(android.Manifest.permission.INJECT_EVENTS)
    private VirtualMouse createVirtualMouse(int displayId, String namePrefix) {
        // Virtual input device names are expected to be unique, and since these operations are
        // asynchronous it is possible to create a new virtual mouse before the old virtual mouse
        // is cleaned up. To avoid using the same name for two virtual mouse devices we generate
        // names using with an integer that is incremented each time a virtual mouse is created.
        final String virtualMouseName = namePrefix + " (" + sNextVirtualMouseId.getAndIncrement()
                + ")";
        return mInputManager.createVirtualMouse(new VirtualMouseConfig.Builder()
                .setInputDeviceName(virtualMouseName)
                .setAssociatedDisplayId(displayId)
                .build());
    }

    /**
     * Wait for {@code mVirtualMouse} to be created.
     * This will ensure that {@code mVirtualMouse} is always created before
     * trying to send mouse events.
     **/
    private void waitForVirtualMouseCreation() {
        try {
            // Block the current thread until the virtual mouse creation thread completes.
            mCreateVirtualMouseThread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
    }

    protected void sendVirtualMouseRelativeEvent(float x, float y) {
        waitForVirtualMouseCreation();
        if (mVirtualMouse != null) {
            mVirtualMouse.sendRelativeEvent(new VirtualMouseRelativeEvent.Builder()
                    .setRelativeX(x)
                    .setRelativeY(y)
                    .build()
            );
        }
    }

    protected void sendVirtualMouseButtonEvent(int buttonCode, int actionCode) {
        waitForVirtualMouseCreation();
        if (mVirtualMouse != null) {
            mVirtualMouse.sendButtonEvent(new VirtualMouseButtonEvent.Builder()
                    .setAction(actionCode)
                    .setButtonCode(buttonCode)
                    .build()
            );
        }
    }

    protected void sendVirtualMouseScrollEvent(float x, float y) {
        waitForVirtualMouseCreation();
        if (mVirtualMouse != null) {
            mVirtualMouse.sendScrollEvent(new VirtualMouseScrollEvent.Builder()
                    .setXAxisMovement(x)
                    .setYAxisMovement(y)
                    .build()
            );
        }
    }

    @Override
    @CallSuper
    public void onDestroy() {
        mHandler.removeCallbacksAndMessages(null);
        if (mVirtualMouse != null) {
            mVirtualMouse.close();
            mVirtualMouse = null;
        }
        Slog.i(LOG_TAG, getClass().getSimpleName() + ".onDestroy() called!");
    }

    @Override
    public boolean handleMessage(Message msg) {
        return false;
    }

    @Override
    public void onInputDeviceAdded(int deviceId) {}

    @Override
    public void onInputDeviceRemoved(int deviceId) {}

    @Override
    public void onInputDeviceChanged(int deviceId) {}
}
