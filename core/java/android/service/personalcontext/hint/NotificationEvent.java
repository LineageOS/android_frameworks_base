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

package android.service.personalcontext.hint;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.app.NotificationChannel;
import android.os.Parcel;
import android.service.notification.NotificationAssistantService;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.service.personalcontext.Flags;

import com.android.internal.annotations.VisibleForTesting;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Base class for notification-related events. These events mirror the callbacks in
 * {@link NotificationListenerService}.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
public abstract class NotificationEvent {
    /**
     * Indicates an attempt to unbundle an unknown event type.
     */
    @Hide
    static final int EVENT_TYPE_UNKNOWN = -1;

    /**
     * Indicates a notification was posted. Corresponds to {@link NotificationEnqueuedEvent}.
     */
    @Hide
    @VisibleForTesting
    public static final int EVENT_TYPE_ENQUEUED = 1;

    /**
     * Indicates a notification was removed. Corresponds to {@link NotificationRemovedEvent}.
     */
    @Hide
    static final int EVENT_TYPE_REMOVED = 2;

    /**
     * Enumeration of notification event types.
     */
    @Hide
    @IntDef(prefix = {"EVENT_TYPE_"}, value = {EVENT_TYPE_UNKNOWN, EVENT_TYPE_ENQUEUED,
            EVENT_TYPE_REMOVED})
    @Retention(RetentionPolicy.SOURCE)
    public @interface EventType {
    }

    NotificationEvent() {
    }

    /**
     * @return {@link EventType} of this notification event.
     */
    @Hide
    @VisibleForTesting
    @EventType
    public abstract int getEventType();

    /** Implementations should implement this to store their data into a {@link Parcel}. */
    void writeToParcelImpl(Parcel dest, int flags) {}

    final void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(getEventType());
        writeToParcelImpl(dest, flags);
    }

    static NotificationEvent readFromParcel(Parcel src) {
        final int eventType = src.readInt();
        return switch (eventType) {
            case EVENT_TYPE_ENQUEUED -> new NotificationEnqueuedEvent(src);
            case EVENT_TYPE_REMOVED -> new NotificationRemovedEvent(src);
            default -> new NotificationEvent() {
                @Override
                public int getEventType() {
                    return EVENT_TYPE_UNKNOWN;
                }
            };
        };
    }

    /**
     * An event representing a notification being enqueued in preparation for being posted.
     *
     * @see NotificationAssistantService#onNotificationEnqueued(StatusBarNotification,
     * NotificationChannel, NotificationListenerService.RankingMap)
     */
    @FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
    public static final class NotificationEnqueuedEvent extends NotificationEvent {
        private final StatusBarNotification mStatusBarNotification;
        private final NotificationChannel mNotificationChannel;
        private final NotificationListenerService.RankingMap mRankingMap;

        /**
         * Creates a new {@link NotificationEnqueuedEvent}.
         *
         * @param statusBarNotification {@link StatusBarNotification} that was just enqueued.
         * @param channel the {@link NotificationChannel} of the notification.
         * @param rankingMap ranking information for active notifications, including the newly
         *                   enqueued one.
         * @see NotificationAssistantService#onNotificationEnqueued(StatusBarNotification,
         * NotificationChannel, NotificationListenerService.RankingMap)
         */
        public NotificationEnqueuedEvent(@NonNull StatusBarNotification statusBarNotification,
                @NonNull NotificationChannel channel,
                @NonNull NotificationListenerService.RankingMap rankingMap) {
            mStatusBarNotification = statusBarNotification;
            mNotificationChannel = channel;
            mRankingMap = rankingMap;
        }

        /**
         * Creates a new {@link NotificationEnqueuedEvent} from a parcel. The parcel should come
         * from a call to {@link #writeToParcelImpl}.
         */
        @Hide
        NotificationEnqueuedEvent(@NonNull Parcel src) {
            mStatusBarNotification = src.readParcelable(null, StatusBarNotification.class);
            mNotificationChannel = src.readParcelable(null, NotificationChannel.class);
            mRankingMap = src.readParcelable(null, NotificationListenerService.RankingMap.class);
        }

        @Override
        void writeToParcelImpl(Parcel dest, int flags) {
            dest.writeParcelable(mStatusBarNotification, flags);
            dest.writeParcelable(mNotificationChannel, flags);
            dest.writeParcelable(mRankingMap, flags);
        }

        /**
         * @return {@link StatusBarNotification} associated with this event.
         */
        @NonNull
        public StatusBarNotification getStatusBarNotification() {
            return mStatusBarNotification;
        }

        /**
         * @return {@link NotificationChannel} the notification was posted to.
         */
        @NonNull
        public NotificationChannel getNotificationChannel() {
            return mNotificationChannel;
        }

        /**
         * @return {@link NotificationListenerService.RankingMap} associated with this event.
         */
        @NonNull
        public NotificationListenerService.RankingMap getRankingMap() {
            return mRankingMap;
        }

        @Override
        @EventType
        public int getEventType() {
            return EVENT_TYPE_ENQUEUED;
        }
    }

    /**
     * An event representing a notification being removed.
     *
     * @see NotificationListenerService#onNotificationRemoved(StatusBarNotification,
     * NotificationListenerService.RankingMap, int)
     */
    @FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
    public static final class NotificationRemovedEvent extends NotificationEvent {
        private final StatusBarNotification mStatusBarNotification;
        private final NotificationListenerService.RankingMap mRankingMap;
        @NotificationListenerService.NotificationCancelReason
        private final int mReason;

        /**
         * Creates a new {@link NotificationRemovedEvent}.
         *
         * @param statusBarNotification {@link StatusBarNotification} that was just removed.
         * @param rankingMap ranking information for currently active notifications.
         * @param reason reason code explaining why the notification was removed.
         * @see NotificationListenerService#onNotificationRemoved(StatusBarNotification,
         * NotificationListenerService.RankingMap, int)
         */
        public NotificationRemovedEvent(@NonNull StatusBarNotification statusBarNotification,
                @NonNull NotificationListenerService.RankingMap rankingMap,
                @NotificationListenerService.NotificationCancelReason int reason) {
            mStatusBarNotification = statusBarNotification;
            mRankingMap = rankingMap;
            mReason = reason;
        }

        /**
         * Creates a new {@link NotificationRemovedEvent} from a parcel. The parcel should come from
         * a call to {@link #writeToParcelImpl}.
         */
        @Hide
        NotificationRemovedEvent(@NonNull Parcel src) {
            mStatusBarNotification = src.readParcelable(null, StatusBarNotification.class);
            mRankingMap = src.readParcelable(null, NotificationListenerService.RankingMap.class);
            mReason = src.readInt();
        }

        @Override
        void writeToParcelImpl(Parcel dest, int flags) {
            dest.writeParcelable(mStatusBarNotification, flags);
            dest.writeParcelable(mRankingMap, flags);
            dest.writeInt(mReason);
        }

        /**
         * @return {@link StatusBarNotification} associated with this event.
         */
        @NonNull
        public StatusBarNotification getStatusBarNotification() {
            return mStatusBarNotification;
        }

        /**
         * @return {@link NotificationListenerService.RankingMap} associated with this event.
         */
        @NonNull
        public NotificationListenerService.RankingMap getRankingMap() {
            return mRankingMap;
        }

        /**
         * @return reason code for why the notification was removed.
         */
        @NotificationListenerService.NotificationCancelReason
        public int getReason() {
            return mReason;
        }

        @Override
        @EventType
        public int getEventType() {
            return EVENT_TYPE_REMOVED;
        }
    }
}
