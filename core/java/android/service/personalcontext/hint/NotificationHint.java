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
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.Bundle;
import android.os.Parcel;
import android.service.personalcontext.Flags;
import android.service.personalcontext.Token;

/** A hint that contains a notification-related event. */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
public final class NotificationHint extends ContextHint {
    private final NotificationEvent mNotificationEvent;

    /** Creates a new {@link NotificationHint}. */
    @Hide
    public NotificationHint(
            @NonNull ConstructorParams baseParams, @NonNull NotificationEvent notificationEvent) {
        super(baseParams);
        mNotificationEvent = notificationEvent;
    }

    /** Internal constructor only for use by {@link ContextHint#createHintFromBundle(Bundle)}. */
    @Hide
    NotificationHint(@NonNull ConstructorParams baseParams, @NonNull Bundle bundle) {
        super(baseParams);
        mNotificationEvent = requireNonNull(NotificationEvent.fromBundle(bundle));
    }

    /** Internal constructor only for use by {@link ContextHint#readFromParcel}. */
    NotificationHint(@NonNull ConstructorParams baseParams, @NonNull Parcel src) {
        this(baseParams, requireNonNull(NotificationEvent.readFromParcel(src)));
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags) {
        mNotificationEvent.writeToParcel(dest, flags);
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

    @NonNull
    @Override
    Bundle toBundleImpl() {
        return mNotificationEvent.toBundle();
    }

    /**
     * Creates a compatibility bundle containing data members that are present in the
     * service-side class but not the app-side class.
     */
    @Hide
    @NonNull
    public Bundle createCompatBundle() {
        return mNotificationEvent.createCompatBundle();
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
    @FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
    public static final class Builder {
        private final ConstructorParams.Builder mBaseBuilder = new ConstructorParams.Builder();
        private NotificationEvent mNotificationEvent;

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
         * @deprecated Token class is no longer used
         */
        @Deprecated
        @FlaggedApi(Flags.FLAG_PUBLIC_APIS)
        @NonNull
        public Builder addToken(@NonNull Token token) {
            mBaseBuilder.addToken(token);
            return this;
        }

        /**
         * @return the built {@link NotificationHint}.
         */
        @NonNull
        public NotificationHint build() {
            return new NotificationHint(mBaseBuilder.build(), mNotificationEvent);
        }
    }
}
