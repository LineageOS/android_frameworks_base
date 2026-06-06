/*
 * Copyright (C) 2012 The Android Open Source Project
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

package com.android.server.display;

import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.util.Slog;
import android.view.Display;
import android.view.SurfaceControl;

import com.android.internal.util.function.pooled.PooledLambda;
import com.android.server.display.feature.DisplayManagerFlags;
import com.android.server.display.mode.DisplayModeDirector;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A display adapter makes zero or more display devices available to the system
 * and provides facilities for discovering when displays are connected or disconnected.
 * <p>
 * For now, all display adapters are registered in the system server but
 * in principle it could be done from other processes.
 * </p><p>
 * Display adapters are guarded by the {@link DisplayManagerService.SyncRoot} lock.
 * </p>
 */
public abstract class DisplayAdapter {
    private final DisplayManagerService.SyncRoot mSyncRoot;
    private final Context mContext;
    private final Handler mHandler;
    private final Listener mListener;
    private final String mName;
    private final DisplayManagerFlags mFeatureFlags;

    public static final int DISPLAY_DEVICE_EVENT_ADDED = 1;
    public static final int DISPLAY_DEVICE_EVENT_CHANGED = 2;
    public static final int DISPLAY_DEVICE_EVENT_REMOVED = 3;

    // Called with SyncRoot lock held.
    DisplayAdapter(DisplayManagerService.SyncRoot syncRoot, Context context, Handler handler,
            Listener listener, String name, DisplayManagerFlags featureFlags) {
        mSyncRoot = syncRoot;
        mContext = context;
        mHandler = handler;
        mListener = listener;
        mName = name;
        mFeatureFlags = featureFlags;
    }

    /**
     * Gets the object that the display adapter should synchronize on when handling
     * calls that come in from outside of the display manager service.
     */
    public final DisplayManagerService.SyncRoot getSyncRoot() {
        return mSyncRoot;
    }

    /**
     * Gets the display adapter's context.
     */
    public final Context getContext() {
        return mContext;
    }

    /**
     * Gets a handler that the display adapter may use to post asynchronous messages.
     */
    public final Handler getHandler() {
        return mHandler;
    }

    /**
     * Gets the display adapter name for debugging purposes.
     */
    public final String getName() {
        return mName;
    }

    public final DisplayManagerFlags getFeatureFlags() {
        return mFeatureFlags;
    }

    /**
     * Registers the display adapter with the display manager.
     *
     * The display adapter should register any built-in display devices as soon as possible.
     * The boot process will wait for the default display to be registered.
     * Other display devices can be registered dynamically later.
     */
    public void registerLocked() {
    }

    /**
     * Dumps the local state of the display adapter.
     */
    public void dumpLocked(PrintWriter pw) {
    }

    public void stop() {}

    /**
     * Sends a display device event to the display adapter listener asynchronously.
     */
    protected final void sendDisplayDeviceEventLocked(
            final DisplayDevice device, final int event) {
        mHandler.post(() -> mListener.onDisplayDeviceEvent(device, event));
    }

    /**
     * Sends a request to perform traversals.
     */
    protected final void sendTraversalRequestLocked() {
        mHandler.post(() -> mListener.onTraversalRequested());
    }

    static int getPowerModeForState(int state) {
        switch (state) {
            case Display.STATE_OFF:
                return SurfaceControl.POWER_MODE_OFF;
            case Display.STATE_DOZE:
                return SurfaceControl.POWER_MODE_DOZE;
            case Display.STATE_DOZE_SUSPEND:
                return SurfaceControl.POWER_MODE_DOZE_SUSPEND;
            case Display.STATE_ON_SUSPEND:
                return SurfaceControl.POWER_MODE_ON_SUSPEND;
            default:
                return SurfaceControl.POWER_MODE_NORMAL;
        }
    }

    /**
     * Sends a batch of desired display mode specs to surface flinger.
     * @param applyToken The token to use for applying the batch display mode updates.
     * @param specs The map of display devices to their desired display mode specs.
     */
    public void applyBatchDisplayModeUpdatesLocked(IBinder applyToken,
            Map<DisplayDevice, DisplayModeDirector.DesiredDisplayModeSpecs> specs) {
        List<SurfaceControl.DesiredDisplayModeSpecs> localSpecs = new ArrayList<>();
        for (var entry : specs.entrySet()) {
            DisplayDevice device = entry.getKey();
            if (device.getAdapterLocked() != this) {
                continue;
            }
            if (this instanceof LocalDisplayAdapter) {
                LocalDisplayAdapter.LocalDisplayDevice localDevice =
                        (LocalDisplayAdapter.LocalDisplayDevice) device;
                localSpecs.add(localDevice.getDisplayModeSpecs(entry.getValue()));
            } else if (this instanceof OverlayDisplayAdapter) {
                ((OverlayDisplayAdapter.OverlayDisplayDevice) device)
                        .applyDisplayModeUpdateLocked(entry.getValue().baseModeId);
            }
        }
        if ((this instanceof LocalDisplayAdapter) && (!localSpecs.isEmpty())) {
            Slog.i(ModeRequestManager.TAG, "Applying batch display mode updates.");
            getHandler().sendMessage(PooledLambda.obtainMessage(
                    LocalDisplayAdapter::setDesiredDisplayModeSpecsAsync,
                    (LocalDisplayAdapter) this, applyToken,
                    localSpecs.toArray(new SurfaceControl.DesiredDisplayModeSpecs[0])));
        }
    }

    public interface Listener {
        void onDisplayDeviceEvent(DisplayDevice device, int event);
        void onTraversalRequested();
    }
}
