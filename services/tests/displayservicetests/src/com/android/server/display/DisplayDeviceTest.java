/*
 * Copyright (C) 2023 The Android Open Source Project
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

import static android.view.Display.Mode.FLAG_ANISOTROPY_CORRECTION;
import static android.view.Display.Mode.FLAG_SIZE_OVERRIDE;
import static android.view.Display.Mode.INVALID_MODE_ID;
import static android.view.Surface.ROTATION_0;
import static android.view.Surface.ROTATION_180;
import static android.view.Surface.ROTATION_270;
import static android.view.Surface.ROTATION_90;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.graphics.Point;
import android.graphics.Rect;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceControl;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.display.utils.DebugTransactionDetails;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

/**
 * Tests for the {@link DisplayDevice} class.
 *
 * Build/Install/Run:
 * atest DisplayServicesTests:DisplayDeviceTest
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class DisplayDeviceTest {
    private final DisplayDeviceInfo mDisplayDeviceInfo = new DisplayDeviceInfo();
    private static final int WIDTH = 500;
    private static final int HEIGHT = 900;
    private static final int OTHER_WIDTH = 550;
    private static final int OTHER_HEIGHT = 950;
    private static final Point PORTRAIT_SIZE = new Point(WIDTH, HEIGHT);
    private static final Point PORTRAIT_OTHER_SIZE = new Point(OTHER_WIDTH, OTHER_HEIGHT);
    private static final Point PORTRAIT_DOUBLE_WIDTH = new Point(2 * WIDTH, HEIGHT);
    private static final Point LANDSCAPE_SIZE = new Point(HEIGHT, WIDTH);
    private static final Point LANDSCAPE_OTHER_SIZE = new Point(OTHER_HEIGHT, OTHER_WIDTH);
    private static final Point LANDSCAPE_DOUBLE_HEIGHT = new Point(HEIGHT, 2 * WIDTH);

    private static final DebugTransactionDetails DEBUG_TRANSACTION_DETAILS =
            new DebugTransactionDetails();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private SurfaceControl.Transaction mMockTransaction;

    @Mock
    private DisplayAdapter mMockDisplayAdapter;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        mDisplayDeviceInfo.width = WIDTH;
        mDisplayDeviceInfo.height = HEIGHT;
        mDisplayDeviceInfo.rotation = ROTATION_0;
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_notRotated_userModeNotSet() {
        mDisplayDeviceInfo.type = Display.TYPE_EXTERNAL;
        mDisplayDeviceInfo.xDpi = 0.5f;
        mDisplayDeviceInfo.yDpi = 1.0f;
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked()).isEqualTo(
                PORTRAIT_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_notRotated_userModeNormal() {
        mDisplayDeviceInfo.type = Display.TYPE_EXTERNAL;
        mDisplayDeviceInfo.xDpi = 0.5f;
        mDisplayDeviceInfo.yDpi = 1.0f;
        setUserPreferredMode(TestUtilsKt.createDisplayMode(
                /* id= */ 1, /* parentId= */ 2, /* sfModeId= */ INVALID_MODE_ID,
                /* flags= */ 0, OTHER_WIDTH, OTHER_HEIGHT));
        FakeDisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked()).isEqualTo(PORTRAIT_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_notRotated_userModeSizeOverride() {
        mDisplayDeviceInfo.type = Display.TYPE_EXTERNAL;
        mDisplayDeviceInfo.xDpi = 0.5f;
        mDisplayDeviceInfo.yDpi = 1.0f;
        setUserPreferredMode(TestUtilsKt.createDisplayMode(
                /* id= */ 1, /* parentId= */ 2, /* sfModeId= */ INVALID_MODE_ID,
                FLAG_SIZE_OVERRIDE, OTHER_WIDTH, OTHER_HEIGHT));

        FakeDisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);

        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked())
                .isEqualTo(PORTRAIT_OTHER_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_notRotated_anisotropicDefaultMode() {
        Display.Mode defaultMode = TestUtilsKt.createDisplayMode(
                /* id= */ 1, /* parentId= */ INVALID_MODE_ID, /* sfModeId= */ INVALID_MODE_ID,
                0, WIDTH, HEIGHT);
        Display.Mode anisotropyCorrectedMode = TestUtilsKt.createDisplayMode(
                /* id= */ 2, /* parentId= */ 1, /* sfModeId= */ INVALID_MODE_ID,
                FLAG_ANISOTROPY_CORRECTION, OTHER_WIDTH, OTHER_HEIGHT);

        mDisplayDeviceInfo.type = Display.TYPE_EXTERNAL;
        mDisplayDeviceInfo.xDpi = 0.5f;
        mDisplayDeviceInfo.yDpi = 1.0f;
        mDisplayDeviceInfo.supportedModes =
                new Display.Mode[] { defaultMode, anisotropyCorrectedMode };
        mDisplayDeviceInfo.modeId = defaultMode.getModeId();

        FakeDisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);

        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked())
                .isEqualTo(PORTRAIT_OTHER_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_notRotated() {
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked()).isEqualTo(PORTRAIT_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_rotation0() {
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_0, new Rect(), new Rect(),
                DEBUG_TRANSACTION_DETAILS, false);
        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked()).isEqualTo(PORTRAIT_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_rotation90_userModeNotSet() {
        mDisplayDeviceInfo.type = Display.TYPE_EXTERNAL;
        mDisplayDeviceInfo.xDpi = 0.5f;
        mDisplayDeviceInfo.yDpi = 1.0f;
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_90, new Rect(), new Rect(),
                DEBUG_TRANSACTION_DETAILS, false);
        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked()).isEqualTo(
                LANDSCAPE_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_rotation90_userModeNormal() {
        mDisplayDeviceInfo.type = Display.TYPE_EXTERNAL;
        mDisplayDeviceInfo.xDpi = 0.5f;
        mDisplayDeviceInfo.yDpi = 1.0f;
        setUserPreferredMode(TestUtilsKt.createDisplayMode(
                /* id= */ 1, /* parentId= */ 2, /* sfModeId= */ INVALID_MODE_ID,
                /* flags= */ 0, OTHER_WIDTH, OTHER_HEIGHT));
        FakeDisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_90, new Rect(), new Rect(),
                DEBUG_TRANSACTION_DETAILS, false);

        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked()).isEqualTo(LANDSCAPE_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_rotation90_userModeSizeOverride() {
        mDisplayDeviceInfo.type = Display.TYPE_EXTERNAL;
        mDisplayDeviceInfo.xDpi = 0.5f;
        mDisplayDeviceInfo.yDpi = 1.0f;
        setUserPreferredMode(TestUtilsKt.createDisplayMode(
                /* id= */ 1, /* parentId= */ 2, /* sfModeId= */ INVALID_MODE_ID,
                FLAG_SIZE_OVERRIDE, OTHER_WIDTH, OTHER_HEIGHT));
        FakeDisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_90, new Rect(), new Rect(),
                DEBUG_TRANSACTION_DETAILS, false);

        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked())
                .isEqualTo(LANDSCAPE_OTHER_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_rotation90_anisotropicDefaultMode() {
        Display.Mode defaultMode = TestUtilsKt.createDisplayMode(
                /* id= */ 1, /* parentId= */ INVALID_MODE_ID, /* sfModeId= */ INVALID_MODE_ID,
                0, WIDTH, HEIGHT);
        Display.Mode anisotropyCorrectedMode = TestUtilsKt.createDisplayMode(
                /* id= */ 2, /* parentId= */ 1, /* sfModeId= */ INVALID_MODE_ID,
                FLAG_ANISOTROPY_CORRECTION, OTHER_WIDTH, OTHER_HEIGHT);

        mDisplayDeviceInfo.type = Display.TYPE_EXTERNAL;
        mDisplayDeviceInfo.xDpi = 0.5f;
        mDisplayDeviceInfo.yDpi = 1.0f;
        mDisplayDeviceInfo.supportedModes =
                new Display.Mode[] { defaultMode, anisotropyCorrectedMode };
        mDisplayDeviceInfo.modeId = defaultMode.getModeId();

        FakeDisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_90, new Rect(), new Rect(),
                DEBUG_TRANSACTION_DETAILS, false);

        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked())
                .isEqualTo(LANDSCAPE_OTHER_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_rotation90() {
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_90, new Rect(), new Rect(),
                DEBUG_TRANSACTION_DETAILS, false);
        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked()).isEqualTo(LANDSCAPE_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_rotation180() {
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_180, new Rect(), new Rect(),
                DEBUG_TRANSACTION_DETAILS, false);
        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked()).isEqualTo(PORTRAIT_SIZE);
    }

    @Test
    public void testGetDisplaySurfaceDefaultSizeLocked_rotation270() {
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_270, new Rect(), new Rect(),
                DEBUG_TRANSACTION_DETAILS, false);
        assertThat(displayDevice.getDisplaySurfaceDefaultSizeLocked()).isEqualTo(LANDSCAPE_SIZE);
    }

    @Test
    public void testSetProjectionLocked_forceProjectionUpdate() {
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        Rect layerStackRect = new Rect(0, 0, 100, 200);
        Rect displayRect = new Rect(0, 0, 100, 200);

        // First call initializes the cache and applies display projection
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_90, layerStackRect,
                displayRect, DEBUG_TRANSACTION_DETAILS, false);
        verify(mMockTransaction).setDisplayProjection(isNull(), eq(ROTATION_90), eq(layerStackRect),
                eq(displayRect));

        Mockito.clearInvocations(mMockTransaction);

        // Second call with same values, do not call setDisplayProjection
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_90, layerStackRect,
                displayRect, DEBUG_TRANSACTION_DETAILS, false);
        verify(mMockTransaction, never()).setDisplayProjection(isNull(), anyInt(), any(), any());

        Mockito.clearInvocations(mMockTransaction);

        // Third call with same values but forceProjectionUpdate = true
        // should call setDisplayProjection
        displayDevice.setProjectionLocked(mMockTransaction, ROTATION_90, layerStackRect,
                displayRect, DEBUG_TRANSACTION_DETAILS, true);
        verify(mMockTransaction).setDisplayProjection(isNull(), eq(ROTATION_90), eq(layerStackRect),
                eq(displayRect));
    }

    @Test
    public void testSetDisplaySize_landscapeInstallRotation() {
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        mDisplayDeviceInfo.installOrientation = Surface.ROTATION_0;
        mDisplayDeviceInfo.width = WIDTH;
        mDisplayDeviceInfo.height = 200;
        displayDevice.configureDisplaySizeLocked(mMockTransaction, DEBUG_TRANSACTION_DETAILS);
        verify(mMockTransaction).setDisplaySize(isNull(), eq(WIDTH), eq(200));

        Mockito.clearInvocations(mMockTransaction);

        mDisplayDeviceInfo.installOrientation = Surface.ROTATION_180;
        mDisplayDeviceInfo.width = 300;
        mDisplayDeviceInfo.height = 200;
        displayDevice.configureDisplaySizeLocked(mMockTransaction, DEBUG_TRANSACTION_DETAILS);
        verify(mMockTransaction).setDisplaySize(isNull(), eq(300), eq(200));
    }

    @Test
    public void testSetDisplaySize_portraitInstallRotation() {
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        mDisplayDeviceInfo.installOrientation = Surface.ROTATION_90;
        mDisplayDeviceInfo.width = WIDTH;
        mDisplayDeviceInfo.height = 200;
        displayDevice.configureDisplaySizeLocked(mMockTransaction, DEBUG_TRANSACTION_DETAILS);
        verify(mMockTransaction).setDisplaySize(isNull(), eq(200), eq(WIDTH));

        Mockito.clearInvocations(mMockTransaction);

        mDisplayDeviceInfo.installOrientation = Surface.ROTATION_270;
        mDisplayDeviceInfo.width = 300;
        mDisplayDeviceInfo.height = 200;
        displayDevice.configureDisplaySizeLocked(mMockTransaction, DEBUG_TRANSACTION_DETAILS);
        verify(mMockTransaction).setDisplaySize(isNull(), eq(200), eq(300));
    }

    @Test
    public void testSetDisplaySize_invokedOnlyAfterResize() {
        DisplayDevice displayDevice = new FakeDisplayDevice(mDisplayDeviceInfo,
                mMockDisplayAdapter);
        mDisplayDeviceInfo.installOrientation = Surface.ROTATION_90;
        mDisplayDeviceInfo.width = 100;
        mDisplayDeviceInfo.height = 200;
        displayDevice.configureDisplaySizeLocked(mMockTransaction, DEBUG_TRANSACTION_DETAILS);
        verify(mMockTransaction).setDisplaySize(isNull(), eq(200), eq(100));

        Mockito.clearInvocations(mMockTransaction);

        displayDevice.configureDisplaySizeLocked(mMockTransaction, DEBUG_TRANSACTION_DETAILS);
        verify(mMockTransaction, never()).setDisplaySize(isNull(), anyInt(), anyInt());

        mDisplayDeviceInfo.width = 300;
        mDisplayDeviceInfo.height = 400;
        displayDevice.configureDisplaySizeLocked(mMockTransaction, DEBUG_TRANSACTION_DETAILS);
        verify(mMockTransaction).setDisplaySize(isNull(), eq(400), eq(300));
    }

    private void setUserPreferredMode(Display.Mode mode) {
        mDisplayDeviceInfo.supportedModes = new Display.Mode[] { mode };
        mDisplayDeviceInfo.userPreferredModeId = mode.getModeId();
    }

    private static class FakeDisplayDevice extends DisplayDevice {
        private final DisplayDeviceInfo mDisplayDeviceInfo;

        FakeDisplayDevice(DisplayDeviceInfo displayDeviceInfo, DisplayAdapter displayAdapter) {
            super(displayAdapter, /* displayToken= */ null, /* uniqueId= */ "",
                    InstrumentationRegistry.getInstrumentation().getContext());
            mDisplayDeviceInfo = displayDeviceInfo;
        }

        @Override
        public boolean hasStableUniqueId() {
            return false;
        }

        @Override
        public DisplayDeviceInfo getDisplayDeviceInfoLocked() {
            return mDisplayDeviceInfo;
        }
    }
}
