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
package android.platform.test.ravenwood;

import android.annotation.NonNull;
import android.platform.test.ravenwood.RavenwoodEnablementChecker.PolicyChecker;
import android.platform.test.ravenwood.RavenwoodEnablementChecker.RunPolicy;

import org.junit.runner.Description;

/**
 * {@link PolicyChecker} to skip tests annotated with {@code @Suppress}.
 */
class SuppressAnnotationPolicyChecker implements PolicyChecker {
    private static final String[] SUPPRESS_ANNOTATIONS = {
            "androidx.test.filters.Suppress",
            "android.test.suitebuilder.annotation.Suppress"
    };

    @Override
    public RunPolicy getClassPolicy(@NonNull Class<?> testClass) {
        if (AnnotationPolicyChecker.hasAnnotationByNames(testClass, SUPPRESS_ANNOTATIONS)) {
            return RunPolicy.NeverRun;
        }
        return RunPolicy.Unspecified;
    }

    @Override
    public RunPolicy getMethodPolicy(Description description) {
        if (description.isTest()
                && AnnotationPolicyChecker.hasAnnotationByNames(
                        description, SUPPRESS_ANNOTATIONS)) {
            return RunPolicy.NeverRun;
        }
        return getClassPolicy(RavenwoodImplUtils.getDescriptionTestClass(description));
    }
}
