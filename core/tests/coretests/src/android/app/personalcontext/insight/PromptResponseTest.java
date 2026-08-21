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

import static com.google.common.truth.Truth.assertThat;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.ResultReceiver;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

import androidx.test.InstrumentationRegistry;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(Parameterized.class)
public class PromptResponseTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_INSIGHT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public PromptResponseTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testGettersAndEquals() {
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .build();

        final PendingIntent pendingIntent = PendingIntent.getBroadcast(
                InstrumentationRegistry.getTargetContext(), 0,
                new Intent(), PendingIntent.FLAG_IMMUTABLE);

        final PromptInsight promptInsight = new PromptInsight.Builder(displayDetails)
                .setCount(7)
                .setPromptIntent(pendingIntent)
                .build();

        final ResultReceiver resultReceiver = new ResultReceiver(null);

        final PromptRequest promptRequest = new PromptRequest(promptInsight, resultReceiver);

        final DisplayInsight resultInsight = new DisplayInsight.Builder(displayDetails).build();

        final PromptResponse response = new PromptResponse(promptRequest, resultInsight);

        assertThat(response.getPromptRequest()).isEqualTo(promptRequest);
        assertThat(response.getContextInsight()).isEqualTo(resultInsight);

        final PromptResponse identicalResponse = new PromptResponse(promptRequest, resultInsight);
        assertThat(response).isEqualTo(identicalResponse);
        assertThat(response.hashCode()).isEqualTo(identicalResponse.hashCode());
        assertThat(response.toString()).isEqualTo(identicalResponse.toString());
    }

    @Test
    public void testGettersAndEqualsWithNullInsight() {
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .build();

        final PendingIntent pendingIntent = PendingIntent.getBroadcast(
                InstrumentationRegistry.getTargetContext(), 0,
                new Intent(), PendingIntent.FLAG_IMMUTABLE);

        final PromptInsight promptInsight = new PromptInsight.Builder(displayDetails)
                .setCount(7)
                .setPromptIntent(pendingIntent)
                .build();

        final ResultReceiver resultReceiver = new ResultReceiver(null);

        final PromptRequest promptRequest = new PromptRequest(promptInsight, resultReceiver);

        final PromptResponse response = new PromptResponse(promptRequest, null);

        assertThat(response.getPromptRequest()).isEqualTo(promptRequest);
        assertThat(response.getContextInsight()).isNull();

        final PromptResponse identicalResponse = new PromptResponse(promptRequest, null);
        assertThat(response).isEqualTo(identicalResponse);
        assertThat(response.hashCode()).isEqualTo(identicalResponse.hashCode());
        assertThat(response.toString()).isEqualTo(identicalResponse.toString());
    }
}
