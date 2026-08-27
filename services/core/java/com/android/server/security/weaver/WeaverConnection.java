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
import android.hardware.weaver.WeaverConfig;
import android.hardware.weaver.WeaverReadResponse;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.ServiceSpecificException;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;

import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Manages the connection to the Weaver service.
 *
 * <p>Note: It is currently only safe for this class to be used by SyntheticPasswordManager
 */
public class WeaverConnection {
    private static final String TAG = "WeaverConnection";

    private final PasswordSlotManager mPasswordSlotManager;

    // WARNING: Do not access this directly! It can die and throw NullPointerExceptions.
    // Always route access through getWeaver() to ensure safe reconnection logic.
    private final AtomicReference<IWeaver> mWeaver = new AtomicReference<>();
    private WeaverConfig mConfig;

    public WeaverConnection() {
        this(new PasswordSlotManager());
    }

    @VisibleForTesting
    WeaverConnection(PasswordSlotManager passwordSlotManager) {
        mPasswordSlotManager = passwordSlotManager;
    }

    @VisibleForTesting
    public void setWeaverForTesting(IWeaver weaver) {
        mWeaver.set(weaver);
    }

    @VisibleForTesting
    public IWeaver getWeaverForTesting() {
        return mWeaver.get();
    }

    @VisibleForTesting
    protected android.hardware.weaver.V1_0.IWeaver getWeaverHidlService() throws RemoteException {
        try {
            return android.hardware.weaver.V1_0.IWeaver.getService(/* retry */ true);
        } catch (NoSuchElementException e) {
            return null;
        }
    }

    @VisibleForTesting
    @Nullable
    protected IWeaver getWeaverAidlService() {
        final IWeaver aidlWeaver;
        try {
            aidlWeaver =
                    IWeaver.Stub.asInterface(
                            ServiceManager.waitForDeclaredService(IWeaver.DESCRIPTOR + "/default"));
        } catch (SecurityException e) {
            Slog.w(TAG, "Does not have permissions to get AIDL weaver service");
            return null;
        }
        if (aidlWeaver == null) {
            return null;
        }
        final int aidlVersion;
        try {
            aidlVersion = aidlWeaver.getInterfaceVersion();
        } catch (RemoteException e) {
            Slog.e(TAG, "Cannot get AIDL weaver service version", e);
            return null;
        }
        if (aidlVersion < 2) {
            Slog.w(
                    TAG,
                    "Ignoring AIDL weaver service v"
                            + aidlVersion
                            + " because only v2 and later are supported");
            return null;
        }
        Slog.i(TAG, "Found AIDL weaver service v" + aidlVersion);
        return aidlWeaver;
    }

    private @Nullable IWeaver getWeaverServiceInternal() {
        // Try to get the AIDL service first
        IWeaver aidlWeaver = getWeaverAidlService();
        if (aidlWeaver != null) {
            Slog.i(TAG, "Using AIDL weaver service");
            return aidlWeaver;
        }

        // If the AIDL service can't be found, look for the HIDL service
        try {
            android.hardware.weaver.V1_0.IWeaver hidlWeaver = getWeaverHidlService();
            if (hidlWeaver != null) {
                Slog.i(TAG, "Using HIDL weaver service");
                return new WeaverHidlAdapter(hidlWeaver);
            }
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to get HIDL weaver service.", e);
        }
        Slog.w(TAG, "Device does not support weaver");
        return null;
    }

    /**
     * Opens a connection to the Weaver service, if it's not already open. Returns true if the
     * connection was successfully opened and had its configuration successfully retrieved.
     */
    public boolean initialize(Supplier<Set<Integer>> usedWeaverSlotsSupplier) {
        IWeaver weaver = mWeaver.get();
        if (weaver != null) {
            return true;
        }

        weaver = getWeaverServiceInternal();
        if (weaver == null) {
            return false;
        }

        final WeaverConfig weaverConfig;
        try {
            weaverConfig = weaver.getConfig();
        } catch (RemoteException | ServiceSpecificException e) {
            Slog.e(TAG, "Failed to get weaver config", e);
            return false;
        }
        if (weaverConfig == null || weaverConfig.slots <= 0) {
            Slog.e(TAG, "Invalid weaver config");
            return false;
        }

        mConfig = weaverConfig;
        mWeaver.set(weaver);

        // Register the death recipient only after the service is successfully configured.
        // Registering earlier could leak a death recipient and proxy reference if getConfig()
        // fails and aborts initialization.
        if (!(weaver instanceof WeaverHidlAdapter)) {
            final IWeaver finalWeaver = weaver;
            try {
                finalWeaver.asBinder().linkToDeath(() -> onWeaverDied(finalWeaver), 0);
            } catch (RemoteException e) {
                Slog.w(TAG, "Unable to register Weaver death recipient", e);
                mWeaver.set(null);
                mConfig = null;
                return false;
            }
        }

        mPasswordSlotManager.refreshActiveSlots(usedWeaverSlotsSupplier.get());

        Slog.i(TAG, "Weaver service initialized");
        return true;
    }

    @VisibleForTesting
    public void onWeaverDied(IWeaver diedWeaver) {
        // Weaver died. Try to recover by atomically clearing the reference if it
        // hasn't already been replaced by a concurrent initialize() request.
        // This forces the next operation to call initialize() to look up the service again.
        // This is done only as a simple robustness measure; it should not be relied on.
        // If this triggers, the root cause is almost certainly a bug in the device's
        // Weaver implementation, which must be fixed.
        if (mWeaver.compareAndSet(diedWeaver, null)) {
            Slog.wtf(TAG, "Weaver service died");
        }
    }

    private IWeaver getWeaver() throws RemoteException {
        IWeaver weaver = mWeaver.get();
        if (weaver == null) {
            throw new RemoteException("Weaver service disconnected");
        }
        return weaver;
    }

    public int getInterfaceVersion() throws RemoteException {
        return getWeaver().getInterfaceVersion();
    }

    /** Retrieves the key size. The connection must have been initialized. */
    public int getKeySize() {
        return mConfig.keySize;
    }

    /** Retrieves the value size. The connection must have been initialized. */
    public int getValueSize() {
        return mConfig.valueSize;
    }

    /** Retrieves the number of slots. The connection must have been initialized. */
    public int getNumSlots() {
        return mConfig.slots;
    }

    public WeaverReadResponse read(int slot, byte[] key) throws RemoteException {
        return getWeaver().read(slot, key);
    }

    public void write(int slot, byte[] key, byte[] value) throws RemoteException {
        getWeaver().write(slot, key, value);
    }

    public void warmUp() throws RemoteException {
        getWeaver().warmUp();
    }

    public long getTimeout(int slot) throws RemoteException {
        return getWeaver().getTimeout(slot);
    }

    public void markSlotDeleted(int slot) {
        mPasswordSlotManager.markSlotDeleted(slot);
    }

    public void markSlotInUse(int slot) {
        mPasswordSlotManager.markSlotInUse(slot);
    }

    public Set<Integer> getUsedSlots() {
        return mPasswordSlotManager.getUsedSlots();
    }
}
