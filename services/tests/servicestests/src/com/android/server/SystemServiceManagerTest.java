/*
 * Copyright (C) 2021 The Android Open Source Project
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

import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.Context;
import android.content.pm.UserInfo;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.Log;

import androidx.test.core.app.ApplicationProvider;

import com.android.server.SystemService.TargetUser;
import com.android.server.flags.Flags;
import com.android.server.pm.UserManagerInternal;
import com.android.server.utils.TimingsTraceAndSlog;

import com.google.common.truth.Expect;
import com.google.common.truth.StringSubject;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tests for {@link SystemServiceManager}.
 */
public final class SystemServiceManagerTest {

    private static final String TAG = "SystemServiceManagerTest";

    private static final String[] NO_DUMP_ARGS = null;

    private static final Context sContext = ApplicationProvider.getApplicationContext();

    @Rule
    public final Expect expect = Expect.create();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private final SystemServiceManager mSystemServiceManager =
            new SystemServiceManager(sContext);

    private UserManagerInternal mUserManagerInternal;

    @Before
    public void setUp() {
        mUserManagerInternal = mock(UserManagerInternal.class);
        LocalServices.addService(UserManagerInternal.class, mUserManagerInternal);
        mSystemServiceManager.preSystemReady();
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(UserManagerInternal.class);
    }

    @Test
    public void testSealStartedServices() throws Exception {
        // must be effectively final, since it's changed from inner class below
        AtomicBoolean serviceStarted = new AtomicBoolean(false);
        SystemService service1 = new TestService() {
            @Override
            public void onStart() {
                serviceStarted.set(true);
            }
        };
        SystemService service2 = new TestService() {
            @Override
            public void onStart() {
                throw new IllegalStateException("Second service must not be called");
            }
        };

        // started services have their #onStart methods called
        mSystemServiceManager.startService(service1);
        assertWithMessage("service started").that(serviceStarted.get()).isTrue();

        // however, after locking started services, it is not possible to start a new service
        mSystemServiceManager.sealStartedServices();
        assertThrows(UnsupportedOperationException.class,
                () -> mSystemServiceManager.startService(service2));
    }

    @Test
    public void testDuplicateServices() throws Exception {
        AtomicInteger counter = new AtomicInteger(0);
        SystemService service = new TestService() {
            @Override
            public void onStart() {
                counter.incrementAndGet();
            }
        };

        mSystemServiceManager.startService(service);
        assertWithMessage("count after 1st start").that(counter.get()).isEqualTo(1);

        // manager does not start the same service twice
        mSystemServiceManager.startService(service);
        assertWithMessage("count after 2nd start").that(counter.get()).isEqualTo(1);
    }

    @Test
    public void onUserCompletedEventShouldNotThrowExceptionWithStoppedOrUnknownUser() {
        mSystemServiceManager.onUserCompletedEvent(99,
                SystemService.UserCompletedEventType.EVENT_TYPE_USER_STARTING);
    }

    @Test
    public void testDump_containsStartedService_noServices() throws Exception {
        String output = dump(NO_DUMP_ARGS);

        String expected = """
                No started services
                """;
        expect.withMessage("dump output").that(output).contains(expected);
    }

    @Test
    public void testDump_containsStartedService_oneService() throws Exception {
        TestService1 service = new TestService1();
        mSystemServiceManager.startService(service);

        String output = dump(NO_DUMP_ARGS);

        String expected = """
                1 started services:
                  com.android.server.SystemServiceManagerTest.TestService1
                """;
        expect.withMessage("dump output").that(output).contains(expected);
    }

    @Test
    public void testDump_containsStartedService_twoServices() throws Exception {
        TestService1 service1 = new TestService1();
        TestService2 service2 = new TestService2();
        mSystemServiceManager.startService(service1);
        mSystemServiceManager.startService(service2);

        String output = dump(NO_DUMP_ARGS);

        String expected = """
                2 started services:
                  com.android.server.SystemServiceManagerTest.TestService1
                  com.android.server.SystemServiceManagerTest.TestService2
                """;
        expect.withMessage("dump output").that(output).contains(expected);
    }

    @Test
    @EnableFlags(Flags.FLAG_SYSTEM_SERVICE_MANAGER_DUMP_IMPROVEMENTS)
    public void testDump_help() throws Exception {
        String output = dump("--help");

        expectDumpHelpOutput(output);
    }

    @Test
    @EnableFlags(Flags.FLAG_SYSTEM_SERVICE_MANAGER_DUMP_IMPROVEMENTS)
    public void testDump_helpShort() throws Exception {
        String output = dump("-h");

        expectDumpHelpOutput(output);
    }

    @Test
    @EnableFlags(Flags.FLAG_SYSTEM_SERVICE_MANAGER_DUMP_IMPROVEMENTS)
    public void testDump_invalidArgs() throws Exception {
        String output = dump("D'OH!");

        expectDumpHelpOutput(output).startsWith("Unknown option: D'OH!");
    }

    @Test
    @DisableFlags(Flags.FLAG_SYSTEM_SERVICE_MANAGER_DUMP_IMPROVEMENTS)
    public void testDump_invalidArgs_disabled() throws Exception {
        String expectOutput = dump(NO_DUMP_ARGS);
        String output = dump("D'OH!");

        expect.withMessage("dump output with invalid args").that(output).isEqualTo(expectOutput);
    }

