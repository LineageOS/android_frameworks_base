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

package com.android.server.pm;

import static android.app.ActivityManager.PROCESS_STATE_NONEXISTENT;
import static android.app.ActivityManager.PROCESS_STATE_TOP;
import static android.os.Process.FIRST_PCC_UID;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.IActivityManager;
import android.app.IUidObserver;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.IntArray;

import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.window.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;
import org.mockito.stubbing.Answer;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Unit tests for {@link KillAppBlocker}.
 */
@RunWith(JUnit4.class)
@SmallTest
@Presubmit
public class KillAppBlockerTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();


    private static final String TEST_PACKAGE_NAME = "com.android.test";
    private static final int TEST_USER_ID = 0;
    private static final int TEST_OWNER_UID = 10123;
    private static final int TEST_ISOLATED_UID = 99001;
    private static final int TEST_PCC_UID = FIRST_PCC_UID;

    @Mock private IActivityManager mIActivityManager;
    @Mock private ActivityManagerInternal mActivityManagerInternal;
    @Mock private Computer mSnapshot;
    @Mock private UserManagerService mUserManagerService;

    private KillAppBlocker mKillAppBlocker;
    private IUidObserver mUidObserver;
    private MockitoSession mMockitoSession;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        mMockitoSession = ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .spyStatic(ActivityManager.class)
                .startMocking();

        // Replace the real ActivityManager service with our mock.
        ExtendedMockito.doReturn(mIActivityManager).when(ActivityManager::getService);

        // Capture the IUidObserver when it's registered.
        doAnswer((Answer<Void>) invocation -> {
            mUidObserver = (IUidObserver) invocation.getArguments()[0];
            return null;
        }).when(mIActivityManager).registerUidObserver(any(IUidObserver.class), anyInt(), anyInt(),
                any());

        // By default, PCC UID lookups return -1 (Process.INVALID_UID) to avoid root/0
        // mapping issues in the tests.
        when(mSnapshot.getPackageUidInternal(anyString(), anyLong(), anyInt(), anyInt(),
                anyBoolean())).thenReturn(-1);

        mKillAppBlocker = new KillAppBlocker(5000); // 5-second timeout for tests
    }

    @After
    public void tearDown() {
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_APP_RESTART_AFTER_UPDATE)
    public void testWaitsForIsolatedUid_andUnblocksWhenGone() throws Exception {
        // 1. Setup mocks
        setupUserIds(TEST_USER_ID);
        setupPackageUid(TEST_PACKAGE_NAME, TEST_USER_ID, TEST_OWNER_UID);
        setupIsolatedUids(TEST_OWNER_UID, TEST_ISOLATED_UID);

        // Initially, both UIDs are active.
        setupUidProcessState(TEST_OWNER_UID, PROCESS_STATE_TOP);
        setupUidProcessState(TEST_ISOLATED_UID, PROCESS_STATE_TOP);

        // 2. Start waiting in a background thread
        mKillAppBlocker.register();

        final AtomicBoolean waitFinished = new AtomicBoolean(false);
        final CountDownLatch waiterStartedLatch = new CountDownLatch(1);
        Thread waiterThread = new Thread(() -> {
            waiterStartedLatch.countDown();
            mKillAppBlocker.waitAppProcessGone(mActivityManagerInternal, mSnapshot,
                    mUserManagerService, TEST_PACKAGE_NAME);
            waitFinished.set(true);
        });
        waiterThread.start();
        waiterStartedLatch.await(1, TimeUnit.SECONDS);


        // 3. Assert that it is blocking
        assertFalse("waitAppProcessGone should be blocking", waitFinished.get());
        assertTrue("UidObserver should have been registered", mUidObserver != null);

        // 4. Simulate UIDs dying
        mUidObserver.onUidGone(TEST_OWNER_UID, false);

        // It should still be waiting for the isolated UID
        assertFalse("waitAppProcessGone should still be blocking for isolated UID",
                waitFinished.get());

        mUidObserver.onUidGone(TEST_ISOLATED_UID, false);

        // 5. Assert that it unblocks
        waiterThread.join(2000);
        assertTrue("waitAppProcessGone should have unblocked after UID is gone",
                waitFinished.get());
    }

    @Test
    public void testWaitsForPccUid_andUnblocksWhenGone() throws Exception {
        // 1. Setup mocks
        setupUserIds(TEST_USER_ID);
        // Mock the normal owner UID as nonexistent so we isolate testing the PCC UID logic
        setupPackageUid(TEST_PACKAGE_NAME, TEST_USER_ID, TEST_OWNER_UID);
        setupUidProcessState(TEST_OWNER_UID, PROCESS_STATE_NONEXISTENT);
        setupIsolatedUids(TEST_OWNER_UID);

        // Mock the PCC UID lookup
        setupPccUid(TEST_PACKAGE_NAME, TEST_USER_ID, TEST_PCC_UID);
        setupUidProcessState(TEST_PCC_UID, PROCESS_STATE_TOP);

        mKillAppBlocker.register();

        // 2. Start waiting in a background thread
        final AtomicBoolean waitFinished = new AtomicBoolean(false);
        final CountDownLatch waiterStartedLatch = new CountDownLatch(1);
        Thread waiterThread = new Thread(() -> {
            waiterStartedLatch.countDown();
            mKillAppBlocker.waitAppProcessGone(mActivityManagerInternal, mSnapshot,
                    mUserManagerService, TEST_PACKAGE_NAME);
            waitFinished.set(true);
        });
        waiterThread.start();
        waiterStartedLatch.await(1, TimeUnit.SECONDS);

        // 3. Assert that it is blocking for the PCC UID
        assertFalse("waitAppProcessGone should be blocking for PCC UID", waitFinished.get());
        assertTrue("UidObserver should have been registered", mUidObserver != null);

        // 4. Simulate the PCC UID dying
        mUidObserver.onUidGone(TEST_PCC_UID, false);

        // 5. Assert that it unblocks
        waiterThread.join(2000);
        assertTrue("waitAppProcessGone should have unblocked after PCC UID is gone",
                waitFinished.get());
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_APP_RESTART_AFTER_UPDATE)
    public void testWaitsForIsolatedUid_flagDisabled_doesNotWait() throws Exception {
        // 1. Setup mocks
        setupUserIds(TEST_USER_ID);
        setupPackageUid(TEST_PACKAGE_NAME, TEST_USER_ID, TEST_OWNER_UID);
        // Make sure the owner UID is not considered active, so the call doesn't block.
        setupUidProcessState(TEST_OWNER_UID, PROCESS_STATE_NONEXISTENT);

        // 2. Call the method directly
        mKillAppBlocker.register();
        mKillAppBlocker.waitAppProcessGone(mActivityManagerInternal, mSnapshot,
                mUserManagerService, TEST_PACKAGE_NAME);

        // 3. Verify that we never tried to get the isolated UIDs
        verify(mSnapshot, never()).getIsolatedUidsForUid(anyInt());
    }

    @Test
    public void testUnrelatedUidGoneBeforeWait_doesNotUnblock() throws Exception {
        // 1. Setup mocks
        setupUserIds(TEST_USER_ID);
        setupPackageUid(TEST_PACKAGE_NAME, TEST_USER_ID, TEST_OWNER_UID);
        setupIsolatedUids(TEST_OWNER_UID);
        setupUidProcessState(TEST_OWNER_UID, PROCESS_STATE_TOP);

        // 2. Register observer
        mKillAppBlocker.register();
        assertTrue("UidObserver should have been registered", mUidObserver != null);

        // 3. Simulate an unrelated UID dying BEFORE we start waiting (latch is empty)
        mUidObserver.onUidGone(99999, false);

        // 4. Start waiting in a background thread
        final AtomicBoolean waitFinished = new AtomicBoolean(false);
        final CountDownLatch waiterStartedLatch = new CountDownLatch(1);
        Thread waiterThread = new Thread(() -> {
            waiterStartedLatch.countDown();
            mKillAppBlocker.waitAppProcessGone(mActivityManagerInternal, mSnapshot,
                    mUserManagerService, TEST_PACKAGE_NAME);
            waitFinished.set(true);
        });
        waiterThread.start();
        waiterStartedLatch.await(1, TimeUnit.SECONDS);

        // Wait until the waiter thread blocks (TIMED_WAITING on the latch) or terminates early
        while (waiterThread.getState() != Thread.State.TIMED_WAITING
                && waiterThread.getState() != Thread.State.TERMINATED) {
            Thread.yield();
        }

        // 5. Assert that it is STILL blocking (early unrelated UID gone should
        // NOT count down the latch)
        assertFalse("waitAppProcessGone should be blocking despite prior unrelated UID gone",
                waitFinished.get());

        // 6. Simulate target UID dying to clean up and unblock
        mUidObserver.onUidGone(TEST_OWNER_UID, false);
        waiterThread.join(2000);
        assertTrue("waitAppProcessGone should have unblocked", waitFinished.get());
    }

    @Test
    public void testDuplicateUids_unblocksWhenGone() throws Exception {
        final int sharedSystemUid = 1000; // Shared system UID like Process.SYSTEM_UID

        // 1. Setup mocks to return two user IDs
        setupUserIds(0, 10);
        // Both user lookups return the same shared system UID
        setupPackageUid(TEST_PACKAGE_NAME, 0, sharedSystemUid);
        setupPackageUid(TEST_PACKAGE_NAME, 10, sharedSystemUid);
        setupIsolatedUids(sharedSystemUid);
        setupUidProcessState(sharedSystemUid, PROCESS_STATE_TOP);

        mKillAppBlocker.register();

        // 2. Start waiting in a background thread
        final AtomicBoolean waitFinished = new AtomicBoolean(false);
        final CountDownLatch waiterStartedLatch = new CountDownLatch(1);
        Thread waiterThread = new Thread(() -> {
            waiterStartedLatch.countDown();
            mKillAppBlocker.waitAppProcessGone(mActivityManagerInternal, mSnapshot,
                    mUserManagerService, TEST_PACKAGE_NAME);
            waitFinished.set(true);
        });
        waiterThread.start();
        waiterStartedLatch.await(1, TimeUnit.SECONDS);

        // 3. Assert that it is blocking
        assertFalse("waitAppProcessGone should be blocking", waitFinished.get());
        assertTrue("UidObserver should have been registered", mUidObserver != null);

        // 4. Simulate the target owner UID dying (only fired ONCE by AM when UID is gone)
        mUidObserver.onUidGone(sharedSystemUid, false);

        // 5. Assert that it unblocks successfully (proving duplicates were deduplicated)
        waiterThread.join(2000);
        assertTrue("waitAppProcessGone should have unblocked after target UID is gone",
                waitFinished.get());
    }

    @Test
    public void testMonitoredUidGoneBeforeWait_unblocksImmediately() throws Exception {
        // 1. Setup mocks
        setupUserIds(TEST_USER_ID);
        setupPackageUid(TEST_PACKAGE_NAME, TEST_USER_ID, TEST_OWNER_UID);
        setupIsolatedUids(TEST_OWNER_UID);
        setupUidProcessState(TEST_OWNER_UID, PROCESS_STATE_TOP);

        // 2. Register observer
        mKillAppBlocker.register();
        assertTrue("UidObserver should have been registered", mUidObserver != null);

        // 3. Simulate target UID dying BEFORE we start waiting
        mUidObserver.onUidGone(TEST_OWNER_UID, false);

        // 4. Call waitAppProcessGone directly - it should return true immediately
        boolean unblocked = mKillAppBlocker.waitAppProcessGone(mActivityManagerInternal,
                mSnapshot, mUserManagerService, TEST_PACKAGE_NAME);

        assertTrue("Should return true immediately since UID died early", unblocked);
    }

    private void setupUserIds(int... userIds) {
        when(mUserManagerService.getUserIds()).thenReturn(userIds);
    }

    private void setupPackageUid(String packageName, int userId, int uid) {
        when(mSnapshot.getPackageUidInternal(eq(packageName), anyLong(), eq(userId),
                anyInt())).thenReturn(uid);
    }

    private void setupIsolatedUids(int ownerUid, int... isolatedUids) {
        IntArray array = new IntArray();
        for (int uid : isolatedUids) {
            array.add(uid);
        }
        when(mSnapshot.getIsolatedUidsForUid(ownerUid)).thenReturn(array);
    }

    private void setupPccUid(String packageName, int userId, int pccUid) {
        when(mSnapshot.getPackageUidInternal(eq(packageName), anyLong(), eq(userId),
                anyInt(), eq(true))).thenReturn(pccUid);
    }

    private void setupUidProcessState(int uid, int state) {
        when(mActivityManagerInternal.getUidProcessState(uid)).thenReturn(state);
    }
}

