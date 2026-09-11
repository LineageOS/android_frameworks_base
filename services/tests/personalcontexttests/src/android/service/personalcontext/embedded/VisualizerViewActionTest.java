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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import android.app.PendingIntent;
import android.app.personalcontext.understander.FeedbackRequest;
import android.content.Context;
import android.content.Intent;
import android.service.personalcontext.ParcelUtils;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.widget.RemoteViews;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class VisualizerViewActionTest {

    @Mock private RemoteViews mRemoteViews;

    @Before
    public void setup() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    public void testEgress_createsActionAndParcelsCorrectly() {
        final ContextInsight insight = new BundleInsight.Builder().build();
        final VisualizerViewAction action =
                new VisualizerViewAction.Builder().setEgressInsight(insight).build();

        assertThat(action.getEgressInsight()).isEqualTo(insight);
        assertThat(action.getAttributionInsight()).isNull();
        assertThat(action.getFeedbackRequest()).isNull();
        assertThat(action.shouldCloseSessionOnTriggered()).isFalse();

        final VisualizerViewAction unparceled = ParcelUtils.roundTripThroughParcel(action);
        assertThat(unparceled).isEqualTo(action);
        assertThat(unparceled.hashCode()).isEqualTo(action.hashCode());
    }

    @Test
    public void testEgress_nullInsight_throwsException() {
        assertThrows(
                NullPointerException.class,
                () -> new VisualizerViewAction.Builder().setEgressInsight(null));
    }

    @Test
    public void testAttribution_createsActionAndParcelsCorrectly() {
        final ContextInsight insight = new BundleInsight.Builder().build();
        final VisualizerViewAction action =
                new VisualizerViewAction.Builder().setAttributionInsight(insight).build();

        assertThat(action.getAttributionInsight()).isEqualTo(insight);
        assertThat(action.getEgressInsight()).isNull();
        assertThat(action.getFeedbackRequest()).isNull();
        assertThat(action.shouldCloseSessionOnTriggered()).isFalse();

        final VisualizerViewAction unparceled = ParcelUtils.roundTripThroughParcel(action);
        assertThat(unparceled).isEqualTo(action);
        assertThat(unparceled.hashCode()).isEqualTo(action.hashCode());
    }

    @Test
    public void testAttribution_nullInsight_throwsException() {
        assertThrows(
                NullPointerException.class,
                () -> new VisualizerViewAction.Builder().setAttributionInsight(null));
    }

    @Test
    public void testFeedback_createsActionAndParcelsCorrectly() {
        final android.app.personalcontext.insight.ContextInsight source =
                new android.app.personalcontext.insight.BundleInsight.Builder().build();
        final FeedbackRequest request =
                new FeedbackRequest(source, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);
        final VisualizerViewAction action =
                new VisualizerViewAction.Builder().setFeedbackRequest(request).build();

        assertThat(action.getFeedbackRequest()).isNotNull();
        assertThat(action.getFeedbackRequest()).isEqualTo(request);
        assertThat(action.getFeedbackRequest().getSource()).isEqualTo(source);
        assertThat(action.getFeedbackRequest().getProperties())
                .isEqualTo(FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);
        assertThat(action.getEgressInsight()).isNull();
        assertThat(action.getAttributionInsight()).isNull();
        assertThat(action.shouldCloseSessionOnTriggered()).isFalse();

        final VisualizerViewAction unparceled = ParcelUtils.roundTripThroughParcel(action);
        assertThat(unparceled).isEqualTo(action);
        assertThat(unparceled.hashCode()).isEqualTo(action.hashCode());
    }

    @Test
    public void testFeedback_nullArguments_throwsException() {
        assertThrows(
                NullPointerException.class,
                () -> new VisualizerViewAction.Builder().setFeedbackRequest(null));
    }

    @Test
    public void testDismiss_createsActionAndParcelsCorrectly() {
        final VisualizerViewAction action =
                new VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build();

        assertThat(action.shouldCloseSessionOnTriggered()).isTrue();
        assertThat(action.getEgressInsight()).isNull();
        assertThat(action.getAttributionInsight()).isNull();
        assertThat(action.getFeedbackRequest()).isNull();

        final VisualizerViewAction unparceled = ParcelUtils.roundTripThroughParcel(action);
        assertThat(unparceled).isEqualTo(action);
        assertThat(unparceled.hashCode()).isEqualTo(action.hashCode());
    }

    @Test
    public void testEgressWithDismiss_createsAndParcelsCorrectly() {
        final ContextInsight egressInsight = new BundleInsight.Builder().build();

        final VisualizerViewAction action =
                new VisualizerViewAction.Builder()
                        .setShouldCloseSessionOnTriggered(true)
                        .setEgressInsight(egressInsight)
                        .build();
        assertThat(action.getEgressInsight()).isEqualTo(egressInsight);
        assertThat(action.shouldCloseSessionOnTriggered()).isTrue();

        final VisualizerViewAction unparceled = ParcelUtils.roundTripThroughParcel(action);
        assertThat(unparceled).isEqualTo(action);
        assertThat(unparceled.hashCode()).isEqualTo(action.hashCode());
    }

    @Test
    public void testBuilder_multiplePrimaryActions_throwsException() {
        final ContextInsight insight = new BundleInsight.Builder().build();
        final android.app.personalcontext.insight.ContextInsight appInsight =
                new android.app.personalcontext.insight.BundleInsight.Builder().build();
        final FeedbackRequest request =
                new FeedbackRequest(appInsight, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);

        final VisualizerViewAction.Builder builderEgress =
                new VisualizerViewAction.Builder().setEgressInsight(insight);
        assertThrows(
                IllegalStateException.class, () -> builderEgress.setAttributionInsight(insight));
        assertThrows(IllegalStateException.class, () -> builderEgress.setFeedbackRequest(request));

        final VisualizerViewAction.Builder builderAttribution =
                new VisualizerViewAction.Builder().setAttributionInsight(insight);
        assertThrows(
                IllegalStateException.class, () -> builderAttribution.setEgressInsight(insight));
        assertThrows(
                IllegalStateException.class, () -> builderAttribution.setFeedbackRequest(request));

        final VisualizerViewAction.Builder builderFeedback =
                new VisualizerViewAction.Builder().setFeedbackRequest(request);
        assertThrows(IllegalStateException.class, () -> builderFeedback.setEgressInsight(insight));
        assertThrows(
                IllegalStateException.class, () -> builderFeedback.setAttributionInsight(insight));
    }

    @Test
    public void testBuilder_callingSamePrimaryActionTwice_throwsException() {
        final ContextInsight insight = new BundleInsight.Builder().build();
        final android.app.personalcontext.insight.ContextInsight appInsight =
                new android.app.personalcontext.insight.BundleInsight.Builder().build();
        final FeedbackRequest request =
                new FeedbackRequest(appInsight, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);

        final VisualizerViewAction.Builder builderEgress =
                new VisualizerViewAction.Builder().setEgressInsight(insight);
        assertThrows(IllegalStateException.class, () -> builderEgress.setEgressInsight(insight));

        final VisualizerViewAction.Builder builderAttribution =
                new VisualizerViewAction.Builder().setAttributionInsight(insight);
        assertThrows(
                IllegalStateException.class,
                () -> builderAttribution.setAttributionInsight(insight));

        final VisualizerViewAction.Builder builderFeedback =
                new VisualizerViewAction.Builder().setFeedbackRequest(request);
        assertThrows(
                IllegalStateException.class, () -> builderFeedback.setFeedbackRequest(request));
    }

    @Test
    public void testBuilder_noActions_throwsException() {
        assertThrows(IllegalStateException.class, () -> new VisualizerViewAction.Builder().build());
    }

    @Test
    public void testCreateIntent_bothActionsPresent_createsIntentWithExtras() {
        final ContextInsight insight = new BundleInsight.Builder().build();
        final VisualizerViewAction onClick =
                new VisualizerViewAction.Builder().setEgressInsight(insight).build();
        final VisualizerViewAction onLongClick =
                new VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build();

        final Intent intent = VisualizerViewAction.createIntent(onClick, onLongClick);
        assertThat(intent).isNotNull();
        assertThat(
                        intent.getParcelableExtra(
                                VisualizerViewAction.EXTRA_ON_CLICK_ACTION,
                                VisualizerViewAction.class))
                .isEqualTo(onClick);
        assertThat(
                        intent.getParcelableExtra(
                                VisualizerViewAction.EXTRA_ON_LONG_CLICK_ACTION,
                                VisualizerViewAction.class))
                .isEqualTo(onLongClick);
    }

    @Test
    public void testCreateIntent_onlyOnClick_createsIntentWithExtra() {
        final VisualizerViewAction onClick =
                new VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build();

        final Intent intent = VisualizerViewAction.createIntent(onClick, null);
        assertThat(
                        intent.getParcelableExtra(
                                VisualizerViewAction.EXTRA_ON_CLICK_ACTION,
                                VisualizerViewAction.class))
                .isEqualTo(onClick);
        assertThat(
                        intent.getParcelableExtra(
                                VisualizerViewAction.EXTRA_ON_LONG_CLICK_ACTION,
                                VisualizerViewAction.class))
                .isNull();
    }

    @Test
    public void testCreateIntent_onlyOnLongClick_createsIntentWithExtra() {
        final VisualizerViewAction onLongClick =
                new VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build();

        final Intent intent = VisualizerViewAction.createIntent(null, onLongClick);
        assertThat(
                        intent.getParcelableExtra(
                                VisualizerViewAction.EXTRA_ON_CLICK_ACTION,
                                VisualizerViewAction.class))
                .isNull();
        assertThat(
                        intent.getParcelableExtra(
                                VisualizerViewAction.EXTRA_ON_LONG_CLICK_ACTION,
                                VisualizerViewAction.class))
                .isEqualTo(onLongClick);
    }

    @Test
    public void testCreateIntent_bothNull_throwsException() {
        assertThrows(
                IllegalArgumentException.class,
                () -> VisualizerViewAction.createIntent(null, null));
    }

    @Test
    public void testAttach_setsIntentsOnRemoteViews() {
        final Context context = InstrumentationRegistry.getInstrumentation().getContext();
        final VisualizerViewAction action =
                new VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build();
        final int viewId = 12345;

        VisualizerViewAction.attach(context, mRemoteViews, viewId, action, null);

        verify(mRemoteViews).setOnClickPendingIntent(eq(viewId), any(PendingIntent.class));
        verify(mRemoteViews).setOnClickFillInIntent(eq(viewId), any(Intent.class));
    }

    @Test
    public void testAttach_nullArguments_throwsException() {
        final Context context = InstrumentationRegistry.getInstrumentation().getContext();
        final VisualizerViewAction action =
                new VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build();
        final int viewId = 12345;

        assertThrows(
                NullPointerException.class,
                () -> VisualizerViewAction.attach(null, mRemoteViews, viewId, action, null));
        assertThrows(
                NullPointerException.class,
                () -> VisualizerViewAction.attach(context, null, viewId, action, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> VisualizerViewAction.attach(context, mRemoteViews, viewId, null, null));
    }

    @Test
    public void testEqualsAndHashCode() {
        final ContextInsight insight1 = new BundleInsight.Builder().build();
        final ContextInsight insight2 = new BundleInsight.Builder().build();

        final android.app.personalcontext.insight.ContextInsight source =
                new android.app.personalcontext.insight.BundleInsight.Builder().build();
        final FeedbackRequest feedback1 =
                new FeedbackRequest(source, FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);
        final FeedbackRequest feedback2 =
                new FeedbackRequest(source, FeedbackRequest.FEEDBACK_PROPERTY_NEGATIVE);

        final VisualizerViewAction egress1 =
                new VisualizerViewAction.Builder().setEgressInsight(insight1).build();
        final VisualizerViewAction egress1Same =
                new VisualizerViewAction.Builder().setEgressInsight(insight1).build();
        final VisualizerViewAction egress1WithDismiss =
                new VisualizerViewAction.Builder()
                        .setEgressInsight(insight1)
                        .setShouldCloseSessionOnTriggered(true)
                        .build();
        final VisualizerViewAction egress2 =
                new VisualizerViewAction.Builder().setEgressInsight(insight2).build();

        final VisualizerViewAction dismiss =
                new VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build();
        final VisualizerViewAction dismissSame =
                new VisualizerViewAction.Builder().setShouldCloseSessionOnTriggered(true).build();

        final VisualizerViewAction feedbackAction1 =
                new VisualizerViewAction.Builder().setFeedbackRequest(feedback1).build();
        final VisualizerViewAction feedbackAction1Same =
                new VisualizerViewAction.Builder().setFeedbackRequest(feedback1).build();
        final VisualizerViewAction feedbackAction2 =
                new VisualizerViewAction.Builder().setFeedbackRequest(feedback2).build();

        // Reflexivity & Symmetry
        assertThat(egress1).isEqualTo(egress1);
        assertThat(egress1).isEqualTo(egress1Same);
        assertThat(egress1Same).isEqualTo(egress1);
        assertThat(egress1.hashCode()).isEqualTo(egress1Same.hashCode());

        assertThat(dismiss).isEqualTo(dismissSame);
        assertThat(dismiss.hashCode()).isEqualTo(dismissSame.hashCode());

        assertThat(feedbackAction1).isEqualTo(feedbackAction1Same);
        assertThat(feedbackAction1.hashCode()).isEqualTo(feedbackAction1Same.hashCode());

        // Inequality across dismiss values (shouldCloseSessionOnTriggered: false vs true)
        assertThat(egress1).isNotEqualTo(egress1WithDismiss);

        // Inequality across different insights and configurations
        assertThat(egress1).isNotEqualTo(egress2);
        assertThat(egress1).isNotEqualTo(dismiss);
        assertThat(egress1).isNotEqualTo(feedbackAction1);
        assertThat(feedbackAction1).isNotEqualTo(feedbackAction2);
        assertThat(egress1).isNotEqualTo(null);
        assertThat(egress1).isNotEqualTo("not_an_action");
    }

    @Test
    public void testToString() {
        final ContextInsight insight = new BundleInsight.Builder().build();
        final VisualizerViewAction action =
                new VisualizerViewAction.Builder()
                        .setEgressInsight(insight)
                        .setShouldCloseSessionOnTriggered(true)
                        .build();

        final String str = action.toString();
        assertThat(str).contains("VisualizerViewAction");
        assertThat(str).contains("mShouldCloseSessionOnTriggered=true");
    }
}
