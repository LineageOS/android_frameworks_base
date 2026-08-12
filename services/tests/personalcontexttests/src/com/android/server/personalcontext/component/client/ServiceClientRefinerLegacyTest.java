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

package com.android.server.personalcontext.component.client;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.personalcontext.IOpCallback;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ServiceInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.ParcelUuid;
import android.os.UserHandle;
import android.os.test.FakePermissionEnforcer;
import android.permission.PermissionManager;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.NoResultInsight;
import android.service.personalcontext.insight.PublishedContextInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.service.personalcontext.refiner.IGetFilterCallback;
import android.service.personalcontext.refiner.IRefinerLegacy;
import android.testing.TestableContext;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.OperatingModeProvider;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.Executor;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ServiceClientRefinerLegacyTest {
    private static final String TEST_PACKAGE_NAME = "com.test.package";

    @Rule
    public final TestableContext mContext = new TestableContext(getInstrumentation().getContext());

    @Mock private UserHandle mUserHandle;
    @Mock private PermissionManager mPermissionManager;
    @Mock private Handler mHandler;
    @Mock private AccessController mAccessController;
    @Mock private OperatingModeProvider mOperatingModeProvider;

    private final FakeExecutor mFakeExecutor = new FakeExecutor();

    private ServiceClientRefinerLegacy mServiceClientRefinerLegacy;
    private TestIRefinerLegacy mIRefinerLegacy;
    private FakePermissionEnforcer mFakePermissionEnforcer;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        when(mOperatingModeProvider.filterAccessFlags(anyInt())).thenAnswer(
                invocation -> invocation.getArgument(0)
        );

        mFakePermissionEnforcer = new FakePermissionEnforcer();
        mIRefinerLegacy = new TestIRefinerLegacy();

        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS);
        mContext.addMockSystemService(Context.PERMISSION_ENFORCER_SERVICE, mFakePermissionEnforcer);
        mContext.addMockSystemService(PermissionManager.class, mPermissionManager);

        // Add mock service for bindServiceAsUser call.
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "baz";
        mContext.addMockService(
                new ComponentName(serviceInfo.packageName, serviceInfo.name),
                mIRefinerLegacy.asBinder());

        mServiceClientRefinerLegacy =
                new ServiceClientRefinerLegacy(
                        mContext,
                        mAccessController,
                        UUID.randomUUID(),
                        serviceInfo,
                        mUserHandle,
                        mFakeExecutor,
                        mHandler,
                        mOperatingModeProvider);
        mFakeExecutor.runAll();
    }

    @Test
    public void testHandleEvent() throws Exception {
        mServiceClientRefinerLegacy.onStarted(mIRefinerLegacy);
        mFakeExecutor.runAll();

        ContextInsight serviceInsight = new NoResultInsight.Builder().build();
        InsightEvent serviceEvent =
                new InsightEvent(InsightEvent.EVENT_USER_TAP, serviceInsight, 1000L);

        mServiceClientRefinerLegacy.handleEvent("packageName", serviceEvent);
        mFakeExecutor.runAll();

        assertThat(mIRefinerLegacy.mEventReceived).isNotNull();
        assertThat(mIRefinerLegacy.mEventReceived.getEventType())
                .isEqualTo(InsightEvent.EVENT_USER_TAP);
        assertThat(mIRefinerLegacy.mEventReceived.getTimestamp()).isEqualTo(1000L);
    }

    @Test
    public void testHandleFeedback() throws Exception {
        mServiceClientRefinerLegacy.onStarted(mIRefinerLegacy);
        mFakeExecutor.runAll();

        ContextInsight serviceInsight = new NoResultInsight.Builder().build();
        PublishedContextInsight publishedInsight =
                new PublishedContextInsight(serviceInsight, UUID.randomUUID());
        Bundle feedback = new Bundle();
        feedback.putString("key", "value");

        mServiceClientRefinerLegacy.handleFeedback(publishedInsight, feedback);
        mFakeExecutor.runAll();

        assertThat(mIRefinerLegacy.mInsightReceived).isNotNull();
        assertThat(
                mIRefinerLegacy.mInsightReceived
                        .getPublishedContextInsight()
                        .getInsight()
                        .getInsightId())
                .isEqualTo(serviceInsight.getInsightId());
        assertThat(mIRefinerLegacy.mFeedbackReceived).isNotNull();
        assertThat(mIRefinerLegacy.mFeedbackReceived.getString("key")).isEqualTo("value");
    }

    private static final class FakeExecutor implements Executor {
        private final Queue<Runnable> mQueue = new ArrayDeque<>();

        @Override
        public void execute(Runnable command) {
            mQueue.add(command);
        }

        public void runAll() {
            while (!mQueue.isEmpty()) {
                mQueue.remove().run();
            }
        }
    }

    private static class TestIRefinerLegacy extends IRefinerLegacy.Stub {
        android.app.personalcontext.insight.interaction.InsightEvent mEventReceived;
        android.app.personalcontext.insight.PublishedContextInsightWrapper mInsightReceived;
        Bundle mFeedbackReceived;

        @Override
        public void refine(
                ParcelUuid componentId,
                List<android.app.personalcontext.hint.PublishedContextHintWrapper> inputHints,
                android.service.personalcontext.refiner.IRefineCallbackLegacy callback,
                IOpCallback opCallback) {}

        @Override
        public void getFilter(
                ParcelUuid componentId, IGetFilterCallback callback, IOpCallback opCallback) {}

        @Override
        public void handleEvent(
                ParcelUuid componentId,
                String packageName,
                android.app.personalcontext.insight.interaction.InsightEvent event,
                IOpCallback opCallback) {
            mEventReceived = event;
            try {
                opCallback.signalCompletion();
            } catch (Exception e) { }
        }

        @Override
        public void handleFeedback(
                ParcelUuid componentId,
                android.app.personalcontext.insight.PublishedContextInsightWrapper insight,
                Bundle feedback,
                IOpCallback opCallback) {
            mInsightReceived = insight;
            mFeedbackReceived = feedback;
            try {
                opCallback.signalCompletion();
            } catch (Exception e) { }
        }
    }
}
