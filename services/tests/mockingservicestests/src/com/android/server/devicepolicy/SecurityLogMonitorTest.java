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

package com.android.server.devicepolicy;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.*;

import android.app.admin.DeviceAdminReceiver;
import android.app.admin.SecurityLog;
import android.app.admin.SecurityLog.SecurityEvent;
import android.app.admin.flags.Flags;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.EventLog;
import android.util.EventLog.Event;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.dx.mockito.inline.extended.ExtendedMockito;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/**
 * Tests for {@link SecurityLogMonitor}.
 *
 * <p>Run this test with:
 *
 * <p>{@code atest
 * FrameworksMockingServicesTests:com.android.server.devicepolicy.SecurityLogMonitorTest}
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SecurityLogMonitorTest {
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private MockitoSession mMockitoSession;
    @Mock private DevicePolicyManagerService mService;
    @Mock private Injector mInjector;
    private Handler mHandler;
    private SecurityLogMonitor mMonitor;
    private Consumer<List<SecurityEvent>> mReadEventsHandler;

    @Before
    public void setUp() throws Exception {
        mReadEventsHandler = null;
        mMockitoSession =
                ExtendedMockito.mockitoSession()
                        .initMocks(this)
                        .strictness(Strictness.LENIENT)
                        .startMocking();

        when(mInjector.securityLogIsLoggingEnabled()).thenReturn(true);
        doAnswer(
                        invocation -> {
                            Collection<SecurityEvent> output = invocation.getArgument(0);
                            if (mReadEventsHandler != null) {
                                mReadEventsHandler.accept((List<SecurityEvent>) output);
                            }
                            return null;
                        })
                .when(mInjector)
                .securityLogReadEvents(any());

        doAnswer(
                        invocation -> {
                            Collection<SecurityEvent> output = invocation.getArgument(1);
                            if (mReadEventsHandler != null) {
                                mReadEventsHandler.accept((List<SecurityEvent>) output);
                            }
                            return null;
                        })
                .when(mInjector)
                .securityLogReadEventsSince(anyLong(), any());

        mHandler = new Handler(Looper.getMainLooper());
        mMonitor = new SecurityLogMonitor(mService, mHandler, mInjector);
    }

    @After
    public void tearDown() {
        if (mMockitoSession != null) {
            mMockitoSession.finishMocking();
        }
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED,
        Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING
    })
    public void testLifecycle_enableDisableResetsId() throws Exception {
        // 1. Enable logging for User 10
        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);
        verify(mInjector).securityLogSetLoggingEnabledProperty(true);

        // Mock a log event
        SecurityEvent event1 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command1");
                        },
                        SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler = list -> list.add(event1);

        // Force logs and wait
        forceLogsNoThrottle(mMonitor);
        // Wait for background thread to process (since we can't mock the thread easily, we sleep)
        // In a real test we might want to use a more robust synchronization,
        // but for now sleep is simple.
        SystemClock.sleep(500);

        // Verify retrieval works and ID starts at 0
        List<SecurityEvent> logs = mMonitor.retrieveLogs(10);
        assertThat(logs).isNotNull();
        assertThat(logs.size()).isEqualTo(1);
        assertThat(logs.get(0).getId()).isEqualTo(0);

        // 2. Disable logging for User 10
        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ false,
                /* auditLogEnabled= */ false);
        verify(mInjector).securityLogSetLoggingEnabledProperty(false);

        // Verify retrieval returns null immediately (state is gone)
        assertThat(mMonitor.retrieveLogs(10)).isNull();

        // 3. Enable logging for User 10 again (re-enable)
        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        // Mock another log event
        SecurityEvent event2 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command2");
                        },
                        SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler = list -> list.add(event2);

        // Force logs (sleep 1050ms first to pass FORCE_FETCH_THROTTLE_NS 1s limit)
        SystemClock.sleep(1050);
        forceLogsNoThrottle(mMonitor);
        // Wait for background thread to process (since we can't mock the thread easily, we sleep)
        // In a real test we might want to use a more robust synchronization,
        // but for now sleep is simple.
        SystemClock.sleep(500);

        // Verify retrieval works and ID restarts at 0 (proves reset and new state)
        logs = mMonitor.retrieveLogs(10);
        assertThat(logs).isNotNull();
        assertThat(logs.size()).isEqualTo(1);
        assertThat(logs.get(0).getId()).isEqualTo(0); // MUST be 0, not 1
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED,
        Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING
    })
    public void testLogging_sequentialIdsAndRedaction() throws Exception {
        // Generate real SecurityEvent objects using EventLog
        SecurityEvent event10 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_KEY_DESTRUCTION,
                                    new Object[] {1, "alias10", UserHandle.getUid(10, 123)});
                        },
                        SecurityLog.TAG_KEY_DESTRUCTION);

        SecurityEvent event20 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_KEY_DESTRUCTION,
                                    new Object[] {1, "alias20", UserHandle.getUid(20, 123)});
                        },
                        SecurityLog.TAG_KEY_DESTRUCTION);

        SecurityEvent eventNonUser =
                createEvent(
                        () -> {
                            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command");
                        },
                        SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler =
                list -> {
                    list.add(event10);
                    list.add(event20);
                    list.add(eventNonUser);
                };

        // Enable logging for User 10 (can access user0 and non-user specific events)
        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ false,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);
        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        // Force log processing
        forceLogsNoThrottle(mMonitor);

        // Wait for background thread to process (since we can't mock the thread easily, we sleep)
        // In a real test we might want to use a more robust synchronization,
        // but for now sleep is simple.
        SystemClock.sleep(500);

        // Verify that DPMS was notified for User 10
        verify(mService)
                .sendDeviceManagementAppCommand(
                        eq(DeviceAdminReceiver.ACTION_SECURITY_LOGS_AVAILABLE),
                        nullable(Bundle.class),
                        eq(10));

        // Retrieve logs for User 10
        List<SecurityEvent> logs = mMonitor.retrieveLogs(10);
        assertThat(logs).isNotNull();
        // Should contain event10 and eventNonUser, but NOT event20 (redacted)
        assertThat(logs.size()).isEqualTo(2);

        // Verify sequential IDs starting from 0
        assertThat(logs.get(0).getId()).isEqualTo(0);
        assertThat(logs.get(0).getTag()).isEqualTo(SecurityLog.TAG_KEY_DESTRUCTION);

        assertThat(logs.get(1).getId()).isEqualTo(1);
        assertThat(logs.get(1).getTag()).isEqualTo(SecurityLog.TAG_ADB_SHELL_CMD);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED,
        Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING
    })
    public void testLogging_deviceWideOnly() throws Exception {
        // Generate real SecurityEvent objects using EventLog
        SecurityEvent event0 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_KEY_DESTRUCTION,
                                    new Object[] {1, "alias0", UserHandle.getUid(0, 123)});
                        },
                        SecurityLog.TAG_KEY_DESTRUCTION);

        SecurityEvent event10 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_KEY_DESTRUCTION,
                                    new Object[] {1, "alias10", UserHandle.getUid(10, 123)});
                        },
                        SecurityLog.TAG_KEY_DESTRUCTION);

        SecurityEvent eventNonUser =
                createEvent(
                        () -> {
                            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command");
                        },
                        SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler =
                list -> {
                    list.add(event0);
                    list.add(event10);
                    list.add(eventNonUser);
                };

        // Enable logging for User USER_SYSTEM (can access non-user specific events only)
        mMonitor.setLoggingParams(
                UserHandle.USER_SYSTEM,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        // Force log processing
        forceLogsNoThrottle(mMonitor);

        // Wait for background thread to process (since we can't mock the thread easily, we sleep)
        // In a real test we might want to use a more robust synchronization,
        // but for now sleep is simple.
        SystemClock.sleep(500);

        // Verify that DPMS was notified for User USER_SYSTEM
        verify(mService)
                .sendDeviceManagementAppCommand(
                        eq(DeviceAdminReceiver.ACTION_SECURITY_LOGS_AVAILABLE),
                        nullable(Bundle.class),
                        eq(UserHandle.USER_SYSTEM));

        // Retrieve logs for User USER_SYSTEM
        List<SecurityEvent> logs = mMonitor.retrieveLogs(UserHandle.USER_SYSTEM);
        assertThat(logs).isNotNull();
        // Should only contain non-user specific events
        assertThat(logs.size()).isEqualTo(1);

        // Verify sequential IDs starting from 0
        assertThat(logs.get(0).getId()).isEqualTo(0);
        assertThat(logs.get(0).getTag()).isEqualTo(SecurityLog.TAG_ADB_SHELL_CMD);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED,
        Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING
    })
    public void testLogging_userAll() throws Exception {
        // Generate real SecurityEvent objects using EventLog
        SecurityEvent event0 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_KEY_DESTRUCTION,
                                    new Object[] {1, "alias0", UserHandle.getUid(0, 123)});
                        },
                        SecurityLog.TAG_KEY_DESTRUCTION);

        SecurityEvent event10 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_KEY_DESTRUCTION,
                                    new Object[] {1, "alias10", UserHandle.getUid(10, 123)});
                        },
                        SecurityLog.TAG_KEY_DESTRUCTION);

        SecurityEvent event20 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_KEY_DESTRUCTION,
                                    new Object[] {1, "alias10", UserHandle.getUid(20, 123)});
                        },
                        SecurityLog.TAG_KEY_DESTRUCTION);

        SecurityEvent eventNonUser =
                createEvent(
                        () -> {
                            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command");
                        },
                        SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler =
                list -> {
                    list.add(event0);
                    list.add(event10);
                    list.add(event20);
                    list.add(eventNonUser);
                };

        // Enable logging for User USER_ALL
        mMonitor.setLoggingParams(
                UserHandle.USER_ALL,
                /* deviceWide= */ false,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);
        mMonitor.setLoggingParams(
                UserHandle.USER_ALL,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        // Force log processing
        forceLogsNoThrottle(mMonitor);

        // Wait for background thread to process (since we can't mock the thread easily, we sleep)
        // In a real test we might want to use a more robust synchronization,
        // but for now sleep is simple.
        SystemClock.sleep(500);

        // Verify that DPMS was notified for User USER_ALL
        verify(mService)
                .sendDeviceManagementAppCommand(
                        eq(DeviceAdminReceiver.ACTION_SECURITY_LOGS_AVAILABLE),
                        nullable(Bundle.class),
                        eq(UserHandle.USER_ALL));

        // Retrieve logs for User USER_ALL
        List<SecurityEvent> logs = mMonitor.retrieveLogs(UserHandle.USER_ALL);
        assertThat(logs).isNotNull();
        assertThat(logs.size()).isEqualTo(4);
        assertThat(logs.get(0).getId()).isEqualTo(0);
        assertThat(logs.get(0).getTag()).isEqualTo(SecurityLog.TAG_KEY_DESTRUCTION);
        assertThat(logs.get(1).getId()).isEqualTo(1);
        assertThat(logs.get(1).getTag()).isEqualTo(SecurityLog.TAG_KEY_DESTRUCTION);
        assertThat(logs.get(2).getId()).isEqualTo(2);
        assertThat(logs.get(2).getTag()).isEqualTo(SecurityLog.TAG_KEY_DESTRUCTION);
        assertThat(logs.get(3).getId()).isEqualTo(3);
        assertThat(logs.get(3).getTag()).isEqualTo(SecurityLog.TAG_ADB_SHELL_CMD);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED,
        Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING
    })
    public void testLogging_multipleUsers() throws Exception {
        // 1. Generate real SecurityEvent objects
        SecurityEvent event10 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_KEY_DESTRUCTION,
                                    new Object[] {1, "alias10", UserHandle.getUid(10, 123)});
                        },
                        SecurityLog.TAG_KEY_DESTRUCTION);

        SecurityEvent event20 =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_KEY_DESTRUCTION,
                                    new Object[] {1, "alias20", UserHandle.getUid(20, 123)});
                        },
                        SecurityLog.TAG_KEY_DESTRUCTION);

        SecurityEvent eventNonUser =
                createEvent(
                        () -> {
                            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command");
                        },
                        SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler =
                list -> {
                    list.add(event10);
                    list.add(event20);
                    list.add(eventNonUser);
                };

        // 2. Enable logging for User 10
        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ false,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        // 3. Enable logging for User 20
        mMonitor.setLoggingParams(
                20,
                /* deviceWide= */ false,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        // 4. Enable logging for USER_SYSTEM
        mMonitor.setLoggingParams(
                UserHandle.USER_SYSTEM,
                /* deviceWide= */ false,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);
        mMonitor.setLoggingParams(
                UserHandle.USER_SYSTEM,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        // Force log processing
        forceLogsNoThrottle(mMonitor);
        SystemClock.sleep(500);

        // Verify DPMS was notified for all enabled users
        verify(mService)
                .sendDeviceManagementAppCommand(
                        eq(DeviceAdminReceiver.ACTION_SECURITY_LOGS_AVAILABLE),
                        nullable(Bundle.class),
                        eq(10));
        verify(mService)
                .sendDeviceManagementAppCommand(
                        eq(DeviceAdminReceiver.ACTION_SECURITY_LOGS_AVAILABLE),
                        nullable(Bundle.class),
                        eq(20));
        verify(mService)
                .sendDeviceManagementAppCommand(
                        eq(DeviceAdminReceiver.ACTION_SECURITY_LOGS_AVAILABLE),
                        nullable(Bundle.class),
                        eq(UserHandle.USER_SYSTEM));

        // 5. Verify logs for User 10
        List<SecurityEvent> logs10 = mMonitor.retrieveLogs(10);
        assertThat(logs10).isNotNull();
        assertThat(logs10.size()).isEqualTo(1);
        assertThat(logs10.get(0).getId()).isEqualTo(0);
        assertThat(logs10.get(0).getTag()).isEqualTo(SecurityLog.TAG_KEY_DESTRUCTION);

        // 6. Verify logs for User 20
        List<SecurityEvent> logs20 = mMonitor.retrieveLogs(20);
        assertThat(logs20).isNotNull();
        assertThat(logs20.size()).isEqualTo(1);
        assertThat(logs20.get(0).getId()).isEqualTo(0);
        assertThat(logs20.get(0).getTag()).isEqualTo(SecurityLog.TAG_KEY_DESTRUCTION);

        // 7. Verify logs for USER_SYSTEM
        List<SecurityEvent> logs0 = mMonitor.retrieveLogs(UserHandle.USER_SYSTEM);
        assertThat(logs0).isNotNull();
        assertThat(logs0.size()).isEqualTo(1);
        assertThat(logs0.get(0).getId()).isEqualTo(0);
        assertThat(logs0.get(0).getTag()).isEqualTo(SecurityLog.TAG_ADB_SHELL_CMD);
    }

    @Test
    @DisableFlags(android.app.admin.flags.Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING)
    public void testLogging_flagDisabled() throws Exception {
        // 1. Enable logging (old way)
        mMonitor.setLoggingParams(10, /* batchLogEnabled= */ true, /* auditLogEnabled= */ false);

        // Mock a log event
        SecurityEvent event =
                createEvent(
                        () -> {
                            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command");
                        },
                        SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler = list -> list.add(event);

        // Force logs and wait
        forceLogsNoThrottle(mMonitor);
        // Wait for background thread to process (since we can't mock the thread easily, we sleep)
        // In a real test we might want to use a more robust synchronization,
        // but for now sleep is simple.
        SystemClock.sleep(500);

        // Verify DPMS was notified for User 10 (mEnabledUser)
        verify(mService)
                .sendDeviceManagementAppCommand(
                        eq(DeviceAdminReceiver.ACTION_SECURITY_LOGS_AVAILABLE),
                        nullable(Bundle.class),
                        eq(10));

        // Retrieve logs (old way, no-args)
        List<SecurityEvent> logs = mMonitor.retrieveLogs();
        assertThat(logs).isNotNull();
        assertThat(logs.size()).isEqualTo(1);
        assertThat(logs.get(0).getId()).isEqualTo(0);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED,
        Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING
    })
    public void testLogging_rateLimiting_immediate() throws Exception {
        // 1. Enable logging for User 10
        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        // Mock a log event
        SecurityEvent event =
                createEvent(
                        () -> {
                            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command");
                        },
                        SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler = list -> list.add(event);

        // Force logs and wait
        forceLogsNoThrottle(mMonitor);
        SystemClock.sleep(500);

        // First retrieval should succeed
        List<SecurityEvent> logs = mMonitor.retrieveLogs(10);
        assertThat(logs).isNotNull();
        assertThat(logs.size()).isEqualTo(1);

        // Second retrieval immediately should return null (rate limited)
        assertThat(mMonitor.retrieveLogs(10)).isNull();
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED,
        Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING
    })
    public void testLogging_pauseResume() throws Exception {
        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        // Pause
        mMonitor.pause();

        SecurityEvent event =
                createEvent(
                        () -> {
                            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command");
                        },
                        SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler = list -> list.add(event);

        // Force logs
        forceLogsNoThrottle(mMonitor);
        SystemClock.sleep(500);

        // DPMS should NOT be notified because we are paused
        verify(mService, never())
                .sendDeviceManagementAppCommand(
                        eq(DeviceAdminReceiver.ACTION_SECURITY_LOGS_AVAILABLE),
                        nullable(Bundle.class),
                        anyInt());

        // Resume
        mMonitor.resume();
        SystemClock.sleep(500);

        // DPMS should be notified now
        verify(mService)
                .sendDeviceManagementAppCommand(
                        eq(DeviceAdminReceiver.ACTION_SECURITY_LOGS_AVAILABLE),
                        nullable(Bundle.class),
                        eq(10));
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED,
        Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING
    })
    public void testLogging_notificationLevel() throws Exception {
        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command");
        }, SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler = list -> {
            for (int i = 0; i < 1024; i++) {
                list.add(event);
            }
        };

        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        // Do not force logs. Wait for the background thread to run and hit the 1024 threshold.
        // Polling interval is usually longer, but initial read might happen.
        // We use pause() and resume() to forcefully suppress the force flag's early trigger, 
        // while allowing the threshold check to be verified by a plain resume.
        mMonitor.pause();
        forceLogsNoThrottle(mMonitor);
        SystemClock.sleep(500);
        mMonitor.resume();
        SystemClock.sleep(500);

        verify(mService, atLeastOnce())
                .sendDeviceManagementAppCommand(
                        eq(DeviceAdminReceiver.ACTION_SECURITY_LOGS_AVAILABLE),
                        nullable(Bundle.class),
                        eq(10));
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED,
        Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING
    })
    public void testLogging_bufferTruncation() throws Exception {
        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command");
        }, SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler = list -> {
            for (int i = 0; i < 10245; i++) {
                list.add(event);
            }
        };

        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        forceLogsNoThrottle(mMonitor);
        SystemClock.sleep(500);

        List<SecurityEvent> logs = mMonitor.retrieveLogs(10);
        assertThat(logs).isNotNull();
        // Since it truncated, it keeps exactly BUFFER_ENTRIES_MAXIMUM_LEVEL / 2
        // exactly 10240 / 2 = 5120.
        assertThat(logs.size()).isEqualTo(5120);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_POLICY_STREAMLINING_SECURITY_LOGGING_ENABLED,
        Flags.FLAG_MULTI_USER_MANAGEMENT_REPORTING
    })
    public void testLogging_criticalLevel() throws Exception {
        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(SecurityLog.TAG_ADB_SHELL_CMD, "command");
        }, SecurityLog.TAG_ADB_SHELL_CMD);

        mReadEventsHandler = list -> {
            for (int i = 0; i < 9217; i++) {
                list.add(event);
            }
        };

        mMonitor.setLoggingParams(
                10,
                /* deviceWide= */ true,
                /* batchLogEnabled= */ true,
                /* auditLogEnabled= */ false);

        forceLogsNoThrottle(mMonitor);
        SystemClock.sleep(500);

        // A log should be produced inside logd about buffer size critical.
        // We aren't capturing EventLog directly in unit tests easily unless mocked
        // or read from EventLog, but coverage will be improved because checkCriticalLevel()
        // is executed.
        List<SecurityEvent> logs = mMonitor.retrieveLogs(10);
        assertThat(logs.size()).isEqualTo(9217);
    }

    /**
     * Helper to create a real SecurityEvent by writing to EventLog and reading it back.
     *
     * <p>SecurityEvent requires a byte[] payload formatted exactly as a native
     * C android_log_event_list. Because generating this binary payload manually
     * is error-prone, we use EventLog.writeEvent as a serialization proxy to
     * generate the native payload inside the 'events' buffer, read it back
     * out, and extract the well-formed bytes to instantiate our test SecurityEvent.
     */
    private SecurityEvent createEvent(Runnable generator, int expectedTag) throws Exception {
        Long markerData = System.currentTimeMillis();
        EventLog.writeEvent(expectedTag, markerData);
        generator.run();

        List<Event> events = new ArrayList<>();
        // Give the message some time to show up in the log
        SystemClock.sleep(50);
        EventLog.readEvents(new int[] {expectedTag}, events);

        for (int i = 0; i < events.size() - 1; i++) {
            if (markerData.equals(events.get(i).getData())) {
                return new SecurityEvent(0, events.get(i + 1).getBytes());
            }
        }
        throw new AssertionError("Unable to locate marker event");
    }

    private void forceLogsNoThrottle(SecurityLogMonitor monitor) throws Exception {
        java.lang.reflect.Field field =
                SecurityLogMonitor.class.getDeclaredField("mLastForceNanos");
        field.setAccessible(true);
        field.setLong(monitor, 0);
        monitor.forceLogs();
    }
}
