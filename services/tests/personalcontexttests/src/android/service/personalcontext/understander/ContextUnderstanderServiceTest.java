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

import android.content.Intent;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.service.personalcontext.IOpCallback;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.service.personalcontext.hint.HintFilter;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.destination.ContextDestination;
import android.service.personalcontext.insight.destination.LegacyRenderTokenDestinationSpec;
import android.service.personalcontext.insight.destination.UnknownDestinationSpec;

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
    @Mock
    private IUnderstandCallback mIUnderstandCallback;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void testUnderstandWithLegacyRenderTokens() throws RemoteException {
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextHint hint2 = new BundleHint.Builder().build()
                .attachPublisherInfo("android", Set.of(), Set.of(
                        new RenderToken(UUID.randomUUID(), null)));

        final ContextDestination destination = new ContextDestination(
                LegacyRenderTokenDestinationSpec.INSTANCE);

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
                ContextHintWrapper.wrapList(List.of(hint1, hint2)),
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
    public void testOnUnderstandWithDestinations() throws RemoteException {
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextHint hint2 = new BundleHint.Builder().build();

        final ContextDestination dest1 = new ContextDestination(UnknownDestinationSpec.INSTANCE);
        final ContextDestination dest2 = new ContextDestination(UnknownDestinationSpec.INSTANCE);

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

                    @NonNull
                    @Override
                    public List<ContextInsight> onUnderstand(
                            @NonNull List<PublishedContextHint> hints) {
                        throw new RuntimeException("Not implemented");
                    }

                    @Override
                    public Map<ContextDestination, ContextInsight> onUnderstand(
                            @NonNull Set<ContextHint> hints,
                            @NonNull Set<ContextDestination> destinations) {
                        capturedHints.addAll(hints);
                        return Map.of(
                                new ArrayList<>(destinations).getFirst(), generatedInsight);
                    }
                };
        service.setExecutor(Runnable::run);

        final IUnderstander understander = (IUnderstander) service.onBind(null);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                ContextHintWrapper.wrapList(List.of(hint1, hint2)),
                List.of(dest1, dest2),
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
    @EnableFlags(Flags.FLAG_RESTRICT_LEGACY_UNDERSTANDER_API)
    public void testOnUnderstand_restrictEnabled_allowLegacyFalse_returnsNoInsight()
            throws RemoteException {
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextDestination dest1 = new ContextDestination(UnknownDestinationSpec.INSTANCE);
        final ContextDestination dest2 = new ContextDestination(UnknownDestinationSpec.INSTANCE);

        final UUID componentId = UUID.randomUUID();
        final boolean[] legacyCalled = new boolean[]{false};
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

        final android.content.Intent intent = new android.content.Intent();
        intent.putExtra(ContextUnderstanderService.EXTRA_ALLOW_LEGACY_UNDERSTAND, false);

        final IUnderstander understander = (IUnderstander) service.onBind(intent);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                ContextHintWrapper.wrapList(List.of(hint1)),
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
        assertThat(insights).hasSize(2);
        assertThat(insights.get(dest1))
                .isInstanceOf(android.service.personalcontext.insight.NoResultInsight.class);
        assertThat(insights.get(dest2))
                .isInstanceOf(android.service.personalcontext.insight.NoResultInsight.class);
    }

    @Test
    @EnableFlags(Flags.FLAG_RESTRICT_LEGACY_UNDERSTANDER_API)
    public void testOnUnderstand_restrictEnabled_allowLegacyTrue_callsLegacy()
            throws RemoteException {
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextDestination dest1 = new ContextDestination(
                LegacyRenderTokenDestinationSpec.INSTANCE);

        final BundleInsight generatedInsight = new BundleInsight.Builder().build();
        final UUID componentId = UUID.randomUUID();
        final boolean[] legacyCalled = new boolean[]{false};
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

        final android.content.Intent intent = new android.content.Intent();
        intent.putExtra(ContextUnderstanderService.EXTRA_ALLOW_LEGACY_UNDERSTAND, true);

        final IUnderstander understander = (IUnderstander) service.onBind(intent);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                ContextHintWrapper.wrapList(List.of(hint1)),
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
        final ContextHint hint1 = new BundleHint.Builder().build();
        final ContextDestination dest1 = new ContextDestination(
                LegacyRenderTokenDestinationSpec.INSTANCE);

        final BundleInsight generatedInsight = new BundleInsight.Builder().build();
        final UUID componentId = UUID.randomUUID();
        final boolean[] legacyCalled = new boolean[]{false};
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

        final android.content.Intent intent = new android.content.Intent();
        intent.putExtra(ContextUnderstanderService.EXTRA_ALLOW_LEGACY_UNDERSTAND, false);

        final IUnderstander understander = (IUnderstander) service.onBind(intent);
        final IOpCallback opCallback = mock(IOpCallback.Stub.class);

        understander.understand(
                new ParcelUuid(componentId),
                ContextHintWrapper.wrapList(List.of(hint1)),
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
}
