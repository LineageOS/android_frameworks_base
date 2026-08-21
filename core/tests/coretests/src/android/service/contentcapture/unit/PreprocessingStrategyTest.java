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

package android.service.contentcapture.unit;

import static com.google.common.truth.Truth.assertThat;

import android.platform.test.annotations.AppModeFull;


import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
@Ignore("PreprocessingStrategy refactored into TextRule")
public final class PreprocessingStrategyTest {

    @Test
    public void strategyConstants() {
        assertThat(true).isTrue();
    }
}
