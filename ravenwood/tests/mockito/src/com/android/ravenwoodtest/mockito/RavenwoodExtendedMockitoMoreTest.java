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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doCallRealMethod;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doThrow;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.staticMockMarker;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import android.platform.test.ravenwood.RavenwoodRule;

import org.junit.Rule;
import org.junit.Test;
import org.mockito.exceptions.base.MockitoAssertionError;
import org.mockito.quality.Strictness;

public class RavenwoodExtendedMockitoMoreTest {
    @Rule public final RavenwoodRule mRavenwood = new RavenwoodRule();

    public static class TestClass {
        public static String staticMethod(String arg) {
            return "real: " + arg;
        }

        public static void staticVoidMethod(String arg) {
            // real implementation
        }
    }

    @Test
    public void testDoThrow() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            doThrow(new RuntimeException("mocked")).when(() -> TestClass.staticMethod(anyString()));

            assertThrows(RuntimeException.class, () -> TestClass.staticMethod("foo"));
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testDoAnswer() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            doAnswer(invocation -> "answered: " + invocation.getArgument(0))
                    .when(() -> TestClass.staticMethod(anyString()));

            assertThat(TestClass.staticMethod("foo")).isEqualTo("answered: foo");
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testDoNothing() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            doNothing().when(() -> TestClass.staticVoidMethod(anyString()));

            TestClass.staticVoidMethod("foo");
            verify(() -> TestClass.staticVoidMethod("foo"));
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testDoCallRealMethod() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            // First mock it to return something else
            com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn("mocked").when(
                    () -> TestClass.staticMethod(anyString()));
            assertThat(TestClass.staticMethod("foo")).isEqualTo("mocked");

            // Then tell it to call real method
            doCallRealMethod().when(() -> TestClass.staticMethod("foo"));
            assertThat(TestClass.staticMethod("foo")).isEqualTo("real: foo");
            assertThat(TestClass.staticMethod("bar")).isEqualTo("mocked");
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testChainedStubbing() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn("first")
                    .doReturn("second")
                    .when(() -> TestClass.staticMethod(anyString()));

            assertThat(TestClass.staticMethod("any")).isEqualTo("first");
            assertThat(TestClass.staticMethod("any")).isEqualTo("second");
            assertThat(TestClass.staticMethod("any")).isEqualTo("second");
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testStubStaticVoidMethod() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            doThrow(new RuntimeException("mocked")).when(
                    () -> TestClass.staticVoidMethod(anyString()));

            assertThrows(RuntimeException.class, () -> TestClass.staticVoidMethod("foo"));
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testMarkerClassCast() {
        // No session active. This used to throw ClassCastException.
        TestClass marker = staticMockMarker(TestClass.class);
        assertThat(marker).isNull();
    }

    @Test
    public void testVerifyNeverFails() {

        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            TestClass.staticMethod("foo");

            // This SHOULD fail with MockitoAssertionError because it WAS called.
            // But currently it might throw IllegalArgumentException because of the loop catching
            // Throwable.
            assertThrows(MockitoAssertionError.class, () -> {
                verify(() -> TestClass.staticMethod("foo"), never());
            });
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testVerificationModes() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            TestClass.staticMethod("foo");
            TestClass.staticMethod("foo");

            verify(() -> TestClass.staticMethod("foo"), times(2));
            verify(() -> TestClass.staticMethod("bar"), never());
        } finally {
            session.finishMocking();
        }
    }
}
