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

package com.android.server.personalcontext;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.UserHandle;
import android.permission.PermissionManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.HintFilter;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.InsightFilter;
import android.service.personalcontext.insight.PublishedContextInsight;
import android.service.personalcontext.refiner.HintRefinerService;
import android.service.personalcontext.renderer.InsightRendererService;
import android.service.personalcontext.understander.ContextUnderstanderService;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.personalcontext.component.client.ServiceClientRefinerLegacy;
import com.android.server.personalcontext.component.client.ServiceClientRenderer;
import com.android.server.personalcontext.util.TestExecutorUtil;

import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;

import javax.crypto.spec.SecretKeySpec;

@SmallTest
@RunWith(AndroidJUnit4.class)
@DisableFlags(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
public class LegacyFlowTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String TEST_UNDERSTANDER_SERVICE = "TestUnderstanderService";
    private static final String TEST_REFINER_SERVICE = "TestRefinerService";
    private static final String TEST_RENDERER_SERVICE = "TestRendererService";
    private static final long WORKFLOW_TIMEOUT_MS = 5_000L;

    private Context mMockContext;
    private AccessController mAccessController;
    private UserHandle mUserHandle;
    private OperatingModeProvider mOperatingModeProvider;
    private ScheduledExecutorService mWorkflowExecutor;
    private SecretKeySpec mSecretKey;

    private IBinder mUnderstanderBinder;
    private IBinder mRefinerBinder;
    private IBinder mRendererBinder;

    @BeforeClass
    public static void setUpClass() {
    }

    @AfterClass
    public static void tearDownClass() {
    }

    @Before
    public void setUp() {
        mMockContext = mock(Context.class);
        when(mMockContext.getSystemService(eq(PermissionManager.class)))
                .thenReturn(mock(PermissionManager.class));
        final android.os.PermissionEnforcer mockEnforcer =
                mock(android.os.PermissionEnforcer.class);
        when(mMockContext.getSystemService(eq(Context.PERMISSION_ENFORCER_SERVICE)))
                .thenReturn(mockEnforcer);

        when(mMockContext.bindServiceAsUser(any(), any(), anyInt(), any()))
                .thenAnswer(invocation -> {
                    final Intent intent = invocation.getArgument(0);
                    final ServiceConnection conn = invocation.getArgument(1);
                    final ComponentName componentName = intent.getComponent();
                    if (componentName != null) {
                        if (componentName.getClassName().equals(TEST_RENDERER_SERVICE)
                                && mRendererBinder != null) {
                            conn.onServiceConnected(componentName, mRendererBinder);
                        } else if (componentName.getClassName().equals(TEST_REFINER_SERVICE)
                                && mRefinerBinder != null) {
                            conn.onServiceConnected(componentName, mRefinerBinder);
                        } else if (componentName.getClassName().equals(TEST_UNDERSTANDER_SERVICE)
                                && mUnderstanderBinder != null) {
                            conn.onServiceConnected(componentName, mUnderstanderBinder);
                        }
                    }
                    return true;
                });

        mAccessController = mock(AccessController.class);
        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);
        when(mAccessController.isServiceAllowed(any(), anyInt())).thenReturn(true);

        mUserHandle = UserHandle.of(0);
        mOperatingModeProvider = mock(OperatingModeProvider.class);
        when(mOperatingModeProvider.hasProperties(anyInt())).thenReturn(false);

        mSecretKey = new SecretKeySpec(new byte[64], "HmacSHA512");

        mUnderstanderBinder = null;
        mRefinerBinder = null;
        mRendererBinder = null;

        mWorkflowExecutor = TestExecutorUtil.buildInlineExecutor();
    }

    @After
    public void tearDown() {
    }

    @Test
    public void testRegisteredUnderstanderCalledViaLegacyOnUnderstand() throws Exception {
        final CountDownLatch understandLatch = new CountDownLatch(1);
        final List<PublishedContextHint> capturedHints = new ArrayList<>();
        final ContextInsight generatedInsight = new BundleInsight.Builder().build();

        // Create the legacy service implementation
        final ContextUnderstanderService service = new ContextUnderstanderService() {
            @NonNull
            @Override
            public HintFilter onInitializeFilter() {
                return new HintFilter.Builder()
                        .addHintType(BundleHint.class, HintFilter.FILTER_TYPE_ALLOWED)
                        .build();
            }

            @NonNull
            @Override
            public List<ContextInsight> onUnderstand(@NonNull List<PublishedContextHint> hints) {
                capturedHints.addAll(hints);
                understandLatch.countDown();
                return List.of(generatedInsight);
            }
        };
        service.setExecutor(Runnable::run);
        mUnderstanderBinder = service.onBind(null);

        final UUID componentId = UUID.randomUUID();
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.test";
        serviceInfo.name = TEST_UNDERSTANDER_SERVICE;

        // Construct the legacy client with direct executor
        final TestServiceClientRefinerLegacy client = new TestServiceClientRefinerLegacy(
                mMockContext,
                mAccessController,
                componentId,
                serviceInfo,
                mUserHandle,
                Runnable::run,
                new Handler(Looper.getMainLooper()),
                mOperatingModeProvider);

        // Mock the ComponentProvider
        final LegacyRefinerWorkflow.ComponentProvider provider =
                mock(LegacyRefinerWorkflow.ComponentProvider.class);
        when(provider.getRefiners()).thenReturn(List.of(client));

        // Create a test published hint
        final PublishedContextHint signedHint = new PublishedContextHint.Builder(
                new BundleHint.Builder().build(),
                mSecretKey)
                .build();

        final LegacyRefinerWorkflow.InsightConsumer insightConsumer =
                mock(LegacyRefinerWorkflow.InsightConsumer.class);

        // Start the legacy workflow
        LegacyRefinerWorkflow.start(
                provider,
                Set.of(signedHint),
                Set.of(),
                mSecretKey,
                null,
                mWorkflowExecutor,
                insightConsumer,
                WORKFLOW_TIMEOUT_MS);

        // Verify the service processed the hints synchronously
        assertThat(understandLatch.getCount()).isEqualTo(0);
        assertThat(capturedHints).hasSize(1);
        assertThat(capturedHints.get(0).getContextHint().getHintId())
                .isEqualTo(signedHint.getContextHint().getHintId());
    }

    @Test
    public void testRegisteredRefinerCalledViaLegacyOnRefine() throws Exception {
        final CountDownLatch refineLatch = new CountDownLatch(1);
        final List<ContextHint> capturedHints = new ArrayList<>();
        final List<ContextHint> outputHints = List.of(new BundleHint.Builder().build());

        // Create the legacy service implementation
        final HintRefinerService service = new HintRefinerService() {
            @NonNull
            @Override
            public HintFilter onInitializeFilter() {
                return new HintFilter.Builder()
                        .addHintType(BundleHint.class, HintFilter.FILTER_TYPE_ALLOWED)
                        .build();
            }

            @NonNull
            @Override
            public List<ContextHint> onRefine(@NonNull List<ContextHint> inputHints) {
                capturedHints.addAll(inputHints);
                refineLatch.countDown();
                return outputHints;
            }
        };
        service.setExecutor(Runnable::run);
        mRefinerBinder = service.onBind(null);

        final UUID componentId = UUID.randomUUID();
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = "com.test";
        serviceInfo.name = TEST_REFINER_SERVICE;

        // Construct the legacy client with direct executor
        final TestServiceClientRefinerLegacy client = new TestServiceClientRefinerLegacy(
                mMockContext,
                mAccessController,
                componentId,
                serviceInfo,
                mUserHandle,
                Runnable::run,
                new Handler(Looper.getMainLooper()),
                mOperatingModeProvider);

        // Mock the ComponentProvider
        final LegacyRefinerWorkflow.ComponentProvider provider =
                mock(LegacyRefinerWorkflow.ComponentProvider.class);
        when(provider.getRefiners()).thenReturn(List.of(client));

        // Create a test published hint
        final PublishedContextHint signedHint = new PublishedContextHint.Builder(
                new BundleHint.Builder().build(),
                mSecretKey)
                .build();

        final LegacyRefinerWorkflow.InsightConsumer insightConsumer =
                mock(LegacyRefinerWorkflow.InsightConsumer.class);

        // Start the legacy workflow
        LegacyRefinerWorkflow.start(
                provider,
                Set.of(signedHint),
                Set.of(),
                mSecretKey,
                null,
                mWorkflowExecutor,
                insightConsumer,
                WORKFLOW_TIMEOUT_MS);

        // Verify the service processed the hints synchronously
        assertThat(refineLatch.getCount()).isEqualTo(0);
        assertThat(capturedHints).hasSize(1);
        assertThat(capturedHints.get(0).getHintId())
                .isEqualTo(signedHint.getContextHint().getHintId());
    }

    @Test
    public void testRenderTokensOnHintsInLegacyFlowPresentOnPublishedInsights() throws Exception {
        final CountDownLatch renderLatch = new CountDownLatch(1);
        final List<PublishedContextInsight> capturedInsights = new ArrayList<>();
        final List<RenderToken> capturedRenderTokens = new ArrayList<>();
        final UUID rendererComponentId = UUID.randomUUID();

        // Create the legacy renderer service implementation
        final InsightRendererService rendererService = new InsightRendererService() {
            @NonNull
            @Override
            public InsightFilter onInitializeFilter() {
                return new InsightFilter.Builder()
                        .addInsightType(BundleInsight.class)
                        .build();
            }

            @Override
            public void onRender(@NonNull PublishedContextInsight insight,
                    @NonNull RenderToken renderToken) {
                capturedInsights.add(insight);
                capturedRenderTokens.add(renderToken);
                renderLatch.countDown();
            }
        };
        rendererService.setExecutor(Runnable::run);

        // Inject the renderer component ID using reflection to allow minting tokens
        final java.lang.reflect.Field componentIdField =
                InsightRendererService.class.getDeclaredField("mComponentId");
        componentIdField.setAccessible(true);
        componentIdField.set(rendererService, rendererComponentId);

        final RenderToken renderToken = rendererService.mintRenderToken("test_tag");
        mRendererBinder = rendererService.onBind(null);

        // Create the legacy understander service implementation
        final ContextUnderstanderService understanderService = new ContextUnderstanderService() {
            @NonNull
            @Override
            public HintFilter onInitializeFilter() {
                return new HintFilter.Builder()
                        .addHintType(BundleHint.class, HintFilter.FILTER_TYPE_ALLOWED)
                        .build();
            }

            @NonNull
            @Override
            public List<ContextInsight> onUnderstand(@NonNull List<PublishedContextHint> hints) {
                final ContextInsight insight = new BundleInsight.Builder()
                        .addOriginHint(hints.get(0))
                        .build();
                return List.of(insight);
            }
        };
        understanderService.setExecutor(Runnable::run);
        mUnderstanderBinder = understanderService.onBind(null);

        // Construct the legacy understander client using TestServiceClientRefinerLegacy
        final UUID understanderComponentId = UUID.randomUUID();
        final ServiceInfo understanderServiceInfo = new ServiceInfo();
        understanderServiceInfo.packageName = "com.test";
        understanderServiceInfo.name = TEST_UNDERSTANDER_SERVICE;
        final TestServiceClientRefinerLegacy understanderClient =
                new TestServiceClientRefinerLegacy(
                        mMockContext,
                        mAccessController,
                        understanderComponentId,
                        understanderServiceInfo,
                        mUserHandle,
                        Runnable::run,
                        new Handler(Looper.getMainLooper()),
                        mOperatingModeProvider);

        // Construct the renderer client using TestServiceClientRenderer
        final ServiceInfo rendererServiceInfo = new ServiceInfo();
        rendererServiceInfo.packageName = "com.test";
        rendererServiceInfo.name = TEST_RENDERER_SERVICE;
        final TestServiceClientRenderer rendererClient = new TestServiceClientRenderer(
                mMockContext,
                mAccessController,
                rendererComponentId,
                rendererServiceInfo,
                mUserHandle,
                Runnable::run,
                new Handler(Looper.getMainLooper()),
                mOperatingModeProvider);

        // Create a test published hint containing our minted render token
        final PublishedContextHint signedHint = new PublishedContextHint.Builder(
                new BundleHint.Builder().build(),
                mSecretKey)
                .addRenderTokens(List.of(renderToken))
                .build();

        // Start the legacy refiner/understander workflow
        final LegacyRefinerWorkflow.ComponentProvider refinerProvider =
                mock(LegacyRefinerWorkflow.ComponentProvider.class);
        when(refinerProvider.getRefiners()).thenReturn(List.of(understanderClient));

        LegacyRefinerWorkflow.start(
                refinerProvider,
                Set.of(signedHint),
                Set.of(),
                mSecretKey,
                null,
                mWorkflowExecutor,
                new LegacyRefinerWorkflow.InsightConsumer() {
                    @Override
                    public void accept(UUID componentId, Set<ContextInsight> insights) {
                        final List<PublishedContextInsight> publishedInsights = new ArrayList<>();
                        for (ContextInsight insight : insights) {
                            publishedInsights.add(
                                     new PublishedContextInsight(insight, UUID.randomUUID())
                            );
                        }

                        // Mock the ComponentProvider for renderer workflow
                        final LegacyRendererWorkflow.ComponentProvider rendererProvider =
                                mock(LegacyRendererWorkflow.ComponentProvider.class);
                        when(rendererProvider.getRenderers()).thenReturn(List.of(rendererClient));
                        when(rendererProvider.getRendererById(rendererComponentId))
                                .thenReturn(rendererClient);

                        // Start the legacy renderer workflow
                        LegacyRendererWorkflow.start(
                                rendererProvider,
                                publishedInsights,
                                mSecretKey,
                                null,
                                mWorkflowExecutor);
                    }
                },
                WORKFLOW_TIMEOUT_MS);

        // Verify the renderer service received the insight synchronously
        assertThat(renderLatch.getCount()).isEqualTo(0);
        assertThat(capturedInsights).hasSize(1);
        assertThat(capturedRenderTokens).hasSize(1);
        assertThat(capturedRenderTokens.get(0)).isEqualTo(renderToken);
        assertThat(capturedInsights.get(0).getInsight().getRenderTokens())
                .containsExactly(renderToken);
    }

    @Test
    public void testRendererReceivesInsightWhenHintHasNoRenderTokens() throws Exception {
        final CountDownLatch renderLatch = new CountDownLatch(1);
        final List<PublishedContextInsight> capturedInsights = new ArrayList<>();
        final List<RenderToken> capturedRenderTokens = new ArrayList<>();
        final UUID rendererComponentId = UUID.randomUUID();

        // Create the legacy renderer service implementation
        final InsightRendererService rendererService = new InsightRendererService() {
            @NonNull
            @Override
            public InsightFilter onInitializeFilter() {
                return new InsightFilter.Builder()
                        .addInsightType(BundleInsight.class)
                        .build();
            }

            @Override
            public void onRender(@NonNull PublishedContextInsight insight,
                    @NonNull RenderToken renderToken) {
                capturedInsights.add(insight);
                capturedRenderTokens.add(renderToken);
                renderLatch.countDown();
            }
        };
        rendererService.setExecutor(Runnable::run);

        // Inject the renderer component ID using reflection to allow minting tokens
        final java.lang.reflect.Field componentIdField =
                InsightRendererService.class.getDeclaredField("mComponentId");
        componentIdField.setAccessible(true);
        componentIdField.set(rendererService, rendererComponentId);

        mRendererBinder = rendererService.onBind(null);

        // Create the legacy understander service implementation
        final ContextUnderstanderService understanderService = new ContextUnderstanderService() {
            @NonNull
            @Override
            public HintFilter onInitializeFilter() {
                return new HintFilter.Builder()
                        .addHintType(BundleHint.class, HintFilter.FILTER_TYPE_ALLOWED)
                        .build();
            }

            @NonNull
            @Override
            public List<ContextInsight> onUnderstand(@NonNull List<PublishedContextHint> hints) {
                final ContextInsight insight = new BundleInsight.Builder()
                        .addOriginHint(hints.get(0))
                        .build();
                return List.of(insight);
            }
        };
        understanderService.setExecutor(Runnable::run);
        mUnderstanderBinder = understanderService.onBind(null);

        // Construct the legacy understander client using TestServiceClientRefinerLegacy
        final UUID understanderComponentId = UUID.randomUUID();
        final ServiceInfo understanderServiceInfo = new ServiceInfo();
        understanderServiceInfo.packageName = "com.test";
        understanderServiceInfo.name = TEST_UNDERSTANDER_SERVICE;
        final TestServiceClientRefinerLegacy understanderClient =
                new TestServiceClientRefinerLegacy(
                        mMockContext,
                        mAccessController,
                        understanderComponentId,
                        understanderServiceInfo,
                        mUserHandle,
                        Runnable::run,
                        new Handler(Looper.getMainLooper()),
                        mOperatingModeProvider);

        // Construct the renderer client using TestServiceClientRenderer
        final ServiceInfo rendererServiceInfo = new ServiceInfo();
        rendererServiceInfo.packageName = "com.test";
        rendererServiceInfo.name = TEST_RENDERER_SERVICE;
        final TestServiceClientRenderer rendererClient = new TestServiceClientRenderer(
                mMockContext,
                mAccessController,
                rendererComponentId,
                rendererServiceInfo,
                mUserHandle,
                Runnable::run,
                new Handler(Looper.getMainLooper()),
                mOperatingModeProvider);

        // Create a test published hint containing NO render tokens
        final PublishedContextHint signedHint = new PublishedContextHint.Builder(
                new BundleHint.Builder().build(),
                mSecretKey)
                .build();

        // Start the legacy refiner/understander workflow
        final LegacyRefinerWorkflow.ComponentProvider refinerProvider =
                mock(LegacyRefinerWorkflow.ComponentProvider.class);
        when(refinerProvider.getRefiners()).thenReturn(List.of(understanderClient));

        LegacyRefinerWorkflow.start(
                refinerProvider,
                Set.of(signedHint),
                Set.of(),
                mSecretKey,
                null,
                mWorkflowExecutor,
                new LegacyRefinerWorkflow.InsightConsumer() {
                    @Override
                    public void accept(UUID componentId, Set<ContextInsight> insights) {
                        final List<PublishedContextInsight> publishedInsights = new ArrayList<>();
                        for (ContextInsight insight : insights) {
                            publishedInsights.add(
                                     new PublishedContextInsight(insight, UUID.randomUUID())
                            );
                        }

                        // Mock the ComponentProvider for renderer workflow
                        final LegacyRendererWorkflow.ComponentProvider rendererProvider =
                                mock(LegacyRendererWorkflow.ComponentProvider.class);
                        when(rendererProvider.getRenderers()).thenReturn(List.of(rendererClient));
                        when(rendererProvider.getRendererById(rendererComponentId))
                                .thenReturn(rendererClient);

                        // Start the legacy renderer workflow
                        LegacyRendererWorkflow.start(
                                rendererProvider,
                                publishedInsights,
                                mSecretKey,
                                null,
                                mWorkflowExecutor);
                    }
                },
                WORKFLOW_TIMEOUT_MS);

        // Verify the renderer service received the insight synchronously
        assertThat(renderLatch.getCount()).isEqualTo(0);
        assertThat(capturedInsights).hasSize(1);
        assertThat(capturedRenderTokens).hasSize(1);
        assertThat(capturedRenderTokens.get(0).getRendererComponentId())
                .isEqualTo(rendererComponentId);
        assertThat(capturedRenderTokens.get(0).getTag()).isNull();
        assertThat(capturedInsights.get(0).getInsight().getRenderTokens()).isEmpty();
    }

    private static class TestServiceClientRefinerLegacy extends ServiceClientRefinerLegacy {
        TestServiceClientRefinerLegacy(
                Context context,
                AccessController accessController,
                UUID componentId,
                ServiceInfo serviceInfo,
                UserHandle userHandle,
                Executor executor,
                Handler handler,
                OperatingModeProvider operatingModeProvider) {
            super(context, accessController, componentId, serviceInfo, userHandle,
                    executor, handler, operatingModeProvider);
        }
    }

    private static class TestServiceClientRenderer extends ServiceClientRenderer {
        TestServiceClientRenderer(
                Context context,
                AccessController accessController,
                UUID componentId,
                ServiceInfo serviceInfo,
                UserHandle userHandle,
                Executor executor,
                Handler handler,
                OperatingModeProvider operatingModeProvider) {
            super(context, accessController, componentId, serviceInfo, userHandle,
                    executor, handler, operatingModeProvider);
        }
    }
}
