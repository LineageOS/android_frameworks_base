/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.customization.clock;

import static android.app.Flags.FLAG_CLOCK_MANAGER_SERVICE;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SystemService;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.DeadSystemException;
import android.os.ParcelFileDescriptor;
import android.os.ParcelFileDescriptor.AutoCloseOutputStream;
import android.os.RemoteException;
import android.util.Log;

import java.io.IOException;
import java.util.Map;

/**
 * Provides access to the system clock. With ClockManager, you can get the current clock, set the
 * clock, and more.
 */
@Hide
@SystemService(Context.CLOCK_MANAGER_SERVICE)
@FlaggedApi(FLAG_CLOCK_MANAGER_SERVICE)
public class ClockManager {

    private static final String TAG = "ClockManager";

    private static final Object sSync = new Object[0];
    private static Globals sGlobals;

    private final Context mContext;

    private static class Globals extends IClockManagerCallback.Stub {
        private final IClockManagerService mService;

        Globals(IClockManagerService service) {
            mService = service;
        }

        @Override
        public void onClockChanged() {}
    }

    static void initGlobals(IClockManagerService service) {
        synchronized (sSync) {
            if (sGlobals == null) {
                sGlobals = new Globals(service);
            }
        }
    }

    @Hide
    public ClockManager(IClockManagerService service, Context context) {
        if (service != null) {
            initGlobals(service);
        }
        mContext = context;
    }

    /** Retrieve a ClockManager associated with the given Context. */
    @Hide
    public static ClockManager getInstance(Context context) {
        return context.getSystemService(ClockManager.class);
    }

    /** Returns the clock instance of the currently selected clock for the current user. */
    @Hide
    @RequiresPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
    @Nullable
    public ClockInstance getClockInstance() {
        int userId = mContext.getUserId();
        verifyServiceRunning();
        try {
            return sGlobals.mService.getClockInstance(userId);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }

    /**
     * Sets the clock with the given description and assets for the current user.
     *
     * @param description The configuration and metadata for the new clock.
     * @param assets A map associating asset names to their raw Bitmap data.
     * @param completion A callback invoked by the system server when the atomic commit is complete.
     * @throws IOException If the system fails to compress a bitmap or if the disk is full.
     * @throws IllegalArgumentException If an asset declared in the description is missing.
     */
    @Hide
    @RequiresPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
    public void setClock(
            ClockDescription description,
            Map<String, Bitmap> assets,
            IClockManagerCallback completion)
            throws IOException {

        int userId = mContext.getUserId();
        verifyServiceRunning();

        Map<String, ParcelFileDescriptor> assetPipes = null;
        try {
            assetPipes =
                    sGlobals.mService.setClockWithAssets(
                            description, new Bundle(), completion, userId);

            // If there are no assets required, no further action is needed.
            if (assetPipes == null || assetPipes.isEmpty()) {
                return;
            }

            for (Map.Entry<String, ParcelFileDescriptor> entry : assetPipes.entrySet()) {
                String assetName = entry.getKey();
                ParcelFileDescriptor writePipe = entry.getValue();
                Bitmap bitmap = assets.get(assetName);

                if (bitmap == null) {
                    throw new IllegalArgumentException(
                            "Missing bitmap in assets map for: " + assetName);
                }

                try (AutoCloseOutputStream fos = new AutoCloseOutputStream(writePipe)) {
                    boolean compressed = bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    if (!compressed) {
                        throw new IOException("Failed to compress bitmap for asset: " + assetName);
                    }
                    // Ensure all bytes are pushed through the pipe
                    fos.flush();
                }
            }
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        } finally {
            // Ensure every all pipes are closed, regardless of the status of the writes.
            if (assetPipes != null) {
                for (ParcelFileDescriptor pfd : assetPipes.values()) {
                    closeQuietly(pfd);
                }
            }
        }
    }

    private void closeQuietly(ParcelFileDescriptor pfd) {
        if (pfd != null) {
            try {
                pfd.close();
            } catch (IOException e) {
                // Ignore quietly
            }
        }
    }

    private void verifyServiceRunning() {
        if (sGlobals == null || sGlobals.mService == null) {
            Log.w(TAG, "ClockManagerService not running");
            throw new RuntimeException(new DeadSystemException());
        }
    }
}
