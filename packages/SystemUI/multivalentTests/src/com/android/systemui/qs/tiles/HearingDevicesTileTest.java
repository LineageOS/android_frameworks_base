/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.qs.tiles;

import static android.platform.test.flag.junit.FlagsParameterization.allCombinationsOf;

import static com.android.systemui.accessibility.hearingaid.HearingDevicesUiEventLogger.LAUNCH_SOURCE_QS_TILE;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Intent;
import android.os.Handler;
import android.platform.test.flag.junit.FlagsParameterization;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.testing.TestableLooper;
import android.text.TextUtils;
import android.view.View;

import androidx.test.filters.SmallTest;

import com.android.internal.logging.MetricsLogger;
import com.android.systemui.SysuiTestCase;
import com.android.systemui.accessibility.hearingaid.HearingDevicesChecker;
import com.android.systemui.accessibility.hearingaid.HearingDevicesDialogManager;
import com.android.systemui.animation.Expandable;
import com.android.systemui.classifier.FalsingManagerFake;
import com.android.systemui.plugins.ActivityStarter;
import com.android.systemui.plugins.qs.QSTile.BooleanState;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.qs.QSHost;
import com.android.systemui.qs.QsEventLogger;
import com.android.systemui.qs.flags.QsTilesAccessibilityImprovements;
import com.android.systemui.qs.logging.QSLogger;
import com.android.systemui.res.R;
import com.android.systemui.statusbar.policy.BluetoothController;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.List;

import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

/** Tests for {@link HearingDevicesTile}. */
@RunWith(ParameterizedAndroidJunit4.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
@SmallTest
public class HearingDevicesTileTest extends SysuiTestCase {

    @Rule
    public MockitoRule mockito = MockitoJUnit.rule();

    @Mock
    private QSHost mHost;
    @Mock
    private ActivityStarter mActivityStarter;
    @Mock
    private HearingDevicesChecker mDevicesChecker;
    @Mock
    HearingDevicesDialogManager mHearingDevicesDialogManager;

    private TestableLooper mTestableLooper;
    private HearingDevicesTile mTile;

    public HearingDevicesTileTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Before
    public void setUp() throws Exception {
        mTestableLooper = TestableLooper.get(this);
        when(mHost.getContext()).thenReturn(mContext);

        mTile = new HearingDevicesTile(
                mHost,
                mock(QsEventLogger.class),
                mTestableLooper.getLooper(),
                new Handler(mTestableLooper.getLooper()),
                new FalsingManagerFake(),
                mock(MetricsLogger.class),
                mock(StatusBarStateController.class),
                mActivityStarter,
                mock(QSLogger.class),
                mHearingDevicesDialogManager,
                mDevicesChecker,
                mock(BluetoothController.class));

        mTile.initialize();
        mTile.setTileSpec(HearingDevicesTile.TILE_SPEC);
        mTestableLooper.processAllMessages();
    }

    @After
    public void tearDown() {
        mTile.destroy();
        mTestableLooper.processAllMessages();
    }

    @Test
    public void longClick_expectedAction() {
        mTile.longClick(null);
        mTestableLooper.processAllMessages();

        ArgumentCaptor<Intent> IntentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mActivityStarter).postStartActivityDismissingKeyguard(IntentCaptor.capture(),
                anyInt(), any());
        assertThat(IntentCaptor.getValue().getAction()).isEqualTo(
                Settings.ACTION_HEARING_DEVICES_SETTINGS);
    }

    @Test
    public void handleClick_dialogShown() {
        Expandable expandable = Expandable.fromView(new View(mContext));
        mTile.handleClick(expandable);
        mTestableLooper.processAllMessages();

        verify(mHearingDevicesDialogManager).showDialog(expandable, LAUNCH_SOURCE_QS_TILE);
    }

    @Test
    public void isAvailable_notSupportHearingDevices_returnFalse() {
        when(mDevicesChecker.isHearingDeviceSupported()).thenReturn(false);

        assertThat(mTile.isAvailable()).isFalse();
    }

    @Test
    public void isAvailable_supportHearingDevices_returnTrue() {
        when(mDevicesChecker.isHearingDeviceSupported()).thenReturn(true);

        assertThat(mTile.isAvailable()).isTrue();
    }

    @Test
    public void handleUpdateState_activeHearingDevice_stateActiveConnectedLabel() {
        when(mDevicesChecker.isAnyActiveHearingDevice()).thenReturn(true);
        when(mDevicesChecker.isAnyPairedHearingDevice()).thenReturn(true);

        BooleanState activeState = new BooleanState();
        mTile.handleUpdateState(activeState, null);

        assertStateCorrect(activeState, Tile.STATE_ACTIVE,
                R.string.quick_settings_hearing_devices_connected);
    }

    @Test
    public void handleUpdateState_bondedInactiveHearingDevice_stateInactiveDisconnectedLabel() {
        when(mDevicesChecker.isAnyActiveHearingDevice()).thenReturn(false);
        when(mDevicesChecker.isAnyPairedHearingDevice()).thenReturn(true);

        BooleanState disconnectedState = new BooleanState();
        mTile.handleUpdateState(disconnectedState, null);

        assertStateCorrect(disconnectedState, Tile.STATE_INACTIVE,
                R.string.quick_settings_hearing_devices_disconnected);
    }

    @Test
    public void handleUpdateState_noHearingDevice_stateInactive() {
        when(mDevicesChecker.isAnyActiveHearingDevice()).thenReturn(false);
        when(mDevicesChecker.isAnyPairedHearingDevice()).thenReturn(false);

        BooleanState inactiveState = new BooleanState();
        mTile.handleUpdateState(inactiveState, null);

        assertStateCorrect(inactiveState, Tile.STATE_INACTIVE,  -1);
    }

    private void assertStateCorrect(BooleanState state, int targetState, int targetStateRes) {
        assertThat(state.state).isEqualTo(targetState);

        String labelString = mContext.getString(R.string.quick_settings_hearing_devices_label);
        String stateString = targetStateRes != -1 ? mContext.getString(targetStateRes) : "";

        assertThat(state.label).isEqualTo(labelString);
        if (QsTilesAccessibilityImprovements.isEnabled() && !TextUtils.isEmpty(stateString)) {
            assertThat(state.contentDescription).isEqualTo(
                    labelString + ", " + stateString
            );
        } else {
            assertThat(state.contentDescription).isEqualTo(labelString);
        }

        assertThat(state.secondaryLabel).isEqualTo(stateString);
        if (QsTilesAccessibilityImprovements.isEnabled()) {
            assertThat(state.stateDescription).isNull();
        } else {
            assertThat(state.stateDescription).isEqualTo(stateString);
        }
    }

    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        return allCombinationsOf(
            QsTilesAccessibilityImprovements.FLAG_NAME
        );
    }
}
