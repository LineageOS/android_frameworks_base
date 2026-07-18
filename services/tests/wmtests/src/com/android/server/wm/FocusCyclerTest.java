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
import static android.view.WindowManager.LayoutParams.TYPE_NOTIFICATION_SHADE;
import static android.view.WindowManager.LayoutParams.TYPE_STATUS_BAR_SUB_PANEL;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import android.graphics.Rect;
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
        mFocusCycler.cycleGlobalFocus(true);
        assertNull(mDisplayContent.mCurrentFocus);

        mFocusCycler.cycleGlobalFocus(false);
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
        mFocusCycler.onFocusedInputTargetChanged(appWin);

        List<WindowState> visited = new ArrayList<>();
        WindowState current = appWin;

        for (int i = 0; i < 3; i++) {
            mFocusCycler.onFocusedInputTargetChanged(current);
            mDisplayContent.mCurrentFocus = current;
            mFocusCycler.cycleGlobalFocus(true);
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
        mFocusCycler.onFocusedInputTargetChanged(statusBar);

        mFocusCycler.cycleGlobalFocus(true);

        // It should pick appWin2 because it was last focused, even though appWin1 is on top.
        assertEquals(appWin2, mDisplayContent.mCurrentFocus);
    }

    @Test
    public void testCycleGlobalFocus_usesApplicationOverlayIfLastFocused() {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR)
                .setDisplay(mDisplayContent)
                .build();

        // Create background app
        final WindowState appWin = newWindowBuilder("appWin", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();

        // Create an application overlay
        final WindowState overlayWin = newWindowBuilder("overlayWin",
                android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                .setDisplay(mDisplayContent)
                .build();

        statusBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(statusBar);

        appWin.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin);

        overlayWin.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(overlayWin);

        // Simulate appWin getting focus
        mWm.mWindowMap.put(appWin.mClient.asBinder(), appWin);
        mFocusCycler.focusChanged(appWin.mClient.asBinder());

        // Simulate overlayWin getting focus
        mWm.mWindowMap.put(overlayWin.mClient.asBinder(), overlayWin);
        mFocusCycler.focusChanged(overlayWin.mClient.asBinder());

        // Set current focus to StatusBar, so next should be the top app
        mDisplayContent.mCurrentFocus = statusBar;
        mFocusCycler.onFocusedInputTargetChanged(statusBar);

        mFocusCycler.cycleGlobalFocus(true);

        // It should pick overlayWin because it was the last focused app window!
        assertEquals(overlayWin, mDisplayContent.mCurrentFocus);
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
        mFocusCycler.onFocusedInputTargetChanged(appWin);

        List<WindowState> visited = new ArrayList<>();
        WindowState current = appWin;

        for (int i = 0; i < 4; i++) {
            mFocusCycler.onFocusedInputTargetChanged(current);
            mDisplayContent.mCurrentFocus = current;
            mFocusCycler.cycleGlobalFocus(true);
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

    @Test
    public void testCycleGlobalFocus_includesEmbeddedWindowHostInCycle() {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin1 = newWindowBuilder("appWin1", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin2 = newWindowBuilder("appWin2", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();

        statusBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(statusBar);

        appWin1.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin1);

        appWin2.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin2);

        // Mock the embedded window to simulate an embedded window gaining focus
        final android.os.IBinder embeddedToken = new android.os.Binder();
        EmbeddedWindowController.EmbeddedWindow embeddedWindow =
                mock(EmbeddedWindowController.EmbeddedWindow.class);
        embeddedWindow.mHostWindowState = appWin2;

        // Spy on the EmbeddedWindowController to return our mocked embedded window
        spyOn(mWm.mEmbeddedWindowController);
        doReturn(embeddedWindow).when(mWm.mEmbeddedWindowController)
                .getByWindowToken(embeddedToken);

        // Simulate the embedded window getting focus
        mFocusCycler.focusChanged(embeddedToken);

        // Set current focus to StatusBar, so next should be App.
        mDisplayContent.mCurrentFocus = statusBar;
        mFocusCycler.onFocusedInputTargetChanged(statusBar);

        mFocusCycler.cycleGlobalFocus(true);

        // Verify focus cycles to the host application window of the embedded window
        assertEquals(appWin2, mDisplayContent.mCurrentFocus);
    }

    @Test
    public void testCycleGlobalFocus_includesNotificationShade() {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState notificationShade =
                newWindowBuilder("notificationShade", TYPE_NOTIFICATION_SHADE)
                        .setDisplay(mDisplayContent)
                        .build();
        final WindowState appWin = newWindowBuilder("appWin", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();

        spyOn(statusBar);
        spyOn(notificationShade);

        Rect statusBounds = new Rect(0, 0, 1080, 100);
        Rect shadeBounds = new Rect(0, 100, 1080, 1920);

        doReturn(statusBounds).when(statusBar).getBounds();
        doReturn(shadeBounds).when(notificationShade).getBounds();

        statusBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(statusBar);

        notificationShade.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(notificationShade);

        appWin.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin);

        assertTrue(statusBar.canReceiveKeys());
        assertTrue(notificationShade.canReceiveKeys());
        assertTrue(appWin.canReceiveKeys());

        mDisplayContent.mCurrentFocus = appWin;
        mFocusCycler.onFocusedInputTargetChanged(appWin);

        List<WindowState> visited = new ArrayList<>();
        WindowState current = appWin;

        for (int i = 0; i < 3; i++) {
            mFocusCycler.onFocusedInputTargetChanged(current);
            mDisplayContent.mCurrentFocus = current;
            mFocusCycler.cycleGlobalFocus(true);
            WindowState target = mDisplayContent.mCurrentFocus;

            visited.add(target);
            current = target;
        }

        assertEquals(3, visited.size());
        assertEquals(statusBar, visited.get(0));
        assertEquals(notificationShade, visited.get(1));
        assertEquals(appWin, visited.get(2));
    }

    @Test
    public void testCycleGlobalFocusReverse_cyclesBetweenWindows() {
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

        mDisplayContent.mCurrentFocus = appWin;
        mFocusCycler.onFocusedInputTargetChanged(appWin);

        List<WindowState> visited = new ArrayList<>();
        WindowState current = appWin;

        for (int i = 0; i < 3; i++) {
            mFocusCycler.onFocusedInputTargetChanged(current);
            mDisplayContent.mCurrentFocus = current;
            mFocusCycler.cycleGlobalFocus(false /* forward */);
            WindowState target = mDisplayContent.mCurrentFocus;

            visited.add(target);
            current = target;
        }

        assertEquals(3, visited.size());
        assertEquals(statusBar, visited.get(0));
        assertEquals(taskBar, visited.get(1));
        assertEquals(appWin, visited.get(2));
    }

    @Test
    public void testCycleGlobalFocus_skipsObscuredStatusBar() {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState notificationShade = newWindowBuilder(
                    "notificationShade", TYPE_NOTIFICATION_SHADE)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin = newWindowBuilder("appWin", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();

        spyOn(statusBar);
        spyOn(notificationShade);

        Rect statusBounds = new Rect(0, 0, 1080, 100);
        Rect shadeBounds = new Rect(0, 0, 1080, 1920);

        doReturn(statusBounds).when(statusBar).getBounds();
        doReturn(shadeBounds).when(notificationShade).getBounds();

        statusBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(statusBar);

        notificationShade.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(notificationShade);

        appWin.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin);

        assertTrue(statusBar.canReceiveKeys());
        assertTrue(notificationShade.canReceiveKeys());
        assertTrue(appWin.canReceiveKeys());

        mDisplayContent.mCurrentFocus = notificationShade;
        mFocusCycler.onFocusedInputTargetChanged(notificationShade);

        List<WindowState> visited = new ArrayList<>();
        WindowState current = notificationShade;

        for (int i = 0; i < 2; i++) {
            mFocusCycler.onFocusedInputTargetChanged(current);
            mDisplayContent.mCurrentFocus = current;
            mFocusCycler.cycleGlobalFocus(true);
            WindowState target = mDisplayContent.mCurrentFocus;

            visited.add(target);
            current = target;
        }

        assertEquals(2, visited.size());
        assertEquals(appWin, visited.get(0));
        assertEquals(notificationShade, visited.get(1));
    }

    @Test
    public void testCycleGlobalFocus_doesNothingWhenStatusBarSubPanelIsShown() {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState subPanel = newWindowBuilder("subPanel", TYPE_STATUS_BAR_SUB_PANEL)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin = newWindowBuilder("appWin", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();

        statusBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(statusBar);

        subPanel.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(subPanel);

        appWin.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin);

        // Focus is initially on the sub-panel (dialog)
        mDisplayContent.mCurrentFocus = subPanel;
        mFocusCycler.onFocusedInputTargetChanged(subPanel);

        // Attempt to cycle
        mFocusCycler.cycleGlobalFocus(true);

        // Focus should remain on the sub-panel
        assertEquals(subPanel, mDisplayContent.mCurrentFocus);
    }

    @Test
    public void testCycleGlobalFocus_lockScreenCycle() {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState notificationShade = newWindowBuilder(
                    "notificationShade", TYPE_NOTIFICATION_SHADE)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin = newWindowBuilder("appWin", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();
        appWin.mActivityRecord.setVisibleRequested(false);
        appWin.mActivityRecord.setVisible(false);

        spyOn(statusBar);
        spyOn(notificationShade);
        spyOn(mDisplayContent);

        Rect statusBounds = new Rect(0, 0, 1080, 100);
        Rect shadeBounds = new Rect(0, 0, 1080, 1920);

        doReturn(statusBounds).when(statusBar).getBounds();
        doReturn(shadeBounds).when(notificationShade).getBounds();
        doReturn(true).when(mDisplayContent).isKeyguardLocked();

        statusBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(statusBar);

        notificationShade.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(notificationShade);

        // appWin is NOT made visible, simulating it being behind keyguard

        assertTrue(statusBar.canReceiveKeys());
        assertTrue(notificationShade.canReceiveKeys());
        assertFalse(appWin.canReceiveKeys()); // Should be false because not visible

        // Start focus on notificationShade (Bouncer)
        mDisplayContent.mCurrentFocus = notificationShade;
        mFocusCycler.onFocusedInputTargetChanged(notificationShade);

        // Cycle 1st time. Should go to statusBar.
        mFocusCycler.cycleGlobalFocus(true);
        assertEquals(statusBar, mDisplayContent.mCurrentFocus);

        // Cycle 2nd time. Should go back to notificationShade.
        mFocusCycler.onFocusedInputTargetChanged(statusBar);
        mFocusCycler.cycleGlobalFocus(true);
        assertEquals(notificationShade, mDisplayContent.mCurrentFocus);
    }

    @Test
    public void testCycleGlobalFocus_bouncerCycle() {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState taskBar = newWindowBuilder("taskBar", TYPE_NAVIGATION_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState notificationShade = newWindowBuilder(
                    "notificationShade", TYPE_NOTIFICATION_SHADE)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin = newWindowBuilder("appWin", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();

        spyOn(statusBar);
        spyOn(taskBar);
        spyOn(notificationShade);
        spyOn(mDisplayContent);

        Rect statusBounds = new Rect(0, 0, 1080, 100);
        Rect taskBarBounds = new Rect(0, 1800, 1080, 1920);
        Rect shadeBounds = new Rect(0, 0, 1080, 1920);

        doReturn(statusBounds).when(statusBar).getBounds();
        doReturn(taskBarBounds).when(taskBar).getBounds();
        doReturn(shadeBounds).when(notificationShade).getBounds();
        doReturn(true).when(mDisplayContent).isKeyguardLocked();

        statusBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(statusBar);

        taskBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(taskBar);

        notificationShade.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        // Set FLAG_SECURE to simulate Bouncer
        notificationShade.mAttrs.flags |= WindowManager.LayoutParams.FLAG_SECURE;
        makeWindowVisible(notificationShade);

        // Start focus on notificationShade (Bouncer)
        mDisplayContent.mCurrentFocus = notificationShade;
        mFocusCycler.onFocusedInputTargetChanged(notificationShade);

        // Cycle. Should NOT go to statusBar or taskBar, should remain on notificationShade.
        mFocusCycler.cycleGlobalFocus(true);
        assertEquals(notificationShade, mDisplayContent.mCurrentFocus);
    }

    @Test
    public void testCycleGlobalFocus_excludesTaskbarWhenObscuredByShadeOnKeyguard() {
        final WindowState taskBar = newWindowBuilder("taskBar", TYPE_NAVIGATION_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState notificationShade = newWindowBuilder(
                    "notificationShade", TYPE_NOTIFICATION_SHADE)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin = newWindowBuilder("appWin", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();

        spyOn(taskBar);
        spyOn(notificationShade);
        spyOn(mDisplayContent);

        Rect taskBarBounds = new Rect(0, 1800, 1080, 1920);
        Rect shadeBounds = new Rect(0, 0, 1080, 1920);

        doReturn(taskBarBounds).when(taskBar).getBounds();
        doReturn(shadeBounds).when(notificationShade).getBounds();
        doReturn(true).when(mDisplayContent).isKeyguardLocked();

        taskBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(taskBar);

        notificationShade.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(notificationShade);

        appWin.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin);

        // Start focus on appWin
        mDisplayContent.mCurrentFocus = appWin;
        mFocusCycler.onFocusedInputTargetChanged(appWin);

        // Cycle. Taskbar should be excluded because it is covered by shade and keyguard is locked.
        // So it should cycle: appWin -> notificationShade -> appWin (assuming no status bar)
        mFocusCycler.cycleGlobalFocus(true);
        assertEquals(notificationShade, mDisplayContent.mCurrentFocus);

        mFocusCycler.onFocusedInputTargetChanged(notificationShade);
        mFocusCycler.cycleGlobalFocus(true);
        assertEquals(appWin, mDisplayContent.mCurrentFocus);
    }

    @Test
    public void testCycleGlobalFocus_includesTaskbarWhenShadeOpenAndUnlocked() {
        final WindowState taskBar = newWindowBuilder("taskBar", TYPE_NAVIGATION_BAR)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState notificationShade = newWindowBuilder(
                    "notificationShade", TYPE_NOTIFICATION_SHADE)
                .setDisplay(mDisplayContent)
                .build();
        final WindowState appWin = newWindowBuilder("appWin", TYPE_BASE_APPLICATION)
                .setDisplay(mDisplayContent)
                .build();

        spyOn(taskBar);
        spyOn(notificationShade);
        spyOn(mDisplayContent);

        Rect taskBarBounds = new Rect(0, 1800, 1080, 1920);
        Rect shadeBounds = new Rect(0, 0, 1080, 1920);

        doReturn(taskBarBounds).when(taskBar).getBounds();
        doReturn(shadeBounds).when(notificationShade).getBounds();
        doReturn(false).when(mDisplayContent).isKeyguardLocked();

        taskBar.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(taskBar);

        notificationShade.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(notificationShade);

        appWin.mAttrs.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        makeWindowVisible(appWin);

        // Start focus on appWin
        mDisplayContent.mCurrentFocus = appWin;
        mFocusCycler.onFocusedInputTargetChanged(appWin);

        // Cycle. Taskbar should NOT be excluded because keyguard is unlocked.
        // So it should cycle: appWin -> taskBar
        mFocusCycler.cycleGlobalFocus(true);
        assertEquals(taskBar, mDisplayContent.mCurrentFocus);

        // Cycle from taskBar -> notificationShade
        mFocusCycler.onFocusedInputTargetChanged(taskBar);
        mFocusCycler.cycleGlobalFocus(true);
        assertEquals(notificationShade, mDisplayContent.mCurrentFocus);

        // Cycle from notificationShade -> appWin
        mFocusCycler.onFocusedInputTargetChanged(notificationShade);
        mFocusCycler.cycleGlobalFocus(true);
        assertEquals(appWin, mDisplayContent.mCurrentFocus);
    }
}

