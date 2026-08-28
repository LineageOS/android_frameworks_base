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

package com.android.server.companion.datatransfer.continuity.universalclipboard;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.platform.test.annotations.Presubmit;

import com.android.internal.R;
import com.android.server.companion.datatransfer.continuity.TaskContinuityTest;
import com.android.server.companion.datatransfer.continuity.universalclipboard.messages.UniversalClipboardClipAccessedMessage;

import org.junit.Before;
import org.junit.Test;
import org.mockito.Mock;

import java.util.ArrayList;
import java.util.List;

@Presubmit
public class ToastPresenterTest extends TaskContinuityTest {

    private static final String MOCK_APP_ACCESS_MESSAGE = "Mock App Toast Message";
    private static final String MOCK_USER_ACCESS_MESSAGE = "Mock User Toast Message";
    private static final String MOCK_TRANSFERRED_MESSAGE = "Clip synced to nearby devices";

    @Mock private Resources mMockResources;

    private TestToastPresenter mToastPresenter;

    private static class TestToastPresenter extends ToastPresenter {
        List<String> mShownToasts = new ArrayList<>();

        TestToastPresenter(Context context) {
            super(context);
        }

        @Override
        public void showToast(CharSequence message) {
            mShownToasts.add(message.toString());
        }
    }

    @Before
    public void setUp() throws Exception {
        when(mMockContext.getResources()).thenReturn(mMockResources);
        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        mToastPresenter = new TestToastPresenter(mMockContext);

        when(mMockResources.getString(
                        eq(R.string.universal_clipboard_clip_accessed_by_app_from_remote_devices),
                        any(),
                        any()))
                .thenReturn(MOCK_APP_ACCESS_MESSAGE);
        when(mMockResources.getString(
                        eq(R.string.universal_clipboard_clip_accessed_by_user_from_remote_devices),
                        any()))
                .thenReturn(MOCK_USER_ACCESS_MESSAGE);
        when(mMockResources.getString(
                        eq(R.string.universal_clipboard_transferred_to_nearby_devices)))
                .thenReturn(MOCK_TRANSFERRED_MESSAGE);
    }

    @Test
    public void testShowTransferredToast_onPhoneOrTablet_showsToast() {
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(false);

        mToastPresenter.showTransferredToast();

        assertThat(mToastPresenter.mShownToasts).containsExactly(MOCK_TRANSFERRED_MESSAGE);
    }

    @Test
    public void testShowTransferredToast_onLaptop_doesNotShowToast() {
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(true);

        mToastPresenter.showTransferredToast();

        assertThat(mToastPresenter.mShownToasts).isEmpty();
    }

    @Test
    public void testShowClipAccessedToast_showsToast() {
        UniversalClipboardClipAccessedMessage message =
                new UniversalClipboardClipAccessedMessage.Builder()
                        .setDeviceName("Remote Device")
                        .setAppName("com.example.app")
                        .setTimestamp(System.currentTimeMillis())
                        .setAccessType(android.companion.UniversalClipboardClipAccessedMessage.APP)
                        .build();

        mToastPresenter.showClipAccessedToast(message);

        assertThat(mToastPresenter.mShownToasts).hasSize(1);
        assertThat(mToastPresenter.mShownToasts.getFirst()).isEqualTo(MOCK_APP_ACCESS_MESSAGE);

        UniversalClipboardClipAccessedMessage message2 =
                new UniversalClipboardClipAccessedMessage.Builder()
                        .setDeviceName("Remote Device")
                        .setAppName("com.example.app")
                        .setTimestamp(System.currentTimeMillis())
                        .setAccessType(android.companion.UniversalClipboardClipAccessedMessage.USER)
                        .build();

        mToastPresenter.showClipAccessedToast(message2);

        assertThat(mToastPresenter.mShownToasts).hasSize(2);
        assertThat(mToastPresenter.mShownToasts.getLast()).isEqualTo(MOCK_USER_ACCESS_MESSAGE);
    }
}
