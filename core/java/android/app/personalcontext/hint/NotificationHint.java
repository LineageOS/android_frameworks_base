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

package android.app.personalcontext.hint;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.app.personalcontext.Token;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;

/** A hint that contains a notification-related event. */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class NotificationHint extends ContextHint {
    private static final String KEY_SERVICE_COMPAT = "service_compat";

    private final NotificationEvent mNotificationEvent;
    private final @NonNull Bundle mServiceCompat;

    /** Creates a new {@link NotificationHint}. */
    @Hide
    public NotificationHint(@NonNull NotificationEvent notificationEvent) {
        this(new ConstructorParams.Builder().build(), notificationEvent, Bundle.EMPTY);
    }

    /** Creates a new {@link NotificationHint}. */
    @Hide
    NotificationHint(
            @NonNull ConstructorParams baseParams,
            @NonNull NotificationEvent notificationEvent,
            @NonNull Bundle serviceCompat) {
        super(baseParams);
        mNotificationEvent = notificationEvent;
        mServiceCompat = requireNonNull(serviceCompat);
    }

    /** Internal constructor only for use by {@link ContextHint#createHintFromBundle(Bundle)}. */
    @Hide
    NotificationHint(@NonNull ConstructorParams baseParams, @NonNull Bundle bundle) {
        super(baseParams);
        mNotificationEvent = requireNonNull(NotificationEvent.fromBundle(bundle));
        mServiceCompat = requireNonNull(bundle.getParcelable(KEY_SERVICE_COMPAT, Bundle.class));
    }

    /** Internal constructor only for use by {@link ContextHint#readFromParcel}. */
    @Hide
    NotificationHint(@NonNull ConstructorParams baseParams, @NonNull Parcel src) {
        this(
                baseParams,
                requireNonNull(NotificationEvent.readFromParcel(src)),
                requireNonNull(src.readBundle(Bundle.class.getClassLoader())));
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags) {
        mNotificationEvent.writeToParcel(dest, flags);
        dest.writeBundle(mServiceCompat);
    }

    @Override
    @HintType
    int getHintType() {
        return HINT_TYPE_NOTIFICATION;
    }

    /** Get the {@link NotificationEvent} contained in this hint. */
    @NonNull
    public NotificationEvent getNotificationEvent() {
        return mNotificationEvent;
    }

    /** Returns compatibility data for the service. */
    @Hide
    @NonNull
    public Bundle getServiceCompat() {
        return mServiceCompat;
    }

    @NonNull
    @Override
    Bundle toBundleImpl() {
        Bundle bundle = mNotificationEvent.toBundle();
        bundle.putBundle(KEY_SERVICE_COMPAT, mServiceCompat);
        return bundle;
    }

    @Hide
    @Override
    public void writeToSignatureParcel(@NonNull Parcel dest) {
        final NotificationDetails details = mNotificationEvent.getNotificationDetails();
        dest.writeString(details.getPackageName());
        dest.writeString(details.getKey());
        dest.writeParcelable(details.getUser(), 0);
        dest.writeLong(details.getPostTimeMillis());
    }

    /** Builder used to create a {@link NotificationHint}. */
    @Hide
    public static final class Builder {
        private final ConstructorParams.Builder mBaseBuilder = new ConstructorParams.Builder();
        private NotificationEvent mNotificationEvent;
        private Bundle mServiceCompat = Bundle.EMPTY;

        /**
         * Creates an instance of {@link Builder} with the {@link NotificationEvent} contained in
         * the hint.
         */
        public Builder(@NonNull NotificationEvent notificationEvent) {
            requireNonNull(notificationEvent, "NotificationEvent must be provided");
            mNotificationEvent = notificationEvent;
        }

        /**
         * Adds a token to the resulting {@link NotificationHint}.
         *
         * @param token the token to add
         */
        @NonNull
        public Builder addToken(@NonNull Token token) {
            mBaseBuilder.addToken(token);
            return this;
        }

        /** Sets the compatibility bundle. */
        @Hide
        @NonNull
        public Builder setServiceCompat(@NonNull Bundle serviceCompat) {
            mServiceCompat = requireNonNull(serviceCompat);
            return this;
        }

        /**
         * @return the built {@link NotificationHint}.
         */
        @NonNull
        public NotificationHint build() {
            return new NotificationHint(mBaseBuilder.build(), mNotificationEvent, mServiceCompat);
        }
    }
}
