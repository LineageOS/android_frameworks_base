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

package com.android.server.personalcontext.component.builtin;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityOptions;
import android.app.ActivityTaskManager;
import android.app.PendingIntent;
import android.app.appfunctions.AppFunctionManager;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.assist.ActivityId;
import android.app.personalcontext.builtin.IScreenWhisperBridge;
import android.app.personalcontext.builtin.IScreenWhisperBridgeCallback;
import android.app.personalcontext.builtin.WhisperDismissReason;
import android.app.personalcontext.destination.DestinationSpec;
import android.app.personalcontext.destination.RemoteAutofillDestinationSpec;
import android.app.personalcontext.destination.ScreenWhisperDestinationSpec;
import android.app.personalcontext.insight.ContextInsightWrapper;
import android.app.personalcontext.testutil.FakeExecutor;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.permission.PermissionManager;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContentCaptureConversationEvent;
import android.service.personalcontext.hint.ContentCaptureConversationHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ConversationEvent;
import android.service.personalcontext.hint.ConversationHint;
import android.service.personalcontext.insight.ActionableInsight;
import android.service.personalcontext.insight.InsightActionDetails;
import android.service.personalcontext.insight.InsightDisplayDetails;
import android.service.personalcontext.insight.PromptInsight;
import android.service.personalcontext.insight.RemoteAppFunctionAction;
import android.service.personalcontext.insight.ScreenWhisperAutofillInsight;
import android.service.personalcontext.insight.ScreenWhisperInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.view.autofill.AutofillId;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.ActivityTaskInfo;
import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;
import com.android.server.personalcontext.OperatingModeProvider;
import com.android.server.personalcontext.PersonalContextManagerInternal;
import com.android.server.personalcontext.RemoteAutofillSurface;
import com.android.server.personalcontext.ScreenWhisperSurface;
import com.android.server.wm.ActivityAssistInfo;
import com.android.server.wm.ActivityTaskManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ScreenWhisperRendererTest {
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String TEST_PACKAGE_NAME = "com.test.package";
    private static final int TEST_USER_ID = 10;

    @Mock private PackageManager mPackageManager;
    @Mock private Context mContext;
    @Mock private SystemService.TargetUser mUser;
    @Mock private UserHandle mUserHandle;
    @Mock private IScreenWhisperBridge mIScreenWhisperBridge;
    @Mock private IBinder mIBinder;
    @Mock private PermissionManager mPermissionManager;
    @Mock private Handler mHandler;
    @Mock private AccessController mAccessController;
    @Mock private PersonalContextManagerInternal mPersonalContextManagerInternal;
    @Mock private ActivityTaskManagerInternal mActivityTaskManagerInternal;
    @Mock private ActivityTaskInfo mMockActivityTask;

    private final FakeExecutor mFakeExecutor = new FakeExecutor();
    private final UUID mComponentId = UUID.randomUUID();

    private ScreenWhisperRenderer mScreenWhisperRenderer;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        when(mMockActivityTask.getTaskId()).thenReturn(ActivityTaskManager.INVALID_TASK_ID);
        when(mUser.getUserHandle()).thenReturn(mUserHandle);
        when(mUser.getUserIdentifier()).thenReturn(TEST_USER_ID);
        when(mUserHandle.getIdentifier()).thenReturn(TEST_USER_ID);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mContext.getSystemService(PermissionManager.class)).thenReturn(mPermissionManager);
        when(mContext.bindServiceAsUser(any(), any(), anyInt(), any())).thenReturn(true);
        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(true);
        when(mIBinder.queryLocalInterface(any())).thenReturn(mIScreenWhisperBridge);

        LocalServices.removeServiceForTest(PersonalContextManagerInternal.class);
        LocalServices.addService(
                PersonalContextManagerInternal.class, mPersonalContextManagerInternal);
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.addService(
                ActivityTaskManagerInternal.class, mActivityTaskManagerInternal);

        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PACKAGE_NAME;
        serviceInfo.name = "ScreenWhisperBridgeService";

        mScreenWhisperRenderer =
                new ScreenWhisperRenderer(
                        mContext,
                        mAccessController,
                        mComponentId,
                        serviceInfo,
                        mUser,
                        mFakeExecutor,
                        mHandler,
                        new OperatingModeProvider());
        mFakeExecutor.runAll();
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(PersonalContextManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
    }

    @Test
    public void testMintWhisperSurface_createsWhisperContextSurface() {
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask);

        assertThat(surface.getComponentId()).isEqualTo(mComponentId);
        assertThat(surface.getDestination().getDestinationSpec())
                .isEqualTo(ScreenWhisperDestinationSpec.INSTANCE);
    }

    @Test
    public void testMintAutofillSurface_createsRemoteAutofillContextSurface() {
        final AutofillId autofillId = new AutofillId(1);
        final ContextSurface surface =
                mScreenWhisperRenderer.mintAutofillSurface(autofillId, mMockActivityTask);

        assertThat(surface).isInstanceOf(RemoteAutofillSurface.class);
        assertThat(surface.getComponentId()).isEqualTo(mComponentId);
        assertThat(surface.getDestination().getDestinationSpec())
                .isEqualTo(RemoteAutofillDestinationSpec.INSTANCE);
        assertThat(((RemoteAutofillSurface) surface).getAutofillId()).isEqualTo(autofillId);
    }

    @Test
    public void testMintWhisperSurface_withActivityTaskInfo_createsScreenWhisperSurface() {
        final ActivityTaskInfo activityTask = new ActivityTaskInfo(null, 42);
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(activityTask);

        assertThat(surface).isInstanceOf(ScreenWhisperSurface.class);
        assertThat(((ScreenWhisperSurface) surface).getActivityTaskInfo()).isEqualTo(activityTask);
        assertThat(((ScreenWhisperSurface) surface).getActivityTaskInfo().getTaskId())
                .isEqualTo(42);
        assertThat(surface.getComponentId()).isEqualTo(mComponentId);
        assertThat(surface.getDestination().getDestinationSpec())
                .isEqualTo(ScreenWhisperDestinationSpec.INSTANCE);
    }

    @Test
    public void testMintAutofillSurface_withActivityTaskInfo_createsRemoteAutofillContextSurface() {
        final AutofillId autofillId = new AutofillId(1);
        final ActivityTaskInfo activityTask = new ActivityTaskInfo(null, 42);
        final ContextSurface surface =
                mScreenWhisperRenderer.mintAutofillSurface(autofillId, activityTask);

        assertThat(surface).isInstanceOf(RemoteAutofillSurface.class);
        assertThat(((RemoteAutofillSurface) surface).getActivityTaskInfo()).isEqualTo(activityTask);
        assertThat(((RemoteAutofillSurface) surface).getActivityTaskInfo().getTaskId())
                .isEqualTo(42);
        assertThat(((RemoteAutofillSurface) surface).getAutofillId()).isEqualTo(autofillId);
        assertThat(surface.getComponentId()).isEqualTo(mComponentId);
        assertThat(surface.getDestination().getDestinationSpec())
                .isEqualTo(RemoteAutofillDestinationSpec.INSTANCE);
    }

    @Test
    public void testRender_invalidContextSurface_noAction() throws Exception {
        final ContextSurface invalidSurface =
                new ContextSurface(mComponentId, mock(DestinationSpec.class));
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), invalidSurface);
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge, never()).showWhisper(any(), anyInt(), any());
        verify(mIScreenWhisperBridge, never())
                .showRemoteAutofill(any(), any(), any(), anyInt(), any());
    }

    @Test
    public void testRender_whisperSurface_validInsight_showsWhisper() throws Exception {
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge)
                .showWhisper(
                        any(ContextInsightWrapper.class),
                        eq(ActivityTaskManager.INVALID_TASK_ID),
                        any(IScreenWhisperBridgeCallback.class));
    }

    @Test
    public void testRender_whisperSurface_withActivityTaskInfo_passesTaskId()
            throws Exception {
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final ActivityTaskInfo activityTask = new ActivityTaskInfo(null, 42);
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(activityTask);

        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getTaskId()).thenReturn(42);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(mockAssistInfo));

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null),
                surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge)
                .showWhisper(
                        any(ContextInsightWrapper.class),
                        eq(42),
                        any(IScreenWhisperBridgeCallback.class));
    }

    @Test
    public void testRender_whisperSurface_invalidInsightType_noAction() throws Exception {
        final PromptInsight invalidInsight = createPromptInsight("hint");
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), invalidInsight, null), surface);
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge, never()).showWhisper(any(), anyInt(), any());
    }

    @Test
    public void testRender_remoteAutofillSurface_validInsight_showsRemoteAutofill()
            throws Exception {
        final ScreenWhisperAutofillInsight insight =
                createScreenWhisperAutofillInsight(createPromptInsight("hint"));
        final AutofillId autofillId = new AutofillId(123);
        final IBinder activityToken = new Binder();
        final ActivityId activityId = new ActivityId(456, activityToken);
        final ActivityTaskInfo activityTask = new ActivityTaskInfo(activityId, 456);
        final ContextSurface surface =
                mScreenWhisperRenderer.mintAutofillSurface(autofillId, activityTask);

        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(activityToken);
        when(mockAssistInfo.getTaskId()).thenReturn(456);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(mockAssistInfo));

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null),
                surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge).showRemoteAutofill(
                any(ContextInsightWrapper.class),
                eq(autofillId),
                eq(activityToken),
                eq(456),
                any(IScreenWhisperBridgeCallback.class));
    }

    @Test
    public void testRender_remoteAutofillSurface_invalidInsightType_noAction()
            throws Exception {
        final PromptInsight invalidInsight = createPromptInsight("hint");
        final AutofillId autofillId = new AutofillId(123);
        final ContextSurface surface =
                mScreenWhisperRenderer.mintAutofillSurface(autofillId, mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), invalidInsight, null), surface);
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge, never())
                .showRemoteAutofill(any(), any(), any(), anyInt(), any());
    }

    @Test
    public void testOnWhisperClicked_promptInsight_triggersPromptDisambiguation()
            throws Exception {
        final PromptInsight promptInsight = createPromptInsight("hint");
        final ScreenWhisperAutofillInsight insight =
                createScreenWhisperAutofillInsight(promptInsight);
        final ContextSurface surface =
                mScreenWhisperRenderer.mintAutofillSurface(new AutofillId(10), mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        final IScreenWhisperBridgeCallback callback = captureShowRemoteAutofillCallback();
        callback.onWhisperClicked();

        verify(mPersonalContextManagerInternal).triggerPromptDisambiguation(
                eq(promptInsight), any(), eq(TEST_USER_ID));
    }

    @Test
    public void testOnWhisperClicked_nullManagerInternal_noCrash() throws Exception {
        LocalServices.removeServiceForTest(PersonalContextManagerInternal.class);
        final PromptInsight promptInsight = createPromptInsight("hint");
        final ScreenWhisperAutofillInsight insight =
                createScreenWhisperAutofillInsight(promptInsight);

        mScreenWhisperRenderer.onWhisperClicked(
                insight,
                mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask),
                mMockActivityTask.getActivityId());

        verify(mPersonalContextManagerInternal, never())
                .triggerPromptDisambiguation(any(), any(), anyInt());
    }

    @Test
    public void testOnWhisperClicked_actionableInsight_sendsPendingIntent()
            throws Exception {
        final PendingIntent pendingIntent = mock(PendingIntent.class);
        final ActionableInsight actionableInsight =
                createActionableInsight(pendingIntent, "Title");
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(actionableInsight);

        mScreenWhisperRenderer.onWhisperClicked(
                insight,
                mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask),
                mMockActivityTask.getActivityId());

        final ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(pendingIntent).send(
                eq(mContext), eq(0), isNull(), isNull(), isNull(), isNull(),
                bundleCaptor.capture());
        final ActivityOptions activityOptions =
                ActivityOptions.fromBundle(bundleCaptor.getValue());
        assertThat(activityOptions.getPendingIntentBackgroundActivityStartMode())
                .isEqualTo(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
    }

    @Test
    public void testOnWhisperClicked_actionableInsight_appFunction_executesFunction()
            throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_APP_FUNCTIONS_SUPPORT);
        final RemoteAppFunctionAction appFunctionAction = mock(RemoteAppFunctionAction.class);
        final ExecuteAppFunctionRequest request = mock(ExecuteAppFunctionRequest.class);
        when(appFunctionAction.getRequest()).thenReturn(request);

        final InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setRemoteAppFunctionAction(appFunctionAction)
                        .build();
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("Title").build();
        final ActionableInsight actionableInsight =
                new ActionableInsight.Builder(actionDetails, displayDetails).build();
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(actionableInsight);

        final AppFunctionManager appFunctionManager = mock(AppFunctionManager.class);
        when(mContext.getSystemService(AppFunctionManager.class)).thenReturn(appFunctionManager);

        mScreenWhisperRenderer.onWhisperClicked(
                insight,
                mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask),
                mMockActivityTask.getActivityId());

        verify(appFunctionManager).executeAppFunction(
                eq(request), any(), any(), any());
    }

    @Test
    public void testRender_whisperSurface_reportsEventShow() throws Exception {
        final PromptInsight promptInsight = createPromptInsight("hint");
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(promptInsight);
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), surface);
        mFakeExecutor.runAll();

        verify(mPersonalContextManagerInternal).reportInsightEvent(
                eq(TEST_USER_ID), eq(insight), eq(InsightEvent.EVENT_SHOW));
    }

    @Test
    public void testOnWhisperClicked_reportsEventUserTap() throws Exception {
        final PromptInsight promptInsight = createPromptInsight("hint");
        final ScreenWhisperAutofillInsight insight =
                createScreenWhisperAutofillInsight(promptInsight);
        final ContextSurface surface =
                mScreenWhisperRenderer.mintAutofillSurface(new AutofillId(10), mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        final IScreenWhisperBridgeCallback callback = captureShowRemoteAutofillCallback();
        callback.onWhisperClicked();

        verify(mPersonalContextManagerInternal).reportInsightEvent(
                eq(TEST_USER_ID), eq(insight), eq(InsightEvent.EVENT_USER_TAP));
    }

    @Test
    public void testOnWhisperLongClicked_reportsAttributionAndLongPressEvents()
            throws Exception {
        final PromptInsight promptInsight = createPromptInsight("hint");
        final ScreenWhisperAutofillInsight insight =
                createScreenWhisperAutofillInsight(promptInsight);
        final ContextSurface surface =
                mScreenWhisperRenderer.mintAutofillSurface(new AutofillId(10), mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        final IScreenWhisperBridgeCallback callback = captureShowRemoteAutofillCallback();
        callback.onWhisperLongClicked();

        verify(mPersonalContextManagerInternal).reportInsightEvent(
                eq(TEST_USER_ID), eq(insight),
                eq(InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED));
        verify(mPersonalContextManagerInternal).reportInsightEvent(
                eq(TEST_USER_ID), eq(insight), eq(InsightEvent.EVENT_USER_LONG_PRESS));
    }

    private void connectBridgeService() {
        final ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        verify(mContext).bindServiceAsUser(
                any(), connectionCaptor.capture(), anyInt(), any());
        connectionCaptor.getValue().onServiceConnected(
                new ComponentName(TEST_PACKAGE_NAME, "ScreenWhisperBridgeService"),
                mIBinder);
    }

    private IScreenWhisperBridgeCallback captureShowRemoteAutofillCallback()
            throws RemoteException {
        final ArgumentCaptor<IScreenWhisperBridgeCallback> captor =
                ArgumentCaptor.forClass(IScreenWhisperBridgeCallback.class);
        verify(mIScreenWhisperBridge).showRemoteAutofill(
                any(), any(), any(), anyInt(), captor.capture());
        return captor.getValue();
    }

    private PromptInsight createPromptInsight(String title) {
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder(title).build();
        return new PromptInsight.Builder(displayDetails).build();
    }

    private ScreenWhisperInsight createScreenWhisperInsight(PromptInsight innerInsight) {
        return new ScreenWhisperInsight.Builder(innerInsight).build();
    }

    private ScreenWhisperInsight createScreenWhisperInsight(
            ActionableInsight innerInsight) {
        return new ScreenWhisperInsight.Builder(innerInsight).build();
    }

    private ScreenWhisperAutofillInsight createScreenWhisperAutofillInsight(
            PromptInsight innerInsight) {
        return new ScreenWhisperAutofillInsight.Builder(innerInsight).build();
    }

    private ActionableInsight createActionableInsight(
            PendingIntent pendingIntent, String title) {
        final InsightActionDetails actionDetails =
                new InsightActionDetails.Builder().setPendingIntent(pendingIntent).build();
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder(title).build();
        return new ActionableInsight.Builder(actionDetails, displayDetails).build();
    }

    @Test
    public void testOnHints_withConversationExitEvent_callsDismissWhisper()
            throws Exception {
        final ContextHint exitHint =
                new ConversationHint.Builder(
                                new ConversationEvent.ConversationExitEvent(
                                        "session-1", Instant.now(), Instant.now()))
                        .build();

        mScreenWhisperRenderer.onHints(Set.of(exitHint));
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge).dismissWhisper(WhisperDismissReason.CONVERSATION_EXIT);
    }

    @Test
    public void testOnHints_withContentCaptureExitEvent_callsDismissWhisper()
            throws Exception {
        final ContextHint exitHint =
                new ContentCaptureConversationHint.Builder(
                                new ContentCaptureConversationEvent.ConversationExitEvent(
                                        "session-1", Instant.now(), Instant.now()))
                        .build();

        mScreenWhisperRenderer.onHints(Set.of(exitHint));
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge).dismissWhisper(WhisperDismissReason.CONVERSATION_EXIT);
    }

    @Test
    public void testOnHints_withNonExitHint_doesNotCallDismissWhisper() throws Exception {
        final ContextHint nonExitHint = new BundleHint.Builder().build();

        mScreenWhisperRenderer.onHints(Set.of(nonExitHint));
        mFakeExecutor.runAll();

        verify(mContext, never()).bindServiceAsUser(any(), any(), anyInt(), any());
    }

    @Test
    public void testDismissWhisper_withExplicitReason_callsBridgeDismissWhisper() throws Exception {
        mScreenWhisperRenderer.dismissWhisper(WhisperDismissReason.ACTIVITY_MOVEMENT);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge).dismissWhisper(WhisperDismissReason.ACTIVITY_MOVEMENT);
    }

    @Test
    public void testRender_withActivityTask_targetNotVisiblyOnTop_dropsInsight()
            throws Exception {
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final ActivityTaskInfo targetTask = new ActivityTaskInfo(null, 200);
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(targetTask);

        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(new Binder());
        when(mockAssistInfo.getTaskId()).thenReturn(100);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(mockAssistInfo));

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, null);

        mScreenWhisperRenderer.render(params, surface);
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge, never()).showWhisper(any(), anyInt(), any());
    }

    @Test
    public void testRender_withActivityTask_targetVisiblyOnTop_showsWhisper()
            throws Exception {
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final IBinder activityToken = new Binder();
        final ActivityTaskInfo targetTask =
                new ActivityTaskInfo(new ActivityId(100, activityToken), 100);
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(targetTask);

        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(activityToken);
        when(mockAssistInfo.getTaskId()).thenReturn(100);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(mockAssistInfo));

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, null);

        mScreenWhisperRenderer.render(params, surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge)
                .showWhisper(
                        any(ContextInsightWrapper.class),
                        eq(100),
                        any(IScreenWhisperBridgeCallback.class));
    }

    @Test
    public void testRender_remoteAutofill_withActivityTask_targetNotVisiblyOnTop_dropsInsight()
            throws Exception {
        final ScreenWhisperAutofillInsight insight =
                createScreenWhisperAutofillInsight(createPromptInsight("hint"));
        final AutofillId autofillId = new AutofillId(123);
        final ActivityTaskInfo targetTask =
                new ActivityTaskInfo(new ActivityId(200, new Binder()), 200);
        final ContextSurface surface =
                mScreenWhisperRenderer.mintAutofillSurface(autofillId, targetTask);

        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(new Binder());
        when(mockAssistInfo.getTaskId()).thenReturn(100);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(mockAssistInfo));

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, null);

        mScreenWhisperRenderer.render(params, surface);
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge, never())
                .showRemoteAutofill(any(), any(), any(), anyInt(), any());
    }

    @Test
    public void testCheckWhisperCondition_targetStillVisiblyOnTop_doesNotDismissWhisper()
            throws Exception {
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final IBinder activityToken = new Binder();
        final ActivityTaskInfo targetTask =
                new ActivityTaskInfo(new ActivityId(100, activityToken), 100);
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(targetTask);

        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(activityToken);
        when(mockAssistInfo.getTaskId()).thenReturn(100);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(mockAssistInfo));

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, null);

        mScreenWhisperRenderer.render(params, surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        mScreenWhisperRenderer.checkWhisperCondition();
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge, never()).dismissWhisper(anyInt());
    }

    @Test
    public void testCheckWhisperCondition_targetNoLongerVisiblyOnTop_dismissesWhisper()
            throws Exception {
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final IBinder activityToken = new Binder();
        final ActivityTaskInfo targetTask =
                new ActivityTaskInfo(new ActivityId(100, activityToken), 100);
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(targetTask);

        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(activityToken);
        when(mockAssistInfo.getTaskId()).thenReturn(100);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(mockAssistInfo));

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, null);

        mScreenWhisperRenderer.render(params, surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        // Top activity changes
        final ActivityAssistInfo newTopInfo = mock(ActivityAssistInfo.class);
        when(newTopInfo.getShareableActivityToken()).thenReturn(new Binder());
        when(newTopInfo.getTaskId()).thenReturn(200);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(newTopInfo));

        mScreenWhisperRenderer.checkWhisperCondition();
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge).dismissWhisper(WhisperDismissReason.TASK_CHANGE);
    }

    @Test
    public void testCheckWhisperCondition_activityMoved_dismissesWithActivityMovement()
            throws Exception {
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final IBinder activityToken = new Binder();
        final ActivityTaskInfo targetTask =
                new ActivityTaskInfo(new ActivityId(100, activityToken), 100);
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(targetTask);

        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(activityToken);
        when(mockAssistInfo.getTaskId()).thenReturn(100);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(mockAssistInfo));

        final InsightRenderParams params =
                new InsightRenderParams(UUID.randomUUID(), insight, null);

        mScreenWhisperRenderer.render(params, surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        // Top activity changes within the same task (taskId = 100, different token)
        final ActivityAssistInfo newTopInfo = mock(ActivityAssistInfo.class);
        when(newTopInfo.getShareableActivityToken()).thenReturn(new Binder());
        when(newTopInfo.getTaskId()).thenReturn(100);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(newTopInfo));

        mScreenWhisperRenderer.checkWhisperCondition();
        mFakeExecutor.runAll();

        verify(mIScreenWhisperBridge).dismissWhisper(WhisperDismissReason.ACTIVITY_MOVEMENT);
    }

    @Test
    public void testShouldShow_nullAtmInternal_returnsFalse() {
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);

        assertThat(mScreenWhisperRenderer.shouldShow(mMockActivityTask)).isFalse();
    }

    @Test
    public void testShouldShow_nullAtmInternal_noTarget_returnsFalse() {
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        final ActivityTaskInfo noTarget =
                new ActivityTaskInfo(null, ActivityTaskManager.INVALID_TASK_ID);

        assertThat(mScreenWhisperRenderer.shouldShow(noTarget)).isFalse();
    }

    @Test
    public void testRender_nullAtmInternal_doesNotThrow() throws Exception {
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), surface);
        mFakeExecutor.runAll();

        verify(mActivityTaskManagerInternal, never()).registerTaskStackListener(any());
        assertThat(mScreenWhisperRenderer.getActiveActivityTask()).isNull();
        assertThat(mScreenWhisperRenderer.getTaskStackListener()).isNull();
    }

    @Test
    public void testIsVisiblyOnTop_emptyTopActivities_returnsFalse() {
        assertThat(mScreenWhisperRenderer.isVisiblyOnTop(null, 100, List.of())).isFalse();
    }

    @Test
    public void testIsVisiblyOnTop_matchingShareableActivityToken_returnsTrue() {
        final IBinder token = new Binder();
        final ActivityAssistInfo info = mock(ActivityAssistInfo.class);
        when(info.getShareableActivityToken()).thenReturn(token);
        when(info.getTaskId()).thenReturn(100);

        assertThat(
                mScreenWhisperRenderer.isVisiblyOnTop(
                        new ActivityId(100, token), 100, List.of(info)))
                .isTrue();
    }

    @Test
    public void testIsVisiblyOnTop_mismatchedShareableActivityToken_returnsFalse() {
        final IBinder token1 = new Binder();
        final IBinder token2 = new Binder();
        final ActivityAssistInfo info = mock(ActivityAssistInfo.class);
        when(info.getShareableActivityToken()).thenReturn(token1);
        when(info.getTaskId()).thenReturn(100);

        assertThat(
                mScreenWhisperRenderer.isVisiblyOnTop(
                        new ActivityId(100, token2), 100, List.of(info)))
                .isFalse();
    }

    @Test
    public void testIsVisiblyOnTop_nullActivityId_matchingTaskId_returnsTrue() {
        final ActivityAssistInfo info = mock(ActivityAssistInfo.class);
        when(info.getShareableActivityToken()).thenReturn(new Binder());
        when(info.getTaskId()).thenReturn(100);

        assertThat(mScreenWhisperRenderer.isVisiblyOnTop(null, 100, List.of(info))).isTrue();
    }

    @Test
    public void testIsVisiblyOnTop_nullActivityId_mismatchedTaskId_returnsFalse() {
        final ActivityAssistInfo info = mock(ActivityAssistInfo.class);
        when(info.getShareableActivityToken()).thenReturn(new Binder());
        when(info.getTaskId()).thenReturn(100);

        assertThat(mScreenWhisperRenderer.isVisiblyOnTop(null, 200, List.of(info))).isFalse();
    }

    @Test
    public void testShouldDismiss_matchingShareableActivityTokenAndTaskId_returnsNull() {
        final IBinder token = new Binder();
        final ActivityAssistInfo info = mock(ActivityAssistInfo.class);
        when(info.getShareableActivityToken()).thenReturn(token);
        when(info.getTaskId()).thenReturn(100);

        assertThat(
                mScreenWhisperRenderer.shouldDismiss(
                        new ActivityId(100, token), 100, List.of(info)))
                .isNull();
    }

    @Test
    public void testShouldDismiss_matchingTaskId_nullActivityId_returnsNull() {
        final ActivityAssistInfo info = mock(ActivityAssistInfo.class);
        when(info.getShareableActivityToken()).thenReturn(new Binder());
        when(info.getTaskId()).thenReturn(100);

        assertThat(mScreenWhisperRenderer.shouldDismiss(null, 100, List.of(info))).isNull();
    }

    @Test
    public void testShouldDismiss_mismatchedTaskId_returnsTaskChange() {
        final IBinder token = new Binder();
        final ActivityAssistInfo info = mock(ActivityAssistInfo.class);
        when(info.getShareableActivityToken()).thenReturn(token);
        when(info.getTaskId()).thenReturn(200);

        assertThat(
                mScreenWhisperRenderer.shouldDismiss(
                        new ActivityId(100, token), 100, List.of(info)))
                .isEqualTo(WhisperDismissReason.TASK_CHANGE);
    }

    @Test
    public void testShouldDismiss_matchingTaskId_mismatchedShareableActivityToken_returnsActivityMovement() {
        final IBinder token1 = new Binder();
        final IBinder token2 = new Binder();
        final ActivityAssistInfo info = mock(ActivityAssistInfo.class);
        when(info.getShareableActivityToken()).thenReturn(token1);
        when(info.getTaskId()).thenReturn(100);

        assertThat(
                mScreenWhisperRenderer.shouldDismiss(
                        new ActivityId(100, token2), 100, List.of(info)))
                .isEqualTo(WhisperDismissReason.ACTIVITY_MOVEMENT);
    }

    @Test
    public void testShouldDismiss_nullShareableActivityToken_returnsActivityMovement() {
        final ActivityAssistInfo info = mock(ActivityAssistInfo.class);
        when(info.getShareableActivityToken()).thenReturn(null);
        when(info.getTaskId()).thenReturn(100);

        assertThat(
                mScreenWhisperRenderer.shouldDismiss(
                        new ActivityId(100, new Binder()), 100, List.of(info)))
                .isEqualTo(WhisperDismissReason.ACTIVITY_MOVEMENT);
    }


    @Test
    public void testShouldDismiss_emptyTopActivities_nullActivityId_returnsNull() {
        assertThat(mScreenWhisperRenderer.shouldDismiss(null, 100, List.of())).isNull();
    }

    @Test
    public void testShouldDismiss_emptyTopActivities_nonNullActivityId_returnsActivityMovement() {
        assertThat(
                mScreenWhisperRenderer.shouldDismiss(
                        new ActivityId(100, new Binder()), 100, List.of()))
                .isEqualTo(WhisperDismissReason.ACTIVITY_MOVEMENT);
    }

    @Test
    public void testShouldDismiss_activityTask_noTarget_returnsNull() {
        final ActivityTaskInfo noTarget =
                new ActivityTaskInfo(null, ActivityTaskManager.INVALID_TASK_ID);

        assertThat(mScreenWhisperRenderer.shouldDismiss(noTarget, List.of())).isNull();
    }

    @Test
    public void testShouldDismiss_activityTask_emptyTopActivities_returnsTaskChange() {
        final ActivityTaskInfo taskOnly =
                new ActivityTaskInfo(null, 100);

        assertThat(mScreenWhisperRenderer.shouldDismiss(taskOnly, List.of()))
                .isEqualTo(WhisperDismissReason.TASK_CHANGE);
    }

    @Test
    public void testShouldDismiss_activityTask_emptyTopActivities_returnsActivityMovement() {
        final ActivityTaskInfo targetTask =
                new ActivityTaskInfo(new ActivityId(100, new Binder()), 100);

        assertThat(mScreenWhisperRenderer.shouldDismiss(targetTask, List.of()))
                .isEqualTo(WhisperDismissReason.ACTIVITY_MOVEMENT);
    }

    @Test
    public void testShouldShow_noTarget_returnsTrue() {
        final ActivityTaskInfo noTarget =
                new ActivityTaskInfo(null, ActivityTaskManager.INVALID_TASK_ID);

        assertThat(mScreenWhisperRenderer.shouldShow(noTarget)).isTrue();
    }

    @Test
    public void testShouldShow_targetVisiblyOnTop_returnsTrue() {
        final IBinder activityToken = new Binder();
        final ActivityTaskInfo targetTask =
                new ActivityTaskInfo(new ActivityId(100, activityToken), 100);

        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(activityToken);
        when(mockAssistInfo.getTaskId()).thenReturn(100);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(mockAssistInfo));

        assertThat(mScreenWhisperRenderer.shouldShow(targetTask)).isTrue();
    }

    @Test
    public void testShouldShow_targetNotVisiblyOnTop_returnsFalse() {
        final ActivityTaskInfo targetTask =
                new ActivityTaskInfo(new ActivityId(100, new Binder()), 100);

        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(new Binder());
        when(mockAssistInfo.getTaskId()).thenReturn(200);
        when(mActivityTaskManagerInternal.getTopVisibleActivities())
                .thenReturn(List.of(mockAssistInfo));

        assertThat(mScreenWhisperRenderer.shouldShow(targetTask)).isFalse();
    }

    @Test
    public void testDismissWhisper_unregistersTaskStackListener() throws Exception {
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), surface);
        mFakeExecutor.runAll();
        verify(mActivityTaskManagerInternal).registerTaskStackListener(any());
        assertThat(mScreenWhisperRenderer.getTaskStackListener()).isNotNull();

        mScreenWhisperRenderer.dismissWhisper(WhisperDismissReason.TASK_CHANGE);
        mFakeExecutor.runAll();
        verify(mActivityTaskManagerInternal).unregisterTaskStackListener(any());
        assertThat(mScreenWhisperRenderer.getTaskStackListener()).isNull();
    }

    @Test
    public void testOnWhisperDismissed_unregistersTaskStackListener() throws Exception {
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), surface);
        mFakeExecutor.runAll();
        connectBridgeService();
        mFakeExecutor.runAll();

        final ArgumentCaptor<IScreenWhisperBridgeCallback> callbackCaptor =
                ArgumentCaptor.forClass(IScreenWhisperBridgeCallback.class);
        verify(mIScreenWhisperBridge)
                .showWhisper(any(), anyInt(), callbackCaptor.capture());

        callbackCaptor.getValue().onWhisperDismissed();
        mFakeExecutor.runAll();

        verify(mActivityTaskManagerInternal).unregisterTaskStackListener(any());
        assertThat(mScreenWhisperRenderer.getTaskStackListener()).isNull();
    }

    @Test
    public void testRelease_unregistersTaskStackListener() throws Exception {
        final ScreenWhisperInsight insight =
                createScreenWhisperInsight(createPromptInsight("hint"));
        final ContextSurface surface = mScreenWhisperRenderer.mintWhisperSurface(mMockActivityTask);

        mScreenWhisperRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), surface);
        mFakeExecutor.runAll();
        verify(mActivityTaskManagerInternal).registerTaskStackListener(any());
        assertThat(mScreenWhisperRenderer.getTaskStackListener()).isNotNull();

        mScreenWhisperRenderer.release();
        mFakeExecutor.runAll();
        verify(mActivityTaskManagerInternal).unregisterTaskStackListener(any());
        assertThat(mScreenWhisperRenderer.getTaskStackListener()).isNull();
    }

}
