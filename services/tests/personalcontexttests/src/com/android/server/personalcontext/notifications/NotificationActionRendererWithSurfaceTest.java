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

package com.android.server.personalcontext.notifications;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.personalcontext.destination.NotificationDestinationSpec;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.service.notification.Adjustment;
import android.service.notification.StatusBarNotification;
import android.service.personalcontext.insight.ActionableInsight;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.DisplayInsight;
import android.service.personalcontext.insight.InsightActionDetails;
import android.service.personalcontext.insight.InsightDisplayDetails;
import android.service.personalcontext.insight.NotificationInsight;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.notification.NotificationManagerInternal;
import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class NotificationActionRendererWithSurfaceTest {
    private static final Icon FAKE_ICON = Icon.createWithResource("pkg", 123);

    private Context mContext;
    private NotificationActionRendererWithSurface mRenderer;
    private StatusBarNotification mSbn;

    @Mock
    private NotificationManagerInternal mNotificationManagerInternal;
    @Mock
    private NotificationActionFactory mNotificationActionFactory;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mRenderer =
                new NotificationActionRendererWithSurface(
                        mNotificationManagerInternal, mNotificationActionFactory);
        mSbn = createStatusBarNotification("pkg", 0, "tag");
    }

    @Test
    public void testRender_nullNotificationManagerInternal_noCrash() {
        NotificationActionRendererWithSurface renderer =
                new NotificationActionRendererWithSurface(null, mNotificationActionFactory);
        ContextSurface surface = renderer.mintSurface(mSbn);
        NotificationInsight insight = new NotificationInsight.Builder().build();

        renderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        verify(mNotificationManagerInternal, never()).requestSystemAdjustments(any());
    }

    @Test
    public void testRender_invalidContextSurface_noAction() {
        ContextSurface invalidSurface = mock(ContextSurface.class);
        NotificationInsight insight =
                new NotificationInsight.Builder()
                        .addChildInsight(createActionableInsight("Test Title", FAKE_ICON))
                        .build();

        mRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), insight, null), invalidSurface);

        verify(mNotificationManagerInternal, never()).requestSystemAdjustments(any());
    }

    @Test
    public void testRender_notNotificationInsight_noAction() {
        ContextSurface surface = mRenderer.mintSurface(mSbn);
        ContextInsight insight = new BundleInsight.Builder().build();

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        verify(mNotificationManagerInternal, never()).requestSystemAdjustments(any());
    }

    @Test
    public void testRender_notificationInsightWithActionableInsight_requestsAdjustment() {
        mockActionFactoryCreatesAction();
        ActionableInsight actionableInsight = createActionableInsight("Test Action", FAKE_ICON);
        NotificationInsight insight =
                new NotificationInsight.Builder().addChildInsight(actionableInsight).build();
        ContextSurface surface = mRenderer.mintSurface(mSbn);

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        List<Adjustment> adjustments = captureAdjustments();
        assertThat(adjustments).hasSize(1);
        Adjustment adjustment = adjustments.get(0);
        assertThat(adjustment.getPackage()).isEqualTo("pkg");
        assertThat(adjustment.getKey()).isEqualTo(mSbn.getKey());

        ArrayList<Notification.Action> actions = getActionsFromAdjustment(adjustment);
        assertThat(actions).hasSize(1);
        Notification.Action action = actions.get(0);
        assertThat(action.title.toString()).isEqualTo("Test Action");
    }

    @Test
    public void testRender_notificationInsightWithDisplayInsight_requestsAdjustment() {
        DisplayInsight displayInsight = createDisplayInsight("Test Reply");
        NotificationInsight insight =
                new NotificationInsight.Builder().addChildInsight(displayInsight).build();
        ContextSurface surface = mRenderer.mintSurface(mSbn);

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        List<Adjustment> adjustments = captureAdjustments();
        assertThat(adjustments).hasSize(1);
        Adjustment adjustment = adjustments.get(0);
        assertThat(adjustment.getPackage()).isEqualTo("pkg");
        assertThat(adjustment.getKey()).isEqualTo(mSbn.getKey());

        ArrayList<CharSequence> replies = getRepliesFromAdjustment(adjustment);
        assertThat(replies).containsExactly("Test Reply");
    }

    @Test
    public void testRender_notificationInsightWithBothActionsAndReplies_requestsAdjustment() {
        mockActionFactoryCreatesAction();
        ActionableInsight actionableInsight = createActionableInsight("Test Action", FAKE_ICON);
        DisplayInsight displayInsight = createDisplayInsight("Test Reply");
        NotificationInsight insight =
                new NotificationInsight.Builder()
                        .addChildInsight(actionableInsight)
                        .addChildInsight(displayInsight)
                        .build();
        ContextSurface surface = mRenderer.mintSurface(mSbn);

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        List<Adjustment> adjustments = captureAdjustments();
        assertThat(adjustments).hasSize(1);
        Adjustment adjustment = adjustments.get(0);

        ArrayList<Notification.Action> actions = getActionsFromAdjustment(adjustment);
        assertThat(actions).hasSize(1);
        assertThat(actions.get(0).title.toString()).isEqualTo("Test Action");

        ArrayList<CharSequence> replies = getRepliesFromAdjustment(adjustment);
        assertThat(replies).containsExactly("Test Reply");
    }

    @Test
    public void testRender_actionableInsightFactoryReturnsNull_noAdjustmentIfEmpty() {
        when(mNotificationActionFactory.createNotificationAction(any())).thenReturn(null);
        ActionableInsight actionableInsight = createActionableInsight("Test Action", FAKE_ICON);
        NotificationInsight insight =
                new NotificationInsight.Builder().addChildInsight(actionableInsight).build();
        ContextSurface surface = mRenderer.mintSurface(mSbn);

        mRenderer.render(new InsightRenderParams(UUID.randomUUID(), insight, null), surface);

        verify(mNotificationManagerInternal, never()).requestSystemAdjustments(any());
    }

    @Test
    public void testRender_capsMaxActionsAtFour() {
        mockActionFactoryCreatesAction();
        NotificationInsight.Builder builder = new NotificationInsight.Builder();
        for (int i = 0; i < 6; i++) {
            builder.addChildInsight(createActionableInsight("Action " + i, FAKE_ICON));
        }
        ContextSurface surface = mRenderer.mintSurface(mSbn);

        mRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), builder.build(), null), surface);

        List<Adjustment> adjustments = captureAdjustments();
        assertThat(adjustments).hasSize(1);
        ArrayList<Notification.Action> actions = getActionsFromAdjustment(adjustments.get(0));
        assertThat(actions).hasSize(NotificationActionRendererWithSurface.MAX_NOTIFICATION_ACTIONS);
    }

    @Test
    public void testRender_capsMaxRepliesAtFive() {
        NotificationInsight.Builder builder = new NotificationInsight.Builder();
        for (int i = 0; i < 7; i++) {
            builder.addChildInsight(createDisplayInsight("Reply " + i));
        }
        ContextSurface surface = mRenderer.mintSurface(mSbn);

        mRenderer.render(
                new InsightRenderParams(UUID.randomUUID(), builder.build(), null), surface);

        List<Adjustment> adjustments = captureAdjustments();
        assertThat(adjustments).hasSize(1);
        ArrayList<CharSequence> replies = getRepliesFromAdjustment(adjustments.get(0));
        assertThat(replies).hasSize(NotificationActionRendererWithSurface.MAX_TEXT_REPLIES);
    }

    @Test
    public void testMintSurface_createsNotificationContextSurface() {
        ContextSurface surface = mRenderer.mintSurface(mSbn);

        assertThat(surface.getComponentId()).isEqualTo(mRenderer.getComponentId());
        assertThat(surface.getDestination().getDestinationSpec())
                .isEqualTo(NotificationDestinationSpec.INSTANCE);
    }

    private StatusBarNotification createStatusBarNotification(String pkg, int id, String tag) {
        return new StatusBarNotification(
                pkg,
                "opPkg",
                id,
                tag,
                /* uid= */ 0,
                /* initialPid= */ 0,
                new Notification(),
                mContext.getUser(),
                /* overrideGroupKey= */ null,
                /* postTime= */ 0);
    }

    private ActionableInsight createActionableInsight(String title, Icon icon) {
        InsightActionDetails actionDetails =
                new InsightActionDetails.Builder()
                        .setPendingIntent(mock(PendingIntent.class))
                        .build();
        InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder(title, icon).build();
        return new ActionableInsight.Builder(actionDetails, displayDetails).build();
    }

    private DisplayInsight createDisplayInsight(String title) {
        InsightDisplayDetails displayDetails = new InsightDisplayDetails.Builder(title).build();
        return new DisplayInsight.Builder(displayDetails).build();
    }

    private List<Adjustment> captureAdjustments() {
        ArgumentCaptor<List<Adjustment>> captor = ArgumentCaptor.forClass(List.class);
        verify(mNotificationManagerInternal).requestSystemAdjustments(captor.capture());
        return captor.getValue();
    }

    private ArrayList<Notification.Action> getActionsFromAdjustment(Adjustment adjustment) {
        return adjustment
                .getSignals()
                .getParcelableArrayList(
                        Adjustment.KEY_CONTEXTUAL_ACTIONS, Notification.Action.class);
    }

    private ArrayList<CharSequence> getRepliesFromAdjustment(Adjustment adjustment) {
        return adjustment.getSignals().getCharSequenceArrayList(Adjustment.KEY_TEXT_REPLIES);
    }

    private void mockActionFactoryCreatesAction() {
        when(mNotificationActionFactory.createNotificationAction(any(ActionableInsight.class)))
                .thenAnswer(
                        invocation -> {
                            ActionableInsight insight = invocation.getArgument(0);
                            return new Notification.Action.Builder(
                                    insight.getDisplayDetails().getIcon(),
                                    insight.getDisplayDetails().getTitle(),
                                    PendingIntent.getActivity(
                                            mContext,
                                            0,
                                            new Intent("ACTION"),
                                            PendingIntent.FLAG_IMMUTABLE))
                                    .build();
                        });
    }
}
