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

package com.android.server.backup;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

import android.os.UserHandle;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.grammaticalinflection.GrammaticalInflectionManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.nio.charset.StandardCharsets;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class SystemGrammaticalGenderBackupHelperTest {

    private static final String KEY_SYSTEM_GENDER = "system_gender";
    private static final String KEY_INVALID = "invalid_key";
    private static final int USER_ID = UserHandle.USER_SYSTEM;
    private static final byte[] FAKE_PAYLOAD = "test_payload".getBytes(StandardCharsets.UTF_8);
    private MockitoSession mMockingSession;

    @Mock
    private GrammaticalInflectionManagerInternal mGrammaticalInflectionManagerInternal;

    private SystemGrammaticalGenderBackupHelper mBackupHelper;

    @Before
    public void setUp() {
        mMockingSession = mockitoSession()
                .initMocks(this)
                .strictness(Strictness.LENIENT)
                .mockStatic(LocalServices.class)
                .startMocking();

        doReturn(mGrammaticalInflectionManagerInternal)
                .when(() -> LocalServices.getService(GrammaticalInflectionManagerInternal.class));
        mBackupHelper = new SystemGrammaticalGenderBackupHelper(USER_ID);
    }

    @After
    public void tearDown() {
        mMockingSession.finishMocking();
    }

    @Test
    public void getBackupPayload_invalidKey_returnsNull() {
        assertNull(mBackupHelper.getBackupPayload(KEY_INVALID));

        verify(mGrammaticalInflectionManagerInternal, never())
                .getSystemBackupPayload(anyInt(), any());
    }

    @Test
    public void getBackupPayload_managerInternalNull_returnsNull() {
        doReturn(null).when(() ->
            LocalServices.getService(GrammaticalInflectionManagerInternal.class));
        SystemGrammaticalGenderBackupHelper helper =
            new SystemGrammaticalGenderBackupHelper(USER_ID);

        assertNull(helper.getBackupPayload(KEY_SYSTEM_GENDER));
    }

    @Test
    public void getBackupPayload_returnsPayloadFromInternalManager() {
        when(mGrammaticalInflectionManagerInternal.getSystemBackupPayload(anyInt(), any()))
                .thenReturn(FAKE_PAYLOAD);

        byte[] payload = mBackupHelper.getBackupPayload(KEY_SYSTEM_GENDER);

        assertThat(payload).isEqualTo(FAKE_PAYLOAD);
        verify(mGrammaticalInflectionManagerInternal)
                .getSystemBackupPayload(USER_ID, mBackupHelper.getLogger());
    }

    @Test
    public void applyRestoredPayload_invalidKey_doesNothing() {
        mBackupHelper.applyRestoredPayload(KEY_INVALID, FAKE_PAYLOAD);

        verify(mGrammaticalInflectionManagerInternal, never())
                .applyRestoredSystemPayload(any(), anyInt(), any());
    }

    @Test
    public void applyRestoredPayload_managerInternalNull_doesNothing() {
        doReturn(null).when(() ->
            LocalServices.getService(GrammaticalInflectionManagerInternal.class));
        SystemGrammaticalGenderBackupHelper helper =
            new SystemGrammaticalGenderBackupHelper(USER_ID);

        helper.applyRestoredPayload(KEY_SYSTEM_GENDER, FAKE_PAYLOAD);
    }

    @Test
    public void applyRestoredPayload_triggersInternalManagerRestore() {
        mBackupHelper.applyRestoredPayload(KEY_SYSTEM_GENDER, FAKE_PAYLOAD);

        verify(mGrammaticalInflectionManagerInternal)
                .applyRestoredSystemPayload(FAKE_PAYLOAD, USER_ID, mBackupHelper.getLogger());
    }
}
