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

package com.android.server.people.prediction.utils;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.location.Country;
import android.location.CountryDetector;
import android.telephony.PhoneNumberUtils;
import android.text.TextUtils;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;


/**
 * Centralized definition for normalizing identifiers such as email addresses and phone numbers.
 */
public class Normalizer {

    private static final String TAG = "Normalizer";

    private final Context mContext;
    private CountryDetector mCountryDetector;
    private final AtomicReference<String> mCountryIso = new AtomicReference<>();

    private static Normalizer sInstance;

    public static synchronized Normalizer getInstance(@NonNull Context context) {
        if (sInstance == null) {
            sInstance = new Normalizer(context);
        }
        return sInstance;
    }

    @VisibleForTesting
    Normalizer(@NonNull Context context) {
        mContext = context;
        refreshCountryIso();
    }

    /** Returns the normalized email address if feasible, or null otherwise. */
    @Nullable
    public String normalizeEmailAddress(@NonNull String emailAddress) {
        if (TextUtils.isEmpty(emailAddress)) {
            return null;
        }
        // A valid email address should have exactly one @.
        String[] components = emailAddress.split("@");
        if (components.length != 2) {
            return null;
        }
        String username = components[0].trim();
        // It should be safe to always lowercase the domain part.
        String domain = components[1].trim().toLowerCase(Locale.ROOT);
        if (TextUtils.isEmpty(username) || TextUtils.isEmpty(domain)) {
            return null;
        }
        return username + "@" + domain;
    }

    /** Returns the normalized email address if feasible, or the raw email address otherwise. */
    @Nullable
    public String normalizeEmailAddressOrUseRaw(@Nullable String emailAddress) {
        if (emailAddress == null) {
            return null;
        }
        String normalized = normalizeEmailAddress(emailAddress);
        return normalized != null ? normalized : emailAddress;
    }

    /** Returns the normalized phone number if feasible, or null otherwise. */
    @Nullable
    public String normalizePhoneNumber(@NonNull String phoneNumber) {
        if (TextUtils.isEmpty(phoneNumber)) {
            return null;
        }
        try {
            String formatted = PhoneNumberUtils.formatNumberToE164(phoneNumber, mCountryIso.get());
            return TextUtils.isEmpty(formatted) ? null : formatted;
        } catch (Exception e) {
            Log.w(TAG, "Failed to normalize phone number", e);
            return null;
        }
    }

    /**
     * Returns the normalized phone number if feasible, or the raw phone number otherwise.
     */
    @Nullable
    public String normalizePhoneNumberOrUseRaw(@Nullable String phoneNumber) {
        if (phoneNumber == null) {
            return null;
        }
        String normalized = normalizePhoneNumber(phoneNumber);
        return normalized != null ? normalized : phoneNumber;
    }

    /**
     * Re-fetches the ISO country code for phone number normalization.
     */
    public void refreshCountryIso() {
        mCountryIso.set(getCountryIso());
    }

    @VisibleForTesting
    String getCountryIso() {
        CountryDetector detector = getCountryDetector();
        if (detector != null) {
            Country country = detector.detectCountry();
            if (country != null) {
                return country.getCountryIso().toUpperCase(Locale.ROOT);
            }
        }

        // Fallback if CountryDetector fails or is unavailable
        String iso = Locale.getDefault().getCountry();
        return TextUtils.isEmpty(iso) ? null : iso.toUpperCase(Locale.ROOT);
    }

    private synchronized CountryDetector getCountryDetector() {
        if (mCountryDetector == null) {
            mCountryDetector = mContext.getSystemService(CountryDetector.class);
        }
        return mCountryDetector;
    }
}
