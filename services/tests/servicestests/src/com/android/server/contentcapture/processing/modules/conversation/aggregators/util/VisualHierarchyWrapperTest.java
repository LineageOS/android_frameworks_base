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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.util;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;

import android.platform.test.annotations.AppModeFull;

import com.android.server.contentcapture.processing.VisualHierarchy;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
@AppModeFull(reason = "unit test")
public final class VisualHierarchyWrapperTest {

    @Test
    public void create_nullHierarchy_throwsException() {
        assertThrows(NullPointerException.class, () -> VisualHierarchyWrapper.create(null));
    }

    @Test
    public void create_validHierarchy_createsWrapper() {
        VisualHierarchy hierarchy = mock(VisualHierarchy.class);
        VisualHierarchyWrapper wrapper = VisualHierarchyWrapper.create(hierarchy);

        assertThat(wrapper).isNotNull();
    }
}
