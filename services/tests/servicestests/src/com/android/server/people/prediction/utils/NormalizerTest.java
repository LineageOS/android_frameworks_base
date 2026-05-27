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

import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Locale;

@RunWith(AndroidJUnit4.class)
public class NormalizerTest {

    @Mock private Context mMockContext;
    @Mock private TelephonyManager mMockTelephonyManager;

    private Normalizer mNormalizer;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mMockContext.getSystemServiceName(TelephonyManager.class))
                .thenReturn(Context.TELEPHONY_SERVICE);
        when(mMockContext.getSystemService(Context.TELEPHONY_SERVICE))
                .thenReturn(mMockTelephonyManager);

        mNormalizer = new Normalizer(mMockContext);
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
    public void getCountryIso_useNetwork() {
        when(mMockTelephonyManager.getNetworkCountryIso()).thenReturn("ca");
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("mx");
        Locale.setDefault(Locale.US);
        assertEquals("CA", mNormalizer.getCountryIso());
    }

    @Test
    public void getCountryIso_useSim() {
        when(mMockTelephonyManager.getNetworkCountryIso()).thenReturn("");
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("mx");
        Locale.setDefault(Locale.US);
        assertEquals("MX", mNormalizer.getCountryIso());
    }

    @Test
    public void getCountryIso_useLocale() {
        when(mMockTelephonyManager.getNetworkCountryIso()).thenReturn("");
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("");
        Locale.setDefault(Locale.CANADA);
        assertEquals("CA", mNormalizer.getCountryIso());
    }

    @Test
    public void getCountryIso_noCountry() {
        when(mMockTelephonyManager.getNetworkCountryIso()).thenReturn("");
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("");
        Locale.setDefault(Locale.ROOT);
        assertEquals(null, mNormalizer.getCountryIso());
    }

    @Test
    public void getCountryIso_noTelephonyManager() {
        when(mMockContext.getSystemService(Context.TELEPHONY_SERVICE)).thenReturn(null);
        Normalizer customNormalizer = new Normalizer(mMockContext);
        Locale.setDefault(Locale.CANADA);
        assertEquals("CA", customNormalizer.getCountryIso());
        Locale.setDefault(Locale.ROOT);
        assertEquals(null, customNormalizer.getCountryIso());
    }

    @Test
    public void getCountryIso_useCountryDetector() {
        CountryDetector mockDetector = org.mockito.Mockito.mock(CountryDetector.class);
        Country mockCountry = org.mockito.Mockito.mock(Country.class);
        when(mMockContext.getSystemService(CountryDetector.class)).thenReturn(mockDetector);
        when(mockDetector.detectCountry()).thenReturn(mockCountry);
        when(mockCountry.getCountryIso()).thenReturn("us");

        Normalizer customNormalizer = new Normalizer(mMockContext);
        assertEquals("US", customNormalizer.getCountryIso());
    }

    @Test
    public void getCountryIso_getNetworkCountryIsoThrowsException() {
        when(mMockTelephonyManager.getNetworkCountryIso()).thenThrow(new IllegalStateException());
        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("");
        Locale.setDefault(Locale.ROOT);
        assertEquals(null, mNormalizer.getCountryIso());

        when(mMockTelephonyManager.getSimCountryIso()).thenReturn("mx");
        Locale.setDefault(Locale.US);
        assertEquals("MX", mNormalizer.getCountryIso());
    }

    @Test
    public void getCountryIso_getSimCountryIsoThrowsException() {
        when(mMockTelephonyManager.getNetworkCountryIso()).thenReturn("");
        when(mMockTelephonyManager.getSimCountryIso()).thenThrow(new IllegalStateException());

        Locale.setDefault(Locale.ROOT);
        assertEquals(null, mNormalizer.getCountryIso());

        Locale.setDefault(Locale.US);
        assertEquals("US", mNormalizer.getCountryIso());
    }
}
