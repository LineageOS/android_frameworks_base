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

package android.service.personalcontext.understander;
import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.app.personalcontext.IOpCallback;
import android.app.personalcontext.testutil.FakeExecutor;
import android.content.Context;
import android.os.Bundle;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHintTestUtils;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.hint.HintFilter;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.hint.PublishedContextHintWrapper;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.PublishedContextInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.service.personalcontext.refiner.IRefineCallbackLegacy;
import android.service.personalcontext.refiner.IRefinerLegacy;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@SmallTest
@RunWith(AndroidJUnit4.class)
@DisableFlags(android.service.personalcontext.Flags.FLAG_SURFACE_BASED_WORKFLOWS)
public class LegacyContextUnderstanderServiceTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private final FakeExecutor mFakeExecutor = new FakeExecutor();
    @Mock
    private IRefineCallbackLegacy mIRefineCallback;
    @Mock
    private PersonalContextManager mPersonalContextManager;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void testOnUnderstandList() throws RemoteException, GeneralSecurityException {
        final PublishedContextHint hint1 =
                new PublishedContextHint.Builder(
                        new BundleHint.Builder().build(),
                        ContextHintTestUtils.generateSignedHintKey())
                        .build();
        final PublishedContextHint hint2 =
                new PublishedContextHint.Builder(
                        new BundleHint.Builder().build(),
                        ContextHintTestUtils.generateSignedHintKey())
                        .build();

        final List<PublishedContextHint> hints = Arrays.asList(hint1, hint2);

        final BundleInsight generatedInsight = new BundleInsight.Builder().build();

        final ArrayList<PublishedContextHint> capturedHints = new ArrayList<>();
        final UUID componentId = UUID.randomUUID();
        final ContextUnderstanderService service =
                new ContextUnderstanderService() {
                    @NonNull
                    @Override
                    public HintFilter onInitializeFilter() {
                        return new HintFilter.Builder().build();
                    }

                    @Override
                    public List<ContextInsight> onUnderstand(
                            @NonNull List<PublishedContextHint> hints) {
                        capturedHints.addAll(hints);
                        return List.of(generatedInsight);
                    }

                    @Override
                    public Object getSystemService(String name) {
                        if (Context.PERSONAL_CONTEXT_SERVICE.equals(name)) {
                            return mPersonalContextManager;
                        }
                        return super.getSystemService(name);
                    }
                };
        service.setExecutor(mFakeExecutor);

        final IRefinerLegacy refiner = (IRefinerLegacy) service.onBind(null);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        refiner.refine(
                new ParcelUuid(componentId),
                HintConversionUtils.toAppPublishedList(PublishedContextHintWrapper.wrapList(hints)),
                mIRefineCallback,
                opCallback);

        mFakeExecutor.runAll();
        verify(opCallback).signalCompletion();

        assertThat(capturedHints).hasSize(hints.size());
        for (int i = 0; i < hints.size(); i++) {
            assertThat(capturedHints.get(i).getContextHint())
                    .isEqualTo(hints.get(i).getContextHint());
        }

        verify(mIRefineCallback).onHintsRefined(List.of());
        final ArgumentCaptor<List<android.app.personalcontext.insight.ContextInsightWrapper>>
                captor = ArgumentCaptor.forClass(List.class);
        verify(mIRefineCallback).onUnderstood(captor.capture());
        final List<ContextInsight> capturedInsights = new ArrayList<>();
        for (android.app.personalcontext.insight.ContextInsight appInsight :
                android.app.personalcontext.insight.ContextInsightWrapper.unwrapList(
                        captor.getValue())) {
            capturedInsights.add(HintConversionUtils.toService(appInsight));
        }
        assertThat(capturedInsights).containsExactly(generatedInsight);
    }

    @Test
    public void testHandleEvent() throws RemoteException {
        final UUID componentId = UUID.randomUUID();
        final String[] capturedPackageName = new String[1];
        final InsightEvent[] capturedEvent = new InsightEvent[1];

        final ContextUnderstanderService service =
                new ContextUnderstanderService() {
                    @NonNull
                    @Override
                    public HintFilter onInitializeFilter() {
                        return new HintFilter.Builder().build();
                    }

                    @Override
                    public List<ContextInsight> onUnderstand(
                            @NonNull List<PublishedContextHint> hints) {
                        return List.of();
                    }

                    @Override
                    public void onHandleEvent(
                            @NonNull String packageName, @NonNull InsightEvent event) {
                        capturedPackageName[0] = packageName;
                        capturedEvent[0] = event;
                    }
                };
        service.setExecutor(mFakeExecutor);

        final IRefinerLegacy refiner = (IRefinerLegacy) service.onBind(null);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        android.app.personalcontext.insight.NoResultInsight appInsight =
                new android.app.personalcontext.insight.NoResultInsight.Builder().build();
        android.app.personalcontext.insight.interaction.InsightEvent appEvent =
                new android.app.personalcontext.insight.interaction.InsightEvent(
                        android.app.personalcontext.insight.interaction.InsightEvent.EVENT_SHOW,
                        appInsight,
                        1000L);

        refiner.handleEvent(new ParcelUuid(componentId), "packageName", appEvent, opCallback);

        mFakeExecutor.runAll();
        verify(opCallback).signalCompletion();

        assertThat(capturedPackageName[0]).isEqualTo("packageName");
        assertThat(capturedEvent[0]).isNotNull();
        assertThat(capturedEvent[0].getEventType()).isEqualTo(InsightEvent.EVENT_SHOW);
        assertThat(capturedEvent[0].getTimestamp()).isEqualTo(1000L);
    }

    @Test
    public void testHandleFeedback() throws RemoteException {
        final UUID componentId = UUID.randomUUID();
        final PublishedContextInsight[] capturedInsight = new PublishedContextInsight[1];
        final Bundle[] capturedFeedback = new Bundle[1];

        final ContextUnderstanderService service =
                new ContextUnderstanderService() {
                    @NonNull
                    @Override
                    public HintFilter onInitializeFilter() {
                        return new HintFilter.Builder().build();
                    }

                    @Override
                    public List<ContextInsight> onUnderstand(
                            @NonNull List<PublishedContextHint> hints) {
                        return List.of();
                    }

                    @Override
                    public void onHandleUserFeedback(
                            @NonNull PublishedContextInsight insight, @NonNull Bundle feedback) {
                        capturedInsight[0] = insight;
                        capturedFeedback[0] = feedback;
                    }
                };
        service.setExecutor(mFakeExecutor);

        final IRefinerLegacy refiner = (IRefinerLegacy) service.onBind(null);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        android.app.personalcontext.insight.NoResultInsight appInsight =
                new android.app.personalcontext.insight.NoResultInsight.Builder().build();
        android.app.personalcontext.insight.PublishedContextInsight appPublishedInsight =
                new android.app.personalcontext.insight.PublishedContextInsight(
                        appInsight, UUID.randomUUID());
        android.app.personalcontext.insight.PublishedContextInsightWrapper appWrapper =
                new android.app.personalcontext.insight.PublishedContextInsightWrapper(
                        appPublishedInsight);

        Bundle feedback = new Bundle();
        feedback.putString("key", "value");

        refiner.handleFeedback(new ParcelUuid(componentId), appWrapper, feedback, opCallback);

        mFakeExecutor.runAll();
        verify(opCallback).signalCompletion();

        assertThat(capturedInsight[0]).isNotNull();
        assertThat(capturedInsight[0].getInsight().getInsightId())
                .isEqualTo(appInsight.getInsightId());
        assertThat(capturedFeedback[0]).isNotNull();
        assertThat(capturedFeedback[0].getString("key")).isEqualTo("value");
    }
}
