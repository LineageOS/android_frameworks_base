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

package android.service.personalcontext.hint;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.Person;
import android.content.ComponentName;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.UserHandle;
import android.platform.test.annotations.Presubmit;
import android.service.autofill.FillEventHistory;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillValue;
import android.view.inputmethod.InlineSuggestionsRequest;

import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@SmallTest
@Presubmit
@RunWith(JUnit4.class)
public class HintConversionUtilsTest {

    private static final String SESSION_ID = "test_session_id";
    private static final long TIMESTAMP_MILLIS = 1000L;
    private static final long CLIENT_TIMESTAMP_MILLIS = 2000L;

    @Test
    public void testBundleHint_serviceToApp() {
        final String hintType = "test_type";
        final String key = "key";
        final String value = "value";

        Bundle bundle = new Bundle();
        bundle.putString(key, value);
        BundleHint serviceHint =
                new BundleHint.Builder()
                        .setHintTypeName(hintType)
                        .setDataBundle(bundle)
                        .build();

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);

        assertThat(appHint).isInstanceOf(android.app.personalcontext.hint.BundleHint.class);
        android.app.personalcontext.hint.BundleHint appBundleHint =
                (android.app.personalcontext.hint.BundleHint) appHint;
        assertThat(appBundleHint.getHintTypeName()).isEqualTo(hintType);
        assertThat(appBundleHint.getDataBundle().getString(key)).isEqualTo(value);
    }

    @Test
    public void testBundleHint_appToService() {
        final String hintType = "test_type";
        final String key = "key";
        final String value = "value";

        Bundle bundle = new Bundle();
        bundle.putString(key, value);
        android.app.personalcontext.hint.BundleHint appHint =
                new android.app.personalcontext.hint.BundleHint.Builder()
                        .setHintTypeName(hintType)
                        .setDataBundle(bundle)
                        .build();

        ContextHint serviceHint =
                HintConversionUtils.toService(appHint);

        assertThat(serviceHint).isInstanceOf(BundleHint.class);
        BundleHint serviceBundleHint =
                (BundleHint) serviceHint;
        assertThat(serviceBundleHint.getHintTypeName()).isEqualTo(hintType);
        assertThat(serviceBundleHint.getDataBundle().getString(key)).isEqualTo(value);
    }

    @Test
    public void testContentCaptureConversationHint_serviceToApp_convertsToConversationHint() {
        final String sessionId = SESSION_ID;
        final long clientTimestamp = CLIENT_TIMESTAMP_MILLIS;
        final long timestamp = TIMESTAMP_MILLIS;

        ContentCaptureConversationEvent.ConversationEnterEvent serviceEvent =
                new ContentCaptureConversationEvent.ConversationEnterEvent(
                        sessionId,
                        Instant.ofEpochMilli(clientTimestamp),
                        Instant.ofEpochMilli(timestamp));
        ContentCaptureConversationHint serviceHint =
                new ContentCaptureConversationHint.Builder(serviceEvent).build();

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);

        // Should convert to app-side ConversationHint
        assertThat(appHint).isInstanceOf(android.app.personalcontext.hint.ConversationHint.class);
        android.app.personalcontext.hint.ConversationHint appConvHint =
                (android.app.personalcontext.hint.ConversationHint) appHint;
        android.app.personalcontext.hint.ConversationEvent appEvent =
                appConvHint.getConversationEvent();
        assertThat(appEvent).isInstanceOf(
                android.app.personalcontext.hint.ConversationEvent.ConversationEnterEvent.class);
        assertThat(appEvent.getConversationSessionId()).isEqualTo(sessionId);
        assertThat(appEvent.getClientEventTimestampMillis()).isEqualTo(clientTimestamp);
        assertThat(appEvent.getTimestampMillis()).isEqualTo(timestamp);
    }

    @Test
    public void testConversationHint_appToService_convertsToContentCaptureConversationHint() {
        final String sessionId = SESSION_ID;
        final long clientTimestamp = CLIENT_TIMESTAMP_MILLIS;
        final long timestamp = TIMESTAMP_MILLIS;

        android.app.personalcontext.hint.ConversationEvent.ConversationEnterEvent appEvent =
                new android.app.personalcontext.hint.ConversationEvent.ConversationEnterEvent(
                        sessionId,
                        clientTimestamp,
                        timestamp);
        android.app.personalcontext.hint.ConversationHint appHint =
                new android.app.personalcontext.hint.ConversationHint.Builder(appEvent).build();

        ContextHint serviceHint =
                HintConversionUtils.toService(appHint);

        // Should convert to service-side ContentCaptureConversationHint
        assertThat(serviceHint).isInstanceOf(ContentCaptureConversationHint.class);
        ContentCaptureConversationHint serviceCcHint =
                (ContentCaptureConversationHint) serviceHint;
        ContentCaptureConversationEvent serviceEvent =
                serviceCcHint.getConversationEvent();
        assertThat(serviceEvent).isInstanceOf(
                ContentCaptureConversationEvent.ConversationEnterEvent.class);
        assertThat(serviceEvent.getConversationSessionId()).isEqualTo(sessionId);
        assertThat(serviceEvent.getClientEventTimestampMillis()).isEqualTo(clientTimestamp);
        assertThat(serviceEvent.getTimestampMillis()).isEqualTo(timestamp);
    }

    @Test
    public void testCallHint_serviceToApp() {
        final String name = "Alice";
        final int modality = 1;

        Person person = new Person.Builder().setName(name).build();
        CallHint serviceHint =
                new CallHint.Builder(modality, Set.of(person)).build();

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);

        assertThat(appHint).isInstanceOf(android.app.personalcontext.hint.CallHint.class);
        android.app.personalcontext.hint.CallHint appCallHint =
                (android.app.personalcontext.hint.CallHint) appHint;
        assertThat(appCallHint.getModality()).isEqualTo(modality);
        assertThat(appCallHint.getParticipants()).hasSize(1);
        assertThat(appCallHint.getParticipants().iterator().next().getName().toString())
                .isEqualTo(name);
    }

    @Test
    public void testCallHint_appToService() {
        final String name = "Alice";
        final int modality = 1;

        Person person = new Person.Builder().setName(name).build();
        android.app.personalcontext.hint.CallHint appHint =
                new android.app.personalcontext.hint.CallHint.Builder(
                        modality, Set.of(person)).build();

        ContextHint serviceHint =
                HintConversionUtils.toService(appHint);

        assertThat(serviceHint).isInstanceOf(CallHint.class);
        CallHint serviceCallHint =
                (CallHint) serviceHint;
        assertThat(serviceCallHint.getModality()).isEqualTo(modality);
        assertThat(serviceCallHint.getParticipants()).hasSize(1);
        assertThat(serviceCallHint.getParticipants().iterator().next().getName().toString())
                .isEqualTo(name);
    }

    @Test
    public void testRecentViewHint_serviceToApp() {
        final String viewText = "text";
        final String viewDesc = "description";
        final String viewId = "viewId";
        final Rect bounds = new Rect(1, 2, 3, 4);
        final String resourceId = "resourceId";
        final long lastUpdated = 12345L;
        final String locusId = "locusId";
        final ComponentName componentName = new ComponentName("packageName", "activityName");

        CapturedText serviceText =
                new CapturedText.Builder()
                        .setViewNodeText(viewText)
                        .setViewNodeDescription(viewDesc)
                        .setViewId(viewId)
                        .setViewNodeBoundingBox(bounds)
                        .setResourceId(resourceId)
                        .setViewNodeLastUpdated(Instant.ofEpochMilli(lastUpdated))
                        .build();
        RecentViewHint serviceHint =
                new RecentViewHint.Builder()
                        .addCapturedText(serviceText)
                        .setLocusId(locusId)
                        .setSourceAppActivityComponentName(componentName)
                        .build();

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);

        assertThat(appHint).isInstanceOf(android.app.personalcontext.hint.RecentViewHint.class);
        android.app.personalcontext.hint.RecentViewHint appRecentHint =
                (android.app.personalcontext.hint.RecentViewHint) appHint;
        assertThat(appRecentHint.getLocusId()).isEqualTo(locusId);
        assertThat(appRecentHint.getSourceAppActivityComponentName()).isEqualTo(componentName);
        assertThat(appRecentHint.getCapturedTexts()).hasSize(1);
        android.app.personalcontext.hint.CapturedText appText =
                appRecentHint.getCapturedTexts().get(0);
        assertThat(appText.getViewNodeText()).isEqualTo(viewText);
        assertThat(appText.getViewNodeDescription()).isEqualTo(viewDesc);
    }

    @Test
    public void testRecentViewHint_appToService() {
        final String viewText = "text";
        final String viewDesc = "description";
        final String viewId = "viewId";
        final Rect bounds = new Rect(1, 2, 3, 4);
        final String resourceId = "resourceId";
        final long lastUpdated = 12345L;
        final String locusId = "locusId";
        final ComponentName componentName = new ComponentName("packageName", "activityName");

        android.app.personalcontext.hint.CapturedText appText =
                new android.app.personalcontext.hint.CapturedText.Builder()
                        .setViewNodeText(viewText)
                        .setViewNodeDescription(viewDesc)
                        .setViewId(viewId)
                        .setViewNodeBoundingBox(bounds)
                        .setResourceId(resourceId)
                        .setViewNodeLastUpdated(Instant.ofEpochMilli(lastUpdated))
                        .build();
        android.app.personalcontext.hint.RecentViewHint appHint =
                new android.app.personalcontext.hint.RecentViewHint.Builder()
                        .addCapturedText(appText)
                        .setLocusId(locusId)
                        .setSourceAppActivityComponentName(componentName)
                        .build();

        ContextHint serviceHint =
                HintConversionUtils.toService(appHint);

        assertThat(serviceHint).isInstanceOf(RecentViewHint.class);
        RecentViewHint serviceRecentHint =
                (RecentViewHint) serviceHint;
        assertThat(serviceRecentHint.getLocusId()).isEqualTo(locusId);
        assertThat(serviceRecentHint.getSourceAppActivityComponentName()).isEqualTo(componentName);
        assertThat(serviceRecentHint.getCapturedTexts()).hasSize(1);
        CapturedText serviceText =
                serviceRecentHint.getCapturedTexts().get(0);
        assertThat(serviceText.getViewNodeText()).isEqualTo(viewText);
        assertThat(serviceText.getViewNodeDescription()).isEqualTo(viewDesc);
    }

    @Test
    public void testUserInputHint_serviceToApp() {
        final String text = "text";
        final Rect bounds = new Rect(1, 2, 3, 4);
        final int field = 1;
        final int source = 1;
        final ComponentName componentName = new ComponentName("packageName", "activityName");

        UserInputText serviceText =
                new UserInputText(text, bounds, field, source);
        UserInputHint serviceHint =
                new UserInputHint.Builder(serviceText)
                        .setSourceAppActivityComponentName(componentName)
                        .build();

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);

        assertThat(appHint).isInstanceOf(android.app.personalcontext.hint.UserInputHint.class);
        android.app.personalcontext.hint.UserInputHint appInputHint =
                (android.app.personalcontext.hint.UserInputHint) appHint;
        assertThat(appInputHint.getSourceAppActivityComponentName()).isEqualTo(componentName);
        assertThat(appInputHint.getUserInputText().getText()).isEqualTo(text);
        assertThat(appInputHint.getUserInputText().getFieldType()).isEqualTo(field);
        assertThat(appInputHint.getUserInputText().getUserInputTextSource()).isEqualTo(source);
    }

    @Test
    public void testUserInputHint_appToService() {
        final String text = "text";
        final Rect bounds = new Rect(1, 2, 3, 4);
        final int field = 1;
        final int source = 1;
        final ComponentName componentName = new ComponentName("packageName", "activityName");

        android.app.personalcontext.hint.UserInputText appText =
                new android.app.personalcontext.hint.UserInputText(
                        text, bounds, field, source);
        android.app.personalcontext.hint.UserInputHint appHint =
                new android.app.personalcontext.hint.UserInputHint.Builder(appText)
                        .setSourceAppActivityComponentName(componentName)
                        .build();

        ContextHint serviceHint =
                HintConversionUtils.toService(appHint);

        assertThat(serviceHint).isInstanceOf(UserInputHint.class);
        UserInputHint serviceInputHint =
                (UserInputHint) serviceHint;
        assertThat(serviceInputHint.getSourceAppActivityComponentName()).isEqualTo(componentName);
        assertThat(serviceInputHint.getUserInputText().getText()).isEqualTo(text);
        assertThat(serviceInputHint.getUserInputText().getFieldType()).isEqualTo(field);
        assertThat(serviceInputHint.getUserInputText().getUserInputTextSource()).isEqualTo(source);
    }

    @Test
    public void testNotificationHint_serviceToApp() {
        final String pkg = "pkg";
        final String opPkg = "opPkg";
        final String tag = "tag";
        final String channelId = "channel";
        final String channelName = "name";

        StatusBarNotification sbn =
                new StatusBarNotification(
                        pkg, opPkg, 0, tag, 0, 0, new Notification(), UserHandle.CURRENT, null, 0);
        NotificationDetails details = new NotificationDetails(sbn);
        NotificationEvent.NotificationEnqueuedEvent serviceEvent =
                new NotificationEvent.NotificationEnqueuedEvent(
                        details,
                        new NotificationChannel(channelId, channelName, 3),
                        new NotificationListenerService.RankingMap(
                                new NotificationListenerService.Ranking[0]));
        NotificationHint serviceHint =
                new NotificationHint.Builder(serviceEvent).build();

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);

        assertThat(appHint).isInstanceOf(android.app.personalcontext.hint.NotificationHint.class);
        android.app.personalcontext.hint.NotificationHint appNotificationHint =
                (android.app.personalcontext.hint.NotificationHint) appHint;
        android.app.personalcontext.hint.NotificationEvent appEvent =
                appNotificationHint.getNotificationEvent();
        assertThat(appEvent.getEventType()).isEqualTo(1);
        assertThat(appEvent.getNotificationDetails().getPackageName()).isEqualTo(pkg);
    }

    @Test
    public void testInsightReferenceHint_serviceToApp() {
        ContextInsight insight = new BundleInsight.Builder().setDataBundle(new Bundle()).build();
        InsightReferenceHint serviceHint =
                new InsightReferenceHint(insight);

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);

        assertThat(appHint)
                .isInstanceOf(android.app.personalcontext.hint.InsightReferenceHint.class);
        android.app.personalcontext.hint.InsightReferenceHint appInsightHint =
                (android.app.personalcontext.hint.InsightReferenceHint) appHint;
        assertThat(appInsightHint.getInsightId()).isEqualTo(insight.getInsightId());
    }

    @Test
    public void testInsightReferenceHint_appToService() {
        android.app.personalcontext.insight.ContextInsight insight =
                new android.app.personalcontext.insight.BundleInsight.Builder()
                        .setDataBundle(new Bundle()).build();
        android.app.personalcontext.hint.InsightReferenceHint appHint =
                new android.app.personalcontext.hint.InsightReferenceHint(insight);

        ContextHint serviceHint =
                HintConversionUtils.toService(appHint);

        assertThat(serviceHint).isInstanceOf(InsightReferenceHint.class);
        InsightReferenceHint serviceInsightHint =
                (InsightReferenceHint) serviceHint;
        assertThat(serviceInsightHint.getInsightId()).isEqualTo(insight.getInsightId());
    }

    @Test
    public void testHintInvalidationHint_serviceToApp() {
        final UUID hintId = UUID.randomUUID();
        HintInvalidationHint serviceHint =
                new HintInvalidationHint.Builder(hintId).build();

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);

        assertThat(appHint)
                .isInstanceOf(android.app.personalcontext.hint.HintInvalidationHint.class);
        android.app.personalcontext.hint.HintInvalidationHint appInvalidationHint =
                (android.app.personalcontext.hint.HintInvalidationHint) appHint;
        assertThat(appInvalidationHint.getInvalidatedHintId()).isEqualTo(hintId);
    }

    @Test
    public void testHintInvalidationHint_appToService() {
        final UUID hintId = UUID.randomUUID();
        android.app.personalcontext.hint.HintInvalidationHint appHint =
                new android.app.personalcontext.hint.HintInvalidationHint.Builder(hintId).build();

        android.service.personalcontext.hint.ContextHint serviceHint =
                HintConversionUtils.toService(appHint);

        assertThat(serviceHint).isInstanceOf(HintInvalidationHint.class);
        android.service.personalcontext.hint.HintInvalidationHint serviceInvalidationHint =
                (android.service.personalcontext.hint.HintInvalidationHint) serviceHint;
        assertThat(serviceInvalidationHint.getInvalidatedHintId()).isEqualTo(hintId);
    }

    @Test
    public void testAttributionHint_serviceToApp() {
        ContextInsight insight = new BundleInsight.Builder().setDataBundle(new Bundle()).build();
        android.service.personalcontext.hint.AttributionHint serviceHint =
                new android.service.personalcontext.hint.AttributionHint(insight);

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);

        assertThat(appHint).isInstanceOf(android.app.personalcontext.hint.AttributionHint.class);
        android.app.personalcontext.hint.AttributionHint appAttrHint =
                (android.app.personalcontext.hint.AttributionHint) appHint;
        assertThat(appAttrHint.getInsight().toBundle()).isNotNull();
    }

    @Test
    public void testAttributionHint_appToService() {
        android.app.personalcontext.insight.ContextInsight appInsight =
                new android.app.personalcontext.insight.BundleInsight.Builder()
                        .setDataBundle(new Bundle()).build();
        android.app.personalcontext.hint.AttributionHint appHint =
                new android.app.personalcontext.hint.AttributionHint(appInsight);

        android.service.personalcontext.hint.ContextHint serviceHint =
                HintConversionUtils.toService(appHint);

        assertThat(serviceHint).isInstanceOf(AttributionHint.class);
        android.service.personalcontext.hint.AttributionHint serviceAttrHint =
                (android.service.personalcontext.hint.AttributionHint) serviceHint;
        assertThat(serviceAttrHint.getInsight().toBundle()).isNotNull();
    }

    @Test
    public void testCompatBundle_preservesStatusBarNotification() {
        StatusBarNotification sbn =
                new StatusBarNotification(
                        "pkg",
                        "opPkg",
                        0,
                        "tag",
                        0,
                        0,
                        new Notification(),
                        UserHandle.CURRENT,
                        null,
                        0);
        NotificationEvent.NotificationEnqueuedEvent serviceEvent =
                new NotificationEvent.NotificationEnqueuedEvent(
                        sbn,
                        new NotificationChannel("id", "name", 3),
                        new NotificationListenerService.RankingMap(
                                new NotificationListenerService.Ranking[0]));
        Bundle bundle = serviceEvent.createCompatBundle();
        assertThat(bundle.containsKey("key_status_bar_notification")).isTrue();
        StatusBarNotification result =
                NotificationEvent.NotificationEnqueuedEvent
                        .getStatusBarNotificationFromCompatBundle(bundle);
        assertThat(result).isNotNull();
    }

    @Test
    public void testNotificationHint_roundTrip_preservesStatusBarNotification() {
        final String pkg = "pkg";
        final String opPkg = "opPkg";
        final String tag = "tag";
        final String channelId = "channel";
        final String channelName = "name";

        StatusBarNotification sbn =
                new StatusBarNotification(
                        pkg,
                        opPkg,
                        0,
                        tag,
                        0,
                        0,
                        new Notification(),
                        UserHandle.CURRENT,
                        null,
                        0);
        NotificationEvent.NotificationEnqueuedEvent serviceEvent =
                new NotificationEvent.NotificationEnqueuedEvent(
                        sbn,
                        new NotificationChannel(channelId, channelName, 3),
                        new NotificationListenerService.RankingMap(
                                new NotificationListenerService.Ranking[0]));
        NotificationHint serviceHint =
                new NotificationHint.Builder(serviceEvent).build();

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);
        assertThat(appHint).isInstanceOf(android.app.personalcontext.hint.NotificationHint.class);
        android.app.personalcontext.hint.NotificationHint appNotificationHint =
                (android.app.personalcontext.hint.NotificationHint) appHint;

        ContextHint resultServiceHint =
                HintConversionUtils.toService(appNotificationHint);
        assertThat(resultServiceHint).isInstanceOf(NotificationHint.class);
        NotificationHint resultNotificationHint = (NotificationHint) resultServiceHint;
        NotificationEvent resultEvent = resultNotificationHint.getNotificationEvent();
        assertThat(resultEvent).isInstanceOf(NotificationEvent.NotificationEnqueuedEvent.class);
        NotificationEvent.NotificationEnqueuedEvent resultEnqueuedEvent =
                (NotificationEvent.NotificationEnqueuedEvent) resultEvent;

        assertThat(resultEnqueuedEvent.getStatusBarNotification()).isNotNull();
        assertThat(resultEnqueuedEvent.getStatusBarNotification().getPackageName()).isEqualTo(pkg);
    }

    @Test
    public void testAutofillInlineRequestHint_roundTrip_preservesFillEventHistory() {
        final int sessionId = 42;
        final int taskId = 100;
        final Instant timestamp = Instant.ofEpochMilli(123456789L);
        final ComponentName componentName = new ComponentName("pkg", "cls");
        final AutofillId focusedId = new AutofillId(1);
        final AutofillValue autofillValue = AutofillValue.forText("value");
        final android.widget.inline.InlinePresentationSpec spec =
                new android.widget.inline.InlinePresentationSpec.Builder(
                        new android.util.Size(100, 100), new android.util.Size(100, 100))
                        .build();
        final InlineSuggestionsRequest inlineReq =
                new InlineSuggestionsRequest.Builder(java.util.List.of(spec)).build();
        final android.service.personalcontext.hint.autofill.AugmentedAutofillProxy serviceProxy =
                mock(android.service.personalcontext.hint.autofill.AugmentedAutofillProxy.class);
        when(serviceProxy.asBinder()).thenReturn(new android.os.Binder());
        final FillEventHistory mockHistory = mock(FillEventHistory.class);

        android.service.personalcontext.hint.AutofillInlineRequestHint serviceHint =
                new android.service.personalcontext.hint.AutofillInlineRequestHint.Builder(
                        sessionId,
                        taskId,
                        timestamp,
                        componentName,
                        focusedId,
                        autofillValue,
                        inlineReq,
                        serviceProxy)
                        .setFillEventHistory(mockHistory)
                        .build();

        android.app.personalcontext.hint.ContextHint appHint =
                HintConversionUtils.toApp(serviceHint);
        assertThat(appHint)
                .isInstanceOf(android.app.personalcontext.hint.AutofillInlineRequestHint.class);
        android.app.personalcontext.hint.AutofillInlineRequestHint appAutofillHint =
                (android.app.personalcontext.hint.AutofillInlineRequestHint) appHint;

        ContextHint resultServiceHint =
                HintConversionUtils.toService(appAutofillHint);
        assertThat(resultServiceHint)
                .isInstanceOf(android.service.personalcontext.hint.AutofillInlineRequestHint.class);
        android.service.personalcontext.hint.AutofillInlineRequestHint resultAutofillHint =
                (android.service.personalcontext.hint.AutofillInlineRequestHint) resultServiceHint;

        assertThat(resultAutofillHint.getFillEventHistory()).isNotNull();
    }

    @Test
    public void testCapturedText_roundTrip_preservesLastSeenNull() {
        android.app.personalcontext.hint.CapturedText appText =
                new android.app.personalcontext.hint.CapturedText.Builder()
                        .setViewNodeText("text")
                        .setViewNodeDescription("desc")
                        .setViewId("id")
                        .setViewNodeBoundingBox(new Rect())
                        .setResourceId("resource")
                        .setViewNodeLastUpdated(Instant.ofEpochMilli(12345L))
                        .setViewNodeLastSeen(null)
                        .build();

        android.service.personalcontext.hint.CapturedText serviceText =
                HintConversionUtils.toService(appText);
        assertThat(serviceText.getViewNodeLastSeen()).isNull();

        android.app.personalcontext.hint.CapturedText roundTripText =
                HintConversionUtils.toApp(serviceText);
        assertThat(roundTripText.getViewNodeLastSeen()).isNull();
        assertThat(roundTripText.getViewNodeLastUpdated()).isEqualTo(Instant.ofEpochMilli(12345L));
    }

    @Test
    public void testCapturedText_roundTrip_preservesLastSeenNonNull() {
        Instant lastSeen = Instant.ofEpochMilli(67890L);
        android.app.personalcontext.hint.CapturedText appText =
                new android.app.personalcontext.hint.CapturedText.Builder()
                        .setViewNodeText("text")
                        .setViewNodeDescription("desc")
                        .setViewId("id")
                        .setViewNodeBoundingBox(new Rect())
                        .setResourceId("resource")
                        .setViewNodeLastUpdated(Instant.ofEpochMilli(12345L))
                        .setViewNodeLastSeen(lastSeen)
                        .build();

        android.service.personalcontext.hint.CapturedText serviceText =
                HintConversionUtils.toService(appText);
        assertThat(serviceText.getViewNodeLastSeen()).isEqualTo(lastSeen);

        android.app.personalcontext.hint.CapturedText roundTripText =
                HintConversionUtils.toApp(serviceText);
        assertThat(roundTripText.getViewNodeLastSeen()).isEqualTo(lastSeen);
        assertThat(roundTripText.getViewNodeLastUpdated()).isEqualTo(Instant.ofEpochMilli(12345L));
    }

    @Test
    public void testConversationData_roundTrip_preservesTimestamps() {
        Instant start = Instant.ofEpochMilli(100L);
        Instant end = Instant.ofEpochMilli(200L);
        android.app.personalcontext.hint.ConversationData appData =
                new android.app.personalcontext.hint.ConversationData(
                        null,
                        start,
                        end,
                        new ComponentName("pkg", "cls"),
                        null,
                        "input",
                        "title",
                        false,
                        false,
                        false,
                        java.util.List.of());

        android.service.personalcontext.hint.ConversationData serviceData =
                HintConversionUtils.toService(appData);
        assertThat(serviceData.getProcessingStartTimestamp()).isEqualTo(start);
        assertThat(serviceData.getProcessingEndTimestamp()).isEqualTo(end);

        android.app.personalcontext.hint.ConversationData roundTripData =
                HintConversionUtils.toApp(serviceData);
        assertThat(roundTripData.getProcessingStartTimestamp()).isEqualTo(start);
        assertThat(roundTripData.getProcessingEndTimestamp()).isEqualTo(end);
    }

    @Test
    public void testChatMessageData_roundTrip_preservesReferenceTime() {
        Instant refTime = Instant.ofEpochMilli(500L);
        android.app.personalcontext.hint.ChatMessageData appMessage =
                new android.app.personalcontext.hint.ChatMessageData.Builder()
                        .setText("hello")
                        .setAuthor("me")
                        .setReferenceTime(refTime)
                        .setOutgoingMessage(true)
                        .build();

        android.service.personalcontext.hint.ChatMessageData serviceMessage =
                HintConversionUtils.toService(appMessage);
        assertThat(serviceMessage.getReferenceTime()).isEqualTo(refTime);

        android.app.personalcontext.hint.ChatMessageData roundTripMessage =
                HintConversionUtils.toApp(serviceMessage);
        assertThat(roundTripMessage.getReferenceTime()).isEqualTo(refTime);
    }
}
