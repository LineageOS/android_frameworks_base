/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.security.intrusiondetection;

import android.app.admin.ConnectEvent;
import android.app.admin.DnsEvent;
import android.content.pm.PackageManagerInternal;
import android.net.IIpConnectivityMetrics;
import android.net.INetdEventCallback;
import android.net.metrics.IpConnectivityLog;
import android.os.Handler;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.security.intrusiondetection.IntrusionDetectionEvent;
import android.util.Slog;

import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.net.BaseNetdEventCallback;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class NetworkLogSource implements DataSource {

    private static final String TAG = "IntrusionDetectionEvent NetworkLogSource";
    private static final int BATCH_SIZE = 100;
    private static final long BATCH_TIMEOUT_MS = 1000;

    private final AtomicBoolean mIsNetworkLoggingEnabled = new AtomicBoolean(false);
    private PackageManagerInternal mPm;

    private DataAggregator mDataAggregator;

    private IIpConnectivityMetrics mIpConnectivityMetrics;
    private final AtomicLong mId = new AtomicLong(0);

    private final Object mLock = new Object();
    private final List<IntrusionDetectionEvent> mBatch = new ArrayList<>();
    private final Handler mHandler;
    private final Runnable mFlushCallback = this::flushBatch;

    public NetworkLogSource(DataAggregator dataAggregator) throws SecurityException {
        mDataAggregator = dataAggregator;
        mPm = LocalServices.getService(PackageManagerInternal.class);
        initIpConnectivityMetrics();
        mHandler = new Handler(BackgroundThread.get().getLooper());
    }

    private void initIpConnectivityMetrics() {
        mIpConnectivityMetrics =
                (IIpConnectivityMetrics)
                        IIpConnectivityMetrics.Stub.asInterface(
                                ServiceManager.getService(IpConnectivityLog.SERVICE_NAME));
    }

    @Override
    public void enable() {
        if (mIsNetworkLoggingEnabled.get()) {
            Slog.w(TAG, "Network logging is already enabled");
            return;
        }
        if (mIpConnectivityMetrics == null) {
            initIpConnectivityMetrics();
            if (mIpConnectivityMetrics == null) {
                Slog.e(TAG, "Failed to enable network logging; mIpConnectivityMetrics is null");
                return;
            }
        }
        try {
            if (mIpConnectivityMetrics.addNetdEventCallback(
                    INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY, mNetdEventCallback)) {
                mIsNetworkLoggingEnabled.set(true);
            } else {
                Slog.e(TAG, "Failed to enable network logging; invalid callback");
            }
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to enable network logging; ", e);
        }
    }

    @Override
    public void disable() {
        if (!mIsNetworkLoggingEnabled.get()) {
            Slog.w(TAG, "Network logging is already disabled");
            return;
        }
        if (mIpConnectivityMetrics == null) {
            Slog.e(TAG, "Failed to disable network logging; mIpConnectivityMetrics is null");
            return;
        }
        try {
            if (mIpConnectivityMetrics.removeNetdEventCallback(
                    INetdEventCallback.CALLBACK_CALLER_DEVICE_POLICY)) {

                mIsNetworkLoggingEnabled.set(false);
                flushBatch();
            } else {
                Slog.e(TAG, "Failed to disable network logging; invalid callback");
            }
        } catch (RemoteException e) {
            Slog.e(TAG, "Failed to disable network logging; ", e);
        }
    }

    private long getNextEventId() {
        long id = mId.getAndUpdate(currentId -> currentId == Long.MAX_VALUE ? 0 : currentId + 1);
        if (id == Long.MAX_VALUE) {
            Slog.i(TAG, "Reached maximum id value; wrapping around.");
        }
        return id;
    }

    private void batchEvent(IntrusionDetectionEvent event) {
        List<IntrusionDetectionEvent> toSend = null;
        synchronized (mLock) {
            if (!mIsNetworkLoggingEnabled.get()) {
                return;
            }
            if (mBatch.isEmpty()) {
                mHandler.postDelayed(mFlushCallback, BATCH_TIMEOUT_MS);
            }

            mBatch.add(event);
            if (mBatch.size() >= BATCH_SIZE) {
                toSend = new ArrayList<>(mBatch);
                mBatch.clear();
                mHandler.removeCallbacks(mFlushCallback);
            }
        }
        if (toSend != null) {
            mDataAggregator.addBatchData(toSend);
        }
    }

    private void flushBatch() {
        List<IntrusionDetectionEvent> toSend;
        synchronized (mLock) {
            if (mBatch.isEmpty()) {
                return;
            }
            toSend = new ArrayList<>(mBatch);
            mBatch.clear();
            mHandler.removeCallbacks(mFlushCallback);
        }
        mDataAggregator.addBatchData(toSend);
    }

    private String getPackageNameForUid(int uid) {
        if (mPm == null) {
            mPm = LocalServices.getService(PackageManagerInternal.class);
        }
        if (mPm != null) {
            return mPm.getNameForUid(uid);
        }
        return null;
    }

    private final INetdEventCallback mNetdEventCallback =
            new BaseNetdEventCallback() {
                @Override
                public void onDnsEvent(
                        int netId,
                        int eventType,
                        int returnCode,
                        String hostname,
                        String[] ipAddresses,
                        int ipAddressesCount,
                        long timestamp,
                        int uid) {
                    if (!mIsNetworkLoggingEnabled.get()) {
                        return;
                    }
                    DnsEvent dnsEvent =
                            new DnsEvent(
                                    hostname,
                                    ipAddresses,
                                    ipAddressesCount,
                                    getPackageNameForUid(uid),
                                    timestamp);
                    dnsEvent.setId(getNextEventId());
                    IntrusionDetectionEvent idEvent =
                            IntrusionDetectionEvent.createForDnsEvent(dnsEvent);
                    batchEvent(idEvent);
                }

                @Override
                public void onConnectEvent(String ipAddr, int port, long timestamp, int uid) {
                    if (!mIsNetworkLoggingEnabled.get()) {
                        return;
                    }
                    ConnectEvent connectEvent =
                            new ConnectEvent(ipAddr, port, getPackageNameForUid(uid), timestamp);
                    connectEvent.setId(getNextEventId());
                    IntrusionDetectionEvent idEvent =
                            IntrusionDetectionEvent.createForConnectEvent(connectEvent);
                    batchEvent(idEvent);
                }
            };
}
