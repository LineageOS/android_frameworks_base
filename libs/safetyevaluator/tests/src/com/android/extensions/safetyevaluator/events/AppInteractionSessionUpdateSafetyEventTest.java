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

/** Unit tests for {@link AppInteractionSessionUpdateSafetyEvent}. */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class AppInteractionSessionUpdateSafetyEventTest {

    @Test
    public void testBuilderAndGetters_defaults() {
        String callingPackage = "com.example.caller";
        List<String> targetPackages = List.of("com.example.additional1", "com.example.additional2");

        AppInteractionSessionUpdateSafetyEvent event =
                new AppInteractionSessionUpdateSafetyEvent.Builder(callingPackage, targetPackages)
                        .setEventId("event_update_1")
                        .setTimestampNanos(1122334455L)
                        .setFlags(SafetyEvent.FLAG_DEBUG)
                        .build();

        assertThat(event.getEventId()).isEqualTo("event_update_1");
        assertThat(event.getTimestampNanos()).isEqualTo(1122334455L);
        assertThat(event.getEventType()).isEqualTo(SafetyEvent.EVENT_TYPE_SESSION_UPDATE);
        assertThat(event.getFlags()).isEqualTo(SafetyEvent.FLAG_DEBUG);
        assertThat(event.getCallingPackageName()).isEqualTo(callingPackage);
        assertThat(event.getRequestedAdditionalTargetPackages())
                .containsExactlyElementsIn(targetPackages)
                .inOrder();
        assertThat(event.getExtras().isEmpty()).isTrue();
    }

    @Test
    public void testBuilderAndGetters_withExtras() {
        String callingPackage = "com.example.caller";
        List<String> targetPackages = List.of("com.example.additional");
        Bundle extras = new Bundle();
        extras.putInt("update_flag", 42);

        AppInteractionSessionUpdateSafetyEvent event =
                new AppInteractionSessionUpdateSafetyEvent.Builder(callingPackage, targetPackages)
                        .setExtras(extras)
                        .build();

        assertThat(event.getCallingPackageName()).isEqualTo(callingPackage);
        assertThat(event.getRequestedAdditionalTargetPackages())
                .containsExactlyElementsIn(targetPackages);
        assertThat(event.getExtras().getInt("update_flag")).isEqualTo(42);
    }

    @Test
    public void testBuilder_nullArguments_throwsNullPointerException() {
        List<String> targetPackages = List.of("com.example.additional");

        assertThrows(
                NullPointerException.class,
                () -> new AppInteractionSessionUpdateSafetyEvent.Builder(null, targetPackages));
        assertThrows(
                NullPointerException.class,
                () ->
                        new AppInteractionSessionUpdateSafetyEvent.Builder(
                                "com.example.caller", null));
        assertThrows(
                NullPointerException.class,
                () ->
                        new AppInteractionSessionUpdateSafetyEvent.Builder(
                                        "com.example.caller", targetPackages)
                                .setExtras(null));
    }

    @Test
    public void testParcelAndUnparcel() {
        String callingPackage = "com.example.caller";
        List<String> targetPackages = List.of("com.example.target1", "com.example.target2");
        Bundle extras = new Bundle();
        extras.putString("session_key", "session_val");

        AppInteractionSessionUpdateSafetyEvent original =
                new AppInteractionSessionUpdateSafetyEvent.Builder(callingPackage, targetPackages)
                        .setEventId("parcel_update_id")
                        .setTimestampNanos(5566778899L)
                        .setFlags(SafetyEvent.FLAG_NONE)
                        .setExtras(extras)
                        .build();

        Parcel parcel = Parcel.obtain();
        try {
            original.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            AppInteractionSessionUpdateSafetyEvent unparceled =
                    AppInteractionSessionUpdateSafetyEvent.CREATOR.createFromParcel(parcel);

            assertThat(unparceled.getEventId()).isEqualTo("parcel_update_id");
            assertThat(unparceled.getTimestampNanos()).isEqualTo(5566778899L);
            assertThat(unparceled.getEventType()).isEqualTo(SafetyEvent.EVENT_TYPE_SESSION_UPDATE);
            assertThat(unparceled.getFlags()).isEqualTo(SafetyEvent.FLAG_NONE);
            assertThat(unparceled.getCallingPackageName()).isEqualTo(callingPackage);
            assertThat(unparceled.getRequestedAdditionalTargetPackages())
                    .containsExactlyElementsIn(targetPackages)
                    .inOrder();
            assertThat(unparceled.getExtras().getString("session_key")).isEqualTo("session_val");
            assertThat(unparceled.describeContents()).isEqualTo(0);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testClose_isSafeNoOp() {
        AppInteractionSessionUpdateSafetyEvent event =
                new AppInteractionSessionUpdateSafetyEvent.Builder(
                                "com.example.caller", List.of("com.example.additional"))
                        .build();
        event.close();
        event.close();
    }
}
