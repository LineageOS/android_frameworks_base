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

package android.net.wifi.nl80211;

import static org.junit.Assert.assertThrows;

import android.os.Bundle;
import android.platform.test.annotations.RequiresFlagsEnabled;

import androidx.test.filters.SmallTest;

import org.junit.Test;

import java.util.ArrayList;

/**
 * Unit tests for {@link WifiScanResultInterceptor}.
 */
@SmallTest
public class WifiScanResultInterceptorTest {

    @Test
    @RequiresFlagsEnabled(android.net.wifi.flags.Flags.FLAG_WIFI_SCAN_RESULT_INTERCEPTOR)
    public void testInterceptScanResultsThrowsByDefault() {
        assertThrows(UnsupportedOperationException.class,
                () -> WifiScanResultInterceptor.interceptScanResults(
                        new ArrayList<>(), new Bundle()));
    }

    @Test
    @RequiresFlagsEnabled(android.net.wifi.flags.Flags.FLAG_WIFI_SCAN_RESULT_INTERCEPTOR)
    public void testInterceptPnoScanResultsThrowsByDefault() {
        assertThrows(UnsupportedOperationException.class,
                () -> WifiScanResultInterceptor.interceptPnoScanResults(
                        new ArrayList<>(), new Bundle()));
    }
}
