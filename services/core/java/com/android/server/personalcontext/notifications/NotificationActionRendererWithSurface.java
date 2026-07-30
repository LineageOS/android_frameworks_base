/*
 * Copyright (C) 2025 The Android Open Source Project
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
import android.annotation.Hide;
import android.annotation.NonNull;
import android.app.Notification;
import android.app.personalcontext.destination.NotificationDestinationSpec;
import android.os.Bundle;
import android.service.notification.Adjustment;
import android.service.notification.StatusBarNotification;
import android.service.personalcontext.insight.ActionableInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.DisplayInsight;
import android.service.personalcontext.insight.ListInsight;
import android.util.Log;
import android.util.Slog;

import com.android.server.notification.NotificationManagerInternal;
import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;
import com.android.server.personalcontext.component.Renderer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * A {@link Renderer} that adds contextual {@link Notification.Action}s or text replies
 * to a {@link StatusBarNotification} based on a given {@link ContextInsight}.
 *
 * <p>This renderer inspects the provided {@link ContextInsight} to identify the target notification
 * and the type of action to be added. It then constructs the appropriate action or reply and
 * applies it to the notification using an {@link Adjustment}. This renderer can handle a single
 * {@link ActionableInsight}, {@link DisplayInsight} or a {@link ListInsight} of them. When
 * processing an {@link ListInsight}, it groups insights by notification and creates a single
 * {@link Adjustment} per notification.
 */
@Hide
public class NotificationActionRendererWithSurface implements Renderer {
    private static final String TAG = "NotifActionRenderer";

    static final int MAX_NOTIFICATION_ACTIONS = 4;
    static final int MAX_TEXT_REPLIES = 5;

    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    /** Explanations are not used by the system, therefore we do not provide one. */
    private static final String NO_EXPLANATION = "";

    private final NotificationManagerInternal mNotificationManagerInternal;
    private final NotificationActionFactory mNotificationActionFactory;
    private final UUID mComponentId = UUID.randomUUID();

    public NotificationActionRendererWithSurface(
            NotificationManagerInternal nmi,
            NotificationActionFactory notificationActionFactory) {
        mNotificationManagerInternal = nmi;
        mNotificationActionFactory = notificationActionFactory;
    }

    @Override
    public void render(
            @NonNull InsightRenderParams params,
            @NonNull ContextSurface contextSurface) {
        final ContextInsight insight = params.getInsight();
        if (mNotificationManagerInternal == null) {
            Slog.e(TAG, "NotificationManagerInternal not found.");
            return;
        }

        if (!(contextSurface instanceof NotificationContextSurface)) {
            Slog.e(TAG, "Invalid ContextSurface");
            return;
        }

        if (!NotificationDestinationSpec.INSTANCE.validate(
                android.service.personalcontext.insight.InsightConversionUtils.toApp(insight))) {
            Slog.e(TAG, "Insight does not match expected structure: " + insight);
            return;
        }

        final Collection<ContextInsight> insights;
        if (insight instanceof ListInsight listInsight) {
            insights = listInsight.getInsights();
        } else {
            insights = List.of(insight);
        }

        final StatusBarNotification sbn = ((NotificationContextSurface) contextSurface).mSbn;
        final List<Notification.Action> actions = new ArrayList<>();
        final List<CharSequence> replies = new ArrayList<>();

        for (ContextInsight child : insights) {
            if (child instanceof ActionableInsight actionableInsight) {
                if (actions.size() >= MAX_NOTIFICATION_ACTIONS) continue;

                // If we have an ActionableInsight then add an action to the adjustment.
                final Notification.Action action =
                        mNotificationActionFactory.createNotificationAction(actionableInsight);

                if (action != null) {
                    actions.add(action);
                }

            } else if (child instanceof DisplayInsight displayInsight) {
                if (replies.size() >= MAX_TEXT_REPLIES) continue;

                // If we have a DisplayInsight then add a reply to the adjustment.
                final CharSequence reply = displayInsight.getDetails().getTitle();
                if (reply != null) {
                    replies.add(reply);
                }
            }
        }

        if (actions.isEmpty() && replies.isEmpty()) {
            if (DEBUG) {
                Slog.d(TAG, "No relevant insights to render from: " + insight);
            }
            return;
        }

        mNotificationManagerInternal.requestSystemAdjustments(
                List.of(createAdjustment(sbn, actions, replies)));
    }

    /**
     * Creates a {@link Notification.Action} from the provided {@link ActionableInsight}.
     *
     * <p>This method extracts the action intent, title, and icon from the insight. If the title or
     * icon are not available in the insight, it falls back to using the application's label and
     * icon.
     *
     * @return A {@link Notification.Action} if it can be created, or {@code null} otherwise.
     */
    @NonNull
    private Adjustment createAdjustment(
            StatusBarNotification sbn,
            List<Notification.Action> actions,
            List<CharSequence> textReplies) {
        final Bundle signals = new Bundle();

        if (!actions.isEmpty()) {
            signals.putParcelableArrayList(
                    Adjustment.KEY_CONTEXTUAL_ACTIONS, new ArrayList<>(actions));
        }

        if (!textReplies.isEmpty()) {
            signals.putCharSequenceArrayList(
                    Adjustment.KEY_TEXT_REPLIES, new ArrayList<>(textReplies));
        }

        return new Adjustment(
                sbn.getPackageName(), sbn.getKey(), signals, NO_EXPLANATION, sbn.getUser());
    }

    @Override
    public UUID getComponentId() {
        return mComponentId;
    }

    /** Mints a surfafe that can be used to render notification adjustments. */
    public ContextSurface mintSurface(StatusBarNotification sbn) {
        return new NotificationContextSurface(mComponentId, sbn);
    }

    private static class NotificationContextSurface extends ContextSurface {
        private final StatusBarNotification mSbn;

        protected NotificationContextSurface(
                UUID componentId,
                StatusBarNotification sbn) {
            super(componentId, NotificationDestinationSpec.INSTANCE);
            mSbn = sbn;
        }
    }
}
