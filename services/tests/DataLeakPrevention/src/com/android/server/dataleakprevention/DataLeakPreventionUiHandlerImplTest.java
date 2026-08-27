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

package com.android.server.dataleakprevention;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.admin.dataleakprevention.AppDestinationMatcher;
import android.app.admin.dataleakprevention.AppMatcher;
import android.app.admin.dataleakprevention.AppSourceMatcher;
import android.app.admin.dataleakprevention.DataLeakPreventionRule;
import android.app.admin.dataleakprevention.DestinationMatcher;
import android.app.admin.dataleakprevention.SourceMatcher;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.UserHandle;
import android.platform.test.annotations.Presubmit;
import android.service.dataleakprevention.DataLeakPreventionConstants;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

/** Tests for {@link DataLeakPreventionUiHandlerImpl}. */
@RunWith(AndroidJUnit4.class)
@Presubmit
public class DataLeakPreventionUiHandlerImplTest {

    private static final int SOURCE_USER_ID = 10;
    private static final int TARGET_USER_ID = 11;
    private static final String SOURCE_PACKAGE = "com.example.source";
    private static final String TARGET_PACKAGE = "com.example.target";

    @Mock private Context mContext;
    @Mock private PackageManager mPackageManager;
    @Mock private DataLeakPreventionRule mRule;
    @Mock private SourceMatcher mSourceMatcher;
    @Mock private DestinationMatcher mDestinationMatcher;

    private DataLeakPreventionUiHandlerImpl mUiHandler;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        when(mRule.getSourceMatcher()).thenReturn(mSourceMatcher);
        when(mRule.getDestinationMatcher()).thenReturn(mDestinationMatcher);

        when(mContext.getPackageManager()).thenReturn(mPackageManager);

        // Setup default mock app package labels
        ApplicationInfo sourceAppInfo = new ApplicationInfo();
        sourceAppInfo.packageName = SOURCE_PACKAGE;
        when(mPackageManager.getApplicationInfoAsUser(
                        eq(SOURCE_PACKAGE), anyInt(), eq(SOURCE_USER_ID)))
                .thenReturn(sourceAppInfo);
        when(mPackageManager.getApplicationLabel(sourceAppInfo)).thenReturn("SourceAppLabel");

        ApplicationInfo targetAppInfo = new ApplicationInfo();
        targetAppInfo.packageName = TARGET_PACKAGE;
        when(mPackageManager.getApplicationInfoAsUser(
                        eq(TARGET_PACKAGE), anyInt(), eq(TARGET_USER_ID)))
                .thenReturn(targetAppInfo);
        when(mPackageManager.getApplicationLabel(targetAppInfo)).thenReturn("TargetAppLabel");

        // Mock DLP Package as system app to allow dialog launch
        ApplicationInfo dlpAppInfo = new ApplicationInfo();
        dlpAppInfo.flags |= ApplicationInfo.FLAG_SYSTEM;
        when(mPackageManager.getApplicationInfoAsUser(
                        eq(DataLeakPreventionUiHandlerImpl.DLP_PACKAGE_NAME),
                        anyInt(),
                        eq(SOURCE_USER_ID)))
                .thenReturn(dlpAppInfo);

