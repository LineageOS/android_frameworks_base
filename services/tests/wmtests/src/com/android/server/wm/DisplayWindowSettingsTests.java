/*
 * Copyright (C) 2018 The Android Open Source Project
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

import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING;
import static android.view.IWindowManager.FIXED_TO_USER_ROTATION_DEFAULT;
import static android.view.IWindowManager.FIXED_TO_USER_ROTATION_DISABLED;
import static android.view.IWindowManager.FIXED_TO_USER_ROTATION_ENABLED;
import static android.view.WindowManager.DISPLAY_IME_POLICY_FALLBACK_DISPLAY;
import static android.view.WindowManager.DISPLAY_IME_POLICY_HIDE;
import static android.view.WindowManager.DISPLAY_IME_POLICY_LOCAL;
import static android.view.WindowManager.REMOVE_CONTENT_MODE_DESTROY;
import static android.view.WindowManager.REMOVE_CONTENT_MODE_MOVE_TO_PRIMARY;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.server.display.feature.flags.Flags.FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;

import android.annotation.NonNull;
import android.app.WindowConfiguration;
import android.content.ContentResolver;
import android.os.IBinder;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.provider.Settings;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.IWindowId;
import android.view.Surface;

import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.UiThread;
import com.android.server.notification.NotificationManagerInternal;
import com.android.server.policy.WindowManagerPolicy;
import com.android.server.wm.DisplayWindowSettings.SettingsProvider.SettingsEntry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;

import java.util.HashMap;
import java.util.Map;

/**
 * Tests for the {@link DisplayWindowSettings} class.
 *
 * Build/Install/Run:
 *  atest WmTests:DisplayWindowSettingsTests
 */
@SmallTest
@Presubmit
@WindowTestsBase.UseTestDisplay
@RunWith(WindowTestRunner.class)
public class DisplayWindowSettingsTests extends WindowTestsBase {
    private TestSettingsProvider mSettingsProvider;
    private DisplayWindowSettings mDisplayWindowSettings;

    private DisplayInfo mPrivateDisplayInfo;

    private DisplayContent mPrimaryDisplay;
    private DisplayContent mSecondaryDisplay;
    private DisplayContent mPrivateDisplay;

    @Before
    public void setUp() throws Exception {
        // TODO(b/121296525): We may want to restore other display settings (not only overscans in
        // testPersistOverscan*test) on mPrimaryDisplay and mSecondaryDisplay back to default
        // values after each test finishes, since we are going to reuse a singleton
        // WindowManagerService instance among all tests that extend {@link WindowTestsBase} class
        // (b/113239988).
        mWm.mAtmService.mSupportsFreeformWindowManagement = false;
        mWm.setIsPc(false);
        mWm.setForceDesktopModeOnExternalDisplays(false);

        mSettingsProvider = new TestSettingsProvider();
        mDisplayWindowSettings = new DisplayWindowSettings(mWm, mSettingsProvider);

        mPrimaryDisplay = mWm.getDefaultDisplayContentLocked();
        mSecondaryDisplay = mDisplayContent;
        assertNotEquals(Display.DEFAULT_DISPLAY, mSecondaryDisplay.getDisplayId());

        mPrivateDisplayInfo = new DisplayInfo(mDisplayInfo);
        mPrivateDisplayInfo.flags |= Display.FLAG_PRIVATE;
        mPrivateDisplay = createNewDisplay(mPrivateDisplayInfo);
        assertNotEquals(Display.DEFAULT_DISPLAY, mPrivateDisplay.getDisplayId());
        assertNotEquals(mSecondaryDisplay.getDisplayId(), mPrivateDisplay.getDisplayId());
    }

    @Test
    public void testPrimaryDisplayDefaultToFullscreen_NoFreeformSupport() {
        mDisplayWindowSettings.applySettingsToDisplayLocked(mPrimaryDisplay);

        assertEquals(WindowConfiguration.WINDOWING_MODE_FULLSCREEN,
                mPrimaryDisplay.getDefaultTaskDisplayArea().getWindowingMode());
    }

    @Test
    public void testPrimaryDisplayUnchanged_whenWindowingModeAlreadySet_NoFreeformSupport() {
        mPrimaryDisplay.getDefaultTaskDisplayArea().setWindowingMode(
                WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW);

        mDisplayWindowSettings.applySettingsToDisplayLocked(mPrimaryDisplay);

        assertEquals(WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW,
                mPrimaryDisplay.getDefaultTaskDisplayArea().getWindowingMode());
    }

    @Test
    public void testSecondaryDisplayDefaultToFullscreen_NoFreeformSupport() {
        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        assertEquals(WindowConfiguration.WINDOWING_MODE_FULLSCREEN,
                mSecondaryDisplay.getDefaultTaskDisplayArea().getWindowingMode());
    }

