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

package com.android.ravenwoodtest.unittests;

import static org.junit.Assert.assertEquals;

import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.ravenwood.RavenwoodTestStats;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@RunWith(JUnit4.class)
public class RavenwoodTestStatsTest {

    @Retention(RetentionPolicy.RUNTIME)
    @interface TestDummyAnnotation {
        String value() default "";
    }

    @Retention(RetentionPolicy.RUNTIME)
    @interface TestDummyAnnotation2 {
        String name() default "";
        int age() default 0;
    }

    @Retention(RetentionPolicy.RUNTIME)
    @interface TestDummyAnnotation3 {
        String[] values() default {};
    }

    @TestDummyAnnotation("hello")
    private static class DummyClass1 {}

    @TestDummyAnnotation2(name = "alice", age = 20)
    private static class DummyClass2 {}

    @TestDummyAnnotation2(name = "bob")
    private static class DummyClass3 {}

    @TestDummyAnnotation3(values = {"a", "b"})
    private static class DummyClass4 {}

    @DisabledOnRavenwood(reason = "testing")
    private static class DummyClass5 {}

    @Test
    public void testGetAnnotations_element() {
        assertEquals(
                "@com.android.ravenwoodtest.unittests.RavenwoodTestStatsTest"
                + "$TestDummyAnnotation(\"hello\")",
                RavenwoodTestStats.getAnnotations(DummyClass1.class));

        assertEquals(
                "@com.android.ravenwoodtest.unittests.RavenwoodTestStatsTest"
                + "$TestDummyAnnotation2(age = 20, name = \"alice\")",
                RavenwoodTestStats.getAnnotations(DummyClass2.class));

        assertEquals(
                "@com.android.ravenwoodtest.unittests.RavenwoodTestStatsTest"
                + "$TestDummyAnnotation2(name = \"bob\")",
                RavenwoodTestStats.getAnnotations(DummyClass3.class));

        assertEquals(
                "@com.android.ravenwoodtest.unittests.RavenwoodTestStatsTest"
                + "$TestDummyAnnotation3(values = {\"a\", \"b\"})",
                RavenwoodTestStats.getAnnotations(DummyClass4.class));

        assertEquals("@DisabledOnRavenwood(reason = \"testing\")",
                RavenwoodTestStats.getAnnotations(DummyClass5.class));
    }

    @Test
    public void testGetAnnotations_kotlinMetadataIgnored() {
        assertEquals("", RavenwoodTestStats.getAnnotations(KotlinDummyClass.class));
    }
}
