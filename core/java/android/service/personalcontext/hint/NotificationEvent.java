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

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.NotificationChannel;
import android.os.Bundle;
import android.os.Parcel;
import android.service.notification.NotificationAssistantService;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.service.personalcontext.Flags;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.Preconditions;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Base class for notification-related events. These events mirror the callbacks in {@link
 * NotificationListenerService}.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
public abstract class NotificationEvent {
    /** Bundle key containing the type of the event. */
    private static final String KEY_EVENT_TYPE = "key_event_type";

    /**
     * Bundle key containing the {@link Bundle} representation of the event, retrieved through
     * {@link #toBundleImpl()}.
     */
    private static final String KEY_EVENT_DATA = "key_event_data";

    /** Indicates an attempt to unbundle an unknown event type. */
    @Hide static final int EVENT_TYPE_UNKNOWN = -1;

    /** Indicates a notification was posted. Corresponds to {@link NotificationEnqueuedEvent}. */
    @Hide @VisibleForTesting public static final int EVENT_TYPE_ENQUEUED = 1;

    /** Indicates a notification was removed. Corresponds to {@link NotificationRemovedEvent}. */
    @Hide static final int EVENT_TYPE_REMOVED = 2;

    /** Enumeration of notification event types. */
    @Hide
    @IntDef(
            prefix = {"EVENT_TYPE_"},
            value = {EVENT_TYPE_UNKNOWN, EVENT_TYPE_ENQUEUED, EVENT_TYPE_REMOVED})
    @Retention(RetentionPolicy.SOURCE)
    public @interface EventType {}

    NotificationEvent() {}

    /**
     * @return {@link EventType} of this notification event.
     */
    @Hide
    @VisibleForTesting
    @EventType
    public abstract int getEventType();

    /** Returns the details of the notification associated with this event. */
    @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
    @NonNull
    public abstract NotificationDetails getNotificationDetails();

    /** Event type implementations should implement this to store their data into a bundle. */
    @NonNull
    abstract Bundle toBundleImpl();

    /**
     * Creates a compatibility bundle containing data members that are present in the
     * service-side class but not the app-side class.
     */
    @Hide
    @NonNull
    public abstract Bundle createCompatBundle();

    /** Writes the event data to a {@link Bundle}. */
    @NonNull
    Bundle toBundle() {
        final Bundle bundle = new Bundle();
        bundle.putInt(KEY_EVENT_TYPE, getEventType());
        bundle.putBundle(KEY_EVENT_DATA, toBundleImpl());
        return bundle;
    }

    /** Implementations should implement this to store their data into a {@link Parcel}. */
    void writeToParcelImpl(Parcel dest, int flags) {}

