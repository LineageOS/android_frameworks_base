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

package com.android.server.inputmethod;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertEquals;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.view.inputmethod.InputMethod;
import android.view.inputmethod.InputMethodInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class InputMethodManagerServiceFilterImsTest extends InputMethodManagerServiceTestBase {

    private static final String SYSTEM_IME_PACKAGE = "com.android.apps.inputmethod.systemime";
    private static final String SYSTEM_IME_COMPONENT = "SystemIME";
    private static final String THIRD_PARTY_IME_PACKAGE = "com.example.thirdpartyime";
    private static final String THIRD_PARTY_IME_COMPONENT = "ThirdPartyIME";

    private ResolveInfo mSystemIme;
    private ResolveInfo mThirdPartyIme;

    @Before
    public void setup() {
        mSystemIme = createFakeResolveInfo(SYSTEM_IME_PACKAGE, SYSTEM_IME_COMPONENT);
        mSystemIme.serviceInfo.applicationInfo.flags |= ApplicationInfo.FLAG_SYSTEM;

        mThirdPartyIme = createFakeResolveInfo(THIRD_PARTY_IME_PACKAGE, THIRD_PARTY_IME_COMPONENT);
        mThirdPartyIme.serviceInfo.applicationInfo.flags &= ~ApplicationInfo.FLAG_SYSTEM;
    }

    @Test
    public void loadsAllImesBelowThreshold() {
        List<ResolveInfo> resolveInfoList = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            resolveInfoList.add(
                    createFakeResolveInfo("com.android.apps.inputmethod.simpleime", "IME" + i));
        }

        final List<InputMethodInfo> methodList = filterInputMethodServices(resolveInfoList,
                List.of());
        assertEquals(5, methodList.size());
    }

    @Test
    public void ignoresImesBeyondThreshold() {
        List<ResolveInfo> resolveInfoList = new ArrayList<>();
        for (int i = 0; i < 2 * InputMethodInfo.MAX_IMES_PER_PACKAGE; i++) {
            resolveInfoList.add(
                    createFakeResolveInfo("com.android.apps.inputmethod.simpleime", "IME" + i));
        }

        final List<InputMethodInfo> methodList = filterInputMethodServices(resolveInfoList,
                List.of());
        assertWithMessage("Filtered IMEs").that(methodList.size()).isEqualTo(
                InputMethodInfo.MAX_IMES_PER_PACKAGE);
    }

    @Test
    public void loadsSystemImesBeyondThreshold() {
        List<ResolveInfo> resolveInfoList = new ArrayList<>();
        for (int i = 0; i < 2 * InputMethodInfo.MAX_IMES_PER_PACKAGE; i++) {
            resolveInfoList.add(
                    createFakeSystemResolveInfo("com.android.apps.inputmethod.systemime",
                            "SystemIME" + i));
        }

        final List<InputMethodInfo> methodList = filterInputMethodServices(resolveInfoList,
                List.of());
        assertWithMessage("Filtered IMEs").that(methodList.size()).isEqualTo(
                2 * InputMethodInfo.MAX_IMES_PER_PACKAGE);
    }

    @Test
    public void ignoresImesBeyondThresholdFromTwoPackages() {
        List<ResolveInfo> resolveInfoList = new ArrayList<>();
        for (int i = 0; i < 2 * InputMethodInfo.MAX_IMES_PER_PACKAGE; i++) {
            resolveInfoList.add(
                    createFakeResolveInfo("com.android.apps.inputmethod.simpleime1", "IME1_" + i));
        }
        for (int i = 0; i < 2 * InputMethodInfo.MAX_IMES_PER_PACKAGE; i++) {
            resolveInfoList.add(
                    createFakeResolveInfo("com.android.apps.inputmethod.simpleime2", "IME2_" + i));
        }

        final List<InputMethodInfo> methodList = filterInputMethodServices(resolveInfoList,
                List.of());
        assertWithMessage("Filtered IMEs").that(methodList.size()).isEqualTo(
                2 * InputMethodInfo.MAX_IMES_PER_PACKAGE);
    }

    @Test
    public void stillLoadsEnabledImesBeyondThreshold() {
        final ResolveInfo enabledIme = createFakeResolveInfo(
                "com.android.apps.inputmethod.simpleime_enabled", "EnabledIME");

        List<ResolveInfo> resolveInfoList = new ArrayList<>();
        for (int i = 0; i < 2 * InputMethodInfo.MAX_IMES_PER_PACKAGE; i++) {
            resolveInfoList.add(
                    createFakeResolveInfo("com.android.apps.inputmethod.simpleime", "IME" + i));
        }
        resolveInfoList.add(enabledIme);

        final List<InputMethodInfo> methodList = filterInputMethodServices(resolveInfoList,
                List.of(new ComponentName(enabledIme.serviceInfo.packageName,
                        enabledIme.serviceInfo.name).flattenToShortString()));

        assertWithMessage("Filtered IMEs").that(methodList.size()).isEqualTo(
                1 + InputMethodInfo.MAX_IMES_PER_PACKAGE);
    }

    @Test
    public void oneSystemImeInSafeMode() {
        List<ResolveInfo> resolveInfoList = List.of(mSystemIme);

        final var methodMap = InputMethodManagerService.filterInputMethodServices(List.of(),
                mContext, resolveInfoList, /* isSafeMode= */ true);
        final List<InputMethodInfo> methodList = new ArrayList<>(methodMap.values());

        assertThat(methodList).hasSize(1);
        assertThat(methodList.get(0).getPackageName()).isEqualTo(SYSTEM_IME_PACKAGE);
    }

    @Test
    public void oneNonSystemImeInSafeMode() {
        List<ResolveInfo> resolveInfoList = List.of(mThirdPartyIme);

        final var methodMap = InputMethodManagerService.filterInputMethodServices(List.of(),
                mContext, resolveInfoList, /* isSafeMode= */ true);
        final List<InputMethodInfo> methodList = new ArrayList<>(methodMap.values());

        assertThat(methodList).isEmpty();
    }

    @Test
    public void systemAndNonSystemImeInSafeMode() {
        List<ResolveInfo> resolveInfoList = List.of(mSystemIme, mThirdPartyIme);

        final var methodMap = InputMethodManagerService.filterInputMethodServices(List.of(),
                mContext, resolveInfoList, /* isSafeMode= */ true);
        final List<InputMethodInfo> methodList = new ArrayList<>(methodMap.values());

        assertThat(methodList).hasSize(1);
        assertThat(methodList.get(0).getPackageName()).isEqualTo(SYSTEM_IME_PACKAGE);
    }

    @Test
    public void oneNonSystemImeInNonSafeMode() {
        List<ResolveInfo> resolveInfoList = List.of(mThirdPartyIme);

        final var methodMap = InputMethodManagerService.filterInputMethodServices(List.of(),
                mContext, resolveInfoList, /* isSafeMode= */ false);
        final List<InputMethodInfo> methodList = new ArrayList<>(methodMap.values());

        assertThat(methodList).hasSize(1);
        assertThat(methodList.get(0).getPackageName()).isEqualTo(THIRD_PARTY_IME_PACKAGE);
    }

    private List<InputMethodInfo> filterInputMethodServices(List<ResolveInfo> resolveInfoList,
            List<String> enabledComponents) {
        final var methodMap = InputMethodManagerService.filterInputMethodServices(
                enabledComponents, mContext, resolveInfoList, false);
        return methodMap.values();
    }

    private ResolveInfo createFakeSystemResolveInfo(String packageName, String componentName) {
        final ResolveInfo ime = createFakeResolveInfo(packageName, componentName);
        ime.serviceInfo.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM;
        return ime;
    }

    private ResolveInfo createFakeResolveInfo(String packageName, String componentName) {
        final ResolveInfo ime = getResolveInfo("com.android.apps.inputmethod.simpleime");
        if (packageName != null) {
            ime.serviceInfo.packageName = packageName;
        }
        if (componentName != null) {
            ime.serviceInfo.name = componentName;
        }
        return ime;
    }

    private ResolveInfo getResolveInfo(String packageName) {
        final int flags = PackageManager.GET_META_DATA
                | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS;
        final List<ResolveInfo> ime = mContext.getPackageManager().queryIntentServices(
                new Intent(InputMethod.SERVICE_INTERFACE).setPackage(packageName),
                PackageManager.ResolveInfoFlags.of(flags));
        assertWithMessage("Loaded IMEs").that(ime.size()).isGreaterThan(0);
        return ime.get(0);
    }
}
