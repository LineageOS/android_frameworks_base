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

package com.android.mediaroutertest;

import static com.android.mediaroutertest.StubMediaRoute2ProviderService.ROUTE_ID_AUDIO_PROJECTION;

import static com.google.common.truth.Truth.assertThat;

import android.Manifest;
import android.app.UiAutomation;
import android.content.Context;
import android.media.MediaRoute2Info;
import android.media.MediaRouter2;
import android.media.MediaRouter2.ScanRequest;
import android.media.MediaRouter2.ScanToken;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.text.TextUtils;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.compatibility.common.util.PollingCheck;
import com.android.media.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Set;
import java.util.concurrent.Callable;

/**
 * {@link MediaRouter2} tests that cover the integration between the MediaRouter2 and the
 * system_server counterparts.
 */
@RunWith(AndroidJUnit4.class)
public class MediaRouter2IntegrationTests {

    private static final int TIMEOUT_MS = 10000;

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private Context mContext;
    private UiAutomation mUiAutomation;
    private MediaRouter2 mProxyRouter;
    private ScanToken mScanToken;

    @Before
    public void setUp() throws Exception {
        waitOrFail("Service was running before the test started.", () -> !isMr2ServiceRunning());
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mUiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        mUiAutomation.adoptShellPermissionIdentity(
                Manifest.permission.MEDIA_CONTENT_CONTROL,
                Manifest.permission.MODIFY_AUDIO_ROUTING);
        mProxyRouter = MediaRouter2.getInstance(mContext, MediaRouter2.PACKAGE_NAME_SYSTEM);
    }

    @After
    public void tearDown() throws Exception {
        if (mScanToken != null) {
            mProxyRouter.cancelScanRequest(mScanToken);
            mScanToken = null;
        }
        if (mProxyRouter != null) {
            mProxyRouter.getSystemController().release();
        }
        MediaRouter2.resetStateForTesting();
        mUiAutomation.dropShellPermissionIdentity();
        waitOrFail("Service still running after tearDown completed.", () -> !isMr2ServiceRunning());
    }

    @Test
    @LargeTest
    @RequiresFlagsEnabled(Flags.FLAG_ENABLE_MIRRORING_IN_MEDIA_ROUTER_2)
    public void testServiceUnbindsOnSessionRelease() throws Exception {
        ScanRequest scanRequest =
                new ScanRequest.Builder()
                        .setRoutingTypes(Set.of(MediaRoute2Info.ROUTING_TYPE_AUDIO_PROJECTION))
                        .setScreenOffScan(true)
                        .build();

        mScanToken = mProxyRouter.requestScan(scanRequest);
        waitOrFail("Service didn't start.", this::isMr2ServiceRunning);
        waitOrFail(
                "Route ROUTE_ID_AUDIO_PROJECTION not discovered.",
                () -> getAudioProjectionRoute() != null);
        MediaRoute2Info route = getAudioProjectionRoute();
        assertThat(route).isNotNull();
        mProxyRouter.transferTo(route);
        waitOrFail(
                "Timed out transferring to audio projection route.",
                () ->
                        mProxyRouter.getSystemController().getSelectedRoutes().stream()
                                .anyMatch(r -> TextUtils.equals(r.getId(), route.getId())));
        mProxyRouter.cancelScanRequest(mScanToken);
        mScanToken = null;
        waitOrFail("Service was unbound before session release.", this::isMr2ServiceRunning);
        mProxyRouter.getSystemController().release();

        waitOrFail("Service didn't stop after session release.", () -> !isMr2ServiceRunning());
    }

    private boolean isMr2ServiceRunning() {
        return StubMediaRoute2ProviderService.getInstance() != null;
    }

    private void waitOrFail(String message, Callable<Boolean> condition) throws Exception {
        PollingCheck.check(message, TIMEOUT_MS, condition);
    }

    private MediaRoute2Info getAudioProjectionRoute() {
        return mProxyRouter.getRoutes().stream()
                .filter(r -> r.getOriginalId().contains(ROUTE_ID_AUDIO_PROJECTION))
                .findFirst()
                .orElse(null);
    }
}
