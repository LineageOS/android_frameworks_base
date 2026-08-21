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

package com.android.server.security.authenticationpolicy.agent.extensions;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceId;
import android.content.Context;
import android.os.UserHandle;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.extensions.ComputerControlSourceDeviceInfo;
import android.security.authenticationpolicy.extensions.CrossDeviceAuthenticationExtensions;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.testing.AndroidTestingRunner;

import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.companion.virtual.ComputerControlPeripheralManagerInternal;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.ComputerControlExtensionProto;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.ProtectedServiceExtensionsProto;
import com.android.server.security.authenticationpolicy.agent.extensions.impl.ComputerControlExtension;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.ByteArrayOutputStream;
import java.util.UUID;

@SmallTest
@RunWith(AndroidTestingRunner.class)
public class ComputerControlExtensionTest {

    private static final int USER_ID = 10;
    private static final int ASSOCIATION_ID = 123;
    private static final String TEST_PACKAGE = "com.example.app";
    private static final DeviceId TEST_DEVICE_ID =
            new DeviceId.Builder().setCustomId("123").build();

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Mock
    private Context mMockContext;
    @Mock
    private ComputerControlPeripheralManagerInternal mComputerControlPeripheralManager;

    private AssociationInfo mAssociationInfo;
    private ComputerControlExtension mExtension;

    @Before
    public void setUp() {
        LocalServices.removeServiceForTest(ComputerControlPeripheralManagerInternal.class);
        LocalServices.addService(
                ComputerControlPeripheralManagerInternal.class, mComputerControlPeripheralManager);

        mAssociationInfo = new AssociationInfo.Builder(ASSOCIATION_ID, USER_ID, TEST_PACKAGE)
                .setDisplayName("test-device")
                .setTrusted(true)
                .setTrustTypes(new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION})
                .setDeviceId(TEST_DEVICE_ID)
                .build();

