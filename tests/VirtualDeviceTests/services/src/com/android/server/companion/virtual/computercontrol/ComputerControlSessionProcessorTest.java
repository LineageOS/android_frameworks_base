/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.companion.virtual.computercontrol;

import static android.companion.virtual.computercontrol.ComputerControlSessionParams.MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17;
import static android.Manifest.permission.ACCESS_COMPUTER_CONTROL;
import static android.app.AppInteractionManagerInternal.ACCESS_DENIED;
import static android.app.AppInteractionManagerInternal.ACCESS_ALLOWED;
import static android.app.AppInteractionManagerInternal.ACCESS_REQUESTABLE;

import static com.android.server.companion.virtual.computercontrol.ComputerControlSessionProcessor.MAXIMUM_CONCURRENT_SESSIONS;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.annotation.NonNull;
import android.app.Activity;
import android.app.AppInteractionAccessServiceInterface;
import android.app.AppInteractionAttribution;
import android.app.IApplicationThread;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.app.role.RoleManager;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.virtual.VirtualDeviceManager.VirtualDevice;
import android.companion.virtual.audio.AudioCapture;
import android.companion.virtual.audio.AudioInjection;
import android.companion.virtual.audio.VirtualAudioDevice;
import android.companion.virtual.computercontrol.ComputerControlConsentManager;
import android.companion.virtual.computercontrol.ComputerControlNotificationParams;
import android.companion.virtual.computercontrol.ComputerControlSession;
import android.companion.virtual.computercontrol.ComputerControlSessionParams;
import android.companion.virtual.computercontrol.IComputerControlLifecycleCallback;
import android.companion.virtual.computercontrol.IComputerControlSession;
import android.companion.virtual.computercontrol.IComputerControlSessionCallback;
import android.companion.virtualdevice.flags.Flags;
import android.content.AttributionSource;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.UserInfo;
import android.graphics.Color;
import android.hardware.display.VirtualDisplay;
import android.os.Binder;
import android.os.OutcomeReceiver;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.authenticationpolicy.AuthenticationPolicyManager;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.extensions.CrossDeviceAuthenticationExtensions;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.LocalServices;
import com.android.server.SystemService.TargetUser;
import com.android.server.companion.CompanionDeviceManagerServiceInternal;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.input.InputManagerInternal;
import com.android.server.notification.NotificationManagerInternal;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.permission.PermissionManagerServiceInterface;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.WindowManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Map;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlSessionProcessorTest {

    private static final int CALLBACK_TIMEOUT_MS = 1_000;
    private static final int SESSION_CLOSE_TIMEOUT_MS = 100;
    private static final String TARGET_PACKAGE = "com.android.foo";
    private static final String ANOTHER_TARGET_PACKAGE = "com.android.bar";
    private static final int CALLING_USER_ID = UserHandle.USER_SYSTEM;
    private static final int NON_DEFAULT_DEVICE_ID = 7;
    private static final int VIRTUAL_DISPLAY_ID = 123;
    private static final int DEVICE_ID = 42;
    private static final String OWNER_PACKAGE_NAME = "com.package";
    private static final AttributionSource ATTRIBUTION_SOURCE = new AttributionSource(
            UserHandle.getUid(CALLING_USER_ID, 0), OWNER_PACKAGE_NAME, "tag");
    private static final AppInteractionAttribution APP_INTERACTION_ATTRIBUTION =
            new AppInteractionAttribution.Builder(
                    AppInteractionAttribution.INTERACTION_TYPE_USER_QUERY).build();
    private static final String NOTIFICATION_CHANNEL_ID = "TEST_CHANNEL_ID";
    private static final int NOTIFICATION_ID = 5;
    private static final String NOTIFICATION_TAG = "TEST_NOTIFICATION_TAG";
    private static final Notification NOTIFICATION =
            new Notification.Builder(
                    InstrumentationRegistry.getInstrumentation().getTargetContext(),
                    NOTIFICATION_CHANNEL_ID)
                    .setOngoing(true)
                    .setRequestPromotedOngoing(true)
                    .setContentTitle("Hello")
                    .setSmallIcon(android.R.drawable.sym_def_app_icon)
                    .setColor(Color.WHITE)
                    .build();
    private static final ComputerControlNotificationParams NOTIFICATION_PARAMS =
            new ComputerControlNotificationParams.Builder(
                    NOTIFICATION, NOTIFICATION_ID)
                    .setNotificationTag(NOTIFICATION_TAG)
                    .build();
    private static final ComputerControlSessionParams DEFAULT_PARAMS =
            generateDefaultParamsBuilder().build();

    private static final int CROSS_DEVICE_ASSOCIATION_ID = 20;
    private static final AssociationInfo CROSS_DEVICE_ASSOCIATION_INFO =
            new AssociationInfo.Builder(CROSS_DEVICE_ASSOCIATION_ID, CALLING_USER_ID,
                    OWNER_PACKAGE_NAME)
                    .setDisplayName("test")
                    .setMetadata(new PersistableBundle())
                    .build();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private IApplicationThread mAppThread;
    @Mock
    private KeyguardManager mKeyguardManager;
    @Mock
    private NotificationManager mNotificationManager;
    @Mock
    private ActivityTaskManagerInternal mActivityTaskManagerInternal;
    @Mock
    private WindowManager mWindowManager;
    @Mock
    private WindowManagerInternal mWindowManagerInternal;
    @Mock
    private UserManagerInternal mUserManagerInternal;
    @Mock
    private UserManager mUserManager;
    @Mock
    private DevicePolicyManagerInternal mDevicePolicyManagerInternal;
    @Mock
    private DevicePolicyManager mDevicePolicyManager;
    @Mock
    private NotificationManagerInternal mNotificationManagerInternal;
    @Mock
    private VirtualDeviceManagerInternal mVirtualDeviceManagerInternal;
    @Mock
    private InputManagerInternal mInputManagerInternal;
    @Mock
    private ComputerControlSessionProcessor.VirtualDeviceFactory mVirtualDeviceFactory;
    private ComputerControlPendingIntentFactory mPendingIntentFactory;
    @Mock
    private VirtualDevice mVirtualDevice;
    @Mock
    private VirtualDisplay mVirtualDisplay;
    @Mock
    private Display mDisplay;
    @Mock
    private VirtualAudioDevice mVirtualAudioDevice;
    @Mock
    private AudioInjection mAudioInjection;
    @Mock
    private AudioCapture mAudioCapture;
    @Mock
    private IComputerControlSessionCallback mComputerControlSessionCallback;
    @Mock
    private ComputerControlPackageManager mComputerControlPackageManager;
    @Mock
    private AuthenticationPolicyManager mAuthenticationPolicyManager;
    @Mock
    private CompanionDeviceManager mCompanionDeviceManager;
    @Mock
    private ComputerControlConsentController mConsentController;
    @Mock
    private AppInteractionAccessServiceInterface mAppInteractionAccessService;
    @Mock
    private PermissionManagerServiceInterface mPermissionManager;
    @Mock
    private CompanionDeviceManagerServiceInternal mCompanionDeviceManagerInternal;
    @Mock
    private PackageManager mPackageManager;
    @Mock
    private RoleManager mRoleManager;
    @Mock
    private IComputerControlLifecycleCallback mLifecycleCallback;
    @Mock
    private Surface mSurface;
    @Captor
    private ArgumentCaptor<Intent> mIntentArgumentCaptor;
    @Captor
    private ArgumentCaptor<IComputerControlSession> mSessionArgumentCaptor;
    @Captor
    private ArgumentCaptor<ComputerControlConsentController.ConsentRevocationListener>
            mConsentListenerCaptor;

    private Context mContext;
    private ComputerControlSessionProcessor mProcessor;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() throws RemoteException {
        mMockitoSession = MockitoAnnotations.openMocks(this);

        LocalServices.removeServiceForTest(WindowManagerInternal.class);
        LocalServices.addService(WindowManagerInternal.class, mWindowManagerInternal);

        LocalServices.removeServiceForTest(VirtualDeviceManagerInternal.class);
        LocalServices.addService(VirtualDeviceManagerInternal.class, mVirtualDeviceManagerInternal);

        // Needed only for getMainDisplayAssignedToUser in ComputerControlSessionImpl.
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.addService(UserManagerInternal.class, mUserManagerInternal);

        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
        LocalServices.addService(DevicePolicyManagerInternal.class, mDevicePolicyManagerInternal);

        LocalServices.removeServiceForTest(InputManagerInternal.class);
        LocalServices.addService(InputManagerInternal.class, mInputManagerInternal);

        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.addService(ActivityTaskManagerInternal.class, mActivityTaskManagerInternal);

        LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        LocalServices.addService(NotificationManagerInternal.class, mNotificationManagerInternal);

        LocalServices.removeServiceForTest(PermissionManagerServiceInterface.class);
        LocalServices.addService(PermissionManagerServiceInterface.class, mPermissionManager);

        LocalServices.removeServiceForTest(AppInteractionAccessServiceInterface.class);
        LocalServices.addService(AppInteractionAccessServiceInterface.class,
                mAppInteractionAccessService);

        LocalServices.removeServiceForTest(CompanionDeviceManagerServiceInternal.class);
        LocalServices.addService(CompanionDeviceManagerServiceInternal.class,
                mCompanionDeviceManagerInternal);

        mContext = spy(new ContextWrapper(
                InstrumentationRegistry.getInstrumentation().getTargetContext()));
        doReturn(mContext).when(mContext).createContextAsUser(any(UserHandle.class), anyInt());
        doReturn(mPackageManager).when(mContext).getPackageManager();
        doNothing().when(mContext).enforceCallingOrSelfPermission(anyString(), anyString());
        doReturn(mCompanionDeviceManager).when(mContext)
                .getSystemService(CompanionDeviceManager.class);
        doNothing().when(mCompanionDeviceManager)
                .addOnMessageReceivedListener(any(), anyInt(), any());
        doNothing().when(mCompanionDeviceManager).addOnTransportsChangedListener(any(), any());
        doReturn(CROSS_DEVICE_ASSOCIATION_INFO).when(mCompanionDeviceManager)
                .getAssociationByDeviceId(anyInt(), any());

        final Context displayContext = spy(new ContextWrapper(
                InstrumentationRegistry.getInstrumentation().getTargetContext()));
        doReturn(displayContext).when(mContext).createDisplayContext(any());
        doReturn(mWindowManager).when(displayContext).getSystemService(WindowManager.class);

        when(mContext.getSystemService(Context.KEYGUARD_SERVICE)).thenReturn(mKeyguardManager);
        when(mContext.getSystemService(Context.NOTIFICATION_SERVICE))
                .thenReturn(mNotificationManager);
        when(mContext.getSystemService(RoleManager.class)).thenReturn(mRoleManager);
        when(mNotificationManagerInternal.getNotificationChannel(anyString(), anyInt(),
                anyString())).thenReturn(mock(NotificationChannel.class));
        when(mContext.getSystemService(DevicePolicyManager.class)).thenReturn(mDevicePolicyManager);
        when(mContext.getSystemService(UserManager.class)).thenReturn(mUserManager);
        when(mContext.getSystemService(AuthenticationPolicyManager.class))
                .thenReturn(mAuthenticationPolicyManager);

        when(mUserManager.getUserInfo(anyInt())).thenReturn(
                new UserInfo(CALLING_USER_ID, "name", 0));
        when(mUserManager.isProfile(anyInt())).thenReturn(false);

        when(mDevicePolicyManager.isOrganizationOwnedDeviceWithManagedProfile()).thenReturn(false);
        when(mDevicePolicyManagerInternal.getDeviceOwnerComponent(anyBoolean())).thenReturn(null);
        when(mDevicePolicyManagerInternal.isUserOrganizationManaged(CALLING_USER_ID))
                .thenReturn(false);

        when(mActivityTaskManagerInternal.isUidForegroundForDevice(anyInt(), anyInt()))
                .thenReturn(true);

        when(mVirtualDeviceFactory.createVirtualDevice(any(), any(), any()))
                .thenReturn(mVirtualDevice);

        when(mVirtualDevice.createVirtualDisplay(any(), any(), any())).thenReturn(mVirtualDisplay);
        when(mVirtualDisplay.getDisplay()).thenReturn(mDisplay);
        when(mDisplay.getDisplayId()).thenReturn(VIRTUAL_DISPLAY_ID);
        when(mVirtualDevice.getDeviceId()).thenReturn(DEVICE_ID);

        when(mVirtualDevice.createVirtualAudioDevice(any(), any(), any())).thenReturn(
                mVirtualAudioDevice);
        when(mVirtualAudioDevice.startAudioCapture(any())).thenReturn(mAudioCapture);
        when(mVirtualAudioDevice.startAudioInjection(any())).thenReturn(mAudioInjection);

        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of(OWNER_PACKAGE_NAME));
        try {
            when(mPackageManager.getPackageUidAsUser(anyString(), anyInt()))
                    .thenReturn(ATTRIBUTION_SOURCE.getUid());
        } catch (PackageManager.NameNotFoundException e) {
            // Unreachable for mocks
        }
        when(mPermissionManager.checkUidPermission(
                anyInt(), eq(ACCESS_COMPUTER_CONTROL), anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        when(mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                anyString(), anyInt()))
                .thenReturn(true);
        when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                anyString(), anyString(), anyInt())).thenReturn(true);
        when(mComputerControlPackageManager.isPackageTargetableForAutomation(
                anyString(), anyInt())).thenReturn(true);
        when(mConsentController.getUserConsent(anyInt(), anyString(),
                anyString())).thenReturn(ComputerControlConsentManager.ALLOWED);
        when(mComputerControlSessionCallback.asBinder()).thenReturn(new Binder());

        PendingIntent mockPendingIntent = mock(PendingIntent.class);
        when(mockPendingIntent.getIntentSender()).thenReturn(mock(IntentSender.class));
        mPendingIntentFactory = spy((context, uid, intent) -> mockPendingIntent);

        mProcessor = new ComputerControlSessionProcessor(
                mContext, mVirtualDeviceManagerInternal, mVirtualDeviceFactory,
                mPendingIntentFactory, mComputerControlPackageManager, mConsentController,
                mPermissionManager);
    }

    @After
    public void tearDown() throws Exception {
        LocalServices.removeServiceForTest(VirtualDeviceManagerInternal.class);
        LocalServices.removeServiceForTest(AppInteractionAccessServiceInterface.class);
        LocalServices.removeServiceForTest(CompanionDeviceManagerServiceInternal.class);
        mMockitoSession.close();
    }

    @Test
    public void isNotificationChannelAssociated_sessionExistsWithChannel_returnsTrue()
            throws Exception {
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS)).onSessionCreated(
                anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());

        assertTrue(mProcessor.isNotificationChannelAssociatedWithAnyComputerControlSession(
                OWNER_PACKAGE_NAME, CALLING_USER_ID, NOTIFICATION_CHANNEL_ID));
    }

    @Test
    public void isNotificationChannelAssociated_sessionExistsWithDifferentChannel_returnsFalse()
            throws Exception {
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS)).onSessionCreated(
                anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());

        assertFalse(mProcessor.isNotificationChannelAssociatedWithAnyComputerControlSession(
                OWNER_PACKAGE_NAME, CALLING_USER_ID, "other_channel"));
    }

    @Test
    public void isNotificationChannelAssociated_noSessions_returnsFalse() {
        assertFalse(mProcessor.isNotificationChannelAssociatedWithAnyComputerControlSession(
                OWNER_PACKAGE_NAME, CALLING_USER_ID, "channelId"));
    }

    @Test
    public void initialize_initializesControllers() {
        mProcessor.initialize();

        verify(mComputerControlPackageManager).initialize();
        verify(mConsentController).initialize();
    }

    @Test
    public void defaultDevice_keyguardLocked_sessionNotCreated() throws Exception {
        when(mKeyguardManager.isDeviceLocked(CALLING_USER_ID, Context.DEVICE_ID_DEFAULT))
                .thenReturn(true);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_DEVICE_LOCKED);
    }

    @Test
    public void nonDefaultDevice_uidNotSeenOnDevice_fallbackToDefaultDevice() throws Exception {
        when(mVirtualDeviceManagerInternal.isDeviceIdAssociationValid(
                ATTRIBUTION_SOURCE.getUid(), NON_DEFAULT_DEVICE_ID))
                .thenReturn(false);
        when(mActivityTaskManagerInternal.isUidForegroundForDevice(anyInt(), anyInt()))
                .thenReturn(false);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE.withDeviceId(NON_DEFAULT_DEVICE_ID), DEFAULT_PARAMS,
                mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_PERMISSION_DENIED);
    }

    @Test
    public void nonDefaultDevice_invalidDeviceIdAssociation_fallbackToDefaultDevice()
            throws Exception {
        when(mVirtualDeviceManagerInternal.isDeviceIdAssociationValid(
                ATTRIBUTION_SOURCE.getUid(), NON_DEFAULT_DEVICE_ID))
                .thenReturn(false);
        when(mKeyguardManager.isDeviceLocked(CALLING_USER_ID, Context.DEVICE_ID_DEFAULT))
                .thenReturn(true);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE.withDeviceId(NON_DEFAULT_DEVICE_ID), DEFAULT_PARAMS,
                mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_DEVICE_LOCKED);
    }

    @Test
    @EnableFlags(
            android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_FROM_VIRTUAL_DEVICES)
    public void nonDefaultDevice_uidOnDevice_keyguardLocked_sessionNotCreated() throws Exception {
        when(mVirtualDeviceManagerInternal.isDeviceIdAssociationValid(
                        ATTRIBUTION_SOURCE.getUid(), NON_DEFAULT_DEVICE_ID))
                .thenReturn(true);
        when(mKeyguardManager.isDeviceLocked(CALLING_USER_ID, NON_DEFAULT_DEVICE_ID))
                .thenReturn(true);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE.withDeviceId(NON_DEFAULT_DEVICE_ID), DEFAULT_PARAMS,
                mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_DEVICE_LOCKED);
    }

    @Test
    @EnableFlags(
            android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_FROM_VIRTUAL_DEVICES)
    public void callerWithoutVisibleWindow_withValidDeviceIdAssociation_sessionCreated()
            throws Exception {
        when(mVirtualDeviceManagerInternal.isDeviceIdAssociationValid(
                        ATTRIBUTION_SOURCE.getUid(), NON_DEFAULT_DEVICE_ID))
                .thenReturn(true);
        when(mActivityTaskManagerInternal.isUidForegroundForDevice(ATTRIBUTION_SOURCE.getUid(),
                 NON_DEFAULT_DEVICE_ID)).thenReturn(false);

        mProcessor.processNewSessionRequest(
                mAppThread,
                ATTRIBUTION_SOURCE.withDeviceId(NON_DEFAULT_DEVICE_ID),
                DEFAULT_PARAMS,
                mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS).times(1))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    public void callerWithoutVisibleWindow_defaultDevice_sessionNotCreated() throws Exception {
        when(mActivityTaskManagerInternal.isUidForegroundForDevice(ATTRIBUTION_SOURCE.getUid(),
                 Context.DEVICE_ID_DEFAULT)).thenReturn(false);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_PERMISSION_DENIED);
    }

    @Test
    public void callerWithoutValidNotificationChannel_sessionNotCreated() throws Exception {
        when(mNotificationManagerInternal.getNotificationChannel(
                anyString(), anyInt(), anyString())).thenReturn(null);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_PERMISSION_DENIED);
    }

    @Test
    public void callerNotAllowListed_throwsException() {
        when(mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                anyString(), anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class,
                () -> mProcessor.processNewSessionRequest(
                        mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS,
                        mComputerControlSessionCallback));
    }

    @Test
    public void anyTargetAppNotAllowListed_throwsException() {
        when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                eq(ANOTHER_TARGET_PACKAGE), eq(OWNER_PACKAGE_NAME), anyInt()))
                .thenReturn(false);

        ComputerControlSessionParams params =
                generateDefaultParamsBuilder()
                        .setTargetPackageNames(List.of(TARGET_PACKAGE, ANOTHER_TARGET_PACKAGE))
                        .build();

        assertThrows(IllegalArgumentException.class, () -> {
            mProcessor.processNewSessionRequest(
                    mAppThread, ATTRIBUTION_SOURCE, params, mComputerControlSessionCallback);
        });
    }

    @Test
    public void allTargetAppsAllowListed_sessionCreated() throws Exception {
        when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                eq(ANOTHER_TARGET_PACKAGE), eq(OWNER_PACKAGE_NAME), anyInt()))
                .thenReturn(true);

        ComputerControlSessionParams params =
                generateDefaultParamsBuilder()
                        .setTargetPackageNames(List.of(TARGET_PACKAGE, ANOTHER_TARGET_PACKAGE))
                        .build();
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, params, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS).times(1))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    public void maximumNumberOfSessions_isEnforced() throws Exception {
        try {
            for (int i = 0; i < MAXIMUM_CONCURRENT_SESSIONS; ++i) {
                mProcessor.processNewSessionRequest(
                        mAppThread, ATTRIBUTION_SOURCE, generateUniqueParamsBuilder(i).build(),
                        mComputerControlSessionCallback);
            }
            verify(mComputerControlSessionCallback,
                    timeout(CALLBACK_TIMEOUT_MS).times(MAXIMUM_CONCURRENT_SESSIONS))
                    .onSessionCreated(
                            anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());

            mProcessor.processNewSessionRequest(
                    mAppThread, ATTRIBUTION_SOURCE, generateUniqueParamsBuilder(-1).build(),
                    mComputerControlSessionCallback);
            verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                    .onSessionCreationFailed(ComputerControlSession.ERROR_SESSION_LIMIT_REACHED);

            // Close the first session.
            var firstSession = mSessionArgumentCaptor.getAllValues().getFirst();
            firstSession.initialize(mLifecycleCallback, mSurface);
            firstSession.close();
            verify(mLifecycleCallback, timeout(SESSION_CLOSE_TIMEOUT_MS)).onClosed(anyInt());

            mProcessor.processNewSessionRequest(
                    mAppThread, ATTRIBUTION_SOURCE, generateUniqueParamsBuilder(-1).build(),
                    mComputerControlSessionCallback);
            verify(mComputerControlSessionCallback,
                    timeout(CALLBACK_TIMEOUT_MS).times(MAXIMUM_CONCURRENT_SESSIONS + 1))
                    .onSessionCreated(
                            anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());
        } finally {
            for (IComputerControlSession session : mSessionArgumentCaptor.getAllValues()) {
                session.close();
            }
        }
    }

    @Test
    public void validateParams_sessionNameMustBeUnique() throws Exception {
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());
        assertThrows(IllegalArgumentException.class,
                () -> mProcessor.processNewSessionRequest(
                        mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS,
                        mComputerControlSessionCallback));
    }

    @Test
    public void validateParams_packageNamesAreValid() throws Exception {
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    public void validateParams_deviceOwner_policyAllowed_sessionCreated()
            throws RemoteException {
        when(mDevicePolicyManagerInternal.getDeviceOwnerComponent(anyBoolean()))
                .thenReturn(new ComponentName("com.test.admin", "DeviceOwner"));
        when(mDevicePolicyManager.getNearbyAppStreamingPolicy(anyInt()))
                .thenReturn(DevicePolicyManager.NEARBY_STREAMING_ENABLED);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    public void validateParams_deviceOwner_policyDisallowed_throwsSecurityException() {
        when(mDevicePolicyManagerInternal.getDeviceOwnerComponent(anyBoolean()))
                .thenReturn(new ComponentName("com.test.admin", "DeviceOwner"));
        when(mDevicePolicyManager.getNearbyAppStreamingPolicy(anyInt()))
                .thenReturn(DevicePolicyManager.NEARBY_STREAMING_DISABLED);

        assertThrows(SecurityException.class, () ->
                mProcessor.processNewSessionRequest(
                        mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS,
                        mComputerControlSessionCallback));
    }

    @Test
    public void validateParams_managedProfile_throwsSecurityException() {
        when(mUserManager.isProfile(CALLING_USER_ID)).thenReturn(true);

        assertThrows(SecurityException.class, () ->
                mProcessor.processNewSessionRequest(
                        mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS,
                        mComputerControlSessionCallback));
    }

    @Test
    public void validateParams_copeDevice_policyAllowed_sessionCreated()
            throws RemoteException {
        when(mDevicePolicyManager.isOrganizationOwnedDeviceWithManagedProfile()).thenReturn(true);
        when(mDevicePolicyManager.getNearbyAppStreamingPolicy(CALLING_USER_ID))
                .thenReturn(DevicePolicyManager.NEARBY_STREAMING_ENABLED);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    public void validateParams_copeDevice_policyDisallowed_throwsSecurityException() {
        when(mDevicePolicyManager.isOrganizationOwnedDeviceWithManagedProfile()).thenReturn(true);
        when(mDevicePolicyManager.getNearbyAppStreamingPolicy(CALLING_USER_ID))
                .thenReturn(DevicePolicyManager.NEARBY_STREAMING_DISABLED);

        assertThrows(SecurityException.class, () ->
                mProcessor.processNewSessionRequest(
                        mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS,
                        mComputerControlSessionCallback));
    }

    @Test
    public void isComputerControlDisplay_returnsTrueForDisplaysWithActiveSession()
            throws Exception {
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback,
                timeout(CALLBACK_TIMEOUT_MS).times(1))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());
        IComputerControlSession session = mSessionArgumentCaptor.getValue();
        session.initialize(mLifecycleCallback, mSurface);

        assertTrue(mProcessor.isComputerControlDisplay(VIRTUAL_DISPLAY_ID));

        session.close();
        verifySessionClosed();
        assertFalse(mProcessor.isComputerControlDisplay(VIRTUAL_DISPLAY_ID));
    }

    @Test
    @DisableFlags(android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_REQUIRE_V5)
    public void isComputerControlNotification_notificationInfoAttached_returnsTrue()
            throws Exception {
        final int notificationId = 5;
        final String notificationTag = "hello";
        mProcessor.processNewSessionRequest(
                mAppThread,
                ATTRIBUTION_SOURCE,
                generateDefaultParamsBuilder()
                        .setTargetComputerControlVersion(
                                ComputerControlSessionParams
                                                .MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17
                                        - 1)
                        .build(),
                mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback,
                timeout(CALLBACK_TIMEOUT_MS).times(1))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());

        mSessionArgumentCaptor.getValue().attachNotificationInfo(notificationId, notificationTag);

        assertTrue(mProcessor.isComputerControlNotification(notificationId, notificationTag,
                OWNER_PACKAGE_NAME));
        assertFalse(mProcessor.isComputerControlNotification(6, null, OWNER_PACKAGE_NAME));
    }

    @Test
    public void isComputerControlNotification_notificationInfoNotAttached_returnsFalse()
            throws Exception {
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS).times(1))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());

        assertFalse(mProcessor.isComputerControlNotification(5, "hello", OWNER_PACKAGE_NAME));
    }

    @Test
    public void isComputerControlSession_returnsCorrectly() throws Exception {
        // Pre-condition: No sessions exist.
        assertFalse(mProcessor.isComputerControlSession(DEVICE_ID));

        // Create a session.
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());
        IComputerControlSession session = mSessionArgumentCaptor.getValue();
        session.initialize(mLifecycleCallback, mSurface);

        // Assert session with correct device ID is found.
        assertTrue(mProcessor.isComputerControlSession(DEVICE_ID));
        // Assert session with incorrect device ID is not found.
        assertFalse(mProcessor.isComputerControlSession(DEVICE_ID + 1));

        // Close the session.
        session.close();

        // Assert session is no longer found after closing.
        verifySessionClosed();
        assertFalse(mProcessor.isComputerControlSession(DEVICE_ID));
    }

    @Test
    public void closeSessionByUserIntent_sessionExists_closesSession() throws Exception {
        // Create a session.
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());
        IComputerControlSession session = mSessionArgumentCaptor.getValue();
        session.initialize(mLifecycleCallback, mSurface);

        // Verify session exists before closing.
        assertTrue(mProcessor.isComputerControlSession(DEVICE_ID));

        // Close the session via the processor's public API.
        mProcessor.closeSessionByUserIntent(DEVICE_ID);

        // Verify the session is closed and removed.
        verifySessionClosed();
        assertFalse(mProcessor.isComputerControlSession(DEVICE_ID));
    }

    @Test
    public void closeSessionByUserIntent_sessionDoesNotExist_doesNothing() throws Exception {
        // Create a session.
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());

        // Verify session exists before trying to close a different one.
        assertTrue(mProcessor.isComputerControlSession(DEVICE_ID));

        // Attempt to close a session with an unknown device ID.
        mProcessor.closeSessionByUserIntent(DEVICE_ID + 1);

        // Verify the existing session was not closed.
        assertTrue(mProcessor.isComputerControlSession(DEVICE_ID));
        // And the underlying virtual device was not closed.
        verify(mVirtualDevice, never()).close();
    }

    @Test
    public void setUserConsent_delegatesToConsentController() {
        mProcessor.setUserConsent(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME, TARGET_PACKAGE,
                ComputerControlConsentManager.ALLOWED);

        verify(mConsentController).setUserConsent(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME, TARGET_PACKAGE,
                ComputerControlConsentManager.ALLOWED);
    }

    @Test
    public void getUserConsent_withManageConsentPermission_returnsConsent() {
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingPermission(
                        eq(android.Manifest.permission.MANAGE_COMPUTER_CONTROL_CONSENT));
        when(mConsentController.getUserConsent(anyInt(), anyString(), anyString()))
                .thenReturn(ComputerControlConsentManager.ALLOWED);

        int result = mProcessor.getUserConsent(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME, TARGET_PACKAGE);

        assertEquals(ComputerControlConsentManager.ALLOWED, result);
        verify(mConsentController).getUserConsent(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME, TARGET_PACKAGE);
    }

    @Test
    public void getUserConsent_approvedProductionAgent_returnsConsent() throws Exception {
        when(mConsentController.getUserConsent(anyInt(), anyString(), anyString()))
                .thenReturn(ComputerControlConsentManager.ALLOWED);
        when(mPermissionManager.checkUidPermission(
                eq(ATTRIBUTION_SOURCE.getUid()), eq(ACCESS_COMPUTER_CONTROL), anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                eq(OWNER_PACKAGE_NAME), anyInt()))
                .thenReturn(true);

        int result = mProcessor.getUserConsent(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME, TARGET_PACKAGE);

        assertEquals(ComputerControlConsentManager.ALLOWED, result);
        verify(mConsentController).getUserConsent(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME, TARGET_PACKAGE);
    }

    @Test
    public void getUserConsent_notApprovedProductionAgent_throws() throws Exception {
        when(mPermissionManager.checkUidPermission(
                eq(ATTRIBUTION_SOURCE.getUid()), eq(ACCESS_COMPUTER_CONTROL), anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                eq(OWNER_PACKAGE_NAME), anyInt()))
                .thenReturn(false);

        assertThrows(SecurityException.class, () ->
                mProcessor.getUserConsent(
                        ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME, TARGET_PACKAGE));
    }

    @Test
    public void getUserConsent_noPermissions_throws() throws Exception {
        when(mPermissionManager.checkUidPermission(
                eq(ATTRIBUTION_SOURCE.getUid()), eq(ACCESS_COMPUTER_CONTROL), anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class, () ->
                mProcessor.getUserConsent(
                        ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME, TARGET_PACKAGE));
    }

    @Test
    public void getUserConsent_superAgent_returnsConsent() throws Exception {
        when(mConsentController.getUserConsent(anyInt(), anyString(), anyString()))
                .thenReturn(ComputerControlConsentManager.ALLOWED);
        when(mPermissionManager.checkUidPermission(
                eq(ATTRIBUTION_SOURCE.getUid()), eq(ACCESS_COMPUTER_CONTROL), anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mComputerControlPackageManager.isSuperAgent(eq(OWNER_PACKAGE_NAME), anyInt()))
                .thenReturn(true);

        int result = mProcessor.getUserConsent(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME, TARGET_PACKAGE);

        assertEquals(ComputerControlConsentManager.ALLOWED, result);
        verify(mConsentController).getUserConsent(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME, TARGET_PACKAGE);
    }

    @Test
    public void clearAllUserConsents_delegatesToConsentController() {
        mProcessor.clearAllUserConsents(ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME);

        verify(mConsentController).clearAllUserConsents(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME);
    }

    @Test
    public void onConsentRevoked_closesSession() throws Exception {
        verify(mConsentController).setConsentRevocationListener(mConsentListenerCaptor.capture());
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());
        IComputerControlSession session = mSessionArgumentCaptor.getValue();
        session.initialize(mLifecycleCallback, mSurface);

        when(mConsentController.getUserConsent(anyInt(), anyString(), anyString()))
                .thenReturn(ComputerControlConsentManager.NOT_ALLOWED);
        mConsentListenerCaptor.getValue().onConsentRevoked(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME);

        verifySessionClosed();
    }

    @Test
    public void getUserConsents_delegatesToConsentController() {
        Map<String, Integer> consents = Map.of("app1", ComputerControlConsentManager.ALLOWED);
        when(mConsentController.getUserConsents(anyInt(), anyString()))
                .thenReturn(consents);

        Map<String, Integer> result = mProcessor.getUserConsents(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME);

        assertEquals(consents, result);
        verify(mConsentController).getUserConsents(
                ATTRIBUTION_SOURCE.getUid(), OWNER_PACKAGE_NAME);
    }

    @Test
    @DisableFlags({Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
            android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED})
    public void onSessionPending_consentGranted_sessionCreated() throws Exception {
        when(mConsentController.getUserConsent(anyInt(), anyString(), anyString()))
                .thenReturn(ComputerControlConsentManager.DEFAULT);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mPendingIntentFactory).create(any(), anyInt(), mIntentArgumentCaptor.capture());
        verify(mComputerControlSessionCallback).onSessionPending(any());

        ResultReceiver resultReceiver = mIntentArgumentCaptor.getValue().getParcelableExtra(
                Intent.EXTRA_RESULT_RECEIVER, ResultReceiver.class);
        resultReceiver.send(Activity.RESULT_OK, null);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    @DisableFlags({Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
            android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED})
    public void onSessionPending_consentDenied_sessionCreationFailed() throws Exception {
        when(mConsentController.getUserConsent(anyInt(), anyString(), anyString()))
                .thenReturn(ComputerControlConsentManager.DEFAULT);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mPendingIntentFactory).create(any(), anyInt(), mIntentArgumentCaptor.capture());
        verify(mComputerControlSessionCallback).onSessionPending(any());

        ResultReceiver resultReceiver = mIntentArgumentCaptor.getValue().getParcelableExtra(
                Intent.EXTRA_RESULT_RECEIVER, ResultReceiver.class);
        resultReceiver.send(Activity.RESULT_CANCELED, null);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_PERMISSION_DENIED);
    }

    @Test
    @DisableFlags({Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
            android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED})
    public void processNewSessionRequest_perAppConsentEnabled_notAutomatable_sendsPendingIntent()
            throws Exception {
        when(mConsentController.getUserConsent(anyInt(), anyString(), anyString()))
                .thenReturn(ComputerControlConsentManager.DEFAULT);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mPendingIntentFactory).create(any(), anyInt(), mIntentArgumentCaptor.capture());
        verify(mComputerControlSessionCallback).onSessionPending(any());
    }

    @Test
    @DisableFlags({Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
            android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED})
    public void processNewSessionRequest_perAppConsentEnabled_notAllowed_failsSession()
            throws Exception {
        when(mConsentController.getUserConsent(anyInt(), anyString(), anyString()))
                .thenReturn(ComputerControlConsentManager.NOT_ALLOWED);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_PERMISSION_DENIED);
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
            android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED})
    public void processNewSessionRequest_appInteractionConsentEnabled_sendsPendingIntent()
            throws Exception {
        when(mAppInteractionAccessService.checkAccess(anyString(), anyString(), anyInt(),
                anyBoolean())).thenReturn(ACCESS_REQUESTABLE);
        IntentSender mockIntentSender = mock(IntentSender.class);
        when(mAppInteractionAccessService.createRequestAccessIntentSender(
                anyString(), any(), anyInt(), anyInt(), any(), any()))
                .thenReturn(mockIntentSender);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback).onSessionPending(mockIntentSender);
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
            android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED})
    public void processNewSessionRequest_appInteractionConsentEnabled_nullSender_failsSession()
            throws Exception {
        when(mAppInteractionAccessService.checkAccess(anyString(), anyString(), anyInt(),
                anyBoolean())).thenReturn(ACCESS_REQUESTABLE);
        when(mAppInteractionAccessService.createRequestAccessIntentSender(
                anyString(), any(), anyInt(), anyInt(), any(), any()))
                .thenReturn(null);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_PERMISSION_DENIED);
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
            android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED})
    public void processNewSessionRequest_consentEnabled_checkAccessDenied_failsSession()
            throws Exception {
        when(mAppInteractionAccessService.checkAccess(anyString(), anyString(), anyInt(),
                anyBoolean())).thenReturn(ACCESS_DENIED);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_PERMISSION_DENIED);
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
            android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED})
    public void processNewSessionRequest_consentEnabled_checkAccessRequestable_sendsPendingIntent()
            throws Exception {
        when(mAppInteractionAccessService.checkAccess(anyString(), anyString(), anyInt(),
                anyBoolean())).thenReturn(ACCESS_REQUESTABLE);
        IntentSender mockIntentSender = mock(IntentSender.class);
        when(mAppInteractionAccessService.createRequestAccessIntentSender(
                anyString(), any(), anyInt(), anyInt(), any(), any()))
                .thenReturn(mockIntentSender);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback).onSessionPending(mockIntentSender);
    }

    @Test
    @EnableFlags({Flags.FLAG_COMPUTER_CONTROL_CONSENT_MIGRATION,
            android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED})
    public void processNewSessionRequest_consentEnabled_checkAccessAllowed_createsSession()
            throws Exception {
        when(mAppInteractionAccessService.checkAccess(anyString(), anyString(), anyInt(),
                anyBoolean())).thenReturn(ACCESS_ALLOWED);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    public void isActiveComputerControlDisplay_sessionActive_returnsTrue() throws Exception {
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());

        IComputerControlSession session = mSessionArgumentCaptor.getValue();
        session.initialize(mLifecycleCallback, mSurface);

        assertTrue(mProcessor.isActiveComputerControlDisplay(VIRTUAL_DISPLAY_ID));
    }

    @Test
    public void isActiveComputerControlDisplay_sessionBlocked_returnsFalse() throws Exception {
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());

        IComputerControlSession session = mSessionArgumentCaptor.getValue();
        session.initialize(mLifecycleCallback, mSurface);

        session.notifyBlocked();

        assertFalse(mProcessor.isActiveComputerControlDisplay(VIRTUAL_DISPLAY_ID));
    }

    @Test
    public void isActiveComputerControlDisplay_invalidDisplay_returnsFalse() {
        assertFalse(mProcessor.isActiveComputerControlDisplay(999));
    }

    @Test
    public void getPreviewIntent_returnsWrappedIntent() throws Exception {
        Intent mockIntent = mock(Intent.class);
        PendingIntent mockPendingIntent = mock(PendingIntent.class);
        when(mockPendingIntent.getIntent()).thenReturn(mockIntent);

        ComputerControlSessionParams params = generateDefaultParamsBuilder()
                .setPreviewIntent(mockPendingIntent)
                .build();
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, params, mComputerControlSessionCallback);
        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());

        PendingIntent factoryResult = mock(PendingIntent.class);
        when(mPendingIntentFactory.create(any(), anyInt(), eq(mockIntent)))
                .thenReturn(factoryResult);

        PendingIntent result = mProcessor.getPreviewIntent(DEVICE_ID);

        assertSame(factoryResult, result);
    }

    @Test
    public void maximumNumberOfSessions_isBypassedForSuperAgent() throws Exception {
        try {
            when(mComputerControlPackageManager.isSuperAgent(anyString(), anyInt()))
                    .thenReturn(true);

            for (int i = 0; i < MAXIMUM_CONCURRENT_SESSIONS + 1; ++i) {
                mProcessor.processNewSessionRequest(
                        mAppThread, ATTRIBUTION_SOURCE, generateUniqueParamsBuilder(i).build(),
                        mComputerControlSessionCallback);
            }

            verify(mComputerControlSessionCallback,
                    timeout(CALLBACK_TIMEOUT_MS).times(MAXIMUM_CONCURRENT_SESSIONS + 1))
                    .onSessionCreated(
                            anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());
        } finally {
            for (IComputerControlSession session : mSessionArgumentCaptor.getAllValues()) {
                session.close();
            }
        }
    }

    @Test
    @DisableFlags(android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_SUPPORT_V5)
    public void targetVersionLessThanMinVersion_supportV5FlagDisabled_sessionCreated()
            throws Exception {
        ComputerControlSessionParams params = generateDefaultParamsBuilder()
                .setTargetComputerControlVersion(MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17 - 1)
                .build();

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, params, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());
    }

    @Test
    @DisableFlags(android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_REQUIRE_V5)
    public void targetVersionLessThanMinVersion_requireV5FlagDisabled_sessionCreated()
            throws Exception {
        ComputerControlSessionParams params = generateDefaultParamsBuilder()
                .setTargetComputerControlVersion(MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17 - 1)
                .build();

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, params, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());
    }

    @Test
    @EnableFlags({android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_SUPPORT_V5,
        android.companion.virtualdevice.flags.Flags.FLAG_COMPUTER_CONTROL_REQUIRE_V5})
    public void targetVersionLessThanMinVersion_sessionCreationFailed()
            throws Exception {
        ComputerControlSessionParams params = generateDefaultParamsBuilder()
                .setTargetComputerControlVersion(MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17 - 1)
                .build();

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, params, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_UNKNOWN);
    }

    @Test
    public void isPackageTargetableForAutomation_withManageConsentPermission_returnsTrue()
            throws Exception {
        final String targetPackage = "com.allowlisted.target";
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingPermission(
                        eq(android.Manifest.permission.MANAGE_COMPUTER_CONTROL_CONSENT));
        when(mComputerControlPackageManager.isPackageTargetableForAutomation(
                eq(targetPackage), eq(UserHandle.SYSTEM.getIdentifier())))
                .thenReturn(true);

        assertTrue(mProcessor.isPackageTargetableForAutomation(
                targetPackage, UserHandle.SYSTEM.getIdentifier(), Process.myUid(),
                OWNER_PACKAGE_NAME));
    }

    @Test
    public void isPackageTargetableForAutomation_approvedProductionAgent_returnsTrue()
            throws Exception {
        final String targetPackage = "com.allowlisted.target";
        when(mPermissionManager.checkUidPermission(eq(Process.myUid()), eq(ACCESS_COMPUTER_CONTROL),
                anyString())).thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mComputerControlPackageManager.isPackageApprovedToRunAutomation(eq(OWNER_PACKAGE_NAME),
                anyInt())).thenReturn(true);
        when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                eq(targetPackage), eq(OWNER_PACKAGE_NAME), eq(UserHandle.SYSTEM.getIdentifier())))
                .thenReturn(true);

        assertTrue(mProcessor.isPackageTargetableForAutomation(
                targetPackage, UserHandle.SYSTEM.getIdentifier(), Process.myUid(),
                OWNER_PACKAGE_NAME));
    }

    @Test
    public void isPackageTargetableForAutomation_notApprovedProductionAgent_throws()
            throws Exception {
        final String targetPackage = "com.allowlisted.target";
        when(mPermissionManager.checkUidPermission(eq(Process.myUid()), eq(ACCESS_COMPUTER_CONTROL),
                anyString())).thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mComputerControlPackageManager.isPackageApprovedToRunAutomation(eq(OWNER_PACKAGE_NAME),
                anyInt())).thenReturn(false);

        assertThrows(SecurityException.class, () ->
                mProcessor.isPackageTargetableForAutomation(
                        targetPackage, UserHandle.SYSTEM.getIdentifier(), Process.myUid(),
                        OWNER_PACKAGE_NAME));
    }

    @Test
    public void isPackageTargetableForAutomation_noPermissions_throws()
            throws Exception {
        final String targetPackage = "com.allowlisted.target";
        when(mPermissionManager.checkUidPermission(eq(Process.myUid()), eq(ACCESS_COMPUTER_CONTROL),
                anyString())).thenReturn(PackageManager.PERMISSION_DENIED);
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.flags = 0;
        when(mPackageManager.getApplicationInfo(
                eq(OWNER_PACKAGE_NAME), any(PackageManager.ApplicationInfoFlags.class)))
                .thenReturn(appInfo);

        assertThrows(SecurityException.class, () ->
                mProcessor.isPackageTargetableForAutomation(
                        targetPackage, UserHandle.SYSTEM.getIdentifier(), Process.myUid(),
                        OWNER_PACKAGE_NAME));
    }

    @Test
    public void isPackageTargetableForAutomation_superAgent_returnsTrue()
            throws Exception {
        final String targetPackage = "com.allowlisted.target";
        when(mPermissionManager.checkUidPermission(eq(Process.myUid()), eq(ACCESS_COMPUTER_CONTROL),
                anyString())).thenReturn(PackageManager.PERMISSION_DENIED);
        when(mComputerControlPackageManager.isSuperAgent(eq(OWNER_PACKAGE_NAME), anyInt()))
                .thenReturn(true);
        when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                eq(targetPackage), eq(OWNER_PACKAGE_NAME), eq(UserHandle.SYSTEM.getIdentifier())))
                .thenReturn(true);

        assertTrue(mProcessor.isPackageTargetableForAutomation(
                targetPackage, UserHandle.SYSTEM.getIdentifier(), Process.myUid(),
                OWNER_PACKAGE_NAME));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_CROSS_DEVICE_AUTHENTICATION)
    public void processNewSessionRequest_withRemoteDeviceAuthToken_succeeds()
            throws Exception {
        byte[] payload = new byte[]{1, 2, 3};
        CrossDeviceAuthenticatedMessage message = mock(CrossDeviceAuthenticatedMessage.class);
        when(message.isDeviceLocked()).thenReturn(false);
        when(message.isCallingPackageInForeground()).thenReturn(true);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, generateCrossDeviceParams(payload),
                mComputerControlSessionCallback);

        ArgumentCaptor<OutcomeReceiver> receiverCaptor =
                ArgumentCaptor.forClass(OutcomeReceiver.class);
        verify(mAuthenticationPolicyManager).parseCrossDeviceAuthenticationRequest(
                eq(payload), eq(OWNER_PACKAGE_NAME), any(CrossDeviceAuthenticationExtensions.class),
                any(), receiverCaptor.capture());

        receiverCaptor.getValue().onResult(message);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), mSessionArgumentCaptor.capture());
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_CROSS_DEVICE_AUTHENTICATION)
    public void processNewSessionRequest_withRemoteDeviceAuthToken_authFails_fails()
            throws Exception {
        byte[] payload = new byte[]{1, 2, 3};
        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, generateCrossDeviceParams(payload),
                mComputerControlSessionCallback);

        ArgumentCaptor<OutcomeReceiver> receiverCaptor =
                ArgumentCaptor.forClass(OutcomeReceiver.class);
        verify(mAuthenticationPolicyManager).parseCrossDeviceAuthenticationRequest(
                eq(payload), eq(OWNER_PACKAGE_NAME), any(CrossDeviceAuthenticationExtensions.class),
                any(), receiverCaptor.capture());

        receiverCaptor.getValue().onError(mock(CrossDeviceAuthenticationException.class));

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_PERMISSION_DENIED);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_CROSS_DEVICE_AUTHENTICATION)
    public void processNewSessionRequest_withRemoteDeviceAuthToken_deviceLocked_fails()
            throws Exception {
        byte[] payload = new byte[]{1, 2, 3};
        CrossDeviceAuthenticatedMessage message = mock(CrossDeviceAuthenticatedMessage.class);
        when(message.isDeviceLocked()).thenReturn(true);
        when(message.isCallingPackageInForeground()).thenReturn(true);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, generateCrossDeviceParams(payload),
                mComputerControlSessionCallback);

        ArgumentCaptor<OutcomeReceiver> receiverCaptor =
                ArgumentCaptor.forClass(OutcomeReceiver.class);
        verify(mAuthenticationPolicyManager).parseCrossDeviceAuthenticationRequest(
                eq(payload), eq(OWNER_PACKAGE_NAME), any(CrossDeviceAuthenticationExtensions.class),
                any(), receiverCaptor.capture());

        receiverCaptor.getValue().onResult(message);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_DEVICE_LOCKED);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_CROSS_DEVICE_AUTHENTICATION)
    public void processNewSessionRequest_withRemoteDeviceAuthToken_agentNotInForeground_fails()
            throws Exception {
        byte[] payload = new byte[]{1, 2, 3};
        CrossDeviceAuthenticatedMessage message = mock(CrossDeviceAuthenticatedMessage.class);
        when(message.isDeviceLocked()).thenReturn(false);
        when(message.isCallingPackageInForeground()).thenReturn(false);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, generateCrossDeviceParams(payload),
                mComputerControlSessionCallback);

        ArgumentCaptor<OutcomeReceiver> receiverCaptor =
                ArgumentCaptor.forClass(OutcomeReceiver.class);
        verify(mAuthenticationPolicyManager).parseCrossDeviceAuthenticationRequest(
                eq(payload), eq(OWNER_PACKAGE_NAME), any(CrossDeviceAuthenticationExtensions.class),
                any(), receiverCaptor.capture());

        receiverCaptor.getValue().onResult(message);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS))
                .onSessionCreationFailed(ComputerControlSession.ERROR_PERMISSION_DENIED);
    }

    @Test
    public void processNewSessionRequest_callingUidMismatch_throwsException() throws Exception {
        when(mPackageManager.getPackageUidAsUser(eq(OWNER_PACKAGE_NAME), anyInt()))
                .thenReturn(ATTRIBUTION_SOURCE.getUid() + 1);

        assertThrows(SecurityException.class,
                () -> mProcessor.processNewSessionRequest(
                        mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS,
                        mComputerControlSessionCallback));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_SUPPORT_V5)
    public void processNewSessionRequest_isNotAssistant_throwsException() {
        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of("com.another.assistant"));

        assertThrows(SecurityException.class,
                () -> mProcessor.processNewSessionRequest(
                        mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS,
                        mComputerControlSessionCallback));
    }

    @Test
    public void processNewSessionRequest_superAgent_sessionCreated() throws Exception {
        when(mComputerControlPackageManager.isSuperAgent(eq(OWNER_PACKAGE_NAME), anyInt()))
                .thenReturn(true);
        when(mPermissionManager.checkUidPermission(
                anyInt(), eq(ACCESS_COMPUTER_CONTROL), anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS).times(1))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    public void processNewSessionRequest_noPermission_testOnly_sessionCreated() throws Exception {
        when(mPermissionManager.checkUidPermission(
                anyInt(), eq(ACCESS_COMPUTER_CONTROL), anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        ApplicationInfo testAppInfo = new ApplicationInfo();
        testAppInfo.flags = ApplicationInfo.FLAG_TEST_ONLY;
        when(mPackageManager.getApplicationInfo(
                eq(OWNER_PACKAGE_NAME), any(PackageManager.ApplicationInfoFlags.class)))
                .thenReturn(testAppInfo);

        mProcessor.processNewSessionRequest(
                mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS, mComputerControlSessionCallback);

        verify(mComputerControlSessionCallback, timeout(CALLBACK_TIMEOUT_MS).times(1))
                .onSessionCreated(anyInt(), anyInt(), anyInt(), any());
    }

    @Test
    public void processNewSessionRequest_noPermission_nonTestOnly_throwsException()
            throws Exception {
        when(mPermissionManager.checkUidPermission(
                anyInt(), eq(ACCESS_COMPUTER_CONTROL), anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.flags = 0;
        when(mPackageManager.getApplicationInfo(
                eq(OWNER_PACKAGE_NAME), any(PackageManager.ApplicationInfoFlags.class)))
                .thenReturn(appInfo);

        assertThrows(SecurityException.class,
                () -> mProcessor.processNewSessionRequest(
                        mAppThread, ATTRIBUTION_SOURCE, DEFAULT_PARAMS,
                        mComputerControlSessionCallback));
    }

    @Test
    public void isComputerControlAvailable_nullPackageName_returnsFalse() {
        AttributionSource nullPackageSource = new AttributionSource(Process.myUid(), null, "tag");
        assertFalse(mProcessor.isComputerControlAvailable(nullPackageSource));
    }

    @Test
    public void isComputerControlAvailable_validCaller_returnsTrue() {
        assertTrue(mProcessor.isComputerControlAvailable(ATTRIBUTION_SOURCE));
    }

    @Test
    public void isComputerControlAvailable_notApproved_returnsFalse() {
        when(mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                eq(OWNER_PACKAGE_NAME), anyInt()))
                .thenReturn(false);

        assertFalse(mProcessor.isComputerControlAvailable(ATTRIBUTION_SOURCE));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_SUPPORT_V5)
    public void isComputerControlAvailable_isNotAssistant_returnsFalse() {
        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of("com.another.assistant"));

        assertFalse(mProcessor.isComputerControlAvailable(ATTRIBUTION_SOURCE));
    }

    @Test
    public void isComputerControlAvailable_superAgent_noPermissions_returnsTrue() {
        when(mComputerControlPackageManager.isSuperAgent(eq(OWNER_PACKAGE_NAME), anyInt()))
                .thenReturn(true);
        when(mPermissionManager.checkUidPermission(
                anyInt(), eq(ACCESS_COMPUTER_CONTROL), anyString()))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        assertTrue(mProcessor.isComputerControlAvailable(ATTRIBUTION_SOURCE));
    }

    @Test
    public void isPackageApprovedToRunAutomation_delegatesToComputerControlPackageManager() {
        when(mComputerControlPackageManager.isPackageApprovedToRunAutomation(
                eq(OWNER_PACKAGE_NAME), eq(CALLING_USER_ID)))
                .thenReturn(true);

        assertTrue(mProcessor.isPackageApprovedToRunAutomation(
                OWNER_PACKAGE_NAME, CALLING_USER_ID));
        verify(mComputerControlPackageManager).isPackageApprovedToRunAutomation(
                OWNER_PACKAGE_NAME, CALLING_USER_ID);
    }

    @Test
    public void getComputerControlSessionOwnerForDisplay_unknownDisplay_returnsInvalidUid() {
        assertEquals(Process.INVALID_UID, mProcessor.getComputerControlSessionOwnerForDisplay(999));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_CROSS_DEVICE_NOTIFICATIONS)
    public void onUserSwitching_differentUser_updatesCdmMonitor() {
        mProcessor.initialize();

        verify(mCompanionDeviceManagerInternal,
                timeout(CALLBACK_TIMEOUT_MS)).addOnAssociationsChangedListener(any(), anyInt());
        clearInvocations(mCompanionDeviceManagerInternal);

        int newUserId = 99;
        UserInfo userInfo = new UserInfo();
        userInfo.id = newUserId;
        mProcessor.onUserSwitchingTo(new TargetUser(userInfo));

        // Since processor was instantiated, it initialized CdmMonitor for the original userId.
        // It then stops the old one and registers again for newUserId.
        verify(mCompanionDeviceManagerInternal,
                timeout(CALLBACK_TIMEOUT_MS)).removeOnAssociationsChangedListener(any(), anyInt());
        verify(mCompanionDeviceManagerInternal,
                timeout(CALLBACK_TIMEOUT_MS)).addOnAssociationsChangedListener(any(),
                eq(newUserId));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_CROSS_DEVICE_NOTIFICATIONS)
    public void onUserSwitching_sameUser_doesNotUpdateCdmMonitor() {
        mProcessor.initialize();

        verify(mCompanionDeviceManagerInternal,
                timeout(CALLBACK_TIMEOUT_MS)).addOnAssociationsChangedListener(any(), anyInt());
        clearInvocations(mCompanionDeviceManagerInternal);

        UserInfo userInfo = new UserInfo();
        userInfo.id = mContext.getUserId();
        mProcessor.onUserSwitchingTo(new TargetUser(userInfo));

        verify(mCompanionDeviceManagerInternal, never()).removeOnAssociationsChangedListener(any(),
                anyInt());
    }

    private void verifySessionClosed() throws Exception {
        verify(mVirtualDevice, timeout(SESSION_CLOSE_TIMEOUT_MS)).close();
        verify(mLifecycleCallback, timeout(SESSION_CLOSE_TIMEOUT_MS)).onClosed(anyInt());
    }

    private static ComputerControlSessionParams.Builder generateUniqueParamsBuilder(int index) {
        return generateParamsBuilder(ComputerControlSessionImplTest.class.getSimpleName() + index);
    }

    private static ComputerControlSessionParams.Builder generateDefaultParamsBuilder() {
        return generateParamsBuilder(ComputerControlSessionImplTest.class.getSimpleName());
    }

    private static ComputerControlSessionParams.Builder generateParamsBuilder(
            @NonNull String name) {
        return new ComputerControlSessionParams.Builder()
                .setName(name)
                .setTargetPackageNames(List.of(TARGET_PACKAGE))
                .setAppInteractionAttribution(APP_INTERACTION_ATTRIBUTION)
                .setNotificationParams(NOTIFICATION_PARAMS)
                .setTargetComputerControlVersion(MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17)
                .setPreviewIntent(mock(PendingIntent.class));
    }

    private static ComputerControlSessionParams generateCrossDeviceParams(byte[] payload) {
        return generateDefaultParamsBuilder()
                .setTargetComputerControlVersion(6)
                .setRemoteDeviceAuthToken(payload)
                .build();
    }
}
