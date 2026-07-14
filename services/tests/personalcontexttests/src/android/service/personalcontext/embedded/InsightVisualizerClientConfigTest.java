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

package android.service.personalcontext.embedded;

import static com.google.common.truth.Truth.assertThat;

import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.UUID;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class InsightVisualizerClientConfigTest {
    @Mock private IInsightSurfaceClient mClient;

    @Before
    public void setup() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    public void testConstructorAndGetters() {
        final Bundle extras = new Bundle();
        final String extraKey = "key";
        final String extraValue = "value";
        extras.putString(extraKey, extraValue);
        final Color bgColor = Color.valueOf(Color.RED);
        final int width = 800;
        final int height = 500;
        final InsightVisualizerClientConfig clientConfig =
                new InsightVisualizerClientConfig(width, height, bgColor, extras);

        assertThat(clientConfig.getMaximumWidth()).isEqualTo(width);
        assertThat(clientConfig.getMaximumHeight()).isEqualTo(height);
        assertThat(clientConfig.getBackgroundColor()).isEqualTo(bgColor);
        assertThat(clientConfig.getExtras().getString(extraKey)).isEqualTo(extraValue);
    }

    @Test
    public void testFromInsightSurfaceClientInfo() {
        final Configuration config = new Configuration();
        final Bundle testExtras = new Bundle();
        final String extraKey = "key";
        final String extraValue = "value";
        testExtras.putString(extraKey, extraValue);
        final Color bgColor = Color.valueOf(Color.BLUE);
        final int width = 800;
        final int height = 500;
        final InsightSurfaceClientInfo info =
                new InsightSurfaceClientInfo(
                        UUID.randomUUID(),
                        /* displayId= */ 0,
                        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
                        bgColor,
                        View.SCROLL_AXIS_HORIZONTAL,
                        /* nestedScrollAxisLocked= */ false,
                        /* shouldBlur= */ false,
                        /* themeResourceId= */ 0,
                        "com.test.client",
                        config,
                        testExtras,
                        mClient);
        final InsightVisualizerClientConfig clientConfig = InsightVisualizerClientConfig.from(info);

        assertThat(clientConfig.getMaximumWidth()).isEqualTo(width);
        assertThat(clientConfig.getMaximumHeight()).isEqualTo(height);
        assertThat(clientConfig.getBackgroundColor()).isEqualTo(bgColor);
        assertThat(clientConfig.getExtras().getString(extraKey)).isEqualTo(extraValue);
    }
}
