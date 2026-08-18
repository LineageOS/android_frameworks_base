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

package android.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.platform.test.ravenwood.RavenwoodRule;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Map;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class FeatureFlagUtilsTest {

    private static final String TEST_FEATURE = "test_feature_flag_ravenwood";

    @Rule
    public final RavenwoodRule mRavenwood = new RavenwoodRule.Builder()
            .setSystemPropertyMutable(FeatureFlagUtils.FFLAG_PREFIX + TEST_FEATURE, null)
            .setSystemPropertyMutable(FeatureFlagUtils.FFLAG_OVERRIDE_PREFIX + TEST_FEATURE, null)
            .setSystemPropertyMutable(FeatureFlagUtils.PERSIST_PREFIX + TEST_FEATURE, null)
            .build();

    @Test
    public void testGetAllFeatureFlags() {
        Map<String, String> flags = FeatureFlagUtils.getAllFeatureFlags();
        assertNotNull(flags);
    }

    @Test
    public void testGetAndSetFlag() {
        Context context = InstrumentationRegistry.getTargetContext();

        FeatureFlagUtils.getAllFeatureFlags().put(TEST_FEATURE, "true");
        assertTrue(FeatureFlagUtils.isEnabled(context, TEST_FEATURE));

        FeatureFlagUtils.getAllFeatureFlags().put(TEST_FEATURE, "false");
        assertFalse(FeatureFlagUtils.isEnabled(context, TEST_FEATURE));
    }
}
