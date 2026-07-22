/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.extensions.computercontrol;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertThrows;

import android.companion.virtual.IVirtualDeviceManager;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.computercontrol.ComputerControlConsentManager;
import android.companion.virtual.computercontrol.IComputerControlConsentManager;
import android.companion.virtualdevice.flags.Flags;
import android.content.pm.PackageManager;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.TestableContext;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.concurrent.Executors;

@RunWith(AndroidJUnit4.class)
public class ComputerControlExtensionsTest {
    private static final String SESSION_NAME = "test";
    private static final List<String> TARGET_PACKAGE_NAMES = List.of("com.android.foo");

    @Rule
    public SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final TestableContext mContext = spy(
            new TestableContext(InstrumentationRegistry.getInstrumentation().getTargetContext()));

    @Mock private PackageManager mPackageManager;
    @Mock private IVirtualDeviceManager mIVirtualDeviceManager;
    @Mock private IComputerControlConsentManager mIComputerControlConsentManager;
    @Mock private ComputerControlSession.Callback mSessionCallback;

    private ComputerControlSession.Params mParams;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);

        when(mPackageManager.hasSystemFeature(
                PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS))
                .thenReturn(true);
        mContext.setMockPackageManager(mPackageManager);
        mContext.addMockSystemService(VirtualDeviceManager.class,
                new VirtualDeviceManager(mIVirtualDeviceManager, mContext));
        when(mIVirtualDeviceManager.isComputerControlAvailable(any())).thenReturn(true);

        mParams = new ComputerControlSession.Params.Builder(mContext)
                .setName(SESSION_NAME)
                .setTargetPackageNames(TARGET_PACKAGE_NAMES)
                .build();
    }

    @After
    public void tearDown() throws Exception {
        mMockitoSession.close();
    }

    @Test
    public void testGetVersion() {
        assertThat(ComputerControlExtensions.getVersion())
                .isEqualTo(VirtualDeviceManager.COMPUTER_CONTROL_VERSION);
    }

    @Test
    public void getInstance_missingVirtualDeviceManager_returnsNull() {
        mContext.addMockSystemService(VirtualDeviceManager.class, null);
        assertThat(ComputerControlExtensions.getInstance(mContext)).isNull();
    }

    @Test
    public void getInstance_missingSystemFeature_returnsNull() {
        when(mPackageManager.hasSystemFeature(
                     PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS))
                .thenReturn(false);

        assertThat(ComputerControlExtensions.getInstance(mContext)).isNull();
    }

    @Test
    public void getInstance_noAccess_returnsNonNull() throws Exception {
        when(mIVirtualDeviceManager.isComputerControlAvailable(any())).thenReturn(false);
        assertThat(ComputerControlExtensions.getInstance(mContext)).isNotNull();
    }

    @Test
    public void getInstance_returnsNonNull() {
        assertThat(ComputerControlExtensions.getInstance(mContext)).isNotNull();
    }

    @EnableFlags({Flags.FLAG_COMPUTER_CONTROL_SUPPORT_V5, Flags.FLAG_COMPUTER_CONTROL_REQUIRE_V5})
    @Test
    public void getInstance_withRequireV5_isNotNull() {
        assertThat(ComputerControlExtensions.getInstance(mContext, 4)).isNotNull();
    }

    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ACCESS)
    @Test
    public void isSessionCreationAvailable_noAccess_returnsFalse() throws Exception {
        when(mIVirtualDeviceManager.isComputerControlAvailable(any())).thenReturn(false);
        assertThat(ComputerControlExtensions.isSessionCreationAvailable(mContext)).isFalse();
    }


    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_ACCESS)
    @Test
    public void isSessionCreationAvailable_withAccess_returnsTrue() throws Exception {
        when(mIVirtualDeviceManager.isComputerControlAvailable(any())).thenReturn(true);
        assertThat(ComputerControlExtensions.isSessionCreationAvailable(mContext)).isTrue();
    }

    @Test
    public void requestSession_withNullParams_throwsNullPointerException() {
        ComputerControlExtensions extensions = ComputerControlExtensions.getInstance(mContext);
        assertThrows(NullPointerException.class, () ->
                extensions.requestSession(
                        null, Executors.newSingleThreadExecutor(), mSessionCallback));
    }

    @Test
    public void requestSession_withNullExecutor_throwsNullPointerException() {
        ComputerControlExtensions extensions = ComputerControlExtensions.getInstance(mContext);
        assertThrows(NullPointerException.class, () ->
                extensions.requestSession(mParams, null, mSessionCallback));
    }

    @Test
    public void requestSession_withNullCallback_throwsNullPointerException() {
        ComputerControlExtensions extensions = ComputerControlExtensions.getInstance(mContext);
        assertThrows(NullPointerException.class, () ->
                extensions.requestSession(mParams, Executors.newSingleThreadExecutor(), null));
    }

    @Test
    public void requestSession_requestsSession() throws Exception {
        ComputerControlExtensions extensions = ComputerControlExtensions.getInstance(mContext);
        extensions.requestSession(mParams, Executors.newSingleThreadExecutor(), mSessionCallback);
        verify(mIVirtualDeviceManager).requestComputerControlSession(any(), any(), any(), any());
    }

    @Test
    public void isPackageTargetable_callsVDM() throws Exception {
        ComputerControlExtensions extensions = ComputerControlExtensions.getInstance(mContext);
        String targetPackage = "com.android.target";
        int userId = mContext.getUser().getIdentifier();
        when(mIVirtualDeviceManager.isPackageTargetableForComputerControlAutomation(
                any(), eq(userId), any()))
                .thenReturn(true);

        boolean targetable = extensions.isPackageTargetable(mContext, targetPackage);

        assertThat(targetable).isTrue();
        verify(mIVirtualDeviceManager).isPackageTargetableForComputerControlAutomation(
                eq(targetPackage), eq(userId), any());
    }

    @Test
    public void getUserConsent_callsVDM_andConsentManager() throws Exception {
        ComputerControlExtensions extensions = ComputerControlExtensions.getInstance(mContext);
        String targetPackage = "com.android.target";
        when(mIVirtualDeviceManager.getComputerControlConsentManager())
                .thenReturn(mIComputerControlConsentManager);
        when(mIComputerControlConsentManager.getUserConsent(anyInt(), anyString(),
                eq(targetPackage))).thenReturn(ComputerControlConsentManager.ALLOWED);

        int consent = extensions.getConsentStateForTarget(mContext, targetPackage);

        assertThat(consent).isEqualTo(ComputerControlExtensions.CONSENT_ALLOWED);
        verify(mIComputerControlConsentManager).getUserConsent(anyInt(), anyString(),
                eq(targetPackage));
    }

    @Test
    public void testComputerControlVersion_matchesFlagState() {
        int expectedVersion = Flags.computerControlSupportV6() ? 6
                : Flags.computerControlSupportV5() ? 5 : 4;
        assertThat(VirtualDeviceManager.COMPUTER_CONTROL_VERSION).isEqualTo(expectedVersion);
    }
}
