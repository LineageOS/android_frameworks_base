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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.os.Parcel;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Duration;
import java.time.Instant;

@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class PreviousLockscreenCredentialStatusTest {
    private static final int USER_ID = 10;
    private static final int CREDENTIAL_TYPE = LockPatternUtils.CREDENTIAL_TYPE_PIN;
    private static final int STATUS = PreviousLockscreenCredentialStatus.STATUS_ACTIVE;
    private static final Instant NOW_CURRENT_TIME = Instant.ofEpochSecond(5);
    private static final Duration NOW_ELAPSED_REALTIME = Duration.ofSeconds(50);
    private static final Instant CURRENT_TIME_END = Instant.ofEpochSecond(10 * 60);
    private static final Duration ELAPSED_REALTIME_END = Duration.ofMinutes(5);

    @Test
    public void constructor_checksForNullDurations() {
        assertThrows(
                NullPointerException.class,
                () ->
                        new PreviousLockscreenCredentialStatus(
                                USER_ID, CREDENTIAL_TYPE, STATUS, null, ELAPSED_REALTIME_END));
        assertThrows(
                NullPointerException.class,
                () ->
                        new PreviousLockscreenCredentialStatus(
                                USER_ID, CREDENTIAL_TYPE, STATUS, CURRENT_TIME_END, null));
    }

    @Test
    public void parceling_preservesAllFields() {
        PreviousLockscreenCredentialStatus original =
                new PreviousLockscreenCredentialStatus(
                        USER_ID, CREDENTIAL_TYPE, STATUS, CURRENT_TIME_END, ELAPSED_REALTIME_END);

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            PreviousLockscreenCredentialStatus unparceled =
                    PreviousLockscreenCredentialStatus.CREATOR.createFromParcel(parcel);

            assertThat(unparceled).isEqualTo(original);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void toString_returnsStringRepresentation() {
        PreviousLockscreenCredentialStatus status =
                new PreviousLockscreenCredentialStatus(
                        USER_ID, CREDENTIAL_TYPE, STATUS, CURRENT_TIME_END, ELAPSED_REALTIME_END);

        assertThat(status.toString())
                .isEqualTo(
                        "PreviousLockscreenCredentialStatus{"
                                + "userId=10, "
                                + "type=3, "
                                + "status=1, "
                                + "currentTimeEnd=1970-01-01T00:10:00Z, "
                                + "elapsedRealtimeEnd=PT5M"
                                + "}");
    }

    @Test
    public void equalsAndHashCode_sameFields_areEqual() {
        PreviousLockscreenCredentialStatus status1 =
                new PreviousLockscreenCredentialStatus(
                        USER_ID, CREDENTIAL_TYPE, STATUS, CURRENT_TIME_END, ELAPSED_REALTIME_END);
        PreviousLockscreenCredentialStatus status2 =
                new PreviousLockscreenCredentialStatus(
                        USER_ID, CREDENTIAL_TYPE, STATUS, CURRENT_TIME_END, ELAPSED_REALTIME_END);

        assertThat(status1).isEqualTo(status2);
        assertThat(status1.hashCode()).isEqualTo(status2.hashCode());
    }

    @Test
    public void equals_differentFields_areNotEqual() {
        PreviousLockscreenCredentialStatus base =
                new PreviousLockscreenCredentialStatus(
                        USER_ID, CREDENTIAL_TYPE, STATUS, CURRENT_TIME_END, ELAPSED_REALTIME_END);

        PreviousLockscreenCredentialStatus diffUser =
                new PreviousLockscreenCredentialStatus(
                        USER_ID + 1,
                        CREDENTIAL_TYPE,
                        STATUS,
                        CURRENT_TIME_END,
                        ELAPSED_REALTIME_END);
        PreviousLockscreenCredentialStatus diffType =
                new PreviousLockscreenCredentialStatus(
                        USER_ID,
                        LockPatternUtils.CREDENTIAL_TYPE_PATTERN,
                        STATUS,
                        CURRENT_TIME_END,
                        ELAPSED_REALTIME_END);
        PreviousLockscreenCredentialStatus diffStatus =
                new PreviousLockscreenCredentialStatus(
                        USER_ID,
                        CREDENTIAL_TYPE,
                        PreviousLockscreenCredentialStatus.STATUS_EXPIRED_TIME,
                        CURRENT_TIME_END,
                        ELAPSED_REALTIME_END);
        PreviousLockscreenCredentialStatus diffCurrentTimeEnd =
                new PreviousLockscreenCredentialStatus(
                        USER_ID,
                        CREDENTIAL_TYPE,
                        STATUS,
                        Instant.ofEpochSecond(20 * 60),
                        ELAPSED_REALTIME_END);
        PreviousLockscreenCredentialStatus diffElapsedRealtimeEnd =
                new PreviousLockscreenCredentialStatus(
                        USER_ID, CREDENTIAL_TYPE, STATUS, CURRENT_TIME_END, Duration.ofMinutes(10));

        assertThat(base).isNotEqualTo(diffUser);
        assertThat(base).isNotEqualTo(diffType);
        assertThat(base).isNotEqualTo(diffStatus);
        assertThat(base).isNotEqualTo(diffCurrentTimeEnd);
        assertThat(base).isNotEqualTo(diffElapsedRealtimeEnd);
    }

    @Test
    public void validityRemaining_returnsCurrentTimeRemainingWhenLesser() {
        PreviousLockscreenCredentialStatus status =
                new PreviousLockscreenCredentialStatus(
                        USER_ID,
                        CREDENTIAL_TYPE,
                        STATUS,
                        NOW_CURRENT_TIME.plusSeconds(5),
                        NOW_ELAPSED_REALTIME.plusSeconds(25));

        Duration remaining =
                status.validityRemaining(() -> NOW_CURRENT_TIME, () -> NOW_ELAPSED_REALTIME);

        assertThat(remaining).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    public void validityRemaining_returnsElapsedRealtimeRemainingWhenLesser() {
        PreviousLockscreenCredentialStatus status =
                new PreviousLockscreenCredentialStatus(
                        USER_ID,
                        CREDENTIAL_TYPE,
                        STATUS,
                        NOW_CURRENT_TIME.plusSeconds(30),
                        NOW_ELAPSED_REALTIME.plusSeconds(10));

        Duration remaining =
                status.validityRemaining(() -> NOW_CURRENT_TIME, () -> NOW_ELAPSED_REALTIME);

        assertThat(remaining).isEqualTo(Duration.ofSeconds(10));
    }
}
