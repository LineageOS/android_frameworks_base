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

package android.service.personalcontext.insight;

import static com.google.common.truth.Truth.assertThat;

import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.List;

@RunWith(Parameterized.class)
public class PromptInsightTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_INSIGHT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public PromptInsightTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testParcelUnparcel() {
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .build();

        final PromptInsight originalInsight = new PromptInsight.Builder(displayDetails)
                .setCount(7)
                .build();

        PromptInsight outputInsight =
                ContextInsightTestUtils.assertParcelUnparcel(originalInsight);

        assertThat(outputInsight.getDetails()).isEqualTo(originalInsight.getDetails());
        assertThat(outputInsight.getCount()).isEqualTo(7);
        assertThat(outputInsight.hasCount()).isTrue();
        assertThat(outputInsight).isEqualTo(originalInsight);
        assertThat(outputInsight.hashCode()).isEqualTo(originalInsight.hashCode());
    }

    @Test
    public void testParcelUnparcelNoCount() {
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .build();

        final PromptInsight originalInsight = new PromptInsight.Builder(displayDetails).build();

        PromptInsight outputInsight =
                ContextInsightTestUtils.assertParcelUnparcel(originalInsight);

        assertThat(outputInsight.getDetails()).isEqualTo(originalInsight.getDetails());
        assertThat(outputInsight.hasCount()).isFalse();
        assertThat(outputInsight).isEqualTo(originalInsight);
        assertThat(outputInsight.hashCode()).isEqualTo(originalInsight.hashCode());
    }
}
