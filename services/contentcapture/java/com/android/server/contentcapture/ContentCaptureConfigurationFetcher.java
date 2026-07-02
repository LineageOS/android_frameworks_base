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
package com.android.server.contentcapture;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.content.ComponentName;
import android.provider.DeviceConfig;
import android.text.TextUtils;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.service.contentcapture.ContentCaptureAllowlistEntry;
import android.service.contentcapture.ContentCaptureProcessingConfigurationProviderService;
import android.service.contentcapture.ContentCaptureProcessingRule;
import android.service.contentcapture.IContentCaptureProcessingConfigurationProvider;
import android.service.contentcapture.IContentCaptureProcessingConfigurationCallback;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Coordinates discovery of trusted system role holders, fetches their allowed package lists and
 * processing rules, and securely stores the wrapped rule sets in thread-safe references.
 */
public final class ContentCaptureConfigurationFetcher {
    private static final String TAG = "CCConfigFetcher";
    private static final long FETCH_TIMEOUT_SECONDS = 5;
    private final Context mContext;
    private final int mUserId;
    private final Executor mExecutor;
    private final AtomicReference<Set<ContentCaptureAllowlistEntry>> mMergedAllowlist =
            new AtomicReference<>(Collections.emptySet());
    private final AtomicReference<List<ContentCaptureProcessingRuleSet>> mMergedRuleSets =
            new AtomicReference<>(Collections.emptyList());

    @GuardedBy("mPerProviderAllowlists")
    private final Map<String, Set<ContentCaptureAllowlistEntry>> mPerProviderAllowlists =
            new HashMap<>();

    @GuardedBy("mPerProviderAllowlists")
    private final Map<String, ContentCaptureProcessingRuleSet> mPerProviderRuleSets =
            new HashMap<>();

    private final Set<String> mTrustedProviders = new HashSet<>();

    private final DeviceConfig.OnPropertiesChangedListener mDeviceConfigListener =
            properties -> {
                if (properties.getKeyset().contains(
                        "content_capture_processing_providers_override")) {
                    Log.d(TAG, "content_capture_processing_providers_override changed.");
                    discoverAndFetchProviders();
                }
            };

    public ContentCaptureConfigurationFetcher(@NonNull Context context, int userId) {
        mContext = context;
        mUserId = userId;
        mExecutor = Executors.newSingleThreadExecutor();
    }

    public void start() {
        Log.d(TAG, "start() called for userId: " + mUserId);
        if (!android.view.contentcapture.flags.Flags.enableContentCaptureProcessingService()) {
            Log.d(TAG, "start(): CC processing flag disabled, aborting.");
            return;
        }
        DeviceConfig.addOnPropertiesChangedListener(
                DeviceConfig.NAMESPACE_CONTENT_CAPTURE,
                mExecutor,
                mDeviceConfigListener);
        mExecutor.execute(this::discoverAndFetchProviders);
    }

    public void destroy() {
        DeviceConfig.removeOnPropertiesChangedListener(mDeviceConfigListener);
    }

    private Set<String> getTrustedProviders() {
        String rawConfig = DeviceConfig.getString(
                DeviceConfig.NAMESPACE_CONTENT_CAPTURE,
                "content_capture_processing_providers_override",
                null);
        if (rawConfig == null) {
            rawConfig = mContext.getResources().getString(
                    com.android.internal.R.string.config_contentCaptureProcessingConfigurationProviders);
        }
        if (TextUtils.isEmpty(rawConfig)) {
            return Collections.emptySet();
        }
        Set<String> providers = new HashSet<>();
        for (String p : rawConfig.split(",")) {
            String trimmed = p.trim();
            if (!TextUtils.isEmpty(trimmed)) {
                providers.add(trimmed);
            }
        }
        return providers;
    }

    private void discoverAndFetchProviders() {
        Log.d(TAG, "discoverAndFetchProviders() running on executor.");
        Set<String> trustedProviders = getTrustedProviders();
        Log.d(TAG, "Discovered trusted providers for CC configuration: " + trustedProviders);
        mTrustedProviders.clear();
        mTrustedProviders.addAll(trustedProviders);
        if (trustedProviders.isEmpty()) {
            Log.d(TAG, "No trusted providers configured.");
            return;
        }
        for (String packageName : trustedProviders) {
            bindAndFetch(packageName);
        }
    }

    public void refetchConfiguration(@NonNull String packageName) {
        Log.d(TAG, "refetchConfiguration() called for package: " + packageName);
        mExecutor.execute(() -> bindAndFetch(packageName));
    }