    @Test
    public void testPrimaryDisplayDefaultToFullscreen_HasFreeformSupport_IsPc() {
        mWm.mAtmService.mSupportsFreeformWindowManagement = true;
        mWm.setIsPc(true);

        mDisplayWindowSettings.applySettingsToDisplayLocked(mPrimaryDisplay);

        assertEquals(WINDOWING_MODE_FULLSCREEN,
                mPrimaryDisplay.getDefaultTaskDisplayArea().getWindowingMode());
    }

    @Test
    public void testPrimaryDisplayUpdateToFullscreen_HasFreeformSupport_IsPc() {
        mDisplayWindowSettings.applySettingsToDisplayLocked(mPrimaryDisplay);

        mWm.mAtmService.mSupportsFreeformWindowManagement = true;
        mWm.setIsPc(true);

        mDisplayWindowSettings.updateSettingsForDisplay(mPrimaryDisplay);

        assertEquals(WindowConfiguration.WINDOWING_MODE_FULLSCREEN,
                mPrimaryDisplay.getDefaultTaskDisplayArea().getWindowingMode());
    }

    @Test
    public void testPrimaryDisplayStickyFreeform_HasFreeformSupport_NonPc() {
        mWm.mAtmService.mSupportsFreeformWindowManagement = true;
        mWm.setIsPc(false);
        mPrimaryDisplay.getDefaultTaskDisplayArea().setWindowingMode(WINDOWING_MODE_FREEFORM);

        mDisplayWindowSettings.updateSettingsForDisplay(mPrimaryDisplay);

        assertEquals(WINDOWING_MODE_FREEFORM,
                mPrimaryDisplay.getDefaultTaskDisplayArea().getWindowingMode());
    }

    @Test
    public void testPrimaryDisplayRevertToFullscreen_NoFreeformSupport_NonPc() {
        mWm.mAtmService.mSupportsFreeformWindowManagement = false;
        mWm.setIsPc(false);
        mPrimaryDisplay.getDefaultTaskDisplayArea().setWindowingMode(WINDOWING_MODE_FREEFORM);

        mDisplayWindowSettings.updateSettingsForDisplay(mPrimaryDisplay);

        assertEquals(WINDOWING_MODE_FULLSCREEN,
                mPrimaryDisplay.getDefaultTaskDisplayArea().getWindowingMode());
    }

    @Test
    public void testSecondaryDisplayDefaultToFullscreen_HasFreeformSupport_IsPc() {
        mWm.mAtmService.mSupportsFreeformWindowManagement = true;
        mWm.setIsPc(true);

        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        assertEquals(WINDOWING_MODE_FULLSCREEN,
                mSecondaryDisplay.getDefaultTaskDisplayArea().getWindowingMode());
    }

    @Test
    public void testDefaultToOriginalMetrics() {
        final int originalWidth = mSecondaryDisplay.mBaseDisplayWidth;
        final int originalHeight = mSecondaryDisplay.mBaseDisplayHeight;
        final int originalDensity = mSecondaryDisplay.mBaseDisplayDensity;
        final boolean originalScalingDisabled = mSecondaryDisplay.mDisplayScalingDisabled;

        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        assertEquals(originalWidth, mSecondaryDisplay.mBaseDisplayWidth);
        assertEquals(originalHeight, mSecondaryDisplay.mBaseDisplayHeight);
        assertEquals(originalDensity, mSecondaryDisplay.mBaseDisplayDensity);
        assertEquals(originalScalingDisabled, mSecondaryDisplay.mDisplayScalingDisabled);
    }

    @Test
    public void testSetForcedSize() {
        final DisplayInfo originalInfo = new DisplayInfo(mSecondaryDisplay.getDisplayInfo());
        // Provides the orginal display info to avoid changing initial display size.
        doAnswer(invocation -> {
            ((DisplayInfo) invocation.getArguments()[1]).copyFrom(originalInfo);
            return null;
        }).when(mWm.mDisplayManagerInternal).getNonOverrideDisplayInfo(anyInt(), any());

        mDisplayWindowSettings.setForcedSize(mSecondaryDisplay, 1000 /* width */,
                2000 /* height */);
        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        assertEquals(1000 /* width */, mSecondaryDisplay.mBaseDisplayWidth);
        assertEquals(2000 /* height */, mSecondaryDisplay.mBaseDisplayHeight);

        mWm.clearForcedDisplaySize(mSecondaryDisplay.getDisplayId());
        assertEquals(mSecondaryDisplay.mInitialDisplayWidth, mSecondaryDisplay.mBaseDisplayWidth);
        assertEquals(mSecondaryDisplay.mInitialDisplayHeight, mSecondaryDisplay.mBaseDisplayHeight);

        // Forced size can be cleared even if the initial display size is smaller than max width.
        final int maxWidth = mSecondaryDisplay.mInitialDisplayWidth - 20;
        mSecondaryDisplay.setMaxUiWidth(maxWidth);
        assertEquals(maxWidth, mSecondaryDisplay.mBaseDisplayWidth);
        mSecondaryDisplay.setForcedSize(maxWidth - 10, maxWidth + 10);
        assertNotEquals(maxWidth, mSecondaryDisplay.mBaseDisplayHeight);
        assertTrue(mSecondaryDisplay.mIsSizeForced);

        mWm.clearForcedDisplaySize(mSecondaryDisplay.mDisplayId);
        assertFalse(mSecondaryDisplay.mIsSizeForced);
        assertEquals(maxWidth, mSecondaryDisplay.mBaseDisplayWidth);
        assertEquals(0, mSettingsProvider.getSettings(originalInfo).mForcedWidth);
    }

