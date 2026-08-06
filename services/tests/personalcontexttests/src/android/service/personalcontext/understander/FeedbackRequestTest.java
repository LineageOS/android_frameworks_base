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

package android.service.personalcontext.understander;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;

import android.app.personalcontext.insight.ContextInsight;
import android.app.personalcontext.understander.FeedbackRequest;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class FeedbackRequestTest {

    @Test
    public void testFeedbackRequest_validProperties() {
        final ContextInsight mockInsight = mock(ContextInsight.class);

        final FeedbackRequest request1 = new FeedbackRequest(
                mockInsight, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);
        assertThat(request1.getSource()).isEqualTo(mockInsight);
        assertThat(request1.getProperties()).isEqualTo(FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);

        final FeedbackRequest request2 = new FeedbackRequest(
                mockInsight, FeedbackRequest.FEEDBACK_PROPERTY_NEGATIVE);
        assertThat(request2.getSource()).isEqualTo(mockInsight);
        assertThat(request2.getProperties()).isEqualTo(FeedbackRequest.FEEDBACK_PROPERTY_NEGATIVE);

        final FeedbackRequest request3 = new FeedbackRequest(
                mockInsight, FeedbackRequest.FEEDBACK_PROPERTY_UNKNOWN);
        assertThat(request3.getSource()).isEqualTo(mockInsight);
        assertThat(request3.getProperties()).isEqualTo(FeedbackRequest.FEEDBACK_PROPERTY_UNKNOWN);
    }

    @Test
    public void testFeedbackRequest_invalidProperties_throwsException() {
        final ContextInsight mockInsight = mock(ContextInsight.class);
        final int bothProperties = FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE
                | FeedbackRequest.FEEDBACK_PROPERTY_NEGATIVE;

        assertThrows(IllegalArgumentException.class, () ->
                new FeedbackRequest(mockInsight, bothProperties));
    }
}