    private void bindAndFetch(@NonNull String packageName) {
        Log.d(TAG, "bindAndFetch() called for package: " + packageName);
        if (!mTrustedProviders.contains(packageName)) {
            Log.w(TAG, "Package " + packageName + " is not a valid configuration provider.");
            return;
        }
        Intent intent =
                new Intent(ContentCaptureProcessingConfigurationProviderService.SERVICE_INTERFACE)
                        .setPackage(packageName);
        ServiceConnection connection =
                new ServiceConnection() {
                    @Override
                    public void onServiceConnected(ComponentName name, IBinder service) {
                        Log.d(TAG, "Successfully connected to provider service: " + name);
                        IContentCaptureProcessingConfigurationProvider provider =
                                IContentCaptureProcessingConfigurationProvider.Stub.asInterface(
                                        service);
                        mExecutor.execute(
                                () -> {
                                    fetchFromProvider(packageName, provider);
                                    try {
                                        mContext.unbindService(this);
                                        Log.d(TAG, "Unbound from provider service: " + name);
                                    } catch (Exception e) {
                                        Log.e(TAG, "Error unbinding from provider service", e);
                                    }
                                });
                    }

                    @Override
                    public void onServiceDisconnected(ComponentName name) {
                        Log.w(TAG, "Configuration provider disconnected: " + name);
                    }
                };

        boolean bound =
                mContext.bindServiceAsUser(
                        intent, connection, Context.BIND_AUTO_CREATE, UserHandle.of(mUserId));
        Log.d(TAG, "bindServiceAsUser result for " + packageName + ": " + bound);
    }

    private void fetchFromProvider(
            String packageName, IContentCaptureProcessingConfigurationProvider provider) {
        Log.d(TAG, "fetchFromProvider() invoked for package: " + packageName);
        final CountDownLatch latch = new CountDownLatch(2);
        IContentCaptureProcessingConfigurationCallback.Stub callback =
                new IContentCaptureProcessingConfigurationCallback.Stub() {
                    @Override
                    @RequiresNoPermission
                    public void onAllowlistRetrieved(List<ContentCaptureAllowlistEntry> entries) {
                        Log.d(
                                TAG,
                                "Fetched allowlist entries from " + packageName + ": " + entries);
                        synchronized (mPerProviderAllowlists) {
                            if (entries != null) {
                                mPerProviderAllowlists.put(packageName, new HashSet<>(entries));
                            } else {
                                mPerProviderAllowlists.remove(packageName);
                            }
                        }
                        latch.countDown();
                    }

                    @Override
                    @RequiresNoPermission
                    public void onAllowlistRetrieveFailed() {
                        Log.w(TAG, "Failed to retrieve allowlist from " + packageName);
                        latch.countDown();
                    }

                    @Override
                    @RequiresNoPermission
                    public void onRulesRetrieved(List<ContentCaptureProcessingRule> rules) {
                        Log.d(TAG, "Fetched processing rules from " + packageName + ": " + rules);
                        synchronized (mPerProviderAllowlists) {
                            if (rules != null) {
                                ContentCaptureProcessingRuleSet ruleSet =
                                        new ContentCaptureProcessingRuleSet(packageName, rules);
                                mPerProviderRuleSets.put(packageName, ruleSet);
                            } else {
                                mPerProviderRuleSets.remove(packageName);
                            }
                        }
                        latch.countDown();
                    }

                    @Override
                    @RequiresNoPermission
                    public void onRulesRetrieveFailed() {
                        Log.w(TAG, "Failed to retrieve rules from " + packageName);
                        latch.countDown();
                    }
                };

        try {
            provider.requestAllowlist(callback);
            provider.requestRules(callback);
            if (!latch.await(FETCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                Log.w(TAG, "Timeout waiting for configuration from package: " + packageName);
            } else {
                synchronized (mPerProviderAllowlists) {
                    rebuildMergedConfigurations();
                }
                notifyListener();
            }
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to execute configuration fetch over IPC", e);
        } catch (InterruptedException e) {
            Log.e(TAG, "Interrupted while waiting for configuration", e);
            Thread.currentThread().interrupt();
        }
    }

    @GuardedBy("mPerProviderAllowlists")
    private void rebuildMergedConfigurations() {
        Set<ContentCaptureAllowlistEntry> computedAllowlist = new HashSet<>();
        for (Set<ContentCaptureAllowlistEntry> entries : mPerProviderAllowlists.values()) {
            computedAllowlist.addAll(entries);
        }
        mMergedAllowlist.set(Collections.unmodifiableSet(computedAllowlist));
        List<ContentCaptureProcessingRuleSet> computedRuleSets =
                new ArrayList<>(mPerProviderRuleSets.values());
        mMergedRuleSets.set(Collections.unmodifiableList(computedRuleSets));
    }

    private volatile ConfigurationListener mListener;

    public interface ConfigurationListener {
        void onConfigurationFetched();
    }

    public void setListener(@Nullable ConfigurationListener listener) {
        mListener = listener;
    }

    @NonNull
    public Set<ContentCaptureAllowlistEntry> getAllowlist() {
        return mMergedAllowlist.get();
    }

    @NonNull
    public List<ContentCaptureProcessingRuleSet> getRuleSets() {
        return mMergedRuleSets.get();
    }

    private void notifyListener() {
        ConfigurationListener listener = mListener;
        if (listener != null) {
            listener.onConfigurationFetched();
        }
    }
}
