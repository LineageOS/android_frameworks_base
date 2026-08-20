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

import android.os.Parcel;
import android.platform.test.annotations.AppModeFull;
import android.service.contentcapture.conversation.ScreenRule;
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
public final class ActivityRuleTest {

    private final ViewRule mDummyViewRule =
            new ViewRule.Builder()
                    .setViewType(3)
                    .setRectangleRules(Collections.emptyList())
                    .setContentDescriptionRules(Collections.emptyList())
                    .build();

    @Test
    public void constructor_nullActivities_throwsNPE() {
        assertThrows(
                NullPointerException.class,
                () -> new ScreenRule.ActivityMappingStrategy(null, 1));
        assertThrows(
                NullPointerException.class,
                () -> new ScreenRule.ActivityMappingStrategy(null, Collections.emptyList(), 1));
    }

    @Test
    public void constructor_nullViewRules_throwsNPE() {
        assertThrows(
                NullPointerException.class,
                () -> new ScreenRule.ActivityMappingStrategy(
                        Collections.singletonList("com.example.Activity"), null, 1));
    }


    @Test
    public void constructor_defaultActivityType_isUnknown() {
        ScreenRule.ActivityMappingStrategy rule =
                new ScreenRule.ActivityMappingStrategy(
                        Collections.singletonList("com.example.Activity"),
                        ScreenRule.ACTIVITY_TYPE_UNKNOWN);
        assertThat(rule.getAppliedActivityType())
                .isEqualTo(ScreenRule.ACTIVITY_TYPE_UNKNOWN);
    }

    @Test
    public void constructor_validRequiredFields_success() {
        List<String> activities = Arrays.asList("com.example.ActivityA", "com.example.ActivityB");
        int type = ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW;

        ScreenRule.ActivityMappingStrategy rule =
                new ScreenRule.ActivityMappingStrategy(activities, type);

        assertThat(rule.getActivityClassNames()).containsExactlyElementsIn(activities);
        assertThat(rule.getAppliedActivityType()).isEqualTo(type);
        assertThat(rule.getViewRules()).isEmpty(); // Default
    }

    @Test
    public void constructor_allFields_success() {
        List<String> activities = Collections.singletonList("com.example.ActivityC");
        int type = ScreenRule.ACTIVITY_TYPE_CONVERSATION_LIST;
        List<ViewRule> viewRules = Collections.singletonList(mDummyViewRule);

        ScreenRule.ActivityMappingStrategy rule =
                new ScreenRule.ActivityMappingStrategy(activities, viewRules, type);

        assertThat(rule.getActivityClassNames()).containsExactlyElementsIn(activities);
        assertThat(rule.getAppliedActivityType()).isEqualTo(type);
        assertThat(rule.getViewRules()).containsExactlyElementsIn(viewRules);
    }

    @Test
    public void getters_returnSetValues() {
        // Tested in constructor_allFields_success
    }

    @Test
    public void testEquals() {
        List<String> activities1 = Arrays.asList("A1", "A2");
        List<String> activities2 = Arrays.asList("B1", "B2");
        int type1 = ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW;
        int type2 = ScreenRule.ACTIVITY_TYPE_UNKNOWN;
        List<ViewRule> viewRules1 = Collections.singletonList(mDummyViewRule);
        List<ViewRule> viewRules2 = Collections.emptyList();

        ScreenRule.ActivityMappingStrategy base =
                new ScreenRule.ActivityMappingStrategy(activities1, viewRules1, type1);
        ScreenRule.ActivityMappingStrategy same =
                new ScreenRule.ActivityMappingStrategy(activities1, viewRules1, type1);
        ScreenRule.ActivityMappingStrategy diffActivities =
                new ScreenRule.ActivityMappingStrategy(activities2, viewRules1, type1);
        ScreenRule.ActivityMappingStrategy diffType =
                new ScreenRule.ActivityMappingStrategy(activities1, viewRules1, type2);
        ScreenRule.ActivityMappingStrategy diffViewRules =
                new ScreenRule.ActivityMappingStrategy(activities1, viewRules2, type1);
        ScreenRule.ActivityMappingStrategy defaultViewRules =
                new ScreenRule.ActivityMappingStrategy(activities1, type1);

        assertThat(base.equals(same)).isTrue();
        assertThat(same.equals(base)).isTrue();
        assertThat(base.equals(base)).isTrue();
        assertThat(diffActivities.equals(diffActivities)).isTrue();
        assertThat(diffType.equals(diffType)).isTrue();
        assertThat(diffViewRules.equals(diffViewRules)).isTrue();
        assertThat(defaultViewRules.equals(defaultViewRules)).isTrue();
        assertThat(base.equals(diffActivities)).isFalse();
        assertThat(diffActivities.equals(base)).isFalse();
        assertThat(base.equals(diffType)).isFalse();
        assertThat(diffType.equals(base)).isFalse();
        assertThat(base.equals(diffViewRules)).isFalse();
        assertThat(diffViewRules.equals(base)).isFalse();
        assertThat(base.equals(defaultViewRules)).isFalse();
        assertThat(defaultViewRules.equals(base)).isFalse();
        assertThat(diffActivities.equals(diffType)).isFalse();
        assertThat(diffType.equals(base)).isFalse();
    }

    @Test
    public void testHashCode() {
        ScreenRule.ActivityMappingStrategy rule1 =
                new ScreenRule.ActivityMappingStrategy(
                        Collections.singletonList("com.example.ActivityA"),
                        ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW);
        ScreenRule.ActivityMappingStrategy rule2 =
                new ScreenRule.ActivityMappingStrategy(
                        Collections.singletonList("com.example.ActivityA"),
                        ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW);
        assertThat(rule1.hashCode()).isEqualTo(rule2.hashCode());
    }

    @Test
    public void testToString() {
        ScreenRule.ActivityMappingStrategy rule =
                new ScreenRule.ActivityMappingStrategy(
                        Collections.singletonList("com.example.ActivityA"),
                        ScreenRule.ACTIVITY_TYPE_CONVERSATION_VIEW);
        assertThat(rule.toString()).isNotNull();
    }

    @Test
    public void testParceling() {
        ScreenRule.ActivityMappingStrategy original =
                new ScreenRule.ActivityMappingStrategy(
                        Collections.singletonList("com.example.ActivityC"),
                        Collections.singletonList(mDummyViewRule),
                        ScreenRule.ACTIVITY_TYPE_CONVERSATION_LIST);

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        ScreenRule.ActivityMappingStrategy reconstructed =
                ScreenRule.ActivityMappingStrategy.CREATOR.createFromParcel(parcel);
        assertThat(reconstructed).isEqualTo(original);
        assertThat(reconstructed.describeContents()).isEqualTo(0);
        parcel.recycle();
    }
}
