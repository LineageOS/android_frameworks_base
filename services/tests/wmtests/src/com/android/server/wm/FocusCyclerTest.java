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

import static android.view.WindowManager.LayoutParams.TYPE_BASE_APPLICATION;
import static android.view.WindowManager.LayoutParams.TYPE_NAVIGATION_BAR;
import static android.view.WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL;
import static android.view.WindowManager.LayoutParams.TYPE_STATUS_BAR;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.Presubmit;
import android.view.WindowManager;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

/**
 * Tests for the {@link FocusCycler} class.
 *
 * Build/Install/Run:
 * atest WmTests:FocusCyclerTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class FocusCyclerTest extends WindowTestsBase {

    private FocusCycler mFocusCycler;

    @Before
    public void setUp() throws Exception {
        mFocusCycler = new FocusCycler(mContext, mWm);
    }

    @Test
    public void testCycleGlobalFocus_noTargets() {
        mFocusCycler.cycleGlobalFocus();
        assertNull(mDisplayContent.mCurrentFocus);
    }

    @Test
    public void testCycleGlobalFocus_cyclesBetweenWindows() {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState taskBar = newWindowBuilder("taskBar", TYPE_NAVIGATION_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin = newWindowBuilder("appWin", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();

        statusBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(statusBar);

        taskBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(taskBar);

        appWin.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin);

        assertTrue(statusBar.canReceiveKeys());
        assertTrue(taskBar.canReceiveKeys());
        assertTrue(appWin.canReceiveKeys());

        mDisplayContent.mCurrentFocus = appWin;

        List<WindowState> visited = new ArrayList<>();
        WindowState current = appWin;

        for (int i = 0; i < 3; i++) {
            mDisplayContent.mCurrentFocus = current;
            mFocusCycler.cycleGlobalFocus();
            WindowState target = mDisplayContent.mCurrentFocus;

            visited.add(target);
            current = target;
        }

        assertEquals(3, visited.size());
        assertEquals(taskBar, visited.get(0));
        assertEquals(statusBar, visited.get(1));
        assertEquals(appWin, visited.get(2));
    }

    @Test
    public void testCycleGlobalFocus_usesLastFocusedApp() {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState navBarPanel = newWindowBuilder("navBarPanel", TYPE_NAVIGATION_BAR_PANEL)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState taskBar = newWindowBuilder("taskBar", TYPE_NAVIGATION_BAR)
                .setDisplay(mDisplayContent)
                .build();

        // Create appWin2 first, so it is BELOW appWin1 in traversal order
        final WindowState appWin2 = newWindowBuilder("appWin2", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin1 = newWindowBuilder("appWin1", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();

        statusBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(statusBar);

        navBarPanel.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(navBarPanel);

        taskBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(taskBar);

        appWin1.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin1);

        appWin2.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin2);

        // Simulate appWin2 getting focus last
        mWm.mWindowMap.put(appWin2.mClient.asBinder(), appWin2);
        mFocusCycler.focusChanged(appWin2.mClient.asBinder());

        // Set current focus to StatusBar, so next should be App.
        mDisplayContent.mCurrentFocus = statusBar;

        mFocusCycler.cycleGlobalFocus();

        // It should pick appWin2 because it was last focused, even though appWin1 is on top.
        assertEquals(appWin2, mDisplayContent.mCurrentFocus);
    }

    @Test
    public void testCycleGlobalFocus_CycleBetweenWindowsIncludesnavBarPanel() {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState navBarPanel = newWindowBuilder("navBarPanel", TYPE_NAVIGATION_BAR_PANEL)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin = newWindowBuilder("appWin", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState taskBar = newWindowBuilder("taskBar", TYPE_NAVIGATION_BAR)
                .setDisplay(mDisplayContent)
                .build();

        statusBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(statusBar);

        navBarPanel.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(navBarPanel);

        appWin.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin);

        taskBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(taskBar);

        assertTrue(statusBar.canReceiveKeys());
        assertTrue(navBarPanel.canReceiveKeys());
        assertTrue(appWin.canReceiveKeys());
        assertTrue(taskBar.canReceiveKeys());

        mDisplayContent.mCurrentFocus = appWin;

        List<WindowState> visited = new ArrayList<>();
        WindowState current = appWin;

        for (int i = 0; i < 4; i++) {
            mDisplayContent.mCurrentFocus = current;
            mFocusCycler.cycleGlobalFocus();
            WindowState target = mDisplayContent.mCurrentFocus;

            visited.add(target);
            current = target;
        }

        assertEquals(4, visited.size());
        assertEquals(navBarPanel, visited.get(0));
        assertEquals(taskBar, visited.get(1));
        assertEquals(statusBar, visited.get(2));
        assertEquals(appWin, visited.get(3));
    }
}
