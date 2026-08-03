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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AppInteractionAccessServiceInterface;
import android.app.AppInteractionManager;
import android.app.IOnAppInteractionAccessChangeListener;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.computercontrol.ComputerControlConsentManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.Presubmit;
import android.util.ArrayMap;
import android.util.SparseArray;
import android.util.SparseIntArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.permission.PermissionManagerServiceInterface;

import com.google.common.util.concurrent.MoreExecutors;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Map;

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
    private AppInteractionAccessServiceInterface mAppInteractionAccessService;
    @Mock
    private UserManager mUserManager;
    @Mock
    private UserManagerInternal mUserManagerInternal;
    @Mock
    private ComputerControlConsentController.ConsentRevocationListener mConsentRevocationListener;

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
        doReturn(mUserManager).when(mSpyContext).getSystemService(UserManager.class);
        when(mUserManager.getAliveUsers()).thenReturn(List.of(new UserInfo(0, "User 0", 0)));
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.addService(UserManagerInternal.class, mUserManagerInternal);

        when(mDataStore.readAutomatableAppList()).thenReturn(new SparseArray<>());

        mConsentController = new ComputerControlConsentController(mSpyContext,
                MoreExecutors.directExecutor(), mDataStore, mPermissionManager,
                mAppInteractionAccessService);
        mConsentController.setConsentRevocationListener(mConsentRevocationListener);
        mConsentController.initialize();
    }

    @After
    public void tearDown() throws Exception {
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        mMockitoSession.close();
    }

    @Test
    public void getUserConsent_perAppConsentEnabled_returnsAllowedIfAdded() {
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
    public void getUserConsent_notAllowed_returnsNotAllowed() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.NOT_ALLOWED);

        assertEquals(ComputerControlConsentManager.NOT_ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    public void getUserConsent_testAgent_returnsAllowed()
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

        assertEquals(ComputerControlConsentManager.ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    public void getUserConsents_returnsCorrectMap() {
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
    public void getComputerControlConsentStates_returnsCorrectMapWithMostRestrictiveState()
            throws Exception {
        int userId = UserHandle.getUserId(Process.myUid());
        int agentUid1 = UserHandle.getUid(userId, 10001);
        int agentUid2 = UserHandle.getUid(userId, 10002);
        int otherUserUid = UserHandle.getUid(userId + 1, 10001);

        String agentPkg1A = "com.agent1a";
        String agentPkg1B = "com.agent1b";
        String agentPkg2 = "com.agent2";
        String targetPkg1 = "com.target1";
        String targetPkg2 = "com.target2";

        int targetUid1 = UserHandle.getUid(userId, 20001);
        int targetUid2 = UserHandle.getUid(userId, 20002);

        // We use a single mock PackageManager, so targetPkg1 will resolve to targetUid1
        // even when queried for the other user.
        when(mPackageManager.getPackageUid(targetPkg1, 0)).thenReturn(targetUid1);
        when(mPackageManager.getPackageUid(targetPkg2, 0)).thenReturn(targetUid2);

        // Same UID (agentUid1) with 2 package names: ALLOWED vs NOT_ALLOWED for targetPkg1
        mConsentController.setUserConsent(agentUid1, agentPkg1A, targetPkg1,
                ComputerControlConsentManager.ALLOWED);
        mConsentController.setUserConsent(agentUid1, agentPkg1B, targetPkg1,
                ComputerControlConsentManager.NOT_ALLOWED);

        // Different UID (agentUid2)
        mConsentController.setUserConsent(agentUid2, agentPkg2, targetPkg2,
                ComputerControlConsentManager.DEFAULT);

        // Other user UID
        mConsentController.setUserConsent(otherUserUid, agentPkg1A, targetPkg1,
                ComputerControlConsentManager.ALLOWED);

        SparseArray<SparseIntArray> result =
                mConsentController.getComputerControlConsentStates();

        assertEquals(3, result.size());

        // Verify agentUid1
        SparseIntArray consents1 = result.get(agentUid1);
        assertNotNull(consents1);
        assertEquals(1, consents1.size());
        assertEquals(ComputerControlConsentManager.NOT_ALLOWED, consents1.get(targetUid1));

        // Verify agentUid2
        SparseIntArray consents2 = result.get(agentUid2);
        assertNotNull(consents2);
        assertEquals(1, consents2.size());
        assertEquals(ComputerControlConsentManager.DEFAULT, consents2.get(targetUid2));

        // Verify otherUserUid (resolves to targetUid1 due to single PM mock)
        SparseIntArray consents3 = result.get(otherUserUid);
        assertNotNull(consents3);
        assertEquals(1, consents3.size());
        assertEquals(ComputerControlConsentManager.ALLOWED, consents3.get(targetUid1));
    }

    @Test
    public void setUserConsent_notAllowed_triggersCallback() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);
        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.NOT_ALLOWED);

        assertEquals(ComputerControlConsentManager.NOT_ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
        verify(mConsentRevocationListener).onConsentRevoked(agentUid, agentPkg);
    }

    @Test
    public void setUserConsent_default_doesNotTriggerCallback() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);
        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.DEFAULT);

        assertEquals(ComputerControlConsentManager.DEFAULT,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
        // No interaction with mConsentRevocationListener
    }

    @Test
    public void clearAllUserConsents_clearsListAndTriggersCallback() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);
        mConsentController.clearAllUserConsents(agentUid, agentPkg);

        assertEquals(ComputerControlConsentManager.DEFAULT,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
        verify(mConsentRevocationListener).onConsentRevoked(agentUid, agentPkg);
    }

    @Test
    public void initialize_loadsPersistedAutomatableList() {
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

        // Re-initialize controller to trigger data loading
        mConsentController.initialize();
        // Wait for background thread
        SystemClock.sleep(TIMEOUT_MILLIS);

        assertEquals(ComputerControlConsentManager.ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    public void setUserConsent_persistsData() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);
        // Wait for background thread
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

    private static final int TEST_ACCESS_FLAGS_MASK =
            AppInteractionManager.ACCESS_FLAG_MASK_USER
                    | AppInteractionManager.ACCESS_FLAG_ONE_TIME
                    | AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE;

    @Test
    public void setUserConsent_updatesAppInteractionAccessService() throws Exception {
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
    public void setUserConsent_notAllowed_updatesAppInteractionAccessService() throws Exception {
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
    public void setUserConsent_default_updatesAppInteractionAccessServiceWithOneTimeFlag()
            throws Exception {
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
    public void clearAllUserConsents_clearsAppInteractionAccessFlags() throws Exception {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);
        mConsentController.clearAllUserConsents(agentUid, agentPkg);

        verify(mAppInteractionAccessService).updateAccessFlags(
                eq(agentPkg), eq(userId), eq(targetPkg), eq(userId),
                eq(TEST_ACCESS_FLAGS_MASK),
                eq(0));
    }

    @Test
    public void setUserConsent_sameStateTwice_triggersCallbackOnlyOnce() {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);
        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.NOT_ALLOWED);
        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.NOT_ALLOWED);

        assertEquals(ComputerControlConsentManager.NOT_ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
        verify(mConsentRevocationListener, times(1)).onConsentRevoked(agentUid, agentPkg);
    }

    @Test
    public void onAppInteractionAccessChanged_updatesConsent() throws Exception {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        doReturn(new String[] { agentPkg }).when(mPackageManager).getPackagesForUid(agentUid);
        when(mAppInteractionAccessService.getInteractorAccessFlags(agentPkg, userId))
                .thenReturn(Map.of(targetPkg, AppInteractionManager.ACCESS_FLAG_USER_GRANTED));

        ArgumentCaptor<IOnAppInteractionAccessChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnAppInteractionAccessChangeListener.class);
        verify(mAppInteractionAccessService).addOnAccessChangedListener(
                listenerCaptor.capture(), eq(0));

        listenerCaptor.getValue().onAppInteractionAccessChanged(agentUid);

        assertEquals(ComputerControlConsentManager.ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    public void onAppInteractionAccessChanged_oneTimeFlag_updatesConsentToDefault()
            throws Exception {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);

        doReturn(new String[] { agentPkg }).when(mPackageManager).getPackagesForUid(agentUid);
        when(mAppInteractionAccessService.getInteractorAccessFlags(agentPkg, userId))
                .thenReturn(Map.of(targetPkg, AppInteractionManager.ACCESS_FLAG_ONE_TIME));

        ArgumentCaptor<IOnAppInteractionAccessChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnAppInteractionAccessChangeListener.class);
        verify(mAppInteractionAccessService).addOnAccessChangedListener(
                listenerCaptor.capture(), eq(0));

        listenerCaptor.getValue().onAppInteractionAccessChanged(agentUid);

        assertEquals(ComputerControlConsentManager.DEFAULT,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
    }

    @Test
    public void onAppInteractionAccessChanged_revokedFlag_updatesConsentAndTriggersCallback()
            throws Exception {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);

        doReturn(new String[] { agentPkg }).when(mPackageManager).getPackagesForUid(agentUid);
        when(mAppInteractionAccessService.getInteractorAccessFlags(agentPkg, userId))
                .thenReturn(Map.of(targetPkg, AppInteractionManager.ACCESS_FLAG_USER_REVOKED));

        ArgumentCaptor<IOnAppInteractionAccessChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnAppInteractionAccessChangeListener.class);
        verify(mAppInteractionAccessService).addOnAccessChangedListener(
                listenerCaptor.capture(), eq(0));

        listenerCaptor.getValue().onAppInteractionAccessChanged(agentUid);

        assertEquals(ComputerControlConsentManager.NOT_ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
        verify(mConsentRevocationListener, times(1)).onConsentRevoked(agentUid, agentPkg);
    }

    @Test
    public void onAppInteractionAccessChanged_unrequestableFlag_updatesConsentAndTriggersCallback()
            throws Exception {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);

        doReturn(new String[] { agentPkg }).when(mPackageManager).getPackagesForUid(agentUid);
        when(mAppInteractionAccessService.getInteractorAccessFlags(agentPkg, userId))
                .thenReturn(Map.of(targetPkg, AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE));

        ArgumentCaptor<IOnAppInteractionAccessChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnAppInteractionAccessChangeListener.class);
        verify(mAppInteractionAccessService).addOnAccessChangedListener(
                listenerCaptor.capture(), eq(0));

        listenerCaptor.getValue().onAppInteractionAccessChanged(agentUid);

        assertEquals(ComputerControlConsentManager.NOT_ALLOWED,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
        verify(mConsentRevocationListener, times(1)).onConsentRevoked(agentUid, agentPkg);
    }

    @Test
    public void onAppInteractionAccessChanged_zeroFlags_removesConsentFromMap()
            throws Exception {
        int agentUid = Process.myUid();
        String agentPkg = "com.agent";
        String targetPkg = "com.target";
        int userId = UserHandle.getUserId(agentUid);

        mConsentController.setUserConsent(agentUid, agentPkg, targetPkg,
                ComputerControlConsentManager.ALLOWED);
        assertEquals(1, mConsentController.getUserConsents(agentUid, agentPkg).size());

        doReturn(new String[] { agentPkg }).when(mPackageManager).getPackagesForUid(agentUid);
        when(mAppInteractionAccessService.getInteractorAccessFlags(agentPkg, userId))
                .thenReturn(Map.of(targetPkg, 0));

        ArgumentCaptor<IOnAppInteractionAccessChangeListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnAppInteractionAccessChangeListener.class);
        verify(mAppInteractionAccessService).addOnAccessChangedListener(
                listenerCaptor.capture(), eq(0));

        listenerCaptor.getValue().onAppInteractionAccessChanged(agentUid);

        assertEquals(ComputerControlConsentManager.DEFAULT,
                mConsentController.getUserConsent(agentUid, agentPkg, targetPkg));
        assertTrue(mConsentController.getUserConsents(agentUid, agentPkg).isEmpty());
    }

    @Test
    public void userLifecycleListener_onUserCreatedAndRemoved_registersAndUnregistersListener() {
        ArgumentCaptor<UserManagerInternal.UserLifecycleListener> lifecycleCaptor =
                ArgumentCaptor.forClass(UserManagerInternal.UserLifecycleListener.class);
        verify(mUserManagerInternal).addUserLifecycleListener(lifecycleCaptor.capture());

        UserInfo newUser = new UserInfo(10, "User 10", 0);
        lifecycleCaptor.getValue().onUserCreated(newUser, null);

        verify(mAppInteractionAccessService).addOnAccessChangedListener(any(), eq(10));

        lifecycleCaptor.getValue().onUserRemoved(newUser);
        verify(mAppInteractionAccessService).removeOnAccessChangedListener(any(), eq(10));
    }
}
