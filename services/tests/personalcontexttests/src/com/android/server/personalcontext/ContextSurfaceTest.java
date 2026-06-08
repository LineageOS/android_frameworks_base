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

package com.android.server.personalcontext;

import static com.google.common.truth.Truth.assertThat;

import android.service.personalcontext.RenderToken;
import android.service.personalcontext.insight.destination.ContextDestination;
import android.service.personalcontext.insight.destination.LegacyRenderTokenDestinationSpec;
import android.service.personalcontext.insight.destination.UnknownDestinationSpec;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.personalcontext.ContextSurface.RenderTokenContextSurface;
import com.android.server.personalcontext.util.ParcelUtils;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;

/**
 * Tests covering the functionality of {@link ContextSurface}.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ContextSurfaceTest {
    @Test
    public void testBasicFields() {
        final UUID componentId = UUID.randomUUID();
        final ContextSurface surface =
                new ContextSurface(componentId, UnknownDestinationSpec.INSTANCE);
        final ContextDestination destination =
                ParcelUtils.roundTripThroughParcel(surface.getDestination());

        assertThat(surface.getComponentId()).isEqualTo(componentId);
        assertThat(destination.getDestinationSpec().getClass())
                .isEqualTo(UnknownDestinationSpec.class);
    }

    @Test
    public void testRenderToken() {
        final UUID componentId = UUID.randomUUID();
        final RenderToken renderToken = new RenderToken(componentId, "tag");
        final RenderTokenContextSurface surface = new RenderTokenContextSurface(renderToken);
        final ContextDestination destination =
                ParcelUtils.roundTripThroughParcel(surface.getDestination());

        assertThat(surface.getRenderToken()).isEqualTo(renderToken);
        assertThat(surface.getComponentId()).isEqualTo(componentId);
        assertThat(destination.getDestinationSpec().getClass()).isEqualTo(
                LegacyRenderTokenDestinationSpec.class);
    }

    @Test
    public void testDestinationEquality() {
        final ContextSurface cs1 =
                new ContextSurface(UUID.randomUUID(), UnknownDestinationSpec.INSTANCE);
        final ContextSurface cs2 =
                new ContextSurface(UUID.randomUUID(), UnknownDestinationSpec.INSTANCE);

        assertThat(cs1.getDestination()).isSameInstanceAs(cs1.getDestination());
        assertThat(cs1.getDestination()).isEqualTo(
                ParcelUtils.roundTripThroughParcel(cs1.getDestination()));
        assertThat(cs1.getDestination()).isNotEqualTo(cs2.getDestination());
    }
}
