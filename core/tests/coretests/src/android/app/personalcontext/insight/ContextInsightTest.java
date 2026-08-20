/*
 * Copyright 2025 The Android Open Source Project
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

import android.app.personalcontext.hint.BundleHint;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Parcel;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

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
public class ContextInsightTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_INSIGHT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public ContextInsightTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testContextInsightWrapperParcelUnparcel() {
        final UUID publisherId = UUID.randomUUID();
        final int inputValue = 1234;
        final String dataKey = "test-key";
        final BundleHint hint = new BundleHint.Builder().build();
        hint.getDataBundle().putInt(dataKey, inputValue);

        final BundleInsight insight = (BundleInsight) new BundleInsight.Builder()
                .build()
                .attachPublisherInfo(publisherId);

        ContextInsight outputInsight = assertParcelUnparcel(insight);
        assertThat(insight.getInsightId()).isEqualTo(outputInsight.getInsightId());
        assertThat(insight.getCreationTime()).isGreaterThan(Instant.ofEpochMilli(0));
        assertThat(insight.getCreationTime().toEpochMilli())
                .isEqualTo(outputInsight.getCreationTime().toEpochMilli());
        assertThat(outputInsight.getPublishedTime().toEpochMilli()).isGreaterThan(0);
        assertThat(outputInsight.getPublisherComponentId()).isEqualTo(publisherId);
    }

    @Test
    public void testBundleInsightParcelUnparcel() {
        final int inputValue = 1234;
        final String dataKey = "test-key";
        final Bundle data = new Bundle();
        data.putInt(dataKey, inputValue);

        final BundleInsight insight = new BundleInsight.Builder()
                .setDataBundle(data).build();

        ContextInsight outputInsight = assertParcelUnparcel(insight);
        assertThat(outputInsight).isInstanceOf(BundleInsight.class);
        final int outputValue = ((BundleInsight) outputInsight).getDataBundle().getInt(dataKey);

        assertThat(outputValue).isEqualTo(inputValue);
        assertThat(insight.getPublishedTime()).isNull();
        assertThat(insight.getPublisherComponentId()).isNull();
    }

    @Test
    public void testDisplayInsightWithBrandingParcelUnparcel() {
        final Icon icon = Icon.createWithBitmap(
                Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                        .copy(Bitmap.Config.HARDWARE, false));
        final InsightBranding branding = new InsightBranding.Builder()
                .setIcon(InsightBranding.ICON_TYPE_BACKGROUND, icon)
                .setColor(InsightBranding.COLOR_TYPE_PRIMARY, 0xFF00FF00)
                .build();

        final DisplayInsight insight = new DisplayInsight(
                new InsightDisplayDetails.Builder("title").build(),
                branding);

        ContextInsight outputInsight = assertParcelUnparcel(insight);
        assertThat(outputInsight).isInstanceOf(DisplayInsight.class);
        assertThat(outputInsight.getBranding()).isNotNull();
        assertThat(outputInsight.getBranding().getColor(InsightBranding.COLOR_TYPE_PRIMARY))
                .isEqualTo(0xFF00FF00);
        assertThat(outputInsight.getBranding().getIcons(InsightBranding.ICON_TYPE_BACKGROUND)
                .get(0)).isNotNull();
    }

    /**
     * Parcels and unparcels the given {@link ContextInsight} and asserts the same amount of data
     * written to and read from the {@link Parcel}.
     */
    public ContextInsight assertParcelUnparcel(ContextInsight insight) {
        final ContextInsightWrapper wrapper = new ContextInsightWrapper(insight);

        Parcel parcel = Parcel.obtain();
        wrapper.writeToParcel(parcel, 0);
        final int dataSize = parcel.dataPosition();

        // Reset data position for read.
        parcel.setDataPosition(0);
        ContextInsightWrapper fromParcel = ContextInsightWrapper.CREATOR.createFromParcel(parcel);

        // Same size of data is written and read.
        assertThat(dataSize).isEqualTo(parcel.dataPosition());
        return fromParcel.getContextInsight();
    }
}
