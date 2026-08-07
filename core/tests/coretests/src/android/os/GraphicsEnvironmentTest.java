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

package android.os;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link GraphicsEnvironment}.
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
@DisabledOnRavenwood(reason = "GraphicsEnvironment is not fully supported on Ravenwood")
public class GraphicsEnvironmentTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private boolean invokeIsDeniedPackageStringMatch(String deniedPackage, String packageName) {
        try {
            java.lang.reflect.Method method = GraphicsEnvironment.class.getDeclaredMethod(
                    "isDeniedPackageStringMatch", String.class, String.class);
            method.setAccessible(true);
            return (boolean) method.invoke(null, deniedPackage, packageName);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void testAngleDenylist_isDeniedPackageStringMatch_flagDisabled() {
        mSetFlagsRule.disableFlags(Flags.FLAG_ENABLE_ANGLE_DENYLIST_WILDCARD);

        // Exact match
        assertTrue(invokeIsDeniedPackageStringMatch("com.test", "com.test"));

        // Mismatch
        assertFalse(invokeIsDeniedPackageStringMatch("com.test", "com.test2"));

        // Null/Empty deniedPackage
        assertFalse(invokeIsDeniedPackageStringMatch(null, "com.test"));
        assertFalse(invokeIsDeniedPackageStringMatch("", "com.test"));

        // Null/Empty packageName
        assertFalse(invokeIsDeniedPackageStringMatch("com.test", null));

        // Wildcard is treated as literal
        assertFalse(invokeIsDeniedPackageStringMatch("com.test*", "com.test.app"));
        assertTrue(invokeIsDeniedPackageStringMatch("com.test*", "com.test*"));
    }

    @Test
    public void testAngleDenylist_isDeniedPackageStringMatch_flagEnabled() {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_ANGLE_DENYLIST_WILDCARD);

        // Null/Empty checks
        assertFalse(invokeIsDeniedPackageStringMatch(null, "com.test"));
        assertFalse(invokeIsDeniedPackageStringMatch("", "com.test"));
        assertFalse(invokeIsDeniedPackageStringMatch("com.test", null));
        assertFalse(invokeIsDeniedPackageStringMatch("com.test", ""));

        // No wildcard - Exact match
        assertTrue(invokeIsDeniedPackageStringMatch("com.test", "com.test"));

        // No wildcard - Mismatch
        assertFalse(invokeIsDeniedPackageStringMatch("com.test", "com.test2"));

        // Wildcard - Match
        assertTrue(invokeIsDeniedPackageStringMatch("com.test*", "com.test"));
        assertTrue(invokeIsDeniedPackageStringMatch("com.test*", "com.test.app"));
        assertTrue(invokeIsDeniedPackageStringMatch("com.test.*", "com.test.app"));

        // Wildcard - Mismatch
        assertFalse(invokeIsDeniedPackageStringMatch("com.test*", "com.other"));
        assertFalse(invokeIsDeniedPackageStringMatch("com.test.*", "com.testapp"));

        // Wildcard - Package name shorter than prefix (len - 1)
        // deniedPackage: "com.test*" (len 9), prefix: "com.test" (len 8)
        // packageName: "com.tes" (len 7) -> shorter than 8
        assertFalse(invokeIsDeniedPackageStringMatch("com.test*", "com.tes"));
    }
}
