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

import android.app.personalcontext.insight.BundleInsight;
import android.app.personalcontext.insight.ContextInsight;
import android.app.personalcontext.understander.FeedbackRequest;
import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class FeedbackRequestTest {

    @Test
    public void testFeedbackRequest_parcelsCorrectly() {
        final ContextInsight source = new BundleInsight.Builder().build();
        final FeedbackRequest request =
                new FeedbackRequest(source, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);

        final Parcel parcel = Parcel.obtain();
        final FeedbackRequest unparceled;
        try {
            request.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            unparceled = FeedbackRequest.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }

        assertThat(unparceled).isEqualTo(request);
        assertThat(unparceled.hashCode()).isEqualTo(request.hashCode());
    }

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

    @Test
    public void testFeedbackRequest_equalsAndHashCode() {
        final ContextInsight mockInsight1 = mock(ContextInsight.class);
        final ContextInsight mockInsight2 = mock(ContextInsight.class);

        final FeedbackRequest request1 =
                new FeedbackRequest(mockInsight1, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);
        final FeedbackRequest request1Same =
                new FeedbackRequest(mockInsight1, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);
        final FeedbackRequest requestDiffProp =
                new FeedbackRequest(mockInsight1, FeedbackRequest.FEEDBACK_PROPERTY_NEGATIVE);
        final FeedbackRequest requestDiffInsight =
                new FeedbackRequest(mockInsight2, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);

        // Reflexivity & Symmetry
        assertThat(request1).isEqualTo(request1);
        assertThat(request1).isEqualTo(request1Same);
        assertThat(request1Same).isEqualTo(request1);
        assertThat(request1.hashCode()).isEqualTo(request1Same.hashCode());

        // Inequality
        assertThat(request1).isNotEqualTo(requestDiffProp);
        assertThat(request1).isNotEqualTo(requestDiffInsight);
        assertThat(request1).isNotEqualTo(null);
        assertThat(request1).isNotEqualTo("not_a_feedback_request");
    }

    @Test
    public void testFeedbackRequest_toString() {
        final ContextInsight mockInsight = mock(ContextInsight.class);
        final FeedbackRequest request =
                new FeedbackRequest(mockInsight, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);

        final String str = request.toString();
        assertThat(str).contains("FeedbackRequest");
        assertThat(str).contains(String.valueOf(FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE));
    }
}
