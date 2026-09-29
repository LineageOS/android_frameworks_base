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

package com.android.server.personalcontext;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.content.pm.SignedPackage;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.allowlist.AllowlistManager;
import android.os.allowlist.AllowlistResponse;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.DeviceConfig;
import android.service.personalcontext.Flags;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.R;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Tests covering {@link UnderstanderAllowlistManager}, specifically verifying the abstraction
 * and fallback between AllowlistManager, DeviceConfig, and platform resource configuration.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class UnderstanderAllowlistManagerTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private final AllowlistManager mAllowlistManager = mock(AllowlistManager.class);
    private final Resources mResources = mock(Resources.class);
    private final Executor mExecutor = Runnable::run;

    private TestInjector mInjector;
    private UnderstanderAllowlistManager mManager;

    @Before
    public void setUp() {
        mInjector = new TestInjector(mAllowlistManager, mResources);
        mManager = new UnderstanderAllowlistManager(mInjector, mExecutor);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testFetchAllowlistForUser_primarySucceeds_returnsPrimaryPackages() {
        final int userId = 0;
        final SignedPackage managerPkg = new SignedPackage("com.agent.manager", null);

        doAnswer(invocation -> {
            Consumer<AllowlistResponse> callback = invocation.getArgument(2);
            callback.accept(createSuccessResponse(List.of(managerPkg)));
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), eq(mExecutor), any());

        final AtomicReference<Set<SignedPackage>> result = new AtomicReference<>();
        mManager.fetchAllowlistForUser(userId, result::set);

        assertThat(result.get()).containsExactly(managerPkg);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testFetchAllowlistForUser_primaryFails_fallsBackToDeviceConfig() {
        final int userId = 0;
        mInjector.setDeviceConfigValue("com.agent.dc1,com.agent.dc2");

        // Re-initialize manager to pick up DeviceConfig
        mManager = new UnderstanderAllowlistManager(mInjector, mExecutor);

        doAnswer(invocation -> {
            Consumer<AllowlistResponse> callback = invocation.getArgument(2);
            callback.accept(createErrorResponse());
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), eq(mExecutor), any());

        final AtomicReference<Set<SignedPackage>> result = new AtomicReference<>();
        mManager.fetchAllowlistForUser(userId, result::set);

        final SignedPackage dc1 = new SignedPackage("com.agent.dc1", null);
        final SignedPackage dc2 = new SignedPackage("com.agent.dc2", null);

        assertThat(result.get()).containsExactly(dc1, dc2);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testFetchAllowlistForUser_primaryFails_deviceConfigUnset_fallsBackToResource() {
        final int userId = 0;
        when(mResources.getStringArray(R.array.config_allowlistPersonalContextAgentUnderstanders))
                .thenReturn(new String[]{"com.agent.resource"});

        mManager = new UnderstanderAllowlistManager(mInjector, mExecutor);

        doAnswer(invocation -> {
            Consumer<AllowlistResponse> callback = invocation.getArgument(2);
            callback.accept(createErrorResponse());
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), eq(mExecutor), any());

        final AtomicReference<Set<SignedPackage>> result = new AtomicReference<>();
        mManager.fetchAllowlistForUser(userId, result::set);

        final SignedPackage resPkg = new SignedPackage("com.agent.resource", null);
        assertThat(result.get()).containsExactly(resPkg);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testDeviceConfigUpdate_ignoredWhenPrimarySucceeded() {
        final int userId = 0;
        mInjector.setDeviceConfigValue("com.agent.dc1");
        mManager = new UnderstanderAllowlistManager(mInjector, mExecutor);

        final SignedPackage managerPkg = new SignedPackage("com.agent.manager", null);
        doAnswer(invocation -> {
            Consumer<AllowlistResponse> callback = invocation.getArgument(2);
            callback.accept(createSuccessResponse(List.of(managerPkg)));
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), eq(mExecutor), any());

        final UnderstanderAllowlistManager.Listener listener =
                mock(UnderstanderAllowlistManager.Listener.class);
        mManager.registerListener(userId, listener);

        final AtomicReference<Set<SignedPackage>> initialResult = new AtomicReference<>();
        mManager.fetchAllowlistForUser(userId, initialResult::set);

        assertThat(initialResult.get()).containsExactly(managerPkg);

        // Update DeviceConfig
        mInjector.triggerDeviceConfigChange("com.agent.dc2");

        // Listener should NOT be called with DeviceConfig update
        verify(listener, never()).onAllowlistChanged(eq(userId), any());

        final AtomicReference<Set<SignedPackage>> subsequentResult = new AtomicReference<>();
        mManager.fetchAllowlistForUser(userId, subsequentResult::set);
        assertThat(subsequentResult.get()).containsExactly(managerPkg);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testDeviceConfigUpdate_appliedWhenPrimaryFailed() {
        final int userId = 0;
        mInjector.setDeviceConfigValue("com.agent.dc1");
        mManager = new UnderstanderAllowlistManager(mInjector, mExecutor);

        doAnswer(invocation -> {
            Consumer<AllowlistResponse> callback = invocation.getArgument(2);
            callback.accept(createErrorResponse());
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), eq(mExecutor), any());

        final UnderstanderAllowlistManager.Listener listener =
                mock(UnderstanderAllowlistManager.Listener.class);
        mManager.registerListener(userId, listener);

        final AtomicReference<Set<SignedPackage>> initialResult = new AtomicReference<>();
        mManager.fetchAllowlistForUser(userId, initialResult::set);

        final SignedPackage dc1 = new SignedPackage("com.agent.dc1", null);
        assertThat(initialResult.get()).containsExactly(dc1);

        // Update DeviceConfig
        mInjector.triggerDeviceConfigChange("com.agent.dc2");

        final SignedPackage dc2 = new SignedPackage("com.agent.dc2", null);
        verify(listener).onAllowlistChanged(eq(userId), eq(Set.of(dc2)));

        final AtomicReference<Set<SignedPackage>> subsequentResult = new AtomicReference<>();
        mManager.fetchAllowlistForUser(userId, subsequentResult::set);
        assertThat(subsequentResult.get()).containsExactly(dc2);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testPrimarySucceedsLater_overridesDeviceConfigFallback() {
        final int userId = 0;
        mInjector.setDeviceConfigValue("com.agent.dc");
        mManager = new UnderstanderAllowlistManager(mInjector, mExecutor);

        // Initially primary query fails
        doAnswer(invocation -> {
            Consumer<AllowlistResponse> callback = invocation.getArgument(2);
            callback.accept(createErrorResponse());
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), eq(mExecutor), any());

        final UnderstanderAllowlistManager.Listener listener =
                mock(UnderstanderAllowlistManager.Listener.class);
        mManager.registerListener(userId, listener);

        final AtomicReference<Set<SignedPackage>> failResult = new AtomicReference<>();
        mManager.fetchAllowlistForUser(userId, failResult::set);
        assertThat(failResult.get()).containsExactly(new SignedPackage("com.agent.dc", null));

        // Later query succeeds
        final SignedPackage managerPkg = new SignedPackage("com.agent.manager", null);
        doAnswer(invocation -> {
            Consumer<AllowlistResponse> callback = invocation.getArgument(2);
            callback.accept(createSuccessResponse(List.of(managerPkg)));
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), eq(mExecutor), any());

        final AtomicReference<Set<SignedPackage>> successResult = new AtomicReference<>();
        mManager.fetchAllowlistForUser(userId, successResult::set);

        assertThat(successResult.get()).containsExactly(managerPkg);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testListeners_registrationAndCleanup() {
        final int userId = 0;
        final UnderstanderAllowlistManager.Listener listener =
                mock(UnderstanderAllowlistManager.Listener.class);

        assertThat(mInjector.hasDeviceConfigListener()).isFalse();
        verify(mAllowlistManager, never()).addOnAllowlistChangedListener(any(), any(), any());

        mManager.registerListener(userId, listener);
        assertThat(mInjector.hasDeviceConfigListener()).isTrue();
        verify(mAllowlistManager).addOnAllowlistChangedListener(any(), any(), any());

        mManager.unregisterListener(listener);
        assertThat(mInjector.hasDeviceConfigListener()).isFalse();
        verify(mAllowlistManager).removeOnAllowlistChangedListener(any());
    }

    @Test
    @DisableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testFlagDisabled_returnsFallbackWithoutQuerying() {
        mInjector.setDeviceConfigValue("com.agent.default");
        mManager = new UnderstanderAllowlistManager(mInjector, mExecutor);

        final AtomicReference<Set<SignedPackage>> result = new AtomicReference<>();
        mManager.fetchAllowlistForUser(0, result::set);

        final SignedPackage defaultPkg = new SignedPackage("com.agent.default", null);
        assertThat(result.get()).containsExactly(defaultPkg);
        verify(mAllowlistManager, never()).queryAllowlist(any(), any(), any());
    }



    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testDump_outputsEffectiveAllowlists() {
        final int userId = 0;
        mInjector.setDeviceConfigValue("com.agent.dc");
        mManager = new UnderstanderAllowlistManager(mInjector, mExecutor);

        final SignedPackage pkg = new SignedPackage("com.agent.manager", null);
        doAnswer(invocation -> {
            Consumer<AllowlistResponse> callback = invocation.getArgument(2);
            callback.accept(createSuccessResponse(List.of(pkg)));
            return null;
        }).when(mAllowlistManager).queryAllowlist(any(), eq(mExecutor), any());

        mManager.fetchAllowlistForUser(userId, packages -> {});

        final StringWriter out = new StringWriter();
        mManager.dump(new PrintWriter(out));
        final String dump = out.toString();

        assertThat(dump).contains("Agent allowlists");
        assertThat(dump).contains("User 0:");
        assertThat(dump).contains("com.agent.manager");
    }

    @Test
    public void testDump_empty_outputsHeaderOnly() {
        mManager = new UnderstanderAllowlistManager(mInjector, mExecutor);

        final StringWriter out = new StringWriter();
        mManager.dump(new PrintWriter(out));
        final String dump = out.toString();

        assertThat(dump).contains("Agent allowlists");
        assertThat(dump).doesNotContain("User ");
    }

    private static AllowlistResponse createSuccessResponse(List<SignedPackage> packages) {
        final Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(
                AllowlistManager.RESPONSE_KEY_ALLOWED_PACKAGES,
                new ArrayList<>(packages));
        return new AllowlistResponse(AllowlistManager.RESPONSE_STATUS_SUCCESS, bundle);
    }

    private static AllowlistResponse createErrorResponse() {
        return new AllowlistResponse(AllowlistManager.RESPONSE_STATUS_ERROR_PROVIDER, new Bundle());
    }

    private static class TestInjector implements UnderstanderAllowlistManager.Injector {
        private final AllowlistManager mAllowlistManager;
        private final Resources mResources;
        private String mDeviceConfigValue = null;
        private boolean mDeviceConfigExplicitlySet = false;
        private final List<DeviceConfig.OnPropertiesChangedListener> mListeners = new ArrayList<>();

        TestInjector(AllowlistManager allowlistManager, Resources resources) {
            mAllowlistManager = allowlistManager;
            mResources = resources;
        }

        void setDeviceConfigValue(String val) {
            mDeviceConfigValue = val;
            mDeviceConfigExplicitlySet = true;
        }

        void triggerDeviceConfigChange(String newAllowlist) {
            setDeviceConfigValue(newAllowlist);
            final DeviceConfig.Properties properties = new DeviceConfig.Properties(
                    FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                    Map.of(FeatureConstants.KEY_AGENT_UNDERSTANDER_ALLOWLIST, newAllowlist));
            for (DeviceConfig.OnPropertiesChangedListener listener : new ArrayList<>(mListeners)) {
                listener.onPropertiesChanged(properties);
            }
        }

        boolean hasDeviceConfigListener() {
            return !mListeners.isEmpty();
        }

        @NonNull
        @Override
        public AllowlistManager getAllowlistManager() {
            return mAllowlistManager;
        }

        @NonNull
        @Override
        public Resources getResources() {
            return mResources;
        }

        @Override
        public String getDeviceConfigAllowlist(String defaultValue) {
            return mDeviceConfigExplicitlySet ? mDeviceConfigValue : defaultValue;
        }

        @Override
        public void addDeviceConfigPropertiesChangedListener(
                Executor executor,
                DeviceConfig.OnPropertiesChangedListener listener) {
            mListeners.add(listener);
        }

        @Override
        public void removeDeviceConfigPropertiesChangedListener(
                DeviceConfig.OnPropertiesChangedListener listener) {
            mListeners.remove(listener);
        }
    }
}
