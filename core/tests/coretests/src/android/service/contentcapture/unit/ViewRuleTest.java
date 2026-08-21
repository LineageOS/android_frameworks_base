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

import static org.junit.Assert.assertThrows;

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
public final class ViewRuleTest {

    private final ViewRule.RectangleRule mDummyRectangleRule =
            new ViewRule.RectangleRule(
                    new ViewRule.ResourceIdRule("res_id"),
                    new ViewRule.ClassNameRule("class_name"));
    private final ViewRule.ContentDescriptionRule mDummyContentDescRule =
            new ViewRule.ContentDescriptionRule(List.of("prefix"));

    @Test
    public void builder_setRules_null_throwsNPE() {
        assertThrows(
                NullPointerException.class,
                () -> new ViewRule.Builder().setRectangleRules(null));
    }

    @Test
    public void builder_setContentDescriptionRules_null_throwsNPE() {
        assertThrows(
                NullPointerException.class,
                () -> new ViewRule.Builder().setContentDescriptionRules(null));
    }

    @Test
    public void build_defaultValues() {
        ViewRule rule = new ViewRule.Builder().build();
        assertThat(rule.getViewType()).isEqualTo(0);
        assertThat(rule.getRectangleRules()).isEmpty();
        assertThat(rule.getOverrideRule()).isNull();
        assertThat(rule.getContentDescriptionRules()).isEmpty();
    }

    @Test
    public void build_minimalValid() {
        int type = 3;
        ViewRule rule = new ViewRule.Builder().setViewType(type).build();

        assertThat(rule.getViewType()).isEqualTo(type);
        assertThat(rule.getRectangleRules()).isEmpty();
        assertThat(rule.getOverrideRule()).isNull();
        assertThat(rule.getContentDescriptionRules()).isEmpty();
    }

    @Test
    public void build_allFields() {
        int type = 4;
        List<ViewRule.RectangleRule> rectRules = Collections.singletonList(mDummyRectangleRule);
        ViewRule.ParentNodeRectangleOverrideRule overrideRule =
                new ViewRule.ParentNodeRectangleOverrideRule(1);
        List<ViewRule.ContentDescriptionRule> contentDescRules =
                Collections.singletonList(mDummyContentDescRule);

        ViewRule rule =
                new ViewRule.Builder()
                        .setViewType(type)
                        .setRectangleRules(rectRules)
                        .setOverrideRule(overrideRule)
                        .setContentDescriptionRules(contentDescRules)
                        .build();

        assertThat(rule.getViewType()).isEqualTo(type);
        assertThat(rule.getRectangleRules()).containsExactlyElementsIn(rectRules);
        assertThat(rule.getOverrideRule()).isSameInstanceAs(overrideRule);
        assertThat(rule.getContentDescriptionRules()).containsExactlyElementsIn(contentDescRules);
    }

    @Test
    public void testEquals() {
        int type1 = 1;
        int type2 = 2;

        ViewRule base = new ViewRule.Builder().setViewType(type1).build();
        ViewRule same = new ViewRule.Builder().setViewType(type1).build();
        ViewRule diffType = new ViewRule.Builder().setViewType(type2).build();
        ViewRule withRule =
                new ViewRule.Builder()
                        .setViewType(type1)
                        .setRectangleRules(Collections.singletonList(mDummyRectangleRule))
                        .build();

        assertThat(base.equals(same)).isTrue();
        assertThat(same.equals(base)).isTrue();
        assertThat(base.equals(base)).isTrue();
        assertThat(diffType.equals(diffType)).isTrue();
        assertThat(withRule.equals(withRule)).isTrue();
        assertThat(base.equals(diffType)).isFalse();
        assertThat(diffType.equals(base)).isFalse();
        assertThat(base.equals(withRule)).isFalse();
        assertThat(withRule.equals(base)).isFalse();
        assertThat(diffType.equals(withRule)).isFalse();
        assertThat(withRule.equals(diffType)).isFalse();
        assertThat(base.equals(null)).isFalse();
    }

    @Test
    public void testParceling() {
        int type1 = 1;
        int type2 = 2;
        ViewRule original = new ViewRule.Builder().setViewType(type1).build();
        android.os.Parcel parcel = android.os.Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        ViewRule cloned = ViewRule.CREATOR.createFromParcel(parcel);
        assertThat(cloned).isEqualTo(original);
        parcel.recycle();
    }

    @Test
    public void testHashCode() {
        int type1 = 1;
        int type2 = 2;
        ViewRule original = new ViewRule.Builder().setViewType(type1).build();
        ViewRule same = new ViewRule.Builder().setViewType(type1).build();
        assertThat(original.hashCode()).isEqualTo(same.hashCode());
    }

    @Test
    public void testToString() {
        int type1 = 1;
        int type2 = 2;
        ViewRule original = new ViewRule.Builder().setViewType(type1).build();
        assertThat(original.toString()).contains("ViewRule");
    }