    @Test
    public void testSetForcedDensity() {
        mDisplayWindowSettings.setForcedDensity(mSecondaryDisplay.getDisplayInfo(),
                600 /* density */, 0 /* userId */);
        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        assertEquals(600 /* density */, mSecondaryDisplay.mBaseDisplayDensity);

        mWm.clearForcedDisplayDensityForUser(mSecondaryDisplay.getDisplayId(), 0 /* userId */);
        assertEquals(mSecondaryDisplay.mInitialDisplayDensity,
                mSecondaryDisplay.mBaseDisplayDensity);
    }

    @Test
    public void testSetForcedDensityRatio() {
        DisplayInfo info = new DisplayInfo(mDisplayInfo);
        info.logicalDensityDpi = 300;
        info.type = Display.TYPE_EXTERNAL;
        mSecondaryDisplay = createNewDisplay(info);
        mDisplayWindowSettings.setForcedDensityRatio(mSecondaryDisplay.getDisplayInfo(),
                2.0f /* ratio */);
        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        assertEquals((int) (mSecondaryDisplay.mInitialDisplayDensity * 2.0f),
                mSecondaryDisplay.mBaseDisplayDensity);

        mWm.clearForcedDisplayDensityForUser(mSecondaryDisplay.getDisplayId(),
                0 /* userId */);

        assertEquals(mSecondaryDisplay.mInitialDisplayDensity,
                mSecondaryDisplay.mBaseDisplayDensity);
        assertEquals(mSecondaryDisplay.mForcedDisplayDensityRatio,
                0.0f, 0.001);
    }

    @Test
    public void testSetForcedScalingMode() {
        mDisplayWindowSettings.setForcedScalingMode(mSecondaryDisplay,
                DisplayContent.FORCE_SCALING_MODE_DISABLED);
        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        assertTrue(mSecondaryDisplay.mDisplayScalingDisabled);

        mWm.setForcedDisplayScalingMode(mSecondaryDisplay.getDisplayId(),
                DisplayContent.FORCE_SCALING_MODE_AUTO);
        assertFalse(mSecondaryDisplay.mDisplayScalingDisabled);
    }

    @Test
    public void testResetAllowAllRotations() {
        final DisplayRotation displayRotation = mock(DisplayRotation.class);
        spyOn(mPrimaryDisplay);
        doReturn(displayRotation).when(mPrimaryDisplay).getDisplayRotation();

        mDisplayWindowSettings.applyRotationSettingsToDisplayLocked(mPrimaryDisplay);

        verify(displayRotation).resetAllowAllRotations();
    }

    @Test
    public void testDefaultToFreeUserRotation() {
        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        final DisplayRotation rotation = mSecondaryDisplay.getDisplayRotation();
        assertEquals(WindowManagerPolicy.USER_ROTATION_FREE, rotation.getUserRotationMode());
        assertFalse(rotation.isRotationFrozen());
    }

    @Test
    public void testDefaultTo0DegRotation() {
        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        assertEquals(Surface.ROTATION_0, mSecondaryDisplay.getDisplayRotation().getUserRotation());
    }

    @Test
    public void testPrivateDisplayDefaultToDestroyContent() {
        assertEquals(REMOVE_CONTENT_MODE_DESTROY,
                mDisplayWindowSettings.getRemoveContentModeLocked(mPrivateDisplay));
    }

