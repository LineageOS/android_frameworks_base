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

import java.util.List;
import java.util.UUID;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(Parameterized.class)
public class ScreenWhisperAutofillInsightTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_INSIGHT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public ScreenWhisperAutofillInsightTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testDisplayInsight() {
        final UUID publisherId = UUID.randomUUID();

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("Thing").build();

        final DisplayInsight display =
                new DisplayInsight.Builder(displayDetails).build();

        final ScreenWhisperAutofillInsight insight =
                (ScreenWhisperAutofillInsight) new ScreenWhisperAutofillInsight.Builder(display)
                        .build()
                        .attachPublisherInfo(publisherId);

        ScreenWhisperAutofillInsight outputInsight = assertParcelUnparcel(insight);
        assertThat(outputInsight.getChildInsight()).isEqualTo(display);
    }

    @Test
    public void testActionableInsight() {
        final UUID publisherId = UUID.randomUUID();

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("Thing").build();

        final InsightActionDetails actionDetails =
                new InsightActionDetails.Builder().setPendingIntent(PendingIntent.getBroadcast(
                                InstrumentationRegistry.getTargetContext(), 0,
                                new Intent(), PendingIntent.FLAG_IMMUTABLE))
                        .build();

        final ActionableInsight action =
                new ActionableInsight.Builder(actionDetails, displayDetails).build();

        final ScreenWhisperAutofillInsight insight =
                (ScreenWhisperAutofillInsight) new ScreenWhisperAutofillInsight.Builder(action)
                        .build()
                        .attachPublisherInfo(publisherId);

        ScreenWhisperAutofillInsight outputInsight = assertParcelUnparcel(insight);
        assertThat(outputInsight.getChildInsight()).isEqualTo(action);
    }

    @Test
    public void testPromptInsight() {
        final UUID publisherId = UUID.randomUUID();

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("Thing").build();

        final PromptInsight prompt =
                new PromptInsight.Builder(displayDetails).build();

        final ScreenWhisperAutofillInsight insight =
                (ScreenWhisperAutofillInsight) new ScreenWhisperAutofillInsight.Builder(prompt)
                        .build()
                        .attachPublisherInfo(publisherId);

        ScreenWhisperAutofillInsight outputInsight = assertParcelUnparcel(insight);
        assertThat(outputInsight.getChildInsight()).isEqualTo(prompt);
    }
}
