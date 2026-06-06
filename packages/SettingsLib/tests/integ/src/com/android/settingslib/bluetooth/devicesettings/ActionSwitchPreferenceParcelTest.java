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

package com.android.settingslib.bluetooth.devicesettings;

import static com.google.common.truth.Truth.assertThat;

import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Parcel;

import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ActionSwitchPreferenceParcelTest {
    @Test
    public void parcelOperation_noIcon() {
        DeviceSettingIntentAction action =
                new DeviceSettingIntentAction.Builder()
                        .setIntent(new Intent("intent_action"))
                        .build();
        ActionSwitchPreference preference = builder().setIcon(null).setAction(action).build();

        ActionSwitchPreference fromParcel = writeAndRead(preference);

        assertThat(fromParcel.getTitle()).isEqualTo(preference.getTitle());
        assertThat(fromParcel.getSummary()).isEqualTo(preference.getSummary());
        assertThat(fromParcel.getIcon()).isNull();
        assertThat(((DeviceSettingIntentAction) fromParcel.getAction()).getIntent().getAction())
                .isEqualTo("intent_action");
        assertThat(fromParcel.hasSwitch()).isEqualTo(preference.hasSwitch());
        assertThat(fromParcel.getChecked()).isEqualTo(preference.getChecked());
        assertThat(fromParcel.isAllowedChangingState())
                .isEqualTo(preference.isAllowedChangingState());
        assertThat(fromParcel.getExtras().getString("key1"))
                .isEqualTo(preference.getExtras().getString("key1"));
    }

    @Test
    public void parcelOperation() {
        DeviceSettingIntentAction action =
                new DeviceSettingIntentAction.Builder()
                        .setIntent(new Intent("intent_action"))
                        .build();
        Bitmap icon = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        ActionSwitchPreference preference = builder().setIcon(icon).setAction(action).build();

        ActionSwitchPreference fromParcel = writeAndRead(preference);

        assertThat(fromParcel.getTitle()).isEqualTo(preference.getTitle());
        assertThat(fromParcel.getSummary()).isEqualTo(preference.getSummary());
        assertThat(fromParcel.getIcon().sameAs(preference.getIcon())).isTrue();
        assertThat(((DeviceSettingIntentAction) fromParcel.getAction()).getIntent().getAction())
                .isEqualTo("intent_action");
        assertThat(fromParcel.hasSwitch()).isEqualTo(preference.hasSwitch());
        assertThat(fromParcel.getChecked()).isEqualTo(preference.getChecked());
        assertThat(fromParcel.isAllowedChangingState())
                .isEqualTo(preference.isAllowedChangingState());
        assertThat(fromParcel.getExtras().getString("key1"))
                .isEqualTo(preference.getExtras().getString("key1"));
    }

    @Test
    public void parcelOperation_noIntent() {
        Bitmap icon = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        ActionSwitchPreference preference = builder().setIcon(icon).setAction(null).build();

        ActionSwitchPreference fromParcel = writeAndRead(preference);

        assertThat(fromParcel.getTitle()).isEqualTo(preference.getTitle());
        assertThat(fromParcel.getSummary()).isEqualTo(preference.getSummary());
        assertThat(fromParcel.getIcon().sameAs(preference.getIcon())).isTrue();
        assertThat(fromParcel.getAction().getActionType())
                .isEqualTo(DeviceSettingActionType.DEVICE_SETTING_ACTION_TYPE_UNKNOWN);
        assertThat(fromParcel.hasSwitch()).isEqualTo(preference.hasSwitch());
        assertThat(fromParcel.getChecked()).isEqualTo(preference.getChecked());
        assertThat(fromParcel.isAllowedChangingState())
                .isEqualTo(preference.isAllowedChangingState());
        assertThat(fromParcel.getExtras().getString("key1"))
                .isEqualTo(preference.getExtras().getString("key1"));
    }

    private Bundle buildBundle(String key, String value) {
        Bundle bundle = new Bundle();
        bundle.putString(key, value);
        return bundle;
    }

    private ActionSwitchPreference writeAndRead(ActionSwitchPreference preference) {
        Parcel parcel = Parcel.obtain();
        preference.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        return ActionSwitchPreference.CREATOR.createFromParcel(parcel);
    }

    private ActionSwitchPreference.Builder builder() {
        return new ActionSwitchPreference.Builder()
                .setTitle("title")
                .setSummary("summary")
                .setHasSwitch(true)
                .setChecked(true)
                .setAllowedChangingState(true)
                .setExtras(buildBundle("key1", "value1"));
    }
}
