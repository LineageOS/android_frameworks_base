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

package com.android.server.am;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.hardware.HardwareBuffer;
import android.util.DisplayMetrics;
import android.view.IWindowManager;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewRootImpl;
import android.view.ViewTreeObserver;
import android.view.WindowManagerGlobal;
import android.window.ScreenCaptureInternal;

import com.android.modules.utils.testing.ExtendedMockitoRule;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.quality.Strictness;

public final class WallpaperBackgroundDecoratorTest {

    @Mock private Context mContext;
    @Mock private Resources mResources;
    @Mock private View mView;
    @Mock private ViewRootImpl mViewRootImpl;
    @Mock private ViewTreeObserver mViewTreeObserver;
    @Mock private SurfaceControl mParentSurfaceControl;
    @Mock private IWindowManager mIWindowManager;
    @Mock private SurfaceControl mWallpaperMirrorSurface;
    @Mock private ScreenCaptureInternal.ScreenshotHardwareBuffer mScreenshotBuffer;
    @Mock private HardwareBuffer mHardwareBuffer;
    @Mock private SurfaceControl.Transaction mTransaction;
    @Mock private SurfaceControl.Builder mSurfaceBuilder;
    @Mock private SurfaceControl mCreatedSurfaceControl;

    private View.OnAttachStateChangeListener mAttachListener;
    private ViewTreeObserver.OnGlobalLayoutListener mLayoutListener;
    private WallpaperBackgroundDecorator mDecorator;

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this)
                    .mockStatic(WindowManagerGlobal.class)
                    .mockStatic(ScreenCaptureInternal.class)
                    .setStrictness(Strictness.LENIENT)
                    .build();

    @Before
    public void setUp() throws Exception {
        when(mContext.getResources()).thenReturn(mResources);
        when(mContext.getDisplayId()).thenReturn(0);

        DisplayMetrics metrics = new DisplayMetrics();
        metrics.widthPixels = 1080;
        metrics.heightPixels = 1920;
        metrics.density = 2.0f;
        when(mResources.getDisplayMetrics()).thenReturn(metrics);

        when(mView.getViewTreeObserver()).thenReturn(mViewTreeObserver);
        when(mViewTreeObserver.isAlive()).thenReturn(true);
        when(mView.getViewRootImpl()).thenReturn(mViewRootImpl);
        when(mView.getWidth()).thenReturn(1080);
        when(mView.getHeight()).thenReturn(1920);

        when(mViewRootImpl.getSurfaceControl()).thenReturn(mParentSurfaceControl);
        when(mParentSurfaceControl.isValid()).thenReturn(true);

        when(WindowManagerGlobal.getWindowManagerService()).thenReturn(mIWindowManager);
        when(mIWindowManager.mirrorWallpaperSurface(anyInt()))
                .thenReturn(mWallpaperMirrorSurface);

        when(ScreenCaptureInternal.captureLayers(any(), any(), anyFloat()))
                .thenReturn(mScreenshotBuffer);
        when(mScreenshotBuffer.getHardwareBuffer()).thenReturn(mHardwareBuffer);

        when(mSurfaceBuilder.setName(any())).thenReturn(mSurfaceBuilder);
        when(mSurfaceBuilder.setColorLayer()).thenReturn(mSurfaceBuilder);
        when(mSurfaceBuilder.setEffectLayer()).thenReturn(mSurfaceBuilder);
        when(mSurfaceBuilder.setParent(any())).thenReturn(mSurfaceBuilder);
        when(mSurfaceBuilder.setCallsite(any())).thenReturn(mSurfaceBuilder);
        when(mSurfaceBuilder.build()).thenReturn(mCreatedSurfaceControl);
        when(mCreatedSurfaceControl.isValid()).thenReturn(true);

        when(mTransaction.reparent(any(), any())).thenReturn(mTransaction);
        when(mTransaction.setLayer(any(), anyInt())).thenReturn(mTransaction);
        when(mTransaction.setColor(any(), any())).thenReturn(mTransaction);
        when(mTransaction.setBuffer(any(), any(HardwareBuffer.class))).thenReturn(mTransaction);
        when(mTransaction.show(any())).thenReturn(mTransaction);
        when(mTransaction.setWindowCrop(any(), anyInt(), anyInt())).thenReturn(mTransaction);
        when(mTransaction.setBackgroundBlurRadius(any(), anyInt())).thenReturn(mTransaction);

        mDecorator = spy(new WallpaperBackgroundDecorator(mContext, 34));
        doReturn(mTransaction).when(mDecorator).createTransaction();
        doReturn(mSurfaceBuilder).when(mDecorator).createSurfaceBuilder();
    }

    private void attachAndLayoutView() {
        mDecorator.attachToView(mView);

        ArgumentCaptor<View.OnAttachStateChangeListener> attachCaptor =
                ArgumentCaptor.forClass(View.OnAttachStateChangeListener.class);
        verify(mView).addOnAttachStateChangeListener(attachCaptor.capture());
        mAttachListener = attachCaptor.getValue();

        mAttachListener.onViewAttachedToWindow(mView);

        ArgumentCaptor<ViewTreeObserver.OnGlobalLayoutListener> layoutCaptor =
                ArgumentCaptor.forClass(ViewTreeObserver.OnGlobalLayoutListener.class);
        verify(mViewTreeObserver).addOnGlobalLayoutListener(layoutCaptor.capture());
        mLayoutListener = layoutCaptor.getValue();

        mLayoutListener.onGlobalLayout();
    }

    /**
     * Verifies that attaching to a fully laid-out view successfully triggers wallpaper surface
     * mirroring, captures layers, assembles composite backgrounds, and cleans up mirrors.
     */
    @Test
    public void testAttachToView_Success_AssemblesSurfaces() {
        attachAndLayoutView();

        // Verify observer cleanup
        verify(mViewTreeObserver).removeOnGlobalLayoutListener(mLayoutListener);

        // Verify mirror surface cleanup occurred after taking snapshot
        verify(mWallpaperMirrorSurface).release();

        // Explicitly verify composite background layer assembly depths and visibility
        verify(mTransaction).setLayer(any(), eq(-3));
        verify(mTransaction).setLayer(any(), eq(-2));
        verify(mTransaction).setLayer(any(), eq(-1));
        verify(mTransaction).setBuffer(any(), eq(mHardwareBuffer));
        verify(mTransaction).setBackgroundBlurRadius(any(), anyInt());
        verify(mTransaction, times(3)).show(any());
        verify(mTransaction).apply();
    }

    /**
     * Verifies that if the captured snapshot fails to extract a valid HardwareBuffer, setup
     * aborts gracefully and releases local mirrored controls without throwing exceptions.
     */
    @Test
    public void testAttachToView_NullHardwareBuffer_GracefulAbort() {
        when(mScreenshotBuffer.getHardwareBuffer()).thenReturn(null);

        attachAndLayoutView();

        // Setup should abort gracefully if buffer is null
        verify(mWallpaperMirrorSurface).release();
    }

    /**
     * Verifies that if the target ViewRootImpl's parent SurfaceControl is invalid or missing,
     * setup early-exits safely before attempting to assemble composite background layers.
     */
    @Test
    public void testAttachToView_MissingParentSurface_GracefulAbort() throws Exception {
        when(mParentSurfaceControl.isValid()).thenReturn(false);

        attachAndLayoutView();

        // Setup should abort before attempting to configure composite background layers
        verify(mTransaction, never()).setColor(any(), any());
        verify(mTransaction, never()).setBackgroundBlurRadius(any(), anyInt());
    }

    /**
     * Verifies that detaching the container view correctly triggers release() on all created
     * background surfaces, mathematically preventing low-level native memory leaks.
     */
    @Test
    public void testDetachFromWindow_ReleasesSurfacesSafely() {
        attachAndLayoutView();

        // Simulate detach to verify cleanup releases assembled surfaces and unregisters listener
        mAttachListener.onViewDetachedFromWindow(mView);
        verify(mView).removeOnAttachStateChangeListener(mAttachListener);
        verify(mCreatedSurfaceControl, times(4)).release();
        verify(mHardwareBuffer).close();
    }

    /**
     * Verifies that if an exception is thrown during composition setup, the original
     * background drawable is restored back to the target view.
     */
    @Test
    public void testAttachToView_ExceptionDuringSetup_RestoresBackground() {
        Drawable dummyDrawable = mock(Drawable.class);
        when(mView.getBackground()).thenReturn(dummyDrawable);

        // Force exception during surface creation (on consecutive calls to build())
        when(mSurfaceBuilder.build())
                .thenReturn(mCreatedSurfaceControl)
                .thenThrow(new RuntimeException("Test Exception"));

        attachAndLayoutView();

        // Verify we cleaned up and restored background
        verify(mView).setBackground(eq(null)); // cleared first
        verify(mView).setBackground(eq(dummyDrawable)); // restored after exception
        verify(mHardwareBuffer).close();
    }
}
