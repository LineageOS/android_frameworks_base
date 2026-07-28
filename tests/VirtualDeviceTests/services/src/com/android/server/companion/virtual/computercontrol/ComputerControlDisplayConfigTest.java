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

package com.android.server.companion.virtual.computercontrol;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.res.Resources;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.R;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

@Presubmit
@RunWith(AndroidJUnit4.class)
public final class ComputerControlDisplayConfigTest {

    @Rule
    public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    @Mock
    private Context mContext;
    @Mock
    private Resources mResources;

    @Before
    public void setUp() {
        when(mContext.getResources()).thenReturn(mResources);
        when(mContext.getString(
                eq(R.string.config_computerControlReferenceDisplayPhysicalAddress)))
                .thenReturn("");
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayWidth)))
                .thenReturn(-1);
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayHeight)))
                .thenReturn(-1);
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayDensityDpi)))
                .thenReturn(-1);
    }

    @Test
    public void loadFromResources_refDisplayAddressPresent_ignoresCustomDimensions() {
        when(mContext.getString(
                eq(R.string.config_computerControlReferenceDisplayPhysicalAddress)))
                .thenReturn("123456789");
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayWidth)))
                .thenReturn(1080);
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayHeight)))
                .thenReturn(2400);
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayDensityDpi)))
                .thenReturn(480);

        ComputerControlDisplayConfig config =
                ComputerControlDisplayConfig.loadFromResources(mContext);

        assertThat(config.referenceDisplayAddress()).isEqualTo("123456789");
        assertThat(config.hasCustomDimensions()).isFalse();
        assertThat(config.customWidth()).isEqualTo(-1);
        assertThat(config.customHeight()).isEqualTo(-1);
        assertThat(config.customDensityDpi()).isEqualTo(-1);
    }

    @Test
    public void loadFromResources_validCustomDimensions_returnsCustomDimensions() {
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayWidth)))
                .thenReturn(1080);
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayHeight)))
                .thenReturn(2400);
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayDensityDpi)))
                .thenReturn(480);

        ComputerControlDisplayConfig config =
                ComputerControlDisplayConfig.loadFromResources(mContext);

        assertThat(config.referenceDisplayAddress()).isEmpty();
        assertThat(config.hasCustomDimensions()).isTrue();
        assertThat(config.customWidth()).isEqualTo(1080);
        assertThat(config.customHeight()).isEqualTo(2400);
        assertThat(config.customDensityDpi()).isEqualTo(480);
    }

    @Test
    public void loadFromResources_validCustomDimensionsNoDensity_usesDefault320Dpi() {
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayWidth)))
                .thenReturn(1080);
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayHeight)))
                .thenReturn(2400);
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayDensityDpi)))
                .thenReturn(-1);

        ComputerControlDisplayConfig config =
                ComputerControlDisplayConfig.loadFromResources(mContext);

        assertThat(config.hasCustomDimensions()).isTrue();
        assertThat(config.customWidth()).isEqualTo(1080);
        assertThat(config.customHeight()).isEqualTo(2400);
        // Defaults to 320 DPI (DisplayMetrics.DENSITY_XHIGH)
        assertThat(config.customDensityDpi()).isEqualTo(320);
    }

    @Test
    public void loadFromResources_invalidCustomWidthBelowCdd_returnsDefault() {
        // 100px width violates App Compat CDD smallest width (sw320dp)
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayWidth)))
                .thenReturn(100);
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayHeight)))
                .thenReturn(2400);

        ComputerControlDisplayConfig config =
                ComputerControlDisplayConfig.loadFromResources(mContext);

        assertThat(config.hasCustomDimensions()).isFalse();
        assertThat(config.customWidth()).isEqualTo(-1);
        assertThat(config.customHeight()).isEqualTo(-1);
    }

    @Test
    public void loadFromResources_invalidCustomWidthAbove4K_returnsDefault() {
        // 5000px width exceeds 3840px (4K UHD limit)
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayWidth)))
                .thenReturn(5000);
        when(mResources.getInteger(
                eq(R.integer.config_computerControlVirtualDisplayHeight)))
                .thenReturn(2400);

        ComputerControlDisplayConfig config =
                ComputerControlDisplayConfig.loadFromResources(mContext);

        assertThat(config.hasCustomDimensions()).isFalse();
        assertThat(config.customWidth()).isEqualTo(-1);
        assertThat(config.customHeight()).isEqualTo(-1);
    }
}
