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

package android.app.personalcontext.insight;

import static android.app.personalcontext.insight.ContextInsightTestUtils.assertParcelUnparcel;

import static com.google.common.truth.Truth.assertThat;

import android.app.PendingIntent;
import android.content.Intent;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(Parameterized.class)
public class NotificationInsightTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_INSIGHT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public NotificationInsightTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testNotificationInsightParcelUnparcel() {
        final UUID publisherId = UUID.randomUUID();

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("Thing").build();

        final InsightActionDetails actionDetails =
                new InsightActionDetails.Builder().setPendingIntent(PendingIntent.getBroadcast(
                                InstrumentationRegistry.getTargetContext(), 0,
                                new Intent(), PendingIntent.FLAG_IMMUTABLE))
                        .build();

        final DisplayInsight display = new DisplayInsight.Builder(displayDetails).build();
        final ActionableInsight action =
                new ActionableInsight.Builder(actionDetails, displayDetails).build();

        final NotificationInsight insight =
                (NotificationInsight) new NotificationInsight.Builder()
                        .addChildInsight(display)
                        .addChildInsight(action)
                    .build()
                    .attachPublisherInfo(publisherId);

        NotificationInsight outputInsight = assertParcelUnparcel(insight);

        assertThat(insight.getInsightId()).isEqualTo(outputInsight.getInsightId());
        assertThat(insight.getCreationTime()).isGreaterThan(Instant.ofEpochMilli(0));
        assertThat(insight.getCreationTime().toEpochMilli())
                .isEqualTo(outputInsight.getCreationTime().toEpochMilli());
        assertThat(outputInsight.getPublishedTime().toEpochMilli()).isGreaterThan(0);
        assertThat(outputInsight.getPublisherComponentId()).isEqualTo(publisherId);
        assertThat(outputInsight.getChildInsights()).containsExactly(display, action);
    }
}
