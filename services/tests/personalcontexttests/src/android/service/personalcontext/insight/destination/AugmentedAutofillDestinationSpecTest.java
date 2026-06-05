/*
 * Copyright 2026 The Android Open Source Project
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

package android.service.personalcontext.insight.destination;

import static android.service.personalcontext.insight.destination.AugmentedAutofillDestinationSpec.KEY_DISPLAY_DETAILS;

import static com.google.common.truth.Truth.assertThat;

import android.os.Bundle;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.InsightDisplayDetails;
import android.service.personalcontext.insight.ListInsight;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class AugmentedAutofillDestinationSpecTest {

    private AugmentedAutofillDestinationSpec mAugmentedAutofillDestinationSpec;

    @Before
    public void setUp() {
        mAugmentedAutofillDestinationSpec = AugmentedAutofillDestinationSpec.INSTANCE;
    }

    @Test
    public void validate_validInsight_returnsTrue() {
        Bundle data1 = new Bundle();
        InsightDisplayDetails displayDetails1 = new InsightDisplayDetails.Builder("title1").build();
        data1.putParcelable(KEY_DISPLAY_DETAILS, displayDetails1);
        BundleInsight child1 = new BundleInsight.Builder().setDataBundle(data1).build();

        Bundle data2 = new Bundle();
        InsightDisplayDetails displayDetails2 = new InsightDisplayDetails.Builder("title2").build();
        data2.putParcelable(KEY_DISPLAY_DETAILS, displayDetails2);
        BundleInsight child2 = new BundleInsight.Builder().setDataBundle(data2).build();

        ListInsight topLevel =
                new ListInsight.Builder().addInsight(child1).addInsight(child2).build();

        assertThat(mAugmentedAutofillDestinationSpec.validate(topLevel)).isTrue();
    }

    @Test
    public void validate_notListInsight_returnsFalse() {
        Bundle data = new Bundle();
        InsightDisplayDetails displayDetails = new InsightDisplayDetails.Builder("title").build();
        data.putParcelable(KEY_DISPLAY_DETAILS, displayDetails);
        BundleInsight insight = new BundleInsight.Builder().setDataBundle(data).build();

        assertThat(mAugmentedAutofillDestinationSpec.validate(insight)).isFalse();
    }

    @Test
    public void validate_invalidChildInsight_returnsFalse() {
        Bundle data1 = new Bundle();
        InsightDisplayDetails displayDetails1 = new InsightDisplayDetails.Builder("title1").build();
        data1.putParcelable(KEY_DISPLAY_DETAILS, displayDetails1);
        BundleInsight child1 = new BundleInsight.Builder().setDataBundle(data1).build();

        // Child 2 is a ListInsight, which is not allowed.
        ListInsight child2 = new ListInsight.Builder().build();

        ListInsight topLevel =
                new ListInsight.Builder().addInsight(child1).addInsight(child2).build();

        assertThat(mAugmentedAutofillDestinationSpec.validate(topLevel)).isFalse();
    }

    @Test
    public void validate_missingDisplayDetails_returnsFalse() {
        // Missing KEY_DISPLAY_DETAILS.
        Bundle data1 = new Bundle();
        BundleInsight child1 = new BundleInsight.Builder().setDataBundle(data1).build();

        ListInsight topLevel = new ListInsight.Builder().addInsight(child1).build();

        assertThat(mAugmentedAutofillDestinationSpec.validate(topLevel)).isFalse();
    }

    @Test
    public void validate_missingTitle_returnsFalse() {
        // InsightDisplayDetails with no title (only icon).
        Bundle data1 = new Bundle();
        android.graphics.drawable.Icon icon =
                android.graphics.drawable.Icon.createWithResource(
                        "android", android.R.drawable.ic_menu_add);
        InsightDisplayDetails displayDetails = new InsightDisplayDetails.Builder(icon).build();
        data1.putParcelable(KEY_DISPLAY_DETAILS, displayDetails);
        BundleInsight child1 = new BundleInsight.Builder().setDataBundle(data1).build();

        ListInsight topLevel = new ListInsight.Builder().addInsight(child1).build();

        assertThat(mAugmentedAutofillDestinationSpec.validate(topLevel)).isFalse();
    }

    @Test
    public void validate_emptyTitle_returnsFalse() {
        // Empty title in InsightDisplayDetails.
        Bundle data1 = new Bundle();
        InsightDisplayDetails displayDetails1 = new InsightDisplayDetails.Builder("").build();
        data1.putParcelable(KEY_DISPLAY_DETAILS, displayDetails1);
        BundleInsight child1 = new BundleInsight.Builder().setDataBundle(data1).build();

        ListInsight topLevel = new ListInsight.Builder().addInsight(child1).build();

        assertThat(mAugmentedAutofillDestinationSpec.validate(topLevel)).isFalse();
    }
}
