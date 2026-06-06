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
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

import android.platform.test.ravenwood.RavenwoodRule;

import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mockito;
import org.mockito.quality.Strictness;

public class RavenwoodExtendedMockitoComplexTest {
    @Rule public final RavenwoodRule mRavenwood = new RavenwoodRule();

    public static class TestClass {
        public static String staticMethod(String arg) {
            return "real: " + arg;
        }
    }

    @Test
    public void testMockSettingsDefaultAnswer() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class,
                        Mockito.withSettings().defaultAnswer(invocation -> "default"))
                .startMocking();
        try {
            assertThat(TestClass.staticMethod("any")).isEqualTo("default");

            doReturn("mocked").when(() -> TestClass.staticMethod("foo"));
            assertThat(TestClass.staticMethod("foo")).isEqualTo("mocked");
            assertThat(TestClass.staticMethod("bar")).isEqualTo("default");
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testArgumentMatchers() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            doReturn("mocked").when(() -> TestClass.staticMethod(anyString()));

            assertThat(TestClass.staticMethod("anything")).isEqualTo("mocked");

            verify(() -> TestClass.staticMethod(eq("anything")));
            verify(() -> TestClass.staticMethod(anyString()));
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testWhenThenReturn() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(TestClass.class)
                .startMocking();
        try {
            com.android.dx.mockito.inline.extended.ExtendedMockito.when(
                    TestClass.staticMethod("foo")).thenReturn("bar");

            assertThat(TestClass.staticMethod("foo")).isEqualTo("bar");
        } finally {
            session.finishMocking();
        }
    }

    @Test
    public void testMockSettingsReturnsMocks() {
        var session = mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(RavenwoodExtendedMockitoTest.TestClassWithInner.class,
                        Mockito.withSettings().defaultAnswer(Mockito.RETURNS_MOCKS))
                .startMocking();
        try {
            RavenwoodExtendedMockitoTest.Inner inner =
                    RavenwoodExtendedMockitoTest.TestClassWithInner.getInner();
            assertThat(inner).isNotNull();
            assertThat(org.mockito.Mockito.mockingDetails(inner).isMock()).isTrue();
        } finally {
            session.finishMocking();
        }
    }
}
