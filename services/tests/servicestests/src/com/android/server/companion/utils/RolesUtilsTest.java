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

package com.android.server.companion.utils;

import static android.companion.AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION;
import static android.companion.AssociationRequest.DEVICE_PROFILE_WATCH;
import static android.companion.AssociationRequest.DEVICE_PROFILE_WEARABLE_SENSING;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.Presubmit;

import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class RolesUtilsTest {

    @Test
    public void testIsRolelessProfile() {
        assertTrue(RolesUtils.isRolelessProfile(DEVICE_PROFILE_WEARABLE_SENSING));
        assertTrue(RolesUtils.isRolelessProfile(DEVICE_PROFILE_AUTOMOTIVE_PROJECTION));
        assertFalse(RolesUtils.isRolelessProfile(DEVICE_PROFILE_WATCH));
        assertFalse(RolesUtils.isRolelessProfile(null));
        assertFalse(RolesUtils.isRolelessProfile("unknown_profile"));
    }
}

