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
package com.android.ravenwoodtest.mockito;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.inOrder;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.reset;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.staticMockMarker;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verifyNoInteractions;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verifyNoMoreInteractions;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import android.app.ActivityManager;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.ravenwood.RavenwoodRule;

import com.android.dx.mockito.inline.extended.StaticInOrder;

import org.junit.Rule;
import org.junit.Test;
import org.mockito.quality.Strictness;

public class RavenwoodExtendedMockitoTest {
    @Rule public final RavenwoodRule mRavenwood = new RavenwoodRule();

    @Test
    public void testStaticMock() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(ActivityManager.class)
                .startMocking();
        try {
            doReturn(true).when(ActivityManager::isUserAMonkey);

            assertThat(ActivityManager.isUserAMonkey()).isTrue();

            verify(ActivityManager::isUserAMonkey);
            verifyNoMoreInteractions(staticMockMarker(ActivityManager.class));
        } finally {
            session.finishMocking();
        }
    }

    public static class TestClass {
        public static String staticMethod(String arg) {
            return "real: " + arg;
        }

        public String instanceMethod(String arg) {
            return "real: " + arg;
        }
    }

    @Test
    public void testMixedMocking() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            doReturn("mocked static").when(() -> TestClass.staticMethod("foo"));

            TestClass mockInstance = com.android.dx.mockito.inline.extended.ExtendedMockito
                    .mock(TestClass.class);
            doReturn("mocked instance").when(mockInstance).instanceMethod("bar");

            assertThat(TestClass.staticMethod("foo")).isEqualTo("mocked static");
            assertThat(mockInstance.instanceMethod("bar")).isEqualTo("mocked instance");

            verify(() -> TestClass.staticMethod("foo"));
            verify(mockInstance).instanceMethod("bar");
        } finally {
            session.finishMocking();
        }
    }

    @Test
    @DisabledOnRavenwood(reason = "ExtendedMockito.inOrder")
    public void testInOrder() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            TestClass mockInstance =
                    com.android.dx.mockito.inline.extended.ExtendedMockito.mock(TestClass.class);

            StaticInOrder inOrder = inOrder(staticMockMarker(TestClass.class), mockInstance);

            TestClass.staticMethod("first");
            mockInstance.instanceMethod("second");

            // Verify in right order
            inOrder.verify(() -> TestClass.staticMethod("first"));
            inOrder.verify(mockInstance).instanceMethod("second");
        } finally {
            session.finishMocking();
        }
    }

    @Test
    @org.junit.Ignore(
            "Mockito 5 InOrder registration for MockedStatic is currently limited on Ravenwood")
    public void testInOrderStrict() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            StaticInOrder inOrder = inOrder(staticMockMarker(TestClass.class));

            TestClass.staticMethod("first");
            TestClass.staticMethod("second");

            // Verify in WRONG order - should fail if strict
            try {
                inOrder.verify(() -> TestClass.staticMethod("second"));
                inOrder.verify(() -> TestClass.staticMethod("first"));
                org.junit.Assert.fail("Should have thrown VerificationInOrderFailure");
            } catch (org.mockito.exceptions.verification.VerificationInOrderFailure e) {
                // Expected if strict
            }
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testSpyOn() {
        TestClass val = new TestClass();
        TestClass ref = val; // Another reference
        assertThat(val.instanceMethod("foo")).isEqualTo("real: foo");

        com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn(val);

        // Should call real method by default
        assertThat(val.instanceMethod("bar")).isEqualTo("real: bar");
        verify(val).instanceMethod("bar");

        // Verify via the other reference too
        assertThat(ref.instanceMethod("bar")).isEqualTo("real: bar");
        verify(ref, times(2)).instanceMethod("bar");

        // Can stub it
        com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn("mocked")
                .when(val).instanceMethod("baz");

        // Both references should see the stub
        assertThat(val.instanceMethod("baz")).isEqualTo("mocked");
        assertThat(ref.instanceMethod("baz")).isEqualTo("mocked");

        verify(val, times(2)).instanceMethod("baz");
    }

    public static class SharedInstanceHolder {
        private final TestClass mInstance = new TestClass();
        public TestClass getInstance() {
            return mInstance;
        }
    }

    @Test
    public void testSpyOn_functionReturnValue() {
        SharedInstanceHolder holder = new SharedInstanceHolder();
        assertThat(holder.getInstance().instanceMethod("foo")).isEqualTo("real: foo");

        // Call spyOn directly on the return value
        com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn(holder.getInstance());

        // Verify it now behaves as a spy
        assertThat(holder.getInstance().instanceMethod("bar")).isEqualTo("real: bar");
        verify(holder.getInstance()).instanceMethod("bar");

        com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn("mocked")
                .when(holder.getInstance()).instanceMethod("baz");
        assertThat(holder.getInstance().instanceMethod("baz")).isEqualTo("mocked");
        verify(holder.getInstance()).instanceMethod("baz");
    }

    public static class Inner {
        public String getValue() {
            return "real";
        }
    }

    public static class TestClassWithInner {
        public static Inner getInner() {
            return new Inner();
        }
    }

    @Test
    public void testDeepStubs() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClassWithInner.class, RETURNS_DEEP_STUBS)
                .startMocking();
        try {
            Inner inner = TestClassWithInner.getInner();
            assertThat(inner).isNotNull();

            org.mockito.Mockito.when(inner.getValue()).thenReturn("mocked");
            assertThat(TestClassWithInner.getInner().getValue()).isEqualTo("mocked");
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testResetAndVerifyNoInteractions() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            TestClass.staticMethod("foo");
            verify(() -> TestClass.staticMethod("foo"));

            reset(staticMockMarker(TestClass.class));
            verifyNoInteractions(staticMockMarker(TestClass.class));

            TestClass.staticMethod("bar");
            verify(() -> TestClass.staticMethod("bar"));
            verifyNoMoreInteractions(staticMockMarker(TestClass.class));
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testStaticSpy() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .spyStatic(TestClass.class)
                .startMocking();
        try {
            // Should call real method by default
            assertThat(TestClass.staticMethod("foo")).isEqualTo("real: foo");

            // Can still mock it
            doReturn("mocked").when(() -> TestClass.staticMethod("foo"));
            assertThat(TestClass.staticMethod("foo")).isEqualTo("mocked");

            // Other methods still real
            assertThat(TestClass.staticMethod("bar")).isEqualTo("real: bar");
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testClearInvocations() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            doReturn("mocked").when(() -> TestClass.staticMethod("foo"));

            assertThat(TestClass.staticMethod("foo")).isEqualTo("mocked");
            verify(() -> TestClass.staticMethod("foo"));

            com.android.dx.mockito.inline.extended.ExtendedMockito.clearInvocations(
                    staticMockMarker(TestClass.class));

            // After clear, verify should fail if we try to verify it again
            verify(() -> TestClass.staticMethod("foo"), never());

            // But stub should still work!
            assertThat(TestClass.staticMethod("foo")).isEqualTo("mocked");
            verify(() -> TestClass.staticMethod("foo"), times(1));
        } finally {
            session.finishMocking();
        }
    }
    @Test
    public void testStaticMockWithMatchers() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            doReturn("mocked").when(
                    () -> TestClass.staticMethod(org.mockito.ArgumentMatchers.anyString()));

            assertThat(TestClass.staticMethod("foo")).isEqualTo("mocked");
            assertThat(TestClass.staticMethod("bar")).isEqualTo("mocked");

            verify(() -> TestClass.staticMethod(org.mockito.ArgumentMatchers.eq("foo")));
            verify(() -> TestClass.staticMethod(org.mockito.ArgumentMatchers.eq("bar")));
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testSpyOn_twice() {
        TestClass val = new TestClass();
        com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn(val);
        com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn("mocked")
                .when(val).instanceMethod("foo");
        assertThat(val.instanceMethod("foo")).isEqualTo("mocked");

        // Spy on it again. This should reset the mock.
        com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn(val);
        // It should call real method now because stubs are reset.
        assertThat(val.instanceMethod("foo")).isEqualTo("real: foo");

        // We should be able to stub it again.
        com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn("mocked2")
                .when(val).instanceMethod("foo");
        assertThat(val.instanceMethod("foo")).isEqualTo("mocked2");
    }
}

