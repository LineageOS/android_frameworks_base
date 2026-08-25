/*
 * Copyright 2025 The Android Open Source Project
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
import android.app.personalcontext.destination.CatchAllDestinationSpec;
import android.app.personalcontext.destination.ContextDestination;
import android.app.personalcontext.destination.EmbeddedDestinationSpec;
import android.app.personalcontext.destination.LegacyRenderTokenDestinationSpec;
import android.app.personalcontext.destination.NotificationDestinationSpec;
import android.app.personalcontext.destination.ScreenWhisperDestinationSpec;
import android.app.personalcontext.destination.UnknownDestinationSpec;
import android.content.Intent;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.embedded.InsightVisualizerBinder;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.hint.HintFilter;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;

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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@SmallTest
@RunWith(AndroidJUnit4.class)
@EnableFlags(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
public class ContextUnderstanderServiceTest {
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Mock private IUnderstandCallback mIUnderstandCallback;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void testUnderstandWithLegacyRenderTokens() throws RemoteException {
        final String egressSessionId = "test-egress-session-id";
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextHint hint2 =
                new BundleHint.Builder()
                        .build()
                        .attachPublisherInfo(
                                "android",
                                Set.of(),
                                Set.of(new RenderToken(UUID.randomUUID(), null)));

        final ContextDestination destination =
                new ContextDestination(LegacyRenderTokenDestinationSpec.INSTANCE);

        final BundleInsight generatedInsight = new BundleInsight.Builder().build();

        final ArrayList<ContextHint> capturedHints = new ArrayList<>();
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
                        capturedHints.addAll(hints.stream().map(h -> h.getContextHint()).toList());
                        return List.of(generatedInsight);
                    }
                };
        service.setExecutor(Runnable::run);

        final Intent intent = new Intent();
        intent.putExtra(ContextUnderstanderService.EXTRA_ALLOW_LEGACY_UNDERSTAND, true);

        final IUnderstander understander = (IUnderstander) service.onBind(intent);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                egressSessionId,
                HintConversionUtils.toAppList(ContextHintWrapper.wrapList(List.of(hint1, hint2))),
                List.of(destination),
                mIUnderstandCallback,
                opCallback);

        verify(opCallback).signalCompletion();
        assertThat(capturedHints).containsExactly(hint1, hint2);

        ArgumentCaptor<UnderstandCallbackResponse> insightCaptor =
                ArgumentCaptor.forClass(UnderstandCallbackResponse.class);
        verify(mIUnderstandCallback).onUnderstood(insightCaptor.capture());

        final List<ContextInsight> insights =
                new ArrayList<>(insightCaptor.getValue().getInsights().values());
        assertThat(insights).containsExactly(generatedInsight);
    }

    @Test
    public void testOnUnderstandWithUnderstandRequest() throws RemoteException {
        final String egressSessionId = "test-egress-session-id";
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextHint hint2 = new BundleHint.Builder().build();

        final ContextDestination dest1 =
                new ContextDestination(NotificationDestinationSpec.INSTANCE);
        final ContextDestination dest2 = new ContextDestination(CatchAllDestinationSpec.INSTANCE);

        final BundleInsight generatedInsight = new BundleInsight.Builder().build();

        final ArrayList<ContextHint> capturedHints = new ArrayList<>();
        final String[] capturedSessionId = new String[1];
        final UUID componentId = UUID.randomUUID();
        final ContextUnderstanderService service =
                new ContextUnderstanderService() {
                    @NonNull
                    @Override
                    public HintFilter onInitializeFilter() {
                        return new HintFilter.Builder().build();
                    }

                    @NonNull
                    @Override
                    public List<ContextInsight> onUnderstand(
                            @NonNull List<PublishedContextHint> hints) {
                        throw new RuntimeException("Not implemented");
                    }

                    @Override
                    public UnderstandResult onUnderstand(UnderstandRequest request) {
                        capturedSessionId[0] = request.getSessionId();
                        for (android.app.personalcontext.hint.ContextHint appHint
                                : request.getHints()) {
                            capturedHints.add(HintConversionUtils.toService(appHint));
                        }
                        return new UnderstandResult.Builder(request)
                                .setResponseForDestination(
                                        Integer.lowestOneBit(request.getDestinations()),
                                        HintConversionUtils.toApp(generatedInsight))
                                .build();
                    }
                };
        service.setExecutor(Runnable::run);

        final IUnderstander understander = (IUnderstander) service.onBind(null);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                egressSessionId,
                HintConversionUtils.toAppList(ContextHintWrapper.wrapList(List.of(hint1, hint2))),
                List.of(dest1, dest2),
                mIUnderstandCallback,
                opCallback);

        verify(opCallback).signalCompletion();
        assertThat(capturedHints).containsExactly(hint1, hint2);
        assertThat(capturedSessionId[0]).isEqualTo(egressSessionId);

        ArgumentCaptor<UnderstandCallbackResponse> insightCaptor =
                ArgumentCaptor.forClass(UnderstandCallbackResponse.class);
        verify(mIUnderstandCallback).onUnderstood(insightCaptor.capture());

        final List<ContextInsight> insights =
                new ArrayList<>(insightCaptor.getValue().getInsights().values());
        assertThat(insights).containsExactly(generatedInsight);
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_LEGACY_UNDERSTANDER_API)
    public void testOnUnderstand_restrictEnabled_allowLegacyFalse_returnsNoInsight()
            throws RemoteException {
        final String sessionId = "test-session-id";
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextDestination dest1 = new ContextDestination(UnknownDestinationSpec.INSTANCE);
        final ContextDestination dest2 = new ContextDestination(UnknownDestinationSpec.INSTANCE);

        final UUID componentId = UUID.randomUUID();
        final boolean[] legacyCalled = new boolean[] {false};
        final ContextUnderstanderService service =
                new ContextUnderstanderService() {
                    @NonNull
                    @Override
                    public HintFilter onInitializeFilter() {
                        return new HintFilter.Builder().build();
                    }

                    @NonNull
                    @Override
                    public List<ContextInsight> onUnderstand(
                            @NonNull List<PublishedContextHint> hints) {
                        legacyCalled[0] = true;
                        return List.of(new BundleInsight.Builder().build());
                    }
                };
        service.setExecutor(Runnable::run);

        final Intent intent = new Intent();
        intent.putExtra(ContextUnderstanderService.EXTRA_ALLOW_LEGACY_UNDERSTAND, false);

        final IUnderstander understander = (IUnderstander) service.onBind(intent);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                sessionId,
                HintConversionUtils.toAppList(ContextHintWrapper.wrapList(List.of(hint1))),
                List.of(dest1, dest2),
                mIUnderstandCallback,
                opCallback);

        verify(opCallback).signalCompletion();
        assertThat(legacyCalled[0]).isFalse();

        ArgumentCaptor<UnderstandCallbackResponse> insightCaptor =
                ArgumentCaptor.forClass(UnderstandCallbackResponse.class);
        verify(mIUnderstandCallback).onUnderstood(insightCaptor.capture());

        final Map<ContextDestination, ContextInsight> insights =
                insightCaptor.getValue().getInsights();
        assertThat(insights).isEmpty();
    }

    @Test
    public void testUnderstandRequest_hasSessionId() throws RemoteException {
        final String egressSessionId = "test-egress-session-id";
        final UUID componentId = UUID.randomUUID();
        final String[] capturedSessionId = new String[1];
        final ContextUnderstanderService service =
                new ContextUnderstanderService() {
                    @NonNull
                    @Override
                    public HintFilter onInitializeFilter() {
                        return new HintFilter.Builder().build();
                    }

                    @NonNull
                    @Override
                    public List<ContextInsight> onUnderstand(
                            @NonNull List<PublishedContextHint> hints) {
                        return List.of();
                    }

                    @Override
                    public UnderstandResult onUnderstand(UnderstandRequest request) {
                        capturedSessionId[0] = request.getSessionId();
                        return new UnderstandResult.Builder(request).build();
                    }
                };
        service.setExecutor(Runnable::run);

        final IUnderstander understander = (IUnderstander) service.onBind(null);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                egressSessionId,
                HintConversionUtils.toAppList(
                        ContextHintWrapper.wrapList(List.of(new BundleHint.Builder().build()))),
                List.of(new ContextDestination(UnknownDestinationSpec.INSTANCE)),
                mIUnderstandCallback,
                opCallback);

        assertThat(capturedSessionId[0]).isEqualTo(egressSessionId);
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_LEGACY_UNDERSTANDER_API)
    public void testOnUnderstand_restrictEnabled_allowLegacyTrue_callsLegacy()
            throws RemoteException {
        final String sessionId = "test-session-id";
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextDestination dest1 =
                new ContextDestination(LegacyRenderTokenDestinationSpec.INSTANCE);

        final BundleInsight generatedInsight = new BundleInsight.Builder().build();
        final UUID componentId = UUID.randomUUID();
        final boolean[] legacyCalled = new boolean[] {false};
        final ContextUnderstanderService service =
                new ContextUnderstanderService() {
                    @NonNull
                    @Override
                    public HintFilter onInitializeFilter() {
                        return new HintFilter.Builder().build();
                    }

                    @NonNull
                    @Override
                    public List<ContextInsight> onUnderstand(
                            @NonNull List<PublishedContextHint> hints) {
                        legacyCalled[0] = true;
                        return List.of(generatedInsight);
                    }
                };
        service.setExecutor(Runnable::run);

        final Intent intent = new Intent();
        intent.putExtra(ContextUnderstanderService.EXTRA_ALLOW_LEGACY_UNDERSTAND, true);

        final IUnderstander understander = (IUnderstander) service.onBind(intent);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                sessionId,
                HintConversionUtils.toAppList(ContextHintWrapper.wrapList(List.of(hint1))),
                List.of(dest1),
                mIUnderstandCallback,
                opCallback);

        verify(opCallback).signalCompletion();
        assertThat(legacyCalled[0]).isTrue();

        ArgumentCaptor<UnderstandCallbackResponse> insightCaptor =
                ArgumentCaptor.forClass(UnderstandCallbackResponse.class);
        verify(mIUnderstandCallback).onUnderstood(insightCaptor.capture());

        final Map<ContextDestination, ContextInsight> insights =
                insightCaptor.getValue().getInsights();
        assertThat(insights).hasSize(1);
        assertThat(insights.get(dest1)).isEqualTo(generatedInsight);
    }

    @Test
    @DisableFlags(Flags.FLAG_RESTRICT_LEGACY_UNDERSTANDER_API)
    public void testOnUnderstand_restrictDisabled_allowLegacyFalse_callsLegacy()
            throws RemoteException {
        final String sessionId = "test-session-id";
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextDestination dest1 =
                new ContextDestination(LegacyRenderTokenDestinationSpec.INSTANCE);

        final BundleInsight generatedInsight = new BundleInsight.Builder().build();
        final UUID componentId = UUID.randomUUID();
        final boolean[] legacyCalled = new boolean[] {false};
        final ContextUnderstanderService service =
                new ContextUnderstanderService() {
                    @NonNull
                    @Override
                    public HintFilter onInitializeFilter() {
                        return new HintFilter.Builder().build();
                    }

                    @NonNull
                    @Override
                    public List<ContextInsight> onUnderstand(
                            @NonNull List<PublishedContextHint> hints) {
                        legacyCalled[0] = true;
                        return List.of(generatedInsight);
                    }
                };
        service.setExecutor(Runnable::run);

        final Intent intent = new Intent();
        intent.putExtra(ContextUnderstanderService.EXTRA_ALLOW_LEGACY_UNDERSTAND, false);

        final IUnderstander understander = (IUnderstander) service.onBind(intent);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                sessionId,
                HintConversionUtils.toAppList(ContextHintWrapper.wrapList(List.of(hint1))),
                List.of(dest1),
                mIUnderstandCallback,
                opCallback);

        verify(opCallback).signalCompletion();
        assertThat(legacyCalled[0]).isTrue();

        ArgumentCaptor<UnderstandCallbackResponse> insightCaptor =
                ArgumentCaptor.forClass(UnderstandCallbackResponse.class);
        verify(mIUnderstandCallback).onUnderstood(insightCaptor.capture());

        final Map<ContextDestination, ContextInsight> insights =
                insightCaptor.getValue().getInsights();
        assertThat(insights).hasSize(1);
        assertThat(insights.get(dest1)).isEqualTo(generatedInsight);
    }

    @Test
    public void testUnderstand_returnsVisualizerBinder() throws RemoteException {
        final android.service.personalcontext.embedded.InsightVisualizerSession mockSession =
                mock(android.service.personalcontext.embedded.InsightVisualizerSession.class);
        final ContextDestination dest =
                new ContextDestination(NotificationDestinationSpec.INSTANCE);
        final ContextDestination embeddedDest =
                new ContextDestination(EmbeddedDestinationSpec.INSTANCE);
        final ContextUnderstanderService service =
                new ContextUnderstanderService() {
                    @NonNull
                    @Override
                    public HintFilter onInitializeFilter() {
                        return new HintFilter.Builder().build();
                    }

                    @NonNull
                    @Override
                    public UnderstandResult onUnderstand(@NonNull UnderstandRequest request) {
                        return new UnderstandResult.Builder(request)
                                .setResponseForDestination(
                                        dest.getDestinationType(),
                                        HintConversionUtils.toApp(
                                                new BundleInsight.Builder().build()))
                                .setVisualizerSession(mockSession)
                                .build();
                    }
                };
        service.setExecutor(Runnable::run);

        final Intent intent = new Intent();
        intent.putExtra(ContextUnderstanderService.EXTRA_ALLOW_LEGACY_UNDERSTAND, false);

        final IUnderstander understander = (IUnderstander) service.onBind(intent);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);
        final UUID componentId = UUID.randomUUID();

        understander.understand(
                new ParcelUuid(componentId),
                "sessionId",
                HintConversionUtils.toAppList(
                        ContextHintWrapper.wrapList(List.of(new BundleHint.Builder().build()))),
                List.of(dest, embeddedDest),
                mIUnderstandCallback,
                opCallback);

        verify(opCallback).signalCompletion();
        final ArgumentCaptor<UnderstandCallbackResponse> responseCaptor =
                ArgumentCaptor.forClass(UnderstandCallbackResponse.class);
        verify(mIUnderstandCallback).onUnderstood(responseCaptor.capture());
        final UnderstandCallbackResponse response = responseCaptor.getValue();

        assertThat(response.getVisualizerBinder()).isNotNull();
        assertThat(response.getVisualizerBinder()).isInstanceOf(InsightVisualizerBinder.class);
    }

    @Test
    public void testUnderstandWithLegacyUnderstand_screenWhisperDestinationNotMapped()
            throws RemoteException {
        final String egressSessionId = "test-egress-session-id";
        final ContextHint hint = new BundleHint.Builder().build();

        final ContextDestination whisperDestination =
                new ContextDestination(ScreenWhisperDestinationSpec.INSTANCE);
        final ContextDestination legacyTokenDestination =
                new ContextDestination(LegacyRenderTokenDestinationSpec.INSTANCE);

        final BundleInsight generatedInsight = new BundleInsight.Builder().build();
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
                        return List.of(generatedInsight);
                    }
                };
        service.setExecutor(Runnable::run);

        final Intent intent = new Intent();
        intent.putExtra(ContextUnderstanderService.EXTRA_ALLOW_LEGACY_UNDERSTAND, true);

        final IUnderstander understander = (IUnderstander) service.onBind(intent);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                egressSessionId,
                HintConversionUtils.toAppList(ContextHintWrapper.wrapList(List.of(hint))),
                List.of(whisperDestination, legacyTokenDestination),
                mIUnderstandCallback,
                opCallback);

        verify(opCallback).signalCompletion();

        ArgumentCaptor<UnderstandCallbackResponse> insightCaptor =
                ArgumentCaptor.forClass(UnderstandCallbackResponse.class);
        verify(mIUnderstandCallback).onUnderstood(insightCaptor.capture());

        final Map<ContextDestination, ContextInsight> insights =
                insightCaptor.getValue().getInsights();
        assertThat(insights).containsKey(legacyTokenDestination);
        assertThat(insights.get(legacyTokenDestination)).isEqualTo(generatedInsight);
        assertThat(insights).doesNotContainKey(whisperDestination);
    }
}
