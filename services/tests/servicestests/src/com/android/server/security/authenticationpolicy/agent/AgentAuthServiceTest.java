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
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.KeyguardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.content.pm.SigningDetails;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import com.android.server.locksettings.recoverablekeystore.TestData;
import android.hardware.biometrics.BiometricManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.ParcelUuid;
import android.os.RemoteException;
import android.os.UserHandle;
import android.security.authenticationpolicy.AuthenticationPolicyManager;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.extensions.ComputerControlSourceDeviceInfo;
import android.security.authenticationpolicy.extensions.CrossDeviceAuthenticationExtensions;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.security.authenticationpolicy.ICreateCrossDeviceAuthenticationCallback;
import android.security.authenticationpolicy.IParseCrossDeviceAuthenticationCallback;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceId;
import android.companion.ICompanionDeviceManager;
import android.companion.IOnAssociationsChangedListener;
import android.companion.IOnMessageReceivedListener;
import android.companion.IOnTransportsChangedListener;
import android.provider.Settings;
import android.test.mock.MockContentResolver;
import android.testing.TestableLooper;
import com.android.server.LocalServices;
import com.android.server.locksettings.LockSettingsInternal;
import com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsInternal;
import com.android.server.security.authenticationpolicy.agent.AgentSessionMap.Key;
import com.android.server.security.authenticationpolicy.agent.extensions.ProtectedServiceExtensions;
import com.android.server.security.authenticationpolicy.agent.extensions.impl.ComputerControlExtension;

import static android.hardware.biometrics.Flags.FLAG_AGENT_AUTH_XDEVICE_TOKEN_NO_CC_CHECKS;

import java.nio.ByteBuffer;
import java.util.UUID;

import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import androidx.test.filters.SmallTest;
import org.junit.After;
import org.mockito.ArgumentCaptor;
import android.testing.AndroidTestingRunner;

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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@SmallTest
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper
public class AgentAuthServiceTest {

    private static final String TEST_PACKAGE = "com.example.test";
    private static final long TIMEOUT_MS = 1000L;
    private static final int USER_ID = 10;
    private static final Signature TEST_SIGNATURE;
    private static final Signature TEST_SIGNATURE_2;
    static {
        try {
            TEST_SIGNATURE = new Signature(
                    TestData.CERT_PATH_1.getCertificates().get(0).getEncoded());
            TEST_SIGNATURE_2 = new Signature(
                    TestData.CERT_PATH_2.getCertificates().get(0).getEncoded());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
    private static final long AUTH_INTERVAL = TimeUnit.MINUTES.toMillis(1);
    private static final DeviceId TEST_DEVICE_ID =
            new DeviceId.Builder().setCustomId("123").build();

    @Rule public final MockitoRule mockito = MockitoJUnit.rule();
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private Context mMockContext;
    @Mock
    private ICompanionDeviceManager mMockCDMService;
    @Mock
    private BiometricManager mBiometricManager;
    @Mock
    private KeyguardManager mKeyguardManager;
    @Mock
    private LockSettingsInternal mLockSettings;
    @Mock
    private PackageManager mPackageManager;
    @Mock
    private CrossDeviceAuthenticatedMessageParser mParser;
    @Mock
    private AuthenticationPolicySettingsInternal mSettings;

    private CompanionDeviceManager mCompanionDeviceManager;
    private Handler mHandler;
    private FakeClock mClock;
    private AgentAuthService mService;

    private AssociationInfo mAssociationInfo;
    private IOnAssociationsChangedListener mAssocListener;
    private IOnMessageReceivedListener mMessageListener;
    private IOnTransportsChangedListener mTransportsListener;
    private TestableLooper mTestableLooper;

    @Before
    public void setUp() throws Exception {
        when(mMockContext.getUserId()).thenReturn(USER_ID);
        when(mMockContext.getSystemServiceName(CompanionDeviceManager.class))
                .thenReturn(Context.COMPANION_DEVICE_SERVICE);
        when(mMockContext.getSystemService(Context.COMPANION_DEVICE_SERVICE))
                .thenReturn(new CompanionDeviceManager(mMockCDMService, mMockContext));
        mCompanionDeviceManager = mMockContext.getSystemService(CompanionDeviceManager.class);

        when(mMockContext.getPackageManager()).thenReturn(mPackageManager);
        final PackageInfo packageInfo = new PackageInfo();
        packageInfo.packageName = TEST_PACKAGE;
        packageInfo.signingInfo = new SigningInfo(
                SigningInfo.VERSION_JAR,
                List.of(TEST_SIGNATURE),
                null,
                null);
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE),
                any(PackageManager.PackageInfoFlags.class),
                anyInt()))
            .thenReturn(packageInfo);

