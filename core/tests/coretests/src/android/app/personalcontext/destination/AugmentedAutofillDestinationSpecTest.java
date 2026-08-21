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

package android.app.personalcontext.destination;

import static com.google.common.truth.Truth.assertThat;

import android.app.personalcontext.insight.AugmentedAutofillInsight;
import android.app.personalcontext.insight.AugmentedAutofillOptionInsight;
import android.app.personalcontext.insight.DisplayInsight;
import android.app.personalcontext.insight.InsightDisplayDetails;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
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
        InsightDisplayDetails displayDetails1 = new InsightDisplayDetails.Builder("title1").build();
        AugmentedAutofillOptionInsight child1 =
                new AugmentedAutofillOptionInsight.Builder(displayDetails1).build();

        InsightDisplayDetails displayDetails2 = new InsightDisplayDetails.Builder("title2").build();
        AugmentedAutofillOptionInsight child2 =
                new AugmentedAutofillOptionInsight.Builder(displayDetails2).build();

        AugmentedAutofillInsight topLevel = new AugmentedAutofillInsight(List.of(child1, child2));

        assertThat(mAugmentedAutofillDestinationSpec.validate(topLevel)).isTrue();
    }

    @Test
    public void validate_notAugmentedAutofillInsight_returnsFalse() {
        InsightDisplayDetails displayDetails = new InsightDisplayDetails.Builder("title").build();
        DisplayInsight insight = new DisplayInsight.Builder(displayDetails).build();

        assertThat(mAugmentedAutofillDestinationSpec.validate(insight)).isFalse();
    }
}
