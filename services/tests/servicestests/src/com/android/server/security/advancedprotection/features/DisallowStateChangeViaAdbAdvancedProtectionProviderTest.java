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

package com.android.server.security.advancedprotection.features;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.mock;

import android.content.Context;
import android.security.advancedprotection.AdvancedProtectionManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

@RunWith(JUnit4.class)
public class DisallowStateChangeViaAdbAdvancedProtectionProviderTest {

    private Context mContext;
    private DisallowStateChangeViaAdbAdvancedProtectionProvider mProvider;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mProvider = new DisallowStateChangeViaAdbAdvancedProtectionProvider();
    }

    @Test
    public void testGetFeatureIds_returnsFeatureId() {
        List<Integer> featureIds = mProvider.getFeatureIds(mContext);
        assertThat(featureIds)
                .containsExactly(
                        AdvancedProtectionManager.FEATURE_ID_DISALLOW_STATE_CHANGE_VIA_ADB);
    }
}
