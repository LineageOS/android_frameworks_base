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
package com.android.ravenwoodtest.uitest;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assume.assumeTrue;

import android.content.pm.PackageManager;
import android.platform.test.ravenwood.RavenwoodExperimentalApiChecker;
import android.platform.test.ravenwood.RavenwoodRule;

import androidx.test.core.app.ActivityScenario;

import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Simple test using {@link ActivityScenario}.
 */
@android.platform.test.annotations.DisabledOnRavenwood(blockedBy = PackageManager.class,
        reason = "ActivityScenario uses unsupported API resolveIntent()")
public class RavenwoodActivityScenarioTest {
    @BeforeClass
    public static void beforeClass() {
        if (RavenwoodRule.isOnRavenwood()) {
            assumeTrue(RavenwoodExperimentalApiChecker.isExperimentalApiEnabled());
        }
    }

    @Test
    public void testActivityResumed() {
        try (ActivityScenario<TestActivity> scenario =
                     ActivityScenario.launch(TestActivity.class)) {
            scenario.onActivity(activity -> {
                assertThat(activity.isDestroyed()).isFalse();
                assertThat(activity.isFinishing()).isFalse();
            });
        }
    }

    @Test
    public void testActivityWithViewResumed() {
        try (ActivityScenario<TestViewActivity> scenario =
                     ActivityScenario.launch(TestViewActivity.class)) {
            scenario.onActivity(activity -> {
                assertThat(activity.isDestroyed()).isFalse();
                assertThat(activity.isFinishing()).isFalse();
            });
        }
    }
}
