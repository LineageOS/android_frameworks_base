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

package com.android.server.blob;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

import android.app.privatecompute.flags.Flags;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.server.LocalServices;
import com.android.server.privatecompute.PccSandboxManagerInternal;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.quality.Strictness;

@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class BlobMetadataTest {
    private static final String CALLING_PACKAGE = "com.example.calling";

    private static final int PCC_UID_1 = 30001;
    private static final int PCC_UID_2 = 30002;
    private static final int REGULAR_UID = 10001;
    private static final int REGULAR_UID_2 = 10002;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final ExtendedMockitoRule mExtendedMockitoRule = new ExtendedMockitoRule.Builder(this)
            .spyStatic(Process.class)
            .spyStatic(UserHandle.class)
            .spyStatic(LocalServices.class)
            .setStrictness(Strictness.LENIENT)
            .build();

    @Mock private Context mMockContext;
    @Mock private PackageManager mMockPackageManager;
    @Mock private PccSandboxManagerInternal mMockPccSandboxManagerInternal;

    @Before
    public void setUp() {
        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        // Default static Process behaviours
        ExtendedMockito.doReturn(true).when(() -> Process.isApplicationUid(anyInt()));

        ExtendedMockito.doReturn(mMockPccSandboxManagerInternal).when(
                () -> LocalServices.getService(PccSandboxManagerInternal.class));

        // Setup default PCC UIDs
        ExtendedMockito.doReturn(true).when(() -> Process.isPrivateComputeCoreUid(PCC_UID_1));
        ExtendedMockito.doReturn(true).when(() -> Process.isPrivateComputeCoreUid(PCC_UID_2));
        ExtendedMockito.doReturn(false).when(() -> Process.isPrivateComputeCoreUid(REGULAR_UID));
        ExtendedMockito.doReturn(false).when(() -> Process.isPrivateComputeCoreUid(REGULAR_UID_2));
        ExtendedMockito.doReturn(false).when(
                () -> Process.isPrivateComputeCoreUid(Process.SYSTEM_UID));
    }

    // --- Tests for isPccTrustedSystemComponent ---

    @Test
    public void testIsPccTrustedSystemComponent_trusted_returnsTrue() {
        when(mMockPccSandboxManagerInternal.isPccTrustedSystemComponent(REGULAR_UID,
                CALLING_PACKAGE)).thenReturn(true);

        assertThat(BlobMetadata.isPccTrustedSystemComponent(REGULAR_UID, CALLING_PACKAGE)).isTrue();
    }

    @Test
    public void testIsPccTrustedSystemComponent_untrusted_returnsFalse() {
        when(mMockPccSandboxManagerInternal.isPccTrustedSystemComponent(REGULAR_UID,
                CALLING_PACKAGE)).thenReturn(false);

        assertThat(BlobMetadata.isPccTrustedSystemComponent(REGULAR_UID,
                CALLING_PACKAGE)).isFalse();
    }

    @Test
    public void testIsPccTrustedSystemComponent_serviceNull_returnsFalse() {
        ExtendedMockito.doReturn(null).when(
                () -> LocalServices.getService(PccSandboxManagerInternal.class));

        assertThat(BlobMetadata.isPccTrustedSystemComponent(REGULAR_UID,
                CALLING_PACKAGE)).isFalse();
    }

    // --- Tests for isPccSafeAccess ---

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testIsPccSafeAccess_pccToSafe_allowed() {
        // Committer is PCC, caller is safe (passed as true)
        assertThat(BlobMetadata.isPccSafeAccess(PCC_UID_1, REGULAR_UID, true)).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testIsPccSafeAccess_pccToUnsafe_blocked() {
        // Committer is PCC, caller is unsafe (passed as false)
        assertThat(BlobMetadata.isPccSafeAccess(PCC_UID_1, REGULAR_UID, false)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testIsPccSafeAccess_regularToUnsafe_allowed() {
        // Committer is regular (not PCC), caller is unsafe (passed as false)
        // Standard access rules should apply, PCC restrictions should not block.
        assertThat(BlobMetadata.isPccSafeAccess(REGULAR_UID, REGULAR_UID_2, false)).isTrue();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testIsPccSafeAccess_flagDisabled_alwaysAllowed() {
        // Even if committer is PCC and caller is unsafe, if flag is disabled it should be allowed
        assertThat(BlobMetadata.isPccSafeAccess(PCC_UID_1, REGULAR_UID, false)).isTrue();
    }
}
