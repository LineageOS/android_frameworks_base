/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.app.personalcontext.insight;

import static com.google.common.truth.Truth.assertThat;

import android.app.PendingIntent;
import android.app.personalcontext.hint.ContextHintTestUtils;
import android.app.personalcontext.hint.InsightReferenceHint;
import android.content.Intent;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

import androidx.test.InstrumentationRegistry;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.List;

/** Tests for {@link ActionableInsight}. */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(Parameterized.class)
public class ActionableInsightTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_INSIGHT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public ActionableInsightTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testPendingIntentAction_ParcelUnparcel() {
        final InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setPendingIntent(
                                PendingIntent.getBroadcast(
                                        InstrumentationRegistry.getTargetContext(),
                                        0,
                                        new Intent(),
                                        PendingIntent.FLAG_IMMUTABLE))
                        .build();
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .setSubtitle("subtitle")
                        .build();

        final ActionableInsight originalInsight =
                new ActionableInsight(actionDetails, displayDetails, null);

        final ContextInsight outputInsight =
                ContextInsightTestUtils.assertParcelUnparcel(originalInsight);

        final ActionableInsight outputActionableInsight = (ActionableInsight) outputInsight;

        assertThat(outputActionableInsight.getDisplayDetails())
                .isEqualTo(originalInsight.getDisplayDetails());
        assertThat(outputActionableInsight.getActionDetails())
                .isEqualTo(originalInsight.getActionDetails());
    }

    @Test
    public void testReturnHintReportHasCorrectInsightId() {
        final InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setPendingIntent(
                                PendingIntent.getBroadcast(
                                        InstrumentationRegistry.getTargetContext(),
                                        0,
                                        new Intent(),
                                        PendingIntent.FLAG_IMMUTABLE))
                        .build();
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .setSubtitle("subtitle")
                        .build();
        final ActionableInsight insight =
                new ActionableInsight(actionDetails, displayDetails, null);

        InsightReferenceHint hint =
                ContextHintTestUtils.assertParcelUnparcel(
                        insight.createReturnHintReport().getInsightReferenceHint());

        assertThat(hint.getInsightId()).isEqualTo(insight.getInsightId());
    }
}
