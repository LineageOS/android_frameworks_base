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

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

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

    private final SystemServiceManager mSystemServiceManager =
            new SystemServiceManager(sContext);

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
        assertWithMessage("dump output").that(output).contains(expected);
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
        assertWithMessage("dump output").that(output).contains(expected);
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
        assertWithMessage("dump output").that(output).contains(expected);
    }

    private String dump(String[] args) throws IOException {
        try (StringWriter sw = new StringWriter(); PrintWriter pw = new PrintWriter(sw)) {
            mSystemServiceManager.dump(pw, args);
            return sw.toString();
        }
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
}