    @Test
    public void testPublicDisplayDefaultToMoveToPrimary() {
        assertEquals(REMOVE_CONTENT_MODE_MOVE_TO_PRIMARY,
                mDisplayWindowSettings.getRemoveContentModeLocked(mSecondaryDisplay));

        // Sets the remove-content-mode and make sure the mode is updated.
        mDisplayWindowSettings.setRemoveContentModeLocked(mSecondaryDisplay,
                REMOVE_CONTENT_MODE_DESTROY);
        final int removeContentMode = mDisplayWindowSettings.getRemoveContentModeLocked(
                mSecondaryDisplay);
        assertEquals(REMOVE_CONTENT_MODE_DESTROY, removeContentMode);

        doReturn(removeContentMode).when(mSecondaryDisplay).getRemoveContentMode();
        assertTrue(mSecondaryDisplay.shouldDestroyContentOnRemove());
    }

    @Test
    public void testDefaultToNotShowWithInsecureKeyguard() {
        assertFalse(mDisplayWindowSettings.shouldShowWithInsecureKeyguardLocked(mPrivateDisplay));
        assertFalse(mDisplayWindowSettings.shouldShowWithInsecureKeyguardLocked(mSecondaryDisplay));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testPublicDisplayNotAllowSetShouldShowWithInsecureKeyguard() {
        mDisplayWindowSettings.setShouldShowWithInsecureKeyguardLocked(mSecondaryDisplay, true);
    }

    @Test
    public void testPrivateDisplayAllowSetShouldShowWithInsecureKeyguard() {
        mDisplayWindowSettings.setShouldShowWithInsecureKeyguardLocked(mPrivateDisplay, true);

        assertTrue(mDisplayWindowSettings.shouldShowWithInsecureKeyguardLocked(mPrivateDisplay));
    }

    @Test
    public void testPrimaryDisplayShouldShowSystemDecors() {
        assertTrue(mDisplayWindowSettings.shouldShowSystemDecorsLocked(mPrimaryDisplay));

        mDisplayWindowSettings.setShouldShowSystemDecorsLocked(mPrimaryDisplay, false);

        // Default display should show system decors
        assertTrue(mDisplayWindowSettings.shouldShowSystemDecorsLocked(mPrimaryDisplay));
    }

    @Test
    public void testSecondaryDisplayDefaultToNotShowSystemDecors() {
        assertFalse(mDisplayWindowSettings.shouldShowSystemDecorsLocked(mSecondaryDisplay));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testSetShouldShowSystemDecorsNotifyNotificationManager() {
        final NotificationManagerInternal notificationManager = Mockito.mock(
                NotificationManagerInternal.class);
        LocalServices.addService(NotificationManagerInternal.class, notificationManager);
        try {
            // First show the decoration because setting false is noop if the decoration has already
            // been hidden.
            mDisplayWindowSettings.setShouldShowSystemDecorsLocked(
                    mSecondaryDisplay, /* shouldShow= */ true);

            mDisplayWindowSettings.setShouldShowSystemDecorsLocked(
                    mSecondaryDisplay, /* shouldShow= */ false);

            waitHandlerIdle(UiThread.getHandler());
            Mockito.verify(notificationManager).onDisplayRemoveSystemDecorations(
                    mSecondaryDisplay.mDisplayId);
        } finally {
            LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        }
    }

    @Test
    public void testPrimaryDisplayImePolicy() {
        assertEquals(DISPLAY_IME_POLICY_LOCAL,
                mDisplayWindowSettings.getImePolicyLocked(mPrimaryDisplay));

        mDisplayWindowSettings.setDisplayImePolicy(mPrimaryDisplay,
                DISPLAY_IME_POLICY_FALLBACK_DISPLAY);

        assertEquals(DISPLAY_IME_POLICY_LOCAL,
                mDisplayWindowSettings.getImePolicyLocked(mPrimaryDisplay));
    }

    @Test
    public void testSecondaryDisplayDefaultToShowImeOnFallbackDisplay() {
        assertEquals(DISPLAY_IME_POLICY_FALLBACK_DISPLAY,
                mDisplayWindowSettings.getImePolicyLocked(mSecondaryDisplay));
    }

    @Test
    public void testSetUserRotationMode() {
        mDisplayWindowSettings.setUserRotation(mSecondaryDisplay,
                WindowManagerPolicy.USER_ROTATION_LOCKED, Surface.ROTATION_90);

        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        final DisplayRotation rotation = mSecondaryDisplay.getDisplayRotation();
        assertEquals(WindowManagerPolicy.USER_ROTATION_LOCKED, rotation.getUserRotationMode());
        assertTrue(rotation.isRotationFrozen());
    }

    @Test
    public void testSetUserRotation() {
        mDisplayWindowSettings.setUserRotation(mSecondaryDisplay,
                WindowManagerPolicy.USER_ROTATION_LOCKED, Surface.ROTATION_90);

        mDisplayWindowSettings.applySettingsToDisplayLocked(mSecondaryDisplay);

        assertEquals(Surface.ROTATION_90, mSecondaryDisplay.getDisplayRotation().getUserRotation());
    }

    @Test
    public void testFixedToUserRotationDefault() {
        mDisplayWindowSettings.setUserRotation(mPrimaryDisplay,
                WindowManagerPolicy.USER_ROTATION_LOCKED, Surface.ROTATION_0);

        final DisplayRotation displayRotation = mock(DisplayRotation.class);
        spyOn(mPrimaryDisplay);
        doReturn(displayRotation).when(mPrimaryDisplay).getDisplayRotation();

        mDisplayWindowSettings.applySettingsToDisplayLocked(mPrimaryDisplay);

        verify(displayRotation).restoreSettings(anyInt(), anyInt(),
                eq(FIXED_TO_USER_ROTATION_DEFAULT));
    }

    @Test
    public void testSetFixedToUserRotationDisabled() {
        mDisplayWindowSettings.setFixedToUserRotation(mPrimaryDisplay,
                FIXED_TO_USER_ROTATION_DISABLED);

        final DisplayRotation displayRotation = mock(DisplayRotation.class);
        spyOn(mPrimaryDisplay);
        doReturn(displayRotation).when(mPrimaryDisplay).getDisplayRotation();

        mDisplayWindowSettings.applySettingsToDisplayLocked(mPrimaryDisplay);

        verify(displayRotation).restoreSettings(anyInt(), anyInt(),
                eq(FIXED_TO_USER_ROTATION_DISABLED));
    }

    @Test
    public void testSetFixedToUserRotationEnabled() {
        mDisplayWindowSettings.setFixedToUserRotation(mPrimaryDisplay,
                FIXED_TO_USER_ROTATION_ENABLED);

        final DisplayRotation displayRotation = mock(DisplayRotation.class);
        spyOn(mPrimaryDisplay);
        doReturn(displayRotation).when(mPrimaryDisplay).getDisplayRotation();

        mDisplayWindowSettings.applySettingsToDisplayLocked(mPrimaryDisplay);

        verify(displayRotation).restoreSettings(anyInt(), anyInt(),
                eq(FIXED_TO_USER_ROTATION_ENABLED));
    }

    @Test
    @DisableFlags(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testImePolicy_explicitFallbackOverridesLegacyDesktopMode() {
        mWm.mAtmService.mSupportsFreeformWindowManagement = true;
        mWm.setForceDesktopModeOnExternalDisplays(true);

        // Presume display enabled force desktop mode from developer options.
        final SettingsEntry settingsEntry = new SettingsEntry();
        settingsEntry.mShouldShowSystemDecors = true;
        final DisplayContent dc = createMockSimulatedDisplay(settingsEntry);
        final WindowManagerInternal wmInternal = LocalServices.getService(
                WindowManagerInternal.class);

        // Both DisplayWindowSettings and WindowManagerInternal#getDisplayImePolicy return
        // DISPLAY_IME_POLICY_FALLBACK_DISPLAY because createMockSimulatedDisplay sets an explicit
        // fallback override, which takes precedence over force desktop mode.
        assertEquals(DISPLAY_IME_POLICY_FALLBACK_DISPLAY,
                mWm.mDisplayWindowSettings.getImePolicyLocked(dc));
        assertEquals(DISPLAY_IME_POLICY_FALLBACK_DISPLAY,
                wmInternal.getDisplayImePolicy(dc.getDisplayId()));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testImePolicy_explicitFallbackOverridesDesktopMode() {
        mWm.mAtmService.mSupportsFreeformWindowManagement = true;

        final DisplayInfo displayInfo = new DisplayInfo(mDisplayInfo);
        displayInfo.displayId = Display.DEFAULT_DISPLAY + 11;
        displayInfo.flags = (Display.FLAG_ALLOWS_CONTENT_MODE_SWITCH | Display.FLAG_TRUSTED);
        final DisplayContent dc = new TestDisplayContent.Builder(mAtm, displayInfo)
                .setSystemDecorations(true)
                .build();
        mWm.mDisplayWindowSettings.setDisplayImePolicy(dc, DISPLAY_IME_POLICY_FALLBACK_DISPLAY);

        // Both DisplayWindowSettings and WindowManagerInternal#getDisplayImePolicy return
        // DISPLAY_IME_POLICY_FALLBACK_DISPLAY because an explicit fallback override takes
        // precedence over desktop-mode eligibility.
        assertEquals(DISPLAY_IME_POLICY_FALLBACK_DISPLAY,
                mWm.mDisplayWindowSettings.getImePolicyLocked(dc));

        final WindowManagerInternal wmInternal = LocalServices.getService(
                WindowManagerInternal.class);
        assertEquals(DISPLAY_IME_POLICY_FALLBACK_DISPLAY,
                wmInternal.getDisplayImePolicy(dc.getDisplayId()));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testImePolicy_desktopModeEligibleDefaultLocal() {
        mWm.mAtmService.mSupportsFreeformWindowManagement = true;

        final DisplayInfo displayInfo = new DisplayInfo(mDisplayInfo);
        displayInfo.displayId = Display.DEFAULT_DISPLAY + 12;
        displayInfo.flags = (Display.FLAG_ALLOWS_CONTENT_MODE_SWITCH | Display.FLAG_TRUSTED);
        final DisplayContent dc = new TestDisplayContent.Builder(mAtm, displayInfo)
                .setSystemDecorations(true)
                .build();

        // A desktop-mode eligible display defaults to local IME policy when no explicit
        // policy override is set.
        assertEquals(DISPLAY_IME_POLICY_LOCAL,
                mWm.mDisplayWindowSettings.getImePolicyLocked(dc));

        final WindowManagerInternal wmInternal = LocalServices.getService(
                WindowManagerInternal.class);
        assertEquals(DISPLAY_IME_POLICY_LOCAL,
                wmInternal.getDisplayImePolicy(dc.getDisplayId()));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testImePolicy_desktopModeIneligibleDefaultFallback() {
        mWm.mAtmService.mSupportsFreeformWindowManagement = true;

        final DisplayInfo displayInfo = new DisplayInfo(mDisplayInfo);
        displayInfo.displayId = Display.DEFAULT_DISPLAY + 13;
        displayInfo.flags = (Display.FLAG_ALLOWS_CONTENT_MODE_SWITCH | Display.FLAG_TRUSTED);
        // A display ineligible for desktop mode (no system decorations) defaults to fallback IME.
        final DisplayContent dc = new TestDisplayContent.Builder(mAtm, displayInfo)
                .setSystemDecorations(false)
                .build();

        assertEquals(DISPLAY_IME_POLICY_FALLBACK_DISPLAY,
                mWm.mDisplayWindowSettings.getImePolicyLocked(dc));

        final WindowManagerInternal wmInternal = LocalServices.getService(
                WindowManagerInternal.class);
        assertEquals(DISPLAY_IME_POLICY_FALLBACK_DISPLAY,
                wmInternal.getDisplayImePolicy(dc.getDisplayId()));
    }

    @Test
    @EnableFlags(FLAG_ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT)
    public void testImePolicy_toggleSystemDecorationsSupport_updatesCachedPolicy() {
        mWm.mAtmService.mSupportsFreeformWindowManagement = true;

        final DisplayInfo displayInfo = new DisplayInfo(mDisplayInfo);
        displayInfo.displayId = Display.DEFAULT_DISPLAY + 14;
        displayInfo.flags = (Display.FLAG_ALLOWS_CONTENT_MODE_SWITCH | Display.FLAG_TRUSTED);
        final DisplayContent dc = new TestDisplayContent.Builder(mAtm, displayInfo)
                .setSystemDecorations(false)
                .build();
        final WindowManagerInternal wmInternal = LocalServices.getService(
                WindowManagerInternal.class);

        assertEquals(DISPLAY_IME_POLICY_FALLBACK_DISPLAY,
                wmInternal.getDisplayImePolicy(dc.getDisplayId()));

        // DisplayContent#isSystemDecorationsSupported is mocked in TestDisplayContent, so
        // we need to mock it here.
        doReturn(true).when(dc).isSystemDecorationsSupported();
        mWm.mDisplayWindowSettings.setShouldShowSystemDecorsLocked(dc, /* shouldShow= */ true);
        assertEquals(DISPLAY_IME_POLICY_LOCAL,
                wmInternal.getDisplayImePolicy(dc.getDisplayId()));

        doReturn(false).when(dc).isSystemDecorationsSupported();
        mWm.mDisplayWindowSettings.setShouldShowSystemDecorsLocked(dc, /* shouldShow= */ false);
        assertEquals(DISPLAY_IME_POLICY_FALLBACK_DISPLAY,
                wmInternal.getDisplayImePolicy(dc.getDisplayId()));
    }

    @Test
    public void testDisplayRemoval_clearsImePolicyCache() {
        final DisplayInfo displayInfo = new DisplayInfo(mDisplayInfo);
        displayInfo.displayId = Display.DEFAULT_DISPLAY + 15;
        final DisplayContent dc = new TestDisplayContent.Builder(mAtm, displayInfo).build();

        assertTrue(mWm.mDisplayImePolicyCache.containsKey(dc.getDisplayId()));

        mRootWindowContainer.removeDisplayContent(dc);

        assertFalse(mWm.mDisplayImePolicyCache.containsKey(dc.getDisplayId()));
    }

    @Test
    public void testClearDisplaySettings_revertsImePolicyToDefault() {
        mDisplayWindowSettings.setDisplayImePolicy(mSecondaryDisplay, DISPLAY_IME_POLICY_HIDE);
        assertEquals(DISPLAY_IME_POLICY_HIDE,
                mDisplayWindowSettings.getImePolicyLocked(mSecondaryDisplay));

        // Clear settings should revert back to fallback (default).
        mDisplayWindowSettings.clearDisplaySettings(
                mSecondaryDisplay.getDisplayInfo().uniqueId,
                mSecondaryDisplay.getDisplayInfo().type);
        assertEquals(DISPLAY_IME_POLICY_FALLBACK_DISPLAY,
                mDisplayWindowSettings.getImePolicyLocked(mSecondaryDisplay));
    }

    @Test
    public void testDisplayWindowSettingsAppliedOnDisplayReady() {
        // Set forced densities for two displays in DisplayWindowSettings
        final DisplayContent dc = createMockSimulatedDisplay();
        final ContentResolver contentResolver = useFakeSettingsProvider();
        mDisplayWindowSettings.setForcedDensity(mPrimaryDisplay.getDisplayInfo(), 123,
                0 /* userId */);
        mDisplayWindowSettings.setForcedDensity(dc.getDisplayInfo(), 456, 0 /* userId */);

        // Apply settings to displays - the settings will be stored, but config will not be
        // recalculated immediately.
        mDisplayWindowSettings.applySettingsToDisplayLocked(mPrimaryDisplay);
        mDisplayWindowSettings.applySettingsToDisplayLocked(dc);
        assertFalse(mPrimaryDisplay.mWaitingForConfig);
        assertFalse(dc.mWaitingForConfig);

        final int invalidW = Integer.MAX_VALUE;
        final int invalidH = Integer.MAX_VALUE;
        // Verify that applyForcedPropertiesForDefaultDisplay() handles invalid size request.
        Settings.Global.putString(contentResolver, Settings.Global.DISPLAY_SIZE_FORCED,
                invalidW + "," + invalidH);
        // Notify WM that the displays are ready and check that they are reconfigured.
        mWm.displayReady();
        waitUntilHandlersIdle();

        // Density is set successfully.
        assertEquals(123, mPrimaryDisplay.getConfiguration().densityDpi);
        assertEquals(456, dc.getConfiguration().densityDpi);
        // Invalid size won't be applied.
        assertNotEquals(invalidW, mPrimaryDisplay.mBaseDisplayWidth);
        assertNotEquals(invalidH, mPrimaryDisplay.mBaseDisplayHeight);
    }

    @Test
    public void testDisplayRotationSettingsAppliedOnCreation() {
        // Create new displays with different rotation settings
        final SettingsEntry settingsEntry1 = new SettingsEntry();
        settingsEntry1.mIgnoreOrientationRequest = false;
        final DisplayContent dcDontIgnoreOrientation = createMockSimulatedDisplay(settingsEntry1);
        final SettingsEntry settingsEntry2 = new SettingsEntry();
        settingsEntry2.mIgnoreOrientationRequest = true;
        final DisplayContent dcIgnoreOrientation = createMockSimulatedDisplay(settingsEntry2);

        // Verify that newly created displays are created with correct rotation settings
        assertFalse(dcDontIgnoreOrientation.getIgnoreOrientationRequest());
        assertTrue(dcIgnoreOrientation.getIgnoreOrientationRequest());

        // Verify that once ignore-orientation-request has been set, it can be turned off by
        // applying default value, e.g. the same display switches from large size to small size.
        settingsEntry2.mIgnoreOrientationRequest = null;
        mDisplayWindowSettings.applyRotationSettingsToDisplayLocked(dcIgnoreOrientation);
        assertFalse(dcIgnoreOrientation.getIgnoreOrientationRequest());
    }

    @Test
    public void testDisplayRemoval() {
        spyOn(mWm.mDisplayWindowSettings);
        spyOn(mWm.mDisplayWindowSettingsProvider);

        mPrivateDisplay.removeImmediately();

        verify(mWm.mDisplayWindowSettings).onDisplayRemoved(mPrivateDisplay);
        verify(mWm.mDisplayWindowSettingsProvider).onDisplayRemoved(
                mPrivateDisplay.getDisplayInfo());
    }

    @Test
    public void testClearDisplaySettings() {
        spyOn(mWm.mDisplayWindowSettings);
        spyOn(mWm.mDisplayWindowSettingsProvider);

        WindowManagerInternal wmInternal = LocalServices.getService(WindowManagerInternal.class);
        DisplayInfo info = mPrivateDisplay.getDisplayInfo();
        wmInternal.clearDisplaySettings(info.uniqueId, info.type);

        verify(mWm.mDisplayWindowSettings).clearDisplaySettings(info.uniqueId, info.type);
        verify(mWm.mDisplayWindowSettingsProvider).clearDisplaySettings(info);
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testMirroredDisplaySensitiveContentProtectionTransient() {
        final DisplayInfo info = mSecondaryDisplay.getDisplayInfo();

        // Default is false
        assertFalse(mDisplayWindowSettings
                .isSensitiveContentProtectionEnabledLocked(mSecondaryDisplay));

        // Enable it
        mDisplayWindowSettings.setSensitiveContentProtectionEnabledLocked(info, true);
        assertTrue(mDisplayWindowSettings
                .isSensitiveContentProtectionEnabledLocked(mSecondaryDisplay));

        // Disable it
        mDisplayWindowSettings.setSensitiveContentProtectionEnabledLocked(info, false);
        assertFalse(mDisplayWindowSettings
                .isSensitiveContentProtectionEnabledLocked(mSecondaryDisplay));

        // Enable again to test clearing on remove
        mDisplayWindowSettings.setSensitiveContentProtectionEnabledLocked(info, true);
        assertTrue(mDisplayWindowSettings
                .isSensitiveContentProtectionEnabledLocked(mSecondaryDisplay));

        // Remove display should clear it
        mDisplayWindowSettings.onDisplayRemoved(mSecondaryDisplay);
        assertFalse(mDisplayWindowSettings
                .isSensitiveContentProtectionEnabledLocked(mSecondaryDisplay));
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testIsSensitiveContentProtectionEnabledLockedWithDisplayInfo() {
        final DisplayInfo info = mSecondaryDisplay.getDisplayInfo();

        // Default is false
        assertFalse(mDisplayWindowSettings
                .isSensitiveContentProtectionEnabledLocked(info));

        // Enable it
        mDisplayWindowSettings.setSensitiveContentProtectionEnabledLocked(info, true);
        assertTrue(mDisplayWindowSettings
                .isSensitiveContentProtectionEnabledLocked(info));

        // Disable it
        mDisplayWindowSettings.setSensitiveContentProtectionEnabledLocked(info, false);
        assertFalse(mDisplayWindowSettings
                .isSensitiveContentProtectionEnabledLocked(info));
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testLowestExcludedLayer() {
        final IWindowId windowId = mock(IWindowId.class);
        final IBinder binder = mock(IBinder.class);
        doReturn(binder).when(windowId).asBinder();

        final SettingsEntry settingsEntry = new SettingsEntry();
        final DisplayInfo fullInfo = mSecondaryDisplay.getDisplayInfo();
        mSettingsProvider.mOverrideSettingsCache.put(fullInfo, settingsEntry);

        final DisplayInfo partialInfo = new DisplayInfo();
        partialInfo.uniqueId = fullInfo.uniqueId;
        partialInfo.type = fullInfo.type;
        mSettingsProvider.mOverrideSettingsCache.put(partialInfo, settingsEntry);

        mDisplayWindowSettings.setLowestExcludedLayer(
                fullInfo.uniqueId,
                fullInfo.type,
                windowId);

        assertEquals(windowId, mDisplayWindowSettings.getLowestExcludedLayer(
                mSecondaryDisplay));
    }

    public final class TestSettingsProvider implements DisplayWindowSettings.SettingsProvider {
        Map<DisplayInfo, SettingsEntry> mOverrideSettingsCache = new HashMap<>();

        @Override
        public SettingsEntry getSettings(@NonNull DisplayInfo info) {
            return getOverrideSettings(info);
        }

        @Override
        public SettingsEntry getOverrideSettings(@NonNull DisplayInfo info) {
            SettingsEntry result = new SettingsEntry();
            SettingsEntry overrideSettings = mOverrideSettingsCache.get(info);
            if (overrideSettings != null) {
                result.setTo(overrideSettings);
            }
            return result;
        }

        @Override
        public void updateOverrideSettings(@NonNull DisplayInfo info,
                @NonNull SettingsEntry settings) {
            SettingsEntry overrideSettings = mOverrideSettingsCache.get(info);
            if (overrideSettings == null) {
                overrideSettings = new SettingsEntry();
                mOverrideSettingsCache.put(info, overrideSettings);
            }

            overrideSettings.setTo(settings);
        }

        @Override
        public void onDisplayRemoved(@NonNull DisplayInfo info) {
            mOverrideSettingsCache.remove(info);
        }

        @Override
        public void clearDisplaySettings(@NonNull DisplayInfo info) {
            mOverrideSettingsCache.remove(info);
            if (info.uniqueId != null) {
                mOverrideSettingsCache.entrySet().removeIf(
                        entry -> info.uniqueId.equals(entry.getKey().uniqueId));
            }
        }
    }
}
