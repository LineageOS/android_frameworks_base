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

import android.graphics.RectF;
import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.conversation.ViewRule;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Collections;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class RectangleRuleTest {

    private final ViewRule.ResourceIdRule mDummyResourceIdRule =
            new ViewRule.ResourceIdRule("res_id");
    private final ViewRule.ClassNameRule mDummyClassNameRule =
            new ViewRule.ClassNameRule("android.widget.TextView");

    @Test
    public void build_defaultValues() {
        ViewRule.RectangleRule rule =
                new ViewRule.RectangleRule(mDummyResourceIdRule, mDummyClassNameRule);
        assertThat(rule.getResourceIdRule()).isEqualTo(mDummyResourceIdRule);
    }

    @Test
    public void build_allFields_success() {
        RectF rect = new RectF(0, 0, 100, 100);
        List<String> resourceIds = Collections.singletonList("id/my_view");
        int matchRule = 3;
        ViewRule.ResourceIdRule parentRule = new ViewRule.ResourceIdRule("res_id");
        List<String> classNames = Collections.singletonList("android.widget.TextView");
        ViewRule.ResourceIdRule ancestorResRule = new ViewRule.ResourceIdRule("res_id");
        ViewRule.ClassNameRule ancestorClassRule =
                new ViewRule.ClassNameRule("android.widget.TextView");

        ViewRule.RectangleRule rule =
                new ViewRule.RectangleRule(
                        parentRule,
                        ancestorClassRule,
                        matchRule,
                        resourceIds,
                        classNames,
                        rect,
                        null,
                        ancestorResRule,
                        ancestorClassRule);

        assertThat(rule.getBoundingRect()).isEqualTo(rect);
    }

    @Test
    public void testEquals() {
        ViewRule.RectangleRule base =
                new ViewRule.RectangleRule(mDummyResourceIdRule, mDummyClassNameRule);
        ViewRule.RectangleRule same =
                new ViewRule.RectangleRule(mDummyResourceIdRule, mDummyClassNameRule);
        assertThat(base.equals(same)).isTrue();
    }

    @Test
    public void testParceling() {
        ViewRule.RectangleRule original =
                new ViewRule.RectangleRule(mDummyResourceIdRule, mDummyClassNameRule);
        android.os.Parcel parcel = android.os.Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        ViewRule.RectangleRule cloned = ViewRule.RectangleRule.CREATOR.createFromParcel(parcel);
        assertThat(cloned).isEqualTo(original);
        parcel.recycle();
    }

    @Test
    public void testHashCode() {
        ViewRule.RectangleRule original =
                new ViewRule.RectangleRule(mDummyResourceIdRule, mDummyClassNameRule);
        ViewRule.RectangleRule same =
                new ViewRule.RectangleRule(mDummyResourceIdRule, mDummyClassNameRule);
        assertThat(original.hashCode()).isEqualTo(same.hashCode());
    }

    @Test
    public void testToString() {
        ViewRule.RectangleRule original =
                new ViewRule.RectangleRule(mDummyResourceIdRule, mDummyClassNameRule);
        assertThat(original.toString()).contains("RectangleRule");
    }
}
