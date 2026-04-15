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

package com.android.server.pm;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.platform.test.annotations.Presubmit;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.pm.pkg.mutate.PackageStateMutator;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

// atest PackageStateMutatorTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class PackageStateMutatorTest {
    @Rule
    public final MockSystemRule rule = new MockSystemRule();

    @Test
    public void testOnFinishedClearsChangedStates() {
        PackageSetting mockSetting = mock(PackageSetting.class);
        PackageStateMutator mutator = new PackageStateMutator(
                packageName -> mockSetting,
                packageName -> mockSetting
        );
        mutator.forPackage("com.example.app");
        // Verify onChanged not called yet.
        verify(mockSetting, never()).onChanged();

        mutator.onFinished();
        // Verify onChanged called once.
        verify(mockSetting, times(1)).onChanged();

        mutator.onFinished();
        // Number of onChanged() calls doesn't increase since mChangedStates already cleared.
        verify(mockSetting, times(1)).onChanged();
    }
}
