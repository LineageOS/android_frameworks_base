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

import android.os.Bundle;
import android.platform.test.annotations.Presubmit;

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
}
