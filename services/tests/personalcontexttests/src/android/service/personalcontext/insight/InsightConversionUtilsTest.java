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

import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.platform.test.annotations.Presubmit;
import android.util.SparseArray;

import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.time.Instant;
import java.util.UUID;

@SmallTest
@Presubmit
@RunWith(JUnit4.class)
public class InsightConversionUtilsTest {

    @Test
    public void testBundleInsight_roundTrip_preservesPublishedTimeNull() {
        android.app.personalcontext.insight.BundleInsight appInsight =
                new android.app.personalcontext.insight.BundleInsight.Builder()
                        .setDataBundle(new Bundle())
                        .build();

        // When not published, getPublishedTime() should be null
        assertThat(appInsight.getPublishedTime()).isNull();

        ContextInsight serviceInsight = InsightConversionUtils.toService(appInsight);
        assertThat(serviceInsight.getPublishedTime()).isNull();

        android.app.personalcontext.insight.BundleInsight roundTripInsight =
                (android.app.personalcontext.insight.BundleInsight)
                        InsightConversionUtils.toApp(serviceInsight);
        assertThat(roundTripInsight.getPublishedTime()).isNull();
    }

    @Test
    public void testBundleInsight_roundTrip_preservesPublishedTimeNonNull() {
        // Create an insight, then publish it using attachPublisherInfo to set a non-null
        // published time
        android.app.personalcontext.insight.BundleInsight appInsight =
                new android.app.personalcontext.insight.BundleInsight.Builder()
                        .setDataBundle(new Bundle())
                        .build();

        UUID publisherId = UUID.randomUUID();
        android.app.personalcontext.insight.BundleInsight publishedAppInsight =
                (android.app.personalcontext.insight.BundleInsight)
                        appInsight.attachPublisherInfo(publisherId);
        Instant publishedTime = publishedAppInsight.getPublishedTime();
        assertThat(publishedTime).isNotNull();

        ContextInsight serviceInsight = InsightConversionUtils.toService(publishedAppInsight);
        assertThat(serviceInsight.getPublishedTime()).isEqualTo(publishedTime);

        android.app.personalcontext.insight.BundleInsight roundTripInsight =
                (android.app.personalcontext.insight.BundleInsight)
                        InsightConversionUtils.toApp(serviceInsight);
        assertThat(roundTripInsight.getPublishedTime()).isEqualTo(publishedTime);
    }

    @Test
    public void testInsightBranding_roundTrip() {
        final int primaryColor = 0xFF00FF00;
        final int secondaryColor = 0xFFFF0000;
        final int trailingIconKey = 5;

        final Icon icon1 = Icon.createWithBitmap(
                Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                        .copy(Bitmap.Config.HARDWARE, false));
        final Icon icon2 = Icon.createWithBitmap(
                Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                        .copy(Bitmap.Config.HARDWARE, false));

        final InsightBranding serviceBranding = new InsightBranding.Builder()
                .setIcon(InsightBranding.ICON_TYPE_LEADING, icon1)
                .setIcon(InsightBranding.ICON_TYPE_TRAILING, trailingIconKey, icon2)
                .setColor(InsightBranding.COLOR_TYPE_PRIMARY, primaryColor)
                .setColor(InsightBranding.COLOR_TYPE_SECONDARY, secondaryColor)
                .build();

        android.app.personalcontext.insight.InsightBranding appBranding =
                InsightConversionUtils.toApp(serviceBranding);

        // Verify conversion from service-side to app-side
        assertThat(appBranding).isNotNull();
        assertThat(appBranding.getColor(
                android.app.personalcontext.insight.InsightBranding.COLOR_TYPE_PRIMARY))
                .isEqualTo(primaryColor);
        assertThat(appBranding.getColor(
                android.app.personalcontext.insight.InsightBranding.COLOR_TYPE_SECONDARY))
                .isEqualTo(secondaryColor);

        final SparseArray<Icon> appLeadingIcons =
                appBranding.getIcons(
                        android.app.personalcontext.insight.InsightBranding.ICON_TYPE_LEADING);
        assertThat(appLeadingIcons.size()).isEqualTo(1);
        assertThat(appLeadingIcons.get(0)).isNotNull();

        final SparseArray<Icon> appTrailingIcons =
                appBranding.getIcons(
                        android.app.personalcontext.insight.InsightBranding.ICON_TYPE_TRAILING);
        assertThat(appTrailingIcons.size()).isEqualTo(1);
        assertThat(appTrailingIcons.get(trailingIconKey)).isNotNull();

        // Round trip back to service-side
        InsightBranding serviceRoundTrip = InsightConversionUtils.toService(appBranding);
        assertThat(serviceRoundTrip).isNotNull();
        assertThat(serviceRoundTrip.getColor(InsightBranding.COLOR_TYPE_PRIMARY))
                .isEqualTo(primaryColor);
        assertThat(serviceRoundTrip.getColor(InsightBranding.COLOR_TYPE_SECONDARY))
                .isEqualTo(secondaryColor);

        final SparseArray<Icon> serviceLeadingIcons =
                serviceRoundTrip.getIcons(InsightBranding.ICON_TYPE_LEADING);
        assertThat(serviceLeadingIcons.size()).isEqualTo(1);
        assertThat(serviceLeadingIcons.get(0)).isNotNull();

        final SparseArray<Icon> serviceTrailingIcons =
                serviceRoundTrip.getIcons(InsightBranding.ICON_TYPE_TRAILING);
        assertThat(serviceTrailingIcons.size()).isEqualTo(1);
        assertThat(serviceTrailingIcons.get(trailingIconKey)).isNotNull();
    }
}
