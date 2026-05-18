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

package com.android.server.wm;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;

import android.graphics.Matrix;
import android.os.Binder;
import android.platform.test.annotations.Presubmit;
import android.view.InputApplicationHandle;
import android.view.InputWindowHandle;
import android.window.WindowInfosListener.DisplayInfo;

import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

/**
 * Tests for {@link AccessibilityWindowsPopulator}.
 *
 * Build/Install/Run:
 *  atest WmTests:AccessibilityWindowsPopulatorTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class AccessibilityWindowsPopulatorTest extends WindowTestsBase {

    private AccessibilityWindowsPopulator mPopulator;
    private AccessibilityController mAccessibilityController;

    @Before
    public void setUp() throws Exception {
        mAccessibilityController = mock(AccessibilityController.class);
        mPopulator = new AccessibilityWindowsPopulator(mWm, mAccessibilityController);
    }

    @After
    public void tearDown() {
        if (mPopulator != null) {
            mPopulator.setWindowsNotification(false);
        }
    }

    @Test
    public void onWindowInfosChanged_notificationsDisabled_doesNotPopulateMatrix() {
        InputWindowHandle handle = createInputWindowHandle();
        DisplayInfo displayInfo = createDisplayInfo();

        mPopulator.onWindowInfosChanged(new InputWindowHandle[]{handle},
                new DisplayInfo[]{displayInfo});

        List<AccessibilityWindowsPopulator.AccessibilityWindow> outWindows = new ArrayList<>();
        mPopulator.populateVisibleWindowsOnScreenLocked(mDisplayContent.getDisplayId(),
                outWindows, null);
        assertThat(outWindows).isEmpty();
    }

    @Test
    public void onWindowInfosChanged_notificationsEnabled_updatesWindowsSafely() {
        InputWindowHandle handle = createInputWindowHandle();
        DisplayInfo displayInfo = createDisplayInfo();

        mPopulator.setWindowsNotification(true);
        mPopulator.onWindowInfosChanged(new InputWindowHandle[]{handle},
                new DisplayInfo[]{displayInfo});

        List<AccessibilityWindowsPopulator.AccessibilityWindow> outWindows = new ArrayList<>();
        mPopulator.populateVisibleWindowsOnScreenLocked(mDisplayContent.getDisplayId(),
                outWindows, null);
        assertThat(outWindows).isNotEmpty();
    }

    private InputWindowHandle createInputWindowHandle() {
        InputWindowHandle handle = new InputWindowHandle(
                new InputApplicationHandle(new Binder(), "test", 100),
                mDisplayContent.getDisplayId());
        handle.inputConfig = 0; // Visible, not clone
        handle.touchableRegion.set(0, 0, 100, 100);
        handle.frame.set(0, 0, 100, 100);
        handle.transform = new Matrix();
        handle.token = new Binder();
        return handle;
    }

    private DisplayInfo createDisplayInfo() {
        Matrix transform = new Matrix();
        return new DisplayInfo(mDisplayContent.getDisplayId(), 1000, 1000, transform);
    }
}
