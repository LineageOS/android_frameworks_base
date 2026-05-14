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

package android.service.personalcontext.insight;

import static com.google.common.truth.Truth.assertThat;

import android.app.PendingIntent;
import android.content.Intent;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;


/** Tests for {@link ListInsight}. */
@RunWith(AndroidJUnit4.class)
public class ListInsightTest {
    private PendingIntent mPendingIntent;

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

        final ListInsight originalInsight =
                new ListInsight.Builder()
                        .addInsight(actionableInsight1)
                        .addInsight(actionableInsight2)
                        .build();

        final ListInsight outputInsight =
                ContextInsightTestUtils.assertParcelUnparcel(originalInsight);

        assertThat(outputInsight.getInsights())
                .containsExactly(actionableInsight1, actionableInsight2)
                .inOrder();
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

        final ListInsight originalInsight =
                new ListInsight.Builder()
                        .addInsight(actionableInsight)
                        .addInsight(displayInsight)
                        .build();

        final ListInsight outputInsight =
                ContextInsightTestUtils.assertParcelUnparcel(originalInsight);

        assertThat(outputInsight.getInsights())
                .containsExactly(actionableInsight, displayInsight)
                .inOrder();
    }
}
