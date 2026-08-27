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
import static android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION;
import static android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AppInteractionAccessServiceInterface;
import android.app.AppInteractionManager;
import android.app.AppInteractionManagerInternal;
import android.app.IOnAppInteractionAccessChangeListener;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.computercontrol.ComputerControlConsentManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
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
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Map;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlConsentControllerTest {

    private static final long TIMEOUT_MILLIS = 1000L;

    private static final int TEST_ACCESS_FLAGS_MASK =
            AppInteractionManager.ACCESS_FLAG_MASK_USER
                    | AppInteractionManager.ACCESS_FLAG_ONE_TIME
                    | AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private PackageManager mPackageManager;
    @Mock
    private ComputerControlDataStore mDataStore;
    @Mock
    private PermissionManagerServiceInterface mPermissionManager;
    @Mock
    private AppInteractionAccessServiceInterface mAppInteractionAccessService;
    @Mock
    private ComputerControlPackageManager mComputerControlPackageManager;
    @Mock
    private ComputerControlConsentController.ConsentChangeListener mConsentChangeListener;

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
                MoreExecutors.directExecutor(), mDataStore, mPermissionManager,
                mAppInteractionAccessService, mComputerControlPackageManager);
        mConsentController.setConsentChangeListener(mConsentChangeListener);
        mConsentController.initialize();
    }

    @After
    public void tearDown() throws Exception {
        mMockitoSession.close();
    }

    @Test
    @DisableFlags({FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void getUserConsent_legacy_returnsAllowedIfAdded() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        assertEquals(ComputerControlConsentManager.DEFAULT,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);

        assertEquals(ComputerControlConsentManager.ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    @DisableFlags({FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void getUserConsent_legacy_notAllowed_returnsNotAllowed() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.NOT_ALLOWED);

        assertEquals(ComputerControlConsentManager.NOT_ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    @DisableFlags({FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void getUserConsent_legacy_testAgent_returnsAllowed() throws Exception {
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

        assertEquals(ComputerControlConsentManager.ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    @DisableFlags({FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void getUserConsents_legacy_returnsCorrectMap() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg1 = "com.target1";
        String targetPkg2 = "com.target2";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg1,
                ComputerControlConsentManager.ALLOWED);
        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg2,
                ComputerControlConsentManager.ALLOWED);

        Map<String, Integer> result = mConsentController.getUserConsents(agentUid, agentPkg);
        assertEquals(2, result.size());
        assertEquals(ComputerControlConsentManager.ALLOWED, (int) result.get(targetPkg1));
        assertEquals(ComputerControlConsentManager.ALLOWED, (int) result.get(targetPkg2));
    }

    @Test
    @DisableFlags({FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void setUserConsent_legacy_notAllowed_triggersCallback() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.NOT_ALLOWED);

        assertEquals(ComputerControlConsentManager.NOT_ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
        verify(mConsentChangeListener).onConsentChanged(agentUid);
    }

    @Test
    @DisableFlags({FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void clearAllUserConsents_legacy_clearsListAndTriggersCallback() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);
        Mockito.reset(mConsentChangeListener);

        mConsentController.clearAllUserConsents(agentUid, agentPkg);

        assertEquals(ComputerControlConsentManager.DEFAULT,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
        verify(mConsentChangeListener).onConsentChanged(agentUid);
    }

    @Test
    @DisableFlags({FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void initialize_legacy_loadsPersistedAutomatableList() {
        int agentUid = 12345;
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        SparseArray<Map<String, Map<String, Integer>>> persistedData = new SparseArray<>();
        Map<String, Map<String, Integer>> agentMap = new ArrayMap<>();
        Map<String, Integer> targetMap = new ArrayMap<>();
        targetMap.put(targetPkg, ComputerControlConsentManager.ALLOWED);
        agentMap.put(agentPkg, targetMap);
        persistedData.put(agentUid, agentMap);

        when(mDataStore.readAutomatableAppList()).thenReturn(persistedData);

        mConsentController.initialize();
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertEquals(ComputerControlConsentManager.ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    @DisableFlags({FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void setUserConsent_legacy_persistsData() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);
        SystemClock.sleep(TIMEOUT_MILLIS);

        ArgumentCaptor<SparseArray<Map<String, Map<String, Integer>>>> captor =
                ArgumentCaptor.forClass(SparseArray.class);
        verify(mDataStore).writeAutomatableAppList(captor.capture());
        SparseArray<Map<String, Map<String, Integer>>> capturedData = captor.getValue();
        assertEquals(1, capturedData.size());
        assertEquals(agentUid, capturedData.keyAt(0));
        Map<String, Map<String, Integer>> agentMap = capturedData.valueAt(0);
        assertTrue(agentMap.containsKey(agentPkg));
        assertEquals(ComputerControlConsentManager.ALLOWED,
                (int) agentMap.get(agentPkg).get(targetPkg));
    }

    @Test
    @EnableFlags({FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED,
            FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void getUserConsent_migration_accessAllowed_returnsAllowed() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        when(mAppInteractionAccessService.checkAccess(eq(agentPkg), eq(targetPkg), eq(userId),
                anyBoolean())).thenReturn(AppInteractionManagerInternal.ACCESS_ALLOWED);
        assertEquals(ComputerControlConsentManager.ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    @EnableFlags({FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED,
            FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void getUserConsent_migration_accessDenied_returnsNotAllowed() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        when(mAppInteractionAccessService.checkAccess(eq(agentPkg), eq(targetPkg), eq(userId),
                anyBoolean())).thenReturn(AppInteractionManagerInternal.ACCESS_DENIED);
        assertEquals(ComputerControlConsentManager.NOT_ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    @EnableFlags({FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED,
            FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void getUserConsent_migration_accessRequestable_returnsDefault() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        when(mAppInteractionAccessService.checkAccess(eq(agentPkg), eq(targetPkg), eq(userId),
                anyBoolean())).thenReturn(AppInteractionManagerInternal.ACCESS_REQUESTABLE);
        assertEquals(ComputerControlConsentManager.DEFAULT,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    @EnableFlags({FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED,
            FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void getUserConsents_migration_returnsCheckedAccessMapForTargets() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg1 = "com.target1";
        String targetPkg2 = "com.target2";
        String targetPkg3 = "com.target3";
        int userId = UserHandle.getUserId(agentUid);

        when(mComputerControlPackageManager.getTargetPackageNamesForInteractor(agentPkg, userId))
                .thenReturn(List.of(targetPkg1, targetPkg2, targetPkg3));
        when(mAppInteractionAccessService.checkAccess(eq(agentPkg), eq(targetPkg1), eq(userId),
                anyBoolean())).thenReturn(AppInteractionManagerInternal.ACCESS_ALLOWED);
        when(mAppInteractionAccessService.checkAccess(eq(agentPkg), eq(targetPkg2), eq(userId),
                anyBoolean())).thenReturn(AppInteractionManagerInternal.ACCESS_DENIED);
        when(mAppInteractionAccessService.checkAccess(eq(agentPkg), eq(targetPkg3), eq(userId),
                anyBoolean())).thenReturn(AppInteractionManagerInternal.ACCESS_REQUESTABLE);

        Map<String, Integer> result = mConsentController.getUserConsents(agentUid, agentPkg);
        assertEquals(3, result.size());
        assertEquals(ComputerControlConsentManager.ALLOWED, (int) result.get(targetPkg1));
        assertEquals(ComputerControlConsentManager.NOT_ALLOWED, (int) result.get(targetPkg2));
        assertEquals(ComputerControlConsentManager.DEFAULT, (int) result.get(targetPkg3));
    }

    @Test
    @EnableFlags({FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED,
            FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void getUserConsents_migration_noTargets_returnsEmptyMap() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        int userId = UserHandle.getUserId(agentUid);

        when(mComputerControlPackageManager.getTargetPackageNamesForInteractor(agentPkg, userId))
                .thenReturn(null);

        Map<String, Integer> result = mConsentController.getUserConsents(agentUid, agentPkg);
        assertTrue(result.isEmpty());
    }

    @Test
    @EnableFlags({FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED,
            FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void setUserConsent_migration_allowed_updatesAppInteractionAccessService() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);

        verify(mAppInteractionAccessService).updateAccessFlags(
                eq(agentPkg), eq(userId), eq(targetPkg), eq(userId),
                eq(TEST_ACCESS_FLAGS_MASK),
                eq(AppInteractionManager.ACCESS_FLAG_USER_GRANTED));
    }

    @Test
    @EnableFlags({FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED,
            FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void setUserConsent_migration_notAllowed_updatesAppInteractionAccessService() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.NOT_ALLOWED);

        verify(mAppInteractionAccessService).updateAccessFlags(
                eq(agentPkg), eq(userId), eq(targetPkg), eq(userId),
                eq(TEST_ACCESS_FLAGS_MASK),
                eq(AppInteractionManager.ACCESS_FLAG_USER_REVOKED
                        | AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE));
    }

    @Test
    @EnableFlags({FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED,
            FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void setUserConsent_migration_default_updatesServiceWithOneTimeFlag() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.DEFAULT);

        verify(mAppInteractionAccessService).updateAccessFlags(
                eq(agentPkg), eq(userId), eq(targetPkg), eq(userId),
                eq(TEST_ACCESS_FLAGS_MASK),
                eq(AppInteractionManager.ACCESS_FLAG_ONE_TIME));
    }

    @Test
    @EnableFlags({FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED,
            FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void clearAllUserConsents_migration_clearsAppInteractionAccessFlags() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        Map<String, Integer> targetFlagsMap = new ArrayMap<>();
        targetFlagsMap.put(targetPkg, AppInteractionManager.ACCESS_FLAG_USER_GRANTED);
        when(mAppInteractionAccessService.getInteractorAccessFlags(agentPkg, userId))
                .thenReturn(targetFlagsMap);

        mConsentController.clearAllUserConsents(agentUid, agentPkg);

        verify(mAppInteractionAccessService).updateAccessFlags(
                eq(agentPkg), eq(userId), eq(targetPkg), eq(userId),
                eq(TEST_ACCESS_FLAGS_MASK),
                eq(0));
    }

    @Test
    @EnableFlags({FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED,
            FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION})
    public void onAppInteractionAccessChanged_migration_triggersConsentChanged()
            throws Exception {
        int agentUid = Process.myUid();

        ArgumentCaptor<IOnAppInteractionAccessChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnAppInteractionAccessChangeListener.class);
        verify(mAppInteractionAccessService).addOnAccessChangedListener(
                listenerCaptor.capture(), eq(UserHandle.USER_ALL));

        listenerCaptor.getValue().onAppInteractionAccessChanged(agentUid);

        verify(mConsentChangeListener).onConsentChanged(agentUid);
    }
}
