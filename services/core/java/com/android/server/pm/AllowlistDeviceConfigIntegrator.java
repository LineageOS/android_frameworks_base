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

package com.android.server.pm;

import android.annotation.Nullable;
import android.provider.DeviceConfig;
import android.util.Log;

import com.android.server.utils.Slogf;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Helper class to update a {@link GenericAllowlist} based on {@link DeviceConfig} changes.
 *
 * @param <E> type of the allowlist element.
 */
public final class AllowlistDeviceConfigIntegrator<E> {

    private static final String TAG = AllowlistDeviceConfigIntegrator.class.getSimpleName();
    @SuppressWarnings("IsLoggableTagLength") // TODO(b/487285689) - shouldn't be warned on API > 25
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private final String mNamespace;
    private final String mKey;
    private final String mSeparator;
    private final Executor mExecutor;
    private final GenericAllowlist<E> mAllowlist;
    private final AtomicReference<DeviceConfig.OnPropertiesChangedListener> mListener =
            new AtomicReference<>();

    /**
     * Creates a new integrator that listens to changes in {@link DeviceConfig} and updates the
     * {@link GenericAllowlist} accordingly.
     *
     * @param namespace the DeviceConfig namespace to listen to.
     * @param key the DeviceConfig key to listen to.
     * @param separator the separator used to split the config string value.
     * @param executor the executor to run the listener on.
     * @param allowlist the allowlist to update.
     */
    public AllowlistDeviceConfigIntegrator(String namespace, String key, String separator,
            Executor executor, GenericAllowlist<E> allowlist) {
        mNamespace = namespace;
        mKey = key;
        mSeparator = separator;
        mExecutor = executor;
        mAllowlist = allowlist;

        if (DEBUG) {
            Slogf.d(TAG, "constructor: namespace=%s, key=%s, separator=%s",
                    namespace, key, separator);
        }
    }

    /**
     * Initializes the allowlist from the current {@code DeviceConfig} value.
     */
    public void init() {
        if (DEBUG) {
            Slogf.d(TAG, "init()");
        }
        DeviceConfig.OnPropertiesChangedListener listener = this::onPropertiesChanged;
        if (!mListener.compareAndSet(null, listener)) {
            throw new IllegalStateException("init() has already been called");
        }
        DeviceConfig.addOnPropertiesChangedListener(mNamespace, mExecutor, listener);
        mExecutor.execute(() -> {
            String value = DeviceConfig.getString(mNamespace, mKey, /* defaultValue= */ null);
            updateAllowlist(value);
        });
    }

    private void onPropertiesChanged(DeviceConfig.Properties properties) {
        if (DEBUG) {
            Slogf.d(TAG, "onPropertiesChanged(): keys=%s", properties.getKeyset());
        }
        if (properties.getKeyset().contains(mKey)) {
            updateAllowlist(properties.getString(mKey, /* defaultValue= */ null));
        }
    }

    private void updateAllowlist(@Nullable String value) {
        if (DEBUG) {
            Slogf.d(TAG, "updateAllowlist(%s)", value);
        }
        if (value == null) {
            if (DEBUG) {
                Slogf.d(TAG, "updateAllowlist(): resetting to null");
            }
            mAllowlist.setWritablePermanentAllowlist(null);
            return;
        }
        String[] parts = value.split(mSeparator);
        List<E> elements = new ArrayList<>();
        for (String part : parts) {
            part = part.trim();
            if (part.isEmpty()) {
                continue;
            }
            E element = mAllowlist.fromNormalizedName(part);
            if (element != null) {
                elements.add(element);
            } else {
                Slogf.w(TAG, "Invalid element in device config: %s", part);
            }
        }
        if (DEBUG) {
            Slogf.d(TAG, "updateAllowlist(): setting to %s", elements);
        }
        mAllowlist.setWritablePermanentAllowlist(elements);
    }
}
