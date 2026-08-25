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

package com.android.server.privatecompute;

import static com.android.server.privatecompute.EgressReminderHandler.REMINDER_INTERVAL_MILLIS;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.UserHandle;
import android.os.UserManager;
import android.service.personalcontext.PersonalContextManager;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class EgressReminderHandlerTest {

    private static final int TEST_USER_ID = 0;
    private static final String TEST_ASSISTANT_PACKAGE = "com.example.assistant";
    private static final String TEST_ASSISTANT_LABEL = "My Assistant";

    @Rule
    public MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock private NotificationManager mNotificationManager;
    @Mock private RoleManager mRoleManager;
    @Mock private JobScheduler mJobScheduler;
    @Mock private JobScheduler mNamespacedJobScheduler;
    @Mock private UserManager mUserManager;
    @Mock private PackageManager mPackageManager;
    @Mock private PersonalContextManager mPersonalContextManager;

    private TestContext mTestContext;
    private EgressReminderHandler mHandler;
    private PccEgressDatabaseHelper mDbHelper;
    private EgressReminderDatabaseHandler mDbHandler;

    private final Executor mExecutor = Runnable::run;

    @Before
    public void setUp() throws Exception {
        Context targetContext = ApplicationProvider.getApplicationContext();
        targetContext.deleteDatabase("pcc_sandbox.db");

        mTestContext = new TestContext(targetContext, mNotificationManager, mRoleManager,
                mJobScheduler, mUserManager, mPackageManager, mPersonalContextManager);

        when(mPersonalContextManager.isEnabled()).thenReturn(true);
        when(mJobScheduler.forNamespace(anyString())).thenReturn(mNamespacedJobScheduler);

        when(mRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_ASSISTANT), any(UserHandle.class)))
                .thenReturn(Collections.singletonList(TEST_ASSISTANT_PACKAGE));
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.packageName = TEST_ASSISTANT_PACKAGE;
        when(mPackageManager.getApplicationInfoAsUser(
                eq(TEST_ASSISTANT_PACKAGE), anyInt(), anyInt()))
                .thenReturn(appInfo);
        when(mPackageManager.getApplicationLabel(appInfo)).thenReturn(TEST_ASSISTANT_LABEL);

        mDbHelper = new PccEgressDatabaseHelper(mTestContext);
        mDbHandler = new EgressReminderDatabaseHandler(mDbHelper);
        mHandler = new EgressReminderHandler(mTestContext, mDbHandler, mExecutor);
    }

    @After
    public void tearDown() throws Exception {
        if (mDbHelper != null) {
            mDbHelper.close();
        }
        java.io.File dbFile = mTestContext.getDatabasePath("pcc_sandbox.db");
        if (dbFile.exists()) {
            boolean deleted = mTestContext.deleteDatabase("pcc_sandbox.db");
            assertTrue("Database file should be deleted on teardown", deleted);
        }
    }

    @Test
    public void testOnBoot_registersListenersAndUpdatesAssistants() {
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));
        mHandler.onBoot();
        verify(mPersonalContextManager).registerOnPersonalContextEnabledChangedListener(
                any(), any());
        assertEquals(
                TEST_ASSISTANT_PACKAGE,
                mHandler.getDefaultAssistantPackageForUser(TEST_USER_ID));
    }

    @Test
    public void testReportEgress_insertsNewUserEnabledByDefault() {
        mHandler.reportEgress(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE,
                TEST_ASSISTANT_PACKAGE);

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertNotNull(state);
        assertTrue(state.isReminderEnabled());
        assertFalse(state.isReminderPending());
        assertTrue(state.getLastReminderTimestamp() > 0);
        assertTrue(state.getLastEgressTimestamp() > 0);
        assertEquals(TEST_ASSISTANT_PACKAGE, state.getComponentName());
    }

    @Test
    public void testReportEgress_withCustomFeatureName_recordsFeature() {
        String customFeature = "Custom Feature";
        mHandler.reportEgress(TEST_USER_ID, customFeature, TEST_ASSISTANT_PACKAGE);

        EgressReminderState state = getReminderState(TEST_USER_ID, customFeature);
        assertNotNull(state);
        assertTrue(state.isReminderEnabled());
        assertFalse(state.isReminderPending());
        assertTrue(state.getLastReminderTimestamp() > 0);
        assertTrue(state.getLastEgressTimestamp() > 0);
    }

    @Test
    public void testReportEgress_updatesExistingUserEgressTime() {
        long pastTime = System.currentTimeMillis() - 10000;
        setReminderTimestamps(TEST_USER_ID, System.currentTimeMillis(), pastTime);
        EgressReminderState state1 = getReminderState(TEST_USER_ID);
        long originalEgress = state1.getLastEgressTimestamp();

        mHandler.reportEgress(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE,
                TEST_ASSISTANT_PACKAGE);

        EgressReminderState state2 = getReminderState(TEST_USER_ID);
        assertTrue(state2.getLastEgressTimestamp() > originalEgress);
        assertEquals(state1.getLastReminderTimestamp(), state2.getLastReminderTimestamp());
    }

    @Test
    public void testHandleUserUnlocked_noReminderShown_whenNotPending() {
        mHandler.reportEgress(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE,
                TEST_ASSISTANT_PACKAGE);

        mHandler.handleUserUnlocked(TEST_USER_ID);

        verify(mNotificationManager, never()).notifyAsUser(anyString(), anyInt(), any(), any());
    }

    @Test
    public void testHandleUserUnlocked_showsNotification_whenPending() {
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));
        mHandler.evaluateReminders(); // Sets pending = true

        mHandler.handleUserUnlocked(TEST_USER_ID);

        ArgumentCaptor<Notification> notificationCaptor =
                ArgumentCaptor.forClass(Notification.class);
        verify(mNotificationManager).notifyAsUser(
                eq("EgressReminderNotifier"),
                eq(EgressReminderNotifier.getNotificationId(
                        EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE)),
                notificationCaptor.capture(),
                eq(UserHandle.of(TEST_USER_ID))
        );

        Notification notification = notificationCaptor.getValue();
        assertNotNull(notification);
        verify(mNotificationManager).createNotificationChannel(any(NotificationChannel.class));
        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertFalse(state.isReminderPending());
        assertTrue(state.getLastReminderTimestamp() > state.getLastEgressTimestamp());
    }

    @Test
    public void testHandleUserUnlocked_noNotification_whenDisabled() {
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));
        mHandler.evaluateReminders(); // Sets pending = true

        mHandler.handleDoNotShowAgain(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE);

        mHandler.handleUserUnlocked(TEST_USER_ID);

        verify(mNotificationManager, never()).notifyAsUser(anyString(), anyInt(), any(), any());
    }

    @Test
    public void testHandleDoNotShowAgain_disablesRemindersAndCancelsNotification() {
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        String customFeature = "Custom Feature";
        mDbHandler.recordEgress(
                TEST_USER_ID, customFeature, now - 1000,
                TEST_ASSISTANT_PACKAGE);
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));
        mHandler.evaluateReminders(); // Sets pending = true

        mHandler.handleDoNotShowAgain(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE);

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertFalse(state.isReminderEnabled());
        assertFalse(state.isReminderPending());

        EgressReminderState customState =
                getReminderState(TEST_USER_ID, customFeature);
        assertNotNull(customState);
        assertTrue(customState.isReminderEnabled());

        verify(mNotificationManager).cancelAsUser(
                eq("EgressReminderNotifier"),
                eq(EgressReminderNotifier.getNotificationId(
                        EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE)),
                eq(UserHandle.of(TEST_USER_ID)));
    }

    @Test
    public void testHandleDoNotShowAgain_withFeatureName_disablesOnlySpecificFeature() {
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        String customFeature = "Custom Feature";
        mDbHandler.recordEgress(
                TEST_USER_ID, customFeature, now - 1000,
                TEST_ASSISTANT_PACKAGE);

        mHandler.handleDoNotShowAgain(TEST_USER_ID, customFeature);

        EgressReminderState proactiveState = getReminderState(TEST_USER_ID);
        assertTrue(proactiveState.isReminderEnabled());

        EgressReminderState customState =
                getReminderState(TEST_USER_ID, customFeature);
        assertNotNull(customState);
        assertFalse(customState.isReminderEnabled());

        verify(mNotificationManager).cancelAsUser(
                eq("EgressReminderNotifier"),
                eq(EgressReminderNotifier.getNotificationId(customFeature)),
                eq(UserHandle.of(TEST_USER_ID)));
    }

    @Test
    public void testHandleUserUnlocked_showsNotification_forCustomFeature_whenPending() {
        long now = System.currentTimeMillis();
        String customFeature = "Custom Feature";
        mDbHandler.recordEgress(
                TEST_USER_ID, customFeature, now - 1000,
                TEST_ASSISTANT_PACKAGE);
        mDbHandler.setReminderPending(TEST_USER_ID, customFeature, true);

        mHandler.handleUserUnlocked(TEST_USER_ID);

        ArgumentCaptor<Notification> notificationCaptor =
                ArgumentCaptor.forClass(Notification.class);
        verify(mNotificationManager).notifyAsUser(
                eq("EgressReminderNotifier"),
                eq(EgressReminderNotifier.getNotificationId(customFeature)),
                notificationCaptor.capture(),
                eq(UserHandle.of(TEST_USER_ID))
        );

        Notification notification = notificationCaptor.getValue();
        assertNotNull(notification);
        EgressReminderState customState =
                getReminderState(TEST_USER_ID, customFeature);
        assertNotNull(customState);
        assertFalse(customState.isReminderPending());
        assertTrue(customState.getLastReminderTimestamp() >= now - 1000);
    }

    @Test
    public void testHandleUserUnlocked_showsMultipleNotifications_whenMultipleFeaturesPending() {
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        mDbHandler.setReminderPending(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE, true);

        String customFeature = "Custom Feature";
        mDbHandler.recordEgress(
                TEST_USER_ID, customFeature, now - 1000,
                TEST_ASSISTANT_PACKAGE);
        mDbHandler.setReminderPending(TEST_USER_ID, customFeature, true);

        mHandler.handleUserUnlocked(TEST_USER_ID);

        verify(mNotificationManager).notifyAsUser(
                eq("EgressReminderNotifier"),
                eq(EgressReminderNotifier.getNotificationId(
                        EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE)),
                any(Notification.class),
                eq(UserHandle.of(TEST_USER_ID))
        );
        verify(mNotificationManager).notifyAsUser(
                eq("EgressReminderNotifier"),
                eq(EgressReminderNotifier.getNotificationId(customFeature)),
                any(Notification.class),
                eq(UserHandle.of(TEST_USER_ID))
        );
    }

    @Test
    public void testEvaluateReminders_marksPending_whenThresholdExceeded() {
        long now = System.currentTimeMillis();

        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);

        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));

        mHandler.evaluateReminders();

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertTrue(state.isReminderPending());
    }

    @Test
    public void testEvaluateReminders_doesNotMarkPending_whenEgressNotRecent() {
        long now = System.currentTimeMillis();

        setReminderTimestamps(
                TEST_USER_ID,
                now - REMINDER_INTERVAL_MILLIS - 1000,
                now - REMINDER_INTERVAL_MILLIS - 1000);

        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));

        mHandler.evaluateReminders();

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertFalse(state.isReminderPending());
    }

    @Test
    public void testEvaluateReminders_doesNotMarkPending_whenTimerNotExpired() {
        long now = System.currentTimeMillis();

        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS + 10000, now - 1000);

        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));

        mHandler.evaluateReminders();

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertFalse(state.isReminderPending());
    }

    @Test
    public void testSetReminderTimestamps() {
        setReminderTimestamps(TEST_USER_ID, 1000L, 2000L);
        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertNotNull(state);
        assertEquals(1000L, state.getLastReminderTimestamp());
        assertEquals(2000L, state.getLastEgressTimestamp());
    }

    @Test
    public void testEvaluateReminders_triggersPendingCorrectly() {
        long now = System.currentTimeMillis();

        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));

        mHandler.evaluateReminders();

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertTrue(state.isReminderPending());
    }

    @Test
    public void testGetReminderState_returnsNullForNonExistentUser() {
        assertNull(getReminderState(999));
    }

    @Test
    public void testDeleteUser_deletesUserFromDatabase() {
        setReminderTimestamps(TEST_USER_ID, 1000L, 2000L);
        assertNotNull(getReminderState(TEST_USER_ID));

        mDbHandler.deleteUser(TEST_USER_ID);

        assertNull(getReminderState(TEST_USER_ID));
    }

    @Test
    public void testShowNotification_showsNotification() {
        mHandler.getNotifier().showNotification(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE);

        ArgumentCaptor<Notification> notificationCaptor =
                ArgumentCaptor.forClass(Notification.class);
        verify(mNotificationManager).notifyAsUser(
                eq("EgressReminderNotifier"),
                eq(EgressReminderNotifier.getNotificationId(
                        EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE)),
                notificationCaptor.capture(),
                eq(UserHandle.of(TEST_USER_ID))
        );
        assertNotNull(notificationCaptor.getValue());
    }

    @Test
    public void testHandleUserRemoved_cleansUpDatabaseAndCaches() {
        setReminderTimestamps(TEST_USER_ID, 1000L, 2000L);
        mHandler.onAssistantRoleChanged(TEST_USER_ID);
        assertEquals(
                TEST_ASSISTANT_PACKAGE,
                mHandler.getDefaultAssistantPackageForUser(TEST_USER_ID));
        assertNotNull(getReminderState(TEST_USER_ID));

        when(mRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_ASSISTANT), eq(UserHandle.of(TEST_USER_ID))))
                .thenReturn(Collections.emptyList());

        mHandler.handleUserRemoved(TEST_USER_ID);

        assertNull(getReminderState(TEST_USER_ID));
        assertNull(mHandler.getDefaultAssistantPackageForUser(TEST_USER_ID));
    }

    @Test
    public void testGetDefaultAssistantPackageForUser_queriesRoleManagerOnCacheMiss() {
        int newUserId = 10;
        when(mRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_ASSISTANT), eq(UserHandle.of(newUserId))))
                .thenReturn(Collections.singletonList("com.example.newassistant"));

        assertEquals(
                "com.example.newassistant",
                mHandler.getDefaultAssistantPackageForUser(newUserId));
    }

    @Test
    public void testOnAssistantRoleChanged_resetsReminderCadenceAndUpdatesCache() {
        setReminderTimestamps(TEST_USER_ID, 1000L, 2000L);
        String customFeature = "Custom Feature";
        mDbHandler.recordEgress(
                TEST_USER_ID, customFeature, 3000L, TEST_ASSISTANT_PACKAGE);
        assertEquals(
                TEST_ASSISTANT_PACKAGE,
                mHandler.getDefaultAssistantPackageForUser(TEST_USER_ID));

        String newAssistant = "com.example.new.assistant";
        when(mRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_ASSISTANT), eq(UserHandle.of(TEST_USER_ID))))
                .thenReturn(Collections.singletonList(newAssistant));

        mHandler.onAssistantRoleChanged(TEST_USER_ID);

        assertEquals(
                newAssistant,
                mHandler.getDefaultAssistantPackageForUser(TEST_USER_ID));

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertNotNull(state);
        assertTrue(state.getLastReminderTimestamp() > 0L);
        assertEquals(0L, state.getLastEgressTimestamp());
        assertFalse(state.isReminderPending());

        EgressReminderState customState =
                getReminderState(TEST_USER_ID, customFeature);
        assertNotNull(customState);
        assertTrue(customState.getLastReminderTimestamp() > 0L);
        assertEquals(0L, customState.getLastEgressTimestamp());
        assertFalse(customState.isReminderPending());
    }

    @Test
    public void testOnAssistantRoleChanged_uncachedUser_populatesCacheWithoutResetting() {
        int uncachedUserId = 99;
        setReminderTimestamps(uncachedUserId, 1000L, 2000L);

        when(mRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_ASSISTANT), eq(UserHandle.of(uncachedUserId))))
                .thenReturn(Collections.singletonList("com.example.uncached.assistant"));

        mHandler.onAssistantRoleChanged(uncachedUserId);

        assertEquals(
                "com.example.uncached.assistant",
                mHandler.getDefaultAssistantPackageForUser(uncachedUserId));

        EgressReminderState state = getReminderState(uncachedUserId);
        assertNotNull(state);
        assertEquals(1000L, state.getLastReminderTimestamp());
        assertEquals(2000L, state.getLastEgressTimestamp());
    }

    @Test
    public void testEvaluateReminders_multiUser_evaluatesAllUsersSimultaneously() {
        int user0 = 0;
        int user10 = 10;
        long now = System.currentTimeMillis();

        // User 0 needs a reminder (egress is recent, reminder is old)
        setReminderTimestamps(
                user0, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        // User 10 does not need a reminder (egress is old)
        setReminderTimestamps(
                user10,
                now - REMINDER_INTERVAL_MILLIS - 1000,
                now - REMINDER_INTERVAL_MILLIS - 1000);

        when(mUserManager.getUserHandles(true)).thenReturn(
                List.of(UserHandle.of(user0), UserHandle.of(user10)));

        mHandler.evaluateReminders();

        EgressReminderState stateUser0 = getReminderState(user0);
        assertNotNull(stateUser0);
        assertTrue(stateUser0.isReminderPending());

        EgressReminderState stateUser10 = getReminderState(user10);
        assertNotNull(stateUser10);
        assertFalse(stateUser10.isReminderPending());
    }

    @Test
    public void testEvaluateReminders_prunesInactiveUsersFromDatabaseAndCaches() {
        int activeUser = 0;
        int deletedUser = 10;
        long now = System.currentTimeMillis();

        setReminderTimestamps(activeUser, now - 1000, now - 1000);
        setReminderTimestamps(deletedUser, now - 1000, now - 1000);

        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(activeUser)));

        mHandler.evaluateReminders();

        assertNotNull(getReminderState(activeUser));
        assertNull(getReminderState(deletedUser));
    }

    @Test
    public void testEvaluateReminders_doesNotMarkPending_whenPersonalContextDisabled() {
        when(mPersonalContextManager.isEnabled()).thenReturn(false);
        long now = System.currentTimeMillis();

        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));

        mHandler.evaluateReminders();

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertNotNull(state);
        assertFalse(state.isReminderPending());
    }

    @Test
    public void testEvaluateReminders_alreadyPending_keepsPending() {
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        mDbHandler.setReminderPending(
                TEST_USER_ID,
                EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE,
                true);

        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));

        mHandler.evaluateReminders();

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertNotNull(state);
        assertTrue(state.isReminderPending());
    }

    @Test
    public void testGetAllReminderStates_returnsAllUsersAndFeatures() {
        setReminderTimestamps(0, 1000L, 2000L);
        setReminderTimestamps(10, 3000L, 4000L);
        mDbHandler.recordEgress(
                10, "Custom Feature", 5000L, TEST_ASSISTANT_PACKAGE);

        List<EgressReminderState> states = mDbHandler.getAllReminderStates();
        assertNotNull(states);
        assertEquals(3, states.size());

        Set<Integer> userIds = new HashSet<>();
        for (EgressReminderState state : states) {
            userIds.add(state.getUserId());
        }
        assertTrue(userIds.contains(0));
        assertTrue(userIds.contains(10));
    }

    @Test
    public void testPccEgressPeriodicService_execution_evaluatesReminders() throws Exception {
        PccSandboxManagerInternal mockPccManager = mock(PccSandboxManagerInternal.class);
        doAnswer(invocation -> {
            mHandler.evaluateReminders();
            return null;
        }).when(mockPccManager).onPeriodicCleanupJob();
        LocalServices.addService(PccSandboxManagerInternal.class, mockPccManager);
        try {
            long now = System.currentTimeMillis();
            setReminderTimestamps(
                    TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
            when(mUserManager.getUserHandles(true)).thenReturn(
                    Collections.singletonList(UserHandle.of(TEST_USER_ID)));

            PccEgressPeriodicService jobService = new PccEgressPeriodicService();
            attachContextToService(jobService);
            jobService.onBind(null);

            JobParameters mockParams = mock(JobParameters.class);

            boolean workOngoing = jobService.onStartJob(mockParams);
            assertTrue(workOngoing);

            // Synchronize with BackgroundThread
            final CountDownLatch latch = new CountDownLatch(1);
            BackgroundThread.getExecutor().execute(latch::countDown);
            assertTrue(latch.await(5, TimeUnit.SECONDS));

            EgressReminderState state = getReminderState(TEST_USER_ID);
            assertTrue(state.isReminderPending());
        } finally {
            LocalServices.removeServiceForTest(PccSandboxManagerInternal.class);
        }
    }

    @Test
    public void testHandleUserUnlocked_noNotification_whenPersonalContextDisabled() {
        when(mPersonalContextManager.isEnabled()).thenReturn(false);
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));
        mHandler.evaluateReminders(); // Sets pending = true

        mHandler.handleUserUnlocked(TEST_USER_ID);

        verify(mNotificationManager, never()).notifyAsUser(anyString(), anyInt(), any(), any());
    }

    @Test
    public void testPersonalContextDisabled_dismissesNotificationAndResetsUser() {
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        mHandler.evaluateReminders(); // Sets pending = true

        ArgumentCaptor<Runnable> listenerCaptor = ArgumentCaptor.forClass(Runnable.class);

        mHandler.onBoot();

        verify(mPersonalContextManager).registerOnPersonalContextEnabledChangedListener(
                any(), listenerCaptor.capture());
        Runnable listener = listenerCaptor.getValue();
        assertNotNull(listener);

        when(mPersonalContextManager.isEnabled()).thenReturn(false);

        listener.run();

        verify(mNotificationManager).cancelAsUser(
                eq("EgressReminderNotifier"),
                eq(EgressReminderNotifier.getNotificationId(
                        EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE)),
                eq(UserHandle.of(TEST_USER_ID)));

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertNotNull(state);
        assertTrue(state.isReminderEnabled());
        assertFalse(state.isReminderPending());
        assertEquals(0, state.getLastEgressTimestamp());
    }

    @Test
    public void testPersonalContextEnabledChange_resetsUser() {
        when(mPersonalContextManager.isEnabled()).thenReturn(false);
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));

        mHandler.reportEgress(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE,
                TEST_ASSISTANT_PACKAGE);
        mHandler.handleDoNotShowAgain(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE);

        ArgumentCaptor<Runnable> listenerCaptor = ArgumentCaptor.forClass(Runnable.class);
        mHandler.onBoot();

        verify(mPersonalContextManager).registerOnPersonalContextEnabledChangedListener(
                any(), listenerCaptor.capture());
        Runnable listener = listenerCaptor.getValue();

        when(mPersonalContextManager.isEnabled()).thenReturn(true);

        listener.run();

        EgressReminderState state = getReminderState(TEST_USER_ID);
        assertNotNull(state);
        assertTrue(state.isReminderEnabled());
        assertFalse(state.isReminderPending());
        assertEquals(0, state.getLastEgressTimestamp());
    }

    @Test
    public void testReportEgress_registersListener() {
        ArgumentCaptor<Runnable> listenerCaptor = ArgumentCaptor.forClass(Runnable.class);

        mHandler.reportEgress(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE,
                TEST_ASSISTANT_PACKAGE);

        verify(mPersonalContextManager).registerOnPersonalContextEnabledChangedListener(
                any(), listenerCaptor.capture());
        assertNotNull(listenerCaptor.getValue());
    }

    @Test
    public void testGetDatabaseHandler_returnsUnderlyingHandler() {
        assertNotNull(mHandler.getDatabaseHandler());
        assertSame(mDbHandler, mHandler.getDatabaseHandler());
    }

    @Test
    public void testGetNotifier_returnsUnderlyingNotifier() {
        assertNotNull(mHandler.getNotifier());
    }

    @Test
    public void testUnlockReceiver_dynamicRegistrationAndUnregistration() {
        assertFalse(mHandler.isUnlockReceiverRegistered());

        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));

        mHandler.evaluateReminders();
        assertTrue(mHandler.isUnlockReceiverRegistered());

        mHandler.handleUserUnlocked(TEST_USER_ID);
        assertFalse(mHandler.isUnlockReceiverRegistered());
    }

    @Test
    public void testOnBoot_doesNotRegisterUnlockReceiver_whenNoPendingReminders() {
        assertFalse(mHandler.isUnlockReceiverRegistered());
        mHandler.onBoot();
        assertFalse(mHandler.isUnlockReceiverRegistered());
    }

    @Test
    public void testOnBoot_registersUnlockReceiver_whenPendingExists() {
        assertFalse(mHandler.isUnlockReceiverRegistered());

        long now = System.currentTimeMillis();
        setReminderTimestamps(TEST_USER_ID, now, now);
        mDbHandler.setReminderPending(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE, true);

        mHandler.onBoot();
        assertTrue(mHandler.isUnlockReceiverRegistered());
    }

    @Test
    public void testUnlockReceiver_staysRegisteredUntilAllUsersUnlocked() {
        int secondUserId = TEST_USER_ID + 10;
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        setReminderTimestamps(
                secondUserId, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        when(mUserManager.getUserHandles(true)).thenReturn(
                List.of(UserHandle.of(TEST_USER_ID), UserHandle.of(secondUserId)));

        mHandler.evaluateReminders();
        assertTrue(mHandler.isUnlockReceiverRegistered());

        // First user unlocks -> receiver remains registered for second user
        mHandler.handleUserUnlocked(TEST_USER_ID);
        assertTrue(mHandler.isUnlockReceiverRegistered());

        // Second user unlocks -> receiver unregisters
        mHandler.handleUserUnlocked(secondUserId);
        assertFalse(mHandler.isUnlockReceiverRegistered());
    }

    @Test
    public void testUnlockReceiver_unregistersOnDoNotShowAgain() {
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));

        mHandler.evaluateReminders();
        assertTrue(mHandler.isUnlockReceiverRegistered());

        mHandler.handleDoNotShowAgain(
                TEST_USER_ID, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE);
        assertFalse(mHandler.isUnlockReceiverRegistered());
    }

    @Test
    public void testUnlockReceiver_unregistersOnUserRemoved() {
        long now = System.currentTimeMillis();
        setReminderTimestamps(
                TEST_USER_ID, now - REMINDER_INTERVAL_MILLIS - 1000, now - 1000);
        when(mUserManager.getUserHandles(true)).thenReturn(
                Collections.singletonList(UserHandle.of(TEST_USER_ID)));

        mHandler.evaluateReminders();
        assertTrue(mHandler.isUnlockReceiverRegistered());

        mHandler.handleUserRemoved(TEST_USER_ID);
        assertFalse(mHandler.isUnlockReceiverRegistered());
    }

    private EgressReminderState getReminderState(int userId) {
        return getReminderState(
                userId, EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE);
    }

    private EgressReminderState getReminderState(int userId, @NonNull String featureName) {
        List<EgressReminderState> states = mDbHandler.getReminderStates(userId, featureName);
        return states.isEmpty() ? null : states.get(0);
    }

    private void setReminderTimestamps(
            int userId, long lastReminderTimestamp, long lastEgressTimestamp) {
        mDbHandler.recordEgress(
                userId,
                EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE,
                lastEgressTimestamp,
                TEST_ASSISTANT_PACKAGE);
        mDbHandler.recordReminderShown(
                userId,
                EgressReminderHandler.FEATURE_PROACTIVE_ASSISTANCE,
                lastReminderTimestamp);
    }

    private void attachContextToService(android.app.Service service) {
        try {
            java.lang.reflect.Method method =
                    android.content.ContextWrapper.class.getDeclaredMethod(
                            "attachBaseContext", Context.class);
            method.setAccessible(true);
            method.invoke(service, mTestContext);
        } catch (Exception e) {
            throw new RuntimeException("Failed to attach context to service", e);
        }
    }

    private static class TestContext extends ContextWrapper {
        private final NotificationManager mNotificationManager;
        private final RoleManager mRoleManager;
        private final JobScheduler mJobScheduler;
        private final UserManager mUserManager;
        private final PackageManager mPackageManager;
        private final PersonalContextManager mPersonalContextManager;

        TestContext(Context base, NotificationManager notificationManager, RoleManager roleManager,
                JobScheduler jobScheduler, UserManager userManager, PackageManager packageManager,
                PersonalContextManager personalContextManager) {
            super(base);
            mNotificationManager = notificationManager;
            mRoleManager = roleManager;
            mJobScheduler = jobScheduler;
            mUserManager = userManager;
            mPackageManager = packageManager;
            mPersonalContextManager = personalContextManager;
        }

        @Override
        public Object getSystemService(String name) {
            if (Context.NOTIFICATION_SERVICE.equals(name)) {
                return mNotificationManager;
            }
            if (Context.ROLE_SERVICE.equals(name)) {
                return mRoleManager;
            }
            if (Context.JOB_SCHEDULER_SERVICE.equals(name)) {
                return mJobScheduler;
            }
            if (Context.USER_SERVICE.equals(name)) {
                return mUserManager;
            }
            if (Context.PERSONAL_CONTEXT_SERVICE.equals(name)) {
                return mPersonalContextManager;
            }
            return super.getSystemService(name);
        }

        @Override
        public PackageManager getPackageManager() {
            return mPackageManager;
        }

        @Override
        public Context createDeviceProtectedStorageContext() {
            return new TestContext(
                    super.createDeviceProtectedStorageContext(),
                    mNotificationManager,
                    mRoleManager,
                    mJobScheduler,
                    mUserManager,
                    mPackageManager,
                    mPersonalContextManager);
        }

        @Override
        public Context createContextAsUser(UserHandle user, int flags) {
            // Mock to avoid requiring INTERACT_ACROSS_USERS_FULL permission
            return this;
        }

        @Override
        public Intent registerReceiverAsUser(BroadcastReceiver receiver, UserHandle user,
                IntentFilter filter, String broadcastPermission, Handler scheduler) {
            // Mock to avoid requiring INTERACT_ACROSS_USERS_FULL permission for UserHandle.ALL
            return null;
        }

        @Override
        public Intent registerReceiverForAllUsers(BroadcastReceiver receiver,
                IntentFilter filter, String broadcastPermission, Handler scheduler, int flags) {
            // Mock to avoid requiring INTERACT_ACROSS_USERS_FULL permission for UserHandle.ALL
            return null;
        }

        @Override
        public void unregisterReceiver(BroadcastReceiver receiver) {
            // Mock to avoid requiring active registration
        }
    }
}
