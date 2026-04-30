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

package com.android.wm.shell.shared.pip;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;
import android.util.DisplayMetrics;
import android.view.SurfaceControl;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.function.Supplier;

/**
 * Unit test against {@link OptimizedPipAppIconOverlay}.
 */
@SmallTest
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper
public class OptimizedPipContentOverlayTest {

    @Mock
    private Context mContext;

    @Mock
    private Resources mResources;

    @Mock
    private SurfaceControl mMockLeash;

    @Mock
    private SurfaceControl.Transaction mMockTransaction;

    @Mock
    private SurfaceControl.Builder mMockBuilder;

    @Mock
    private TypedArray mMockTypedArray;

    private final Supplier<SurfaceControl.Builder> mMockBuilderFactory = () -> mMockBuilder;
    private final Supplier<SurfaceControl.Transaction> mMockTransactionFactory =
            () -> mMockTransaction;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mContext.getResources()).thenReturn(mResources);
        DisplayMetrics displayMetrics = new DisplayMetrics();
        displayMetrics.density = 1.0f;
        when(mResources.getDisplayMetrics()).thenReturn(displayMetrics);
        when(mContext.obtainStyledAttributes(any(int[].class))).thenReturn(mMockTypedArray);
        when(mMockTypedArray.getColor(anyInt(), anyInt())).thenReturn(Color.BLUE);

        when(mMockLeash.isValid()).thenReturn(true);

        when(mMockBuilder.setCallsite(anyString())).thenReturn(mMockBuilder);
        when(mMockBuilder.setName(anyString())).thenReturn(mMockBuilder);
        when(mMockBuilder.setColorLayer()).thenReturn(mMockBuilder);
        when(mMockBuilder.setParent(any())).thenReturn(mMockBuilder);
        when(mMockBuilder.build()).thenReturn(mMockLeash);

        // Standard transaction methods return this
        when(mMockTransaction.show(any())).thenReturn(mMockTransaction);
        when(mMockTransaction.hide(any())).thenReturn(mMockTransaction);
        when(mMockTransaction.setAlpha(any(), anyFloat())).thenReturn(mMockTransaction);
        when(mMockTransaction.setLayer(any(), anyInt())).thenReturn(mMockTransaction);
        when(mMockTransaction.setPosition(any(), anyFloat(), anyFloat()))
                .thenReturn(mMockTransaction);
        when(mMockTransaction.setScale(any(), anyFloat(), anyFloat())).thenReturn(mMockTransaction);
        when(mMockTransaction.setMatrix(any(), any(), any())).thenReturn(mMockTransaction);
        when(mMockTransaction.setWindowCrop(any(), anyInt(), anyInt()))
                .thenReturn(mMockTransaction);
        when(mMockTransaction.reparent(any(), any())).thenReturn(mMockTransaction);
        when(mMockTransaction.setColor(any(), any())).thenReturn(mMockTransaction);
    }

    @Test
    public void constructor_withZeroIconSize_doesNotCrash() {
        // This should not throw IllegalArgumentException: width and height must be > 0
        OptimizedPipAppIconOverlay overlay = new OptimizedPipAppIconOverlay(
                mContext, new Rect(0, 0, 100, 100), new Rect(0, 0, 50, 50),
                mock(Drawable.class), 0 /* appIconSizePx */,
                mMockBuilderFactory, mMockTransactionFactory) {
        };

        // Verify only mLeash is created, not mIconLayer
        verify(mMockBuilder, times(1)).build();
    }

    @Test
    public void getOverlaySize_roundsUpToEven() {
        Rect appBounds = new Rect(0, 0, 100, 100);
        Rect destinationBounds = new Rect(0, 0, 50, 50);

        int size = OptimizedPipAppIconOverlay.getOverlaySize(appBounds, destinationBounds);
        assertEquals(102, size);

        appBounds = new Rect(0, 0, 101, 101);
        size = OptimizedPipAppIconOverlay.getOverlaySize(appBounds, destinationBounds);
        assertEquals(102, size);
    }

    @Test
    public void attach_setsCorrectTransactionState() {
        OptimizedPipAppIconOverlay overlay = new OptimizedPipAppIconOverlay(
                mContext, new Rect(0, 0, 100, 100), new Rect(0, 0, 50, 50),
                mock(Drawable.class), 40, mMockBuilderFactory, mMockTransactionFactory) {
        };
        SurfaceControl parentLeash = mock(SurfaceControl.class);

        // Constructor already called some show() and other methods.
        // We clear them to verify ONLY what attach() does.
        clearInvocations(mMockTransaction);

        overlay.attach(mMockTransaction, parentLeash);

        verify(mMockTransaction).show(mMockLeash);
        verify(mMockTransaction).setLayer(mMockLeash, Integer.MAX_VALUE);
        verify(mMockTransaction).setAlpha(mMockLeash, 0f);
        verify(mMockTransaction).reparent(mMockLeash, parentLeash);
        verify(mMockTransaction).apply();
    }

    @Test
    public void detach_removesIconLayer() {
        OptimizedPipAppIconOverlay overlay = new OptimizedPipAppIconOverlay(
                mContext, new Rect(0, 0, 100, 100), new Rect(0, 0, 50, 50),
                mock(Drawable.class), 40, mMockBuilderFactory, mMockTransactionFactory) {
        };

        overlay.detach(mMockTransaction);

        // One for mIconLayer, one for mLeash (via super.detach)
        verify(mMockTransaction, times(2)).remove(any());
    }

    @Test
    public void boundsOverlay_onAnimationUpdate_setsMatrixAndAlpha() {
        Rect appBounds = new Rect(0, 0, 100, 100);
        OptimizedPipAppIconOverlay.PipAppIconBoundsOverlay overlay =
                new OptimizedPipAppIconOverlay.PipAppIconBoundsOverlay(
                        mContext, appBounds, new Rect(0, 0, 50, 50),
                        mock(Drawable.class), 40, mMockBuilderFactory, mMockTransactionFactory);

        overlay.onAnimationUpdate(mMockTransaction, new Rect(0, 0, 80, 80), 0.75f);

        verify(mMockTransaction).setMatrix(eq(mMockLeash), any(), any());
        verify(mMockTransaction).setAlpha(mMockLeash, 0.5f);
    }

    @Test
    public void scaleOverlay_onAnimationUpdate_setsMatrixAndAlpha() {
        OptimizedPipAppIconOverlay.PipAppIconScaleOverlay overlay =
                new OptimizedPipAppIconOverlay.PipAppIconScaleOverlay(
                        mContext, new Rect(0, 0, 100, 100), new Rect(0, 0, 50, 50),
                        mock(Drawable.class), 40, mMockBuilderFactory, mMockTransactionFactory);

        overlay.onAnimationUpdate(mMockTransaction, 0.5f, 0.75f, new Rect(0, 0, 50, 50));

        verify(mMockTransaction).setMatrix(eq(mMockLeash), any(), any());
        verify(mMockTransaction).setAlpha(mMockLeash, 0.5f);
    }

    @Test
    public void getContentOverlayColor_adaptiveIconWithColorBackground_returnsIconColor() {
        AdaptiveIconDrawable mockIcon = mock(AdaptiveIconDrawable.class);
        ColorDrawable mockBackground = new ColorDrawable(Color.RED);
        when(mockIcon.getBackground()).thenReturn(mockBackground);

        OptimizedPipAppIconOverlay overlay =
                mock(OptimizedPipAppIconOverlay.class);
        when(overlay.getContentOverlayColor(any(), any())).thenCallRealMethod();

        float[] color = overlay.getContentOverlayColor(mContext, mockIcon);

        assertEquals(1f, color[0], 0.01f);
        assertEquals(0f, color[1], 0.01f);
        assertEquals(0f, color[2], 0.01f);
    }

    @Test
    public void getContentOverlayColor_adaptiveIconWithNonColorBackground_returnsThemeColor() {
        AdaptiveIconDrawable mockIcon = mock(AdaptiveIconDrawable.class);
        Drawable mockBackground = mock(Drawable.class);
        when(mockIcon.getBackground()).thenReturn(mockBackground);

        OptimizedPipAppIconOverlay overlay =
                mock(OptimizedPipAppIconOverlay.class);
        when(overlay.getContentOverlayColor(any(), any())).thenCallRealMethod();
        when(overlay.getContentOverlayColor(any())).thenCallRealMethod();

        float[] color = overlay.getContentOverlayColor(mContext, mockIcon);

        assertEquals(0f, color[0], 0.01f);
        assertEquals(0f, color[1], 0.01f);
        assertEquals(1f, color[2], 0.01f); // BLUE from setUp
    }

    @Test
    public void getContentOverlayColor_nonAdaptiveIcon_returnsThemeColor() {
        Drawable mockIcon = mock(Drawable.class);

        OptimizedPipAppIconOverlay overlay =
                mock(OptimizedPipAppIconOverlay.class);
        when(overlay.getContentOverlayColor(any(), any())).thenCallRealMethod();
        when(overlay.getContentOverlayColor(any())).thenCallRealMethod();

        float[] color = overlay.getContentOverlayColor(mContext, mockIcon);

        assertEquals(0f, color[0], 0.01f);
        assertEquals(0f, color[1], 0.01f);
        assertEquals(1f, color[2], 0.01f); // BLUE from setUp
    }
}
