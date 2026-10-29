/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.keyguard;

import static com.android.internal.widget.flags.Flags.FLAG_HIDE_LAST_CHAR_WITH_PHYSICAL_INPUT;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import android.hardware.input.InputManager;
import android.platform.test.annotations.EnableFlags;
import android.testing.TestableLooper.RunWithLooper;
import android.uilatencystats.UiLatencyStatsManager;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.util.LatencyTracker;
import com.android.internal.widget.LockPatternUtils;
import com.android.keyguard.KeyguardSecurityModel.SecurityMode;
import com.android.keyguard.domain.interactor.KeyguardKeyboardInteractor;
import com.android.systemui.SysuiTestCase;
import com.android.systemui.bouncer.ui.helper.BouncerHapticPlayer;
import com.android.systemui.classifier.FalsingCollector;
import com.android.systemui.classifier.FalsingCollectorFake;
import com.android.systemui.flags.FakeFeatureFlags;
import com.android.systemui.keyboard.data.repository.FakeKeyboardRepository;
import com.android.systemui.kosmos.KosmosJavaAdapter;
import com.android.systemui.res.R;
import com.android.systemui.user.domain.interactor.SelectedUserInteractor;
import com.android.systemui.util.wrapper.LockPatternCheckerWrapper;

import lineageos.providers.LineageSettings;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Optional;

@SmallTest
@RunWith(AndroidJUnit4.class)
// collectFlow in KeyguardPinBasedInputViewController.onViewAttached calls JavaAdapter.CollectFlow,
// which calls View.onRepeatWhenAttached, which requires being run on main thread.
@RunWithLooper(setAsMainLooper = true)
public class KeyguardPinBasedInputViewControllerTest extends SysuiTestCase {

    @Mock
    private KeyguardPinBasedInputView mPinBasedInputView;
    @Mock
    private PasswordTextView mPasswordEntry;
    private final ViewGroup.LayoutParams mPasswordEntryLayoutParams =
            new ViewGroup.LayoutParams(/* width= */ 0, /* height= */ 0);
    @Mock
    private BouncerKeyguardMessageArea mKeyguardMessageArea;
    @Mock
    private KeyguardUpdateMonitor mKeyguardUpdateMonitor;
    @Mock
    private SecurityMode mSecurityMode;
    @Mock
    private LockPatternUtils mLockPatternUtils;
    @Mock
    private KeyguardSecurityCallback mKeyguardSecurityCallback;
    @Mock
    private KeyguardMessageAreaController.Factory mKeyguardMessageAreaControllerFactory;
    @Mock
    private KeyguardMessageAreaController mKeyguardMessageAreaController;
    @Mock
    private LatencyTracker mLatencyTracker;
    @Mock
    private EmergencyButtonController mEmergencyButtonController;
    private FalsingCollector mFalsingCollector = new FalsingCollectorFake();
    @Mock
    private View mDeleteButton;
    @Mock
    private View mOkButton;
    @Mock
    private SelectedUserInteractor mSelectedUserInteractor;
    @Mock
    private UserActivityNotifier mUserActivityNotifier;
    private NumPadKey[] mButtons = new NumPadKey[]{};
    @Mock
    private InputManager mInputManager;
    @Mock
    private LockPatternCheckerWrapper mLockPatternCheckerWrapper;
    @Mock
    private UiLatencyStatsManager mUiLatencyStatsManager;

    private KeyguardPinBasedInputViewController mKeyguardPinViewController;

    private KosmosJavaAdapter mKosmosJavaAdapter = new KosmosJavaAdapter(this);
    private BouncerHapticPlayer mBouncerHapticPlayer = mKosmosJavaAdapter.getBouncerHapticHelper();

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        when(mKeyguardMessageAreaControllerFactory.create(any(KeyguardMessageArea.class)))
                .thenReturn(mKeyguardMessageAreaController);
        when(mPinBasedInputView.getPasswordTextViewId()).thenReturn(1);
        when(mPinBasedInputView.findViewById(1)).thenReturn(mPasswordEntry);
        when(mPinBasedInputView.isAttachedToWindow()).thenReturn(true);
        when(mPinBasedInputView.getButtons()).thenReturn(mButtons);
        when(mPinBasedInputView.requireViewById(R.id.bouncer_message_area))
                .thenReturn(mKeyguardMessageArea);
        when(mPinBasedInputView.findViewById(R.id.delete_button))
                .thenReturn(mDeleteButton);
        when(mPinBasedInputView.findViewById(R.id.key_enter))
                .thenReturn(mOkButton);