    @Test
    public void testInnerRules_parcelingAndEquals() {
        // ResourceIdRule
        ViewRule.ResourceIdRule resRule = new ViewRule.ResourceIdRule.Builder()
                .setId("my_id")
                .setParentResourceIds(List.of("parent_id"))
                .setSkipPrefixes(List.of("skip_"))
                .setLookupDepth(2)
                .build();
        assertThat(resRule.getId()).isEqualTo("my_id");
        assertThat(resRule.getParentResourceIds()).containsExactly("parent_id");
        assertThat(resRule.getSkipPrefixes()).containsExactly("skip_");
        assertThat(resRule.getLookupDepth()).isEqualTo(2);
        assertThat(resRule.describeContents()).isEqualTo(0);

        android.os.Parcel p1 = android.os.Parcel.obtain();
        resRule.writeToParcel(p1, 0);
        p1.setDataPosition(0);
        ViewRule.ResourceIdRule unparceledRes =
                ViewRule.ResourceIdRule.CREATOR.createFromParcel(p1);
        p1.recycle();
        assertThat(unparceledRes).isEqualTo(resRule);
        assertThat(unparceledRes.hashCode()).isEqualTo(resRule.hashCode());
        assertThat(ViewRule.ResourceIdRule.CREATOR.newArray(2).length).isEqualTo(2);

        // ClassNameRule
        ViewRule.ClassNameRule classRule =
                new ViewRule.ClassNameRule(
                        "android.widget.TextView", List.of("android.view.ViewGroup"), 1);
        assertThat(classRule.getClassName()).isEqualTo("android.widget.TextView");
        assertThat(classRule.getParentClassNames()).containsExactly("android.view.ViewGroup");
        assertThat(classRule.getLookupDepth()).isEqualTo(1);
        assertThat(classRule.describeContents()).isEqualTo(0);

        android.os.Parcel p2 = android.os.Parcel.obtain();
        classRule.writeToParcel(p2, 0);
        p2.setDataPosition(0);
        ViewRule.ClassNameRule unparceledClass =
                ViewRule.ClassNameRule.CREATOR.createFromParcel(p2);
        p2.recycle();
        assertThat(unparceledClass).isEqualTo(classRule);
        assertThat(unparceledClass.hashCode()).isEqualTo(classRule.hashCode());
        assertThat(ViewRule.ClassNameRule.CREATOR.newArray(2).length).isEqualTo(2);

        // ContentDescriptionRule
        ViewRule.ContentDescriptionRule cdRule =
                new ViewRule.ContentDescriptionRule(List.of("prefix"), "en", ":");
        assertThat(cdRule.getPrefixes()).containsExactly("prefix");
        assertThat(cdRule.getLanguage()).isEqualTo("en");
        assertThat(cdRule.getExtractionDelimiter()).isEqualTo(":");
        assertThat(cdRule.describeContents()).isEqualTo(0);

        android.os.Parcel p3 = android.os.Parcel.obtain();
        cdRule.writeToParcel(p3, 0);
        p3.setDataPosition(0);
        ViewRule.ContentDescriptionRule unparceledCd =
                ViewRule.ContentDescriptionRule.CREATOR.createFromParcel(p3);
        p3.recycle();
        assertThat(unparceledCd).isEqualTo(cdRule);
        assertThat(unparceledCd.hashCode()).isEqualTo(cdRule.hashCode());
        assertThat(ViewRule.ContentDescriptionRule.CREATOR.newArray(2).length).isEqualTo(2);

        // RectangleRule
        ViewRule.RectangleRule rectRule = new ViewRule.RectangleRule.Builder()
                .setResourceIdRule(resRule)
                .setClassNameRule(classRule)
                .setResourceIdMatchRule(ViewRule.RectangleRule.RESOURCE_ID_MATCH_RULE_CONTAINS)
                .setResourceIds(List.of("id1"))
                .setClassNames(List.of("class1"))
                .setBoundingRect(new android.graphics.RectF(0, 0, 1, 1))
                .setParentRule(resRule)
                .setAncestorResourceIdRule(resRule)
                .setAncestorClassNameRule(classRule)
                .build();
        assertThat(rectRule.getResourceIdRule()).isEqualTo(resRule);
        assertThat(rectRule.getClassNameRule()).isEqualTo(classRule);
        assertThat(rectRule.getResourceIdMatchRule())
                .isEqualTo(ViewRule.RectangleRule.RESOURCE_ID_MATCH_RULE_CONTAINS);
        assertThat(rectRule.getResourceIds()).containsExactly("id1");
        assertThat(rectRule.getClassNames()).containsExactly("class1");
        assertThat(rectRule.getBoundingRect()).isNotNull();
        assertThat(rectRule.getParentRule()).isEqualTo(resRule);
        assertThat(rectRule.getAncestorResourceIdRule()).isEqualTo(resRule);
        assertThat(rectRule.getAncestorClassNameRule()).isEqualTo(classRule);
        assertThat(rectRule.describeContents()).isEqualTo(0);

        android.os.Parcel p4 = android.os.Parcel.obtain();
        rectRule.writeToParcel(p4, 0);
        p4.setDataPosition(0);
        ViewRule.RectangleRule unparceledRect = ViewRule.RectangleRule.CREATOR.createFromParcel(p4);
        p4.recycle();
        assertThat(unparceledRect).isEqualTo(rectRule);
        assertThat(unparceledRect.hashCode()).isEqualTo(rectRule.hashCode());
        assertThat(ViewRule.RectangleRule.CREATOR.newArray(2).length).isEqualTo(2);
    }
}
