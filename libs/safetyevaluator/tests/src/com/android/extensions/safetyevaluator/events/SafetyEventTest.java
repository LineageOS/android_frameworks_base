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

package com.android.extensions.safetyevaluator.events;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.os.Bundle;
import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/** Unit tests for polymorphic parceling and routing of {@link SafetyEvent}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SafetyEventTest {

    @Test
    public void testPolymorphicParcel_sessionCreateEvent() {
        Bundle extras = new Bundle();
        extras.putString("k", "v");
        AppInteractionSessionCreateSafetyEvent event =
                new AppInteractionSessionCreateSafetyEvent.Builder(
                                "com.test.pkg", List.of("com.test.target"))
                        .setEventId("session_create_poly")
                        .setTimestampNanos(1000L)
                        .setFlags(SafetyEvent.FLAG_DEBUG)
                        .setExtras(extras)
                        .build();

        Parcel parcel = Parcel.obtain();
        try {
            event.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            SafetyEvent unparceled = SafetyEvent.CREATOR.createFromParcel(parcel);
            assertThat(unparceled).isInstanceOf(AppInteractionSessionCreateSafetyEvent.class);
            assertThat(unparceled.getEventId()).isEqualTo("session_create_poly");
            assertThat(unparceled.getEventType()).isEqualTo(SafetyEvent.EVENT_TYPE_SESSION_CREATE);
            assertThat(unparceled.getFlags()).isEqualTo(SafetyEvent.FLAG_DEBUG);

            AppInteractionSessionCreateSafetyEvent createEvent =
                    (AppInteractionSessionCreateSafetyEvent) unparceled;
            assertThat(createEvent.getCallingPackageName()).isEqualTo("com.test.pkg");
            assertThat(createEvent.getRequestedTargetPackages()).containsExactly("com.test.target");
            assertThat(createEvent.getExtras().getString("k")).isEqualTo("v");
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testPolymorphicParcel_sessionUpdateEvent() {
        AppInteractionSessionUpdateSafetyEvent event =
                new AppInteractionSessionUpdateSafetyEvent.Builder(
                                "com.test.pkg", List.of("com.test.add"))
                        .setEventId("session_update_poly")
                        .setTimestampNanos(2000L)
                        .build();

        Parcel parcel = Parcel.obtain();
        try {
            event.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            SafetyEvent unparceled = SafetyEvent.CREATOR.createFromParcel(parcel);
            assertThat(unparceled).isInstanceOf(AppInteractionSessionUpdateSafetyEvent.class);
            assertThat(unparceled.getEventId()).isEqualTo("session_update_poly");
            assertThat(unparceled.getEventType()).isEqualTo(SafetyEvent.EVENT_TYPE_SESSION_UPDATE);

            AppInteractionSessionUpdateSafetyEvent updateEvent =
                    (AppInteractionSessionUpdateSafetyEvent) unparceled;
            assertThat(updateEvent.getCallingPackageName()).isEqualTo("com.test.pkg");
            assertThat(updateEvent.getRequestedAdditionalTargetPackages())
                    .containsExactly("com.test.add");
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testUnknownEventTypeThrowsIllegalArgumentException() {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeInt(99999); // Unknown event type
            parcel.writeString8("invalid_id");
            parcel.setDataPosition(0);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> SafetyEvent.CREATOR.createFromParcel(parcel));
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testBuilderFlags() {
        AppInteractionSessionCreateSafetyEvent event =
                new AppInteractionSessionCreateSafetyEvent.Builder(
                                "com.test.pkg", List.of("com.test.target"))
                        .setFlags(SafetyEvent.FLAG_NONE)
                        .addFlags(SafetyEvent.FLAG_DEBUG)
                        .build();

        assertThat(event.getFlags()).isEqualTo(SafetyEvent.FLAG_DEBUG);
    }
}
