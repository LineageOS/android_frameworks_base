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

package com.android.server.security.authenticationpolicy.agent;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import org.mockito.Mockito;

import android.annotation.NonNull;
import android.app.KeyguardManager;
import android.app.role.RoleManager;
import android.companion.AssociationInfo;
import android.companion.DeviceId;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningDetails;
import android.content.pm.SigningInfo;
import android.os.Parcel;
import android.os.UserHandle;
import android.security.authenticationpolicy.AuthenticationPolicyManager;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.extensions.ComputerControlSourceDeviceInfo;
import android.security.authenticationpolicy.extensions.CrossDeviceAuthenticationExtensions;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.util.ArraySet;
import android.util.proto.ProtoOutputStream;

import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.CallingPackageProto;
import com.android.server.security.authenticationpolicy.agent.extensions.ProtectedServiceExtensions;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class CrossDeviceAuthenticatedMessageParserTest {

    private static final String TEST_PACKAGE = "com.example.test";
    private static final int TEST_USER_ID = 10;
    private static final UserHandle TEST_USER = UserHandle.of(TEST_USER_ID);

    @Rule public final MockitoRule mockito = MockitoJUnit.rule();

    @Mock private PackageManager mPackageManager;
    @Mock private KeyguardManager mKeyguardManager;

    private Clock mClock;
    private CrossDeviceAuthenticatedMessageParser mParser;

    @Before
    public void setUp() throws Exception {
        mClock = Clock.fixed(Instant.now(), ZoneId.systemDefault());
        mParser = new CrossDeviceAuthenticatedMessageParser(
            mPackageManager, mKeyguardManager, (role, user) -> null, mClock);

        final PackageInfo packageInfo = new PackageInfo();
        packageInfo.signingInfo = new SigningInfo();
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
            .thenReturn(packageInfo);
    }

    private byte[] serializeDeviceState(UUID uuid, UserHandle userHandle, String packageName)
            throws Exception {
        return mParser.serializeDeviceState(uuid, userHandle, packageName, null, List.of());
    }

    @Test
    public void testSerializeAndDeserialize_success() throws Exception {
        when(mKeyguardManager.isDeviceSecure(TEST_USER_ID)).thenReturn(true);
        when(mKeyguardManager.isDeviceLocked(TEST_USER_ID)).thenReturn(false);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(false);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(true);

        final UUID uuid = UUID.randomUUID();
        final byte[] payload = serializeDeviceState(uuid, TEST_USER, TEST_PACKAGE);
        assertThat(payload).isNotNull();

        final CrossDeviceAuthenticationSourceDeviceInfo info =
            mParser.deserialize(payload);
        assertThat(info).isNotNull();
        assertThat(info.getUuid()).isEqualTo(uuid);
        assertThat(info.getPackageName()).isEqualTo(TEST_PACKAGE);
        assertThat(info.isDeviceSecure()).isTrue();
        assertThat(info.isDeviceLocked()).isFalse();
        assertThat(info.isDeviceWatch()).isTrue();
        assertThat(info.isDevicePc()).isFalse();
        assertThat(info.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(info.getTimestamp().toEpochMilli())
            .isEqualTo(Instant.now(mClock).toEpochMilli());
    }

    @Test
    public void testSerializeAndDeserialize_withAliases_success() throws Exception {
        when(mKeyguardManager.isDeviceSecure(TEST_USER_ID)).thenReturn(true);
        when(mKeyguardManager.isDeviceLocked(TEST_USER_ID)).thenReturn(false);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(false);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(true);

        final PackageManager.Property mockProperty = new PackageManager.Property(
                AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_PACKAGES,
                "alias1,alias2",
                TEST_PACKAGE,
                null
        );
        when(mPackageManager.getProperty(
                eq(AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_PACKAGES),
                eq(TEST_PACKAGE)))
            .thenReturn(mockProperty);

        final UUID uuid = UUID.randomUUID();
        final byte[] payload = serializeDeviceState(uuid, TEST_USER, TEST_PACKAGE);
        assertThat(payload).isNotNull();

        final CrossDeviceAuthenticationSourceDeviceInfo info =
            mParser.deserialize(payload);
        assertThat(info).isNotNull();
        assertThat(info.getCallingPackageAliases()).containsExactly("alias1", "alias2");
        assertThat(info.getUserId()).isEqualTo(TEST_USER_ID);
    }

    @Test
    public void testToMessage_mapsCorrectly() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
            new CrossDeviceAuthenticationSourceDeviceInfo.Builder(UUID.randomUUID())
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of())
                .setCallingPackageInForeground(true)
                .setTimestamp(Instant.now(mClock))
                .setDevicePc(false)
                .setDeviceWatch(true)
                .setDeviceAutomotive(false)
                .setDeviceXrPeripheral(false)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .setUserId(TEST_USER_ID)
                .build();

        final DeviceId deviceId = new DeviceId.Builder()
                .setCustomId("test_device")
                .build();
        final CrossDeviceAuthenticatedMessage publicMsg = mParser.toMessage(info, deviceId);
        assertThat(publicMsg).isNotNull();
        assertThat(publicMsg.getCallingPackage().getPackageName()).isEqualTo(TEST_PACKAGE);
        assertThat(publicMsg.isDeviceSecure()).isTrue();
        assertThat(publicMsg.isDeviceLocked()).isFalse();
        assertThat(publicMsg.getTimestamp()).isEqualTo(Instant.now(mClock));
        assertThat(publicMsg.isCallingPackageInForeground()).isTrue();
        assertThat(publicMsg.getSourceDeviceId()).isEqualTo(deviceId);
        assertThat(publicMsg.getCallingPackage().getUser()).isEqualTo(TEST_USER);
    }

    @Test
    public void testSerializeAndDeserialize_withRoles_success() throws Exception {
        when(mKeyguardManager.isDeviceSecure(TEST_USER_ID)).thenReturn(true);
        when(mKeyguardManager.isDeviceLocked(TEST_USER_ID)).thenReturn(false);

        final CrossDeviceAuthenticatedMessageParser parserWithRoles =
                new CrossDeviceAuthenticatedMessageParser(
                        mPackageManager,
                        mKeyguardManager,
                        (role, user) -> RoleManager.ROLE_ASSISTANT.equals(role)
                                ? List.of(TEST_PACKAGE) : List.of(),
                        mClock);

        final UUID uuid = UUID.randomUUID();
        final byte[] payload = parserWithRoles.serializeDeviceState(
                uuid, TEST_USER, TEST_PACKAGE, null, List.of());
        assertThat(payload).isNotNull();

        final CrossDeviceAuthenticationSourceDeviceInfo info = parserWithRoles.deserialize(payload);
        assertThat(info).isNotNull();
        assertThat(info.getRoles()).containsExactly(RoleManager.ROLE_ASSISTANT);
        assertThat(info.getUserId()).isEqualTo(TEST_USER_ID);
    }

    @Test
    public void testToMessage_withRoles_mapsCorrectly() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
            new CrossDeviceAuthenticationSourceDeviceInfo.Builder(UUID.randomUUID())
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of())
                .setRoles(List.of(RoleManager.ROLE_ASSISTANT))
                .setCallingPackageInForeground(true)
                .setTimestamp(Instant.now(mClock))
                .setDevicePc(false)
                .setDeviceWatch(true)
                .setDeviceAutomotive(false)
                .setDeviceXrPeripheral(false)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .setUserId(TEST_USER_ID)
                .build();

        final DeviceId deviceId = new DeviceId.Builder()
                .setCustomId("test_device")
                .build();
        final CrossDeviceAuthenticatedMessage publicMsg = mParser.toMessage(info, deviceId);
        assertThat(publicMsg).isNotNull();
        assertThat(publicMsg.getCallingPackage().getRoles())
                .containsExactly(RoleManager.ROLE_ASSISTANT);
        assertThat(publicMsg.getCallingPackage().getUser()).isEqualTo(TEST_USER);
    }

    @Test
    public void testCallingPackage_parceling_withRoles() {
        final CrossDeviceAuthenticatedMessage.CallingPackage original =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        SigningDetails.UNKNOWN,
                        TEST_USER,
                        Set.of(RoleManager.ROLE_ASSISTANT));

        final Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        final CrossDeviceAuthenticatedMessage.CallingPackage unparceled =
                CrossDeviceAuthenticatedMessage.CallingPackage.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled).isEqualTo(original);
        assertThat(unparceled.getRoles()).containsExactly(RoleManager.ROLE_ASSISTANT);
        assertThat(unparceled.getUser()).isEqualTo(TEST_USER);
    }

    @Test
    public void testCallingPackage_constructorFiltering() {
        final Set<String> roles = new ArraySet<>();
        roles.add(null);
        roles.add("unsupported_role");
        roles.add(RoleManager.ROLE_ASSISTANT);

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        SigningDetails.UNKNOWN,
                        TEST_USER,
                        roles);

        assertThat(callingPackage.getRoles()).containsExactly(RoleManager.ROLE_ASSISTANT);
    }

    @Test
    public void testCallingPackage_defaultConstructor_defaultsToUserNull() {
        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(TEST_PACKAGE);
        assertThat(callingPackage.getUser()).isEqualTo(UserHandle.of(UserHandle.USER_NULL));
    }

    @Test
    public void testDeserialize_corruptedPayload_throwsException() {
        final byte[] corruptedPayload = new byte[]{1, 2, 3, 4};
        CrossDeviceAuthenticationException e = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> mParser.deserialize(corruptedPayload));
        assertThat(e.getErrorCode()).isEqualTo(
                CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED);
    }

    @Test
    public void testSerialize_packageNotFound_successWithEmptySignatures() throws Exception {
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
            .thenThrow(new PackageManager.NameNotFoundException());
        when(mKeyguardManager.isDeviceSecure(TEST_USER_ID)).thenReturn(true);
        when(mKeyguardManager.isDeviceLocked(TEST_USER_ID)).thenReturn(false);

        final UUID uuid = UUID.randomUUID();
        final byte[] payload = serializeDeviceState(uuid, TEST_USER, TEST_PACKAGE);
        assertThat(payload).isNotNull();

        final CrossDeviceAuthenticationSourceDeviceInfo info = mParser.deserialize(payload);
        assertThat(info).isNotNull();
        assertThat(info.getCurrentSignatures()).isEmpty();
    }

    @Test
    public void testSerialize_multipleSignatures_success() throws Exception {
        final Signature sig1 = new Signature(new byte[]{1});
        final Signature sig2 = new Signature(new byte[]{2});
        final PackageInfo packageInfo = new PackageInfo();
        packageInfo.signingInfo = new SigningInfo(
                SigningInfo.VERSION_JAR,
                List.of(sig1, sig2),
                null,
                null);
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
            .thenReturn(packageInfo);
        when(mKeyguardManager.isDeviceSecure(TEST_USER_ID)).thenReturn(true);
        when(mKeyguardManager.isDeviceLocked(TEST_USER_ID)).thenReturn(false);

        final UUID uuid = UUID.randomUUID();
        final byte[] payload = serializeDeviceState(uuid, TEST_USER, TEST_PACKAGE);
        assertThat(payload).isNotNull();

        final CrossDeviceAuthenticationSourceDeviceInfo info = mParser.deserialize(payload);
        assertThat(info).isNotNull();
        assertThat(info.getCurrentSignatures()).containsExactly(sig1, sig2);
    }

    @Test
    public void testSerialize_keyRotation_success() throws Exception {
        final Signature sigOld = new Signature(new byte[]{1});
        final Signature sigNew = new Signature(new byte[]{2});
        final PackageInfo packageInfo = new PackageInfo();
        packageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                List.of(sigNew),
                null,
                List.of(sigOld, sigNew));

        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
            .thenReturn(packageInfo);
        when(mKeyguardManager.isDeviceSecure(TEST_USER_ID)).thenReturn(true);
        when(mKeyguardManager.isDeviceLocked(TEST_USER_ID)).thenReturn(false);

        final UUID uuid = UUID.randomUUID();
        final byte[] payload = serializeDeviceState(uuid, TEST_USER, TEST_PACKAGE);
        assertThat(payload).isNotNull();

        final CrossDeviceAuthenticationSourceDeviceInfo info = mParser.deserialize(payload);
        assertThat(info).isNotNull();
        assertThat(info.getCurrentSignatures()).containsExactly(sigNew);
        assertThat(info.getPastSignatures()).containsExactly(sigOld, sigNew);
        assertThat(info.getSignatureSchemeVersion()).isEqualTo(
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);
    }

    @Test
    public void testCrossDeviceAuthenticatedMessage_parceling() {
        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        SigningDetails.UNKNOWN,
                        TEST_USER,
                        Set.of(RoleManager.ROLE_ASSISTANT));
        final DeviceId deviceId = new DeviceId.Builder()
                .setCustomId("test_device")
                .build();
        final CrossDeviceAuthenticatedMessage original =
                new CrossDeviceAuthenticatedMessage.Builder(deviceId)
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .setTimestamp(Instant.now(mClock).truncatedTo(ChronoUnit.MILLIS))
                        .setCallingPackage(callingPackage)
                        .setCallingPackageInForeground(true)
                        .build();

        final Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        final CrossDeviceAuthenticatedMessage unparceled =
                CrossDeviceAuthenticatedMessage.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled).isEqualTo(original);
        assertThat(unparceled.getSourceDeviceId()).isEqualTo(deviceId);
        assertThat(unparceled.isDeviceSecure()).isTrue();
        assertThat(unparceled.isDeviceLocked()).isFalse();
        assertThat(unparceled.getCallingPackage()).isEqualTo(callingPackage);
        assertThat(unparceled.getCallingPackage().getUser()).isEqualTo(TEST_USER);
        assertThat(unparceled.isCallingPackageInForeground()).isTrue();
        assertThat(unparceled.getTimestamp()).isEqualTo(original.getTimestamp());
    }

    @Test
    public void testCrossDeviceAuthenticationSourceDeviceInfo_parceling() {
        final UUID uuid = UUID.randomUUID();
        final CrossDeviceAuthenticationSourceDeviceInfo original =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(uuid)
                        .setPackageName(TEST_PACKAGE)
                        .setCurrentSignatures(List.of(new Signature(new byte[]{1})))
                        .setPastSignatures(List.of(new Signature(new byte[]{2})))
                        .setSignatureSchemeVersion(
                                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3)
                        .setCallingPackageAliases(List.of("alias1"))
                        .setRoles(List.of(RoleManager.ROLE_ASSISTANT))
                        .setCallingPackageInForeground(true)
                        .setTimestamp(Instant.now(mClock))
                        .setDevicePc(false)
                        .setDeviceWatch(true)
                        .setDeviceAutomotive(false)
                        .setDeviceXrPeripheral(false)
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .setUserId(TEST_USER_ID)
                        .build();

        final Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        final CrossDeviceAuthenticationSourceDeviceInfo unparceled =
                CrossDeviceAuthenticationSourceDeviceInfo.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled.getUuid()).isEqualTo(uuid);
        assertThat(unparceled.getPackageName()).isEqualTo(TEST_PACKAGE);
        assertThat(unparceled.getCurrentSignatures()).containsExactly(new Signature(new byte[]{1}));
        assertThat(unparceled.getPastSignatures()).containsExactly(new Signature(new byte[]{2}));
        assertThat(unparceled.getSignatureSchemeVersion())
                .isEqualTo(SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3);
        assertThat(unparceled.getCallingPackageAliases()).containsExactly("alias1");
        assertThat(unparceled.getRoles()).containsExactly(RoleManager.ROLE_ASSISTANT);
        assertThat(unparceled.isCallingPackageInForeground()).isTrue();
        assertThat(unparceled.getTimestamp())
                .isEqualTo(original.getTimestamp().truncatedTo(ChronoUnit.MILLIS));
        assertThat(unparceled.isDevicePc()).isFalse();
        assertThat(unparceled.isDeviceWatch()).isTrue();
        assertThat(unparceled.isDeviceAutomotive()).isFalse();
        assertThat(unparceled.isDeviceXrPeripheral()).isFalse();
        assertThat(unparceled.isDeviceSecure()).isTrue();
        assertThat(unparceled.isDeviceLocked()).isFalse();
        assertThat(unparceled.getUserId()).isEqualTo(TEST_USER_ID);
    }

    @Test
    public void testBuilder_defaultUserId_isUserNull() {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(UUID.randomUUID())
                        .setPackageName(TEST_PACKAGE)
                        .setTimestamp(Instant.now(mClock))
                        .build();
        assertThat(info.getUserId()).isEqualTo(UserHandle.USER_NULL);
    }

    @Test
    public void testDeserialize_missingUserId_defaultsToUserNull() throws Exception {
        final ProtoOutputStream proto = new ProtoOutputStream();
        final UUID uuid = UUID.randomUUID();
        proto.write(CrossDeviceAuthenticatedMessageProto.UUID,
                CrossDeviceAuthenticationSourceDeviceInfo.getBytesFromUuid(uuid));
        final long callingPackageToken =
                proto.start(CrossDeviceAuthenticatedMessageProto.CALLING_PACKAGE);
        proto.write(CallingPackageProto.PACKAGE_NAME, TEST_PACKAGE);
        proto.end(callingPackageToken);

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                mParser.deserialize(proto.getBytes());
        assertThat(info).isNotNull();
        assertThat(info.getUserId()).isEqualTo(UserHandle.USER_NULL);
    }

    @Test
    public void testSerializeAndDeserialize_userZero_preservesUserZero() throws Exception {
        when(mKeyguardManager.isDeviceSecure(UserHandle.USER_SYSTEM)).thenReturn(true);
        when(mKeyguardManager.isDeviceLocked(UserHandle.USER_SYSTEM)).thenReturn(false);

        final UUID uuid = UUID.randomUUID();
        final byte[] payload = serializeDeviceState(uuid, UserHandle.SYSTEM, TEST_PACKAGE);
        assertThat(payload).isNotNull();

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                mParser.deserialize(payload);
        assertThat(info).isNotNull();
        assertThat(info.getUserId()).isEqualTo(UserHandle.USER_SYSTEM);
    }

    @Test
    public void testSerializeSimulatedDeviceState_userZero_preservesUserZero() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo sourceInfo =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(UUID.randomUUID())
                        .setPackageName(TEST_PACKAGE)
                        .setUserId(UserHandle.USER_SYSTEM)
                        .setTimestamp(Instant.now(mClock))
                        .build();

        final byte[] payload = mParser.serializeSimulatedDeviceState(sourceInfo);
        final CrossDeviceAuthenticationSourceDeviceInfo deserialized =
                mParser.deserialize(payload);
        assertThat(deserialized.getUserId()).isEqualTo(UserHandle.USER_SYSTEM);
    }

    @Test
    public void testSerializeSimulatedDeviceState_userNull_preservesUserNull() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo sourceInfo =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(UUID.randomUUID())
                        .setPackageName(TEST_PACKAGE)
                        .setUserId(UserHandle.USER_NULL)
                        .setTimestamp(Instant.now(mClock))
                        .build();

        final byte[] payload = mParser.serializeSimulatedDeviceState(sourceInfo);
        final CrossDeviceAuthenticationSourceDeviceInfo deserialized =
                mParser.deserialize(payload);
        assertThat(deserialized.getUserId()).isEqualTo(UserHandle.USER_NULL);
    }

    @Test
    public void testSerializeAndDeserialize_withComputerControlExtension_allowed()
            throws Exception {
        final AssociationInfo associationInfo = new AssociationInfo.Builder(
                123, TEST_USER_ID, TEST_PACKAGE).setDisplayName("test-device").build();
        final ProtectedServiceExtensions extension = new ProtectedServiceExtensions() {
            @Override
            public void onInit(@NonNull Context context) {}

            @Override
            public void evaluate(
                    @NonNull ProtoOutputStream proto,
                    @NonNull AssociationInfo assoc,
                    @NonNull UserHandle user,
                    @NonNull String pkg) {
                final long token = proto.start(CrossDeviceAuthenticatedMessageProto
                        .ProtectedServiceExtensionsProto.COMPUTER_CONTROL);
                proto.write(CrossDeviceAuthenticatedMessageProto.ComputerControlExtensionProto
                        .ALLOWS_COMPUTER_CONTROL, true);
                proto.end(token);
            }

            @Override
            public boolean isRequired(@NonNull CrossDeviceAuthenticationExtensions extensions) {
                return false;
            }

            @Override
            public void verify(@NonNull CrossDeviceAuthenticationSourceDeviceInfo payload) {}
        };

        final UUID uuid = UUID.randomUUID();
        final byte[] payload = mParser.serializeDeviceState(
                uuid, TEST_USER, TEST_PACKAGE, associationInfo, List.of(extension));
        assertThat(payload).isNotNull();

        final CrossDeviceAuthenticationSourceDeviceInfo deserialized =
                mParser.deserialize(payload);
        assertThat(deserialized.getProtectedServiceExtensions()).isNotNull();
        final ComputerControlSourceDeviceInfo ccExt1 =
                deserialized.getProtectedServiceExtensions().getComputerControlSourceDeviceInfo();
        assertThat(ccExt1).isNotNull();
        assertThat(ccExt1.allowsComputerControl()).isTrue();
        assertThat(ccExt1.getErrorMessage()).isNull();
    }

    @Test
    public void testSerializeAndDeserialize_withComputerControlExtension_notAllowedWithError()
            throws Exception {
        final AssociationInfo associationInfo = new AssociationInfo.Builder(
                123, TEST_USER_ID, TEST_PACKAGE).setDisplayName("test-device").build();
        final ProtectedServiceExtensions extension = new ProtectedServiceExtensions() {
            @Override
            public void onInit(@NonNull Context context) {}

            @Override
            public void evaluate(
                    @NonNull ProtoOutputStream proto,
                    @NonNull AssociationInfo assoc,
                    @NonNull UserHandle user,
                    @NonNull String pkg) {
                final long token = proto.start(CrossDeviceAuthenticatedMessageProto
                        .ProtectedServiceExtensionsProto.COMPUTER_CONTROL);
                proto.write(CrossDeviceAuthenticatedMessageProto.ComputerControlExtensionProto
                        .ALLOWS_COMPUTER_CONTROL, false);
                proto.write(CrossDeviceAuthenticatedMessageProto.ComputerControlExtensionProto
                        .ERROR_MESSAGE, "Custom failure reason");
                proto.end(token);
            }

            @Override
            public boolean isRequired(@NonNull CrossDeviceAuthenticationExtensions extensions) {
                return false;
            }

            @Override
            public void verify(@NonNull CrossDeviceAuthenticationSourceDeviceInfo payload) {}
        };

        final UUID uuid = UUID.randomUUID();
        final byte[] payload = mParser.serializeDeviceState(
                uuid, TEST_USER, TEST_PACKAGE, associationInfo, List.of(extension));
        assertThat(payload).isNotNull();

        final CrossDeviceAuthenticationSourceDeviceInfo deserialized =
                mParser.deserialize(payload);
        assertThat(deserialized.getProtectedServiceExtensions()).isNotNull();
        final ComputerControlSourceDeviceInfo ccExt2 =
                deserialized.getProtectedServiceExtensions().getComputerControlSourceDeviceInfo();
        assertThat(ccExt2).isNotNull();
        assertThat(ccExt2.allowsComputerControl()).isFalse();
        assertThat(ccExt2.getErrorMessage()).isEqualTo("Custom failure reason");
    }

    @Test
    public void testCrossDeviceAuthenticationSourceDeviceInfo_parcelable_withExtensionsError() {
        final UUID uuid = UUID.randomUUID();
        final ComputerControlSourceDeviceInfo ccExt =
                new ComputerControlSourceDeviceInfo.Builder()
                        .setErrorMessage("Error detail")
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions extensions =
                new CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions.Builder()
                        .setComputerControlSourceDeviceInfo(ccExt)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo original =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(uuid)
                        .setPackageName(TEST_PACKAGE)
                        .setTimestamp(Instant.now(mClock))
                        .setProtectedServiceExtensions(extensions)
                        .build();

        final Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        final CrossDeviceAuthenticationSourceDeviceInfo unparceled =
                CrossDeviceAuthenticationSourceDeviceInfo.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled.getProtectedServiceExtensions()).isNotNull();
        final ComputerControlSourceDeviceInfo unparceledCcExt =
                unparceled.getProtectedServiceExtensions().getComputerControlSourceDeviceInfo();
        assertThat(unparceledCcExt).isNotNull();
        assertThat(unparceledCcExt.allowsComputerControl()).isFalse();
        assertThat(unparceledCcExt.getErrorMessage()).isEqualTo("Error detail");
    }

    @Test
    public void testCrossDeviceAuthenticationSourceDeviceInfo_parcelable_withExtensionsAllowed() {
        final UUID uuid = UUID.randomUUID();
        final ComputerControlSourceDeviceInfo ccExt =
                new ComputerControlSourceDeviceInfo.Builder()
                        .setAllowsComputerControl(true)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions extensions =
                new CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions.Builder()
                        .setComputerControlSourceDeviceInfo(ccExt)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo original =
                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(uuid)
                        .setPackageName(TEST_PACKAGE)
                        .setTimestamp(Instant.now(mClock))
                        .setProtectedServiceExtensions(extensions)
                        .build();

        final Parcel parcel = Parcel.obtain();
        original.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        final CrossDeviceAuthenticationSourceDeviceInfo unparceled =
                CrossDeviceAuthenticationSourceDeviceInfo.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertThat(unparceled.getProtectedServiceExtensions()).isNotNull();
        final ComputerControlSourceDeviceInfo unparceledCcExt =
                unparceled.getProtectedServiceExtensions().getComputerControlSourceDeviceInfo();
        assertThat(unparceledCcExt).isNotNull();
        assertThat(unparceledCcExt.allowsComputerControl()).isTrue();
        assertThat(unparceledCcExt.getErrorMessage()).isNull();
    }

    @Test
    public void testDeserialize_missingProtectedServiceExtensions_returnsNullExtensions()
            throws Exception {
        final ProtoOutputStream proto = new ProtoOutputStream();
        final UUID uuid = UUID.randomUUID();
        proto.write(CrossDeviceAuthenticatedMessageProto.UUID,
                CrossDeviceAuthenticationSourceDeviceInfo.getBytesFromUuid(uuid));
        final long callingPackageToken =
                proto.start(CrossDeviceAuthenticatedMessageProto.CALLING_PACKAGE);
        proto.write(CallingPackageProto.PACKAGE_NAME, TEST_PACKAGE);
        proto.end(callingPackageToken);

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                mParser.deserialize(proto.getBytes());
        assertThat(info).isNotNull();
        assertThat(info.getProtectedServiceExtensions()).isNull();
    }
}
