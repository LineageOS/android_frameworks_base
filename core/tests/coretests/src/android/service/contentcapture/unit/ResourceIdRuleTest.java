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
public final class ResourceIdRuleTest {

    @Test
    public void build_defaultValues() {
        ViewRule.ResourceIdRule rule = new ViewRule.ResourceIdRule("res_id");
        assertThat(rule.getId()).isEqualTo("res_id");
        assertThat(rule.getParentResourceIds()).isEmpty();
        assertThat(rule.getSkipPrefixes()).isEmpty();
    }

    @Test
    public void build_allFields_success() {
        List<String> parentResIds = Arrays.asList("id/parent1", "id/parent2");
        List<String> skipPrefixes = Collections.singletonList("id/skip");
        int lookupDepth = 4;

        ViewRule.ResourceIdRule rule =
                new ViewRule.ResourceIdRule("res_id", parentResIds, skipPrefixes, lookupDepth);

        assertThat(rule.getParentResourceIds()).containsExactlyElementsIn(parentResIds);
        assertThat(rule.getSkipPrefixes()).containsExactlyElementsIn(skipPrefixes);
        assertThat(rule.getLookupDepth()).isEqualTo(lookupDepth);
    }

    @Test
    public void testEquals() {
        List<String> res1 = Collections.singletonList("Res1");
        List<String> res2 = Collections.singletonList("Res2");
        List<String> skip1 = Collections.singletonList("Skip1");
        List<String> skip2 = Collections.singletonList("Skip2");

        ViewRule.ResourceIdRule base = new ViewRule.ResourceIdRule("Res1", res1, skip1, 3);
        ViewRule.ResourceIdRule same = new ViewRule.ResourceIdRule("Res1", res1, skip1, 3);
        ViewRule.ResourceIdRule diffRes = new ViewRule.ResourceIdRule("Res2", res2, skip1, 3);
        ViewRule.ResourceIdRule diffSkip = new ViewRule.ResourceIdRule("Res1", res1, skip2, 3);
        ViewRule.ResourceIdRule diffDepth = new ViewRule.ResourceIdRule("Res1", res1, skip1, 5);

        assertThat(base.equals(same)).isTrue();
        assertThat(same.equals(base)).isTrue();
        assertThat(base.equals(base)).isTrue();
        assertThat(diffRes.equals(diffRes)).isTrue();
        assertThat(diffSkip.equals(diffSkip)).isTrue();
        assertThat(diffDepth.equals(diffDepth)).isTrue();
        assertThat(base.equals(diffRes)).isFalse();
        assertThat(diffRes.equals(base)).isFalse();
        assertThat(base.equals(diffSkip)).isFalse();
        assertThat(diffSkip.equals(base)).isFalse();
        assertThat(base.equals(diffDepth)).isFalse();
        assertThat(diffDepth.equals(base)).isFalse();
        assertThat(base.equals(null)).isFalse();
    }

    @Test
    public void testParceling() {
        List<String> res1 = Collections.singletonList("Res1");
        List<String> skip1 = Collections.singletonList("Skip1");
        ViewRule.ResourceIdRule original = new ViewRule.ResourceIdRule("res_id", res1, skip1, 0);
        android.os.Parcel parcel = android.os.Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        ViewRule.ResourceIdRule cloned = ViewRule.ResourceIdRule.CREATOR.createFromParcel(parcel);
        assertThat(cloned).isEqualTo(original);
        parcel.recycle();
    }

    @Test
    public void testHashCode() {
        List<String> res1 = Collections.singletonList("Res1");
        List<String> skip1 = Collections.singletonList("Skip1");
        ViewRule.ResourceIdRule original = new ViewRule.ResourceIdRule("res_id", res1, skip1, 0);
        ViewRule.ResourceIdRule same = new ViewRule.ResourceIdRule("res_id", res1, skip1, 0);
        assertThat(original.hashCode()).isEqualTo(same.hashCode());
    }

    @Test
    public void testToString() {
        ViewRule.ResourceIdRule original = new ViewRule.ResourceIdRule("res_id");
        assertThat(original.toString()).contains("ResourceIdRule");
    }
}
