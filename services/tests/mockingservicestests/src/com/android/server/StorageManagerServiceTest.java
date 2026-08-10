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

package com.android.server;

import static android.os.UserHandle.USER_SYSTEM;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;

import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.app.IActivityManager;
import android.app.PropertyInvalidatedCache;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IVold;
import android.os.UserManager;
import android.os.storage.DiskInfo;
import android.os.storage.VolumeInfo;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import com.android.internal.os.BackgroundThread;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.modules.utils.testing.TestableSystemProperties;
import com.android.server.flags.Flags;
import com.android.server.storage.WatchedVolumeInfo;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class StorageManagerServiceTest {

    private final Context mRealContext = androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().getTargetContext();
    private StorageManagerService mStorageManagerService;
    private StorageManagerService mRealStorageManagerService;
    private StorageManagerInternal mStorageManagerInternal;
    private UserManager mUserManager;
    private IVold mVold;
    private PackageManager mPackageManager;
    private ExecutorService mTestExecutor;

    private static final int TEST_USER_ID = 1001;
    private static final int SECOND_TEST_USER_ID = 1002;

    @Rule
    public final ExtendedMockitoRule extendedMockitoRule = new ExtendedMockitoRule.Builder(this)
            .spyStatic(UserManager.class)
            .spyStatic(ActivityManager.class)
            .spyStatic(BackgroundThread.class)
            .addStaticMockFixtures(TestableSystemProperties::new)
            .build();

    @Rule
    public final SetFlagsRule setFlagsRule = new SetFlagsRule();

    @Before
    public void setFixtures() throws Exception {
        PropertyInvalidatedCache.disableForTestMode();

        mTestExecutor = Executors.newSingleThreadExecutor();
        Handler mockHandler = mock(Handler.class);
        doAnswer(invocation -> {
            Runnable r = invocation.getArgument(0);
            mTestExecutor.submit(r);
            return true;
        }).when(mockHandler).post(any(Runnable.class));
        doReturn(mockHandler).when(BackgroundThread::getHandler);

        // Called when WatchedUserStates is constructed
        doNothing().when(() -> UserManager.invalidateIsUserUnlockedCache());

        mVold = mock(IVold.class);

        Context contextSpy = spy(mRealContext);
        mPackageManager = mock(PackageManager.class);
        when(contextSpy.getPackageManager()).thenReturn(mPackageManager);

        mUserManager = spy(mRealContext.getSystemService(UserManager.class));
        when(contextSpy.getSystemService(UserManager.class)).thenReturn(mUserManager);

        mRealStorageManagerService = new StorageManagerService(contextSpy, mVold);
        mStorageManagerService = spy(mRealStorageManagerService);

        mStorageManagerInternal = LocalServices.getService(StorageManagerInternal.class);
        assertWithMessage("LocalServices.getService(StorageManagerInternal.class)")
                .that(mStorageManagerInternal).isNotNull();
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(StorageManagerInternal.class);
        if (mTestExecutor != null) {
            mTestExecutor.shutdown();
        }
    }

    @Test
    public void testWaitForCheckpointReady() throws Exception {
        // Set up that checkpointing is required
        doReturn(true).when(mStorageManagerService).needsCheckpoint();
        TestableSystemProperties.set("vold.checkpoint_committed", "0");

        CountDownLatch syncStartedLatch = new CountDownLatch(1);
        CountDownLatch syncFinishLatch = new CountDownLatch(1);
        CountDownLatch callbacksLatch = new CountDownLatch(2);
        AtomicInteger callbackCount = new AtomicInteger(0);

        // When syncStorage is called, release syncStartedLatch and wait until syncFinishLatch
        // is released
        doAnswer(invocation -> {
            syncStartedLatch.countDown();
            assertTrue("Timed out waiting for syncFinishLatch",
                    syncFinishLatch.await(5, TimeUnit.SECONDS));
            return null;
        }).when(mVold).syncStorage();

        Runnable callback1 = () -> {
            callbackCount.incrementAndGet();
            callbacksLatch.countDown();
        };
        Runnable callback2 = () -> {
            callbackCount.incrementAndGet();
            callbacksLatch.countDown();
        };

        // First call: start sync
        assertTrue(mStorageManagerService.waitForCheckpointReady(callback1));

        // Wait until syncStorage starts
        assertTrue("syncStorage should have started",
                syncStartedLatch.await(5, TimeUnit.SECONDS));

        // Second call: sync is still in progress (due to syncFinishLatch), so callback
        // should be added
        assertTrue(mStorageManagerService.waitForCheckpointReady(callback2));

        // Allow sync to finish
        syncFinishLatch.countDown();

        // Verify all callbacks are executed
        assertTrue("All callbacks should be executed",
                callbacksLatch.await(5, TimeUnit.SECONDS));
        assertWithMessage("All callbacks should be executed")
                .that(callbackCount.get()).isEqualTo(2);
    }

    @Test
    public void testMountWithRestrictionFailure() {
        WatchedVolumeInfo watchedVolumeInfo = createTestVol(TEST_USER_ID);
        doReturn(watchedVolumeInfo).when(mStorageManagerService).findVolumeByIdOrThrow(
                "testVolId");
        android.os.UserHandle userHandleForRestriction = android.os.UserHandle.of(TEST_USER_ID);
        doReturn(true).when(mUserManager).hasUserRestriction(
                UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA, userHandleForRestriction);

        assertThrows(SecurityException.class,
                () -> mStorageManagerService.mount(watchedVolumeInfo.getId()));
    }

    @Test
    public void testMountWithoutRestrictionSuccess() {
        WatchedVolumeInfo watchedVolumeInfo = createTestVol(TEST_USER_ID);
        doReturn(watchedVolumeInfo).when(mStorageManagerService).findVolumeByIdOrThrow(
                "testVolId");
        // Still set the restriction for one user, but mount on a different user.
        android.os.UserHandle userHandleForRestriction = android.os.UserHandle.of(
                SECOND_TEST_USER_ID);
        doReturn(true).when(mUserManager).hasUserRestriction(
                UserManager.DISALLOW_MOUNT_PHYSICAL_MEDIA, userHandleForRestriction);

        mStorageManagerService.mount(watchedVolumeInfo.getId());
    }

    @Test
    public void testOnAppOpsChanged_killAppForOpChange_normalUid() throws Exception {
        IActivityManager am = mock(IActivityManager.class);
        doReturn(am).when(() -> ActivityManager.getService());

        int normalUid = 10050;
        when(mPackageManager.getAppUidForPrivateComputeCoreUid(normalUid))
                .thenReturn(android.os.Process.INVALID_UID);

        mStorageManagerInternal.onAppOpsChanged(
                AppOpsManager.OP_MANAGE_EXTERNAL_STORAGE,
                normalUid,
                "com.example.app",
                AppOpsManager.MODE_IGNORED,
                AppOpsManager.MODE_ALLOWED);

        // getAppId(10050) should return 10050
        verify(am).killUid(eq(10050), eq(android.os.UserHandle.USER_ALL), anyString());
    }

    @Test
    public void testOnAppOpsChanged_killAppForOpChange_pccUid() throws Exception {
        IActivityManager am = mock(IActivityManager.class);
        doReturn(am).when(() -> ActivityManager.getService());

        int pccUid = 30000;
        int appUid = 10050;
        when(mPackageManager.getAppUidForPrivateComputeCoreUid(pccUid))
                .thenReturn(appUid);

        mStorageManagerInternal.onAppOpsChanged(
                AppOpsManager.OP_MANAGE_EXTERNAL_STORAGE,
                pccUid,
                "com.example.app",
                AppOpsManager.MODE_IGNORED,
                AppOpsManager.MODE_ALLOWED);

        // getAppId(30000) should return UserHandle.getAppId(10050) = 10050
        verify(am).killUid(eq(10050), eq(android.os.UserHandle.USER_ALL), anyString());
    }


    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HSUM_MOUNT_RESTRICTIONS_FOR_PLUGGABLES)
    public void testMount_deferredPluggable() throws Exception {
        mockIsHeadlessSystemUserMode(true);

        setCurrentUserId(USER_SYSTEM);
        WatchedVolumeInfo watchedVolumeInfo = createTestVol();
        doReturn(watchedVolumeInfo).when(mStorageManagerService).findVolumeByIdOrThrow("testVolId");

        mStorageManagerService.mount(watchedVolumeInfo.getId());

        verify(mVold, org.mockito.Mockito.never()).mount(
                eq(watchedVolumeInfo.getId()), anyInt(), anyInt(), any());
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_HSUM_MOUNT_RESTRICTIONS_FOR_PLUGGABLES)
    public void testMount_notDeferredWhenFlagDisabled() throws Exception {
        mockIsHeadlessSystemUserMode(true);

        setCurrentUserId(USER_SYSTEM);
        WatchedVolumeInfo watchedVolumeInfo = createTestVol();
        doReturn(watchedVolumeInfo).when(mStorageManagerService).findVolumeByIdOrThrow("testVolId");

        mStorageManagerService.mount(watchedVolumeInfo.getId());

        verify(mVold).mount(eq(watchedVolumeInfo.getId()), anyInt(), anyInt(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HSUM_MOUNT_RESTRICTIONS_FOR_PLUGGABLES)
    public void testMount_notDeferredForNonPluggable() throws Exception {
        mockIsHeadlessSystemUserMode(true);

        setCurrentUserId(USER_SYSTEM);
        VolumeInfo volumeInfo = new VolumeInfo("testVolId", VolumeInfo.TYPE_PUBLIC,
                null, "partGuid");
        WatchedVolumeInfo watchedVolumeInfo = WatchedVolumeInfo.fromVolumeInfo(volumeInfo);
        doReturn(watchedVolumeInfo).when(mStorageManagerService).findVolumeByIdOrThrow("testVolId");

        mStorageManagerService.mount(watchedVolumeInfo.getId());

        verify(mVold).mount(eq(watchedVolumeInfo.getId()), anyInt(), anyInt(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HSUM_MOUNT_RESTRICTIONS_FOR_PLUGGABLES)
    public void testRemount_pluggableDeferred_switchToUser_mountOnly() throws Exception {
        mockIsHeadlessSystemUserMode(true);

        clearVolumes();
        WatchedVolumeInfo vol = createPluggableVolume("vol1", VolumeInfo.STATE_UNMOUNTED,
                USER_SYSTEM);
        addVolume(vol);
        setCurrentUserId(TEST_USER_ID);

        RemountResult result = mockVoldCallsAndInvokeRemount(vol.getId(), TEST_USER_ID);

        assertWithMessage("mVold.mount() called")
                .that(result.mMountLatch.await(2, TimeUnit.SECONDS)).isTrue();
        assertWithMessage("mVold.unmount() not called")
                .that(result.mUnmountLatch.await(500, TimeUnit.MILLISECONDS)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HSUM_MOUNT_RESTRICTIONS_FOR_PLUGGABLES)
    public void testRemount_pluggableMounted_switchToSystem_unmountOnly() throws Exception {
        mockIsHeadlessSystemUserMode(true);

        clearVolumes();
        WatchedVolumeInfo vol = createPluggableVolume("vol1", VolumeInfo.STATE_MOUNTED,
                TEST_USER_ID);
        addVolume(vol);
        setCurrentUserId(USER_SYSTEM);

        RemountResult result = mockVoldCallsAndInvokeRemount(vol.getId(), USER_SYSTEM);

        assertWithMessage("mVold.unmount() called")
                .that(result.mUnmountLatch.await(2, TimeUnit.SECONDS)).isTrue();
        assertWithMessage("mVold.mount() not called")
                .that(result.mMountLatch.await(500, TimeUnit.MILLISECONDS)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HSUM_MOUNT_RESTRICTIONS_FOR_PLUGGABLES)
    public void testRemount_nonPluggableMounted_switchToSystem_remount() throws Exception {
        mockIsHeadlessSystemUserMode(true);

        clearVolumes();
        WatchedVolumeInfo vol = createNonPluggableVolume("vol1", VolumeInfo.STATE_MOUNTED,
                TEST_USER_ID);
        WatchedVolumeInfo volSpy = spy(vol);
        doReturn(true).when(volSpy).isVisible();
        doReturn(true).when(volSpy).isMountedWritable();
        addVolume(volSpy);
        setCurrentUserId(USER_SYSTEM);

        RemountResult result = mockVoldCallsAndInvokeRemount(vol.getId(), USER_SYSTEM);

        assertWithMessage("mVold.unmount() called")
                .that(result.mUnmountLatch.await(2, TimeUnit.SECONDS)).isTrue();
        assertWithMessage("mVold.mount() called")
                .that(result.mMountLatch.await(2, TimeUnit.SECONDS)).isTrue();
    }

    private void setCurrentUserId(@UserIdInt int userId) {
        mRealStorageManagerService.setCurrentUserId(userId);
        mStorageManagerService.setCurrentUserId(userId);
    }

    private void mockIsHeadlessSystemUserMode(boolean value) {
        doReturn(value).when(UserManager::isHeadlessSystemUserMode);
    }

    private WatchedVolumeInfo createPluggableVolume(String id, int state, @UserIdInt int userId) {
        DiskInfo diskInfo = new DiskInfo("diskInfoId-" + id, DiskInfo.FLAG_USB);
        VolumeInfo volumeInfo = new VolumeInfo(id, VolumeInfo.TYPE_PUBLIC, diskInfo,
                "partGuid-" + id);
        volumeInfo.state = state;
        volumeInfo.mountUserId = userId;
        return WatchedVolumeInfo.fromVolumeInfo(volumeInfo);
    }

    private WatchedVolumeInfo createNonPluggableVolume(String id, int state,
            @UserIdInt int userId) {
        VolumeInfo volumeInfo = new VolumeInfo(id, VolumeInfo.TYPE_PUBLIC, null, "partGuid-" + id);
        volumeInfo.state = state;
        volumeInfo.mountUserId = userId;
        return WatchedVolumeInfo.fromVolumeInfo(volumeInfo);
    }

    private WatchedVolumeInfo createTestVol() {
        DiskInfo diskInfo = new DiskInfo("diskInfoId", DiskInfo.FLAG_USB);
        VolumeInfo volumeInfo = new VolumeInfo("testVolId", VolumeInfo.TYPE_PUBLIC,
                diskInfo, "partGuid");
        return WatchedVolumeInfo.fromVolumeInfo(volumeInfo);
    }

    private WatchedVolumeInfo createTestVol(@UserIdInt int userId) {
        WatchedVolumeInfo watchedVol = createTestVol();
        watchedVol.setMountUserId(userId);
        return watchedVol;
    }

    private void addVolume(WatchedVolumeInfo vol) {
        mRealStorageManagerService.getVolumes().put(vol.getId(), vol);
    }

    private void clearVolumes() {
        mRealStorageManagerService.getVolumes().clear();
    }

    private static final class RemountResult {
        final CountDownLatch mMountLatch;
        final CountDownLatch mUnmountLatch;
        RemountResult(CountDownLatch mountLatch, CountDownLatch unmountLatch) {
            this.mMountLatch = mountLatch;
            this.mUnmountLatch = unmountLatch;
        }
    }

    private RemountResult mockVoldCallsAndInvokeRemount(String volId,
            @UserIdInt int userId) throws Exception {
        CountDownLatch mountLatch = new CountDownLatch(1);
        CountDownLatch unmountLatch = new CountDownLatch(1);
        doAnswer(inv -> {
            mountLatch.countDown();
            return null;
        }).when(mVold).mount(eq(volId), anyInt(), anyInt(), any());
        doAnswer(inv -> {
            unmountLatch.countDown();
            return null;
        }).when(mVold).unmount(eq(volId));

        mStorageManagerService.maybeRemountVolumes(userId);

        return new RemountResult(mountLatch, unmountLatch);
    }
}
