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

package android.credentials.selection;

import static com.google.common.truth.Truth.assertThat;

import android.app.slice.Slice;
import android.content.Intent;
import android.credentials.flags.Flags;
import android.net.Uri;
import android.os.Parcel;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

/**
 * Unit tests for {@link GetCredentialProviderData} parceling.
 *
 * <p>These focus on the size-based selection between direct list transfer and chunked
 * {@link android.content.pm.ParceledListSlice} transfer, gated by
 * {@link Flags#FLAG_SIZE_BASED_PARCELING_ENABLED}: payloads whose combined serialized size exceeds
 * 200KB are sent via ParceledListSlice, smaller ones are written directly.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class GetCredentialProviderDataTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String COMPONENT_NAME = "com.example.provider/.Service";
    private static final int THRESHOLD_BYTES = 200 * 1024;
    private static final int SMALL_SLICE_TEXT_LENGTH = 32;

    @Test
    @DisableFlags(Flags.FLAG_SIZE_BASED_PARCELING_ENABLED)
    public void writeToParcel_flagDisabled_roundTrips() {
        GetCredentialProviderData data =
                buildData(
                        /* credentialCount= */ 2,
                        /* actionCount= */ 1,
                        /* authCount= */ 1,
                        /* credentialSliceTextLength= */ SMALL_SLICE_TEXT_LENGTH);

        assertDataEquals(data, parcelRoundTrip(data));
    }

    @Test
    @EnableFlags(Flags.FLAG_SIZE_BASED_PARCELING_ENABLED)
    public void writeToParcel_flagEnabledSmallPayload_usesDirectTransferAndRoundTrips() {
        GetCredentialProviderData data =
                buildData(
                        /* credentialCount= */ 2,
                        /* actionCount= */ 1,
                        /* authCount= */ 1,
                        /* credentialSliceTextLength= */ SMALL_SLICE_TEXT_LENGTH);

        // Small payload => direct transfer => discriminator is false.
        assertThat(readUsedParceledListSliceDiscriminator(data)).isFalse();
        assertDataEquals(data, parcelRoundTrip(data));
    }

    @Test
    @EnableFlags(Flags.FLAG_SIZE_BASED_PARCELING_ENABLED)
    public void writeToParcel_flagEnabledLargePayload_usesParceledListSliceAndRoundTrips() {
        // A single credential entry whose slice text alone exceeds the 200KB threshold.
        GetCredentialProviderData data =
                buildData(
                        /* credentialCount= */ 1,
                        /* actionCount= */ 0,
                        /* authCount= */ 0,
                        /* credentialSliceTextLength= */ THRESHOLD_BYTES + (16 * 1024));

        // Large payload => chunked transfer => discriminator is true.
        assertThat(readUsedParceledListSliceDiscriminator(data)).isTrue();
        assertDataEquals(data, parcelRoundTrip(data));
    }

    private static GetCredentialProviderData buildData(
            int credentialCount, int actionCount, int authCount, int credentialSliceTextLength) {
        List<Entry> credentialEntries = new ArrayList<>();
        for (int i = 0; i < credentialCount; i++) {
            credentialEntries.add(buildEntry("cred", i, credentialSliceTextLength));
        }
        List<Entry> actionChips = new ArrayList<>();
        for (int i = 0; i < actionCount; i++) {
            actionChips.add(buildEntry("action", i, SMALL_SLICE_TEXT_LENGTH));
        }
        List<AuthenticationEntry> authenticationEntries = new ArrayList<>();
        for (int i = 0; i < authCount; i++) {
            authenticationEntries.add(
                    new AuthenticationEntry(
                            "auth-key-" + i,
                            "auth-subkey-" + i,
                            buildSlice(SMALL_SLICE_TEXT_LENGTH),
                            AuthenticationEntry.STATUS_LOCKED,
                            new Intent()));
        }
        return new GetCredentialProviderData.Builder(COMPONENT_NAME)
                .setCredentialEntries(credentialEntries)
                .setActionChips(actionChips)
                .setAuthenticationEntries(authenticationEntries)
                .build();
    }

    private static Entry buildEntry(String prefix, int index, int sliceTextLength) {
        return new Entry(
                prefix + "-key-" + index,
                prefix + "-subkey-" + index,
                buildSlice(sliceTextLength),
                new Intent());
    }

    private static Slice buildSlice(int textLength) {
        return new Slice.Builder(Uri.parse("content://credentials/test"), null)
                .addText("x".repeat(textLength), null, List.of(Slice.HINT_TITLE))
                .build();
    }

    private static GetCredentialProviderData parcelRoundTrip(GetCredentialProviderData data) {
        Parcel parcel = Parcel.obtain();
        try {
            data.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return GetCredentialProviderData.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }

    /**
     * Writes {@code data} to a parcel and reads back the discriminator boolean written right after
     * the provider component name, indicating whether ParceledListSlice was used. Only meaningful
     * when {@link Flags#FLAG_SIZE_BASED_PARCELING_ENABLED} is enabled.
     */
    private static boolean readUsedParceledListSliceDiscriminator(GetCredentialProviderData data) {
        Parcel parcel = Parcel.obtain();
        try {
            data.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            parcel.readString8(); // Provider component name, written by ProviderData.
            return parcel.readBoolean();
        } finally {
            parcel.recycle();
        }
    }

    private static void assertDataEquals(
            GetCredentialProviderData expected, GetCredentialProviderData actual) {
        assertThat(actual.getProviderFlattenedComponentName())
                .isEqualTo(expected.getProviderFlattenedComponentName());
        assertEntriesEqual(expected.getCredentialEntries(), actual.getCredentialEntries());
        assertEntriesEqual(expected.getActionChips(), actual.getActionChips());
        assertAuthEntriesEqual(
                expected.getAuthenticationEntries(), actual.getAuthenticationEntries());
    }

    private static void assertEntriesEqual(List<Entry> expected, List<Entry> actual) {
        assertThat(actual).hasSize(expected.size());
        for (int i = 0; i < expected.size(); i++) {
            assertThat(actual.get(i).getKey()).isEqualTo(expected.get(i).getKey());
            assertThat(actual.get(i).getSubkey()).isEqualTo(expected.get(i).getSubkey());
        }
    }

    private static void assertAuthEntriesEqual(
            List<AuthenticationEntry> expected, List<AuthenticationEntry> actual) {
        assertThat(actual).hasSize(expected.size());
        for (int i = 0; i < expected.size(); i++) {
            assertThat(actual.get(i).getKey()).isEqualTo(expected.get(i).getKey());
            assertThat(actual.get(i).getSubkey()).isEqualTo(expected.get(i).getSubkey());
            assertThat(actual.get(i).getStatus()).isEqualTo(expected.get(i).getStatus());
        }
    }
}