        when(mPinBasedInputView.getResources()).thenReturn(getContext().getResources());
        when(mPasswordEntry.getLayoutParams()).thenReturn(mPasswordEntryLayoutParams);
        KeyguardKeyboardInteractor keyguardKeyboardInteractor =
                new KeyguardKeyboardInteractor(new FakeKeyboardRepository());
        FakeFeatureFlags featureFlags = new FakeFeatureFlags();
        mSetFlagsRule.enableFlags(com.android.systemui.Flags.FLAG_REVAMPED_BOUNCER_MESSAGES);
        when(mLockPatternUtils.isPinEnhancedPrivacyEnabled(anyInt())).thenReturn(false);
        mKeyguardPinViewController = new KeyguardPinBasedInputViewController(mPinBasedInputView,
                mKeyguardUpdateMonitor, mSecurityMode, mLockPatternUtils, mKeyguardSecurityCallback,
                mKeyguardMessageAreaControllerFactory, mLatencyTracker,
                mEmergencyButtonController, mFalsingCollector, featureFlags,
                mSelectedUserInteractor, keyguardKeyboardInteractor, mBouncerHapticPlayer,
                mUserActivityNotifier, mInputManager, mLockPatternCheckerWrapper,
                Optional.of(mUiLatencyStatsManager)) {
            @Override
            public void onResume(int reason) {
                super.onResume(reason);
            }

            @Override
            protected String getPinScrambleSetting() {
                return LineageSettings.System.LOCKSCREEN_PIN_SCRAMBLE_LAYOUT;
            }
        };
        mKeyguardPinViewController.init();
    }

    @Test
    public void onResume_requestsFocus() {
        mKeyguardPinViewController.onResume(KeyguardSecurityView.SCREEN_ON);
        verify(mPasswordEntry).requestFocus();
    }

    public void testGetInitialMessageResId() {
        assertThat(mKeyguardPinViewController.getInitialMessageResId()).isNotEqualTo(0);
    }

    @Test
    public void testMessageIsSetWhenReset() {
        mKeyguardPinViewController.resetState();
        verify(mKeyguardMessageAreaController).setMessage(R.string.keyguard_enter_your_pin);
    }

    @Test
    @EnableFlags(FLAG_HIDE_LAST_CHAR_WITH_PHYSICAL_INPUT)
    public void updateAnimations_addDevice_notKeyboard() {
        when(mLockPatternUtils.isPinEnhancedPrivacyEnabled(anyInt())).thenReturn(false);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        mKeyguardPinViewController.onViewAttached();
        mKeyguardPinViewController.onInputDeviceAdded(1);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
    }

    @Test
    @EnableFlags(FLAG_HIDE_LAST_CHAR_WITH_PHYSICAL_INPUT)
    public void updateAnimations_addDevice_keyboard() {
        when(mLockPatternUtils.isPinEnhancedPrivacyEnabled(anyInt())).thenReturn(true);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        mKeyguardPinViewController.onViewAttached();
        mKeyguardPinViewController.onInputDeviceAdded(1);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
    }

    @Test
    @EnableFlags(FLAG_HIDE_LAST_CHAR_WITH_PHYSICAL_INPUT)
    public void updateAnimations_addDevice_multipleKeyboards() {
        when(mLockPatternUtils.isPinEnhancedPrivacyEnabled(anyInt())).thenReturn(true);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        mKeyguardPinViewController.onViewAttached();
        mKeyguardPinViewController.onInputDeviceAdded(1);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
        mKeyguardPinViewController.onInputDeviceAdded(1);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
    }

    @Test
    @EnableFlags(FLAG_HIDE_LAST_CHAR_WITH_PHYSICAL_INPUT)
    public void updateAnimations_removeDevice_notKeyboard() {
        when(mLockPatternUtils.isPinEnhancedPrivacyEnabled(anyInt())).thenReturn(false);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        mKeyguardPinViewController.onViewAttached();
        mKeyguardPinViewController.onInputDeviceRemoved(1);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
    }

    @Test
    @EnableFlags(FLAG_HIDE_LAST_CHAR_WITH_PHYSICAL_INPUT)
    public void updateAnimations_removeDevice_keyboard() {
        when(mLockPatternUtils.isPinEnhancedPrivacyEnabled(anyInt())).thenReturn(true, false);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        verify(mPasswordEntry, times(0)).setShowPassword(false);
        mKeyguardPinViewController.onViewAttached();
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
        mKeyguardPinViewController.onInputDeviceRemoved(1);
        verify(mPasswordEntry, times(2)).setShowPassword(true);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
    }

    @Test
    @EnableFlags(FLAG_HIDE_LAST_CHAR_WITH_PHYSICAL_INPUT)
    public void updateAnimations_removeDevice_multipleKeyboards() {
        when(mLockPatternUtils.isPinEnhancedPrivacyEnabled(anyInt())).thenReturn(true, true);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        verify(mPasswordEntry, times(0)).setShowPassword(false);
        mKeyguardPinViewController.onViewAttached();
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
        mKeyguardPinViewController.onInputDeviceRemoved(1);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
    }

    @Test
    @EnableFlags(FLAG_HIDE_LAST_CHAR_WITH_PHYSICAL_INPUT)
    public void updateAnimations_updateDevice_notKeyboard() {
        when(mLockPatternUtils.isPinEnhancedPrivacyEnabled(anyInt())).thenReturn(false);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        mKeyguardPinViewController.onViewAttached();
        mKeyguardPinViewController.onInputDeviceChanged(1);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
    }

    @Test
    @EnableFlags(FLAG_HIDE_LAST_CHAR_WITH_PHYSICAL_INPUT)
    public void updateAnimations_updateDevice_keyboard() {
        when(mLockPatternUtils.isPinEnhancedPrivacyEnabled(anyInt())).thenReturn(true, false);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        verify(mPasswordEntry, times(0)).setShowPassword(false);
        mKeyguardPinViewController.onViewAttached();
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
        mKeyguardPinViewController.onInputDeviceChanged(1);
        verify(mPasswordEntry, times(2)).setShowPassword(true);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
    }

    @Test
    @EnableFlags(FLAG_HIDE_LAST_CHAR_WITH_PHYSICAL_INPUT)
    public void updateAnimations_updateDevice_multipleKeyboards() {
        when(mLockPatternUtils.isPinEnhancedPrivacyEnabled(anyInt())).thenReturn(true, true);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        verify(mPasswordEntry, times(0)).setShowPassword(false);
        mKeyguardPinViewController.onViewAttached();
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
        mKeyguardPinViewController.onInputDeviceChanged(1);
        verify(mPasswordEntry, times(1)).setShowPassword(true);
        verify(mPasswordEntry, times(1)).setShowPassword(false);
    }
}
