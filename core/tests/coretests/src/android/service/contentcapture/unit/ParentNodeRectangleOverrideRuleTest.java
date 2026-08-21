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

package android.service.contentcapture.unit;

import static com.google.common.truth.Truth.assertThat;

import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.conversation.ViewRule;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class ParentNodeRectangleOverrideRuleTest {

    @Test
    public void build_defaultValues() {
        ViewRule.ParentNodeRectangleOverrideRule rule =
                new ViewRule.ParentNodeRectangleOverrideRule(1);
        assertThat(rule.getParentAncestorLevel()).isEqualTo(1);
    }

    @Test
    public void build_allFields_success() {
        List<String> resourceIds = Arrays.asList("id/parent_container", "id/another_wrapper");
        int maxLookupDepth = 3;

        ViewRule.ParentNodeRectangleOverrideRule rule =
                new ViewRule.ParentNodeRectangleOverrideRule(
                        1, maxLookupDepth, resourceIds, true, false);

        assertThat(rule.getResourceIds()).containsExactlyElementsIn(resourceIds);
        assertThat(rule.getMaxLookupDepth()).isEqualTo(maxLookupDepth);
        assertThat(rule.shouldInheritVerticalBoundaries()).isTrue();
        assertThat(rule.shouldInheritHorizontalBoundaries()).isFalse();
    }

    @Test
    public void testEquals() {
        List<String> res1 = Collections.singletonList("Res1");
        List<String> res2 = Collections.singletonList("Res2");

        ViewRule.ParentNodeRectangleOverrideRule base =
                new ViewRule.ParentNodeRectangleOverrideRule(1, 2, res1, true, true);
        ViewRule.ParentNodeRectangleOverrideRule same =
                new ViewRule.ParentNodeRectangleOverrideRule(1, 2, res1, true, true);

        assertThat(base.equals(same)).isTrue();
        assertThat(same.equals(base)).isTrue();
    }

    @Test
    public void testParceling() {
        List<String> res1 = Collections.singletonList("Res1");
        ViewRule.ParentNodeRectangleOverrideRule original =
                new ViewRule.ParentNodeRectangleOverrideRule(1, 2, res1, true, true);
        android.os.Parcel parcel = android.os.Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        ViewRule.ParentNodeRectangleOverrideRule cloned =
                ViewRule.ParentNodeRectangleOverrideRule.CREATOR.createFromParcel(parcel);
        assertThat(cloned).isEqualTo(original);
        parcel.recycle();
    }

    @Test
    public void testHashCode() {
        List<String> res1 = Collections.singletonList("Res1");
        ViewRule.ParentNodeRectangleOverrideRule original =
                new ViewRule.ParentNodeRectangleOverrideRule(1, 2, res1, true, true);
        ViewRule.ParentNodeRectangleOverrideRule same =
                new ViewRule.ParentNodeRectangleOverrideRule(1, 2, res1, true, true);
        assertThat(original.hashCode()).isEqualTo(same.hashCode());
    }

    @Test
    public void testToString() {
        ViewRule.ParentNodeRectangleOverrideRule original =
                new ViewRule.ParentNodeRectangleOverrideRule(1);
        assertThat(original.toString()).contains("ParentNodeRectangleOverrideRule");
    }
}
