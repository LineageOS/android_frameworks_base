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

package com.android.server.companion.virtual.computercontrol;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.app.PendingIntent;
import android.companion.virtual.computercontrol.ComputerControlSession;
import android.companion.virtual.computercontrol.IAutomatedPackageListener;
import android.companion.virtual.computercontrol.LifecycleState;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.TestLooperManager;
import android.os.UserHandle;
import android.platform.test.annotations.Presubmit;
import android.util.ArraySet;
import android.util.Pair;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.function.Consumer;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class AutomatedPackagesRepositoryTest {

    private static final String PACKAGE1 = "com.foo";
    private static final String PACKAGE2 = "com.bar";
    private static final String TARGET_PACKAGE = "com.baz";

    private static final Pair<Integer, String> UID_USER1_PACKAGE1 = new Pair<>(100001, PACKAGE1);
    private static final Pair<Integer, String> UID_USER1_PACKAGE2 = new Pair<>(100002, PACKAGE2);
    private static final Pair<Integer, String> UID_USER2_PACKAGE1 = new Pair<>(200001, PACKAGE1);
    private static final Pair<Integer, String> UID_USER2_PACKAGE2 = new Pair<>(200002, PACKAGE2);
    private static final Pair<Integer, String> UID_USER1_TARGET_PACKAGE =
            new Pair<>(100003, TARGET_PACKAGE);

    private static final UserHandle USER1 = UserHandle.of(1);
    private static final UserHandle USER2 = UserHandle.of(2);

    private static final int DEVICE_ID1 = 7;
    private static final int DEVICE_ID2 = 8;
    private static final String DEVICE_OWNER = "com.device.owner";
    private static final int DEVICE_OWNER_UID = 10042;

    @Mock
    private IAutomatedPackageListener mListener;
    @Mock
    private Consumer<Integer> mCloseVirtualDeviceMock;
    @Mock
    private PendingIntent mPreviewIntent;

    @Captor
    private ArgumentCaptor<List<String>> mPackageNamesCaptor;

    private AutomatedPackagesRepository mRepo;
    private ComputerControlSessionProcessor.SessionLifecycleListener mSessionLifecycleListener;
    private ComputerControlSessionProcessor.TargetPackagesListener mTargetPackagesListener;

    private final HandlerThread mTestHandlerThread = new HandlerThread("TestHandlerThread");
    private TestLooperManager mTestLooperManager;

    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() {
        mMockitoSession = MockitoAnnotations.openMocks(this);

        IBinder binder = new Binder();
        when(mListener.asBinder()).thenReturn(binder);

        mTestHandlerThread.start();
        Looper looper = mTestHandlerThread.getLooper();
        mTestLooperManager = new TestLooperManager(looper);
        mRepo = new AutomatedPackagesRepository(new Handler(looper),
                listener -> mSessionLifecycleListener = listener,
                listener -> mTargetPackagesListener = listener,
                deviceId -> mPreviewIntent);
    }

    @After
    public void tearDown() throws Exception {
        mMockitoSession.close();
        mTestHandlerThread.quit();
        mTestLooperManager.release();
    }

    @Test
    public void update_singleDevice_singleUser_notifiesListeners() throws Exception {
        mRepo.registerAutomatedPackageListener(mListener);

        // Start the session.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(TARGET_PACKAGE)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);
        // Assert that listener is invoked for the target package of the session.
        assertListenerReceived(List.of(TARGET_PACKAGE), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // Now a new package runs on the session (which wasn't targeted initially).
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER1_PACKAGE1)));
        assertListenerReceived(List.of(TARGET_PACKAGE, PACKAGE1), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // Yet another new package runs on the session (which wasn't targeted initially).
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER1_PACKAGE1,
                UID_USER1_PACKAGE2)));
        assertListenerReceived(List.of(TARGET_PACKAGE, PACKAGE1, PACKAGE2), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // Now the targeted package runs on the session, nothing should be invoked.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER1_PACKAGE1,
                UID_USER1_PACKAGE2, UID_USER1_TARGET_PACKAGE)));
        assertThat(mTestLooperManager.poll()).isNull();

        // An untargeted package gets removed.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER1_PACKAGE1,
                UID_USER1_TARGET_PACKAGE)));
        assertListenerReceived(List.of(TARGET_PACKAGE, PACKAGE1), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // The other untargeted package gets removed.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER1_TARGET_PACKAGE)));
        assertListenerReceived(List.of(TARGET_PACKAGE), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // No packages are running anymore.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>());
        assertThat(mTestLooperManager.poll()).isNull();
    }

    @Test
    public void update_singleDevice_multiUser_notifiesListeners() throws Exception {
        mRepo.registerAutomatedPackageListener(mListener);

        // Start the session.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(TARGET_PACKAGE)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);
        // Assert that listener is invoked for the target package of the session.
        assertListenerReceived(List.of(TARGET_PACKAGE), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // Add one package for two different users.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER,
                new ArraySet<>(List.of(UID_USER1_PACKAGE1, UID_USER2_PACKAGE1)));
        assertListenerReceived(List.of(PACKAGE1, TARGET_PACKAGE), USER1);
        assertListenerReceived(List.of(PACKAGE1), USER2);
        assertThat(mTestLooperManager.poll()).isNull();

        // Change the package for user 2. Only user 2 should be notified.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER,
                new ArraySet<>(List.of(UID_USER1_PACKAGE1, UID_USER2_PACKAGE2)));
        assertListenerReceived(List.of(PACKAGE2), USER2);
        assertThat(mTestLooperManager.poll()).isNull();

        // Add a package for user 2. Only user 2 should be notified.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER,
                new ArraySet<>(List.of(
                        UID_USER1_PACKAGE1, UID_USER2_PACKAGE1, UID_USER2_PACKAGE2)));
        assertListenerReceived(List.of(PACKAGE1, PACKAGE2), USER2);
        assertThat(mTestLooperManager.poll()).isNull();

        // Remove all packages for user 1, and one package for user 2. Both should be notified.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER2_PACKAGE2)));
        assertListenerReceived(List.of(TARGET_PACKAGE), USER1);
        assertListenerReceived(List.of(PACKAGE2), USER2);
        assertThat(mTestLooperManager.poll()).isNull();

        // Remove all remaining packages.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>());
        assertListenerReceived(List.of(), USER2);
        assertThat(mTestLooperManager.poll()).isNull();
    }

    @Test
    public void update_multiDevice_singleUser_notifiesListeners() throws Exception {
        mRepo.registerAutomatedPackageListener(mListener);

        // Start the session on device 1.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(TARGET_PACKAGE)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);
        // Assert that listener is invoked for the target package of the session.
        assertListenerReceived(List.of(TARGET_PACKAGE), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // Start the session on device 2.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID2, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(TARGET_PACKAGE)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID2, LifecycleState.ACTIVE);
        // No listener is invoked for the same device owner.
        assertThat(mTestLooperManager.poll()).isNull();

        // Device 1 adds a package for user 1.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER1_PACKAGE1)));
        assertListenerReceived(List.of(PACKAGE1, TARGET_PACKAGE), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // Device 2 adds another package for user 1. The total should be an aggregation.
        mRepo.update(DEVICE_ID2, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER1_PACKAGE2)));
        assertListenerReceived(List.of(PACKAGE1, PACKAGE2, TARGET_PACKAGE), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // Device 1 updates its list, but the total aggregated list for the user doesn't change.
        // No notification should be sent.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER,
                new ArraySet<>(List.of(UID_USER1_PACKAGE1, UID_USER1_PACKAGE2)));
        assertThat(mTestLooperManager.poll()).isNull();

        // Device 2 removes its packages, but the total aggregated list still doesn't change.
        // No notification should be sent.
        mRepo.update(DEVICE_ID2, DEVICE_OWNER, new ArraySet<>());
        assertThat(mTestLooperManager.poll()).isNull();

        // Device 1 removes its packages.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>());
        assertListenerReceived(List.of(TARGET_PACKAGE), USER1);
        assertThat(mTestLooperManager.poll()).isNull();
    }

    @Test
    public void update_multiDevice_multiUser_notifiesListeners() throws Exception {
        mRepo.registerAutomatedPackageListener(mListener);

        // Start the session on device 1.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(TARGET_PACKAGE)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);
        // Assert that listener is invoked for the target package of the session.
        assertListenerReceived(List.of(TARGET_PACKAGE), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // Start the session on device 2.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID2, DEVICE_OWNER, USER2.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(TARGET_PACKAGE)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID2, LifecycleState.ACTIVE);
        // Assert that listener is invoked for the target package of the session.
        assertListenerReceived(List.of(TARGET_PACKAGE), USER2);
        assertThat(mTestLooperManager.poll()).isNull();

        // Device 1 adds a package for user 1.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER1_PACKAGE1)));
        assertListenerReceived(List.of(PACKAGE1, TARGET_PACKAGE), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // Device 2 adds a package for user 2.
        // The repository should now report packages for both users under the same device owner.
        mRepo.update(DEVICE_ID2, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER2_PACKAGE2)));
        assertListenerReceived(List.of(PACKAGE2, TARGET_PACKAGE), USER2);
        assertThat(mTestLooperManager.poll()).isNull();

        // Device 1 adds a package for user 2.
        // The packages for user 2 should be aggregated from both devices.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER,
                new ArraySet<>(List.of(UID_USER1_PACKAGE1, UID_USER2_PACKAGE1)));
        assertListenerReceived(List.of(PACKAGE1, PACKAGE2, TARGET_PACKAGE), USER2);
        assertThat(mTestLooperManager.poll()).isNull();

        // Device 2 is removed.
        // The packages for user 2 should now only reflect what's on device 1.
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID2, new LifecycleState.Closed(
                        ComputerControlSession.CLOSE_REASON_USER_INITIATED));
        assertListenerReceived(List.of(PACKAGE1), USER2);
        assertThat(mTestLooperManager.poll()).isNull();

        // Device 1 is removed.
        // All packages for both users should be gone.
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, new LifecycleState.Closed(
                        ComputerControlSession.CLOSE_REASON_USER_INITIATED));
        assertListenerReceived(List.of(), USER1);
        assertListenerReceived(List.of(), USER2);
        assertThat(mTestLooperManager.poll()).isNull();
    }

    @Test
    public void onSessionTargetPackagesChanged_notifiesListeners() throws Exception {
        mRepo.registerAutomatedPackageListener(mListener);

        // Start the session.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(TARGET_PACKAGE)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);
        assertListenerReceived(List.of(TARGET_PACKAGE), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // Now a new package is added as a target package.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(TARGET_PACKAGE, PACKAGE1)));
        assertListenerReceived(List.of(TARGET_PACKAGE, PACKAGE1), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // A targeted package gets removed.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        assertListenerReceived(List.of(PACKAGE1), USER1);
        assertThat(mTestLooperManager.poll()).isNull();

        // No packages are targeted anymore.
        mTargetPackagesListener.onSessionTargetPackagesChanged(DEVICE_ID1,
                DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID, new ArraySet<>());
        assertListenerReceived(List.of(), USER1);
        assertThat(mTestLooperManager.poll()).isNull();
    }

    @Test
    public void registerListener_receivesCurrentAutomatedPackages() throws Exception {
        // Start the session on device 1.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);
        processOneHandlerMessage();
        // Start the session on device 2.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID2, DEVICE_OWNER, USER2.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE2)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID2, LifecycleState.ACTIVE);
        processOneHandlerMessage();

        mRepo.registerAutomatedPackageListener(mListener);
        assertListenerReceived(List.of(PACKAGE1), USER1);
        assertListenerReceived(List.of(PACKAGE2), USER2);
        assertThat(mTestLooperManager.poll()).isNull();
    }

    @Test
    public void createAutomatedAppLaunchWarningIntent_appNotAutomated_returnsNull() {
        // Start the session on device 1.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);

        assertThat(mRepo.createAutomatedAppLaunchWarningIntent(
                PACKAGE2, USER1.getIdentifier(), PACKAGE2, android.os.Process.INVALID_UID,
                mCloseVirtualDeviceMock)).isNull();
    }

    @Test
    public void createAutomatedAppLaunchWarningIntent_displayBelongsToSession_returnsNull() {
        // Start the session on device 1.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);

        assertThat(mRepo.createAutomatedAppLaunchWarningIntent(
                PACKAGE1, USER1.getIdentifier(), PACKAGE2, DEVICE_OWNER_UID,
                mCloseVirtualDeviceMock)).isNull();
    }

    @Test
    public void createAutomatedAppLaunchWarningIntent_callerIsSessionOwner_returnsNull() {
        // Start the session on device 1.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);

        assertThat(mRepo.createAutomatedAppLaunchWarningIntent(
                PACKAGE1, USER1.getIdentifier(), DEVICE_OWNER, android.os.Process.INVALID_UID,
                mCloseVirtualDeviceMock)).isNull();
    }

    @Test
    public void createAutomatedAppLaunchWarningIntent_createsInterceptionIntent() throws Exception {
        mRepo.registerAutomatedPackageListener(mListener);
        // Start the session.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);
        assertListenerReceived(List.of(PACKAGE1), USER1);

        Intent intent = mRepo.createAutomatedAppLaunchWarningIntent(
                PACKAGE1, USER1.getIdentifier(), PACKAGE2, android.os.Process.INVALID_UID,
                mCloseVirtualDeviceMock);
        assertThat(intent).isNotNull();
        assertThat(intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)).isEqualTo(PACKAGE1);
        assertThat(intent.getStringExtra(ComputerControlSession.EXTRA_AUTOMATING_PACKAGE_NAME))
                .isEqualTo(DEVICE_OWNER);

        assertThat(intent.getBooleanExtra(ComputerControlSession.EXTRA_IS_BLOCKED, true))
                .isFalse();
        assertThat(intent.getParcelableExtra(ComputerControlSession.EXTRA_PREVIEW_INTENT,
                PendingIntent.class)).isEqualTo(mPreviewIntent);
        assertThat(intent.getFlags()).isEqualTo(
                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        ResultReceiver resultReceiver =
                intent.getParcelableExtra(Intent.EXTRA_RESULT_RECEIVER, ResultReceiver.class);

        // The user chose to stop the automation.
        resultReceiver.send(ComputerControlSession.RESULT_STOP_AUTOMATION, null);
        processOneHandlerMessage();

        // An update is triggered prior to the device closure to inform the repository that nothing
        // is really running there anymore.
        assertListenerReceived(List.of(), USER1);

        // Subsequent launch is not intercepted.
        assertThat(mRepo.createAutomatedAppLaunchWarningIntent(
                PACKAGE1, USER1.getIdentifier(), PACKAGE2, android.os.Process.INVALID_UID,
                mCloseVirtualDeviceMock)).isNull();

        // The session is closed.
        resultReceiver.send(Activity.RESULT_OK, null);
        processOneHandlerMessage();
        verify(mCloseVirtualDeviceMock).accept(DEVICE_ID1);
        assertThat(mTestLooperManager.poll()).isNull();
    }

    @Test
    public void createAutomatedAppLaunchWarningIntent_sessionBlocked() throws Exception {
        mRepo.registerAutomatedPackageListener(mListener);
        // Start the session.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);
        assertListenerReceived(List.of(PACKAGE1), USER1);

        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1,
                new LifecycleState.Blocked(ComputerControlSession.BLOCK_REASON_SECURE_CONTENT,
                        PACKAGE1));

        Intent intent = mRepo.createAutomatedAppLaunchWarningIntent(PACKAGE1,
                USER1.getIdentifier(), PACKAGE2, android.os.Process.INVALID_UID,
                mCloseVirtualDeviceMock);
        assertThat(intent).isNotNull();
        assertThat(intent.getBooleanExtra(ComputerControlSession.EXTRA_IS_BLOCKED, false)).isTrue();
        assertThat(intent.getParcelableExtra(ComputerControlSession.EXTRA_PREVIEW_INTENT,
                PendingIntent.class)).isEqualTo(mPreviewIntent);
    }

    @Test
    public void createAutomatedAppLaunchWarningIntent_sessionSuspended_returnsNull()
            throws Exception {
        mRepo.registerAutomatedPackageListener(mListener);
        // Start the session.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);
        assertListenerReceived(List.of(PACKAGE1), USER1);

        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1,
                new LifecycleState.Blocked(ComputerControlSession.BLOCK_REASON_SUSPENDED,
                        null));

        Intent intent = mRepo.createAutomatedAppLaunchWarningIntent(PACKAGE1,
                USER1.getIdentifier(), PACKAGE2, android.os.Process.INVALID_UID,
                mCloseVirtualDeviceMock);
        assertThat(intent).isNull();
    }

    @Test
    public void onSessionStateChanged_sessionSuspended_notifiesListeners() throws Exception {
        mRepo.registerAutomatedPackageListener(mListener);
        // Start the session.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);
        assertListenerReceived(List.of(PACKAGE1), USER1);

        // Add a package.
        mRepo.update(DEVICE_ID1, DEVICE_OWNER, new ArraySet<>(List.of(UID_USER1_PACKAGE2)));
        assertListenerReceived(List.of(PACKAGE1, PACKAGE2), USER1);

        // Suspend the session.
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1,
                new LifecycleState.Blocked(ComputerControlSession.BLOCK_REASON_SUSPENDED,
                        null));

        // Listeners should be notified as if there are no automated packages for that session.
        assertListenerReceived(List.of(), USER1);

        // Unsuspend (transition to Active).
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);

        // Listeners should be notified again with the packages.
        assertListenerReceived(List.of(PACKAGE1, PACKAGE2), USER1);
    }

    @Test
    public void validateAutomatedAppLaunchWarningIntent_packageIsAutomated_returnsTrue() {
        // Start the session.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);

        // Create an intent for the automated package.
        Intent intent = new Intent()
                .putExtra(Intent.EXTRA_PACKAGE_NAME, PACKAGE1)
                .putExtra(Intent.EXTRA_USER_ID, USER1.getIdentifier());

        // The intent should be considered valid.
        assertThat(mRepo.validateAutomatedAppLaunchWarningIntent(intent)).isTrue();
    }

    @Test
    public void validateAutomatedAppLaunchWarningIntent_packageNotAutomated_returnsFalse() {
        // Start the session.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);

        // Create an intent for a different package.
        Intent intent = new Intent()
                .putExtra(Intent.EXTRA_PACKAGE_NAME, PACKAGE2)
                .putExtra(Intent.EXTRA_USER_ID, USER1.getIdentifier());

        // The intent should not be considered valid.
        assertThat(mRepo.validateAutomatedAppLaunchWarningIntent(intent)).isFalse();
    }

    @Test
    public void validateAutomatedAppLaunchWarningIntent_userNotAutomated_returnsFalse() {
        // Start the session on user 1.
        mTargetPackagesListener.onSessionTargetPackagesChanged(
                DEVICE_ID1, DEVICE_OWNER, USER1.getIdentifier(), DEVICE_OWNER_UID,
                new ArraySet<>(List.of(PACKAGE1)));
        mSessionLifecycleListener.onSessionStateChanged(DEVICE_ID1, LifecycleState.ACTIVE);

        // Create an intent for the same package but for user 2.
        Intent intent = new Intent()
                .putExtra(Intent.EXTRA_PACKAGE_NAME, PACKAGE1)
                .putExtra(Intent.EXTRA_USER_ID, USER2.getIdentifier());

        // The intent should not be considered valid.
        assertThat(mRepo.validateAutomatedAppLaunchWarningIntent(intent)).isFalse();
    }

    @Test
    public void validateAutomatedAppLaunchWarningIntent_noPackagesAutomated_returnsFalse() {
        // No packages are automated.
        Intent intent = new Intent()
                .putExtra(Intent.EXTRA_PACKAGE_NAME, PACKAGE1)
                .putExtra(Intent.EXTRA_USER_ID, USER1.getIdentifier());

        // The intent should not be considered valid.
        assertThat(mRepo.validateAutomatedAppLaunchWarningIntent(intent)).isFalse();
    }

    private void assertListenerReceived(List<String> packages, UserHandle user) throws Exception {
        processOneHandlerMessage();
        verify(mListener).onAutomatedPackagesChanged(
                eq(DEVICE_OWNER), mPackageNamesCaptor.capture(), eq(user));
        assertThat(mPackageNamesCaptor.getValue()).containsExactlyElementsIn(packages);
        reset(mListener);
    }

    private void processOneHandlerMessage() {
        var msg = mTestLooperManager.poll();
        assertThat(msg).isNotNull();
        mTestLooperManager.execute(msg);
        mTestLooperManager.recycle(msg);
    }
}
