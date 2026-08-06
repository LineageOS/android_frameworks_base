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

package com.android.inputmethodservice;

import static android.content.Intent.ACTION_CLOSE_SYSTEM_DIALOGS;
import static android.content.Intent.FLAG_RECEIVER_FOREGROUND;
import static android.view.WindowManager.LayoutParams.TYPE_INPUT_METHOD_DIALOG;

import static com.android.compatibility.common.util.SystemUtil.runWithShellPermissionIdentity;

import static com.google.common.truth.Truth.assertThat;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.server.wm.WindowManagerStateHelper;
import android.view.Gravity;
import android.view.inputmethod.Flags;
import android.view.inputmethod.InputMethodManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.regex.Pattern;

@RequiresFlagsEnabled(Flags.FLAG_IME_SWITCHER_MENU_POSITION)
@MediumTest
@RunWith(AndroidJUnit4.class)
public class ImeSwitcherMenuDialogPositionTest {

    @Rule
    public final CheckFlagsRule mCheckFlagsRule =
            DeviceFlagsValueProvider.createCheckFlagsRule();

    private static final Pattern IME_SWITCHER_MENU_CONTAINER_ID = Pattern.compile(
            ".*ime_switcher_menu_delegate");
    private static final String LARGE_SCREEN_IME_SWITCHER_MENU_CONTAINER_ID =
            "large_screen_ime_switcher_menu_delegate";
    private static final long TIMEOUT_MS = 5000L * Build.HW_TIMEOUT_MULTIPLIER;

    private Instrumentation mInstrumentation;
    private UiDevice mUiDevice;
    private InputMethodManager mImm;
    private WindowManagerStateHelper mWmState;
    private static Boolean sIsLargeScreenDelegateActive = null;

    @Before
    public void setUp() throws Exception {
        mInstrumentation = InstrumentationRegistry.getInstrumentation();
        mUiDevice = UiDevice.getInstance(mInstrumentation);
        mImm = mInstrumentation.getContext().getSystemService(InputMethodManager.class);
        mWmState = new WindowManagerStateHelper();
        mUiDevice.setOrientationNatural();
        closeSystemDialogsIfShown();
    }

    @After
    public void tearDown() throws Exception {
        if (mInstrumentation == null || mUiDevice == null) {
            return;
        }
        closeSystemDialogsIfShown();
        if (!mUiDevice.isNaturalOrientation()) {
            mUiDevice.setOrientationNatural();
            mUiDevice.waitForIdle();
        }
        mUiDevice.unfreezeRotation();
    }

    private void closeSystemDialogsIfShown() {
        if (mInstrumentation == null || mUiDevice == null) {
            return;
        }
        runWithShellPermissionIdentity(() -> {
            mInstrumentation.getTargetContext().sendBroadcast(
                    new Intent(ACTION_CLOSE_SYSTEM_DIALOGS).setFlags(FLAG_RECEIVER_FOREGROUND));
        });
        assertThat(mUiDevice.wait(Until.gone(By.res(IME_SWITCHER_MENU_CONTAINER_ID)),
                TIMEOUT_MS)).isTrue();
        mWmState.waitAndAssert(state -> state.getMatchingWindows(ws -> ws.isSurfaceShown()
                        && ws.getType() == TYPE_INPUT_METHOD_DIALOG).findAny().isEmpty(),
                "Input Method Dialog window should be closed");
    }

    private int showImeSwitcherMenuAndGetGravity(int entryPoint) {
        runWithShellPermissionIdentity(() -> {
            mImm.showInputMethodPickerFromSystem(false /* showAuxiliarySubtypes */, entryPoint,
                    getDisplayId());

            mWmState.waitAndAssert(state -> state.getMatchingWindows(ws -> ws.isSurfaceShown()
                            && ws.getType() == TYPE_INPUT_METHOD_DIALOG).findAny().isPresent(),
                    "Input Method Dialog window should be shown");
        });

        assertThat(mUiDevice.wait(Until.hasObject(By.res(IME_SWITCHER_MENU_CONTAINER_ID)),
                TIMEOUT_MS)).isTrue();

        mWmState.computeState();
        var window = mWmState.getMatchingWindows(ws -> ws.isSurfaceShown()
                && ws.getType() == TYPE_INPUT_METHOD_DIALOG).findFirst().orElse(null);
        assertThat(window).isNotNull();
        return window.getGravity();
    }

    @Test
    public void testImeSwitcherMenuPosition_default() throws Exception {
        int gravity = showImeSwitcherMenuAndGetGravity(
                InputMethodManager.IM_PICKER_ENTRY_POINT_DEFAULT);

        assertThat(gravity).isEqualTo(Gravity.CENTER);
    }

