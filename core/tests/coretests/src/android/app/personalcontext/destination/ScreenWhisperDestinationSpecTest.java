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

import android.app.PendingIntent;
import android.app.personalcontext.insight.ActionableInsight;
import android.app.personalcontext.insight.DisplayInsight;
import android.app.personalcontext.insight.InsightActionDetails;
import android.app.personalcontext.insight.InsightDisplayDetails;
import android.app.personalcontext.insight.PromptInsight;
import android.app.personalcontext.insight.ScreenWhisperInsight;
import android.content.Context;
import android.content.Intent;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ScreenWhisperDestinationSpecTest {

    private ScreenWhisperDestinationSpec mSpec;
    private Context mContext;

    @Before
    public void setUp() {
        mSpec = ScreenWhisperDestinationSpec.INSTANCE;
        mContext = ApplicationProvider.getApplicationContext();
    }

    @Test
    public void validate_screenWhisperInsightWithPromptInsight_returnsTrue() {
        InsightDisplayDetails displayDetails = new InsightDisplayDetails.Builder("title").build();
        PromptInsight promptInsight = new PromptInsight.Builder(displayDetails).build();
        ScreenWhisperInsight insight = new ScreenWhisperInsight.Builder(promptInsight).build();

        assertThat(mSpec.validate(insight)).isTrue();
    }

    @Test
    public void validate_screenWhisperInsightWithActionableInsight_returnsTrue() {
        InsightDisplayDetails displayDetails = new InsightDisplayDetails.Builder("title").build();
        PendingIntent pendingIntent = PendingIntent.getActivity(
                mContext, 0, new Intent(), PendingIntent.FLAG_IMMUTABLE);
        InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setPendingIntent(pendingIntent)
                        .build();
        ActionableInsight actionableInsight =
                new ActionableInsight.Builder(actionDetails, displayDetails).build();
        ScreenWhisperInsight insight = new ScreenWhisperInsight.Builder(actionableInsight).build();

        assertThat(mSpec.validate(insight)).isTrue();
    }

    @Test
    public void validate_actionableInsight_returnsFalse() {
        InsightDisplayDetails displayDetails = new InsightDisplayDetails.Builder("title").build();
        PendingIntent pendingIntent = PendingIntent.getActivity(
                mContext, 0, new Intent(), PendingIntent.FLAG_IMMUTABLE);
        InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setPendingIntent(pendingIntent)
                        .build();
        ActionableInsight insight =
                new ActionableInsight.Builder(actionDetails, displayDetails).build();

        assertThat(mSpec.validate(insight)).isFalse();
    }

    @Test
    public void validate_promptInsight_returnsFalse() {
        InsightDisplayDetails displayDetails = new InsightDisplayDetails.Builder("title").build();
        PromptInsight insight = new PromptInsight.Builder(displayDetails).build();

        assertThat(mSpec.validate(insight)).isFalse();
    }

    @Test
    public void validate_displayInsight_returnsFalse() {
        InsightDisplayDetails displayDetails = new InsightDisplayDetails.Builder("title").build();
        DisplayInsight insight = new DisplayInsight.Builder(displayDetails).build();

        // Screen whisper destination should not accept display insights.
        assertThat(mSpec.validate(insight)).isFalse();
    }
}
