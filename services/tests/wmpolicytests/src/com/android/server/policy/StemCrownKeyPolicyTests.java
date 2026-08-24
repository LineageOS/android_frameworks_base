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

package com.android.server.policy;

import static android.view.KeyEvent.KEYCODE_STEM_CROWN;

import static com.android.hardware.input.Flags.FLAG_ENABLE_NEW_27Q2_KEYCODES;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.hardware.input.KeyGestureEvent;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.provider.Settings;
import android.view.Display;

import org.junit.Before;
import org.junit.Test;

/**
 * Test class for stem crown key routing and power policy mirroring.
 *
 * Build/Install/Run:
 *  atest WmPolicyTests-policy-StemCrownKeyPolicyTests
 */
@Presubmit
public class StemCrownKeyPolicyTests extends ShortcutKeyTestBase {

    private TestSingleKeyRule mTestSingleKeyRule;

    private static class TestSingleKeyRule extends SingleKeyGestureDetector.SingleKeyRule {
        private boolean mUnhandled = false;

        TestSingleKeyRule() {
            super(KEYCODE_STEM_CROWN);
        }

        @Override
        public void onUnhandledKey(long downTime) {
            mUnhandled = true;
        }

        boolean isUnhandled() {
            return mUnhandled;
        }
    }

    @Before
    public void setup() {
        super.setup();
        setUpPhoneWindowManager(/* supportSettingsUpdate= */ true, /* supportFeature= */ "");
        mPhoneWindowManager.overrideStartActivity();
        mPhoneWindowManager.setKeyguardServiceDelegateIsShowing(false);
        mPhoneWindowManager.overrideIsUserSetupComplete(true);
        mTestSingleKeyRule = new TestSingleKeyRule();
        mPhoneWindowManager.addSingleKeyRule(mTestSingleKeyRule);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_NEW_27Q2_KEYCODES)
    public void stemCrownSingleKey_appHasOverridePermission_consumedByApp() {
        mPhoneWindowManager.overrideFocusedWindowButtonOverridePermission(true);
        setDispatchedKeyHandler(keyEvent -> true);

        sendKey(KEYCODE_STEM_CROWN);

        assertEquals(1, getDownKeysDispatched());
        assertEquals(1, getUpKeysDispatched());
        assertFalse(mTestSingleKeyRule.isUnhandled());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_NEW_27Q2_KEYCODES)
    public void stemCrownSingleKey_appHasOverridePermission_notConsumedByApp_fallbackToSystem() {
        mPhoneWindowManager.overrideFocusedWindowButtonOverridePermission(true);
        setDispatchedKeyHandler(keyEvent -> false);

        sendKey(KEYCODE_STEM_CROWN);

        assertEquals(1, getDownKeysDispatched());
        assertEquals(1, getUpKeysDispatched());
        assertTrue(mTestSingleKeyRule.isUnhandled());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_NEW_27Q2_KEYCODES)
    public void stemCrownSingleKey_noOverridePermission_interceptedBySystem() {
        mPhoneWindowManager.overrideFocusedWindowButtonOverridePermission(false);

        sendKey(KEYCODE_STEM_CROWN);

        assertEquals(0, getDownKeysDispatched());
        assertEquals(0, getUpKeysDispatched());
        assertTrue(mTestSingleKeyRule.isUnhandled());
    }

    @Test
    @DisableFlags(FLAG_ENABLE_NEW_27Q2_KEYCODES)
    public void stemCrownSingleKey_flagDisabled_appHasOverridePermission_interceptedBySystem() {
        mPhoneWindowManager.overrideFocusedWindowButtonOverridePermission(true);
        setDispatchedKeyHandler(keyEvent -> true);

        sendKey(KEYCODE_STEM_CROWN);

        assertEquals(0, getDownKeysDispatched());
        assertEquals(0, getUpKeysDispatched());
    }

    @Test
    @DisableFlags(FLAG_ENABLE_NEW_27Q2_KEYCODES)
    public void testStemCrownKey_flagDisabled_convertedToPowerKey() {
        mPhoneWindowManager.overrideDisplayState(Display.STATE_OFF);
        sendKey(KEYCODE_STEM_CROWN);
        mPhoneWindowManager.assertPowerWakeUp();
        mPhoneWindowManager.assertNoPowerSleep();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_NEW_27Q2_KEYCODES)
    public void testStemCrownKeyWakesUpWhenScreenOff() {
        mPhoneWindowManager.overrideDisplayState(Display.STATE_OFF);
        sendKey(KEYCODE_STEM_CROWN);
        mPhoneWindowManager.assertStemCrownWakeUp();
        mPhoneWindowManager.assertNoPowerSleep();
    }

    @Test
    public void testStemCrownKeyDownPokesUserActivity() {
        mPhoneWindowManager.overrideDisplayState(Display.STATE_ON);
        sendKey(KEYCODE_STEM_CROWN);
        mPhoneWindowManager.assertUserActivityPoked();
    }

    @Test
    public void testStemCrownKeyDownDoesNotPokeUserActivityWhenNotInteractive() {
        mPhoneWindowManager.overrideDisplayState(Display.STATE_OFF);
        sendKey(KEYCODE_STEM_CROWN);
        mPhoneWindowManager.assertUserActivityNotPoked();
    }

    @Test
    public void testStemCrownSinglePress_endsCallWhenInCall() {
        mPhoneWindowManager.overrideIncallPowerBehavior(
                Settings.Secure.INCALL_POWER_BUTTON_BEHAVIOR_HANGUP);
        mPhoneWindowManager.setPhoneCallIsInProgress();
        sendKey(KEYCODE_STEM_CROWN);
        mPhoneWindowManager.assertCallEnded();
        assertEquals(0, getDownKeysDispatched());
    }

    @Test
    @EnableFlags(com.android.server.notification.Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testSilenceRingerAndNotificationWhenRinging() {
        mPhoneWindowManager.setIncomingPhoneCallIsRinging();
        sendKey(KEYCODE_STEM_CROWN);
        mPhoneWindowManager.assertRingerSilenced();
        mPhoneWindowManager.assertNotificationSoundSilenced();
    }

    @Test
    @DisableFlags(com.android.server.notification.Flags.FLAG_FAVORITES_INCOMING_CALL_LIGHTS)
    public void testSilenceRingerAndNotificationWhenRinging_flagOff() {
        mPhoneWindowManager.setIncomingPhoneCallIsRinging();
        sendKey(KEYCODE_STEM_CROWN);
        mPhoneWindowManager.assertRingerSilenced();
        mPhoneWindowManager.assertNotificationSoundNotSilenced();
    }

    @Test
    public void testStemCrownKeyUp_notifiesTogglePowerKeyGestureCompleted() {
        sendKey(KEYCODE_STEM_CROWN);
        mPhoneWindowManager.assertKeyGestureCompleted(
                new int[]{KEYCODE_STEM_CROWN},
                /* modifierState= */ 0,
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_POWER,
                "STEM_CROWN key up should notify TOGGLE_POWER gesture completed");
    }
}
