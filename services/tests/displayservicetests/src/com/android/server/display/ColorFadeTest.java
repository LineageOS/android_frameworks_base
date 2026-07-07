/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.server.display;

import static org.junit.Assert.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.res.Resources;
import android.hardware.display.DisplayManagerInternal;
import android.testing.TestableContext;
import android.util.Slog;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.modules.utils.testing.ExtendedMockitoRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ColorFadeTest {
    private static final int DISPLAY_ID = 123;

    @Rule
    public final TestableContext mContext = new TestableContext(
            InstrumentationRegistry.getInstrumentation().getContext());

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this)
                    .mockStatic(Slog.class)
                    .build();

    @Mock
    private DisplayManagerInternal mDisplayManagerInternalMock;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    public void testPrepareColorFadeForInvalidDisplay() {
        when(mDisplayManagerInternalMock.getDisplayInfo(eq(DISPLAY_ID))).thenReturn(null);
        ColorFade colorFade = new ColorFade(DISPLAY_ID, mContext, mDisplayManagerInternalMock);
        assertFalse(colorFade.prepare(mContext, ColorFade.MODE_FADE));
    }

    @Test
    public void testDrawDejankFrames_drawsConfiguredDejankFrames() {
        verifyDejankFramesDrawn(/* configuredFrames= */ 5, /* expectedDrawCount= */ 5);
    }

    @Test
    public void testDrawDejankFrames_zeroDejankFrames() {
        verifyDejankFramesDrawn(/* configuredFrames= */ 0, /* expectedDrawCount= */ 0);
    }

    @Test
    public void testDrawDejankFrames_negativeDejankFrames() {
        verifyDejankFramesDrawn(/* configuredFrames= */ -1, /* expectedDrawCount= */ 0);
    }


    @Test
    public void testDrawDejankFrames_missingResource_fallsBackToDefault() {
        Resources spyResources = spy(mContext.getResources());
        doThrow(new Resources.NotFoundException())
                .when(spyResources)
                .getInteger(com.android.internal.R.integer.config_colorFadeDejankFrames);

        Context spyContext = spy(mContext);
        doReturn(spyResources).when(spyContext).getResources();

        ColorFade colorFade = spy(
                new ColorFade(DISPLAY_ID, spyContext, mDisplayManagerInternalMock));
        doReturn(true).when(colorFade).draw(anyFloat());

        colorFade.drawDejankFrames();

        verify(colorFade, times(3)).draw(1.0f);
        ExtendedMockito.verify(() -> Slog.e(eq("ColorFade"),
                contains("config_colorFadeDejankFrames not found"),
                any(Resources.NotFoundException.class)));
    }

    private void verifyDejankFramesDrawn(int configuredFrames, int expectedDrawCount) {
        mContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.integer.config_colorFadeDejankFrames, configuredFrames);

        ColorFade colorFade = spy(
                new ColorFade(DISPLAY_ID, mContext, mDisplayManagerInternalMock));
        doReturn(true).when(colorFade).draw(anyFloat());

        colorFade.drawDejankFrames();

        verify(colorFade, times(expectedDrawCount)).draw(1.0f);
    }
}
