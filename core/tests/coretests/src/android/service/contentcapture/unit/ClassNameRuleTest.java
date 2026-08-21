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

import android.os.Parcel;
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
public final class ClassNameRuleTest {

    @Test
    public void constructor_defaultValues() {
        ViewRule.ClassNameRule rule =
                new ViewRule.ClassNameRule("android.widget.TextView");
        assertThat(rule.getClassName()).isEqualTo("android.widget.TextView");
        assertThat(rule.getParentClassNames()).isEmpty();
    }

    @Test
    public void constructor_allFields_success() {
        List<String> parentClassNames =
                Arrays.asList("android.widget.LinearLayout", "android.view.ViewGroup");
        int lookupDepth = 5;

        ViewRule.ClassNameRule rule =
                new ViewRule.ClassNameRule(
                        "android.widget.TextView", parentClassNames, lookupDepth);

        assertThat(rule.getParentClassNames()).containsExactlyElementsIn(parentClassNames);
        assertThat(rule.getLookupDepth()).isEqualTo(lookupDepth);
    }

    @Test
    public void testEquals() {
        List<String> pcn1 = Collections.singletonList("PCN1");

        ViewRule.ClassNameRule base =
                new ViewRule.ClassNameRule("android.widget.TextView", pcn1, 3);
        ViewRule.ClassNameRule same =
                new ViewRule.ClassNameRule("android.widget.TextView", pcn1, 3);

        assertThat(base.equals(same)).isTrue();
        assertThat(same.equals(base)).isTrue();
        assertThat(base.equals(base)).isTrue();
        assertThat(base.equals(null)).isFalse();
    }

    @Test
    public void testHashCode() {
        ViewRule.ClassNameRule rule1 =
                new ViewRule.ClassNameRule(
                        "android.widget.TextView",
                        Collections.singletonList("android.widget.LinearLayout"),
                        5);
        ViewRule.ClassNameRule rule2 =
                new ViewRule.ClassNameRule(
                        "android.widget.TextView",
                        Collections.singletonList("android.widget.LinearLayout"),
                        5);
        assertThat(rule1.hashCode()).isEqualTo(rule2.hashCode());
    }

    @Test
    public void testToString() {
        ViewRule.ClassNameRule rule =
                new ViewRule.ClassNameRule("android.widget.LinearLayout");
        assertThat(rule.toString()).isNotNull();
    }

    @Test
    public void testParceling() {
        ViewRule.ClassNameRule original =
                new ViewRule.ClassNameRule(
                        "android.widget.TextView",
                        Collections.singletonList("android.widget.LinearLayout"),
                        5);

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        ViewRule.ClassNameRule reconstructed =
                ViewRule.ClassNameRule.CREATOR.createFromParcel(parcel);
        assertThat(reconstructed).isEqualTo(original);
        assertThat(reconstructed.describeContents()).isEqualTo(0);
        parcel.recycle();
    }
}
