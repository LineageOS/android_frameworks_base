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

package com.android.platform.test.ravenwood.ravenrunner;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Ignore;
import org.junit.Test;
import org.junit.internal.builders.IgnoredClassRunner;
import org.junit.runner.Description;
import org.junit.runner.Request;
import org.junit.runner.Runner;
import org.junit.runner.notification.RunNotifier;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Objects;

public class SubprocessRunnerTest {

    public static class NormalTestClass {
        @Test
        public void testDummy() {}
    }

    @Ignore("Test ignore")
    public static class IgnoredTestClass {
        @Test
        public void testDummy() {}
    }

    @Target({ElementType.TYPE})
    @Retention(RetentionPolicy.RUNTIME)
    public @interface ClassIgnoredTestAnnotation {
        @ClassIgnoredTestAnnotation
        final class Holder {
            static final ClassIgnoredTestAnnotation INSTANCE = Objects.requireNonNull(
                    Holder.class.getAnnotation(ClassIgnoredTestAnnotation.class));
        }
    }

    private static class DummyClassIgnoredRunner extends Runner {
        private final Description mDescription;

        DummyClassIgnoredRunner(Class<?> clazz) {
            mDescription = Description.createTestDescription(
                    clazz, "<init>", ClassIgnoredTestAnnotation.Holder.INSTANCE);
        }

        @Override
        public Description getDescription() {
            return mDescription;
        }

        @Override
        public void run(RunNotifier notifier) {}
    }

    @Test
    public void testShouldSkipClass_normalClass() {
        Runner runner = Request.aClass(NormalTestClass.class).getRunner();
        assertThat(SubprocessRunner.shouldSkipClass(runner)).isFalse();
    }

    @Test
    public void testShouldSkipClass_ignoredClassRunner() {
        Runner runner = Request.aClass(IgnoredTestClass.class).getRunner();
        assertThat(runner).isInstanceOf(IgnoredClassRunner.class);
        assertThat(SubprocessRunner.shouldSkipClass(runner)).isTrue();
    }

    @Test
    public void testShouldSkipClass_classIgnoredAnnotation() {
        Runner runner = new DummyClassIgnoredRunner(NormalTestClass.class);
        assertThat(SubprocessRunner.shouldSkipClass(runner)).isTrue();
    }
}
