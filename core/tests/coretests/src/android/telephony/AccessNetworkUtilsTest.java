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

package android.telephony;

import static org.junit.Assert.assertEquals;

import android.telephony.AccessNetworkConstants.AccessNetworkType;
import android.telephony.AccessNetworkConstants.EutranBand;
import android.telephony.AccessNetworkConstants.GeranBand;
import android.telephony.AccessNetworkConstants.NgranBands;
import android.telephony.AccessNetworkConstants.UtranBand;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AccessNetworkUtilsTest {

    @Test
    public void testGetOperatingBand_Eutran() {
        assertEquals(EutranBand.BAND_88,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.EUTRAN, 70596));
        assertEquals(EutranBand.BAND_87,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.EUTRAN, 70546));
        assertEquals(EutranBand.BAND_85,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.EUTRAN, 70366));
        assertEquals(EutranBand.BAND_71,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.EUTRAN, 68586));
        assertEquals(AccessNetworkUtils.INVALID_BAND,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.EUTRAN, 99999));
    }

    @Test
    public void testGetOperatingBand_Ngran() {
        assertEquals(NgranBands.BAND_1,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.NGRAN, 422000));
        assertEquals(NgranBands.BAND_2,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.NGRAN, 386000));
        assertEquals(NgranBands.BAND_5,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.NGRAN, 173800));
        assertEquals(NgranBands.BAND_8,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.NGRAN, 185000));
        assertEquals(AccessNetworkUtils.INVALID_BAND,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.NGRAN, 999999));
    }

    @Test
    public void testGetOperatingBand_Geran() {
        assertEquals(GeranBand.BAND_E900,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.GERAN, 0));
        assertEquals(GeranBand.BAND_E900,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.GERAN, 124));
        assertEquals(GeranBand.BAND_850,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.GERAN, 128));
        assertEquals(GeranBand.BAND_850,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.GERAN, 251));
        assertEquals(GeranBand.BAND_DCS1800,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.GERAN, 512));
        assertEquals(GeranBand.BAND_DCS1800,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.GERAN, 885));
        assertEquals(AccessNetworkUtils.INVALID_BAND,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.GERAN, 2000));
    }

    @Test
    public void testGetOperatingBand_Utran() {
        assertEquals(UtranBand.BAND_1,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.UTRAN, 10562));
        assertEquals(UtranBand.BAND_2,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.UTRAN, 9662));
        assertEquals(UtranBand.BAND_3,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.UTRAN, 1162));
        assertEquals(UtranBand.BAND_8,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.UTRAN, 2937));
        assertEquals(UtranBand.BAND_9,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.UTRAN, 9237));
        assertEquals(UtranBand.BAND_11,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.UTRAN, 3712));
        assertEquals(AccessNetworkUtils.INVALID_BAND,
                AccessNetworkUtils.getOperatingBand(AccessNetworkType.UTRAN, 99999));
    }

    @Test
    public void testGetOperatingBand_InvalidAccessNetworkType() {
        assertEquals(AccessNetworkUtils.INVALID_BAND,
                AccessNetworkUtils.getOperatingBand(-1, 1000));
    }
}
