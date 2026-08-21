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

package android.service.personalcontext;

import static android.service.personalcontext.insight.interaction.InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.service.personalcontext.insight.DisplayInsight;
import android.service.personalcontext.insight.InsightConversionUtils;
import android.service.personalcontext.insight.InsightDisplayDetails;
import android.service.personalcontext.insight.PromptInsight;
import android.service.personalcontext.insight.PromptRequest;
import android.service.personalcontext.insight.PromptResponse;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class PersonalContextManagerTest {
    private static final String APP_TITLE = "app title";
    private static final String APP_CONTENT_DESCRIPTION = "app content description";
    private static final int PROMPT_COUNT = 3;

    @Test
    public void testRespondToPrompt() {
        final Context context = mock(Context.class);
        final IPersonalContextManager service = mock(IPersonalContextManager.class);
        final PersonalContextManager manager = new PersonalContextManager(context, service);

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .build();

        final PendingIntent pendingIntent = PendingIntent.getBroadcast(
                InstrumentationRegistry.getTargetContext(), 0,
                new Intent(), PendingIntent.FLAG_IMMUTABLE);

        final PromptInsight promptInsight = new PromptInsight.Builder(displayDetails)
                .setCount(7)
                .setPromptIntent(pendingIntent)
                .build();

        final List<Integer> receivedCodes = new ArrayList<>();
        final List<Bundle> receivedBundles = new ArrayList<>();
        final ResultReceiver resultReceiver = new ResultReceiver(null) {
            @Override
            public void send(int resultCode, Bundle resultData) {
                receivedCodes.add(resultCode);
                receivedBundles.add(resultData);
            }
        };

        final PromptRequest promptRequest = new PromptRequest(promptInsight, resultReceiver);
        final DisplayInsight resultInsight = new DisplayInsight.Builder(displayDetails).build();
        final PromptResponse promptResponse = new PromptResponse(promptRequest, resultInsight);

        manager.respondToPrompt(promptResponse);

        assertThat(receivedCodes).containsExactly(0);
        assertThat(receivedBundles).hasSize(1);
        final Bundle receivedBundle = receivedBundles.get(0);
        receivedBundle.setClassLoader(
                android.app.personalcontext.insight.ContextInsightWrapper.class.getClassLoader());
        final android.app.personalcontext.insight.ContextInsightWrapper wrapper =
                receivedBundle.getParcelable(
                        android.app.personalcontext.PersonalContextManager
                                .EXTRA_PROMPT_CHOSEN_INSIGHT,
                        android.app.personalcontext.insight.ContextInsightWrapper.class);
        assertThat(wrapper).isNotNull();
        assertThat(wrapper.getContextInsight())
                .isEqualTo(InsightConversionUtils.toApp(resultInsight));
    }

    @Test
    public void testRespondToPrompt_nullInsight() {
        final Context context = mock(Context.class);
        final IPersonalContextManager service = mock(IPersonalContextManager.class);
        final PersonalContextManager manager = new PersonalContextManager(context, service);

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .build();

        final PendingIntent pendingIntent = PendingIntent.getBroadcast(
                InstrumentationRegistry.getTargetContext(), 0,
                new Intent(), PendingIntent.FLAG_IMMUTABLE);

        final PromptInsight promptInsight = new PromptInsight.Builder(displayDetails)
                .setCount(7)
                .setPromptIntent(pendingIntent)
                .build();

        final List<Integer> receivedCodes = new ArrayList<>();
        final List<Bundle> receivedBundles = new ArrayList<>();
        final ResultReceiver resultReceiver = new ResultReceiver(null) {
            @Override
            public void send(int resultCode, Bundle resultData) {
                receivedCodes.add(resultCode);
                receivedBundles.add(resultData);
            }
        };

        final PromptRequest promptRequest = new PromptRequest(promptInsight, resultReceiver);
        final PromptResponse promptResponse = new PromptResponse(promptRequest, null);

        manager.respondToPrompt(promptResponse);

        assertThat(receivedCodes).containsExactly(0);
        assertThat(receivedBundles).hasSize(1);
        final Bundle receivedBundle = receivedBundles.get(0);
        assertThat(
                        receivedBundle.getParcelable(
                                android.app.personalcontext.PersonalContextManager
                                        .EXTRA_PROMPT_CHOSEN_INSIGHT,
                                android.app.personalcontext.insight.ContextInsightWrapper.class))
                .isNull();
    }

    @Test
    public void testAppPersonalContextManager_respondToPrompt_sendsAppInsight() {
        final Context context = mock(Context.class);
        final android.app.personalcontext.IPersonalContextManager service =
                mock(android.app.personalcontext.IPersonalContextManager.class);
        final android.app.personalcontext.PersonalContextManager appManager =
                new android.app.personalcontext.PersonalContextManager(context, service);

        final android.app.personalcontext.insight.InsightDisplayDetails appDisplayDetails =
                new android.app.personalcontext.insight.InsightDisplayDetails.Builder(APP_TITLE)
                        .setContentDescription(APP_CONTENT_DESCRIPTION)
                        .build();

        final PendingIntent pendingIntent =
                PendingIntent.getBroadcast(
                        InstrumentationRegistry.getTargetContext(),
                        0,
                        new Intent(),
                        PendingIntent.FLAG_IMMUTABLE);

        final android.app.personalcontext.insight.PromptInsight appPromptInsight =
                new android.app.personalcontext.insight.PromptInsight.Builder(appDisplayDetails)
                        .setCount(PROMPT_COUNT)
                        .setPromptIntent(pendingIntent)
                        .build();

        final List<Integer> receivedCodes = new ArrayList<>();
        final List<Bundle> receivedBundles = new ArrayList<>();
        final ResultReceiver resultReceiver =
                new ResultReceiver(null) {
                    @Override
                    public void send(int resultCode, Bundle resultData) {
                        receivedCodes.add(resultCode);
                        receivedBundles.add(resultData);
                    }
                };

        final android.app.personalcontext.insight.PromptRequest appRequest =
                new android.app.personalcontext.insight.PromptRequest(
                        appPromptInsight, resultReceiver);
        final android.app.personalcontext.insight.DisplayInsight appResultInsight =
                new android.app.personalcontext.insight.DisplayInsight.Builder(appDisplayDetails)
                        .build();
        final android.app.personalcontext.insight.PromptResponse appResponse =
                new android.app.personalcontext.insight.PromptResponse(
                        appRequest, appResultInsight);

        appManager.respondToPrompt(appResponse);

        assertThat(receivedCodes).containsExactly(0);
        assertThat(receivedBundles).hasSize(1);
        final Bundle receivedBundle = receivedBundles.get(0);
        receivedBundle.setClassLoader(
                android.app.personalcontext.insight.ContextInsightWrapper.class.getClassLoader());

        final android.app.personalcontext.insight.ContextInsightWrapper appWrapper =
                receivedBundle.getParcelable(
                        android.app.personalcontext.PersonalContextManager
                                .EXTRA_PROMPT_CHOSEN_INSIGHT,
                        android.app.personalcontext.insight.ContextInsightWrapper.class);
        assertThat(appWrapper).isNotNull();
        assertThat(appWrapper.getContextInsight())
                .isInstanceOf(android.app.personalcontext.insight.DisplayInsight.class);

        final android.app.personalcontext.insight.DisplayInsight appDisplayInsight =
                (android.app.personalcontext.insight.DisplayInsight) appWrapper.getContextInsight();
        assertThat(appDisplayInsight.getDetails().getTitle().toString())
                .isEqualTo(APP_TITLE);
        assertThat(appDisplayInsight.getDetails().getContentDescription().toString())
                .isEqualTo(APP_CONTENT_DESCRIPTION);
    }

    @Test
    public void testAppPersonalContextManager_respondToPrompt_nullInsight() {
        final Context context = mock(Context.class);
        final android.app.personalcontext.IPersonalContextManager service =
                mock(android.app.personalcontext.IPersonalContextManager.class);
        final android.app.personalcontext.PersonalContextManager appManager =
                new android.app.personalcontext.PersonalContextManager(context, service);

        final android.app.personalcontext.insight.InsightDisplayDetails appDisplayDetails =
                new android.app.personalcontext.insight.InsightDisplayDetails.Builder(APP_TITLE)
                        .setContentDescription(APP_CONTENT_DESCRIPTION)
                        .build();

        final PendingIntent pendingIntent =
                PendingIntent.getBroadcast(
                        InstrumentationRegistry.getTargetContext(),
                        0,
                        new Intent(),
                        PendingIntent.FLAG_IMMUTABLE);

        final android.app.personalcontext.insight.PromptInsight appPromptInsight =
                new android.app.personalcontext.insight.PromptInsight.Builder(appDisplayDetails)
                        .setCount(PROMPT_COUNT)
                        .setPromptIntent(pendingIntent)
                        .build();

        final List<Integer> receivedCodes = new ArrayList<>();
        final List<Bundle> receivedBundles = new ArrayList<>();
        final ResultReceiver resultReceiver =
                new ResultReceiver(null) {
                    @Override
                    public void send(int resultCode, Bundle resultData) {
                        receivedCodes.add(resultCode);
                        receivedBundles.add(resultData);
                    }
                };

        final android.app.personalcontext.insight.PromptRequest appRequest =
                new android.app.personalcontext.insight.PromptRequest(
                        appPromptInsight, resultReceiver);
        final android.app.personalcontext.insight.PromptResponse appResponse =
                new android.app.personalcontext.insight.PromptResponse(appRequest, null);

        appManager.respondToPrompt(appResponse);

        assertThat(receivedCodes).containsExactly(0);
        assertThat(receivedBundles).hasSize(1);
        final Bundle receivedBundle = receivedBundles.get(0);
        assertThat(
                        receivedBundle.getParcelable(
                                android.app.personalcontext.PersonalContextManager
                                        .EXTRA_PROMPT_CHOSEN_INSIGHT,
                                android.app.personalcontext.insight.ContextInsightWrapper.class))
                .isNull();
    }

    @Test
    public void testGetEnabledUnderstanders() throws Exception {
        final Context context = mock(Context.class);
        final IPersonalContextManager service = mock(IPersonalContextManager.class);
        final PersonalContextManager manager = new PersonalContextManager(context, service);
        final ComponentName comp = new ComponentName("test.pkg", "TestUnderstander");
        when(service.getEnabledUnderstanders(any())).thenReturn(List.of(comp));

        final List<ComponentName> result = manager.getEnabledUnderstanders();

        assertThat(result).containsExactly(comp);
        verify(service).getEnabledUnderstanders(any());
    }

    @Test
    public void testGetEnabledUnderstanders_onRemoteException_rethrowsFromSystemServer()
            throws Exception {
        final Context context = mock(Context.class);
        final IPersonalContextManager service = mock(IPersonalContextManager.class);
        final PersonalContextManager manager = new PersonalContextManager(context, service);

        when(service.getEnabledUnderstanders(any()))
                .thenThrow(new RemoteException("Simulated Binder IPC Failure"));

        assertThrows(RuntimeException.class, () -> manager.getEnabledUnderstanders());
        verify(service).getEnabledUnderstanders(any());
    }

    @Test
    public void testReportInsightEvent_withParentInsight() throws Exception {
        final Context context = mock(Context.class);
        when(context.getPackageName()).thenReturn("test.package");
        when(context.getUser()).thenReturn(android.os.UserHandle.of(10));
        final IPersonalContextManager service = mock(IPersonalContextManager.class);
        final PersonalContextManager manager = new PersonalContextManager(context, service);

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title").build();
        final DisplayInsight parentInsight = new DisplayInsight(displayDetails, null);
        final DisplayInsight childInsight = new DisplayInsight(displayDetails, null);

        manager.reportInsightEvent(
                parentInsight, childInsight,
                EVENT_USER_ATTRIBUTION_REQUESTED);

        verify(service).reportEvent(
                any(PersonalContextManagerMetadata.class),
                argThat(
                        wrapper -> wrapper != null
                                && wrapper.getContextInsight().equals(parentInsight)),
                argThat(
                        event -> event != null && event.getContextInsight().equals(childInsight)
                                && event.getEventType()
                                        == EVENT_USER_ATTRIBUTION_REQUESTED));
    }

    @Test
    public void testReportInsightEvent_singleInsight() throws Exception {
        final Context context = mock(Context.class);
        when(context.getPackageName()).thenReturn("test.package");
        when(context.getUser()).thenReturn(android.os.UserHandle.of(10));
        final IPersonalContextManager service = mock(IPersonalContextManager.class);
        final PersonalContextManager manager = new PersonalContextManager(context, service);

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title").build();
        final DisplayInsight insight = new DisplayInsight.Builder(displayDetails).build();

        manager.reportInsightEvent(
                insight,
                EVENT_USER_ATTRIBUTION_REQUESTED);

        verify(service).reportEvent(
                any(PersonalContextManagerMetadata.class),
                eq(null),
                argThat(
                        event -> event != null && event.getContextInsight().equals(insight)
                                && event.getEventType()
                                        == EVENT_USER_ATTRIBUTION_REQUESTED));
    }
}
