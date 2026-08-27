/*
 * Copyright 2020 The Android Open Source Project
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
package com.android.server.audio;

import static android.Manifest.permission.MANAGE_ASSISTANT_AUDIO;
import static android.Manifest.permission.MODIFY_PHONE_STATE;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC;
import static android.media.AudioManager.ADJUST_MUTE;
import static android.media.AudioManager.ADJUST_RAISE;
import static android.media.AudioManager.ADJUST_UNMUTE;
import static android.media.AudioManager.FLAG_ABSOLUTE_VOLUME;
import static android.media.AudioManager.FLAG_BLUETOOTH_ABS_VOLUME;
import static android.media.AudioManager.GET_DEVICES_INPUTS;
import static android.media.AudioSystem.MODE_ASSISTANT_CONVERSATION;
import static android.media.AudioSystem.PLATFORM_PC;
import static android.media.AudioSystem.STREAM_MUSIC;
import static android.media.AudioSystem.STREAM_NOTIFICATION;
import static android.media.AudioSystem.STREAM_RING;
import static android.media.audiopolicy.AudioProductStrategy.DEFAULT_ZONE_ID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManagerInternal;
import android.app.AppOpsManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.PermissionChecker;
import android.content.res.Resources;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioManager;
import android.media.AudioManagerInternal;
import android.media.AudioSystem;
import android.media.IAudioModeDispatcher;
import android.media.IVolumeController;
import android.os.Binder;
import android.os.IBinder;
import android.os.IpcDataCache;
import android.os.ParcelFileDescriptor;
import android.os.PermissionEnforcer;
import android.os.RemoteException;
import android.os.SharedMemory;
import android.os.UserHandle;
import android.os.test.TestLooper;
import android.permission.PermissionCheckerManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.util.IntArray;
import android.util.Log;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.MediumTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.media.flags.Flags;
import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@MediumTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class AudioServiceTest {
    private static final String TAG = "AudioServiceTest";

    static {
        try {
            System.loadLibrary("audioservicestestjni");
        } catch (UnsatisfiedLinkError e) {
            Log.w(TAG, "Could not load audioservicestestjni", e);
        }
    }

    private static final int MAX_MESSAGE_HANDLING_DELAY_MS = 100;
    private static final int DEFAULT_INPUT_GAIN_INDEX = 50;

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mContext;
    private AudioSystemAdapter mSpyAudioSystem;
    private SettingsAdapter mSettingsAdapter;
    private AudioVolumeGroupHelperBase mAudioVolumeGroupHelper;

    @Spy private NoOpSystemServerAdapter mSpySystemServer;
    @Mock private AudioStatsLogAdapter mAudioStats;
    @Mock private NotificationManager mMockNotificationManager;
    @Mock private AppOpsManager mMockAppOpsManager;
    @Mock private AudioPolicyFacade mMockAudioPolicy;
    @Mock private PermissionEnforcer mMockPermissionEnforcer;
    @Mock private AudioServerPermissionProvider mMockPermissionProvider;
    @Mock private PermissionCheckerManager mMockPermissionCheckerManager;

    // the class being unit-tested here
    private AudioService mAudioService;

    private TestLooper mTestLooper;

    @Before
    public void setUp() throws Exception {
        IpcDataCache.disableForTestMode();

        mTestLooper = new TestLooper();
        mContext = spy(ApplicationProvider.getApplicationContext());
        doNothing().when(mContext).sendStickyBroadcastAsUser(
                any(Intent.class), any(UserHandle.class));
        doNothing().when(mContext).sendBroadcastAsUser(
                any(Intent.class), any(UserHandle.class), any(), any());
        doReturn(mMockNotificationManager).when(mContext).getSystemService(
                Context.NOTIFICATION_SERVICE);
        when(mMockNotificationManager.isNotificationPolicyAccessGrantedForPackage(
                anyString())).thenReturn(true);
        doNothing().when(mContext).enforceCallingOrSelfPermission(
                anyString(), anyString());
        doAnswer(invocation -> mContext.checkCallingOrSelfPermission(invocation.getArgument(0)))
                .when(mContext).checkPermission(anyString(), anyInt(), anyInt());
        doReturn(Context.PERMISSION_CHECKER_SERVICE).when(mContext)
                .getSystemServiceName(PermissionCheckerManager.class);
        doReturn(mMockPermissionCheckerManager).when(mContext)
                .getSystemService(Context.PERMISSION_CHECKER_SERVICE);
        when(mMockPermissionCheckerManager.checkPermission(anyString(), any(), any(), anyBoolean(),
                anyBoolean(), anyBoolean(), anyInt())).thenAnswer(invocation -> {
                    String perm = invocation.getArgument(0);
                    if (mContext.checkCallingOrSelfPermission(perm) == PERMISSION_GRANTED) {
                        return PermissionChecker.PERMISSION_GRANTED;
                    }
                    return PermissionChecker.PERMISSION_HARD_DENIED;
                });
        mSpyAudioSystem = spy(new NoOpAudioSystemAdapter());
        mSettingsAdapter = new NoOpSettingsAdapter();
        mAudioVolumeGroupHelper = new AudioVolumeGroupHelperBase();
        when(mMockAppOpsManager.noteOp(anyInt(), anyInt(), anyString(), anyString(), anyString()))
                .thenReturn(AppOpsManager.MODE_ALLOWED);
        AudioService realAudioService = new AudioService(
                mContext, mSpyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                mTestLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider, r -> r.run());
        mTestLooper.dispatchAll();
        mAudioService = spy(realAudioService);
    }

    private void setupLocalServices() {
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        ActivityManagerInternal mockAMI = mock(ActivityManagerInternal.class);
        when(mockAMI.isSystemReady()).thenReturn(false);
        LocalServices.addService(ActivityManagerInternal.class, mockAMI);
        UserManagerInternal mockUMI = mock(UserManagerInternal.class);
        LocalServices.addService(UserManagerInternal.class, mockUMI);
    }

    private void setupAudioServiceForPc(boolean showNotificationSoundPreference) throws Exception {
        Resources mockResources = spy(mContext.getResources());
        doReturn(true).when(mockResources).getBoolean(
                eq(com.android.internal.R.bool.config_single_volume));
        doReturn(showNotificationSoundPreference).when(mockResources).getBoolean(
                eq(com.android.internal.R.bool.config_showNotificationSoundPreference));
        Context customContext = new ContextWrapper(mContext) {
            @Override
            public Resources getResources() {
                return mockResources;
            }
        };

        ((NoOpAudioSystemAdapter) mSpyAudioSystem).configurePlatformType(PLATFORM_PC);
        mTestLooper = new TestLooper();
        doReturn(true).when(mSpySystemServer).isPrivileged();
        setupLocalServices();
        mAudioService = new AudioService(customContext, mSpyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                mTestLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider, r -> r.run());
        mAudioService.setMuteAffectedStreams(AudioSystem.DEFAULT_MUTE_STREAMS_AFFECTED);
        mTestLooper.dispatchAll();
    }

    private void unmuteAndSetVolumeForMusicAndNotification() throws Exception {
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, ADJUST_UNMUTE, /*flags=*/0, "test", /*attributionTag=*/null);
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_NOTIFICATION, ADJUST_UNMUTE, /*flags=*/0, "test", /*attributionTag=*/null);
        mAudioService.setStreamVolume(STREAM_MUSIC, /*index=*/10, /*flags=*/0, "test");
        mAudioService.setStreamVolume(STREAM_NOTIFICATION, /*index=*/10, /*flags=*/0, "test");
        mTestLooper.dispatchAll();

        Assert.assertFalse("STREAM_MUSIC should not be muted",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertFalse("STREAM_NOTIFICATION should not be muted",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
    }

    @After
    public void tearDown() throws Exception {
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.removeServiceForTest(AudioManagerInternal.class);
    }

    /**
     * Test muting the mic reports the expected value, and the corresponding intent was fired
     * @throws Exception
     */
    @Test
    public void testMuteMicrophone() throws Exception {
        Log.i(TAG, "running testMuteMicrophone");
        Assert.assertNotNull(mAudioService);
        final NoOpAudioSystemAdapter testAudioSystem = (NoOpAudioSystemAdapter) mSpyAudioSystem;
        testAudioSystem.configureMuteMicrophoneToFail(false);
        for (boolean muted : new boolean[] { true, false}) {
            testAudioSystem.configureIsMicrophoneMuted(!muted);
            mAudioService.setMicrophoneMute(muted, mContext.getOpPackageName(),
                    UserHandle.getCallingUserId(), null);
            Assert.assertEquals("mic mute reporting wrong value",
                    muted, mAudioService.isMicrophoneMuted());
            // verify the intent for mic mute changed is supposed to be fired
            mTestLooper.dispatchAll();
            verify(mSpySystemServer, times(1))
                    .sendMicrophoneMuteChangedIntent();
            reset(mSpySystemServer);
        }
    }

    /**
     * Test muting the mic with simulated failure reports the expected value, and the corresponding
     * intent was fired
     * @throws Exception
     */
    @Test
    public void testMuteMicrophoneWhenFail() throws Exception {
        Log.i(TAG, "running testMuteMicrophoneWhenFail");
        Assert.assertNotNull(mAudioService);
        final NoOpAudioSystemAdapter testAudioSystem = (NoOpAudioSystemAdapter) mSpyAudioSystem;
        testAudioSystem.configureMuteMicrophoneToFail(true);
        for (boolean muted : new boolean[] { true, false}) {
            testAudioSystem.configureIsMicrophoneMuted(!muted);
            mAudioService.setMicrophoneMute(muted, mContext.getOpPackageName(),
                    UserHandle.getCallingUserId(), null);
            Assert.assertEquals("mic mute reporting wrong value",
                    !muted, mAudioService.isMicrophoneMuted());
            // verify the intent for mic mute changed is supposed to be fired
            mTestLooper.dispatchAll();
            verify(mSpySystemServer, times(1))
                    .sendMicrophoneMuteChangedIntent();
            reset(mSpySystemServer);
        }
    }

    @Test
    public void testRingNotifAlias() throws Exception {
        Log.i(TAG, "running testRingNotifAlias");
        Assert.assertNotNull(mAudioService);
        mTestLooper.dispatchAll(); // wait for full AudioService initialization

        // test with aliasing RING and NOTIFICATION
        mAudioService.setNotifAliasRingForTest(true);
        final int ringMaxVol = mAudioService.getStreamMaxVolume(STREAM_RING);
        final int ringMinVol = mAudioService.getStreamMinVolume(STREAM_RING);
        final int ringVol = ringMinVol + 1;
        // set a value for NOTIFICATION so it's not at the target test value (ringMaxVol)
        mAudioService.setStreamVolume(STREAM_NOTIFICATION,
                ringVol, 0, "bla");
        mAudioService.setStreamVolume(STREAM_RING, ringMaxVol, 0, "bla");
        mTestLooper.dispatchAll();
        Assert.assertEquals(ringMaxVol,
                mAudioService.getStreamVolume(STREAM_NOTIFICATION));

        // test with no aliasing between RING and NOTIFICATION
        mAudioService.setNotifAliasRingForTest(false);
        mAudioService.setStreamVolume(STREAM_RING, ringVol, 0, "bla");
        mAudioService.setStreamVolume(STREAM_NOTIFICATION, ringMaxVol, 0, "bla");
        Assert.assertEquals(ringVol, mAudioService.getStreamVolume(STREAM_RING));
        Assert.assertEquals(ringMaxVol, mAudioService.getStreamVolume(
                STREAM_NOTIFICATION));
    }

    @Test
    public void testAudioPolicyException() throws Exception {
        Log.i(TAG, "running testAudioPolicyException");
        Assert.assertNotNull(mAudioService);
        // Ensure that AudioPolicy inavailability doesn't bring down SystemServer
        when(mMockAudioPolicy.isHotwordStreamSupported(anyBoolean())).thenThrow(
                    new IllegalStateException(), new IllegalStateException());
        Assert.assertEquals(false, mAudioService.isHotwordStreamSupported(false));
        Assert.assertEquals(false, mAudioService.isHotwordStreamSupported(true));
    }

    /**
     * Test master mute setter and getter
     */
    @Test
    public void testMasterMute() throws Exception {
        Log.i(TAG, "running testMasterMute");
        Assert.assertNotNull(mAudioService);
        for (boolean mute : new boolean[] { true, false}) {
            boolean wasMute = mAudioService.isMasterMute();
            mAudioService.setMasterMute(mute, 0 /* flags */, mContext.getOpPackageName(),
                    UserHandle.getCallingUserId(), null);

            Assert.assertEquals("master mute reporting wrong value",
                    mute, mAudioService.isMasterMute());

            verify(mSpyAudioSystem, times(wasMute == mute ? 0 : 1)).setMasterMute(mute);
            /*
            // verify the intent for master mute changed is supposed to be fired
            verify(mSpySystemServer,
                    after(MAX_MESSAGE_HANDLING_DELAY_MS).times(wasMute == mute ? 0 : 1))
                    .broadcastMasterMuteStatus(mute);
            */
            reset(mSpySystemServer);
        }
    }

    /** Test input gain index setter and getter */
    @EnableFlags(Flags.FLAG_ENABLE_AUDIO_INPUT_DEVICE_ROUTING_AND_VOLUME_CONTROL)
    @Test
    public void testInputGainIndex() throws Exception {
        Log.i(TAG, "running testInputGainIndex");
        Assert.assertNotNull(mAudioService);

        IntArray internalDeviceTypes = new IntArray();
        int status = AudioSystem.getSupportedDeviceTypes(GET_DEVICES_INPUTS, internalDeviceTypes);
        if (status != AudioSystem.SUCCESS) {
            Log.e(TAG, "AudioSystem.getSupportedDeviceTypes(GET_DEVICES_INPUTS) failed. status:"
                    + status);
        }

        // Make sure TYPE_BUILTIN_MIC, aka DEVICE_IN_BUILTIN_MIC in terms of internal device type,
        // is supported.
        if (!internalDeviceTypes.contains(AudioSystem.DEVICE_IN_BUILTIN_MIC)) {
            return;
        }

        AudioDeviceAttributes ada =
                new AudioDeviceAttributes(
                        AudioDeviceAttributes.ROLE_INPUT, TYPE_BUILTIN_MIC, /* address= */ "");

        Assert.assertEquals(
                "default input gain index reporting wrong value",
                DEFAULT_INPUT_GAIN_INDEX,
                mAudioService.getInputGainIndex(ada));

        int inputGainIndex = 20;
        mAudioService.setInputGainIndex(ada, inputGainIndex);
        mTestLooper.dispatchAll();

        Assert.assertEquals(
                "input gain index reporting wrong value",
                inputGainIndex,
                mAudioService.getInputGainIndex(ada));
    }

    @Test
    public void testRttEnabled() throws Exception {
        Log.i(TAG, "running testRttEnabled");
        Assert.assertNotNull(mAudioService);

        mAudioService.setRttEnabled(true);
        Assert.assertTrue(mAudioService.isRttEnabled());

        mAudioService.setRttEnabled(false);
        Assert.assertFalse(mAudioService.isRttEnabled());
    }

    @Test
    @EnableFlags(android.media.audiopolicy.Flags.FLAG_MULTI_ZONE_AUDIO)
    public void testSetProductStrategiesZoneIdForUser() {
        int userId = 11;
        UserHandle userHandle = UserHandle.of(userId);
        int zoneId = DEFAULT_ZONE_ID + 1;

        int status = mAudioService.setProductStrategiesZoneIdForUser(userHandle, zoneId);

        verify(mSpyAudioSystem).setProductStrategiesZoneIdForUserId(eq(userId), eq(zoneId));
        Assert.assertEquals("Status for set product strategies mapping for zone " + zoneId,
                AudioSystem.AUDIO_STATUS_OK, status);
        Assert.assertEquals("User should be mapped for zone " + zoneId, userHandle,
                mAudioService.getUserHandleForZoneId(zoneId));
    }

    @Test
    @EnableFlags(android.media.audiopolicy.Flags.FLAG_MULTI_ZONE_AUDIO)
    public void testSetProductStrategiesZoneIdForUser_withAudioSystemFailure() {
        int userId = 11;
        UserHandle userHandle = UserHandle.of(userId);
        int zoneId = DEFAULT_ZONE_ID + 1;
        NoOpAudioSystemAdapter testAudioSystem = (NoOpAudioSystemAdapter) mSpyAudioSystem;
        testAudioSystem.configureFailOnSetProductStrategiesZoneIdForUserId(true);

        int status = mAudioService.setProductStrategiesZoneIdForUser(userHandle, zoneId);

        verify(mSpyAudioSystem).setProductStrategiesZoneIdForUserId(eq(userId), eq(zoneId));
        Assert.assertEquals("Error status for set product strategies mapping for zone " + zoneId,
                AudioSystem.AUDIO_STATUS_ERROR, status);
        Assert.assertEquals("User should not be mapped for zone " + zoneId,
                UserHandle.of(UserHandle.USER_NULL), mAudioService.getUserHandleForZoneId(zoneId));
    }

    @Test
    @EnableFlags(android.media.audiopolicy.Flags.FLAG_MULTI_ZONE_AUDIO)
    public void testgetUserHandleForZoneId_withoutMapping() {
        int zoneId = DEFAULT_ZONE_ID + 1;

        Assert.assertEquals("Zone should be mapped to current user",
                UserHandle.of(UserHandle.USER_NULL), mAudioService.getUserHandleForZoneId(zoneId));
    }

    @Test
    @EnableFlags(android.media.audiopolicy.Flags.FLAG_MULTI_ZONE_AUDIO)
    public void testgetUserHandleForZoneId_afterUserToZoneReset() {
        int userId = 11;
        UserHandle userHandle = UserHandle.of(userId);
        int zoneId = DEFAULT_ZONE_ID + 1;
        mAudioService.setProductStrategiesZoneIdForUser(userHandle, zoneId);
        mAudioService.resetProductStrategiesZoneIdForUser(userHandle);

        Assert.assertEquals("Unset zone should not be mapped to current user",
                UserHandle.of(UserHandle.USER_NULL), mAudioService.getUserHandleForZoneId(zoneId));
    }

    @Test
    @EnableFlags(android.media.audiopolicy.Flags.FLAG_MULTI_ZONE_AUDIO)
    public void testResetProductStrategiesZoneIdForUser() {
        int userId = 11;
        UserHandle userHandle = UserHandle.of(userId);
        int zoneId = DEFAULT_ZONE_ID + 1;
        mAudioService.setProductStrategiesZoneIdForUser(userHandle, zoneId);

        int status = mAudioService.resetProductStrategiesZoneIdForUser(userHandle);

        verify(mSpyAudioSystem).resetProductStrategiesZoneIdForUserId(eq(userId));
        Assert.assertEquals("Status for reset zone " + zoneId, AudioSystem.AUDIO_STATUS_OK,
                status);
    }

    @Test
    @EnableFlags(android.media.audiopolicy.Flags.FLAG_MULTI_ZONE_AUDIO)
    public void testResetProductStrategiesZoneIdForUser_forUnsetUser() {
        int userId = 11;
        UserHandle userHandle = UserHandle.of(userId);

        int status = mAudioService.resetProductStrategiesZoneIdForUser(userHandle);

        Assert.assertEquals("Status for reset zone for unset user",
                AudioSystem.AUDIO_STATUS_ERROR, status);
    }

    @Test
    public void adjustStreamVolume_withAbsVolFlagOnNonAbsDevice_volumeUnchanged() {
        final int stream = STREAM_MUSIC;
        final int testVolume = 5;
        mAudioService.setStreamVolume(stream, testVolume, 0, "test");
        mTestLooper.dispatchAll();
        Assert.assertEquals("Failed to set initial volume",
                testVolume, mAudioService.getStreamVolume(stream));

        // Call adjustStreamVolume with FLAG_ABSOLUTE_VOLUME, which should be ignored for a
        // non-absolute volume device.
        mAudioService.adjustStreamVolumeWithAttribution(
                stream, ADJUST_RAISE, FLAG_ABSOLUTE_VOLUME, "test", null);
        mTestLooper.dispatchAll();

        // Verify volume did not change.
        Assert.assertEquals(
                "Volume should not change for non-abs device with FLAG_ABSOLUTE_VOLUME",
                testVolume, mAudioService.getStreamVolume(stream));

        // Call adjustStreamVolume with FLAG_BLUETOOTH_ABS_VOLUME, which should also be ignored.
        mAudioService.adjustStreamVolumeWithAttribution(
                stream, ADJUST_RAISE, FLAG_BLUETOOTH_ABS_VOLUME, "test", null);
        mTestLooper.dispatchAll();

        // Verify volume did not change.
        Assert.assertEquals(
                "Volume should not change for non-abs device with FLAG_BLUETOOTH_ABS_VOLUME",
                testVolume, mAudioService.getStreamVolume(stream));
    }

    @Test
    public void setStreamVolume_withAbsVolFlagOnNonAbsDevice_volumeUnchanged() {
        final int stream = STREAM_MUSIC;
        final int initialVolume = 5;
        final int targetVolume = 10;
        mAudioService.setStreamVolume(stream, initialVolume, 0, "test");
        mTestLooper.dispatchAll();
        Assert.assertEquals("Failed to set initial volume",
                initialVolume, mAudioService.getStreamVolume(stream));

        // Call setStreamVolume with FLAG_ABSOLUTE_VOLUME, which should be ignored for a
        // non-absolute volume device.
        mAudioService.setStreamVolumeWithAttribution(
                stream, targetVolume, FLAG_ABSOLUTE_VOLUME, "test", null);
        mTestLooper.dispatchAll();

        // Verify volume did not change.
        Assert.assertEquals(
                "Volume should not change for non-abs device with FLAG_ABSOLUTE_VOLUME",
                initialVolume, mAudioService.getStreamVolume(stream));

        // Call setStreamVolume with FLAG_BLUETOOTH_ABS_VOLUME, which should also be ignored.
        mAudioService.setStreamVolumeWithAttribution(
                stream, targetVolume, FLAG_BLUETOOTH_ABS_VOLUME, "test", null);
        mTestLooper.dispatchAll();

        // Verify volume did not change.
        Assert.assertEquals(
                "Volume should not change for non-abs device with FLAG_BLUETOOTH_ABS_VOLUME",
                initialVolume, mAudioService.getStreamVolume(stream));
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_MUTE_NOT_ALIASED_PC)
    public void testMuteNotAliasedOnPc() throws Exception {
        ((NoOpAudioSystemAdapter) mSpyAudioSystem).configurePlatformType(PLATFORM_PC);
        mTestLooper = new TestLooper();
        mAudioService = new AudioService(mContext, mSpyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                mTestLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider, r -> r.run());
        mAudioService.setMuteAffectedStreams(AudioSystem.DEFAULT_MUTE_STREAMS_AFFECTED);
        mTestLooper.dispatchAll();

        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, ADJUST_UNMUTE, /*flags=*/0, "test", /*attributionTag=*/null);
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_NOTIFICATION, ADJUST_UNMUTE, /*flags=*/0, "test", /*attributionTag=*/null);
        mAudioService.setStreamVolume(STREAM_MUSIC, /*index=*/10, /*flags=*/0, "test");
        mAudioService.setStreamVolume(STREAM_NOTIFICATION, /*index=*/10, /*flags=*/0, "test");
        mTestLooper.dispatchAll();

        Assert.assertFalse("STREAM_MUSIC should not be muted",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertFalse("STREAM_NOTIFICATION should not be muted",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));

        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_NOTIFICATION, ADJUST_MUTE, /*flags=*/0, "test", /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_NOTIFICATION should be muted",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
        Assert.assertFalse("STREAM_MUSIC should not be muted",
                mAudioService.isStreamMute(STREAM_MUSIC));

        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, ADJUST_MUTE, /*flags=*/0, "test", /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_MUSIC should be muted", mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertTrue("STREAM_NOTIFICATION should be muted",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));

        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_NOTIFICATION, ADJUST_UNMUTE, /*flags=*/0, "test", /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertFalse("STREAM_NOTIFICATION should not be muted",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
        Assert.assertTrue("STREAM_MUSIC should be muted", mAudioService.isStreamMute(STREAM_MUSIC));
    }

    @Test
    public void testNotificationSoundPreference_updatesAffectedStreams() throws Exception {
        mSetFlagsRule.enableFlags(
                com.android.systemui.shared.Flags.FLAG_NOTIFICATION_SOUND_ENABLED_PREFERENCE);
        Resources mockResources = spy(mContext.getResources());
        doReturn(true).when(mockResources).getBoolean(
                eq(com.android.internal.R.bool.config_showNotificationSoundPreference));
        doReturn(true).when(mockResources).getBoolean(
                eq(com.android.internal.R.bool.config_single_volume));
        Context customContext = new ContextWrapper(mContext) {
            @Override
            public Resources getResources() {
                return mockResources;
            }
        };

        ((NoOpAudioSystemAdapter) mSpyAudioSystem).configurePlatformType(PLATFORM_PC);
        TestLooper testLooper = new TestLooper();
        AudioService audioService = new AudioService(customContext, mSpyAudioSystem,
                mSpySystemServer, mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper,
                mMockAudioPolicy, testLooper.getLooper(), mMockAppOpsManager,
                mMockPermissionEnforcer, mMockPermissionProvider, r -> r.run());
        testLooper.dispatchAll();

        Assert.assertTrue("STREAM_NOTIFICATION should be affected by ringer mode on single "
                        + "volume device with preference enabled",
                audioService.isStreamAffectedByRingerMode(STREAM_NOTIFICATION));

        // Verify it returns false when preference is disabled
        doReturn(false).when(mockResources).getBoolean(
                eq(com.android.internal.R.bool.config_showNotificationSoundPreference));
        AudioService audioServiceDisabled = new AudioService(customContext, mSpyAudioSystem,
                mSpySystemServer, mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper,
                mMockAudioPolicy, testLooper.getLooper(), mMockAppOpsManager,
                mMockPermissionEnforcer, mMockPermissionProvider, r -> r.run());
        testLooper.dispatchAll();

        Assert.assertFalse("STREAM_NOTIFICATION should not be affected by ringer mode when "
                        + "preference is disabled",
                audioServiceDisabled.isStreamAffectedByRingerMode(STREAM_NOTIFICATION));
    }

    @Test
    public void testSetMode_withCallMode() throws Exception {
        Log.i(TAG, "running testSetMode");
        Assert.assertNotNull(mAudioService);
        var binder = new Binder();
        var packageName = mContext.getPackageName();
        var modeListener = new TestModeChangeListener();
        mAudioService.registerModeDispatcher(modeListener);
        var statsToken = new Binder();
        when(mAudioStats.onModeChangeStart(anyString(), anyInt(), anyInt()))
                .thenReturn(statsToken);

        mAudioService.setMode(AudioManager.MODE_IN_CALL, binder, packageName);

        mTestLooper.dispatchAll();
        int dispatchMode = modeListener.waitForModeChange();
        Assert.assertEquals("Dispatched audio mode reporting wrong value",
                AudioManager.MODE_IN_CALL, dispatchMode);
        Assert.assertEquals("Audio mode reporting wrong value",
                AudioManager.MODE_IN_CALL, mAudioService.getMode());
        verify(mAudioStats).onModeChangeStart(eq(packageName), anyInt(),
                eq(AudioManager.MODE_IN_CALL));
        verify(mAudioStats).onModeChangeEnd(statsToken);
    }

    @Test
    public void testSetMode_withAudioSystemFailure() throws Exception {
        Log.i(TAG, "running testSetMode_withAudioSystemFailure");
        Assert.assertNotNull(mAudioService);
        var binder = new Binder();
        var packageName = mContext.getPackageName();
        var modeListener = new TestModeChangeListener();
        mAudioService.registerModeDispatcher(modeListener);
        var statsToken = new Binder();
        when(mAudioStats.onModeChangeStart(anyString(), anyInt(), anyInt()))
                .thenReturn(statsToken);
        NoOpAudioSystemAdapter testAudioSystem = (NoOpAudioSystemAdapter) mSpyAudioSystem;
        testAudioSystem.configureSetPhoneStateToFail(true);

        mAudioService.setMode(AudioManager.MODE_IN_CALL, binder, packageName);

        mTestLooper.dispatchAll();
        int dispatchMode = modeListener.waitForModeChange();
        Assert.assertEquals("Mode change should not have been dispatched",
                AudioManager.MODE_INVALID, dispatchMode);
        verify(mSpyAudioSystem).setPhoneState(eq(AudioManager.MODE_IN_CALL), anyInt());
        verify(mAudioStats).onModeChangeStart(eq(packageName), anyInt(),
                eq(AudioManager.MODE_IN_CALL));
        verify(mAudioStats).onModeChangeCancel(statsToken);
    }

    @Test
    public void testSetMode_withAssistantConversationBypass() throws Exception {
        Log.i(TAG, "running testSetMode_withAssistantConversationBypass");
        Assert.assertNotNull(mAudioService);
        var binder = new Binder();
        var packageName = mContext.getPackageName();
        var modeListener = new TestModeChangeListener();
        mAudioService.registerModeDispatcher(modeListener);
        var statsToken = new Binder();
        when(mAudioStats.onModeChangeStart(anyString(), anyInt(), anyInt()))
                .thenReturn(statsToken);
        when(mContext.checkCallingOrSelfPermission(MANAGE_ASSISTANT_AUDIO))
                .thenReturn(PERMISSION_GRANTED);
        NoOpAudioSystemAdapter testAudioSystem = (NoOpAudioSystemAdapter) mSpyAudioSystem;
        testAudioSystem.configureSetPhoneStateToFail(true);

        mAudioService.setMode(MODE_ASSISTANT_CONVERSATION, binder, packageName);

        mTestLooper.dispatchAll();
        int dispatchMode = modeListener.waitForModeChange();
        Assert.assertEquals("Dispatched audio mode reporting wrong value",
                MODE_ASSISTANT_CONVERSATION, dispatchMode);
        verify(mSpyAudioSystem).setPhoneState(eq(MODE_ASSISTANT_CONVERSATION), anyInt());
        verify(mAudioStats).onModeChangeStart(eq(packageName), anyInt(),
                eq(MODE_ASSISTANT_CONVERSATION));
        verify(mAudioStats).onModeChangeEnd(statsToken);
    }

    @Test
    public void testSetMode_assistantConversationToInCallToNormal() throws Exception {
        Log.i(TAG, "running testSetMode_assistantConversationToInCallToNormal");
        Assert.assertNotNull(mAudioService);
        var assistantBinder = new Binder();
        var telecomBinder = new Binder();
        var packageName = mContext.getPackageName();

        // Mock permissions
        when(mContext.checkCallingOrSelfPermission(MANAGE_ASSISTANT_AUDIO))
                .thenReturn(PERMISSION_GRANTED);
        when(mContext.checkCallingOrSelfPermission(MODIFY_PHONE_STATE))
                .thenReturn(PERMISSION_GRANTED);

        // Configure setPhoneState behavior:
        // Fail for MODE_ASSISTANT_CONVERSATION (simulating native rejection if it were called),
        // succeed for others.
        doReturn(AudioSystem.AUDIO_STATUS_ERROR).when(mSpyAudioSystem)
                .setPhoneState(eq(MODE_ASSISTANT_CONVERSATION), anyInt());
        doReturn(AudioSystem.AUDIO_STATUS_OK).when(mSpyAudioSystem)
                .setPhoneState(eq(AudioManager.MODE_IN_CALL), anyInt());
        doReturn(AudioSystem.AUDIO_STATUS_OK).when(mSpyAudioSystem)
                .setPhoneState(eq(AudioManager.MODE_NORMAL), anyInt());

        int assistantPid = 10001;
        int assistantUid = 10001;
        int telecomPid = 10002;
        int telecomUid = 10002;

        // 1. Assistant sets MODE_ASSISTANT_CONVERSATION
        doReturn(assistantPid).when(mAudioService).getCallingPidForTest();
        doReturn(assistantUid).when(mAudioService).getCallingUidForTest();
        mAudioService.setMode(MODE_ASSISTANT_CONVERSATION, assistantBinder, packageName);
        mTestLooper.dispatchAll();
        Assert.assertEquals(MODE_ASSISTANT_CONVERSATION, mAudioService.getMode());

        // 2. Telecom sets MODE_IN_CALL
        doReturn(telecomPid).when(mAudioService).getCallingPidForTest();
        doReturn(telecomUid).when(mAudioService).getCallingUidForTest();
        mAudioService.setMode(AudioManager.MODE_IN_CALL, telecomBinder, packageName);
        mTestLooper.dispatchAll();
        Assert.assertEquals(AudioManager.MODE_IN_CALL, mAudioService.getMode());

        // 3. Telecom resets to MODE_NORMAL (releases Telecom handler)
        doReturn(telecomPid).when(mAudioService).getCallingPidForTest();
        doReturn(telecomUid).when(mAudioService).getCallingUidForTest();
        mAudioService.setMode(AudioManager.MODE_NORMAL, telecomBinder, packageName);
        mTestLooper.dispatchAll();
        // Java mode should return to MODE_ASSISTANT_CONVERSATION
        Assert.assertEquals(MODE_ASSISTANT_CONVERSATION, mAudioService.getMode());

        // Verify native calls:
        // With the new fallback fix, we try to set MODE_ASSISTANT_CONVERSATION (7) first.
        // It fails, and then we fall back to MODE_NORMAL (0).
        // So we expect:
        // - setPhoneState(7) called 2 times (once for initial set, once for restore)
        // - setPhoneState(2) called 1 time (for MODE_IN_CALL)
        // - setPhoneState(0) called 2 times (as fallbacks for the failed 7 calls)
        verify(mSpyAudioSystem, times(2)).setPhoneState(eq(MODE_ASSISTANT_CONVERSATION), anyInt());
        verify(mSpyAudioSystem, times(1)).setPhoneState(eq(AudioManager.MODE_IN_CALL), anyInt());
        verify(mSpyAudioSystem, times(2)).setPhoneState(eq(AudioManager.MODE_NORMAL), anyInt());
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_ASHA_RINGER_VIBRATE_FIX)
    public void testUpdateStreamMuteFromRingerMode_ashaActiveInVibrateMode_setsForceUseToBtAsha()
            throws Exception {
        mAudioService.updateBtCommDeviceActive(AudioService.BT_COMM_DEVICE_ACTIVE_HA);
        mTestLooper.dispatchAll();

        mAudioService.setRingerModeInternal(AudioManager.RINGER_MODE_VIBRATE, "test");
        mTestLooper.dispatchAll();

        verify(mSpyAudioSystem).setForceUse(
                eq(AudioSystem.FOR_VIBRATE_RINGING),
                eq(AudioSystem.FORCE_BT_ASHA));
    }

    @Test
    public void testUpdateStreamMuteFromRingerMode_bleActiveInVibrateMode_setsForceUseToBtBle()
            throws Exception {
        mAudioService.updateBtCommDeviceActive(AudioService.BT_COMM_DEVICE_ACTIVE_BLE_HEADSET);
        mTestLooper.dispatchAll();

        mAudioService.setRingerModeInternal(AudioManager.RINGER_MODE_VIBRATE, "test");
        mTestLooper.dispatchAll();

        verify(mSpyAudioSystem).setForceUse(
                eq(AudioSystem.FOR_VIBRATE_RINGING),
                eq(AudioSystem.FORCE_BT_BLE));
    }

    @Test
    public void testUpdateStreamMuteFromRingerMode_scoActiveInVibrateMode_setsForceUseToBtSco()
            throws Exception {
        mAudioService.updateBtCommDeviceActive(AudioService.BT_COMM_DEVICE_ACTIVE_SCO);
        mTestLooper.dispatchAll();

        mAudioService.setRingerModeInternal(AudioManager.RINGER_MODE_VIBRATE, "test");
        mTestLooper.dispatchAll();

        verify(mSpyAudioSystem).setForceUse(
                eq(AudioSystem.FOR_VIBRATE_RINGING),
                eq(AudioSystem.FORCE_BT_SCO));
    }

    @Test
    public void testUpdateStreamMuteFromRingerMode_normalMode_setsForceUseToForceNone()
            throws Exception {
        mAudioService.updateBtCommDeviceActive(AudioService.BT_COMM_DEVICE_ACTIVE_BLE_HEADSET);
        mTestLooper.dispatchAll();
        reset(mSpyAudioSystem);

        mAudioService.setRingerModeInternal(AudioManager.RINGER_MODE_NORMAL, "test");
        mTestLooper.dispatchAll();

        verify(mSpyAudioSystem).setForceUse(
                eq(AudioSystem.FOR_VIBRATE_RINGING),
                eq(AudioSystem.FORCE_NONE));
    }

    private static class TestModeChangeListener extends IAudioModeDispatcher.Stub {

        private final CountDownLatch mLatch = new CountDownLatch(1);
        private int mAudioMode = AudioManager.MODE_INVALID;

        @Override
        public void dispatchAudioModeChanged(int audioMode) throws RemoteException {
            mAudioMode = audioMode;
            mLatch.countDown();
        }

        int waitForModeChange() throws Exception {
            mLatch.await(100, TimeUnit.MILLISECONDS);
            return mAudioMode;
        }
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_MUTE_NOT_ALIASED_PC)
    public void testToggleMuteOnPc() throws Exception {
        setupAudioServiceForPc(false);

        // Unmute and set volume for some streams
        int[] streams = {STREAM_MUSIC, STREAM_NOTIFICATION, STREAM_RING};
        for (int stream : streams) {
            mAudioService.adjustStreamVolumeWithAttribution(
                    stream, ADJUST_UNMUTE, /*flags=*/0, "test", /*attributionTag=*/null);
            mAudioService.setStreamVolume(stream, /*index=*/10, /*flags=*/0, "test");
        }
        mTestLooper.dispatchAll();

        // Verify they are not muted
        for (int stream : streams) {
            Assert.assertFalse("Stream " + stream + " should not be muted",
                    mAudioService.isStreamMute(stream));
        }

        // Toggle mute on STREAM_MUSIC (which is active/unmuted) -> should mute ALL streams
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        // Verify all are muted
        for (int stream : streams) {
            Assert.assertTrue("Stream " + stream + " should be muted",
                    mAudioService.isStreamMute(stream));
        }
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_MUTE_NOT_ALIASED_PC)
    public void testToggleUnmuteOnPcKeepZenMode() throws Exception {
        setupAudioServiceForPc(false);
        unmuteAndSetVolumeForMusicAndNotification();
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_RING, ADJUST_UNMUTE, /*flags=*/0, "test",
                /*attributionTag=*/null);
        mAudioService.setStreamVolume(STREAM_RING, /*index=*/10, /*flags=*/0, "test");

        Assert.assertFalse("STREAM_RING should not be muted",
                mAudioService.isStreamMute(STREAM_RING));

        // Configure Zen mode to Priority Only, muting ringer but not media
        when(mMockNotificationManager.getZenMode())
                .thenReturn(Settings.Global.ZEN_MODE_IMPORTANT_INTERRUPTIONS);
        NotificationManager.Policy policy = new NotificationManager.Policy(
                NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA,
                0, 0, 0, 0, 0);
        when(mMockNotificationManager.getConsolidatedNotificationPolicy()).thenReturn(policy);

        // Set mSystemReady = true
        mAudioService.setSystemReadyForTesting();

        // Call updateRingerAndZenModeAffectedStreams() and
        // updateStreamMuteFromRingerMode() to update Zen affected streams
        mAudioService.updateRingerAndZenModeAffectedStreamsForTesting();
        mAudioService.updateStreamMuteFromRingerModeForTesting();
        mTestLooper.dispatchAll();

        // Verify RING and NOTIFICATION are muted by Zen mode
        Assert.assertTrue("STREAM_RING should be muted by Zen mode",
                mAudioService.isStreamMute(STREAM_RING));
        Assert.assertTrue("STREAM_NOTIFICATION should be muted by Zen mode",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
        Assert.assertFalse("STREAM_MUSIC should not be muted",
                mAudioService.isStreamMute(STREAM_MUSIC));

        // Mute MUSIC as well (e.g. via toggle mute)
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_MUSIC should be muted", mAudioService.isStreamMute(STREAM_MUSIC));

        // Toggle unmute via STREAM_MUSIC (which is currently muted)
        // This should unmute STREAM_MUSIC, but NOT STREAM_RING or STREAM_NOTIFICATION
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertFalse("STREAM_MUSIC should be unmuted",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertTrue("STREAM_RING should remain muted",
                mAudioService.isStreamMute(STREAM_RING));
        Assert.assertTrue("STREAM_NOTIFICATION should remain muted",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
    }

    @Test
    @EnableFlags({
            com.android.media.audio.Flags.FLAG_MUTE_NOT_ALIASED_PC,
            com.android.systemui.shared.Flags.FLAG_NOTIFICATION_SOUND_ENABLED_PREFERENCE
    })
    public void testToggleUnmuteOnPcKeepRingerMutePc() throws Exception {
        setupAudioServiceForPc(true);
        unmuteAndSetVolumeForMusicAndNotification();

        // Set ringer mode to VIBRATE. This should mute STREAM_NOTIFICATION
        // (since it is affected by ringer mode when preference is enabled)
        mAudioService.setRingerModeExternal(AudioManager.RINGER_MODE_VIBRATE, "test");
        mTestLooper.dispatchAll();

        // Verify STREAM_NOTIFICATION is muted by ringer mode
        Assert.assertTrue("STREAM_NOTIFICATION should be muted by ringer mode",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
        Assert.assertFalse("STREAM_MUSIC should not be muted",
                mAudioService.isStreamMute(STREAM_MUSIC));

        // Mute MUSIC as well (e.g. via toggle mute)
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_MUSIC should be muted", mAudioService.isStreamMute(STREAM_MUSIC));

        // Toggle unmute via STREAM_MUSIC (which is currently muted)
        // This should unmute STREAM_MUSIC, but NOT STREAM_NOTIFICATION
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertFalse("STREAM_MUSIC should be unmuted",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertTrue("STREAM_NOTIFICATION should remain muted",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
    }

    @Test
    @EnableFlags({
            com.android.media.audio.Flags.FLAG_MUTE_NOT_ALIASED_PC,
            com.android.systemui.shared.Flags.FLAG_NOTIFICATION_SOUND_ENABLED_PREFERENCE
    })
    public void testRingerModeUnmuteKeepToggleMutePc() throws Exception {
        setupAudioServiceForPc(true);
        unmuteAndSetVolumeForMusicAndNotification();

        // Set ringer mode to VIBRATE. This should mute STREAM_NOTIFICATION
        mAudioService.setRingerModeExternal(AudioManager.RINGER_MODE_VIBRATE, "test");
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_NOTIFICATION should be muted by ringer mode",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
        Assert.assertFalse("STREAM_MUSIC should not be muted",
                mAudioService.isStreamMute(STREAM_MUSIC));

        // Toggle mute via STREAM_MUSIC (which is currently NOT muted)
        // On PC, this should mute ALL streams (including MUSIC and NOTIFICATION)
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_MUSIC should be muted by toggle mute",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertTrue("STREAM_NOTIFICATION should be muted by toggle mute",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));

        // Unmute ringer mode (set to NORMAL).
        // This should theoretically unmute STREAM_NOTIFICATION from ringer mode perspective,
        // but it should REMAIN muted because it is still muted by the global toggle mute.
        mAudioService.setRingerModeExternal(AudioManager.RINGER_MODE_NORMAL, "test");
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_MUSIC should remain muted by toggle mute",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertTrue("STREAM_NOTIFICATION should remain muted by toggle mute",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
    }

    @Test
    @EnableFlags({com.android.media.audio.Flags.FLAG_MUTE_NOT_ALIASED_PC})
    public void testToggleMuteActiveVsNonActiveStreamOnPc() throws Exception {
        setupAudioServiceForPc(true);
        unmuteAndSetVolumeForMusicAndNotification();

        // Toggle mute on active stream (STREAM_MUSIC)
        // This should mute ALL streams
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_MUSIC should be muted by toggle mute on active stream",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertTrue("STREAM_NOTIFICATION should be muted by toggle mute on active stream",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));

        // Unmute all to reset
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertFalse("STREAM_MUSIC should be unmuted",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertFalse("STREAM_NOTIFICATION should be unmuted",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));

        // Toggle mute on non-active stream (STREAM_NOTIFICATION)
        // This should ONLY mute STREAM_NOTIFICATION
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_NOTIFICATION, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY,
                "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_NOTIFICATION should be muted by toggle mute on non-active stream",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
        Assert.assertFalse("STREAM_MUSIC should remain unmuted",
                mAudioService.isStreamMute(STREAM_MUSIC));
    }

    @Test
    @EnableFlags({com.android.media.audio.Flags.FLAG_MUTE_NOT_ALIASED_PC})
    public void testUnmuteActiveStreamAfterToggleMuteUnmutesAll() throws Exception {
        setupAudioServiceForPc(true);
        unmuteAndSetVolumeForMusicAndNotification();

        // Toggle mute on active stream (STREAM_MUSIC) -> mutes ALL
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_MUSIC should be muted",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertTrue("STREAM_NOTIFICATION should be muted",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));

        // Unmute active stream (STREAM_MUSIC) via ADJUST_UNMUTE -> should unmute ALL
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, /*flags=*/0, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertFalse("STREAM_MUSIC should be unmuted by ADJUST_UNMUTE",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertFalse("STREAM_NOTIFICATION should be unmuted by ADJUST_UNMUTE",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));

        // Toggle mute again to test ADJUST_RAISE
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_MUSIC should be muted again",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertTrue("STREAM_NOTIFICATION should be muted again",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));

        // Unmute active stream (STREAM_MUSIC) via ADJUST_RAISE -> should unmute ALL
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_RAISE, /*flags=*/0, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertFalse("STREAM_MUSIC should be unmuted by ADJUST_RAISE",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertFalse("STREAM_NOTIFICATION should be unmuted by ADJUST_RAISE on active stream",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));

        // Toggle mute again to test setStreamVolume with index > 0
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_FROM_KEY, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_MUSIC should be muted again for setStreamVolume test",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertTrue("STREAM_NOTIFICATION should be muted for setStreamVolume test",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));

        // Unmute active stream (STREAM_MUSIC) via setStreamVolume > 0 -> should unmute ALL
        mAudioService.setStreamVolume(STREAM_MUSIC, /*index=*/5, /*flags=*/0, "test");
        mTestLooper.dispatchAll();

        Assert.assertFalse("STREAM_MUSIC should be unmuted by setStreamVolume",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertFalse("STREAM_NOTIFICATION should be unmuted by setStreamVolume on active",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
    }

    @Test
    @EnableFlags({com.android.media.audio.Flags.FLAG_MUTE_NOT_ALIASED_PC})
    public void testToggleMuteWithoutFlagDoesNotMuteAllOnPc() throws Exception {
        setupAudioServiceForPc(true);
        unmuteAndSetVolumeForMusicAndNotification();

        // Toggle mute on STREAM_MUSIC WITHOUT FLAG_FROM_KEY
        // This should ONLY mute STREAM_MUSIC, not STREAM_NOTIFICATION
        mAudioService.adjustStreamVolumeWithAttribution(
                STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, /*flags=*/0, "test",
                /*attributionTag=*/null);
        mTestLooper.dispatchAll();

        Assert.assertTrue("STREAM_MUSIC should be muted",
                mAudioService.isStreamMute(STREAM_MUSIC));
        Assert.assertFalse("STREAM_NOTIFICATION should remain unmuted",
                mAudioService.isStreamMute(STREAM_NOTIFICATION));
    }

    @Test
    public void testGetRegisteredPolicyMixes_withoutPermission_throwsSecurityException() {
        doThrow(new SecurityException("Permission denied"))
                .when(mMockPermissionEnforcer)
                .enforcePermission(eq(android.Manifest.permission.MODIFY_AUDIO_ROUTING),
                        any(android.content.AttributionSource.class));
        doThrow(new SecurityException("Permission denied"))
                .when(mMockPermissionEnforcer)
                .enforcePermission(eq(android.Manifest.permission.MODIFY_AUDIO_ROUTING),
                        anyInt(), anyInt());

        Assert.assertThrows(SecurityException.class,
                () -> mAudioService.getRegisteredPolicyMixes());
    }

    @Test
    public void testGetRegisteredPolicyMixes_withPermission_succeeds() {
        Assert.assertNotNull(mAudioService.getRegisteredPolicyMixes());
    }


    private AudioService createAudioServiceWithCameraSoundForced() {
        mTestLooper = new TestLooper();
        setupLocalServices();
        AudioService audioService = new AudioService(mContext, mSpyAudioSystem,
                mSpySystemServer, mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper,
                mMockAudioPolicy, mTestLooper.getLooper(), mMockAppOpsManager,
                mMockPermissionEnforcer, mMockPermissionProvider, r -> r.run());
        mTestLooper.dispatchAll();
        audioService.mCameraSoundForced.set(true);
        return audioService;
    }

    @Test
    public void testCameraSoundEnforced_ringVolumeChangesDoNotAffectEnforcedStream()
            throws Exception {
        AudioService audioService = createAudioServiceWithCameraSoundForced();
        final int maxIndex = audioService.getStreamMaxVolume(
                AudioSystem.STREAM_SYSTEM_ENFORCED);

        audioService.setStreamVolume(STREAM_RING, 0, 0, "test");
        mTestLooper.dispatchAll();
        Assert.assertEquals("STREAM_SYSTEM_ENFORCED should remain at max index when RING is 0",
                maxIndex, audioService.getStreamVolume(AudioSystem.STREAM_SYSTEM_ENFORCED));

        audioService.setStreamVolume(STREAM_RING, 1, 0, "test");
        mTestLooper.dispatchAll();
        Assert.assertEquals("STREAM_SYSTEM_ENFORCED should remain at max index when RING is 1",
                maxIndex, audioService.getStreamVolume(AudioSystem.STREAM_SYSTEM_ENFORCED));
    }

    @Test
    public void testCameraSoundEnforced_ringMuteDoesNotMuteEnforcedStream() throws Exception {
        AudioService audioService = createAudioServiceWithCameraSoundForced();
        final int maxIndex = audioService.getStreamMaxVolume(
                AudioSystem.STREAM_SYSTEM_ENFORCED);

        audioService.adjustStreamVolume(STREAM_RING, ADJUST_MUTE, 0, "test");
        mTestLooper.dispatchAll();
        Assert.assertEquals("STREAM_SYSTEM_ENFORCED should remain at max index when RING is muted",
                maxIndex, audioService.getStreamVolume(AudioSystem.STREAM_SYSTEM_ENFORCED));
        Assert.assertFalse("STREAM_SYSTEM_ENFORCED should not be muted when RING is muted",
                audioService.isStreamMute(AudioSystem.STREAM_SYSTEM_ENFORCED));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testCameraSoundEnforced_setAllIndexesToMaxDoesNotChangeRingVolume()
            throws Exception {
        AudioService audioService = createAudioServiceWithCameraSoundForced();
        final int maxIndex = audioService.getStreamMaxVolume(
                AudioSystem.STREAM_SYSTEM_ENFORCED);

        audioService.setStreamVolume(STREAM_RING, 3, 0, "test");
        mTestLooper.dispatchAll();
        Assert.assertEquals("STREAM_RING should be set to 3",
                3, audioService.getStreamVolume(STREAM_RING));

        audioService.getVssForStreamOrDefault(AudioSystem.STREAM_SYSTEM_ENFORCED)
                .setAllIndexesToMax();
        mTestLooper.dispatchAll();

        Assert.assertEquals("STREAM_RING should not change when setAllIndexesToMax is called",
                3, audioService.getStreamVolume(STREAM_RING));
        Assert.assertEquals("STREAM_SYSTEM_ENFORCED should be at max index",
                maxIndex, audioService.getStreamVolume(AudioSystem.STREAM_SYSTEM_ENFORCED));
    }

    private void setupAudioServiceWithVolumeGroupAliases(boolean enabled) throws Exception {
        doReturn(PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(eq("android.permission.CHANGE_ACCESSIBILITY_VOLUME"));

        Resources mockResources = spy(mContext.getResources());
        doReturn(enabled).when(mockResources).getBoolean(
                eq(com.android.internal.R.bool.config_handleVolumeAliasesUsingVolumeGroups));

        Context customContext = new ContextWrapper(mContext) {
            @Override
            public Resources getResources() {
                return mockResources;
            }
        };

        mTestLooper = new TestLooper();
        setupLocalServices();
        mAudioService = new AudioService(customContext, mSpyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                mTestLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider, r -> r.run());
        mAudioService.setMuteAffectedStreams(AudioSystem.DEFAULT_MUTE_STREAMS_AFFECTED);
        mTestLooper.dispatchAll();
    }

    private void setIndependentA11yVolumeViaReflection(boolean enabled) throws Exception {
        java.lang.reflect.Field field =
                AudioService.class.getDeclaredField("sIndependentA11yVolume");
        field.setAccessible(true);
        field.set(null, enabled);

        java.lang.reflect.Method method = AudioService.class.getDeclaredMethod(
                "updateStreamVolumeAlias", boolean.class, String.class);
        method.setAccessible(true);
        method.invoke(mAudioService, true, "test");
    }

    @Test
    public void testA11yVolumeAlias_withVolumeGroupAliases() throws Exception {
        Log.i(TAG, "running testA11yVolumeAlias_withVolumeGroupAliases");
        setupAudioServiceWithVolumeGroupAliases(true);
        setIndependentA11yVolumeViaReflection(false);

        // Initialize volumes
        mAudioService.setStreamVolume(STREAM_MUSIC, 10, 0, "test");
        mAudioService.setStreamVolume(AudioSystem.STREAM_ACCESSIBILITY, 12, 0, "test");
        mTestLooper.dispatchAll();

        // Verify they are independent
        Assert.assertEquals("STREAM_MUSIC volume should be 10", 10,
                mAudioService.getStreamVolume(STREAM_MUSIC));
        Assert.assertEquals("STREAM_ACCESSIBILITY volume should be 12", 12,
                mAudioService.getStreamVolume(AudioSystem.STREAM_ACCESSIBILITY));

        // Change STREAM_ACCESSIBILITY volume
        mAudioService.setStreamVolume(AudioSystem.STREAM_ACCESSIBILITY, 5, 0, "test");
        mTestLooper.dispatchAll();

        // Verify STREAM_MUSIC is not changed
        Assert.assertEquals("STREAM_MUSIC volume should still be 10", 10,
                mAudioService.getStreamVolume(STREAM_MUSIC));
        Assert.assertEquals("STREAM_ACCESSIBILITY volume should be 5", 5,
                mAudioService.getStreamVolume(AudioSystem.STREAM_ACCESSIBILITY));
    }

    @Test
    public void testA11yVolumeAlias_withoutVolumeGroupAliases() throws Exception {
        Log.i(TAG, "running testA11yVolumeAlias_withoutVolumeGroupAliases");
        setupAudioServiceWithVolumeGroupAliases(false);
        setIndependentA11yVolumeViaReflection(false);

        // Initialize volumes
        mAudioService.setStreamVolume(STREAM_MUSIC, 10, 0, "test");
        mTestLooper.dispatchAll();

        // Since A11y aliases to Music, setting Music to 10 should also set A11y to 10.
        Assert.assertEquals("STREAM_MUSIC volume should be 10", 10,
                mAudioService.getStreamVolume(STREAM_MUSIC));
        Assert.assertEquals("STREAM_ACCESSIBILITY volume should be 10", 10,
                mAudioService.getStreamVolume(AudioSystem.STREAM_ACCESSIBILITY));

        // Change STREAM_ACCESSIBILITY volume to 5. This should redirect to STREAM_MUSIC.
        mAudioService.setStreamVolume(AudioSystem.STREAM_ACCESSIBILITY, 5, 0, "test");
        mTestLooper.dispatchAll();

        // Verify both are now scaled appropriately (A11y min 1, Music min 0)
        Assert.assertEquals("STREAM_MUSIC volume should be 4", 4,
                mAudioService.getStreamVolume(STREAM_MUSIC));
        Assert.assertEquals("STREAM_ACCESSIBILITY volume should be 5", 5,
                mAudioService.getStreamVolume(AudioSystem.STREAM_ACCESSIBILITY));
    }

    @Test
    public void testOnInitRoutingStrategyDefault_nonTvPlatform() throws Exception {
        Log.i(TAG, "running testOnInitRoutingStrategyDefault_nonTvPlatform");
        NoOpAudioSystemAdapter testAudioSystem = new NoOpAudioSystemAdapter();
        testAudioSystem.configurePlatformType(AudioSystem.PLATFORM_DEFAULT);
        AudioSystemAdapter spyAudioSystem = spy(testAudioSystem);

        AudioService defaultAudioService = new AudioService(
                mContext, spyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                mTestLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider, r -> r.run());

        defaultAudioService.onInitRoutingStrategyDefault();

        final AudioDeviceAttributes hdmiAda = new AudioDeviceAttributes(
                AudioSystem.DEVICE_OUT_HDMI, "");
        verify(spyAudioSystem, times(1))
                .setDevicesRoleForStrategy(anyInt(), eq(AudioSystem.DEVICE_ROLE_DISABLED),
                        eq(List.of(hdmiAda)));
    }

    @Test
    public void testOnInitRoutingStrategyDefault_tvPlatform() throws Exception {
        Log.i(TAG, "running testOnInitRoutingStrategyDefault_tvPlatform");
        NoOpAudioSystemAdapter testAudioSystem = new NoOpAudioSystemAdapter();
        testAudioSystem.configurePlatformType(AudioSystem.PLATFORM_TELEVISION);
        AudioSystemAdapter spyAudioSystem = spy(testAudioSystem);

        AudioService tvAudioService = new AudioService(
                mContext, spyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                mTestLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider, r -> r.run());

        tvAudioService.onInitRoutingStrategyDefault();

        verify(spyAudioSystem, never())
                .setDevicesRoleForStrategy(anyInt(), eq(AudioSystem.DEVICE_ROLE_DISABLED), any());
    }

    @Test
    public void testOnInitRoutingStrategyDefault_nonTvPlatform_disabledByConfig()
            throws Exception {
        Log.i(TAG, "running testOnInitRoutingStrategyDefault_nonTvPlatform_disabledByConfig");
        Resources mockResources = spy(mContext.getResources());
        doReturn(false).when(mockResources).getBoolean(
                com.android.internal.R.bool.config_deprioritizeHdmiAudioDefault);
        Context customContext = new ContextWrapper(mContext) {
            @Override
            public Resources getResources() {
                return mockResources;
            }
        };

        NoOpAudioSystemAdapter testAudioSystem = new NoOpAudioSystemAdapter();
        testAudioSystem.configurePlatformType(AudioSystem.PLATFORM_DEFAULT);
        AudioSystemAdapter spyAudioSystem = spy(testAudioSystem);

        AudioService defaultAudioService = new AudioService(
                customContext, spyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                mTestLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider, r -> r.run());

        defaultAudioService.onInitRoutingStrategyDefault();

        verify(spyAudioSystem, never())
                .setDevicesRoleForStrategy(anyInt(), eq(AudioSystem.DEVICE_ROLE_DISABLED), any());
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_AUDIO_SERVICE_ROUTING_CACHE_SHARED_MEMORY)
    public void testInitRoutingCache_flagEnabled() throws Exception {
        ParcelFileDescriptor pfd = mock(ParcelFileDescriptor.class);
        when(mMockAudioPolicy.getRoutingCacheFileDescriptor()).thenReturn(pfd);

        // Recreate AudioService to trigger initialization with flag enabled
        mSpyAudioSystem = spy(new NoOpAudioSystemAdapter());
        TestLooper testLooper = new TestLooper();
        new AudioService(
                mContext, mSpyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                testLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider, r -> r.run());

        testLooper.dispatchAll();

        verify(mSpyAudioSystem).clearSharedMemRoutingCache();
        verify(mSpyAudioSystem).setRoutingCache(pfd);
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_AUDIO_SERVICE_ROUTING_CACHE_SHARED_MEMORY)
    public void testInitRoutingCache_pfdNull() throws Exception {
        when(mMockAudioPolicy.getRoutingCacheFileDescriptor()).thenReturn(null);

        mSpyAudioSystem = spy(new NoOpAudioSystemAdapter());
        TestLooper testLooper = new TestLooper();
        new AudioService(
                mContext, mSpyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                testLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider, r -> r.run());

        testLooper.dispatchAll();

        verify(mSpyAudioSystem).clearSharedMemRoutingCache();
        verify(mSpyAudioSystem, times(0)).setRoutingCache(any());
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_AUDIO_SERVICE_ROUTING_CACHE_SHARED_MEMORY)
    public void testInitRoutingCache_exception() throws Exception {
        when(mMockAudioPolicy.getRoutingCacheFileDescriptor())
                .thenThrow(new RuntimeException("test"));

        mSpyAudioSystem = spy(new NoOpAudioSystemAdapter());
        TestLooper testLooper = new TestLooper();
        new AudioService(
                mContext, mSpyAudioSystem, mSpySystemServer,
                mSettingsAdapter, mAudioStats, mAudioVolumeGroupHelper, mMockAudioPolicy,
                testLooper.getLooper(), mMockAppOpsManager, mMockPermissionEnforcer,
                mMockPermissionProvider, r -> r.run());

        testLooper.dispatchAll();

        verify(mSpyAudioSystem).clearSharedMemRoutingCache();
        verify(mSpyAudioSystem, times(0)).setRoutingCache(any());
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_AUDIO_SERVICE_ROUTING_CACHE_SHARED_MEMORY)
    public void testInitRoutingCache_onAudioServerDied() throws Exception {
        ParcelFileDescriptor pfd = mock(ParcelFileDescriptor.class);
        when(mMockAudioPolicy.getRoutingCacheFileDescriptor()).thenReturn(pfd);

        reset(mSpyAudioSystem);

        mAudioService.setSystemReadyForTesting();

        mAudioService.onAudioServerDied();

        verify(mSpyAudioSystem).clearSharedMemRoutingCache();
        verify(mSpyAudioSystem).setRoutingCache(pfd);

    }

    private static void writeSampleLayout(ByteBuffer buf, boolean forVolume,
            int usage, int contentType, int deviceType, String address) {
        buf.order(ByteOrder.nativeOrder());
        int queueOffset = forVolume ? AudioRoutingCache.QUEUE_BYTE_SIZE : 0;
        buf.putInt(queueOffset + 0, 0x41524348); // MAGIC
        buf.putInt(queueOffset + 4, 1); // version
        buf.putInt(queueOffset + 8, 0); // activeIndex
        buf.putInt(queueOffset + 12, 0); // reserved padding

        int dataOffset = queueOffset + 16;
        buf.putLong(dataOffset + 0, 2); // sequenceLock (even = stable)
        buf.putInt(dataOffset + 8, 1); // numCachedAttributes

        int attrOffset = dataOffset + 12;
        buf.putInt(attrOffset + 0, contentType); // attr.content_type
        buf.putInt(attrOffset + 4, usage); // attr.usage
        buf.putInt(attrOffset + 8, 0); // attr.source
        buf.putInt(attrOffset + 12, 0); // attr.flags

        int numDevicesOffset = attrOffset + 272;
        buf.putInt(numDevicesOffset, 1);

        int deviceTypesOffset = numDevicesOffset + 4;
        buf.putInt(deviceTypesOffset, deviceType);

        int deviceAddressesOffset = deviceTypesOffset + (4 * Integer.BYTES);
        if (address != null && !address.isEmpty()) {
            byte[] addrBytes = address.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            for (int b = 0; b < addrBytes.length
                    && b < AudioRoutingCache.MAX_DEVICE_ADDRESS_STRING_LEN; b++) {
                buf.put(deviceAddressesOffset + b, addrBytes[b]);
            }
            buf.put(deviceAddressesOffset + Math.min(addrBytes.length,
                    AudioRoutingCache.MAX_DEVICE_ADDRESS_STRING_LEN), (byte) 0);
        }
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_AUDIO_SERVICE_ROUTING_CACHE_SHARED_MEMORY)
    public void testAudioSystemAdapter_getDevicesForAttributes_sharedMemoryCache_hit()
            throws Exception {
        try (SharedMemory sharedMemory =
                     SharedMemory.create("AudioServiceTestCache", 2 * 1024 * 1024);
                ParcelFileDescriptor pfd = sharedMemory.getFdDup()) {
            ByteBuffer buf = sharedMemory.mapReadWrite();
            writeSampleLayout(buf, /*forVolume=*/false,
                    AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC,
                    AudioSystem.DEVICE_OUT_SPEAKER, "speaker_addr");
            writeSampleLayout(buf, /*forVolume=*/true,
                    AudioAttributes.USAGE_ALARM, AudioAttributes.CONTENT_TYPE_UNKNOWN,
                    AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP, "bt_addr");

            AudioSystemAdapter adapter = new AudioSystemAdapter();
            adapter.setRoutingCache(pfd);

            AudioAttributes attrMedia = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            List<AudioDeviceAttributes> devices = adapter.getDevicesForAttributes(attrMedia, false);
            assertNotNull(devices);
            assertEquals(1, devices.size());
            assertEquals(AudioSystem.DEVICE_OUT_SPEAKER, devices.get(0).getInternalType());

            AudioAttributes attrAlarm = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .build();
            List<AudioDeviceAttributes> volDevices =
                    adapter.getDevicesForAttributes(attrAlarm, true);
            assertNotNull(volDevices);
            assertEquals(1, volDevices.size());
            assertEquals(AudioSystem.DEVICE_OUT_BLUETOOTH_A2DP,
                    volDevices.get(0).getInternalType());

            SharedMemory.unmap(buf);
            adapter.clearSharedMemRoutingCache();
        }
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_AUDIO_SERVICE_ROUTING_CACHE_SHARED_MEMORY)
    public void testAudioSystemAdapter_getDevicesForAttributes_sharedMemoryCache_missFallback()
            throws Exception {
        try (SharedMemory sharedMemory =
                     SharedMemory.create("AudioServiceTestCache", 2 * 1024 * 1024);
                ParcelFileDescriptor pfd = sharedMemory.getFdDup()) {
            ByteBuffer buf = sharedMemory.mapReadWrite();
            writeSampleLayout(buf, /*forVolume=*/false,
                    AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC,
                    AudioSystem.DEVICE_OUT_SPEAKER, "speaker_addr");

            AudioSystemAdapter adapter = new AudioSystemAdapter();
            adapter.setRoutingCache(pfd);

            // Attribute not in cache
            AudioAttributes attrNotCached = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .build();
            List<AudioDeviceAttributes> devices =
                    adapter.getDevicesForAttributes(attrNotCached, false);
            assertNotNull(devices);

            SharedMemory.unmap(buf);
            adapter.clearSharedMemRoutingCache();
        }
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_AUDIO_SERVICE_ROUTING_CACHE_SHARED_MEMORY)
    public void testAudioSystemAdapter_getDevicesForAttributes_nullCacheFallback() {
        AudioSystemAdapter adapter = new AudioSystemAdapter();
        // Cache is null, should fall back to AudioSystem without exception
        AudioAttributes attr = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .build();
        List<AudioDeviceAttributes> devices = adapter.getDevicesForAttributes(attr, false);
        assertNotNull(devices);
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_AUDIO_SERVICE_ROUTING_CACHE_SHARED_MEMORY)
    public void testAudioSystemAdapter_setRoutingCache_replacesExistingAndCloses()
            throws Exception {
        try (SharedMemory sm1 = SharedMemory.create("Cache1", 2 * 1024 * 1024);
                ParcelFileDescriptor pfd1 = sm1.getFdDup();
                SharedMemory sm2 = SharedMemory.create("Cache2", 2 * 1024 * 1024);
                ParcelFileDescriptor pfd2 = sm2.getFdDup()) {
            ByteBuffer buf1 = sm1.mapReadWrite();
            writeSampleLayout(buf1, /*forVolume=*/false,
                    AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC,
                    AudioSystem.DEVICE_OUT_SPEAKER, "speaker_1");

            ByteBuffer buf2 = sm2.mapReadWrite();
            writeSampleLayout(buf2, /*forVolume=*/false,
                    AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC,
                    AudioSystem.DEVICE_OUT_EARPIECE, "earpiece_2");

            AudioSystemAdapter adapter = new AudioSystemAdapter();
            adapter.setRoutingCache(pfd1);
            // Replace existing cache (exercises if (mAudioRoutingCache != null) close() branch)
            adapter.setRoutingCache(pfd2);

            AudioAttributes attr = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            List<AudioDeviceAttributes> devices = adapter.getDevicesForAttributes(attr, false);
            assertNotNull(devices);
            assertEquals(1, devices.size());
            assertEquals(AudioSystem.DEVICE_OUT_EARPIECE, devices.get(0).getInternalType());

            SharedMemory.unmap(buf1);
            SharedMemory.unmap(buf2);
            adapter.clearSharedMemRoutingCache();
        }
    }

    @Test
    @EnableFlags(com.android.media.audio.Flags.FLAG_AUDIO_SERVICE_ROUTING_CACHE_SHARED_MEMORY)
    public void testAudioSystemAdapter_dump_sharedMemoryCache() throws Exception {
        AudioSystemAdapter adapter = new AudioSystemAdapter();

        // 1. Dump with null cache
        java.io.StringWriter swNull = new java.io.StringWriter();
        java.io.PrintWriter pwNull = new java.io.PrintWriter(swNull);
        adapter.dump(pwNull);
        pwNull.flush();
        assertTrue(swNull.toString().contains("mAudioRoutingCache:\n none"));

        // 2. Dump with active cache
        try (SharedMemory sm = SharedMemory.create("DumpCache", 2 * 1024 * 1024);
                ParcelFileDescriptor pfd = sm.getFdDup()) {
            ByteBuffer buf = sm.mapReadWrite();
            writeSampleLayout(buf, /*forVolume=*/false,
                    AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC,
                    AudioSystem.DEVICE_OUT_SPEAKER, "speaker");

            adapter.setRoutingCache(pfd);

            java.io.StringWriter swActive = new java.io.StringWriter();
            java.io.PrintWriter pwActive = new java.io.PrintWriter(swActive);
            adapter.dump(pwActive);
            pwActive.flush();
            assertTrue(swActive.toString().contains("mAudioRoutingCache:"));
            assertTrue(swActive.toString().contains("AudioRoutingCache"));

            // 3. Clear cache and dump again
            adapter.clearSharedMemRoutingCache();
            java.io.StringWriter swCleared = new java.io.StringWriter();
            java.io.PrintWriter pwCleared = new java.io.PrintWriter(swCleared);
            adapter.dump(pwCleared);
            pwCleared.flush();
            assertTrue(swCleared.toString().contains("mAudioRoutingCache:\n none"));

            SharedMemory.unmap(buf);
        }
    }

    @Test
    @DisableFlags(com.android.media.audio.Flags.FLAG_AUDIO_SERVICE_ROUTING_CACHE_SHARED_MEMORY)
    public void testAudioSystemAdapter_legacyCache_hitMissAndDump() {
        AudioSystemAdapter adapter = AudioSystemAdapter.getDefaultAdapter();
        AudioAttributes attr = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();

        // 1. First call: cache miss, populates mDevicesForAttrCache
        List<AudioDeviceAttributes> devices1 = adapter.getDevicesForAttributes(attr, false);
        assertNotNull(devices1);

        // 2. Second call: cache hit
        List<AudioDeviceAttributes> devices2 = adapter.getDevicesForAttributes(attr, false);
        assertNotNull(devices2);
        assertEquals(devices1.size(), devices2.size());

        // 3. On routing updated from native: invalidates legacy cache
        adapter.onRoutingUpdated();

        // 4. Dump legacy cache
        java.io.StringWriter sw = new java.io.StringWriter();
        java.io.PrintWriter pw = new java.io.PrintWriter(sw);
        adapter.dump(pw);
        pw.flush();
        assertTrue(sw.toString().contains("last cache clear time"));
    }

    @Test
    public void testSetVolumeController_binderDied() throws Exception {
        IVolumeController controller1 = mock(IVolumeController.class);
        IBinder binder1 = mock(IBinder.class);
        when(controller1.asBinder()).thenReturn(binder1);

        mAudioService.setVolumeController(controller1);
        assertEquals(controller1, mAudioService.getVolumeController());

        // Re-setting same controller is a no-op
        mAudioService.setVolumeController(controller1);

        ArgumentCaptor<IBinder.DeathRecipient> deathRecipientCaptor1 =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
        verify(binder1).linkToDeath(deathRecipientCaptor1.capture(), eq(0));
        IBinder.DeathRecipient recipient1 = deathRecipientCaptor1.getValue();

        // Register a second controller (dismisses controller1)
        IVolumeController controller2 = mock(IVolumeController.class);
        IBinder binder2 = mock(IBinder.class);
        when(controller2.asBinder()).thenReturn(binder2);

        mAudioService.setVolumeController(controller2);
        assertEquals(controller2, mAudioService.getVolumeController());
        verify(controller1).dismiss();

        ArgumentCaptor<IBinder.DeathRecipient> deathRecipientCaptor2 =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
        verify(binder2).linkToDeath(deathRecipientCaptor2.capture(), eq(0));
        IBinder.DeathRecipient recipient2 = deathRecipientCaptor2.getValue();

        // Old binder dies with binderDied(binder1): should NOT remove the current controller2
        recipient1.binderDied(binder1);
        assertEquals(controller2, mAudioService.getVolumeController());

        // Current binder dies with binderDied(binder2): should remove controller2
        recipient2.binderDied(binder2);
        assertNull(mAudioService.getVolumeController());
    }

    @Test
    public void testSetVolumeController_errorHandling() throws Exception {
        // Controller where linkToDeath throws RemoteException
        IVolumeController badController = mock(IVolumeController.class);
        IBinder badBinder = mock(IBinder.class);
        when(badController.asBinder()).thenReturn(badBinder);
        doThrow(new RemoteException("link failed")).when(badBinder).linkToDeath(any(), eq(0));

        mAudioService.setVolumeController(badController);
        assertNull(mAudioService.getVolumeController());

        // Notify visibility with non-matching controller
        mAudioService.notifyVolumeControllerVisible(badController, true);
    }
}