        when(mPackageManager.currentToCanonicalPackageNames(any(String[].class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(mPackageManager.canonicalToCurrentPackageNames(any(String[].class)))
                .thenAnswer(invocation -> invocation.getArgument(0));


        mTestableLooper = TestableLooper.get(this);
        mHandler = new Handler(mTestableLooper.getLooper());
        mClock = new FakeClock();

        mAssociationInfo =
                new AssociationInfo.Builder(123, USER_ID, TEST_PACKAGE)
                    .setDisplayName("test-device")
                    .setTrusted(true)
                    .setTrustTypes(new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION})
                    .setDeviceId(TEST_DEVICE_ID)
                    .build();
        when(mMockCDMService.getAllAssociationsForUser(USER_ID))
                .thenReturn(List.of(mAssociationInfo));
        when(mMockCDMService.getAssociations(TEST_PACKAGE, USER_ID))
                .thenReturn(List.of(mAssociationInfo));
        when(mMockCDMService.isDevicePresent(123)).thenReturn(true);
        when(mMockCDMService.isSystemDataTransportAttached(123)).thenReturn(true);

        mService = new AgentAuthService(mMockContext, mHandler, (userId) -> mHandler, mClock);

        when(mSettings.getCrossDeviceLastStrongAuthenticationIntervalMinutes(any()))
                .thenReturn((int) TimeUnit.MILLISECONDS.toMinutes(AUTH_INTERVAL));
        when(mSettings.getCrossDeviceMessageValidityIntervalMinutes(any()))
                .thenReturn(5);

        when(mBiometricManager.getLastAuthenticationTime(anyInt(), anyInt()))
                .thenReturn(mClock.millis());

        doAnswer(inv -> new byte[]{1, 2, 3})
                .when(mParser)
                .serializeDeviceState(any(), any(), any(), any(), any());

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage defaultMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                        .setCallingPackage(callingPackage)
                        .setCallingPackageInForeground(true)
                        .setTimestamp(Instant.now(mClock))
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .build();
        when(mParser.toMessage(any(), any())).thenReturn(defaultMsg);
    }

    private void startService() throws Exception {
        mService.start(mLockSettings, mPackageManager, mBiometricManager, mKeyguardManager,
                mCompanionDeviceManager, mParser, mSettings, USER_ID);

        // Process the user switch scheduled during start() to trigger CDMAgentMonitor instantiation
        mTestableLooper.processAllMessages();

        // Verify that mMockCDMService gets called to register IOnMessageReceivedListener
        ArgumentCaptor<IOnMessageReceivedListener> msgCaptor =
                ArgumentCaptor.forClass(IOnMessageReceivedListener.class);
        verify(mMockCDMService).addOnMessageReceivedListener(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                msgCaptor.capture()
        );
        mMessageListener = msgCaptor.getValue();

        ArgumentCaptor<IOnTransportsChangedListener> transportCaptor =
                ArgumentCaptor.forClass(IOnTransportsChangedListener.class);
        verify(mMockCDMService).addOnTransportsChangedListener(transportCaptor.capture());
        mTransportsListener = transportCaptor.getValue();

        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        verify(mMockCDMService).addOnAssociationsChangedListener(
                assocCaptor.capture(), eq(USER_ID));
        mAssocListener = assocCaptor.getValue();

        mHandler.post(() -> {
            try {
                mAssocListener.onAssociationsChanged(List.of(mAssociationInfo));
            } catch (RemoteException e) {
                throw new RuntimeException(e);
            }
        });
        mTestableLooper.processAllMessages();
    }

    @After
    public void tearDown() {
        if (mService != null) {
            mService.onUserStopped(USER_ID);
        }
        try {
            mTestableLooper.processAllMessages();
        } catch (Exception e) {
            // Ignore if looper not initialized
        }
    }

    private CrossDeviceAuthenticationSourceDeviceInfo.Builder createDeviceBuilder() {
        return new CrossDeviceAuthenticationSourceDeviceInfo.Builder(UUID.randomUUID())
                .setCurrentSignatures(List.of(TEST_SIGNATURE));
    }

    private void parseCrossDeviceAuthenticationRequest(
            byte[] requestUuid,
            String requestingPackageName,
            IParseCrossDeviceAuthenticationCallback callback) {
        mService.parseCrossDeviceAuthenticationRequest(
                USER_ID,
                requestUuid,
                requestingPackageName,
                new CrossDeviceAuthenticationExtensions.Builder().build(),
                callback);
    }

    @Test
    public void testCreateRequest_success() throws Exception {
        startService();

        final byte[] expectedPayload = new byte[]{1, 2, 3};
        doAnswer(inv -> expectedPayload)
                .when(mParser)
                .serializeDeviceState(any(), any(), eq(TEST_PACKAGE), any(), any());

        final UUID obfuscatedDeviceId = UUID.randomUUID();
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final AssociationInfo associationInfo = new AssociationInfo.Builder(123, 0, TEST_PACKAGE)
                .setDisplayName("test-device")
                .setTrusted(true)
                .setTrustTypes(new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION})
                .setDeviceId(deviceId)
                .build();
        when(mMockCDMService.getAssociationByAssociationToken(
                anyInt(), eq(new ParcelUuid(obfuscatedDeviceId))))
                .thenReturn(associationInfo);

        final TestCreateCrossDeviceAuthenticationCallback callback =
                new TestCreateCrossDeviceAuthenticationCallback();

        mService.createCrossDeviceAuthenticationRequest(
                USER_ID, obfuscatedDeviceId, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final byte[] result = callback.awaitOutcome();
        assertThat(result).isNotNull();
        assertThat(result.length).isEqualTo(16);

        ByteBuffer byteBuffer = ByteBuffer.wrap(result);
        UUID uuid = new UUID(byteBuffer.getLong(), byteBuffer.getLong());

        ArgumentCaptor<byte[]> captor = ArgumentCaptor.forClass(byte[].class);
        verify(mMockCDMService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                captor.capture(),
                eq(new int[]{ 123 })
        );
        final byte[] cdmData = captor.getValue();
        assertThat(cdmData).isNotNull();

        // Verify that the captured CDM data is exactly the serialized payload returned by mParser
        assertThat(cdmData).isEqualTo(expectedPayload);

        // Verify that mParser.serializeDeviceState was called with the correct parameters
        ArgumentCaptor<List> extensionsCaptor = ArgumentCaptor.forClass(List.class);
        verify(mParser).serializeDeviceState(
                eq(uuid), eq(UserHandle.of(USER_ID)), eq(TEST_PACKAGE), eq(associationInfo),
                extensionsCaptor.capture());
        assertThat(extensionsCaptor.getValue()).isNotEmpty();
    }

    @Test
    public void testCreateRequest_transportDetached_queuesAndFlushesOnConnect() throws Exception {
        startService();

        // Mock that the system transport is initially DETACHED
        when(mMockCDMService.isSystemDataTransportAttached(123)).thenReturn(false);

        final byte[] expectedPayload = new byte[]{1, 2, 3};
        doAnswer(inv -> expectedPayload)
                .when(mParser)
                .serializeDeviceState(any(), any(), eq(TEST_PACKAGE), any(), any());

        final UUID obfuscatedDeviceId = UUID.randomUUID();
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final AssociationInfo associationInfo = new AssociationInfo.Builder(123, 0, TEST_PACKAGE)
                .setDisplayName("test-device")
                .setTrusted(true)
                .setTrustTypes(new int[]{CompanionDeviceManager.TRUST_TYPE_SCREEN_AUTOMATION})
                .setDeviceId(deviceId)
                .build();
        when(mMockCDMService.getAssociationByAssociationToken(
                anyInt(), eq(new ParcelUuid(obfuscatedDeviceId))))
                .thenReturn(associationInfo);

        final TestCreateCrossDeviceAuthenticationCallback callback =
                new TestCreateCrossDeviceAuthenticationCallback();

        mService.createCrossDeviceAuthenticationRequest(
                USER_ID, obfuscatedDeviceId, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        // Verify that callback succeeds (we return the UUID token to the client immediately)
        final byte[] result = callback.awaitOutcome();
        assertThat(result).isNotNull();

        // Verify that NO message was sent through CompanionDeviceManager because the transport
        // was detached
        verify(mMockCDMService, never()).sendMessage(anyInt(), any(), any());

        // Simulate that the transport has now CONNECTED
        mHandler.post(() -> {
            try {
                mTransportsListener.onTransportsChanged(List.of(associationInfo));
            } catch (RemoteException e) {
                throw new RuntimeException(e);
            }
        });
        mTestableLooper.processAllMessages();

        // Verify that the queued message was automatically flushed and sent once the transport
        // connected
        ArgumentCaptor<byte[]> captor = ArgumentCaptor.forClass(byte[].class);
        verify(mMockCDMService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                captor.capture(),
                eq(new int[]{ 123 })
        );
        assertThat(captor.getValue()).isEqualTo(expectedPayload);
    }

    @Test
    public void testCreateRequest_associationNotFound_failsWithSerializationError()
            throws Exception {
        startService();

        final UUID obfuscatedDeviceId = UUID.randomUUID();
        when(mMockCDMService.getAssociationByAssociationToken(
                anyInt(), eq(new ParcelUuid(obfuscatedDeviceId))))
                .thenReturn(null);

        final TestCreateCrossDeviceAuthenticationCallback callback =
                new TestCreateCrossDeviceAuthenticationCallback();

        mService.createCrossDeviceAuthenticationRequest(
                USER_ID, obfuscatedDeviceId, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class, callback::awaitOutcome);
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED);

        verify(mMockCDMService, never()).sendMessage(anyInt(), any(), any());
    }

    @Test
    public void testCreateTestRequest_local_success() throws Exception {
        startService();

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        final byte[] expectedPayload = new byte[]{1, 2, 3};
        when(mParser.serializeSimulatedDeviceState(eq(info))).thenReturn(expectedPayload);
        when(mParser.deserialize(eq(expectedPayload))).thenReturn(info);

        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final TestCreateCrossDeviceAuthenticationCallback callback =
                new TestCreateCrossDeviceAuthenticationCallback();

        mService.createTestCrossDeviceAuthenticationRequest(
                USER_ID, info, deviceId, false, callback);
        mTestableLooper.processAllMessages();

        // Verify that the message was NOT sent to the remote device
        verify(mMockCDMService, never()).sendMessage(anyInt(), any(), any());

        final byte[] result = callback.awaitOutcome();
        assertThat(result).isEqualTo(info.getUuidBytes());

        // Verify that the session was connect-started and payload was cached
        // We can verify this by parsing this request successfully
        final TestParseCrossDeviceAuthenticationCallback parseCallback =
                new TestParseCrossDeviceAuthenticationCallback();
        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(deviceId)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(info.getTimestamp())
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        parseCrossDeviceAuthenticationRequest(result, TEST_PACKAGE, parseCallback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage parsedMsg = parseCallback.awaitOutcome();
        assertThat(parsedMsg).isEqualTo(expectedMsg);
    }

    @Test
    public void testCreateTestRequest_remote_success() throws Exception {
        startService();

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .build();
        final byte[] expectedPayload = new byte[]{1, 2, 3};
        when(mParser.serializeSimulatedDeviceState(eq(info))).thenReturn(expectedPayload);

        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final TestCreateCrossDeviceAuthenticationCallback callback =
                new TestCreateCrossDeviceAuthenticationCallback();

        mService.createTestCrossDeviceAuthenticationRequest(
                USER_ID, info, deviceId, true, callback);
        mTestableLooper.processAllMessages();

        // Verify that the message was sent to the remote device via CDMAgentMonitor
        verify(mMockCDMService).sendMessage(
                eq(CompanionDeviceManager.MESSAGE_ONEWAY_INITIATE_CROSS_DEVICE_AUTHENTICATION),
                eq(expectedPayload),
                eq(new int[]{ 123 })
        );

        final byte[] result = callback.awaitOutcome();
        assertThat(result).isEqualTo(info.getUuidBytes());

        // Verify that the session was NOT cached locally
        final TestParseCrossDeviceAuthenticationCallback parseCallback =
                new TestParseCrossDeviceAuthenticationCallback();
        parseCrossDeviceAuthenticationRequest(result, TEST_PACKAGE, parseCallback);
        mTestableLooper.processAllMessages();

        assertThrows(CrossDeviceAuthenticationException.class, () -> parseCallback.awaitOutcome());
    }

    @Test
    public void testCreateTestRequest_withoutPermission_throwsSecurityException() throws Exception {
        startService();

        org.mockito.Mockito.doThrow(new SecurityException("TEST_BIOMETRIC permission required"))
                .when(mMockContext).enforceCallingOrSelfPermission(
                        eq(android.Manifest.permission.TEST_BIOMETRIC), any());

        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder().build();
        final DeviceId deviceId = new DeviceId.Builder().setCustomId("123").build();
        final TestCreateCrossDeviceAuthenticationCallback callback =
                new TestCreateCrossDeviceAuthenticationCallback();

        mService.createTestCrossDeviceAuthenticationRequest(
                USER_ID, info, deviceId, false, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_UNKNOWN);
    }

    @Test
    public void testCreateTestRequest_invalidDeviceId_throwsIllegalArgumentException()
            throws Exception {
        startService();

        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder().build();
        final DeviceId deviceId = new DeviceId.Builder()
                .setMacAddress(android.net.MacAddress.fromString("00:11:22:33:44:55"))
                .build();
        final TestCreateCrossDeviceAuthenticationCallback callback =
                new TestCreateCrossDeviceAuthenticationCallback();

        mService.createTestCrossDeviceAuthenticationRequest(
                USER_ID, info, deviceId, false, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_UNKNOWN);
    }

    @Test
    public void testParseRequest_timestampExpired_throwsException() throws Exception {
        final Instant past = Instant.now(mClock).minus(6, ChronoUnit.MINUTES);

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(past)
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED);
    }

    @Test
    public void testParseRequest_mismatchedPackage_throwsException() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName("different.package")
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE);
    }

    @Test
    public void testParseRequest_mismatchedPackageWithAlias_success() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName("different.package")
                    .setCallingPackageAliases(List.of(TEST_PACKAGE))
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        "different.package",
                        createSigningDetails(List.of(TEST_SIGNATURE)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
        assertThat(result.getCallingPackage()).isEqualTo(callingPackage);
    }

    @Test
    public void testParseRequest_notInForeground_throwsException() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(false)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_NOT_IN_FOREGROUND);
    }

    @Test
    public void testParseRequest_watchValid_success() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
        assertThat(result.getCallingPackage()).isEqualTo(callingPackage);
        assertThat(result.isCallingPackageInForeground()).isTrue();
        assertThat(result.getTimestamp()).isEqualTo(Instant.now(mClock));
        assertThat(result.isDeviceSecure()).isTrue();
        assertThat(result.isDeviceLocked()).isFalse();
    }

    @Test
    public void testParseRequest_watchLocked_throwsException() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(true)
                    .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED);
    }

    @Test
    public void testParseRequest_pcValid_success() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(true)
                    .setDeviceWatch(false)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
        assertThat(result.getCallingPackage()).isEqualTo(callingPackage);
        assertThat(result.isCallingPackageInForeground()).isTrue();
        assertThat(result.getTimestamp()).isEqualTo(Instant.now(mClock));
        assertThat(result.isDeviceSecure()).isTrue();
        assertThat(result.isDeviceLocked()).isFalse();
    }

    @Test
    public void testParseRequest_pcLocked_throwsException() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(true)
                    .setDeviceWatch(false)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(true)
                    .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED);
    }

    @Test
    public void testParseRequest_autoValid_withLockScreen_success() throws Exception {
        when(mBiometricManager.getLastAuthenticationTime(anyInt(), anyInt()))
                .thenReturn(mClock.millis());

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(false)
                    .setDeviceAutomotive(true)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
        assertThat(result.getCallingPackage()).isEqualTo(callingPackage);
        assertThat(result.isCallingPackageInForeground()).isTrue();
        assertThat(result.getTimestamp()).isEqualTo(Instant.now(mClock));
        assertThat(result.isDeviceSecure()).isTrue();
        assertThat(result.isDeviceLocked()).isFalse();
    }

    @Test
    public void testParseRequest_autoValid_withoutLockScreen_phoneRecentlyUnlocked_success()
            throws Exception {
        when(mBiometricManager.getLastAuthenticationTime(eq(USER_ID), anyInt()))
                .thenReturn(mClock.millis());

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(false)
                    .setDeviceAutomotive(true)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(false)
                    .setDeviceLocked(false)
                    .build();

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDeviceSecure(false)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
        assertThat(result.getCallingPackage()).isEqualTo(callingPackage);
        assertThat(result.isCallingPackageInForeground()).isTrue();
        assertThat(result.getTimestamp()).isEqualTo(Instant.now(mClock));
        assertThat(result.isDeviceSecure()).isFalse();
        assertThat(result.isDeviceLocked()).isFalse();
    }

    @Test
    public void testParseRequest_autoLocked_throwsException() throws Exception {
        when(mBiometricManager.getLastAuthenticationTime(anyInt(), anyInt()))
                .thenReturn(0L);

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(false)
                    .setDeviceAutomotive(true)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(true)
                    .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED);
    }

    @Test
    public void testParseRequest_unsupportedDevice_throwsException() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(false)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED);
    }

    @Test
    public void testParseRequest_signatureMismatch_throwsException() throws Exception {
        final Signature differentSignature = new Signature(new byte[]{9, 9, 9});
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCurrentSignatures(List.of(differentSignature))
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE);
    }

    @Test
    public void testParseRequest_localPackageNotInstalled_throwsException() throws Exception {
        // Mock package manager to throw NameNotFoundException for this call
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE),
                any(PackageManager.PackageInfoFlags.class),
                anyInt()))
            .thenThrow(new PackageManager.NameNotFoundException());

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE);
    }

    @Test
    public void testParseRequest_packageRenamed_success() throws Exception {
        final String renamedPackage = "com.example.new";
        final String originalPackage = TEST_PACKAGE;

        // Mock Package Manager to return original package name when queried with
        // current (renamed) package name on the local device.
        when(mPackageManager.currentToCanonicalPackageNames(eq(new String[]{renamedPackage})))
                .thenReturn(new String[]{originalPackage});

        // Mock package manager to return info for the renamed package (which is installed locally)
        final PackageInfo packageInfo = new PackageInfo();
        packageInfo.packageName = renamedPackage;
        packageInfo.signingInfo = new SigningInfo(
                SigningInfo.VERSION_JAR,
                List.of(TEST_SIGNATURE),
                null,
                null);
        when(mPackageManager.getPackageInfoAsUser(
                eq(renamedPackage),
                any(PackageManager.PackageInfoFlags.class),
                anyInt()))
            .thenReturn(packageInfo);

        // Payload has the original package name (e.g. from an older device)
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(originalPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceAutomotive(false)
                    .setDeviceXrPeripheral(false)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        renamedPackage,
                        createSigningDetails(List.of(TEST_SIGNATURE)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();

        final byte[] requestUuid = createAndCacheTestRequest(info);
        // Caller on local device is the renamed package
        parseCrossDeviceAuthenticationRequest(requestUuid, renamedPackage, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
        assertThat(result.getCallingPackage()).isEqualTo(callingPackage);
    }

    @Test
    public void testVerifySignatures_localRotatedRemoteOld_success() throws Exception {
        // Local has rotated key: history has TEST_SIGNATURE_2 and TEST_SIGNATURE,
        // current is TEST_SIGNATURE
        final PackageInfo localPackageInfo = new PackageInfo();
        localPackageInfo.packageName = TEST_PACKAGE;
        localPackageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                List.of(TEST_SIGNATURE),
                null,
                List.of(TEST_SIGNATURE_2, TEST_SIGNATURE));
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
                .thenReturn(localPackageInfo);

        // Remote has old key (TEST_SIGNATURE_2)
        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder()
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of(TEST_SIGNATURE_2))
                .setSignatureSchemeVersion(SigningDetails.SignatureSchemeVersion.JAR)
                .setTimestamp(Instant.now(mClock))
                .setCallingPackageInForeground(true)
                .setDeviceWatch(true)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE_2)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(info.getTimestamp())
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
    }

    @Test
    public void testVerifySignatures_localOldRemoteRotated_success() throws Exception {
        // Local has old key (TEST_SIGNATURE_2)
        final PackageInfo localPackageInfo = new PackageInfo();
        localPackageInfo.packageName = TEST_PACKAGE;
        localPackageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.JAR,
                List.of(TEST_SIGNATURE_2),
                null,
                null);
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
                .thenReturn(localPackageInfo);

        // Remote has rotated key: history has TEST_SIGNATURE_2 and TEST_SIGNATURE,
        // current is TEST_SIGNATURE
        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder()
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of(TEST_SIGNATURE))
                .setPastSignatures(List.of(TEST_SIGNATURE_2, TEST_SIGNATURE))
                .setSignatureSchemeVersion(SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3)
                .setTimestamp(Instant.now(mClock))
                .setCallingPackageInForeground(true)
                .setDeviceWatch(true)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(info.getTimestamp())
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
    }

    @Test
    public void testVerifySignatures_localRotatedRemoteRotated_success() throws Exception {
        // Local has rotated key
        final PackageInfo localPackageInfo = new PackageInfo();
        localPackageInfo.packageName = TEST_PACKAGE;
        localPackageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                List.of(TEST_SIGNATURE),
                null,
                List.of(TEST_SIGNATURE_2, TEST_SIGNATURE));
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
                .thenReturn(localPackageInfo);

        // Remote also has rotated key
        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder()
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of(TEST_SIGNATURE))
                .setPastSignatures(List.of(TEST_SIGNATURE_2, TEST_SIGNATURE))
                .setSignatureSchemeVersion(SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3)
                .setTimestamp(Instant.now(mClock))
                .setCallingPackageInForeground(true)
                .setDeviceWatch(true)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(info.getTimestamp())
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
    }

    @Test
    public void testVerifySignatures_localRotatedRemoteRotatedMismatch_failure() throws Exception {
        final Signature sigOld1 = new Signature(new byte[]{1});
        final Signature sigOld2 = new Signature(new byte[]{2});

        // Local has rotated key lineage 1 (sigOld1 -> TEST_SIGNATURE)
        final PackageInfo localPackageInfo = new PackageInfo();
        localPackageInfo.packageName = TEST_PACKAGE;
        localPackageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3,
                List.of(TEST_SIGNATURE),
                null,
                List.of(sigOld1, TEST_SIGNATURE));
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
                .thenReturn(localPackageInfo);

        // Remote has rotated key lineage 2 (sigOld2 -> TEST_SIGNATURE_2)
        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder()
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of(TEST_SIGNATURE_2))
                .setPastSignatures(List.of(sigOld2, TEST_SIGNATURE_2))
                .setSignatureSchemeVersion(SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V3)
                .setTimestamp(Instant.now(mClock))
                .setCallingPackageInForeground(true)
                .setDeviceWatch(true)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE);
    }

    @Test
    public void testVerifySignatures_multipleSignersMatch_success() throws Exception {
        // Local has multiple signers [TEST_SIGNATURE, TEST_SIGNATURE_2]
        final PackageInfo localPackageInfo = new PackageInfo();
        localPackageInfo.packageName = TEST_PACKAGE;
        localPackageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V2,
                List.of(TEST_SIGNATURE, TEST_SIGNATURE_2),
                null,
                null);
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
                .thenReturn(localPackageInfo);

        // Remote has same multiple signers [TEST_SIGNATURE, TEST_SIGNATURE_2]
        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder()
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of(TEST_SIGNATURE, TEST_SIGNATURE_2))
                .setSignatureSchemeVersion(SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V2)
                .setTimestamp(Instant.now(mClock))
                .setCallingPackageInForeground(true)
                .setDeviceWatch(true)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE, TEST_SIGNATURE_2)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(info.getTimestamp())
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
    }

    @Test
    public void testVerifySignatures_multipleSignersMismatch_failure() throws Exception {
        // Local has multiple signers [TEST_SIGNATURE, TEST_SIGNATURE_2]
        final PackageInfo localPackageInfo = new PackageInfo();
        localPackageInfo.packageName = TEST_PACKAGE;
        localPackageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V2,
                List.of(TEST_SIGNATURE, TEST_SIGNATURE_2),
                null,
                null);
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
                .thenReturn(localPackageInfo);

        // Remote only has [TEST_SIGNATURE]
        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder()
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of(TEST_SIGNATURE))
                .setSignatureSchemeVersion(SigningDetails.SignatureSchemeVersion.SIGNING_BLOCK_V2)
                .setTimestamp(Instant.now(mClock))
                .setCallingPackageInForeground(true)
                .setDeviceWatch(true)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE);
    }

    @Test
    public void testVerifySignatures_trustedCertificateMatch_success() throws Exception {
        // Local has TEST_SIGNATURE
        final PackageInfo localPackageInfo = new PackageInfo();
        localPackageInfo.packageName = TEST_PACKAGE;
        localPackageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.JAR,
                List.of(TEST_SIGNATURE),
                null,
                null);
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
                .thenReturn(localPackageInfo);

        // Remote has TEST_SIGNATURE_2 (different key)
        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder()
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of(TEST_SIGNATURE_2))
                .setSignatureSchemeVersion(SigningDetails.SignatureSchemeVersion.JAR)
                .setTimestamp(Instant.now(mClock))
                .setCallingPackageInForeground(true)
                .setDeviceWatch(true)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        // Mock trusted certificate property to contain TEST_SIGNATURE_2's hash
        final PackageManager.Property property = createProperty(
                AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_CERTIFICATES,
                getHash(TEST_SIGNATURE_2));
        when(mPackageManager.getProperty(
                eq(AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_CERTIFICATES),
                eq(TEST_PACKAGE)))
                .thenReturn(property);

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE_2)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(callingPackage)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(info.getTimestamp())
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
    }

    @Test
    public void testVerifySignatures_trustedCertificateMismatch_failure() throws Exception {
        // Local has TEST_SIGNATURE
        final PackageInfo localPackageInfo = new PackageInfo();
        localPackageInfo.packageName = TEST_PACKAGE;
        localPackageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.JAR,
                List.of(TEST_SIGNATURE),
                null,
                null);
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
                .thenReturn(localPackageInfo);

        // Remote has TEST_SIGNATURE_2 (different key)
        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder()
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of(TEST_SIGNATURE_2))
                .setSignatureSchemeVersion(SigningDetails.SignatureSchemeVersion.JAR)
                .setTimestamp(Instant.now(mClock))
                .setCallingPackageInForeground(true)
                .setDeviceWatch(true)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        // Mock trusted certificate property to contain a different hash (not TEST_SIGNATURE_2)
        final PackageManager.Property property = createProperty(
                AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_CERTIFICATES,
                "DIFFERENT_HASH");
        when(mPackageManager.getProperty(
                eq(AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_CERTIFICATES),
                eq(TEST_PACKAGE)))
                .thenReturn(property);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE);
    }

    @Test
    public void testVerifySignatures_trustedCertificateLimitExceeded_onlyMaxLimitChecked()
            throws Exception {
        // Local has TEST_SIGNATURE
        final PackageInfo localPackageInfo = new PackageInfo();
        localPackageInfo.packageName = TEST_PACKAGE;
        localPackageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.JAR,
                List.of(TEST_SIGNATURE),
                null,
                null);
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
                .thenReturn(localPackageInfo);

        // Remote has TEST_SIGNATURE_2
        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder()
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of(TEST_SIGNATURE_2))
                .setSignatureSchemeVersion(SigningDetails.SignatureSchemeVersion.JAR)
                .setTimestamp(Instant.now(mClock))
                .setCallingPackageInForeground(true)
                .setDeviceWatch(true)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        // Mock property to contain too many hashes
        final StringBuilder trustedSignersValue = new StringBuilder();
        for (int i = 1; i <= AuthenticationPolicyManager.MAX_CROSS_DEVICE_TRUSTED_CERTIFICATES; i++) {
            trustedSignersValue.append("HASH").append(i).append(",");
        }
        trustedSignersValue.append(getHash(TEST_SIGNATURE_2));
        final PackageManager.Property property = createProperty(
                AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_CERTIFICATES,
                trustedSignersValue.toString());
        when(mPackageManager.getProperty(
                eq(AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_CERTIFICATES),
                eq(TEST_PACKAGE)))
                .thenReturn(property);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        // Should fail because only the first 50 are checked
        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_INVALID_PACKAGE);
    }

    @Test
    public void testVerifySignatures_trustedCertificateMaxLimit_upToMaxChecked_success()
            throws Exception {
        // Local has TEST_SIGNATURE
        final PackageInfo localPackageInfo = new PackageInfo();
        localPackageInfo.packageName = TEST_PACKAGE;
        localPackageInfo.signingInfo = new SigningInfo(
                SigningDetails.SignatureSchemeVersion.JAR,
                List.of(TEST_SIGNATURE),
                null,
                null);
        when(mPackageManager.getPackageInfoAsUser(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class), anyInt()))
                .thenReturn(localPackageInfo);

        // Remote has TEST_SIGNATURE_2 (different key)
        final CrossDeviceAuthenticationSourceDeviceInfo info = createDeviceBuilder()
                .setPackageName(TEST_PACKAGE)
                .setCurrentSignatures(List.of(TEST_SIGNATURE_2))
                .setSignatureSchemeVersion(SigningDetails.SignatureSchemeVersion.JAR)
                .setTimestamp(Instant.now(mClock))
                .setCallingPackageInForeground(true)
                .setDeviceWatch(true)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        // Mock trusted certificate property to contain dummy hashes followed by TEST_SIGNATURE_2
        final StringBuilder trustedSignersValue = new StringBuilder();
        for (int i = 1; i < AuthenticationPolicyManager.MAX_CROSS_DEVICE_TRUSTED_CERTIFICATES; i++) {
            trustedSignersValue.append("HASH").append(i).append(",");
        }
        trustedSignersValue.append(getHash(TEST_SIGNATURE_2));
        final PackageManager.Property property = createProperty(
                AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_CERTIFICATES,
                trustedSignersValue.toString());
        when(mPackageManager.getProperty(
                eq(AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_CERTIFICATES),
                eq(TEST_PACKAGE)))
                .thenReturn(property);

        final CrossDeviceAuthenticatedMessage.CallingPackage callingPackage =
                new CrossDeviceAuthenticatedMessage.CallingPackage(
                        TEST_PACKAGE,
                        createSigningDetails(List.of(TEST_SIGNATURE_2)),
                        UserHandle.of(USER_ID));
        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                        .setCallingPackage(callingPackage)
                        .setCallingPackageInForeground(true)
                        .setTimestamp(info.getTimestamp())
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        final byte[] requestUuid = createAndCacheTestRequest(info);
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
    }


    @Test
    public void testParseRequest_autoValid_phoneUnlockedAtConnection_stillValidAfterTimeout()
            throws Exception {
        // Set the last strong auth timeout to 2 minutes
        final int timeoutMinutes = 2;
        when(mSettings.getCrossDeviceLastStrongAuthenticationIntervalMinutes(any()))
                .thenReturn(timeoutMinutes);
        when(mSettings.getCrossDeviceMessageValidityIntervalMinutes(any()))
                .thenReturn(5);

        // Mock strong auth at current time (T = 0)
        when(mBiometricManager.getLastAuthenticationTime(eq(USER_ID), anyInt()))
                .thenReturn(mClock.millis());

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(false)
                    .setDeviceAutomotive(true)
                    .setDeviceSecure(false) // Requires recent phone unlock
                    .build();

        final CrossDeviceAuthenticatedMessage expectedMsg =
                new CrossDeviceAuthenticatedMessage.Builder(TEST_DEVICE_ID)
                    .setCallingPackage(
                        new CrossDeviceAuthenticatedMessage.CallingPackage(
                            TEST_PACKAGE,
                            createSigningDetails(List.of(TEST_SIGNATURE)),
                            UserHandle.of(USER_ID)))
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDeviceSecure(false)
                    .setDeviceLocked(false)
                    .build();
        when(mParser.toMessage(any(), any())).thenReturn(expectedMsg);

        // Connect (last strong auth is true since last auth is T=0 and timeout is 2m)
        final byte[] requestUuid = createAndCacheTestRequest(info);

        // Advance by 3 minutes (beyond the 2-minute timeout but within 5-minute validity)
        mClock.advanceBy(TimeUnit.MINUTES.toMillis(timeoutMinutes + 1));

        // Parse request should succeed because trust is established on connection
        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        parseCrossDeviceAuthenticationRequest(requestUuid, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
        assertThat(result.isDeviceSecure()).isFalse();
    }



    private static class TestCreateCrossDeviceAuthenticationCallback
            extends ICreateCrossDeviceAuthenticationCallback.Stub {
        private final CountDownLatch mLatch = new CountDownLatch(1);
        private final AtomicReference<byte[]> mResultRef = new AtomicReference<>();
        private final AtomicReference<CrossDeviceAuthenticationException> mExceptionRef =
                new AtomicReference<>();

        public TestCreateCrossDeviceAuthenticationCallback() {}

        @Override
        public void onSuccess(byte[] message) {
            mResultRef.set(message);
            mLatch.countDown();
        }

        @Override
        public void onError(int errorCode, String errorMessage) {
            mExceptionRef.set(new CrossDeviceAuthenticationException(errorCode, errorMessage));
            mLatch.countDown();
        }

        public byte[] awaitOutcome()
                throws CrossDeviceAuthenticationException, InterruptedException {
            return awaitOutcome(TIMEOUT_MS);
        }

        public byte[] awaitOutcome(long timeoutMillis)
                throws CrossDeviceAuthenticationException, InterruptedException {
            final boolean result = mLatch.await(timeoutMillis, TimeUnit.MILLISECONDS);
            if (result) {
                if (mResultRef.get() != null) {
                    return mResultRef.get();
                }
                if (mExceptionRef.get() != null) {
                    throw mExceptionRef.get();
                }
                throw new IllegalStateException("No result or error received");
            }
            throw new IllegalStateException("OutcomeReceiver timed out waiting for result");
        }
    }

    @Test
    public void testParseRequest_nonAgentAssociation_throwsException() throws Exception {
        startService();

        // Create a non-agent association
        final int nonAgentAssocId = 456;
        final AssociationInfo nonAgentAssociation =
                new AssociationInfo.Builder(nonAgentAssocId, USER_ID, TEST_PACKAGE)
                    .setDisplayName("non-agent-device")
                    .setDeviceId(new DeviceId.Builder().setCustomId("456").build())
                    .build();

        when(mMockCDMService.isDevicePresent(nonAgentAssocId))
                .thenReturn(true);
        when(mMockCDMService.getAssociations(TEST_PACKAGE, USER_ID))
                .thenReturn(List.of(nonAgentAssociation));

        // Trigger association change
        mHandler.post(() -> {
            try {
                mAssocListener.onAssociationsChanged(List.of(nonAgentAssociation));
            } catch (RemoteException e) {
                throw new RuntimeException(e);
            }
        });
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                    .setPackageName(TEST_PACKAGE)
                    .setCallingPackageInForeground(true)
                    .setTimestamp(Instant.now(mClock))
                    .setDevicePc(false)
                    .setDeviceWatch(true)
                    .setDeviceSecure(true)
                    .setDeviceLocked(false)
                    .build();
        final byte[] payload = new byte[]{9, 9, 9};
        when(mParser.deserialize(eq(payload))).thenReturn(info);

        // Simulate message received from the non-agent
        mHandler.post(() -> {
            try {
                mMessageListener.onMessageReceived(nonAgentAssocId, payload);
            } catch (RemoteException e) {
                throw new RuntimeException(e);
            }
        });
        mTestableLooper.processAllMessages();

        // Verify that parsing the request fails for the non-agent association
        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        parseCrossDeviceAuthenticationRequest(info.getUuidBytes(), TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception).isNotNull();
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED);
    }

    @Test
    public void testParseRequest_requiresComputerControl_withAllowed_succeeds() throws Exception {
        final ComputerControlSourceDeviceInfo ccExt =
                new ComputerControlSourceDeviceInfo.Builder()
                        .setAllowsComputerControl(true)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions ext =
                new CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions.Builder()
                        .setComputerControlSourceDeviceInfo(ccExt)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                        .setPackageName(TEST_PACKAGE)
                        .setCurrentSignatures(List.of(TEST_SIGNATURE))
                        .setCallingPackageInForeground(true)
                        .setTimestamp(Instant.now(mClock))
                        .setDeviceWatch(true)
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .setUserId(USER_ID)
                        .setProtectedServiceExtensions(ext)
                        .build();
        final byte[] requestUuid = createAndCacheTestRequest(info);

        final CrossDeviceAuthenticationExtensions extensions =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(true)
                        .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        mService.parseCrossDeviceAuthenticationRequest(
            USER_ID, requestUuid, TEST_PACKAGE, extensions, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
    }

    @Test
    @DisableFlags(FLAG_AGENT_AUTH_XDEVICE_TOKEN_NO_CC_CHECKS)
    public void testParseRequest_requiresComputerControl_withNotAllowed_failsWithUnauthorizedError()
            throws Exception {
        final ComputerControlSourceDeviceInfo ccExt =
                new ComputerControlSourceDeviceInfo.Builder()
                        .setErrorMessage("Notification not displayed")
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions ext =
                new CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions.Builder()
                        .setComputerControlSourceDeviceInfo(ccExt)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                        .setPackageName(TEST_PACKAGE)
                        .setCurrentSignatures(List.of(TEST_SIGNATURE))
                        .setCallingPackageInForeground(true)
                        .setTimestamp(Instant.now(mClock))
                        .setDeviceWatch(true)
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .setUserId(USER_ID)
                        .setProtectedServiceExtensions(ext)
                        .build();
        final byte[] requestUuid = createAndCacheTestRequest(info);

        final CrossDeviceAuthenticationExtensions extensions =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(true)
                        .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        mService.parseCrossDeviceAuthenticationRequest(
            USER_ID, requestUuid, TEST_PACKAGE, extensions, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class, callback::awaitOutcome);
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED);
        assertThat(exception.getMessage()).contains("Notification not displayed");
    }

    @Test
    @EnableFlags(FLAG_AGENT_AUTH_XDEVICE_TOKEN_NO_CC_CHECKS)
    public void testParseRequest_flagEnabled_skipsComputerControlChecks_succeeds()
            throws Exception {
        final ComputerControlSourceDeviceInfo ccExt =
                new ComputerControlSourceDeviceInfo.Builder()
                        .setErrorMessage("Notification not displayed")
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions ext =
                new CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions.Builder()
                        .setComputerControlSourceDeviceInfo(ccExt)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                        .setPackageName(TEST_PACKAGE)
                        .setCurrentSignatures(List.of(TEST_SIGNATURE))
                        .setCallingPackageInForeground(true)
                        .setTimestamp(Instant.now(mClock))
                        .setDeviceWatch(true)
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .setUserId(USER_ID)
                        .setProtectedServiceExtensions(ext)
                        .build();
        final byte[] requestUuid = createAndCacheTestRequest(info);

        final CrossDeviceAuthenticationExtensions extensions =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(true)
                        .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        mService.parseCrossDeviceAuthenticationRequest(
                USER_ID, requestUuid, TEST_PACKAGE, extensions, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
    }

    @Test
    public void testParseRequest_doesNotRequireComputerControl_withNotAllowed_succeeds()
            throws Exception {
        final ComputerControlSourceDeviceInfo ccExt =
                new ComputerControlSourceDeviceInfo.Builder()
                        .setAllowsComputerControl(false)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions ext =
                new CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions.Builder()
                        .setComputerControlSourceDeviceInfo(ccExt)
                        .build();
        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                        .setPackageName(TEST_PACKAGE)
                        .setCurrentSignatures(List.of(TEST_SIGNATURE))
                        .setCallingPackageInForeground(true)
                        .setTimestamp(Instant.now(mClock))
                        .setDeviceWatch(true)
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .setUserId(USER_ID)
                        .setProtectedServiceExtensions(ext)
                        .build();
        final byte[] requestUuid = createAndCacheTestRequest(info);

        final CrossDeviceAuthenticationExtensions extensions =
                new CrossDeviceAuthenticationExtensions.Builder()
                        .setRequiresComputerControl(false)
                        .build();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        mService.parseCrossDeviceAuthenticationRequest(
                USER_ID, requestUuid, TEST_PACKAGE, extensions, callback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
    }

    private byte[] createAndCacheTestRequest(
            CrossDeviceAuthenticationSourceDeviceInfo info) throws Exception {
        startService();

        final byte[] payloadBytes = new byte[]{1, 2, 3};
        doAnswer(inv -> payloadBytes)
                .when(mParser)
                .serializeSimulatedDeviceState(any());
        when(mParser.deserialize(any())).thenReturn(info);

        // Re-evaluate strong auth and trigger remote session connection starting
        // callbacks directly on the service
        mService.onAgentConnectionStarted(USER_ID, 123);
        mTestableLooper.processAllMessages();

        // Trigger message received synchronously directly on the service, passing the
        // original payload timestamp
        mService.onMessageReceived(USER_ID, 123, payloadBytes, info.getTimestamp().toEpochMilli());
        mTestableLooper.processAllMessages();

        return info.getUuidBytes();
    }

    @Test
    public void testParseRequest_sessionInitiallyMissing_retriesAndSucceeds() throws Exception {
        mService = new AgentAuthService(
                mMockContext, mHandler, (userId) -> mHandler, mClock,
                /* isHeadlessSystemUserMode= */ false,
                AgentAuthService.MAX_PARSE_CROSS_DEVICE_AUTH_RETRY_MS,
                AgentAuthService.PARSE_CROSS_DEVICE_AUTH_RETRY_INTERVAL_MS);
        startService();

        final CrossDeviceAuthenticationSourceDeviceInfo info =
                createDeviceBuilder()
                        .setPackageName(TEST_PACKAGE)
                        .setCurrentSignatures(List.of(TEST_SIGNATURE))
                        .setCallingPackageInForeground(true)
                        .setTimestamp(Instant.now(mClock))
                        .setDeviceWatch(true)
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .setUserId(USER_ID)
                        .build();

        final byte[] payloadBytes = new byte[]{1, 2, 3};
        doAnswer(inv -> payloadBytes)
                .when(mParser)
                .serializeSimulatedDeviceState(any());
        when(mParser.deserialize(any())).thenReturn(info);

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        parseCrossDeviceAuthenticationRequest(info.getUuidBytes(), TEST_PACKAGE, callback);
        // Initial parse attempt fails and posts delayed retry to the handler
        mTestableLooper.processAllMessages();

        // Populate the session cache before the max retry duration
        mClock.advanceBy(AgentAuthService.PARSE_CROSS_DEVICE_AUTH_RETRY_INTERVAL_MS);
        mService.onAgentConnectionStarted(USER_ID, 123);
        mTestableLooper.processAllMessages();
        mService.onMessageReceived(USER_ID, 123, payloadBytes, info.getTimestamp().toEpochMilli());
        mTestableLooper.processAllMessages();

        // Move looper time forward to trigger the delayed retry
        mTestableLooper.moveTimeForward(
                AgentAuthService.PARSE_CROSS_DEVICE_AUTH_RETRY_INTERVAL_MS);
        mTestableLooper.processAllMessages();

        // Retried parse attempt finds session and succeeds
        final CrossDeviceAuthenticatedMessage result = callback.awaitOutcome();
        assertThat(result).isNotNull();
    }

    @Test
    public void testParseRequest_sessionMissing_timesOutAfterMaxRetry_failsWithSerializationError()
            throws Exception {
        mService = new AgentAuthService(
                mMockContext, mHandler, (userId) -> mHandler, mClock,
                /* isHeadlessSystemUserMode= */ false,
                AgentAuthService.MAX_PARSE_CROSS_DEVICE_AUTH_RETRY_MS,
                AgentAuthService.PARSE_CROSS_DEVICE_AUTH_RETRY_INTERVAL_MS);
        startService();

        final UUID missingUuid = UUID.randomUUID();
        final byte[] missingRequestBytes =
                ByteBuffer.allocate(16)
                        .putLong(missingUuid.getMostSignificantBits())
                        .putLong(missingUuid.getLeastSignificantBits())
                        .array();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        parseCrossDeviceAuthenticationRequest(missingRequestBytes, TEST_PACKAGE, callback);
        // Initial attempt posts retry
        mTestableLooper.processAllMessages();

        // Advance clock and looper past 10-second default max retry timeout
        mClock.advanceBy(AgentAuthService.MAX_PARSE_CROSS_DEVICE_AUTH_RETRY_MS + 1L);
        mTestableLooper.moveTimeForward(
                AgentAuthService.PARSE_CROSS_DEVICE_AUTH_RETRY_INTERVAL_MS);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED);
        assertThat(exception.getMessage())
                .isEqualTo("Authentication request has expired or does not exist in local cache");
    }

    @Test
    public void testParseRequest_customRetryParams() throws Exception {
        mService = new AgentAuthService(
                mMockContext, mHandler, (userId) -> mHandler, mClock,
                /* isHeadlessSystemUserMode= */ false,
                /* maxParseCrossDeviceAuthRetryMs= */ 2000L,
                /* parseCrossDeviceAuthRetryIntervalMs= */ 200L);
        startService();

        final UUID missingUuid = UUID.randomUUID();
        final byte[] missingRequestBytes =
                ByteBuffer.allocate(16)
                        .putLong(missingUuid.getMostSignificantBits())
                        .putLong(missingUuid.getLeastSignificantBits())
                        .array();

        final TestParseCrossDeviceAuthenticationCallback callback =
                new TestParseCrossDeviceAuthenticationCallback();
        parseCrossDeviceAuthenticationRequest(missingRequestBytes, TEST_PACKAGE, callback);
        mTestableLooper.processAllMessages();

        // Advance past custom timeout (2000ms)
        mClock.advanceBy(2001L);
        mTestableLooper.moveTimeForward(200L);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException exception = assertThrows(
                CrossDeviceAuthenticationException.class,
                () -> callback.awaitOutcome());
        assertThat(exception.getErrorCode())
                .isEqualTo(CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED);
    }

    @Test
    public void testMultiUser_concurrentUsers_maintainIsolatedSessions() throws Exception {
        final int user0 = 0;
        final int user10 = 10;
        mService.start(mLockSettings, mPackageManager, mBiometricManager, mKeyguardManager,
                mCompanionDeviceManager, mParser, mSettings, user0, user10);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationSourceDeviceInfo infoUser0 =
                createDeviceBuilder()
                        .setPackageName(TEST_PACKAGE)
                        .setCallingPackageInForeground(true)
                        .setTimestamp(Instant.now(mClock))
                        .setDeviceWatch(true)
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .setUserId(user0)
                        .build();

        final CrossDeviceAuthenticationSourceDeviceInfo infoUser10 =
                createDeviceBuilder()
                        .setPackageName(TEST_PACKAGE)
                        .setCallingPackageInForeground(true)
                        .setTimestamp(Instant.now(mClock))
                        .setDeviceWatch(true)
                        .setDeviceSecure(true)
                        .setDeviceLocked(false)
                        .setUserId(user10)
                        .build();

        final byte[] payloadUser0 = new byte[]{1, 2, 3};
        final byte[] payloadUser10 = new byte[]{4, 5, 6};

        when(mParser.deserialize(eq(payloadUser0))).thenReturn(infoUser0);
        when(mParser.deserialize(eq(payloadUser10))).thenReturn(infoUser10);

        // User 0 gets connection & message on association 123
        mService.onAgentConnectionStarted(user0, 123);
        mService.onMessageReceived(
                user0, 123, payloadUser0, infoUser0.getTimestamp().toEpochMilli());

        // User 10 gets connection & message on association 123 (or another association)
        mService.onAgentConnectionStarted(user10, 123);
        mService.onMessageReceived(
                user10, 123, payloadUser10, infoUser10.getTimestamp().toEpochMilli());
        mTestableLooper.processAllMessages();

        // User 0 parses User 0's request -> succeeds
        final TestParseCrossDeviceAuthenticationCallback callback0 =
                new TestParseCrossDeviceAuthenticationCallback();
        mService.parseCrossDeviceAuthenticationRequest(
                user0, infoUser0.getUuidBytes(), TEST_PACKAGE,
                new CrossDeviceAuthenticationExtensions.Builder().build(), callback0);
        mTestableLooper.processAllMessages();
        assertThat(callback0.awaitOutcome()).isNotNull();

        // User 10 attempts to parse User 0's request -> fails (not in user 10's session map)
        final TestParseCrossDeviceAuthenticationCallback callback10Cross =
                new TestParseCrossDeviceAuthenticationCallback();
        mService.parseCrossDeviceAuthenticationRequest(
                user10, infoUser0.getUuidBytes(), TEST_PACKAGE,
                new CrossDeviceAuthenticationExtensions.Builder().build(), callback10Cross);
        mTestableLooper.processAllMessages();
        assertThrows(CrossDeviceAuthenticationException.class, callback10Cross::awaitOutcome);

        // User 10 parses User 10's request -> succeeds
        final TestParseCrossDeviceAuthenticationCallback callback10 =
                new TestParseCrossDeviceAuthenticationCallback();
        mService.parseCrossDeviceAuthenticationRequest(
                user10, infoUser10.getUuidBytes(), TEST_PACKAGE,
                new CrossDeviceAuthenticationExtensions.Builder().build(), callback10);
        mTestableLooper.processAllMessages();
        assertThat(callback10.awaitOutcome()).isNotNull();

        // Stop user 10
        mService.onUserStopped(user10);
        mTestableLooper.processAllMessages();

        // Now requests for user 10 should fail immediately with user not running
        final TestParseCrossDeviceAuthenticationCallback callbackAfterStop =
                new TestParseCrossDeviceAuthenticationCallback();
        mService.parseCrossDeviceAuthenticationRequest(
                user10, infoUser10.getUuidBytes(), TEST_PACKAGE,
                new CrossDeviceAuthenticationExtensions.Builder().build(), callbackAfterStop);
        mTestableLooper.processAllMessages();
        final CrossDeviceAuthenticationException stopException = assertThrows(
                CrossDeviceAuthenticationException.class, callbackAfterStop::awaitOutcome);
        assertThat(stopException.getMessage()).contains("not running");

        // Clean up user 0
        mService.onUserStopped(user0);
    }

    @Test
    public void testMultiUser_unstartedUser_returnsError() throws Exception {
        startService();

        final int unstartedUserId = 99;
        final TestCreateCrossDeviceAuthenticationCallback createCallback =
                new TestCreateCrossDeviceAuthenticationCallback();
        mService.createCrossDeviceAuthenticationRequest(
                unstartedUserId, UUID.randomUUID(), TEST_PACKAGE, createCallback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException createEx = assertThrows(
                CrossDeviceAuthenticationException.class, createCallback::awaitOutcome);
        assertThat(createEx.getMessage()).contains("not running");

        final TestParseCrossDeviceAuthenticationCallback parseCallback =
                new TestParseCrossDeviceAuthenticationCallback();
        mService.parseCrossDeviceAuthenticationRequest(
                unstartedUserId, new byte[16], TEST_PACKAGE,
                new CrossDeviceAuthenticationExtensions.Builder().build(), parseCallback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException parseEx = assertThrows(
                CrossDeviceAuthenticationException.class, parseCallback::awaitOutcome);
        assertThat(parseEx.getMessage()).contains("not running");
    }

    @Test
    public void testMultiUser_hsum_headlessSystemUserNotInitialized() throws Exception {
        final AgentAuthService hsumService = new AgentAuthService(
                mMockContext, mHandler, (userId) -> mHandler, mClock,
                /* isHeadlessSystemUserMode= */ true,
                /* maxParseCrossDeviceAuthRetryMs= */ 0L,
                /* parseCrossDeviceAuthRetryIntervalMs= */ 0L);

        try {
            hsumService.start(mLockSettings, mPackageManager, mBiometricManager, mKeyguardManager,
                    mCompanionDeviceManager, mParser, mSettings, 0, 10);
            mTestableLooper.processAllMessages();

            // User 0 is headless in HSUM and must not be initialized
            assertThat(hsumService.getAgentAuthUserState(0)).isNull();
            // User 10 is the main human user and must be initialized
            assertThat(hsumService.getAgentAuthUserState(10)).isNotNull();
        } finally {
            hsumService.onUserStopped(10);
        }
    }

    @Test
    public void testStart_companionDeviceManagerNull_returnsCdmNotPresentError() throws Exception {
        mService.start(mLockSettings, mPackageManager, mBiometricManager, mKeyguardManager,
                /* companionDeviceManager= */ null, mParser, mSettings, USER_ID);
        mTestableLooper.processAllMessages();

        final TestCreateCrossDeviceAuthenticationCallback createCallback =
                new TestCreateCrossDeviceAuthenticationCallback();
        mService.createCrossDeviceAuthenticationRequest(
                USER_ID, UUID.randomUUID(), TEST_PACKAGE, createCallback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException createEx = assertThrows(
                CrossDeviceAuthenticationException.class, createCallback::awaitOutcome);
        assertThat(createEx.getErrorCode()).isEqualTo(
                CrossDeviceAuthenticationException.ERROR_COMPANION_DEVICE_MANAGER_NOT_PRESENT);

        final TestParseCrossDeviceAuthenticationCallback parseCallback =
                new TestParseCrossDeviceAuthenticationCallback();
        mService.parseCrossDeviceAuthenticationRequest(
                USER_ID, new byte[16], TEST_PACKAGE,
                new CrossDeviceAuthenticationExtensions.Builder().build(), parseCallback);
        mTestableLooper.processAllMessages();

        final CrossDeviceAuthenticationException parseEx = assertThrows(
                CrossDeviceAuthenticationException.class, parseCallback::awaitOutcome);
        assertThat(parseEx.getErrorCode()).isEqualTo(
                CrossDeviceAuthenticationException.ERROR_COMPANION_DEVICE_MANAGER_NOT_PRESENT);
    }

    private static class TestParseCrossDeviceAuthenticationCallback
            extends IParseCrossDeviceAuthenticationCallback.Stub {
        private final CountDownLatch mLatch = new CountDownLatch(1);
        private final AtomicReference<CrossDeviceAuthenticatedMessage> mResultRef =
                new AtomicReference<>();
        private final AtomicReference<CrossDeviceAuthenticationException> mExceptionRef =
                new AtomicReference<>();

        public TestParseCrossDeviceAuthenticationCallback() {}

        @Override
        public void onSuccess(CrossDeviceAuthenticatedMessage message) {
            mResultRef.set(message);
            mLatch.countDown();
        }

        @Override
        public void onError(int errorCode, String errorMessage) {
            mExceptionRef.set(new CrossDeviceAuthenticationException(errorCode, errorMessage));
            mLatch.countDown();
        }

        public CrossDeviceAuthenticatedMessage awaitOutcome()
                throws CrossDeviceAuthenticationException, InterruptedException {
            return awaitOutcome(TIMEOUT_MS);
        }

        public CrossDeviceAuthenticatedMessage awaitOutcome(long timeoutMillis)
                throws CrossDeviceAuthenticationException, InterruptedException {
            final boolean result = mLatch.await(timeoutMillis, TimeUnit.MILLISECONDS);
            if (result) {
                if (mResultRef.get() != null) {
                    return mResultRef.get();
                }
                if (mExceptionRef.get() != null) {
                    throw mExceptionRef.get();
                }
                throw new IllegalStateException(
                        "No result or error received inside callback proxy stub");
            }
            throw new IllegalStateException(
                    "OutcomeReceiver timed out waiting for callback. CountDownLatch count: "
                            + mLatch.getCount());
        }
    }

    private static class FakeClock extends Clock {
        private long mNowMillis = 100000000L;

        @Override
        public long millis() {
            return mNowMillis;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(mNowMillis);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.systemDefault();
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        public void advanceBy(long millis) {
            mNowMillis += millis;
        }
    }

    private static String getHash(Signature signature) {
        try {
            final MessageDigest md = MessageDigest.getInstance("SHA-256");
            final byte[] digest = md.digest(signature.toByteArray());
            final StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02X", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }



    private static SigningDetails createSigningDetails(List<Signature> signatures) {
        if (signatures == null || signatures.isEmpty()) {
            return SigningDetails.UNKNOWN;
        }
        return new SigningDetails(signatures.toArray(new Signature[0]),
                SigningDetails.SignatureSchemeVersion.UNKNOWN, null, null);
    }

    private PackageManager.Property createProperty(String name, String value) {
        return new PackageManager.Property(name, value, TEST_PACKAGE, null);
    }
}
