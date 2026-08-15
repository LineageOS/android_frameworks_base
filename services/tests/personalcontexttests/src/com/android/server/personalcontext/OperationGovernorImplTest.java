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

package com.android.server.personalcontext;

import static com.google.common.truth.Truth.assertThat;

import android.provider.DeviceConfig;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.modules.utils.testing.TestableDeviceConfig.TestableDeviceConfigRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class OperationGovernorImplTest {

    @Rule public final TestableDeviceConfigRule mDeviceConfigRule = new TestableDeviceConfigRule();

    @Test
    public void testCheckHintLimitAndRecord_unconstrainedLimit_allowsHints() {
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "-1",
                false);

        final OperationGovernorImpl governor = new OperationGovernorImpl(() -> 1000L);
        governor.start();

        assertThat(governor.checkHintLimitAndRecord(10)).isTrue();
        assertThat(governor.checkHintLimitAndRecord(100)).isTrue();
    }

    @Test
    public void testCheckHintLimitAndRecord_withinLimit_allowsHints() {
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "1000",
                false);
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "5",
                false);

        final OperationGovernorImpl governor = new OperationGovernorImpl(() -> 1000L);
        governor.start();

        assertThat(governor.checkHintLimitAndRecord(2)).isTrue();
        assertThat(governor.checkHintLimitAndRecord(3)).isTrue();
    }

    @Test
    public void testCheckHintLimitAndRecord_exceedsLimit_returnsFalse() {
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "1000",
                false);
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "2",
                false);

        final OperationGovernorImpl governor = new OperationGovernorImpl(() -> 1000L);
        governor.start();

        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();
        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();
    }

    @Test
    public void testCheckHintLimitAndRecord_slidingWindowPruning_allowsNewHintsAfterWindowPasses() {
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "1000",
                false);
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "1",
                false);

        final long[] currentTime = {1000L};
        final OperationGovernorImpl governor = new OperationGovernorImpl(() -> currentTime[0]);
        governor.start();

        // 1st hint at T = 1000ms: allowed
        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();

        // 2nd hint at T = 1000ms: exceeded -> rejected
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();

        // Advance time beyond 1000ms window
        currentTime[0] = 2500L;

        // 3rd hint at T = 2500ms: 1st hint pruned, allowed
        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();
    }

    @Test
    public void testOnPropertiesChanged_increasesMaxAllowedHints_allowsPreviouslyBlockedHints() {
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "1000",
                false);
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "1",
                false);

        final OperationGovernorImpl governor = new OperationGovernorImpl(() -> 1000L);
        governor.start();

        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();

        // Update property dynamically to allow 3 hints
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "3",
                false);

        // Additional hints are now allowed up to the new limit of 3
        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();
        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();
    }

    @Test
    public void testOnPropertiesChanged_reducesMaxAllowedHints_blocksSubsequentHints() {
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "1000",
                false);
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "5",
                false);

        final OperationGovernorImpl governor = new OperationGovernorImpl(() -> 1000L);
        governor.start();

        // Record 2 hints (allowed under initial limit of 5)
        assertThat(governor.checkHintLimitAndRecord(2)).isTrue();

        // Reduce limit dynamically to 2
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "2",
                false);

        // 3rd hint is now blocked since 2 hints are already recorded
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();
    }

    @Test
    public void testOnPropertiesChanged_reducesWindowSize_adjustsPruningCutoff() {
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "2000",
                false);
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "1",
                false);

        final long[] currentTime = {1000L};
        final OperationGovernorImpl governor = new OperationGovernorImpl(() -> currentTime[0]);
        governor.start();

        // Hint 1 at T = 1000ms: allowed
        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();

        // Advance to T = 2200ms (within 2000ms window: 2200 - 2000 = 200 < 1000ms)
        currentTime[0] = 2200L;
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();

        // Reduce window size to 1000ms: cutoff becomes 2200 - 1000 = 1200ms (> 1000ms)
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "1000",
                false);

        // Hint 1 is now pruned under the new 1000ms window -> new hint is allowed
        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();
    }

    @Test
    public void testOnPropertiesChanged_switchesToUnconstrainedLimit() {
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "1000",
                false);
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "1",
                false);

        final OperationGovernorImpl governor = new OperationGovernorImpl(() -> 1000L);
        governor.start();

        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();

        // Switch to unconstrained limit (-1)
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "-1",
                false);

        // All subsequent hints allowed
        assertThat(governor.checkHintLimitAndRecord(10)).isTrue();
    }

    @Test
    public void testOnPropertiesChanged_ignoresOtherNamespaceUpdates() {
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "1000",
                false);
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "1",
                false);

        final OperationGovernorImpl governor = new OperationGovernorImpl(() -> 1000L);
        governor.start();

        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();

        // Set property on another namespace
        DeviceConfig.setProperty(
                "other_namespace",
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "10",
                false);

        // Limit in personal_context is unchanged
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();
    }

    @Test
    public void testOnPropertiesChanged_updatesBothWindowAndMaxHints() {
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "1000",
                false);
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "1",
                false);

        final long[] currentTime = {1000L};
        final OperationGovernorImpl governor = new OperationGovernorImpl(() -> currentTime[0]);
        governor.start();

        assertThat(governor.checkHintLimitAndRecord(1)).isTrue();
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();

        // Update both properties
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_RATE_LIMIT_WINDOW_MS,
                "5000",
                false);
        DeviceConfig.setProperty(
                FeatureConstants.NAMESPACE_PERSONAL_CONTEXT,
                FeatureConstants.KEY_MAX_ALLOWED_HINTS_IN_WINDOW,
                "3",
                false);

        currentTime[0] = 3000L;
        // Within 5000ms window, 1 hint already recorded from T=1000ms. Allowed up to 3 total.
        assertThat(governor.checkHintLimitAndRecord(2)).isTrue();
        // Now 3 hints recorded (1 at 1000ms + 2 at 3000ms) -> 4th is rejected
        assertThat(governor.checkHintLimitAndRecord(1)).isFalse();
    }
}
