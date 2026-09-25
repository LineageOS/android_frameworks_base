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

package android.app.personalcontext;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import android.content.ComponentName;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.service.personalcontext.Flags;
import android.testing.TestableContext;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/** Tests for {@link UnderstanderSettings}. */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
@EnableFlags(Flags.FLAG_PUBLIC_APIS)
public class UnderstanderSettingsTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final TestableContext mContext = new TestableContext(getInstrumentation().getContext());

    private static final String SETTING_KEY =
            Settings.Secure.PERSONAL_CONTEXT_ENABLED_UNDERSTANDER_COMPONENTS;

    private static final ComponentName COMPONENT_1 =
            new ComponentName("com.example.test", "com.example.test.TestService1");
    private static final ComponentName COMPONENT_2 =
            new ComponentName("com.example.test", "com.example.test.TestService2");

    private UnderstanderSettings mUnderstanderSettings;

    @Before
    public void setUp() {
        mUnderstanderSettings = new UnderstanderSettings(mContext);

        // Clear settings before each test
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(), SETTING_KEY, "", mContext.getUserId());
    }

    @After
    public void tearDown() {
        // Clean up settings after each test
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(), SETTING_KEY, "", mContext.getUserId());
    }

    @Test
    public void testGetEnabledUnderstanderComponentNames_emptySetting_returnsEmptyList() {
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(), SETTING_KEY, "", mContext.getUserId());

        List<ComponentName> componentNames =
                mUnderstanderSettings.getEnabledUnderstanderComponentNames();

        assertThat(componentNames).isEmpty();
    }

    @Test
    public void testGetEnabledUnderstanderComponentNames_singleComponent() {
        final String settingValue =
                COMPONENT_1.flattenToString()
                        + "#"
                        + PersonalContextManager.UNDERSTANDER_TYPE_AGENT;
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(), SETTING_KEY, settingValue, mContext.getUserId());

        List<ComponentName> componentNames =
                mUnderstanderSettings.getEnabledUnderstanderComponentNames();

        assertThat(componentNames).containsExactly(COMPONENT_1);
    }

    @Test
    public void testGetEnabledUnderstanderComponentNames_multipleComponents() {
        final String settingValue =
                COMPONENT_1.flattenToString()
                        + "#"
                        + PersonalContextManager.UNDERSTANDER_TYPE_AGENT
                        + ":"
                        + COMPONENT_2.flattenToString()
                        + "#"
                        + PersonalContextManager.UNDERSTANDER_TYPE_OEM;
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(), SETTING_KEY, settingValue, mContext.getUserId());

        List<ComponentName> componentNames =
                mUnderstanderSettings.getEnabledUnderstanderComponentNames();

        assertThat(componentNames).containsExactly(COMPONENT_1, COMPONENT_2).inOrder();
    }

    @Test
    public void testGetEnabledUnderstanderComponentNames_afterSetUnderstanderEnabled() {
        mUnderstanderSettings.setUnderstanderEnabled(
                COMPONENT_1, PersonalContextManager.UNDERSTANDER_TYPE_AGENT, true);
        assertThat(mUnderstanderSettings.getEnabledUnderstanderComponentNames())
                .containsExactly(COMPONENT_1);

        mUnderstanderSettings.setUnderstanderEnabled(
                COMPONENT_2, PersonalContextManager.UNDERSTANDER_TYPE_OEM, true);
        assertThat(mUnderstanderSettings.getEnabledUnderstanderComponentNames())
                .containsExactly(COMPONENT_1, COMPONENT_2);

        mUnderstanderSettings.setUnderstanderEnabled(
                COMPONENT_1, PersonalContextManager.UNDERSTANDER_TYPE_AGENT, false);
        assertThat(mUnderstanderSettings.getEnabledUnderstanderComponentNames())
                .containsExactly(COMPONENT_2);
    }

    @Test
    public void testGetEnabledUnderstanderComponentNames_malformedSetting_filtersInvalidEntries() {
        final String settingValue = "invalid_format:" + COMPONENT_1.flattenToString() + "#1::#2";
        Settings.Secure.putStringForUser(
                mContext.getContentResolver(), SETTING_KEY, settingValue, mContext.getUserId());

        List<ComponentName> componentNames =
                mUnderstanderSettings.getEnabledUnderstanderComponentNames();

        assertThat(componentNames).containsExactly(COMPONENT_1);
    }
}
