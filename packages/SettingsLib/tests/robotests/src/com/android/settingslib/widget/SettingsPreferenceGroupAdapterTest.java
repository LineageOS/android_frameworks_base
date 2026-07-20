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

package com.android.settingslib.widget;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.content.Context;
import android.os.Build;
import android.os.Looper;

import androidx.preference.Preference;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
public class SettingsPreferenceGroupAdapterTest {

    private Context mContext;
    private PreferenceScreen mScreen;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.application;

        // Enable expressive design
        ShadowSystemProperties.override("is_expressive_design_enabled", "true");

        PreferenceManager preferenceManager = new PreferenceManager(mContext);
        mScreen = preferenceManager.createPreferenceScreen(mContext);
    }

    @Test
    public void reorderPreferences_sameCount_notifiesChangedItems() {
        Preference prefA = new Preference(mContext);
        prefA.setKey("A");
        prefA.setOrder(1);

        Preference prefB = new Preference(mContext);
        prefB.setKey("B");
        prefB.setOrder(2);

        Preference prefC = new Preference(mContext);
        prefC.setKey("C");
        prefC.setOrder(3);

        mScreen.addPreference(prefA);
        mScreen.addPreference(prefB);
        mScreen.addPreference(prefC);

        // Initialize adapter.
        SettingsPreferenceGroupAdapter adapter = new SettingsPreferenceGroupAdapter(mScreen);

        // Idle looper to complete initial sync
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        // Register observer
        RecyclerView.AdapterDataObserver observer = mock(RecyclerView.AdapterDataObserver.class);
        adapter.registerAdapterDataObserver(observer);

        // Reorder: A, B, C -> A, C, B by changing order
        prefB.setOrder(3);
        prefC.setOrder(2);

        // Idle looper to trigger sync
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        // We expect notifyItemChanged to be called for:
        // C (now at pos 1, was last, now middle)
        // B (now at pos 2, was middle, now last)

        ArgumentCaptor<Integer> positionCaptor = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<Integer> itemCountCaptor = ArgumentCaptor.forClass(Integer.class);

        verify(observer, atLeastOnce()).onItemRangeChanged(
                positionCaptor.capture(),
                itemCountCaptor.capture(),
                any()
        );

        List<Integer> changedPositions = positionCaptor.getAllValues();

        // We expect positions 1 and 2 to have been notified as changed.
        assertThat(changedPositions).containsAtLeast(1, 2);
    }

    @Test
    public void removePreference_withoutStableIds_notifiesChangedItems() {
        Preference prefA = new Preference(mContext);
        prefA.setKey("A");
        prefA.setOrder(1);

        Preference prefB = new Preference(mContext);
        prefB.setKey("B");
        prefB.setOrder(2);

        Preference prefC = new Preference(mContext);
        prefC.setKey("C");
        prefC.setOrder(3);

        mScreen.addPreference(prefA);
        mScreen.addPreference(prefB);
        mScreen.addPreference(prefC);

        // Initialize adapter without stable IDs.
        SettingsPreferenceGroupAdapter adapter = new SettingsPreferenceGroupAdapter(mScreen);
        adapter.setHasStableIds(false);

        // Idle looper to complete initial sync
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        // Register observer
        RecyclerView.AdapterDataObserver observer = mock(RecyclerView.AdapterDataObserver.class);
        adapter.registerAdapterDataObserver(observer);

        // Remove prefC (last preference in group)
        mScreen.removePreference(prefC);

        // Idle looper to trigger sync
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        // We expect notifyItemChanged to be called for prefB
        // (now at pos 1, state changed from middle to last)
        ArgumentCaptor<Integer> positionCaptor = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<Integer> itemCountCaptor = ArgumentCaptor.forClass(Integer.class);

        verify(observer, atLeastOnce()).onItemRangeChanged(
                positionCaptor.capture(),
                itemCountCaptor.capture(),
                any()
        );

        List<Integer> changedPositions = positionCaptor.getAllValues();

        // Position 1 (prefB) should have been notified as changed because its background state
        // changed from middle to last.
        assertThat(changedPositions).contains(1);
    }
}
