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

package android.window;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.os.Parcel;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class TrustedPresentationThresholdsTest {

    @Test
    public void testTrustedPresentationThresholds_verifiedTransparentRegion() {
        TrustedPresentationThresholds thresholds = new TrustedPresentationThresholds(
                0.5f, 0.8f, 100,
                TrustedPresentationThresholds.SIGNAL_MODE_VERIFIED_TRANSPARENT_REGION);

        assertEquals(0.5f, thresholds.getMinAlpha(), 0.01f);
        assertEquals(0.8f, thresholds.getMinFractionRendered(), 0.01f);
        assertEquals(100, thresholds.getStabilityRequirementMillis());
        assertEquals(TrustedPresentationThresholds.SIGNAL_MODE_VERIFIED_TRANSPARENT_REGION,
                thresholds.getSignalMode());

        Parcel parcel = Parcel.obtain();
        thresholds.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        TrustedPresentationThresholds unparceled =
                TrustedPresentationThresholds.CREATOR.createFromParcel(parcel);
        assertNotNull(unparceled);
        assertEquals(thresholds.getMinAlpha(), unparceled.getMinAlpha(), 0.01f);
        assertEquals(thresholds.getMinFractionRendered(),
                unparceled.getMinFractionRendered(), 0.01f);
        assertEquals(thresholds.getStabilityRequirementMillis(),
                unparceled.getStabilityRequirementMillis());
        assertEquals(thresholds.getSignalMode(), unparceled.getSignalMode());
        parcel.recycle();
    }
}