    final void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(getEventType());
        writeToParcelImpl(dest, flags);
    }

    @Nullable
    static NotificationEvent readFromParcel(Parcel src) {
        final int eventType = src.readInt();
        return switch (eventType) {
            case EVENT_TYPE_ENQUEUED -> new NotificationEnqueuedEvent(src);
            case EVENT_TYPE_REMOVED -> new NotificationRemovedEvent(src);
            default -> null;
        };
    }

    /**
     * Unbundles a notification event into the correct subclass of event based on the event type.
     *
     * <p>Bundle should have come from {@link #toBundle()} and must contain keys {@link
     * #KEY_EVENT_TYPE} and {@link #KEY_EVENT_DATA}.
     */
    @Nullable
    static NotificationEvent fromBundle(@NonNull Bundle bundle) {
        final int eventType = bundle.getInt(KEY_EVENT_TYPE);
        final Bundle eventData = bundle.getBundle(KEY_EVENT_DATA);
        Preconditions.checkNotNull(eventData, "Bundle is missing KEY_EVENT_DATA");

        return switch (eventType) {
            case EVENT_TYPE_ENQUEUED -> new NotificationEnqueuedEvent(eventData);
            case EVENT_TYPE_REMOVED -> new NotificationRemovedEvent(eventData);
            default -> null;
        };
    }

    /**
     * An event representing a notification being enqueued in preparation for being posted.
     *
     * @see NotificationAssistantService#onNotificationEnqueued(StatusBarNotification,
     *     NotificationChannel, NotificationListenerService.RankingMap)
     */
    public static final class NotificationEnqueuedEvent extends NotificationEvent {
        private static final String KEY_STATUS_BAR_NOTIFICATION = "key_status_bar_notification";
        private static final String KEY_NOTIFICATION_CHANNEL = "key_notification_channel";
        private static final String KEY_RANKING_MAP = "key_ranking_map";
        private static final String KEY_NOTIFICATION_DETAILS = "key_notification_details";

        private final @Nullable StatusBarNotification mStatusBarNotification;
        private final @NonNull NotificationChannel mNotificationChannel;
        private final @NonNull NotificationListenerService.RankingMap mRankingMap;
        private final @NonNull NotificationDetails mNotificationDetails;

        /**
         * Creates a new {@link NotificationEnqueuedEvent}.
         *
         * @param statusBarNotification {@link StatusBarNotification} that was just enqueued.
         * @param channel the {@link NotificationChannel} of the notification.
         * @param rankingMap ranking information for active notifications, including the newly
         *     enqueued one.
         * @see NotificationAssistantService#onNotificationEnqueued(StatusBarNotification,
         *     NotificationChannel, NotificationListenerService.RankingMap)
         * @deprecated Use {@link #NotificationEnqueuedEvent(NotificationDetails,
         *     NotificationChannel, NotificationListenerService.RankingMap)} instead.
         */
        @Deprecated
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        public NotificationEnqueuedEvent(
                @NonNull StatusBarNotification statusBarNotification,
                @NonNull NotificationChannel channel,
                @NonNull NotificationListenerService.RankingMap rankingMap) {
            mStatusBarNotification = requireNonNull(statusBarNotification);
            mNotificationDetails = new NotificationDetails(statusBarNotification);
            mNotificationChannel = requireNonNull(channel);
            mRankingMap = requireNonNull(rankingMap);
        }

        /**
         * Creates a new {@link NotificationEnqueuedEvent}.
         *
         * @param notificationDetails details of the notification that was just enqueued.
         * @param channel the {@link NotificationChannel} of the notification.
         * @param rankingMap ranking information for active notifications, including the newly
         *     enqueued one.
         */
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        public NotificationEnqueuedEvent(
                @NonNull NotificationDetails notificationDetails,
                @NonNull NotificationChannel channel,
                @NonNull NotificationListenerService.RankingMap rankingMap) {
            mNotificationDetails = requireNonNull(notificationDetails);
            mStatusBarNotification = null;
            mNotificationChannel = requireNonNull(channel);
            mRankingMap = requireNonNull(rankingMap);
        }

        /**
         * Creates a new {@link NotificationEnqueuedEvent} from a bundle. The bundle should come
         * from a call to {@link #toBundleImpl()}.
         *
         * <p>The expected keys are {@link #KEY_STATUS_BAR_NOTIFICATION}, {@link
         * #KEY_NOTIFICATION_CHANNEL}, and {@link #KEY_RANKING_MAP}.
         */
        @Hide
        NotificationEnqueuedEvent(@NonNull Bundle bundle) {
            mStatusBarNotification =
                    bundle.getParcelable(KEY_STATUS_BAR_NOTIFICATION, StatusBarNotification.class);
            mNotificationChannel =
                    requireNonNull(
                            bundle.getParcelable(
                                    KEY_NOTIFICATION_CHANNEL, NotificationChannel.class));
            mRankingMap =
                    requireNonNull(
                            bundle.getParcelable(
                                    KEY_RANKING_MAP, NotificationListenerService.RankingMap.class));
            NotificationDetails details =
                    bundle.getParcelable(KEY_NOTIFICATION_DETAILS, NotificationDetails.class);
            if (details == null && mStatusBarNotification != null) {
                details = new NotificationDetails(mStatusBarNotification);
            }
            mNotificationDetails = requireNonNull(details);
        }

        NotificationEnqueuedEvent(@NonNull Parcel src) {
            mStatusBarNotification = src.readParcelable(null, StatusBarNotification.class);
            mNotificationChannel =
                    requireNonNull(src.readParcelable(null, NotificationChannel.class));
            mRankingMap =
                    requireNonNull(
                            src.readParcelable(null, NotificationListenerService.RankingMap.class));
            mNotificationDetails = requireNonNull(src.readTypedObject(NotificationDetails.CREATOR));
        }

        @Override
        void writeToParcelImpl(Parcel dest, int flags) {
            dest.writeParcelable(mStatusBarNotification, flags);
            dest.writeParcelable(mNotificationChannel, flags);
            dest.writeParcelable(mRankingMap, flags);
            dest.writeTypedObject(mNotificationDetails, flags);
        }

        /**
         * @return {@link StatusBarNotification} associated with this event.
         * @deprecated Use {@link #getNotificationDetails()} instead.
         */
        @Deprecated
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        @NonNull
        public StatusBarNotification getStatusBarNotification() {
            return mStatusBarNotification;
        }

        /** Returns the details of the notification associated with this event. */
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        @NonNull
        public NotificationDetails getNotificationDetails() {
            return mNotificationDetails;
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
         * @deprecated This ranking map is no longer used and should not be referenced.
         */
        @Deprecated
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        @NonNull
        public NotificationListenerService.RankingMap getRankingMap() {
            return mRankingMap;
        }

        @Override
        @EventType
        public int getEventType() {
            return EVENT_TYPE_ENQUEUED;
        }

        @NonNull
        @Override
        Bundle toBundleImpl() {
            final Bundle bundle = new Bundle();
            bundle.putParcelable(KEY_STATUS_BAR_NOTIFICATION, mStatusBarNotification);
            bundle.putParcelable(KEY_NOTIFICATION_CHANNEL, mNotificationChannel);
            bundle.putParcelable(KEY_RANKING_MAP, mRankingMap);
            bundle.putParcelable(KEY_NOTIFICATION_DETAILS, mNotificationDetails);
            return bundle;
        }

        /**
         * Creates a compatibility bundle containing data members that are present in the
         * service-side class but not the app-side class.
         */
        @Hide
        @NonNull
        @Override
        public Bundle createCompatBundle() {
            final Bundle bundle = new Bundle();
            bundle.putParcelable(KEY_STATUS_BAR_NOTIFICATION, mStatusBarNotification);
            bundle.putParcelable(KEY_RANKING_MAP, mRankingMap);
            return bundle;
        }

        /**
         * Extracts the {@link NotificationListenerService.RankingMap} from the compatibility
         * bundle.
         */
        @Hide
        @Nullable
        public static NotificationListenerService.RankingMap getRankingMapFromCompatBundle(
                @NonNull Bundle bundle) {
            return bundle.getParcelable(
                    KEY_RANKING_MAP, NotificationListenerService.RankingMap.class);
        }

        /** Extracts the {@link StatusBarNotification} from the compatibility bundle. */
        @Hide
        @Nullable
        public static StatusBarNotification getStatusBarNotificationFromCompatBundle(
                @NonNull Bundle bundle) {
            return bundle.getParcelable(KEY_STATUS_BAR_NOTIFICATION, StatusBarNotification.class);
        }
    }

    /**
     * An event representing a notification being removed.
     *
     * @see NotificationListenerService#onNotificationRemoved(StatusBarNotification,
     *     NotificationListenerService.RankingMap, int)
     */
    @FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
    public static final class NotificationRemovedEvent extends NotificationEvent {
        private static final String KEY_STATUS_BAR_NOTIFICATION = "key_status_bar_notification";
        private static final String KEY_RANKING_MAP = "key_ranking_map";
        private static final String KEY_REASON = "key_reason";
        private static final String KEY_NOTIFICATION_DETAILS = "key_notification_details";

        private final @Nullable StatusBarNotification mStatusBarNotification;
        private final @NonNull NotificationListenerService.RankingMap mRankingMap;
        private final @NonNull NotificationDetails mNotificationDetails;
        @NotificationListenerService.NotificationCancelReason private final int mReason;

        /**
         * Creates a new {@link NotificationRemovedEvent}.
         *
         * @param statusBarNotification {@link StatusBarNotification} that was just removed.
         * @param rankingMap ranking information for currently active notifications.
         * @param reason reason code explaining why the notification was removed.
         * @see NotificationListenerService#onNotificationRemoved(StatusBarNotification,
         *     NotificationListenerService.RankingMap, int)
         * @deprecated Use {@link #NotificationRemovedEvent(NotificationDetails,
         *     NotificationListenerService.RankingMap, int)} instead.
         */
        @Deprecated
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        public NotificationRemovedEvent(
                @NonNull StatusBarNotification statusBarNotification,
                @NonNull NotificationListenerService.RankingMap rankingMap,
                @NotificationListenerService.NotificationCancelReason int reason) {
            mStatusBarNotification = requireNonNull(statusBarNotification);
            mNotificationDetails = new NotificationDetails(statusBarNotification);
            mRankingMap = requireNonNull(rankingMap);
            mReason = reason;
        }

        /**
         * Creates a new {@link NotificationRemovedEvent}.
         *
         * @param notificationDetails details of the notification that was just removed.
         * @param rankingMap ranking information for currently active notifications.
         * @param reason reason code explaining why the notification was removed.
         */
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        public NotificationRemovedEvent(
                @NonNull NotificationDetails notificationDetails,
                @NonNull NotificationListenerService.RankingMap rankingMap,
                @NotificationListenerService.NotificationCancelReason int reason) {
            mNotificationDetails = requireNonNull(notificationDetails);
            mStatusBarNotification = null;
            mRankingMap = requireNonNull(rankingMap);
            mReason = reason;
        }

        /**
         * Creates a new {@link NotificationRemovedEvent} from a bundle. The bundle should come from
         * a call to {@link #toBundleImpl()}.
         *
         * <p>The expected keys are {@link #KEY_STATUS_BAR_NOTIFICATION} and {@link
         * #KEY_RANKING_MAP}.
         */
        @Hide
        NotificationRemovedEvent(@NonNull Bundle bundle) {
            mStatusBarNotification =
                    bundle.getParcelable(KEY_STATUS_BAR_NOTIFICATION, StatusBarNotification.class);
            mRankingMap =
                    requireNonNull(
                            bundle.getParcelable(
                                    KEY_RANKING_MAP, NotificationListenerService.RankingMap.class));
            mReason = bundle.getInt(KEY_REASON, -1);
            NotificationDetails details =
                    bundle.getParcelable(KEY_NOTIFICATION_DETAILS, NotificationDetails.class);
            if (details == null && mStatusBarNotification != null) {
                details = new NotificationDetails(mStatusBarNotification);
            }
            mNotificationDetails = requireNonNull(details);
            Preconditions.checkArgument(mReason != -1, "Bundle is missing reason");
        }

        NotificationRemovedEvent(@NonNull Parcel src) {
            mStatusBarNotification = src.readParcelable(null, StatusBarNotification.class);
            mRankingMap =
                    requireNonNull(
                            src.readParcelable(null, NotificationListenerService.RankingMap.class));
            mReason = src.readInt();
            mNotificationDetails = requireNonNull(src.readTypedObject(NotificationDetails.CREATOR));
        }

        @Override
        void writeToParcelImpl(Parcel dest, int flags) {
            dest.writeParcelable(mStatusBarNotification, flags);
            dest.writeParcelable(mRankingMap, flags);
            dest.writeInt(mReason);
            dest.writeTypedObject(mNotificationDetails, flags);
        }

        /**
         * @return {@link StatusBarNotification} associated with this event.
         * @deprecated Use {@link #getNotificationDetails()} instead.
         */
        @Deprecated
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        @NonNull
        public StatusBarNotification getStatusBarNotification() {
            return mStatusBarNotification;
        }

        /** Returns the details of the notification associated with this event. */
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        @NonNull
        public NotificationDetails getNotificationDetails() {
            return mNotificationDetails;
        }

        /**
         * @return {@link NotificationListenerService.RankingMap} associated with this event.
         * @deprecated This ranking map is no longer used and should not be referenced.
         */
        @Deprecated
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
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

        @NonNull
        @Override
        Bundle toBundleImpl() {
            final Bundle bundle = new Bundle();
            bundle.putParcelable(KEY_STATUS_BAR_NOTIFICATION, mStatusBarNotification);
            bundle.putParcelable(KEY_RANKING_MAP, mRankingMap);
            bundle.putInt(KEY_REASON, mReason);
            bundle.putParcelable(KEY_NOTIFICATION_DETAILS, mNotificationDetails);
            return bundle;
        }

        /**
         * Creates a compatibility bundle containing data members that are present in the
         * service-side class but not the app-side class.
         */
        @Hide
        @NonNull
        @Override
        public Bundle createCompatBundle() {
            final Bundle bundle = new Bundle();
            bundle.putParcelable(KEY_STATUS_BAR_NOTIFICATION, mStatusBarNotification);
            bundle.putParcelable(KEY_RANKING_MAP, mRankingMap);
            bundle.putInt(KEY_REASON, mReason);
            return bundle;
        }

        /**
         * Extracts the {@link NotificationListenerService.RankingMap} from the compatibility
         * bundle.
         */
        @Hide
        @Nullable
        public static NotificationListenerService.RankingMap getRankingMapFromCompatBundle(
                @NonNull Bundle bundle) {
            return bundle.getParcelable(
                    KEY_RANKING_MAP, NotificationListenerService.RankingMap.class);
        }

        /** Extracts the {@link StatusBarNotification} from the compatibility bundle. */
        @Hide
        @Nullable
        public static StatusBarNotification getStatusBarNotificationFromCompatBundle(
                @NonNull Bundle bundle) {
            return bundle.getParcelable(KEY_STATUS_BAR_NOTIFICATION, StatusBarNotification.class);
        }

        /** Extracts the cancel reason from the compatibility bundle. */
        @Hide
        public static int getReasonFromCompatBundle(@NonNull Bundle bundle) {
            return bundle.getInt(KEY_REASON, -1);
        }
    }
}
