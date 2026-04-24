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

package com.android.server.companion.virtual.computercontrol;

import static android.Manifest.permission.ACCESS_COMPUTER_CONTROL;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtualdevice.flags.Flags;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArrayMap;
import android.util.SparseArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.pm.permission.PermissionManagerServiceInterface;

import com.google.common.util.concurrent.MoreExecutors;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlConsentControllerTest {

    private static final long TIMEOUT_MILLIS = 1000L;

    @Mock
    private PackageManager mPackageManager;
    @Mock
    private ComputerControlDataStore mDataStore;
    @Mock
    private PermissionManagerServiceInterface mPermissionManager;
    @Mock
    private ComputerControlConsentController.ConsentRevocationListener mConsentRevocationListener;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private AutoCloseable mMockitoSession;
    private ComputerControlConsentController mConsentController;
    private Context mSpyContext;
    private final Context mContext =
            InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Before
    public void setUp() {
        mMockitoSession = MockitoAnnotations.openMocks(this);
        mSpyContext = spy(new ContextWrapper(mContext));
        doReturn(mSpyContext).when(mSpyContext).createContextAsUser(any(), anyInt());
        doReturn(mPackageManager).when(mSpyContext).getPackageManager();

        when(mDataStore.readAutomatableAppList()).thenReturn(new SparseArray<>());

        mConsentController = new ComputerControlConsentController(mSpyContext,
                MoreExecutors.directExecutor(), mDataStore, mPermissionManager);
        mConsentController.setConsentRevocationListener(mConsentRevocationListener);
        mConsentController.initialize();
    }

    @After
    public void tearDown() throws Exception {
        mMockitoSession.close();
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_PER_APP_CONSENT)
    public void isPackageAutomatableByAgent_perAppConsentDisabled_returnsTrue() {
        assertTrue(mConsentController.doesAgentHaveConsentToAutomateTargetApp(
                Process.myUid(), "com.agent", "com.target"));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_PER_APP_CONSENT)
    public void isPackageAutomatableByAgent_perAppConsentEnabled_returnsTrueIfAdded() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        assertFalse(mConsentController.doesAgentHaveConsentToAutomateTargetApp(
                agentUid, agentPkg, targetPkg));
        mConsentController.addAppToAutomatableAppListForAgent(agentUid, agentPkg, targetPkg);

        assertTrue(mConsentController.doesAgentHaveConsentToAutomateTargetApp(
                agentUid, agentPkg, targetPkg));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_PER_APP_CONSENT)
    public void doesAgentHaveConsentToAutomateTargetApp_testAgent_returnsTrue()
            throws Exception {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        // Agent is testOnly and doesn't have permission (or is shell)
        when(mPermissionManager.checkUidPermission(eq(agentUid), eq(ACCESS_COMPUTER_CONTROL),
                eq(VirtualDeviceManager.PERSISTENT_DEVICE_ID_DEFAULT)))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        ApplicationInfo agentInfo = new ApplicationInfo();
        agentInfo.flags |= ApplicationInfo.FLAG_TEST_ONLY;
        when(mPackageManager.getApplicationInfo(eq(agentPkg), any())).thenReturn(agentInfo);

        // Target is testOnly
        ApplicationInfo targetInfo = new ApplicationInfo();
        targetInfo.flags |= ApplicationInfo.FLAG_TEST_ONLY;
        when(mPackageManager.getApplicationInfo(eq(targetPkg), any())).thenReturn(targetInfo);

        assertTrue(mConsentController.doesAgentHaveConsentToAutomateTargetApp(
                agentUid, agentPkg, targetPkg));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_PER_APP_CONSENT)
    public void getAutomatableAppListForAgent_returnsCorrectList() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg1 = "com.target1";
        String targetPkg2 = "com.target2";

        mConsentController.addAppToAutomatableAppListForAgent(agentUid, agentPkg, targetPkg1);
        mConsentController.addAppToAutomatableAppListForAgent(agentUid, agentPkg, targetPkg2);

        String[] result = mConsentController.getAutomatableAppListForAgent(agentUid, agentPkg);
        assertEquals(2, result.length);
        List<String> resultList = List.of(result);
        assertTrue(resultList.contains(targetPkg1));
        assertTrue(resultList.contains(targetPkg2));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_PER_APP_CONSENT)
    public void removeAppFromAutomatableAppListForAgent_removesAppAndTriggersCallback() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.addAppToAutomatableAppListForAgent(agentUid, agentPkg, targetPkg);
        mConsentController.removeAppFromAutomatableAppListForAgent(agentUid, agentPkg, targetPkg);

        assertFalse(mConsentController.doesAgentHaveConsentToAutomateTargetApp(agentUid, agentPkg,
                targetPkg));
        verify(mConsentRevocationListener).onConsentRevoked(agentUid, agentPkg);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_PER_APP_CONSENT)
    public void clearAutomatableAppListForAgent_clearsListAndTriggersCallback() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.addAppToAutomatableAppListForAgent(agentUid, agentPkg, targetPkg);
        mConsentController.clearAutomatableAppListForAgent(agentUid, agentPkg);

        assertFalse(mConsentController.doesAgentHaveConsentToAutomateTargetApp(
                agentUid, agentPkg, targetPkg));
        verify(mConsentRevocationListener).onConsentRevoked(agentUid, agentPkg);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_PER_APP_CONSENT)
    public void initialize_loadsPersistedAutomatableList() {
        int agentUid = 12345;
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        SparseArray<Map<String, Set<String>>> persistedData = new SparseArray<>();
        Map<String, Set<String>> agentMap = new ArrayMap<>();
        agentMap.put(agentPkg, Set.of(targetPkg));
        persistedData.put(agentUid, agentMap);

        when(mDataStore.readAutomatableAppList()).thenReturn(persistedData);

        // Re-initialize controller to trigger data loading
        mConsentController.initialize();
        // Wait for background thread
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertTrue(mConsentController.doesAgentHaveConsentToAutomateTargetApp(agentUid, agentPkg,
                targetPkg));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_PER_APP_CONSENT)
    public void addAppToAutomatableAppListForAgent_persistsData() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.addAppToAutomatableAppListForAgent(agentUid, agentPkg, targetPkg);
        // Wait for background thread
        SystemClock.sleep(TIMEOUT_MILLIS);

        ArgumentCaptor<SparseArray<Map<String, Set<String>>>> captor =
                ArgumentCaptor.forClass(SparseArray.class);
        verify(mDataStore).writeAutomatableAppList(captor.capture());
        SparseArray<Map<String, Set<String>>> capturedData = captor.getValue();
        assertEquals(1, capturedData.size());
        assertEquals(agentUid, capturedData.keyAt(0));
        Map<String, Set<String>> agentMap = capturedData.valueAt(0);
        assertTrue(agentMap.containsKey(agentPkg));
        assertTrue(agentMap.get(agentPkg).contains(targetPkg));
    }
}
