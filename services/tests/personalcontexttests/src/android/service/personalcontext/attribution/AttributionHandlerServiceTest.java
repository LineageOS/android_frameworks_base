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

package android.service.personalcontext.attribution;

import static com.google.common.truth.Truth.assertThat;

import android.service.personalcontext.insight.InsightDisplayDetails;
import android.service.personalcontext.insight.interaction.AttributionDetails;

import androidx.annotation.NonNull;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class AttributionHandlerServiceTest {

    @Test
    public void testCreateBindIntent() {
        final AttributionHandlerService service = new AttributionHandlerService() {
            @Override
            public void onHandleInsightAttribution(
                    @NonNull InsightDisplayDetails insightDisplayDetails,
                    @NonNull AttributionDetails attributionDetails) {
            }
        };

        assertThat(AttributionHandlerService.createBindIntent().getAction()).isEqualTo(
                "android.service.personalcontext.attribution.AttributionHandlerService"
        );
    }

    @Test
    public void testOnBind() {
        final AttributionHandlerService service = new AttributionHandlerService() {
            @Override
            public void onHandleInsightAttribution(
                    @NonNull InsightDisplayDetails insightDisplayDetails,
                    @NonNull AttributionDetails attributionDetails) {
            }
        };

        assertThat(service.onBind(AttributionHandlerService.createBindIntent())).isNotNull();
    }
}
