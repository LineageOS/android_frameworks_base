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

package android.app.personalcontext.insight;

import static com.google.common.truth.Truth.assertThat;

import android.app.PendingIntent;
import android.content.Intent;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

import androidx.test.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.List;

/** Tests for {@link MapInsight}. */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(Parameterized.class)
public class MapInsightTest {
    private PendingIntent mPendingIntent;

    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_INSIGHT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public MapInsightTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Before
    public void setUp() {
        mPendingIntent = PendingIntent.getBroadcast(
                InstrumentationRegistry.getTargetContext(), 0, new Intent(),
                PendingIntent.FLAG_IMMUTABLE);
    }

    @Test
    public void testParcelUnparcel_sameInsightType() {
        final InsightActionDetails actionDetails1 =
                new InsightActionDetails.Builder()
                        .setPendingIntent(mPendingIntent)
                        .build();
        final InsightDisplayDetails displayDetails1 =
                new InsightDisplayDetails.Builder("title1")
                        .setContentDescription("content description 1")
                        .build();
        final ActionableInsight actionableInsight1 =
                new ActionableInsight.Builder(actionDetails1, displayDetails1).build();

        final InsightActionDetails actionDetails2 =
                new InsightActionDetails.Builder()
                        .setPendingIntent(mPendingIntent)
                        .build();
        final InsightDisplayDetails displayDetails2 =
                new InsightDisplayDetails.Builder("title2")
                        .setContentDescription("content description 2")
                        .build();
        final ActionableInsight actionableInsight2 =
                new ActionableInsight.Builder(actionDetails2, displayDetails2).build();

        final MapInsight originalInsight =
                new MapInsight.Builder()
                        .addInsight("a", actionableInsight1)
                        .addInsight("b", actionableInsight2)
                        .build();

        final MapInsight outputInsight =
                ContextInsightTestUtils.assertParcelUnparcel(originalInsight);

        assertThat(outputInsight.getInsights().size()).isEqualTo(2);
        assertThat(outputInsight.getInsights().get("a")).isEqualTo(actionableInsight1);
        assertThat(outputInsight.getInsights().get("b")).isEqualTo(actionableInsight2);
    }

    @Test
    public void testParcelUnparcel_differentInsightTypes() {
        final InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setPendingIntent(mPendingIntent)
                        .build();
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .build();

        final ActionableInsight actionableInsight =
                new ActionableInsight.Builder(actionDetails, displayDetails).build();
        final DisplayInsight displayInsight = new DisplayInsight.Builder(displayDetails).build();

        final MapInsight originalInsight =
                new MapInsight.Builder()
                        .addInsight("a", actionableInsight)
                        .addInsight("b", displayInsight)
                        .build();

        final MapInsight outputInsight =
                ContextInsightTestUtils.assertParcelUnparcel(originalInsight);

        assertThat(outputInsight.getInsights().size()).isEqualTo(2);
        assertThat(outputInsight.getInsights().get("a")).isEqualTo(actionableInsight);
        assertThat(outputInsight.getInsights().get("b")).isEqualTo(displayInsight);
    }
}