    @Test
    @EnableFlags(Flags.FLAG_SYSTEM_SERVICE_MANAGER_DUMP_IMPROVEMENTS)
    public void testDump_listSupported_noUsers() throws Exception {
        TestService1 service1 = new TestService1();
        mSystemServiceManager.startService(service1);

        String output = dump("--list-supported");

        String expected = "com.android.server.SystemServiceManagerTest$TestService1:\n";
        expect.withMessage("dump output").that(output).contains(expected);
    }

    @Test
    @EnableFlags(Flags.FLAG_SYSTEM_SERVICE_MANAGER_DUMP_IMPROVEMENTS)
    public void testDump_listSupported_oneUser() throws Exception {
        TestService1 service1 = new TestService1();
        mSystemServiceManager.startService(service1);

        onUserStarting(42);

        String output = dump("--list-supported");

        String expected = "com.android.server.SystemServiceManagerTest$TestService1:42";
        expect.withMessage("dump output").that(output).contains(expected);
    }

    @Test
    @EnableFlags(Flags.FLAG_SYSTEM_SERVICE_MANAGER_DUMP_IMPROVEMENTS)
    public void testDump_listSupported_twoUsers() throws Exception {
        TestService1 service1 = new TestService1();
        mSystemServiceManager.startService(service1);

        onUserStarting(42);
        onUserStarting(108);

        String output = dump("--list-supported");

        String expected = "com.android.server.SystemServiceManagerTest$TestService1:42,108";
        expect.withMessage("dump output").that(output).contains(expected);
    }

    @Test
    @EnableFlags(Flags.FLAG_SYSTEM_SERVICE_MANAGER_DUMP_IMPROVEMENTS)
    public void testDump_listSupported_userArg() throws Exception {
        UserSpecificTestService service = new UserSpecificTestService(42);
        mSystemServiceManager.startService(service);

        onUserStarting(42);
        onUserStarting(108);

        // For user 42, it should be listed
        String output42 = dump("--list-supported", "--user", "42");

        expect.withMessage("dump output for user 42").that(output42).contains(
                "com.android.server.SystemServiceManagerTest$UserSpecificTestService");

        // For user 108, it should NOT be listed
        String output108 = dump("--list-supported", "--user", "108");

        expect.withMessage("dump output for user 108").that(output108).doesNotContain(
                "com.android.server.SystemServiceManagerTest$UserSpecificTestService");
    }

    @Test
    @EnableFlags(Flags.FLAG_SYSTEM_SERVICE_MANAGER_DUMP_IMPROVEMENTS)
    public void testDump_listSupported_invalidUserArg() throws Exception {
        String output = dump("--list-supported", "--user", "forty-two");

        expect.withMessage("dump output").that(output).contains("Error: Invalid user: forty-two");
    }

    @Test
    @EnableFlags(Flags.FLAG_SYSTEM_SERVICE_MANAGER_DUMP_IMPROVEMENTS)
    public void testDump_listSupported_userArgVerbose() throws Exception {
        // Supports all (42 and 108) -> true for 42
        TestService1 service1 = new TestService1();
        // Supports only 108 -> false for 42
        UserSpecificTestService service2 = new UserSpecificTestService(108);
        mSystemServiceManager.startService(service1);
        mSystemServiceManager.startService(service2);

        onUserStarting(42);

        String output = dump("--list-supported", "-V", "--user", "42");

        StringSubject expectThatDumpOutput = expect.withMessage("dump output").that(output);
        expectThatDumpOutput.contains(
                "com.android.server.SystemServiceManagerTest$TestService1:supported");
        expectThatDumpOutput.contains(
                "com.android.server.SystemServiceManagerTest$UserSpecificTestService:unsupported");
    }

    private void onUserStarting(@UserIdInt int userId) {
        UserInfo userInfo = new UserInfo(userId, "User_" + userId, UserInfo.FLAG_FULL);
        when(mUserManagerInternal.getUserInfo(userId)).thenReturn(userInfo);

        mSystemServiceManager.onUserStarting(
                new TimingsTraceAndSlog("SystemServiceManagerTest", 0),
                userId);
    }

    private String dump(@Nullable String... args) throws IOException {
        try (StringWriter sw = new StringWriter(); PrintWriter pw = new PrintWriter(sw)) {
            mSystemServiceManager.dump(pw, args);
            return sw.toString();
        }
    }

    private StringSubject expectDumpHelpOutput(String output) {
        StringSubject expectThatDumpOutput = expect.withMessage("dump output").that(output);
        expectThatDumpOutput.contains("SystemServiceManager dump options:");
        expectThatDumpOutput.contains("--list-supported [-V] [--user ID]");
        return expectThatDumpOutput;
    }

    private static class TestService extends SystemService {
        TestService() {
            super(sContext);
        }

        @Override
        public void onStart() {}
    }

    private static final class TestService1 extends TestService {
    }

    private static final class TestService2 extends TestService {
    }

    private static final class UserSpecificTestService extends TestService {
        private final int mSupportedUserId;

        UserSpecificTestService(@UserIdInt int supportedUserId) {
            mSupportedUserId = supportedUserId;
        }

        @Override
        public boolean isUserSupported(TargetUser user) {
            int userId = user.getUserIdentifier();
            boolean supported = userId == mSupportedUserId;
            Log.v(TAG, "isUserSupported(user=" + userId + ", supported=" + mSupportedUserId + "): "
                    + supported);
            return supported;
        }
    }
}
