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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.location.Country;
import android.location.CountryDetector;
import android.telephony.TelephonyManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Locale;

import androidx.test.runner.AndroidJUnit4;

@RunWith(AndroidJUnit4.class)
public class NormalizerTest {

    @Mock private Context mMockContext;
    @Mock private CountryDetector mMockCountryDetector;

    private Normalizer mNormalizer;
    private Locale mOriginalLocale;

    @Before
    public void setUp() {
        mOriginalLocale = Locale.getDefault();

        MockitoAnnotations.initMocks(this);
        when(mMockContext.getSystemServiceName(CountryDetector.class))
                .thenReturn(Context.COUNTRY_DETECTOR);
        when(mMockContext.getSystemService(Context.COUNTRY_DETECTOR))
                .thenReturn(mMockCountryDetector);

        Country country = new Country("US", Country.COUNTRY_SOURCE_NETWORK);
        when(mMockCountryDetector.detectCountry()).thenReturn(country);

        mNormalizer = new Normalizer(mMockContext);
    }

    @After
    public void tearDown() {
        Locale.setDefault(mOriginalLocale);
    }

    @Test
    public void normalizeEmailAddress_emptyInput() {
        assertEquals(null, mNormalizer.normalizeEmailAddress(""));
    }

    @Test
    public void normalizeEmailAddress_noAt() {
        assertEquals(null, mNormalizer.normalizeEmailAddress("abc"));
    }

    @Test
    public void normalizeEmailAddress_multipleAts() {
        assertEquals(null, mNormalizer.normalizeEmailAddress("abc@drive@gmail.com"));
    }

    @Test
    public void normalizeEmailAddress_noUsername() {
        assertEquals(null, mNormalizer.normalizeEmailAddress("  @gmail.com"));
    }

    @Test
    public void normalizeEmailAddress_noDomain() {
        assertEquals(null, mNormalizer.normalizeEmailAddress("abc@  "));
    }

    @Test
    public void normalizeEmailAddress_otherDomain() {
        assertEquals("aBc.deF@yahoo.com", mNormalizer.normalizeEmailAddress("aBc.deF@Yahoo.com"));
    }

    @Test
    public void normalizePhoneNumber_emptyInput() {
        assertEquals(null, mNormalizer.normalizePhoneNumber(""));
    }

    @Test
    public void getCountryIso_useLocale() {
        when(mMockCountryDetector.detectCountry()).thenReturn(null);
        Locale.setDefault(Locale.CANADA);
        assertEquals("CA", mNormalizer.getCountryIso(mMockContext));
    }

    @Test
    public void getCountryIso_noCountry() {
        when(mMockCountryDetector.detectCountry()).thenReturn(null);
        Locale.setDefault(Locale.ROOT);
        assertEquals(null, mNormalizer.getCountryIso(mMockContext));
    }

    @Test
    public void getCountryIso_noTelephonyManager() {
        when(mMockContext.getSystemService(CountryDetector.class)).thenReturn(null);
        Normalizer customNormalizer = new Normalizer(mMockContext);
        Locale.setDefault(Locale.CANADA);
        assertEquals("CA", customNormalizer.getCountryIso(mMockContext));
        Locale.setDefault(Locale.ROOT);
        assertEquals(null, customNormalizer.getCountryIso(mMockContext));
    }

    @Test
    public void getCountryIso_useCountryDetector() {
        Country country = new Country("us", Country.COUNTRY_SOURCE_NETWORK);
        when(mMockCountryDetector.detectCountry()).thenReturn(country);

        assertEquals("US", mNormalizer.getCountryIso(mMockContext));
    }

    @Test
    public void normalizePhoneNumberOrUseRaw_normalizable() {
        Locale.setDefault(Locale.US);
        mNormalizer.refreshCountryIso(mMockContext);
        assertEquals("+12025550111", mNormalizer.normalizePhoneNumberOrUseRaw("(202) 555-0111"));
        assertEquals("+16502530000", mNormalizer.normalizePhoneNumberOrUseRaw("6502530000"));
    }

    @Test
    public void normalizePhoneNumberOrUseRaw_unnormalizable() {
        Locale.setDefault(Locale.US);
        mNormalizer.refreshCountryIso(mMockContext);
        assertEquals("123", mNormalizer.normalizePhoneNumberOrUseRaw("123"));
    }

    @Test
    public void normalizePhoneNumberOrUseRaw_nullInput() {
        assertEquals(null, mNormalizer.normalizePhoneNumberOrUseRaw(null));
    }

    @Test
    public void normalizeEmailAddressOrUseRaw_normalizable() {
        assertEquals("abc@gmail.com", mNormalizer.normalizeEmailAddressOrUseRaw("abc@Gmail.com"));
    }

    @Test
    public void normalizeEmailAddressOrUseRaw_unnormalizable() {
        assertEquals("abc", mNormalizer.normalizeEmailAddressOrUseRaw("abc"));
    }

    @Test
    public void normalizeEmailAddressOrUseRaw_nullInput() {
        assertEquals(null, mNormalizer.normalizeEmailAddressOrUseRaw(null));
    }
}