    @Test
    public void testImeSwitcherMenuPosition_fromQuickSettings_handheld() throws Exception {
        Assume.assumeFalse(isLargeScreenDelegateActive());
        int gravity = showImeSwitcherMenuAndGetGravity(
                InputMethodManager.IM_PICKER_ENTRY_POINT_QUICK_SETTINGS);

        assertThat(gravity).isEqualTo(Gravity.CENTER);
    }

    @Test
    public void testImeSwitcherMenuPosition_fromQuickSettings_desktop() throws Exception {
        Assume.assumeTrue(isLargeScreenDelegateActive());
        int gravity = showImeSwitcherMenuAndGetGravity(
                InputMethodManager.IM_PICKER_ENTRY_POINT_QUICK_SETTINGS);

        assertGravityIsTopEnd(gravity);
    }

    @Test
    public void testImeSwitcherMenuPosition_fromStatusBarChip_desktop() throws Exception {
        Assume.assumeTrue(isLargeScreenDelegateActive());
        int gravity = showImeSwitcherMenuAndGetGravity(
                InputMethodManager.IM_PICKER_ENTRY_POINT_STATUS_BAR_CHIP);

        assertGravityIsTopEnd(gravity);
    }

    @Test
    public void testImeSwitcherMenuPosition_fromSysuiNavigationBar_handheld() throws Exception {
        Assume.assumeFalse(isLargeScreenDelegateActive());
        int gravity = showImeSwitcherMenuAndGetGravity(
                InputMethodManager.IM_PICKER_ENTRY_POINT_SYSUI_NAVIGATION_BAR);

        // The dialog position may vary a lot based on the position of the IME Switcher button
        // in the SystemUI owned task/navigation bar. We can safely assume it should never appear
        // at the center of the display.
        assertThat(gravity).isNotEqualTo(Gravity.CENTER);
    }

    @Test
    public void testImeSwitcherMenuPosition_fromSysuiNavigationBar_desktop() throws Exception {
        Assume.assumeTrue(isLargeScreenDelegateActive());
        int gravity = showImeSwitcherMenuAndGetGravity(
                InputMethodManager.IM_PICKER_ENTRY_POINT_SYSUI_NAVIGATION_BAR);

        assertGravityIsBottomStart(gravity);
    }

    @Test
    public void testImeSwitcherMenuPosition_fromImsNavigationBar() throws Exception {
        int gravity = showImeSwitcherMenuAndGetGravity(
                InputMethodManager.IM_PICKER_ENTRY_POINT_IMS_NAVIGATION_BAR);

        assertGravityIsBottomEnd(gravity);
    }

    private boolean isLargeScreenDelegateActive() throws Exception {
        if (sIsLargeScreenDelegateActive == null) {
            runWithShellPermissionIdentity(() -> {
                mImm.showInputMethodPickerFromSystem(false /* showAuxiliarySubtypes */,
                        InputMethodManager.IM_PICKER_ENTRY_POINT_QUICK_SETTINGS,
                        getDisplayId());

                mWmState.waitAndAssert(state -> state.getMatchingWindows(ws -> ws.isSurfaceShown()
                                && ws.getType() == TYPE_INPUT_METHOD_DIALOG).findAny().isPresent(),
                        "Input Method Dialog window should be shown");
            });

            assertThat(mUiDevice.wait(Until.hasObject(By.res(IME_SWITCHER_MENU_CONTAINER_ID)),
                    TIMEOUT_MS)).isTrue();

            boolean isLargeScreen = mUiDevice.hasObject(
                    By.res(LARGE_SCREEN_IME_SWITCHER_MENU_CONTAINER_ID));

            closeSystemDialogsIfShown();

            sIsLargeScreenDelegateActive = isLargeScreen;
        }

        return sIsLargeScreenDelegateActive;
    }

    private int getDisplayId() {
        return mInstrumentation.getTargetContext().getDisplayId();
    }

    private int getLayoutDirection() {
        return mInstrumentation.getTargetContext().getResources().getConfiguration()
                .getLayoutDirection();
    }

    private void assertGravityIsTopEnd(int gravity) {
        int expectedAbsoluteGravity = Gravity.getAbsoluteGravity(Gravity.TOP | Gravity.END,
                getLayoutDirection());
        assertThat(gravity).isEqualTo(expectedAbsoluteGravity);
    }

    private void assertGravityIsBottomEnd(int gravity) {
        int expectedAbsoluteGravity = Gravity.getAbsoluteGravity(Gravity.BOTTOM | Gravity.END,
                getLayoutDirection());
        assertThat(gravity).isEqualTo(expectedAbsoluteGravity);
    }

    private void assertGravityIsBottomStart(int gravity) {
        int expectedAbsoluteGravity = Gravity.getAbsoluteGravity(Gravity.BOTTOM | Gravity.START,
                getLayoutDirection());
        assertThat(gravity).isEqualTo(expectedAbsoluteGravity);
    }
}