        mUiHandler = new DataLeakPreventionUiHandlerImpl(mContext);
    }

    @Test
    public void testShowClipboardBlockDialog_bothSourceAndDestMatchAll_generatesCorrectMainContent()
            throws Exception {
        // AppMatchers with empty/null packages match all
        AppSourceMatcher srcMatcher = new AppSourceMatcher(new AppMatcher(List.of()));
        AppDestinationMatcher destMatcher =
                new AppDestinationMatcher(new int[0], new AppMatcher(List.of()));
        when(mRule.getSourceMatcher()).thenReturn(srcMatcher);
        when(mRule.getDestinationMatcher()).thenReturn(destMatcher);

        mUiHandler.showClipboardBlockDialog(
                SOURCE_PACKAGE, SOURCE_USER_ID, TARGET_PACKAGE, TARGET_USER_ID, mRule);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext)
                .startActivityAsUser(intentCaptor.capture(), eq(UserHandle.of(SOURCE_USER_ID)));

        Intent intent = intentCaptor.getValue();
        String mainContent =
                intent.getStringExtra(DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_MAIN_CONTENT);
        assertThat(mainContent)
                .isEqualTo(
                        "Your IT admin doesn't allow copying to protect your organization's data");
    }

    @Test
    public void testShowClipboardBlockDialog_sourceMatchesAll_generatesCorrectMainContent()
            throws Exception {
        AppSourceMatcher srcMatcher = new AppSourceMatcher(new AppMatcher(List.of()));
        AppDestinationMatcher destMatcher =
                new AppDestinationMatcher(new int[0], new AppMatcher(List.of(TARGET_PACKAGE)));
        when(mRule.getSourceMatcher()).thenReturn(srcMatcher);
        when(mRule.getDestinationMatcher()).thenReturn(destMatcher);

        mUiHandler.showClipboardBlockDialog(
                SOURCE_PACKAGE, SOURCE_USER_ID, TARGET_PACKAGE, TARGET_USER_ID, mRule);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext)
                .startActivityAsUser(intentCaptor.capture(), eq(UserHandle.of(SOURCE_USER_ID)));

        Intent intent = intentCaptor.getValue();
        String mainContent =
                intent.getStringExtra(DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_MAIN_CONTENT);
        assertThat(mainContent)
                .isEqualTo(
                        "Your IT admin doesn't allow pasting to TargetAppLabel to protect your"
                                + " organization's data");
    }

    @Test
    public void testShowClipboardBlockDialog_destMatchesAll_generatesCorrectMainContent()
            throws Exception {
        AppSourceMatcher srcMatcher = new AppSourceMatcher(new AppMatcher(List.of(SOURCE_PACKAGE)));
        AppDestinationMatcher destMatcher =
                new AppDestinationMatcher(new int[0], new AppMatcher(List.of()));
        when(mRule.getSourceMatcher()).thenReturn(srcMatcher);
        when(mRule.getDestinationMatcher()).thenReturn(destMatcher);

        mUiHandler.showClipboardBlockDialog(
                SOURCE_PACKAGE, SOURCE_USER_ID, TARGET_PACKAGE, TARGET_USER_ID, mRule);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext)
                .startActivityAsUser(intentCaptor.capture(), eq(UserHandle.of(SOURCE_USER_ID)));

        Intent intent = intentCaptor.getValue();
        String mainContent =
                intent.getStringExtra(DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_MAIN_CONTENT);
        assertThat(mainContent)
                .isEqualTo(
                        "Your IT admin doesn't allow copying from SourceAppLabel to protect your"
                                + " organization's data");
    }

    @Test
    public void testShowClipboardBlockDialog_specificSourceAndDest_generatesCorrectMainContent()
            throws Exception {
        AppSourceMatcher srcMatcher = new AppSourceMatcher(new AppMatcher(List.of(SOURCE_PACKAGE)));
        AppDestinationMatcher destMatcher =
                new AppDestinationMatcher(new int[0], new AppMatcher(List.of(TARGET_PACKAGE)));
        when(mRule.getSourceMatcher()).thenReturn(srcMatcher);
        when(mRule.getDestinationMatcher()).thenReturn(destMatcher);

        mUiHandler.showClipboardBlockDialog(
                SOURCE_PACKAGE, SOURCE_USER_ID, TARGET_PACKAGE, TARGET_USER_ID, mRule);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mContext)
                .startActivityAsUser(intentCaptor.capture(), eq(UserHandle.of(SOURCE_USER_ID)));

        Intent intent = intentCaptor.getValue();
        String mainContent =
                intent.getStringExtra(DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_MAIN_CONTENT);
        assertThat(mainContent)
                .isEqualTo(
                        "Your IT admin doesn't allow copying and pasting from SourceAppLabel to"
                                + " TargetAppLabel to protect your organization's data");
    }

    @Test
    public void testIsDlpPackageSystemApp_isSystemApp_returnsTrue() throws Exception {
        ApplicationInfo dlpAppInfo = new ApplicationInfo();
        dlpAppInfo.flags |= ApplicationInfo.FLAG_SYSTEM;
        when(mPackageManager.getApplicationInfoAsUser(
                        eq(DataLeakPreventionUiHandlerImpl.DLP_PACKAGE_NAME),
                        anyInt(),
                        eq(SOURCE_USER_ID)))
                .thenReturn(dlpAppInfo);

        boolean isSystem = mUiHandler.isDlpPackageSystemApp(SOURCE_USER_ID);
        assertThat(isSystem).isTrue();
    }

    @Test
    public void testIsDlpPackageSystemApp_isNotSystemApp_returnsFalse() throws Exception {
        ApplicationInfo dlpAppInfo = new ApplicationInfo();
        dlpAppInfo.flags &= ~ApplicationInfo.FLAG_SYSTEM; // Force non-system
        when(mPackageManager.getApplicationInfoAsUser(
                        eq(DataLeakPreventionUiHandlerImpl.DLP_PACKAGE_NAME),
                        anyInt(),
                        eq(SOURCE_USER_ID)))
                .thenReturn(dlpAppInfo);

        boolean isSystem = mUiHandler.isDlpPackageSystemApp(SOURCE_USER_ID);
        assertThat(isSystem).isFalse();
    }

    @Test
    public void testIsDlpPackageSystemApp_nameNotFound_returnsFalse() throws Exception {
        when(mPackageManager.getApplicationInfoAsUser(
                        eq(DataLeakPreventionUiHandlerImpl.DLP_PACKAGE_NAME),
                        anyInt(),
                        eq(SOURCE_USER_ID)))
                .thenThrow(new PackageManager.NameNotFoundException());

        boolean isSystem = mUiHandler.isDlpPackageSystemApp(SOURCE_USER_ID);
        assertThat(isSystem).isFalse();
    }

    @Test
    public void testMatchesAllSource_withAppSourceMatcherMatchingAll_returnsTrue() {
        AppSourceMatcher srcMatcher = new AppSourceMatcher(new AppMatcher(List.of()));
        when(mRule.getSourceMatcher()).thenReturn(srcMatcher);

        boolean matchesAll = DataLeakPreventionUiHandlerImpl.matchesAllSource(mRule);
        assertThat(matchesAll).isTrue();
    }

    @Test
    public void testMatchesAllSource_withAppSourceMatcherSpecificApp_returnsFalse() {
        AppSourceMatcher srcMatcher = new AppSourceMatcher(new AppMatcher(List.of(SOURCE_PACKAGE)));
        when(mRule.getSourceMatcher()).thenReturn(srcMatcher);

        boolean matchesAll = DataLeakPreventionUiHandlerImpl.matchesAllSource(mRule);
        assertThat(matchesAll).isFalse();
    }

    @Test
    public void testMatchesAllDestination_withAppDestinationMatcherMatchingAll_returnsTrue() {
        AppDestinationMatcher destMatcher =
                new AppDestinationMatcher(new int[0], new AppMatcher(List.of()));
        when(mRule.getDestinationMatcher()).thenReturn(destMatcher);

        boolean matchesAll = DataLeakPreventionUiHandlerImpl.matchesAllDestination(mRule);
        assertThat(matchesAll).isTrue();
    }

    @Test
    public void testMatchesAllDestination_withAppDestinationMatcherSpecificApp_returnsFalse() {
        AppDestinationMatcher destMatcher =
                new AppDestinationMatcher(new int[0], new AppMatcher(List.of(TARGET_PACKAGE)));
        when(mRule.getDestinationMatcher()).thenReturn(destMatcher);

        boolean matchesAll = DataLeakPreventionUiHandlerImpl.matchesAllDestination(mRule);
        assertThat(matchesAll).isFalse();
    }

    @Test
    public void testGetAppLabel_packageNotFound_returnsDefaultLabel() throws Exception {
        when(mPackageManager.getApplicationInfoAsUser(eq("non.existent.pkg"), anyInt(), anyInt()))
                .thenThrow(new PackageManager.NameNotFoundException());

        String resolvedLabel =
                mUiHandler.getAppLabel("non.existent.pkg", SOURCE_USER_ID, "Default Fallback Name");

        assertThat(resolvedLabel).isEqualTo("Default Fallback Name");
    }

    @Test
    public void testStartActivityAsUser_safeWithClearCallingIdentity() {
        Intent intent = new Intent("test.action");

        mUiHandler.startActivityAsUser(intent, SOURCE_USER_ID);

        verify(mContext).startActivityAsUser(eq(intent), eq(UserHandle.of(SOURCE_USER_ID)));
    }
}