        mExtension = new ComputerControlExtension();
        mExtension.onInit(mMockContext);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(ComputerControlPeripheralManagerInternal.class);
    }

    private static class ParsedExtensionResult {
        boolean mAllowsComputerControl = false;
        String mErrorMessage = null;
    }

    private ParsedExtensionResult evaluateAndParse(
            ComputerControlExtension extension,
            AssociationInfo associationInfo,
            UserHandle user,
            String requestingPackageName) throws Exception {
        final ByteArrayOutputStream baos = new ByteArrayOutputStream();
        final ProtoOutputStream proto = new ProtoOutputStream(baos);
        extension.evaluate(proto, associationInfo, user, requestingPackageName);
        proto.flush();

        final ProtoInputStream in = new ProtoInputStream(baos.toByteArray());
        final ParsedExtensionResult result = new ParsedExtensionResult();
        while (in.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            switch (in.getFieldNumber()) {
                case (int) ProtectedServiceExtensionsProto.COMPUTER_CONTROL:
                    final long ccToken = in.start(ProtectedServiceExtensionsProto.COMPUTER_CONTROL);
                    while (in.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
                        switch (in.getFieldNumber()) {
                            case (int) ComputerControlExtensionProto.ALLOWS_COMPUTER_CONTROL:
                                result.mAllowsComputerControl = in.readBoolean(
                                        ComputerControlExtensionProto.ALLOWS_COMPUTER_CONTROL);
                                break;
                            case (int) ComputerControlExtensionProto.ERROR_MESSAGE:
                                result.mErrorMessage = in.readString(
                                        ComputerControlExtensionProto.ERROR_MESSAGE);
                                break;
                        }
                    }
                    in.end(ccToken);
                    break;
            }
        }
        return result;
    }

    @Test
    public void testEvaluate_hasNotification_returnsAllowed() throws Exception {
        when(mComputerControlPeripheralManager.hasComputerControlPeripheralNotification(
                eq(TEST_PACKAGE), eq(USER_ID), eq(ASSOCIATION_ID))).thenReturn(true);

        final ParsedExtensionResult result = evaluateAndParse(
                mExtension, mAssociationInfo, UserHandle.of(USER_ID), TEST_PACKAGE);

        assertThat(result.mAllowsComputerControl).isTrue();
        assertThat(result.mErrorMessage).isNull();
    }

    @Test
    public void testEvaluate_noNotification_returnsNotAllowed() throws Exception {
        when(mComputerControlPeripheralManager.hasComputerControlPeripheralNotification(
                eq(TEST_PACKAGE), eq(USER_ID), eq(ASSOCIATION_ID))).thenReturn(false);

        final ParsedExtensionResult result = evaluateAndParse(
                mExtension, mAssociationInfo, UserHandle.of(USER_ID), TEST_PACKAGE);

        assertThat(result.mAllowsComputerControl).isFalse();
        assertThat(result.mErrorMessage).isNotEmpty();
    }

    @Test
    public void testEvaluate_nullPeripheralManager_returnsNotAllowed() throws Exception {
        LocalServices.removeServiceForTest(ComputerControlPeripheralManagerInternal.class);
        final ComputerControlExtension extensionWithoutManager = new ComputerControlExtension();
        extensionWithoutManager.onInit(mMockContext);

        final ParsedExtensionResult result = evaluateAndParse(
                extensionWithoutManager, mAssociationInfo, UserHandle.of(USER_ID), TEST_PACKAGE);

        assertThat(result.mAllowsComputerControl).isFalse();
        assertThat(result.mErrorMessage).isNotEmpty();
    }

    @Test
    public void testIsRequired_requiresComputerControlTrue_returnsTrue() {
        final CrossDeviceAuthenticationExtensions extensions =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(true)
                        .build();

        assertThat(mExtension.isRequired(extensions)).isTrue();
    }

    @Test
    public void testIsRequired_requiresComputerControlFalse_returnsFalse() {
        final CrossDeviceAuthenticationExtensions extensions =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(false)
                        .build();

        assertThat(mExtension.isRequired(extensions)).isFalse();
    }

    @Test
    public void testVerify_allowsComputerControlTrue_success() throws Exception {
        final ComputerControlSourceDeviceInfo ccExt =
                new ComputerControlSourceDeviceInfo.Builder()
                        .setAllowsComputerControl(true)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions extensions =
                new CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions.Builder()
                        .setComputerControlSourceDeviceInfo(ccExt)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo payload =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(UUID.randomUUID())
                        .setProtectedServiceExtensions(extensions)
                        .build();

        mExtension.verify(payload);
    }

    @Test
    public void testVerify_allowsComputerControlFalse_throwsUnauthorizedWithErrorMessage() {
        final ComputerControlSourceDeviceInfo ccExt =
                new ComputerControlSourceDeviceInfo.Builder()
                        .setErrorMessage("Custom error message")
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions extensions =
                new CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions.Builder()
                        .setComputerControlSourceDeviceInfo(ccExt)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo payload =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(UUID.randomUUID())
                        .setProtectedServiceExtensions(extensions)
                        .build();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> mExtension.verify(payload));

        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED);
        assertThat(exception.getMessage()).contains("Custom error message");
    }

    @Test
    public void testVerify_nullProtectedServiceExtensions_throwsUnauthorizedWithDefaultError() {
        final CrossDeviceAuthenticationSourceDeviceInfo payload =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(UUID.randomUUID())
                        .build();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> mExtension.verify(payload));

        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED);
        assertThat(exception.getMessage())
                .contains("Computer Control is unavailable or threw an unexpected error");
    }

    @Test
    public void testOnInit_initializesFromLocalServices() throws Exception {
        when(mComputerControlPeripheralManager.hasComputerControlPeripheralNotification(
                eq(TEST_PACKAGE), eq(USER_ID), eq(ASSOCIATION_ID))).thenReturn(true);

        final ComputerControlExtension extension = new ComputerControlExtension();
        extension.onInit(mMockContext);

        final ParsedExtensionResult result = evaluateAndParse(
                extension, mAssociationInfo, UserHandle.of(USER_ID), TEST_PACKAGE);

        assertThat(result.mAllowsComputerControl).isTrue();
        verify(mComputerControlPeripheralManager).hasComputerControlPeripheralNotification(
                eq(TEST_PACKAGE), eq(USER_ID), eq(ASSOCIATION_ID));
    }
}
