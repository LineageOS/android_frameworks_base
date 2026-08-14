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

package com.android.server.security.trusttoken;

import static com.google.common.truth.Truth.assertThat;

import android.os.Parcel;
import android.security.trusttoken.TrustTokenVerificationResult;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class TrustTokenVerificationResultTest {

    @Test
    public void builder_setCallingPackageName() {
        TrustTokenVerificationResult result =
                new TrustTokenVerificationResult.Builder()
                        .setCallingPackageName("com.example.package")
                        .build();

        assertThat(result.getCallingPackageName()).isEqualTo("com.example.package");
    }

    @Test
    public void builder_isCallingPackageSystem_defaultsToFalse() {
        TrustTokenVerificationResult result =
                new TrustTokenVerificationResult.Builder().build();

        assertThat(result.isCallingPackageSystem()).isFalse();
    }

    @Test
    public void builder_setIsCallingPackageSystem_true() {
        TrustTokenVerificationResult result =
                new TrustTokenVerificationResult.Builder()
                        .setIsCallingPackageSystem(true)
                        .build();

        assertThat(result.isCallingPackageSystem()).isTrue();
    }

    @Test
    public void builder_setIsCallingPackageSystem_false() {
        TrustTokenVerificationResult result =
                new TrustTokenVerificationResult.Builder()
                        .setIsCallingPackageSystem(false)
                        .build();

        assertThat(result.isCallingPackageSystem()).isFalse();
    }

    @Test
    public void parcelable_preservesCallingPackageName() {
        TrustTokenVerificationResult original =
                new TrustTokenVerificationResult.Builder()
                        .setResultCode(TrustTokenVerificationResult.SUCCESS)
                        .setAttestationLevel(TrustTokenVerificationResult.ATTESTATION_LEVEL_STRONG)
                        .setCallingPackageName("com.example.package")
                        .setIsCallingPackageSystem(true)
                        .build();

        Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        TrustTokenVerificationResult restored =
                TrustTokenVerificationResult.CREATOR.createFromParcel(parcel);

        assertThat(restored.getResultCode()).isEqualTo(original.getResultCode());
        assertThat(restored.getAttestationLevel()).isEqualTo(original.getAttestationLevel());
        assertThat(restored.getCallingPackageName()).isEqualTo(original.getCallingPackageName());
        assertThat(restored.isCallingPackageSystem()).isEqualTo(original.isCallingPackageSystem());

        parcel.recycle();
    }
}
