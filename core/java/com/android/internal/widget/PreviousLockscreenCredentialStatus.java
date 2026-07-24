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

package com.android.internal.widget;

import static java.util.Objects.requireNonNull;

import android.annotation.IntDef;
import android.os.Parcel;
import android.os.ParcelDuration;
import android.os.Parcelable;
import android.os.SystemClock;

import com.android.internal.widget.LockPatternUtils.CredentialType;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Provides the status of the previous credential for a given userId.
 *
 * <p>It carries two potential validity ends, both given as {@link Duration}s.
 *
 * <p>The currentTimeEnd is defined on the {@link System#currentTimeMillis()} scale. When {@link
 * System#currentTimeMillis()} &gt;= currentTimeEnd, the previous credential is expired.
 *
 * <p>The elapsedRealtimeEnd is defined on the {@link SystemClock#elapsedRealtime} scale. When
 * {@link SystemClock#elapsedRealtime} &gt;= elapsedRealtimeEnd, the previous credential is expired.
 * This is required in addition to the currentTimeEnd because {@link SystemClock#elapsedRealtime} is
 * not affected by changes to the system time. However, it is more coarsely tracked and can trigger
 * after more than 72 hours have elapsed if the device is powered off before the 72-hour mark.
 *
 * <p>The earlier of the two determines the validity remaining.
 *
 * @hide
 */
public final class PreviousLockscreenCredentialStatus implements Parcelable {
    /** Should never be used, but included for adherence to proto best practices. */
    public static final int STATUS_UNKNOWN = 0;

    /** The previous credential exists and may be used to reset the credential. */
    public static final int STATUS_ACTIVE = 1;

    /** 72 hours elapsed after the previous credential became active. */
    public static final int STATUS_EXPIRED_TIME = 2;

    /** The previous credential was expired due to too many wrong guesses. */
    public static final int STATUS_EXPIRED_WRONG_GUESSES = 3;

    private static final Supplier<Instant> DEFAULT_CURRENT_TIME_SUPPLIER =
            () -> Instant.ofEpochMilli(System.currentTimeMillis());
    private static final Supplier<Duration> DEFAULT_ELAPSED_REALTIME_SUPPLIER =
            () -> Duration.ofMillis(SystemClock.elapsedRealtime());

    @Retention(RetentionPolicy.SOURCE)
    @IntDef({
        STATUS_UNKNOWN,
        STATUS_ACTIVE,
        STATUS_EXPIRED_TIME,
        STATUS_EXPIRED_WRONG_GUESSES,
    })
    public @interface Status {}

    public final int userId;
    public final @CredentialType int type;
    public final @Status int status;

    /**
     * The {@link System#currentTimeMillis} when the previous credential is henceforth expired.
     *
     * <p>Note: managed as a `ParcelDuration` for moving over the wire. However, it is provided by
     * clients and logged as an idiomatic {@link Instant}.
     */
    public final ParcelDuration currentTimeEnd;

    /**
     * The {@link SystemClock#elapsedRealtime} when the previous credential is henceforth expired.
     */
    public final ParcelDuration elapsedRealtimeEnd;

    public PreviousLockscreenCredentialStatus(
            int userId,
            @CredentialType int type,
            @Status int status,
            Instant currentTimeEnd,
            Duration elapsedRealtimeEnd) {
        this.userId = userId;
        this.type = type;
        this.status = status;
        this.currentTimeEnd =
                new ParcelDuration(Duration.between(Instant.EPOCH, requireNonNull(currentTimeEnd)));
        this.elapsedRealtimeEnd = new ParcelDuration(requireNonNull(elapsedRealtimeEnd));
    }

    private PreviousLockscreenCredentialStatus(Parcel source) {
        userId = source.readInt();
        type = source.readInt();
        status = source.readInt();
        currentTimeEnd = requireNonNull(source.readTypedObject(ParcelDuration.CREATOR));
        elapsedRealtimeEnd = requireNonNull(source.readTypedObject(ParcelDuration.CREATOR));
    }

    private Instant getCurrentTimeEnd() {
        Duration duration = currentTimeEnd.getDuration();
        return Instant.ofEpochSecond(duration.getSeconds(), duration.getNano());
    }

    /**
     * Provides an estimate of time remaining until validity end for display to the user. Should not
     * be relied upon to be accurate to the second. Returns {@link Duration#ZERO} if expired.
     */
    public Duration validityRemaining() {
        return validityRemaining(DEFAULT_CURRENT_TIME_SUPPLIER, DEFAULT_ELAPSED_REALTIME_SUPPLIER);
    }

    /**
     * Provides an estimate of time remaining until validity end for display to the user. Should not
     * be relied upon to be accurate to the second. Returns {@link Duration#ZERO} if expired.
     */
    public Duration validityRemaining(
            Supplier<Instant> currentTimeSupplier, Supplier<Duration> elapsedRealtimeSupplier) {
        Duration currentTimeRemaining =
                Duration.between(currentTimeSupplier.get(), getCurrentTimeEnd());
        Duration elapsedRealtimeRemaining =
                elapsedRealtimeEnd.getDuration().minus(elapsedRealtimeSupplier.get());
        Duration result =
                currentTimeRemaining.compareTo(elapsedRealtimeRemaining) < 0
                        ? currentTimeRemaining
                        : elapsedRealtimeRemaining;
        return result.isNegative() ? Duration.ZERO : result;
    }

    @Override
    public String toString() {
        return "PreviousLockscreenCredentialStatus{"
                + "userId="
                + userId
                + ", type="
                + type
                + ", status="
                + status
                + ", currentTimeEnd="
                + getCurrentTimeEnd()
                + ", elapsedRealtimeEnd="
                + elapsedRealtimeEnd.getDuration()
                + '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PreviousLockscreenCredentialStatus that = (PreviousLockscreenCredentialStatus) o;
        return userId == that.userId
                && type == that.type
                && status == that.status
                && Objects.equals(currentTimeEnd.getDuration(), that.currentTimeEnd.getDuration())
                && Objects.equals(
                        elapsedRealtimeEnd.getDuration(), that.elapsedRealtimeEnd.getDuration());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                userId,
                type,
                status,
                currentTimeEnd.getDuration(),
                elapsedRealtimeEnd.getDuration());
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(userId);
        dest.writeInt(type);
        dest.writeInt(status);
        dest.writeTypedObject(currentTimeEnd, flags);
        dest.writeTypedObject(elapsedRealtimeEnd, flags);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final Parcelable.Creator<PreviousLockscreenCredentialStatus> CREATOR =
            new Parcelable.Creator<PreviousLockscreenCredentialStatus>() {
                @Override
                public PreviousLockscreenCredentialStatus createFromParcel(Parcel source) {
                    return new PreviousLockscreenCredentialStatus(source);
                }

                @Override
                public PreviousLockscreenCredentialStatus[] newArray(int size) {
                    return new PreviousLockscreenCredentialStatus[size];
                }
            };
}
