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

package com.android.server.clipboard;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.util.test.LocalServiceKeeperRule;
import com.android.server.LocalServices;
import com.android.server.uri.UriGrantsManagerInternal;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class ClipboardServiceTest {

    private ClipboardService mService;
    private static final int TEST_UID = 10101;

    @Rule
    public LocalServiceKeeperRule mLocalServiceKeeperRule = new LocalServiceKeeperRule();

    @Before
    public void setUp() {
        mLocalServiceKeeperRule.overrideLocalService(UriGrantsManagerInternal.class,
                mock(UriGrantsManagerInternal.class));
        Context context = mock(Context.class);
        mService = new ClipboardService(context);

        LocalServices.removeServiceForTest(ClipboardManagerInternal.class);
    }

    @Test
    public void testNotifyUserAuthorizedClipAccess_suppressesNotification() {
        mService.notifyUserAuthorizedClipAccessInternal(TEST_UID);
        assertTrue(mService.shouldSuppressAccessNotificationForUid(TEST_UID));
    }

    @Test
    public void testNotAuthorized_doesNotSuppress() {
        assertFalse(mService.shouldSuppressAccessNotificationForUid(TEST_UID));
    }
}
