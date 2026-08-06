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

package com.android.server.location.injector;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.MockitoAnnotations.initMocks;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.flags.Flags;
import android.os.PersistableBundle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.telephony.CarrierConfigManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.telephony.emergency.EmergencyNumber;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.telephony.TelephonyIntents;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class SystemEmergencyHelperTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private Context mContext;
    @Mock private PackageManager mPackageManager;
    @Mock private TelephonyManager mTelephonyManager;
    @Mock private CarrierConfigManager mCarrierConfigManager;

    private TelephonyCallback mTelephonyCallback;
    private final List<BroadcastReceiver> mBroadcastReceivers = new ArrayList<>();

    private SystemEmergencyHelper mHelper;

    @Before
    public void setUp() {
        initMocks(this);

        doReturn(mPackageManager).when(mContext).getPackageManager();
        doReturn(mTelephonyManager).when(mContext).getSystemService(TelephonyManager.class);
        doReturn(mCarrierConfigManager).when(mContext).getSystemService(CarrierConfigManager.class);

        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(CarrierConfigManager.KEY_EMERGENCY_SMS_MODE_TIMER_MS_INT, 300000);
        doReturn(bundle).when(mCarrierConfigManager).getConfigForSubId(anyInt(),
                eq(CarrierConfigManager.KEY_EMERGENCY_SMS_MODE_TIMER_MS_INT));

        doAnswer(invocation -> {
            mTelephonyCallback = invocation.getArgument(1);
            return null;
        }).when(mTelephonyManager).registerTelephonyCallback(any(Executor.class),
                any(TelephonyCallback.class));
        doAnswer(invocation -> {
            mBroadcastReceivers.add(invocation.getArgument(0));
            return null;
        }).when(mContext).registerReceiver(any(BroadcastReceiver.class), any(IntentFilter.class));

        mHelper = new SystemEmergencyHelper(mContext);
    }

    @Test
    public void testIsInEmergency_beforeSystemReady() {
        assertThat(mHelper.isInEmergency(1000)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ASYNC_EMERGENCY_SMS_MODE)
    public void testIsInEmergency_onOutgoingEmergencySms() {
        mHelper.onSystemReady();
        assertThat(mHelper.isInEmergency(1000)).isFalse();

        EmergencyHelper.EmergencyStateChangedListener listener = mock(
                EmergencyHelper.EmergencyStateChangedListener.class);
        mHelper.addOnEmergencyStateChangedListener(listener);

        assertThat(mTelephonyCallback).isInstanceOf(
                TelephonyCallback.OutgoingEmergencySmsListener.class);

        EmergencyNumber emergencyNumber = mock(EmergencyNumber.class);
        ((TelephonyCallback.OutgoingEmergencySmsListener) mTelephonyCallback)
                .onOutgoingEmergencySms(emergencyNumber, 0);

        verify(listener).onStateChanged();
        assertThat(mHelper.isInEmergency(0)).isTrue();
        assertThat(mHelper.isInEmergency(1000)).isTrue();
        // extension window only affects call state
        assertThat(mHelper.isInEmergency(Long.MIN_VALUE)).isTrue();
    }

    @Test
    public void testIsInEmergency_emergencyCallbackMode() {
        mHelper.onSystemReady();
        assertThat(mHelper.isInEmergency(1000)).isFalse();

        EmergencyHelper.EmergencyStateChangedListener listener = mock(
                EmergencyHelper.EmergencyStateChangedListener.class);
        mHelper.addOnEmergencyStateChangedListener(listener);

        Intent intent = new Intent(TelephonyIntents.ACTION_EMERGENCY_CALLBACK_MODE_CHANGED);
        intent.putExtra(TelephonyManager.EXTRA_PHONE_IN_ECM_STATE, true);

        for (BroadcastReceiver receiver : mBroadcastReceivers) {
            receiver.onReceive(mContext, intent);
        }

        verify(listener).onStateChanged();
        assertThat(mHelper.isInEmergency(1000)).isTrue();
    }

    @Test
    public void testIsInEmergency_callState() {
        mHelper.onSystemReady();
        assertThat(mHelper.isInEmergency(1000)).isFalse();

        assertThat(mTelephonyCallback).isInstanceOf(
                TelephonyCallback.CallStateListener.class);

        ((TelephonyCallback.CallStateListener) mTelephonyCallback)
                .onCallStateChanged(TelephonyManager.CALL_STATE_IDLE);

        assertThat(mHelper.isInEmergency(1000)).isFalse();
    }
}
