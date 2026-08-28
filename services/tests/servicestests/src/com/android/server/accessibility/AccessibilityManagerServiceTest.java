/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.server.accessibility;

import static android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON;
import static android.provider.Settings.Secure.ACCESSIBILITY_BUTTON_MODE_FLOATING_MENU;
import static android.provider.Settings.Secure.ACCESSIBILITY_BUTTON_MODE_GESTURE;
import static android.provider.Settings.Secure.ACCESSIBILITY_BUTTON_MODE_NAVIGATION_BAR;
import static android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL;
import static android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN;
import static android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_NONE;
import static android.provider.Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW;
import static android.provider.Settings.Secure.NAVIGATION_MODE;
import static android.provider.Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_SHOWN;
import static android.provider.Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN;
import static android.security.advancedprotection.AdvancedProtectionManager.ADVANCED_PROTECTION_SYSTEM_ENTITY;
import static android.security.advancedprotection.AdvancedProtectionManager.FEATURE_ID_RESTRICT_NON_TOOL_A11Y_SERVICES;
import static android.view.WindowManagerPolicyConstants.NAV_BAR_MODE_3BUTTON;
import static android.view.WindowManagerPolicyConstants.NAV_BAR_MODE_GESTURAL;
import static android.view.accessibility.Flags.FLAG_ALLOW_A11Y_BUTTON_ON_LARGE_SCREEN;
import static android.view.accessibility.Flags.FLAG_ENABLE_TRUSTED_ACCESSIBILITY_SERVICE_API;
import static android.view.accessibility.Flags.FLAG_ENABLE_MAGNIFICATION_NEW_SETTINGS_PAGE;

import static com.android.hardware.input.Flags.enableKeyboardA11yConfirmationDialogs;
import static com.android.internal.accessibility.AccessibilityShortcutController.ACCESSIBILITY_HEARING_AIDS_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.MAGNIFICATION_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.MAGNIFICATION_CONTROLLER_NAME;
import static com.android.internal.accessibility.common.ShortcutConstants.USER_SHORTCUT_TYPES;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.GESTURE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.HARDWARE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.KEY_GESTURE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.QUICK_SETTINGS;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.SOFTWARE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.TOP_ROW_KEY;
import static com.android.internal.accessibility.dialog.AccessibilityButtonChooserActivity.EXTRA_TYPE_TO_CHOOSE;
import static com.android.server.accessibility.AccessibilityManagerService.ACTION_DISMISS_KEY_GESTURE_CONFIRM_DIALOG;
import static com.android.server.accessibility.AccessibilityManagerService.ACTION_LAUNCH_ACCESSIBILITY_SHORTCUT_CHOOSER_DIALOG;
import static com.android.server.accessibility.AccessibilityManagerService.ACTION_LAUNCH_HEARING_DEVICES_DIALOG;
import static com.android.server.accessibility.AccessibilityManagerService.ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.IAccessibilityServiceClient;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.PendingIntent;
import android.app.RemoteAction;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.UserInfo;
import android.content.res.XmlResourceParser;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.input.IInputManager;
import android.hardware.input.InputManager;
import android.hardware.input.InputManagerGlobal;
import android.hardware.input.KeyGestureEvent;
import android.media.AudioManagerInternal;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.LocaleList;
import android.os.Looper;
import android.os.PermissionEnforcer;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.test.FakePermissionEnforcer;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.security.advancedprotection.AdvancedProtectionFeature;
import android.security.advancedprotection.AdvancedProtectionManager;
import android.security.advancedprotection.IAdvancedProtectionFeatureCallback;
import android.security.advancedprotection.IAdvancedProtectionService;
import android.testing.AndroidTestingRunner;
import android.testing.TestableContext;
import android.testing.TestableLooper;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.IntArray;
import android.view.Display;
import android.view.DisplayAdjustments;
import android.view.DisplayInfo;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityWindowAttributes;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.accessibility.IAccessibilityManager;
import android.view.accessibility.IAccessibilityManagerClient;
import android.view.accessibility.IUserInitializationCompleteCallback;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.compatibility.common.util.TestUtils;
import com.android.internal.R;
import com.android.internal.accessibility.AccessibilityShortcutController;
import com.android.internal.accessibility.common.KeyGestureEventConstants;
import com.android.internal.accessibility.common.ShortcutChooserDialogConstants;
import com.android.internal.accessibility.common.ShortcutConstants;
import com.android.internal.accessibility.common.ShortcutConstants.FloatingMenuSize;
import com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType;
import com.android.internal.accessibility.dialog.AccessibilityButtonChooserActivity;
import com.android.internal.accessibility.dialog.AccessibilityShortcutChooserActivity;
import com.android.internal.accessibility.util.AccessibilityUtils;
import com.android.internal.accessibility.util.ShortcutUtils;
import com.android.internal.compat.IPlatformCompat;
import com.android.internal.content.PackageMonitor;
import com.android.internal.os.BackgroundThread;
import com.android.server.AccessibilityManagerInternal;
import com.android.server.AccessibilityManagerInternal.AccessibilityFeatureRestrictedCounts;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.accessibility.AccessibilityManagerService.AccessibilityDisplayListener;
import com.android.server.accessibility.magnification.FullScreenMagnificationController;
import com.android.server.accessibility.magnification.MagnificationConnectionManager;
import com.android.server.accessibility.magnification.MagnificationController;
import com.android.server.accessibility.magnification.MagnificationProcessor;
import com.android.server.accessibility.utils.TileServiceUtil;
import com.android.server.pm.UserManagerInternal;
import com.android.server.statusbar.StatusBarManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.WindowManagerInternal;

import com.google.common.truth.Correspondence;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.AdditionalAnswers;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;
import org.mockito.Spy;
import org.mockito.internal.util.reflection.FieldReader;
import org.mockito.internal.util.reflection.FieldSetter;
import org.mockito.stubbing.Answer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * APCT tests for {@link AccessibilityManagerService}.
 */
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper
@SuppressWarnings("GuardedBy")
public class AccessibilityManagerServiceTest {
    @Rule
    public final A11yTestableContext mTestableContext = new A11yTestableContext(
            ApplicationProvider.getApplicationContext());

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final int ACTION_ID = 20;
    private static final String LABEL = "label";
    private static final String INTENT_ACTION = "TESTACTION";
    private static final String DESCRIPTION = "description";
    private static final PendingIntent TEST_PENDING_INTENT = PendingIntent.getBroadcast(
            ApplicationProvider.getApplicationContext(), 0, new Intent(INTENT_ACTION)
                    .setPackage(ApplicationProvider.getApplicationContext().getPackageName()),
            PendingIntent.FLAG_MUTABLE_UNAUDITED);
    private static final RemoteAction TEST_ACTION = new RemoteAction(
            Icon.createWithContentUri("content://test"),
            LABEL,
            DESCRIPTION,
            TEST_PENDING_INTENT);

    private static final int FAKE_SYSTEMUI_UID = 1000;

    private static final int TEST_DISPLAY = Display.DEFAULT_DISPLAY + 1;
    private static final int TEST_USER_ID_1 = 100;
    private static final int TEST_USER_ID_2 = 101;
    private static final String TEST_PACKAGE_NAME = "com.android.test";
    private static final String TARGET_MAGNIFICATION = MAGNIFICATION_CONTROLLER_NAME;
    private static final ComponentName TARGET_ALWAYS_ON_A11Y_SERVICE =
            new ComponentName("FakePackage", "AlwaysOnA11yService");
    private static final ComponentName TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE =
            new ComponentName("FakePackage", "RequireShortcutA11yService");
    private static final String TARGET_ALWAYS_ON_A11Y_SERVICE_TILE_CLASS = "TileService";
    private static final ComponentName TARGET_STANDARD_A11Y_SERVICE =
            new ComponentName("FakePackage", "StandardA11yService");
    private static final String TARGET_STANDARD_A11Y_SERVICE_NAME =
            TARGET_STANDARD_A11Y_SERVICE.flattenToString();

    static final ComponentName COMPONENT_NAME = new ComponentName(
            "com.android.server.accessibility", "AccessibilityManagerServiceTest");
    static final int SERVICE_ID = 42;

    @Mock
    private AccessibilityServiceInfo mMockServiceInfo;
    @Mock
    private ResolveInfo mMockResolveInfo;
    @Mock
    private AccessibilitySystemSupport mMockSystemSupport;
    @Mock
    private WindowManagerInternal.AccessibilityControllerInternal mMockA11yController;
    @Mock
    private PackageManager mMockPackageManager;
    @Mock
    private PackageManagerInternal mMockPackageManagerInternal;
    @Mock
    private WindowManagerInternal mMockWindowManagerService;
    @Mock
    private AccessibilitySecurityPolicy mMockSecurityPolicy;
    @Mock
    private SystemActionPerformer mMockSystemActionPerformer;
    @Mock
    private AccessibilityWindowManager mMockA11yWindowManager;
    @Mock
    private ActivityTaskManagerInternal mMockActivityTaskManagerInternal;
    @Mock
    private AudioManagerInternal mMockAudioManagerInternal;
    @Mock
    private UserManagerInternal mMockUserManagerInternal;
    @Mock
    private IBinder mMockBinder;
    @Mock
    private IAccessibilityServiceClient mMockServiceClient;
    @Mock
    private MagnificationConnectionManager mMockMagnificationConnectionManager;
    @Mock
    private MagnificationController mMockMagnificationController;
    @Mock
    private FullScreenMagnificationController mMockFullScreenMagnificationController;
    @Mock
    private ProxyManager mProxyManager;
    @Mock
    private StatusBarManagerInternal mStatusBarManagerInternal;
    @Mock
    private DevicePolicyManager mDevicePolicyManager;
    @Mock
    private HearingDevicePhoneCallNotificationController
            mMockHearingDevicePhoneCallNotificationController;
    @Mock
    private IAdvancedProtectionService mMockAdvancedProtectionServiceBinder;

    @Mock
    private IInputManager mMockInputManagerService;
    private InputManagerGlobal.TestSession mInputManagerTestSession;
    @Spy
    private IUserInitializationCompleteCallback mUserInitializationCompleteCallback;
    @Captor
    private ArgumentCaptor<Intent> mIntentArgumentCaptor;
    private IAccessibilityManager mA11yManagerServiceOnDevice;
    private AccessibilityServiceConnection mAccessibilityServiceConnection;
    private AccessibilityInputFilter mInputFilter;
    private AccessibilityManagerService mA11yms;
    private TestableLooper mTestableLooper;
    private Handler mHandler;
    private FakePermissionEnforcer mFakePermissionEnforcer;
    private TestDisplayManagerWrapper mTestDisplayManagerWrapper;
    private AutoCloseable mCloseable;

    @Before
    public void setUp() throws Exception {
        mCloseable = MockitoAnnotations.openMocks(this);
        mTestableLooper = TestableLooper.get(this);
        mHandler = new Handler(mTestableLooper.getLooper());
        mFakePermissionEnforcer = new FakePermissionEnforcer();
        mFakePermissionEnforcer.grant(Manifest.permission.QUERY_ADVANCED_PROTECTION_MODE);
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_USERS);
        mFakePermissionEnforcer.grant(Manifest.permission.START_ACTIVITIES_FROM_BACKGROUND);
        AdvancedProtectionManager advancedProtectionManager =
                new AdvancedProtectionManager(
                        mMockAdvancedProtectionServiceBinder); // Assuming constructor signature
        mTestableContext.addMockSystemService(AdvancedProtectionManager.class,
                advancedProtectionManager);

        LocalServices.removeServiceForTest(WindowManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.removeServiceForTest(AudioManagerInternal.class);
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.removeServiceForTest(StatusBarManagerInternal.class);
        LocalServices.removeServiceForTest(PermissionEnforcer.class);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(
                WindowManagerInternal.class, mMockWindowManagerService);
        LocalServices.addService(
                ActivityTaskManagerInternal.class, mMockActivityTaskManagerInternal);
        LocalServices.addService(
                AudioManagerInternal.class, mMockAudioManagerInternal);
        LocalServices.addService(
                UserManagerInternal.class, mMockUserManagerInternal);
        LocalServices.addService(StatusBarManagerInternal.class, mStatusBarManagerInternal);
        mTestableContext.addMockSystemService(DevicePolicyManager.class, mDevicePolicyManager);
        // mock DPM#getPermittedAccessibilityServices=null means all A11yServices are permitted
        when(mDevicePolicyManager.getPermittedAccessibilityServices(anyInt())).thenReturn(null);

        mInputManagerTestSession = InputManagerGlobal.createTestSession(mMockInputManagerService);
        InputManager mockInputManager = new InputManager(mTestableContext);
        mTestableContext.addMockSystemService(InputManager.class, mockInputManager);

        when(mMockPackageManagerInternal.getSystemUiServiceComponent()).thenReturn(
                new ComponentName("com.android.systemui", "com.android.systemui.SystemUIService"));
        when(mMockPackageManagerInternal.getPackageUid(eq("com.android.systemui"), anyLong(),
                anyInt())).thenReturn(FAKE_SYSTEMUI_UID);
        LocalServices.addService(PackageManagerInternal.class, mMockPackageManagerInternal);

        when(mMockMagnificationController.getMagnificationConnectionManager()).thenReturn(
                mMockMagnificationConnectionManager);
        when(mMockMagnificationController.getFullScreenMagnificationController()).thenReturn(
                mMockFullScreenMagnificationController);
        when(mMockMagnificationController.isFullScreenMagnificationControllerInitialized())
                .thenReturn(true);
        when(mMockWindowManagerService.getAccessibilityController()).thenReturn(
                mMockA11yController);
        when(mMockA11yController.isAccessibilityTracingEnabled()).thenReturn(false);
        when(mMockUserManagerInternal.isUserUnlockingOrUnlocked(anyInt())).thenReturn(true);
        when(mMockSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(anyInt()))
                .then(AdditionalAnswers.returnsFirstArg());
        when(mMockSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(
                eq(UserHandle.USER_CURRENT)))
                .thenReturn(mTestableContext.getUserId());
        mInputFilter = Mockito.mock(AccessibilityInputFilter.class);

        mTestDisplayManagerWrapper = new TestDisplayManagerWrapper(mTestableContext);
        mTestDisplayManagerWrapper.mDisplays = createFakeDisplayList(Display.TYPE_INTERNAL,
                Display.TYPE_EXTERNAL);

        mA11yms = new AccessibilityManagerService(
                mTestableContext,
                mHandler,
                mMockPackageManager,
                mMockSecurityPolicy,
                mMockSystemActionPerformer,
                mMockA11yWindowManager,
                mTestDisplayManagerWrapper,
                mMockMagnificationController,
                mInputFilter,
                mProxyManager,
                mFakePermissionEnforcer,
                mMockHearingDevicePhoneCallNotificationController);

        switchUser(mTestableContext.getUserId());
        mA11yms.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        FieldSetter.setField(mA11yms,
                AccessibilityManagerService.class.getDeclaredField("mHasInputFilter"), true);
        FieldSetter.setField(mA11yms,
                AccessibilityManagerService.class.getDeclaredField("mInputFilter"), mInputFilter);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mTestableContext.getUserId(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        AccessibilityManager am = mTestableContext.getSystemService(AccessibilityManager.class);
        mA11yManagerServiceOnDevice = (IAccessibilityManager) new FieldReader(am,
                AccessibilityManager.class.getDeclaredField("mService")).read();
        FieldSetter.setField(am, AccessibilityManager.class.getDeclaredField("mService"), mA11yms);
        FieldSetter.setField(mMockA11yWindowManager,
                AccessibilityWindowManager.class.getDeclaredField("mHostEmbeddedMap"),
                new ArrayMap<>());
        Mockito.clearInvocations(mMockMagnificationConnectionManager);
        Mockito.clearInvocations(mMockMagnificationController);
    }

    @After
    public void cleanUp() throws Exception {
        if (mTestableLooper != null) {
            mTestableLooper.processAllMessages();
        }
        AccessibilityManager am = mTestableContext.getSystemService(AccessibilityManager.class);
        FieldSetter.setField(
                am, AccessibilityManager.class.getDeclaredField("mService"),
                mA11yManagerServiceOnDevice);
        if (mInputManagerTestSession != null) {
            mInputManagerTestSession.close();
        }
        if (mCloseable != null) {
            mCloseable.close();
        }
    }

    private void setupAccessibilityServiceConnection(int serviceInfoFlag) {
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        when(mMockServiceInfo.getResolveInfo()).thenReturn(mMockResolveInfo);
        mMockResolveInfo.serviceInfo = mock(ServiceInfo.class);
        mMockResolveInfo.serviceInfo.packageName = "packageName";
        mMockResolveInfo.serviceInfo.name = "className";
        mMockResolveInfo.serviceInfo.applicationInfo = mock(ApplicationInfo.class);

        when(mMockBinder.queryLocalInterface(any())).thenReturn(mMockServiceClient);
        when(mMockSystemSupport.getKeyEventDispatcher()).thenReturn(mock(KeyEventDispatcher.class));
        when(mMockSystemSupport.getMagnificationProcessor()).thenReturn(
                mock(MagnificationProcessor.class));
        mTestableContext.addMockService(COMPONENT_NAME, mMockBinder);

        when(mMockServiceInfo.getComponentName()).thenReturn(COMPONENT_NAME);
        when(mMockServiceInfo.getId()).thenReturn(COMPONENT_NAME.flattenToString());
        userState.mInstalledServicesMap.put(COMPONENT_NAME, mMockServiceInfo);

        mMockServiceInfo.flags = serviceInfoFlag;
        mAccessibilityServiceConnection = new AccessibilityServiceConnection(
                userState,
                mTestableContext,
                COMPONENT_NAME,
                mMockServiceInfo,
                SERVICE_ID,
                mHandler,
                new Object(),
                mMockSecurityPolicy,
                mMockSystemSupport,
                mA11yms.getTraceManager(),
                mMockWindowManagerService,
                mMockSystemActionPerformer,
                mMockA11yWindowManager,
                mMockActivityTaskManagerInternal,
                userState.mUserId);
        mAccessibilityServiceConnection.bindLocked();
    }

    @Test
    public void testUnregisterUiTestAutomationService_findsCorrectManager() throws Exception {
        IAccessibilityServiceClient mockClient = mock(IAccessibilityServiceClient.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockClient.asBinder()).thenReturn(mockBinder);

        AccessibilityUserState userState1 = new AccessibilityUserState(TEST_USER_ID_1,
                mTestableContext, mA11yms, new Object());
        AccessibilityUserState userState2 = new AccessibilityUserState(TEST_USER_ID_2,
                mTestableContext, mA11yms, new Object());

        Object lock = new Object();
        UiAutomationManager uiAutomationManager1 = new UiAutomationManager(lock, TEST_USER_ID_1);
        UiAutomationManager uiAutomationManager2 = new UiAutomationManager(lock, TEST_USER_ID_2);

        Field uiAutomationManagerField = AccessibilityUserState.class
                .getDeclaredField("mUiAutomationManager");
        uiAutomationManagerField.setAccessible(true);
        uiAutomationManagerField.set(userState1, uiAutomationManager1);
        uiAutomationManagerField.set(userState2, uiAutomationManager2);

        mA11yms.mUserStates.put(TEST_USER_ID_1, userState1);
        mA11yms.mUserStates.put(TEST_USER_ID_2, userState2);

        KeyEventDispatcher mockKeyEventDispatcher = mock(KeyEventDispatcher.class);
        when(mMockSystemSupport.getKeyEventDispatcher()).thenReturn(mockKeyEventDispatcher);

        // Register the service on User 101's manager.
        IBinder mockOwner = new Binder();
        AccessibilityServiceInfo info = new AccessibilityServiceInfo();

        uiAutomationManager2.registerUiTestAutomationServiceLocked(
                mockOwner, mockClient, mTestableContext, info, 1,
                new Handler(Looper.getMainLooper()),
                mMockSecurityPolicy, mMockSystemSupport, mA11yms.getTraceManager(),
                mMockWindowManagerService, mMockSystemActionPerformer, mMockA11yWindowManager, 0);

        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        assertTrue(uiAutomationManager2.isUiAutomationRunningLocked());
        assertFalse(uiAutomationManager1.isUiAutomationRunningLocked());

        mA11yms.unregisterUiTestAutomationService(mockClient);

        assertFalse(uiAutomationManager2.isUiAutomationRunningLocked());
    }

    @SmallTest
    @Test
    public void testRegisterSystemActionWithoutPermission() throws Exception {
        mFakePermissionEnforcer.revoke(Manifest.permission.MANAGE_ACCESSIBILITY);
        assertThrows(SecurityException.class,
                () -> mA11yms.registerSystemAction(TEST_ACTION, ACTION_ID));
        verify(mMockSystemActionPerformer, never()).registerSystemAction(ACTION_ID, TEST_ACTION);
    }

    @SmallTest
    @Test
    public void testRegisterSystemAction() throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        mA11yms.registerSystemAction(TEST_ACTION, ACTION_ID);
        verify(mMockSystemActionPerformer).registerSystemAction(ACTION_ID, TEST_ACTION);
    }

    @Test
    public void testUnregisterSystemActionWithoutPermission() throws Exception {
        mFakePermissionEnforcer.revoke(Manifest.permission.MANAGE_ACCESSIBILITY);
        assertThrows(SecurityException.class,
                () -> mA11yms.unregisterSystemAction(ACTION_ID));
        verify(mMockSystemActionPerformer, never()).unregisterSystemAction(ACTION_ID);
    }

    @SmallTest
    @Test
    public void testUnregisterSystemAction() throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        mA11yms.unregisterSystemAction(ACTION_ID);
        verify(mMockSystemActionPerformer).unregisterSystemAction(ACTION_ID);
    }

    @SmallTest
    @Test
    public void testOnSystemActionsChanged() throws Exception {
        setupAccessibilityServiceConnection(0);
        mTestableLooper.processAllMessages();
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());

        mA11yms.notifySystemActionsChangedLocked(userState);
        mTestableLooper.processAllMessages();

        verify(mMockServiceClient).onSystemActionsChanged();
    }

    @SmallTest
    @Test
    public void testRegisterProxy() throws Exception {
        mA11yms.registerProxyForDisplay(mMockServiceClient, TEST_DISPLAY);
        verify(mProxyManager).registerProxy(eq(mMockServiceClient), eq(TEST_DISPLAY), anyInt(),
                eq(mMockSecurityPolicy),
                eq(mA11yms), eq(mA11yms.getTraceManager()),
                eq(mMockWindowManagerService));
    }

    @SmallTest
    @Test
    public void testRegisterProxyWithoutA11yPermissionOrRole() throws Exception {
        doThrow(SecurityException.class).when(mMockSecurityPolicy)
                .checkForAccessibilityPermissionOrDisplayOwnership(TEST_DISPLAY);

        assertThrows(SecurityException.class,
                () -> mA11yms.registerProxyForDisplay(mMockServiceClient, TEST_DISPLAY));
        verify(mProxyManager, never()).registerProxy(any(), anyInt(), anyInt(), any(),
                any(), any(), any());
    }

    @SmallTest
    @Test
    public void testRegisterProxyForDefaultDisplay() throws Exception {
        doThrow(SecurityException.class).when(mMockSecurityPolicy)
                .checkForAccessibilityPermissionOrDisplayOwnership(Display.DEFAULT_DISPLAY);
        assertThrows(SecurityException.class,
                () -> mA11yms.registerProxyForDisplay(mMockServiceClient, Display.DEFAULT_DISPLAY));
        verify(mProxyManager, never()).registerProxy(any(), anyInt(), anyInt(), any(),
                any(), any(), any());
    }

    @SmallTest
    @Test
    public void testRegisterProxyForInvalidDisplay() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> mA11yms.registerProxyForDisplay(mMockServiceClient, Display.INVALID_DISPLAY));
        verify(mProxyManager, never()).registerProxy(any(), anyInt(), anyInt(), any(),
                any(), any(), any());
    }

    @SmallTest
    @Test
    public void testUnRegisterProxyWithPermission() throws Exception {
        mA11yms.registerProxyForDisplay(mMockServiceClient, TEST_DISPLAY);
        mA11yms.unregisterProxyForDisplay(TEST_DISPLAY);

        verify(mProxyManager).unregisterProxy(TEST_DISPLAY);
    }

    @SmallTest
    @Test
    public void testUnRegisterProxyWithoutA11yPermissionOrDisplayOwnership() {
        doThrow(SecurityException.class).when(mMockSecurityPolicy)
                .checkForAccessibilityPermissionOrDisplayOwnership(TEST_DISPLAY);

        assertThrows(SecurityException.class,
                () -> mA11yms.unregisterProxyForDisplay(TEST_DISPLAY));
        verify(mProxyManager, never()).unregisterProxy(TEST_DISPLAY);
    }

    @SmallTest
    @Test
    public void testOnMagnificationTransitionFailed_capabilitiesIsAll_fallBackToPreviousMode() {
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        userState.setMagnificationCapabilitiesLocked(ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
        userState.setMagnificationModeLocked(Display.DEFAULT_DISPLAY,
                ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
        );

        mA11yms.onMagnificationTransitionEndedLocked(Display.DEFAULT_DISPLAY, false);

        assertThat(userState.getMagnificationModeLocked(Display.DEFAULT_DISPLAY)).isEqualTo(
                ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW);

    }

    @SmallTest
    @Test
    public void testOnMagnificationTransitionSuccess_capabilitiesIsAll_inputFilterRefreshMode() {
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        userState.setMagnificationCapabilitiesLocked(
                ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
        userState.setMagnificationModeLocked(Display.DEFAULT_DISPLAY,
                ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
        );

        mA11yms.onMagnificationTransitionEndedLocked(Display.DEFAULT_DISPLAY, true);
        mTestableLooper.processAllMessages();

        ArgumentCaptor<Display> displayCaptor = ArgumentCaptor.forClass(Display.class);
        verify(mInputFilter, timeout(100)).refreshMagnificationMode(displayCaptor.capture());
        assertThat(displayCaptor.getValue().getDisplayId()).isEqualTo(Display.DEFAULT_DISPLAY);
    }

    @SmallTest
    @Test
    public void testChangeMagnificationModeOnDefaultDisplay_capabilitiesIsAll_persistChangedMode()
            throws Exception {
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        userState.setMagnificationCapabilitiesLocked(
                ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
        userState.setMagnificationModeLocked(Display.DEFAULT_DISPLAY,
                ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
        );

        mA11yms.changeMagnificationMode(Display.DEFAULT_DISPLAY,
                ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW);

        TestUtils.waitUntil("magnification mode " + ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW
                        + "  is not persisted in setting", 1,
                () -> {
                    final int userMode = Settings.Secure.getIntForUser(
                            mTestableContext.getContentResolver(),
                            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE,
                            ACCESSIBILITY_MAGNIFICATION_MODE_NONE,
                            mA11yms.getCurrentUserIdLocked());
                    return userMode == ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW;
                });
    }

    @SmallTest
    @Test
    public void testChangeMagnificationModeOnTestDisplay_capabilitiesIsAll_transitMode() {
        // This test only makes sense for devices that support Window magnification
        assumeTrue(mTestableContext.getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_WINDOW_MAGNIFICATION));

        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        userState.setMagnificationCapabilitiesLocked(
                ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
        userState.setMagnificationModeLocked(TEST_DISPLAY,
                ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
        );

        mA11yms.changeMagnificationMode(TEST_DISPLAY,
                ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW);

        verify(mMockMagnificationController).transitionMagnificationModeLocked(eq(TEST_DISPLAY),
                eq(ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW), ArgumentMatchers.isNotNull());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testFallbackMagnificationMode_windowNotSupported_fallsBackToFullscreen() {
        mTestableContext.setMockPackageManager(mMockPackageManager);
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_WINDOW_MAGNIFICATION))
                .thenReturn(false);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.mCurrentUserId, mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(mA11yms.mCurrentUserId, userState);

        userState.setMagnificationCapabilitiesLocked(ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
        userState.setMagnificationModeLocked(
                TEST_DISPLAY, ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN);

        mA11yms.changeMagnificationMode(TEST_DISPLAY, ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW);

        assertThat(userState.getMagnificationModeLocked(TEST_DISPLAY))
                .isEqualTo(ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testFallbackMode_capabilityWindowNotSupported_fallsBackToFullscreen() {
        mTestableContext.setMockPackageManager(mMockPackageManager);
        when(mMockPackageManager.hasSystemFeature(PackageManager.FEATURE_WINDOW_MAGNIFICATION))
                .thenReturn(false);
        when(mMockMagnificationController.isWindowMagnificationSupported()).thenReturn(false);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.mCurrentUserId, mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(mA11yms.mCurrentUserId, userState);

        userState.setMagnificationCapabilitiesLocked(ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW);
        userState.setMagnificationModeLocked(
                TEST_DISPLAY, ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN);

        mA11yms.changeMagnificationMode(TEST_DISPLAY, ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW);

        assertThat(userState.getMagnificationModeLocked(TEST_DISPLAY))
                .isEqualTo(ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN);
    }

    @Test
    public void testCursorFollowing_defaultContinuousAndThenCenter_propagateToA11yInputFilter() {
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        Settings.Secure.putIntForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE,
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE_CENTER,
                mA11yms.getCurrentUserIdLocked());
        verify(mInputFilter, never()).setCursorFollowingMode(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE_CENTER);

        mA11yms.readMagnificationCursorFollowingMode(userState);

        verify(mInputFilter).setCursorFollowingMode(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE_CENTER);
    }

    @Test
    public void testFollowTypingEnabled_defaultEnabledAndThenDisable_propagateToController() {
        when(mMockMagnificationController.isMagnificationFollowTypingEnabled()).thenReturn(true);
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        Settings.Secure.putIntForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_FOLLOW_TYPING_ENABLED,
                0, mA11yms.getCurrentUserIdLocked());
        verify(mMockMagnificationController, never()).setMagnificationFollowTypingEnabled(false);

        mA11yms.readMagnificationFollowTypingLocked(userState);

        verify(mMockMagnificationController).setMagnificationFollowTypingEnabled(false);
    }

    @Test
    public void testFollowKeyboardEnabled_defaultEnabledAndThenDisable_propagateToController() {
        when(mMockMagnificationController.isMagnificationFollowKeyboardEnabled()).thenReturn(true);
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        Settings.Secure.putIntForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_FOLLOW_KEYBOARD_ENABLED,
                0, mA11yms.getCurrentUserIdLocked());
        verify(mMockMagnificationController, never()).setMagnificationFollowKeyboardEnabled(false);

        mA11yms.readMagnificationFollowKeyboardLocked(userState);

        verify(mMockMagnificationController).setMagnificationFollowKeyboardEnabled(false);
    }

    @Test
    public void testRepeatKeysSettingsChanges_propagateToMagnificationController() {
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        Settings.Secure.putIntForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.KEY_REPEAT_ENABLED,
                0, mA11yms.getCurrentUserIdLocked());

        mA11yms.readRepeatKeysSettingsLocked(userState);

        verify(mMockMagnificationController).setRepeatKeysEnabled(false);

        final int timeoutMs = 42;
        Settings.Secure.putIntForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.KEY_REPEAT_TIMEOUT_MS,
                timeoutMs, mA11yms.getCurrentUserIdLocked());

        mA11yms.readRepeatKeysSettingsLocked(userState);

        verify(mMockMagnificationController).setRepeatKeysTimeoutMs(timeoutMs);
    }

    @Test
    public void testSettingsAlwaysOn_setEnabled_configDisabled_doNothing() {
        when(mMockMagnificationController.isAlwaysOnMagnificationConfigSupported())
                .thenReturn(false);

        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        Settings.Secure.putIntForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_ALWAYS_ON_ENABLED,
                1, mA11yms.getCurrentUserIdLocked());

        mA11yms.readAlwaysOnMagnificationLocked(userState);

        verify(mMockMagnificationController, never()).setAlwaysOnMagnificationEnabled(anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MAGNIFICATION_SKIP_TRIPLE_TAP_ON_KEYGUARD)
    public void testSetMagnificationGestureExclusionBounds_typeKeyguard_delegatesToController() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        Rect bounds = new Rect(0, 0, 100, 100);
        mA11yms.setMagnificationGestureExclusionBounds(new Binder(), Display.DEFAULT_DISPLAY,
                bounds, AccessibilityManager.MAGNIFICATION_GESTURE_EXCLUSION_TYPE_KEYGUARD_PIN);

        verify(mMockMagnificationController).setMagnificationGestureExclusionBounds(
                Display.DEFAULT_DISPLAY,
                AccessibilityManager.MAGNIFICATION_GESTURE_EXCLUSION_TYPE_KEYGUARD_PIN,
                bounds);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_MAGNIFICATION_SKIP_TRIPLE_TAP_ON_KEYGUARD)
    public void testSetMagnificationGestureExclusionBounds_typeUnknown_throwsException() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        Rect bounds = new Rect(0, 0, 100, 100);

        assertThrows(IllegalArgumentException.class,
                () -> mA11yms.setMagnificationGestureExclusionBounds(new Binder(),
                        Display.DEFAULT_DISPLAY,
                        bounds, AccessibilityManager.MAGNIFICATION_GESTURE_EXCLUSION_TYPE_UNKNOWN));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_MAGNIFICATION_SKIP_TRIPLE_TAP_ON_KEYGUARD)
    public void testSetMagnificationGestureExclusionBounds_flagOff_doesNothing() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        Rect bounds = new Rect(0, 0, 100, 100);
        mA11yms.setMagnificationGestureExclusionBounds(new Binder(), Display.DEFAULT_DISPLAY,
                bounds, AccessibilityManager.MAGNIFICATION_GESTURE_EXCLUSION_TYPE_KEYGUARD_PIN);

        verify(mMockMagnificationController, never()).setMagnificationGestureExclusionBounds(
                anyInt(), anyInt(), any(Rect.class));
    }

    @Test
    public void testSettingsAlwaysOn_setEnabled_configEnabled_propagateToController() {
        when(mMockMagnificationController.isAlwaysOnMagnificationConfigSupported())
                .thenReturn(true);

        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        Settings.Secure.putIntForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_ALWAYS_ON_ENABLED,
                1, mA11yms.getCurrentUserIdLocked());

        mA11yms.readAlwaysOnMagnificationLocked(userState);

        verify(mMockMagnificationController).setAlwaysOnMagnificationEnabled(eq(true));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testReadMagnificationPanelButtonEnabled_setEnabled_propagateToController() {
        synchronized (mA11yms.getLock()) {
            final int userId = mA11yms.getCurrentUserIdLocked();
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            when(mMockMagnificationController.isMagnificationPanelButtonEnabled())
                    .thenReturn(false);

            Settings.Secure.putIntForUser(
                    mTestableContext.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_MAGNIFICATION_PANEL_BUTTON_ENABLED,
                    1, userId);
            mA11yms.readMagnificationPanelButtonEnabledLocked(userState);

            verify(mMockMagnificationController).setMagnificationPanelButtonEnabled(true);
        }
    }

    @Test
    @EnableFlags(FLAG_ENABLE_MAGNIFICATION_NEW_SETTINGS_PAGE)
    public void testInitMagnificationPanelButtonSettings_capFullscreen_defaultsToFalse() {
        runInitPanelButtonSettingsTest(
                ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
                ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
                false
        );
    }

    @Test
    @EnableFlags(FLAG_ENABLE_MAGNIFICATION_NEW_SETTINGS_PAGE)
    public void testInitMagnificationPanelButtonSettings_capWindow_defaultsToTrue() {
        runInitPanelButtonSettingsTest(
                ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
                ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
                true
        );
    }

    @Test
    @EnableFlags(FLAG_ENABLE_MAGNIFICATION_NEW_SETTINGS_PAGE)
    public void testInitMagPanelButtonSettings_capAllModeFullscreen_defaultsTrueAndInherits() {
        runInitPanelButtonSettingsTest(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN,
                true
        );
    }

    @Test
    @EnableFlags(FLAG_ENABLE_MAGNIFICATION_NEW_SETTINGS_PAGE)
    public void testInitMagPanelButtonSettings_capAllModeWindow_defaultsTrueAndInherits() {
        runInitPanelButtonSettingsTest(
                ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
                ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW,
                true
        );
    }

    @Test
    public void testSetConnectionNull_borderFlagEnabled_unregisterFullScreenMagnification()
            throws RemoteException {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        mA11yms.setMagnificationConnection(null);

        verify(mMockFullScreenMagnificationController, atLeastOnce()).reset(
                /* displayId= */ anyInt(), /* animate= */ anyBoolean());
    }

    @SmallTest
    @Test
    @SuppressWarnings("GuardedBy")
    public void testOnClientChange_magnificationEnabledAndCapabilityAll_requestConnection() {
        when(mProxyManager.canRetrieveInteractiveWindowsLocked()).thenReturn(false);

        final int userId;
        synchronized (mA11yms.getLock()) {
            userId = mA11yms.getCurrentUserIdLocked();
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            userState.updateShortcutTargetsLocked(Set.of(MAGNIFICATION_CONTROLLER_NAME),
                    HARDWARE);
            userState.setMagnificationCapabilitiesLocked(
                    ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
        }

        // Invokes client change to trigger onUserStateChanged.
        mA11yms.onClientChangeLocked(/* serviceInfoChanged= */ false, userId);

        verify(mMockMagnificationConnectionManager).requestConnection(true);
    }

    @SmallTest
    @Test
    @SuppressWarnings("GuardedBy")
    public void testOnClientChange_magnificationTripleTapEnabled_requestConnection() {
        when(mProxyManager.canRetrieveInteractiveWindowsLocked()).thenReturn(false);

        final int userId;
        synchronized (mA11yms.getLock()) {
            userId = mA11yms.getCurrentUserIdLocked();
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            userState.setMagnificationCapabilitiesLocked(
                    ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
            userState.setMagnificationSingleFingerTripleTapEnabledLocked(true);
        }

        // Invokes client change to trigger onUserStateChanged.
        mA11yms.onClientChangeLocked(/* serviceInfoChanged= */ false, userId);

        verify(mMockMagnificationConnectionManager).requestConnection(true);
    }

    @SmallTest
    @Test
    @SuppressWarnings("GuardedBy")
    public void testOnClientChange_magnificationTripleTapDisabled_requestDisconnection() {
        when(mProxyManager.canRetrieveInteractiveWindowsLocked()).thenReturn(false);

        final int userId;
        synchronized (mA11yms.getLock()) {
            userId = mA11yms.getCurrentUserIdLocked();
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            userState.setMagnificationCapabilitiesLocked(
                    ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
            userState.setMagnificationSingleFingerTripleTapEnabledLocked(false);
        }

        // Invokes client change to trigger onUserStateChanged.
        mA11yms.onClientChangeLocked(/* serviceInfoChanged= */ false, userId);

        verify(mMockMagnificationConnectionManager).requestConnection(false);
    }

    @SmallTest
    @Test
    @SuppressWarnings("GuardedBy")
    public void testOnClientChange_boundServiceCanControlMagnification_requestConnection() {
        when(mProxyManager.canRetrieveInteractiveWindowsLocked()).thenReturn(false);
        doReturn(true).when(mMockSecurityPolicy).canControlMagnification(any());

        final int userId;
        synchronized (mA11yms.getLock()) {
            userId = mA11yms.getCurrentUserIdLocked();
            setupAccessibilityServiceConnection(0);
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            userState.getEnabledServicesLocked().add(COMPONENT_NAME);
        }

        // Invokes client change to trigger onUserStateChanged.
        mA11yms.onClientChangeLocked(/* serviceInfoChanged= */ false, userId);
        mTestableLooper.processAllMessages();

        verify(mMockMagnificationConnectionManager, atLeastOnce()).requestConnection(true);
    }

    @SmallTest
    @Test
    @SuppressWarnings("GuardedBy")
    public void testOnClientChange_magnificationTripleTapDisabled_removeMagnificationButton() {
        final int userId;
        synchronized (mA11yms.getLock()) {
            userId = mA11yms.getCurrentUserIdLocked();
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            userState.setMagnificationCapabilitiesLocked(ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW);
            userState.setMagnificationSingleFingerTripleTapEnabledLocked(false);
        }

        // Invokes client change to trigger onUserStateChanged.
        mA11yms.onClientChangeLocked(/* serviceInfoChanged= */ false, userId);

        verify(mMockMagnificationConnectionManager, atLeastOnce())
                .removeMagnificationButton(anyInt());
    }

    @SmallTest
    @Test
    @SuppressWarnings("GuardedBy")
    public void testOnClientChange_magnificationTripleTapEnabled_keepMagnificationButton() {
        final int userId;
        synchronized (mA11yms.getLock()) {
            userId = mA11yms.getCurrentUserIdLocked();
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            userState.setMagnificationCapabilitiesLocked(ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
            userState.setMagnificationSingleFingerTripleTapEnabledLocked(true);
        }

        // Invokes client change to trigger onUserStateChanged.
        mA11yms.onClientChangeLocked(/* serviceInfoChanged= */ false, userId);

        verify(mMockMagnificationConnectionManager, never()).removeMagnificationButton(anyInt());
    }

    @SmallTest
    @Test
    @SuppressWarnings("GuardedBy")
    public void userStateChanged_fullscreenOnlyCapability_showMagnificationButton() {
        final int userId;
        synchronized (mA11yms.getLock()) {
            userId = mA11yms.getCurrentUserIdLocked();
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            userState.setMagnificationCapabilitiesLocked(
                    ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN);
            userState.updateShortcutTargetsLocked(Set.of(MAGNIFICATION_CONTROLLER_NAME),
                    SOFTWARE);
        }

        // Invokes client change to trigger onUserStateChanged.
        mA11yms.onClientChangeLocked(/* serviceInfoChanged= */ false, userId);

        verify(mMockMagnificationConnectionManager, never()).removeMagnificationButton(anyInt());
    }

    @Test
    public void testUnbindIme_whenServiceUnbinds() {
        setupAccessibilityServiceConnection(AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR);
        mAccessibilityServiceConnection.unbindLocked();
        verify(mMockSystemSupport, atLeastOnce()).unbindImeLocked(mAccessibilityServiceConnection);
    }

    @Test
    public void testUnbindIme_whenServiceCrashed() {
        setupAccessibilityServiceConnection(AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR);
        mTestableLooper.processAllMessages();
        mAccessibilityServiceConnection.binderDied();
        verify(mMockSystemSupport).unbindImeLocked(mAccessibilityServiceConnection);
    }

    @Test
    public void testUnbindService_whenServiceCrashedThenUserSwitched() {
        setupAccessibilityServiceConnection(0);
        mTestableLooper.processAllMessages();
        final int userId = mA11yms.getCurrentUserIdLocked();
        final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
        assertThat(userState.mBoundServices).contains(mAccessibilityServiceConnection);

        // Simulate crash
        mAccessibilityServiceConnection.binderDied();
        assertThat(userState.mBoundServices).doesNotContain(mAccessibilityServiceConnection);

        // Switch user
        switchUser(userId + 1);

        // Verify that unbindService was called for the crashed connection
        assertThat(mTestableContext.getUnboundServices()).contains(mAccessibilityServiceConnection);
    }

    @Test
    public void testUnbindIme_whenServiceStopsRequestingIme() {
        setupAccessibilityServiceConnection(AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR);
        doCallRealMethod().when(mMockServiceInfo).updateDynamicallyConfigurableProperties(
                any(IPlatformCompat.class), any(AccessibilityServiceInfo.class));
        mAccessibilityServiceConnection.setServiceInfo(new AccessibilityServiceInfo());
        verify(mMockSystemSupport).unbindImeLocked(mAccessibilityServiceConnection);
    }

    @Test
    public void testSetAccessibilityWindowAttributes_passThrough() {
        final int displayId = Display.DEFAULT_DISPLAY;
        final int userid = 10;
        final int windowId = 100;
        final AccessibilityWindowAttributes attributes = new AccessibilityWindowAttributes(
                new WindowManager.LayoutParams(), LocaleList.getEmptyLocaleList());

        mA11yms.setAccessibilityWindowAttributes(displayId, windowId, userid, attributes);

        verify(mMockA11yWindowManager).setAccessibilityWindowAttributes(displayId, windowId, userid,
                attributes);
    }

    @SmallTest
    @Test
    public void testPerformAccessibilityShortcut_hearingAids_sendExpectedBroadcast() {
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        userState.updateShortcutTargetsLocked(
                Set.of(ACCESSIBILITY_HEARING_AIDS_COMPONENT_NAME.flattenToString()), HARDWARE);

        mA11yms.performAccessibilityShortcut(
                Display.DEFAULT_DISPLAY, HARDWARE,
                ACCESSIBILITY_HEARING_AIDS_COMPONENT_NAME.flattenToString());
        mTestableLooper.processAllMessages();

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext()).sendBroadcastAsUser(intentCaptor.capture(),
                eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction()).isEqualTo(
                ACTION_LAUNCH_HEARING_DEVICES_DIALOG);
    }

    @Test
    public void testPackagesForceStopped_disablesRelevantService() {
        final AccessibilityServiceInfo info_a = new AccessibilityServiceInfo();
        info_a.setComponentName(COMPONENT_NAME);
        final AccessibilityServiceInfo info_b = new AccessibilityServiceInfo();
        info_b.setComponentName(new ComponentName("package", "class"));
        writeStringsToSetting(Set.of(
                        info_a.getComponentName().flattenToString(),
                        info_b.getComponentName().flattenToString()),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);

        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>();
        installedServices.add(info_a);
        installedServices.add(info_b);
        userState.buildInstalledServicesMapLocked(installedServices);
        userState.mEnabledServices.clear();
        userState.mEnabledServices.add(info_a.getComponentName());
        userState.mEnabledServices.add(info_b.getComponentName());

        synchronized (mA11yms.getLock()) {
            mA11yms.onPackagesForceStoppedLocked(
                    new String[]{info_a.getComponentName().getPackageName()}, userState);
        }

        //Assert user state change
        userState = mA11yms.getCurrentUserState();
        assertThat(userState.mEnabledServices).containsExactly(info_b.getComponentName());
        //Assert setting change
        final Set<String> enabledServices =
                readStringsFromSetting(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        assertThat(enabledServices).containsExactly(info_b.getComponentName().flattenToString());
    }



    @Test
    public void continuousServiceForceStopped_removesAllAssociatedShortcuts() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        final AccessibilityServiceInfo info_a = createFakeAccessibilityServiceInfo(
                COMPONENT_NAME, /* hasQsTile= */ true);
        info_a.flags = FLAG_REQUEST_ACCESSIBILITY_BUTTON;
        final AccessibilityServiceInfo info_b = createFakeAccessibilityServiceInfo(
                new ComponentName(COMPONENT_NAME.getPackageName(), "FakeA11yServiceB"),
                /* hasQsTile= */ true);
        final AccessibilityServiceInfo info_c = createFakeAccessibilityServiceInfo(
                new ComponentName("FakeA11yPkg", "FakeA11yServiceC"), /* hasQsTile= */ true);

        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>();
        installedServices.add(info_a);
        installedServices.add(info_b);
        installedServices.add(info_c);
        userState.buildInstalledServicesMapLocked(installedServices);
        userState.updateTileServiceMapForAccessibilityServiceLocked(
                Set.of(
                        new ComponentName(
                                info_a.getComponentName().getPackageName(),
                                info_a.getTileServiceName()),
                        new ComponentName(
                                info_b.getComponentName().getPackageName(),
                                info_b.getTileServiceName()),
                        new ComponentName(
                                info_c.getComponentName().getPackageName(),
                                info_c.getTileServiceName())

                )
        );

        Set<String> shortcutTargets = Set.of(
                info_a.getComponentName().flattenToString(),
                info_b.getComponentName().flattenToString(),
                info_c.getComponentName().flattenToString());

        for (int shortcutType : USER_SHORTCUT_TYPES) {
            if (shortcutType == UserShortcutType.TRIPLETAP) {
                continue;
            }
            userState.updateShortcutTargetsLocked(shortcutTargets, shortcutType);
            writeStringsToSetting(shortcutTargets, ShortcutUtils.convertToKey(shortcutType));
        }

        // despite force stopping both packages, only the first service has the relevant flag,
        // so only the first should be removed.
        mA11yms.onPackagesForceStoppedLocked(
                new String[]{
                        info_a.getComponentName().getPackageName(),
                        info_b.getComponentName().getPackageName(),
                        info_c.getComponentName().getPackageName()},
                userState);
        mTestableLooper.processAllMessages();

        //Assert shortcut settings
        Set<String> shortcutContainsAnyTargets = new ArraySet<>();
        for (int shortcutType : USER_SHORTCUT_TYPES) {
            if (shortcutType == UserShortcutType.TRIPLETAP) {
                continue;
            }
            shortcutContainsAnyTargets.addAll(
                    ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, shortcutType,
                            mA11yms.getCurrentUserIdLocked())
            );
        }
        assertThat(shortcutContainsAnyTargets).doesNotContain(
                info_a.getComponentName().flattenToString());
        assertThat(shortcutContainsAnyTargets).containsExactly(
                info_b.getComponentName().flattenToString(),
                info_c.getComponentName().flattenToString());
    }

    @Test
    public void testPackagesForceStopped_otherServiceStopped_doesNotRemoveContinuousTarget() {
        final AccessibilityServiceInfo info_a = new AccessibilityServiceInfo();
        info_a.setComponentName(COMPONENT_NAME);
        info_a.flags = FLAG_REQUEST_ACCESSIBILITY_BUTTON;
        final AccessibilityServiceInfo info_b = new AccessibilityServiceInfo();
        info_b.setComponentName(new ComponentName("package", "class"));
        writeStringsToSetting(Set.of(
                        info_a.getComponentName().flattenToString(),
                        info_b.getComponentName().flattenToString()),
                ShortcutUtils.convertToKey(SOFTWARE));

        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>();
        installedServices.add(info_a);
        installedServices.add(info_b);
        userState.buildInstalledServicesMapLocked(installedServices);
        userState.updateShortcutTargetsLocked(Set.of(
                        info_a.getComponentName().flattenToString(),
                        info_b.getComponentName().flattenToString()),
                SOFTWARE);

        // Force stopping a service should not disable unrelated continuous services.
        synchronized (mA11yms.getLock()) {
            mA11yms.onPackagesForceStoppedLocked(
                    new String[]{info_b.getComponentName().getPackageName()},
                    userState);
        }

        //Assert user state change
        userState = mA11yms.getCurrentUserState();
        assertThat(userState.getShortcutTargetsLocked(SOFTWARE)).containsExactly(
                info_a.getComponentName().flattenToString(),
                info_b.getComponentName().flattenToString());
        //Assert setting unchanged
        final Set<String> targetsFromSetting = readStringsFromSetting(
                ShortcutUtils.convertToKey(SOFTWARE));
        assertThat(targetsFromSetting).containsExactly(
                info_a.getComponentName().flattenToString(),
                info_b.getComponentName().flattenToString());
    }

    @Test
    public void continuousServiceForceStopped_clearsSettingsByWritingEmptyString() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        final AccessibilityServiceInfo info_a = createFakeAccessibilityServiceInfo(
                COMPONENT_NAME, /* hasQsTile= */ false);
        info_a.flags = FLAG_REQUEST_ACCESSIBILITY_BUTTON;
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>();
        installedServices.add(info_a);
        userState.buildInstalledServicesMapLocked(installedServices);
        Set<String> shortcutTargets = Set.of(info_a.getComponentName().flattenToString());
        for (int shortcutType : USER_SHORTCUT_TYPES) {
            if (shortcutType == UserShortcutType.TRIPLETAP) {
                continue;
            }
            userState.updateShortcutTargetsLocked(shortcutTargets, shortcutType);
            writeStringsToSetting(shortcutTargets, ShortcutUtils.convertToKey(shortcutType));
        }

        mA11yms.onPackagesForceStoppedLocked(
                new String[]{info_a.getComponentName().getPackageName()},
                userState);
        mTestableLooper.processAllMessages();

        for (int shortcutType : USER_SHORTCUT_TYPES) {
            if (shortcutType == UserShortcutType.TRIPLETAP) {
                continue;
            }
            final String targetString = Settings.Secure.getStringForUser(
                    mTestableContext.getContentResolver(),
                    ShortcutUtils.convertToKey(shortcutType),
                    mA11yms.getCurrentUserIdLocked());
            assertThat(targetString).isNotNull();
            assertThat(targetString).isEqualTo("");
        }
    }

    @Test
    public void testPackageMonitorScanPackages_scansWithoutHoldingLock() {
        setupAccessibilityServiceConnection(0);
        final AtomicReference<Set<Boolean>> lockState = collectLockStateWhilePackageScanning();
        when(mMockPackageManager.queryIntentServicesAsUser(any(), anyInt(), anyInt()))
                .thenReturn(List.of(mMockResolveInfo));
        when(mMockSecurityPolicy.canRegisterService(any())).thenReturn(true);

        final Intent packageIntent = new Intent(Intent.ACTION_PACKAGE_ADDED);
        packageIntent.setData(Uri.parse("test://package"));
        packageIntent.putExtra(Intent.EXTRA_USER_HANDLE, mA11yms.getCurrentUserIdLocked());
        packageIntent.putExtra(Intent.EXTRA_REPLACING, true);
        mA11yms.getPackageMonitor().doHandlePackageEvent(packageIntent);

        assertThat(lockState.get()).containsExactly(false);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void onPackageChanged_disableComponent_updateInstalledServices() {
        // Sets up two accessibility services as installed services
        setupShortcutTargetServices();
        assertThat(mA11yms.getCurrentUserState().getInstalledServices()).hasSize(2);
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                mA11yms.getCurrentUserState().getInstalledServices());
        AccessibilityServiceInfo installedService1 = installedServices.getFirst();
        ResolveInfo resolveInfo1 = installedService1.getResolveInfo();
        AccessibilityServiceInfo installedService2 = installedServices.getLast();
        final int userId;
        synchronized (mA11yms.getLock()) {
            userId = mA11yms.getCurrentUserIdLocked();
        }
        // Invokes client change to trigger onUserStateChanged.
        mA11yms.onClientChangeLocked(/* serviceInfoChanged= */ false, userId);

        // Disables `installedService2`
        when(mMockPackageManager.queryIntentServicesAsUser(any(), anyInt(), anyInt()))
                .thenReturn(List.of(resolveInfo1));
        when(mMockSecurityPolicy.canRegisterService(any())).thenReturn(true);
        final Intent packageIntent = new Intent(Intent.ACTION_PACKAGE_CHANGED);
        packageIntent.setData(
                Uri.parse("package:" + installedService2.getResolveInfo().serviceInfo.packageName));
        packageIntent.putExtra(Intent.EXTRA_UID, UserHandle.myUserId());
        packageIntent.putExtra(Intent.EXTRA_USER_HANDLE, userId);
        packageIntent.putExtra(Intent.EXTRA_CHANGED_COMPONENT_NAME_LIST,
                new String[]{
                        installedService2.getComponentName().flattenToString()});
        mA11yms.getPackageMonitor().doHandlePackageEvent(packageIntent);

        assertThat(mA11yms.getCurrentUserState().getInstalledServices()).hasSize(1);
        ComponentName installedService = new ArrayList<>(
                mA11yms.getCurrentUserState().getInstalledServices()).getFirst().getComponentName();
        assertThat(installedService)
                .isEqualTo(installedService1.getComponentName());
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGER_LIFECYCLE_USER_CHANGE)
    public void testSwitchUserScanPackages_scansWithoutHoldingLock() {
        setupAccessibilityServiceConnection(0);
        final AtomicReference<Set<Boolean>> lockState = collectLockStateWhilePackageScanning();
        when(mMockPackageManager.queryIntentServicesAsUser(any(), anyInt(), anyInt()))
                .thenReturn(List.of(mMockResolveInfo));
        when(mMockSecurityPolicy.canRegisterService(any())).thenReturn(true);

        switchUser(mA11yms.getCurrentUserIdLocked() + 1);

        assertThat(lockState.get()).containsExactly(false);
    }

    @Test
    public void testIsAccessibilityServiceWarningRequired_requiredByDefault() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final AccessibilityServiceInfo info = mockAccessibilityServiceInfo(COMPONENT_NAME);

        assertThat(mA11yms.isAccessibilityServiceWarningRequired(info)).isTrue();
    }

    @Test
    public void testIsAccessibilityServiceWarningRequired_notRequiredIfAlreadyEnabled() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final AccessibilityServiceInfo info_a = mockAccessibilityServiceInfo(COMPONENT_NAME);
        final AccessibilityServiceInfo info_b = mockAccessibilityServiceInfo(
                new ComponentName("package_b", "class_b"));
        final AccessibilityUserState userState = mA11yms.getCurrentUserState();
        userState.mEnabledServices.clear();
        userState.mEnabledServices.add(info_b.getComponentName());

        assertThat(mA11yms.isAccessibilityServiceWarningRequired(info_a)).isTrue();
        assertThat(mA11yms.isAccessibilityServiceWarningRequired(info_b)).isFalse();
    }

    @Test
    public void testIsAccessibilityServiceWarningRequired_notRequiredIfExistingShortcut() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final AccessibilityServiceInfo info_a = mockAccessibilityServiceInfo(
                new ComponentName("package_a", "class_a"));
        final AccessibilityServiceInfo info_b = mockAccessibilityServiceInfo(
                new ComponentName("package_b", "class_b"));
        final AccessibilityServiceInfo info_c = mockAccessibilityServiceInfo(
                new ComponentName("package_c", "class_c"));
        final AccessibilityUserState userState = mA11yms.getCurrentUserState();
        userState.updateShortcutTargetsLocked(
                Set.of(info_b.getComponentName().flattenToString()), SOFTWARE);
        userState.updateShortcutTargetsLocked(
                Set.of(info_c.getComponentName().flattenToString()), HARDWARE);

        assertThat(mA11yms.isAccessibilityServiceWarningRequired(info_a)).isTrue();
        assertThat(mA11yms.isAccessibilityServiceWarningRequired(info_b)).isFalse();
        assertThat(mA11yms.isAccessibilityServiceWarningRequired(info_c)).isFalse();
    }

    @Test
    public void testIsAccessibilityServiceWarningRequired_notRequiredIfAllowlisted() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final AccessibilityServiceInfo info_a = mockAccessibilityServiceInfo(
                new ComponentName("package_a", "class_a"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ false);
        final AccessibilityServiceInfo info_b = mockAccessibilityServiceInfo(
                new ComponentName("package_b", "class_b"),
                /* isSystemApp= */ false, /* isAlwaysOnService= */ false);
        final AccessibilityServiceInfo info_c = mockAccessibilityServiceInfo(
                new ComponentName("package_c", "class_c"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ false);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.array.config_trustedAccessibilityServices,
                new String[]{
                        info_b.getComponentName().flattenToString(),
                        info_c.getComponentName().flattenToString()});

        // info_a is not in the allowlist => require the warning
        assertThat(mA11yms.isAccessibilityServiceWarningRequired(info_a)).isTrue();
        // info_b is not preinstalled => require the warning
        assertThat(mA11yms.isAccessibilityServiceWarningRequired(info_b)).isTrue();
        // info_c is both in the allowlist and preinstalled => do not require the warning
        assertThat(mA11yms.isAccessibilityServiceWarningRequired(info_c)).isFalse();
    }

    @Test
    public void enableShortcutsForTargets_permissionNotGranted_throwsException() {
        mTestableContext.getTestablePermissions().setPermission(
                Manifest.permission.MANAGE_ACCESSIBILITY, PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class,
                () -> mA11yms.enableShortcutsForTargets(
                        /* enable= */true,
                        SOFTWARE,
                        List.of(TARGET_MAGNIFICATION),
                        mA11yms.getCurrentUserIdLocked()));
    }

    @Test
    public void enableShortcutsForTargets_enableSoftwareShortcut_shortcutTurnedOn()
            throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        setupShortcutTargetServices();
        String target = TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                SOFTWARE,
                List.of(target),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(ShortcutUtils.isComponentIdExistingInSettings(
                mTestableContext, SOFTWARE, target
        )).isTrue();
    }

    @Test
    public void enableHardwareShortcutsForTargets_shortcutDialogSetting_isShown() {
        Settings.Secure.putInt(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_SHORTCUT_DIALOG_SHOWN,
                AccessibilityShortcutController.DialogStatus.NOT_SHOWN
        );

        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        setupShortcutTargetServices();
        String target = TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                HARDWARE,
                List.of(target),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(Settings.Secure.getInt(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_SHORTCUT_DIALOG_SHOWN,
                AccessibilityShortcutController.DialogStatus.NOT_SHOWN))
                .isEqualTo(AccessibilityShortcutController.DialogStatus.SHOWN);
    }

    @Test
    public void enableShortcutsForTargets_disableSoftwareShortcut_shortcutTurnedOff()
            throws Exception {
        String target = TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString();
        enableShortcutsForTargets_enableSoftwareShortcut_shortcutTurnedOn();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ false,
                SOFTWARE,
                List.of(target),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(ShortcutUtils.isComponentIdExistingInSettings(
                mTestableContext, SOFTWARE, target
        )).isFalse();
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void enableShortcuts_softwareWithMagnification_menuSizeIncreased() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        Settings.Secure.putStringForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_BUTTON_TARGETS,
                "",
                mA11yms.getCurrentUserIdLocked());
        Settings.Secure.putIntForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_FLOATING_MENU_SIZE,
                FloatingMenuSize.UNKNOWN,
                mA11yms.getCurrentUserIdLocked());

        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                SOFTWARE,
                List.of(MAGNIFICATION_CONTROLLER_NAME),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                Settings.Secure.getIntForUser(
                        mTestableContext.getContentResolver(),
                        Settings.Secure.ACCESSIBILITY_FLOATING_MENU_SIZE,
                        FloatingMenuSize.UNKNOWN,
                        mA11yms.getCurrentUserIdLocked()))
                .isEqualTo(FloatingMenuSize.LARGE);
    }

    @Test
    public void enableShortcuts_softwareWithMagnification_smallMenuSize_notChanged() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        Settings.Secure.putInt(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_FLOATING_MENU_SIZE,
                FloatingMenuSize.SMALL);

        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                SOFTWARE,
                List.of(MAGNIFICATION_CONTROLLER_NAME),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                Settings.Secure.getInt(
                        mTestableContext.getContentResolver(),
                        Settings.Secure.ACCESSIBILITY_FLOATING_MENU_SIZE,
                        FloatingMenuSize.UNKNOWN))
                .isEqualTo(FloatingMenuSize.SMALL);
    }

    @Test
    public void enableShortcutsForTargets_enableAlwaysOnSoftware_turnsOnAlwaysOnService()
            throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        setupShortcutTargetServices();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                SOFTWARE,
                List.of(TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString()),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                AccessibilityUtils.getEnabledServicesFromSettings(
                        mTestableContext,
                        mA11yms.getCurrentUserIdLocked())
        ).contains(TARGET_ALWAYS_ON_A11Y_SERVICE);
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_NEW_SHORTCUT_LIFECYCLE)
    public void enableShortcutsForTargets_assignReqShortcutSoftware_shortcutSetButServiceDisabled()
            throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        AccessibilityServiceInfo requireShortcutServiceInfo = mockAccessibilityServiceInfo(
                TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE,
                /* isSystemApp= */ false,
                /* isAlwaysOnService= */ false);
        requireShortcutServiceInfo.flags |= AccessibilityServiceInfo.FLAG_REQUIRE_SHORTCUT;

        setUpMockInstalledServices(List.of(requireShortcutServiceInfo));

        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                SOFTWARE,
                List.of(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString()),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        // The shortcut should be set
        assertThat(ShortcutUtils.isComponentIdExistingInSettings(
                mTestableContext, SOFTWARE, TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString()
        )).isTrue();
        // But the service should NOT be enabled automatically
        assertThat(
                AccessibilityUtils.getEnabledServicesFromSettings(
                        mTestableContext,
                        mA11yms.getCurrentUserIdLocked())
        ).doesNotContain(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE);
    }

    @Test
    @DisableFlags(android.view.accessibility.Flags.FLAG_NEW_SHORTCUT_LIFECYCLE)
    public void enableShortcutsForTargets_disableReqShortcutSoftware_removesShortcut()
            throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        AccessibilityServiceInfo requireShortcutServiceInfo = mockAccessibilityServiceInfo(
                TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE,
                /* isSystemApp= */ false,
                /* isAlwaysOnService= */ false);
        requireShortcutServiceInfo.flags |= AccessibilityServiceInfo.FLAG_REQUIRE_SHORTCUT;

        setUpMockInstalledServices(List.of(requireShortcutServiceInfo));

        // Assign it first
        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                SOFTWARE,
                List.of(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString()),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(ShortcutUtils.isComponentIdExistingInSettings(
                mTestableContext, SOFTWARE, TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString()
        )).isTrue();

        // Now remove the shortcut
        mA11yms.enableShortcutsForTargets(
                /* enable= */ false,
                SOFTWARE,
                List.of(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString()),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(ShortcutUtils.isComponentIdExistingInSettings(
                mTestableContext, SOFTWARE, TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString()
        )).isFalse();
    }

    @Test
    public void enableShortcutsForTargets_disableAlwaysOnSoftware_turnsOffAlwaysOnService()
            throws Exception {
        enableShortcutsForTargets_enableAlwaysOnSoftware_turnsOnAlwaysOnService();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ false,
                SOFTWARE,
                List.of(TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString()),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                AccessibilityUtils.getEnabledServicesFromSettings(
                        mTestableContext,
                        mA11yms.getCurrentUserIdLocked())
        ).doesNotContain(TARGET_ALWAYS_ON_A11Y_SERVICE);
    }

    @Test
    public void enableShortcutsForTargets_enableStandardServiceSoftwareShortcut_wontTurnOnService()
            throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        setupShortcutTargetServices();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                SOFTWARE,
                List.of(TARGET_STANDARD_A11Y_SERVICE_NAME),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                AccessibilityUtils.getEnabledServicesFromSettings(
                        mTestableContext,
                        mA11yms.getCurrentUserIdLocked())
        ).doesNotContain(TARGET_STANDARD_A11Y_SERVICE);
    }

    @Test
    public void disableStandardServiceSoftwareShortcutWithServiceOn_wontTurnOffService()
            throws Exception {
        enableShortcutsForTargets_enableStandardServiceSoftwareShortcut_wontTurnOnService();
        AccessibilityUtils.setAccessibilityServiceState(
                mTestableContext, TARGET_STANDARD_A11Y_SERVICE, /* enabled= */ true);

        mA11yms.enableShortcutsForTargets(
                /* enable= */ false,
                SOFTWARE,
                List.of(TARGET_STANDARD_A11Y_SERVICE_NAME),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                AccessibilityUtils.getEnabledServicesFromSettings(
                        mTestableContext,
                        mA11yms.getCurrentUserIdLocked())
        ).contains(TARGET_STANDARD_A11Y_SERVICE);
    }

    @Test
    public void enableShortcutsForTargets_enableTripleTapShortcut_settingUpdated() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                UserShortcutType.TRIPLETAP,
                List.of(TARGET_MAGNIFICATION),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                Settings.Secure.getInt(
                        mTestableContext.getContentResolver(),
                        Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_ENABLED,
                        AccessibilityUtils.State.OFF)
        ).isEqualTo(AccessibilityUtils.State.ON);
    }

    @Test
    public void enableShortcutsForTargets_disableTripleTapShortcut_settingUpdated() {
        enableShortcutsForTargets_enableTripleTapShortcut_settingUpdated();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ false,
                UserShortcutType.TRIPLETAP,
                List.of(TARGET_MAGNIFICATION),
                mA11yms.getCurrentUserIdLocked());

        assertThat(
                Settings.Secure.getInt(
                        mTestableContext.getContentResolver(),
                        Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_ENABLED,
                        AccessibilityUtils.State.OFF)
        ).isEqualTo(AccessibilityUtils.State.OFF);
    }

    @Test
    public void enableShortcutsForTargets_enableVolumeKeysShortcut_shortcutSet() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        setupShortcutTargetServices();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                HARDWARE,
                List.of(TARGET_STANDARD_A11Y_SERVICE_NAME),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                ShortcutUtils.isComponentIdExistingInSettings(
                        mTestableContext, HARDWARE,
                        TARGET_STANDARD_A11Y_SERVICE_NAME)
        ).isTrue();
    }

    @Test
    public void enableShortcutsForTargets_disableVolumeKeysShortcut_shortcutNotSet() {
        enableShortcutsForTargets_enableVolumeKeysShortcut_shortcutSet();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ false,
                HARDWARE,
                List.of(TARGET_STANDARD_A11Y_SERVICE_NAME),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                ShortcutUtils.isComponentIdExistingInSettings(
                        mTestableContext,
                        HARDWARE,
                        TARGET_STANDARD_A11Y_SERVICE_NAME))
                .isFalse();
    }

    @Test
    public void enableShortcutsForTargets_enableQuickSettings_shortcutSet() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        setupShortcutTargetServices();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                QUICK_SETTINGS,
                List.of(TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString()),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                ShortcutUtils.isComponentIdExistingInSettings(
                        mTestableContext, QUICK_SETTINGS,
                        TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString())
        ).isTrue();
        verify(mStatusBarManagerInternal)
                .addQsTileToFrontOrEnd(
                        new ComponentName(
                                TARGET_ALWAYS_ON_A11Y_SERVICE.getPackageName(),
                                TARGET_ALWAYS_ON_A11Y_SERVICE_TILE_CLASS),
                        /* end= */ true);
    }

    @Test
    public void enableShortcutsForTargets_disableQuickSettings_shortcutNotSet() {
        enableShortcutsForTargets_enableQuickSettings_shortcutSet();

        mA11yms.enableShortcutsForTargets(
                /* enable= */ false,
                QUICK_SETTINGS,
                List.of(TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString()),
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        assertThat(
                ShortcutUtils.isComponentIdExistingInSettings(
                        mTestableContext, QUICK_SETTINGS,
                        TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString())
        ).isFalse();
        verify(mStatusBarManagerInternal)
                .removeQsTile(
                        new ComponentName(
                                TARGET_ALWAYS_ON_A11Y_SERVICE.getPackageName(),
                                TARGET_ALWAYS_ON_A11Y_SERVICE_TILE_CLASS));
    }

    @Test
    public void getA11yFeatureToTileMap_permissionNotGranted_throwsException() {
        mTestableContext.getTestablePermissions().setPermission(
                Manifest.permission.MANAGE_ACCESSIBILITY, PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class,
                () -> mA11yms.getA11yFeatureToTileMap(mA11yms.getCurrentUserIdLocked()));
    }

    @Test
    public void getA11yFeatureToTileMap() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        setupShortcutTargetServices();

        Bundle bundle = mA11yms.getA11yFeatureToTileMap(mA11yms.getCurrentUserIdLocked());

        // Framework tile size + TARGET_ALWAYS_ON_A11Y_SERVICE_TILE_CLASS
        assertThat(bundle.size())
                .isEqualTo(ShortcutConstants.A11Y_FEATURE_TO_FRAMEWORK_TILE.size() + 1);
        assertThat(
                bundle.getParcelable(TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString(),
                        ComponentName.class)
        ).isEqualTo(
                new ComponentName(
                        TARGET_ALWAYS_ON_A11Y_SERVICE.getPackageName(),
                        TARGET_ALWAYS_ON_A11Y_SERVICE_TILE_CLASS));
        for (Map.Entry<ComponentName, ComponentName> entry :
                ShortcutConstants.A11Y_FEATURE_TO_FRAMEWORK_TILE.entrySet()) {
            assertThat(bundle.getParcelable(entry.getKey().flattenToString(), ComponentName.class))
                    .isEqualTo(entry.getValue());
        }
    }

    @Test
    public void notifyQuickSettingsTilesChanged_statusBarServiceNotGranted_throwsException() {
        mFakePermissionEnforcer.revoke(Manifest.permission.STATUS_BAR_SERVICE);
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        assertThrows(SecurityException.class,
                () -> mA11yms.notifyQuickSettingsTilesChanged(
                        mA11yms.getCurrentUserState().mUserId,
                        List.of(
                                AccessibilityShortcutController.DALTONIZER_TILE_COMPONENT_NAME)));
    }

    @Test
    public void notifyQuickSettingsTilesChanged_manageAccessibilityNotGranted_throwsException() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        mTestableContext.getTestablePermissions().setPermission(
                Manifest.permission.STATUS_BAR_SERVICE, PackageManager.PERMISSION_DENIED);

        assertThrows(SecurityException.class,
                () -> mA11yms.notifyQuickSettingsTilesChanged(
                        mA11yms.getCurrentUserState().mUserId,
                        List.of(
                                AccessibilityShortcutController.DALTONIZER_TILE_COMPONENT_NAME)));
    }

    @Test
    public void notifyQuickSettingsTilesChanged_qsTileChanges_updateA11yTilesInQsPanel() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        List<ComponentName> tiles = List.of(
                AccessibilityShortcutController.DALTONIZER_TILE_COMPONENT_NAME,
                AccessibilityShortcutController.COLOR_INVERSION_TILE_COMPONENT_NAME
        );

        mA11yms.notifyQuickSettingsTilesChanged(
                mA11yms.getCurrentUserState().mUserId,
                tiles
        );

        assertThat(
                mA11yms.getCurrentUserState().getA11yQsTilesInQsPanel()
        ).containsExactlyElementsIn(tiles);
    }

    @Test
    public void notifyQuickSettingsTilesChanged_sameQsTiles_noUpdateToA11yTilesInQsPanel() {
        notifyQuickSettingsTilesChanged_qsTileChanges_updateA11yTilesInQsPanel();
        List<ComponentName> tiles =
                mA11yms.getCurrentUserState().getA11yQsTilesInQsPanel().stream().toList();

        mA11yms.notifyQuickSettingsTilesChanged(
                mA11yms.getCurrentUserState().mUserId,
                tiles
        );

        assertThat(
                mA11yms.getCurrentUserState().getA11yQsTilesInQsPanel()
        ).containsExactlyElementsIn(tiles);
    }

    @Test
    public void notifyQuickSettingsTilesChanged_serviceWarningRequired_qsShortcutRemainDisabled() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        setupShortcutTargetServices();
        ComponentName tile = new ComponentName(
                TARGET_ALWAYS_ON_A11Y_SERVICE.getPackageName(),
                TARGET_ALWAYS_ON_A11Y_SERVICE_TILE_CLASS);

        mA11yms.notifyQuickSettingsTilesChanged(
                mA11yms.getCurrentUserState().mUserId,
                List.of(tile)
        );

        assertThat(mA11yms.getCurrentUserState()
                .getShortcutTargetsLocked(QUICK_SETTINGS)).doesNotContain(tile.flattenToString());
    }

    @Test
    public void notifyQuickSettingsTilesChanged_serviceWarningNotRequired_qsShortcutEnabled() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        setupShortcutTargetServices();
        final AccessibilityUserState userState = mA11yms.getCurrentUserState();
        userState.updateShortcutTargetsLocked(
                Set.of(TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString()), SOFTWARE);
        ComponentName tile = new ComponentName(
                TARGET_ALWAYS_ON_A11Y_SERVICE.getPackageName(),
                TARGET_ALWAYS_ON_A11Y_SERVICE_TILE_CLASS);

        mA11yms.notifyQuickSettingsTilesChanged(
                mA11yms.getCurrentUserState().mUserId,
                List.of(tile)
        );

        assertThat(mA11yms.getCurrentUserState().getShortcutTargetsLocked(QUICK_SETTINGS))
                .contains(TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString());
    }

    @Test
    public void notifyQuickSettingsTilesChanged_addFrameworkTile_qsShortcutEnabled() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        List<ComponentName> tiles = List.of(
                AccessibilityShortcutController.DALTONIZER_TILE_COMPONENT_NAME,
                AccessibilityShortcutController.COLOR_INVERSION_TILE_COMPONENT_NAME
        );

        mA11yms.notifyQuickSettingsTilesChanged(
                mA11yms.getCurrentUserState().mUserId,
                tiles
        );

        assertThat(
                mA11yms.getCurrentUserState().getShortcutTargetsLocked(QUICK_SETTINGS)
        ).containsExactlyElementsIn(List.of(
                AccessibilityShortcutController.DALTONIZER_COMPONENT_NAME.flattenToString(),
                AccessibilityShortcutController.COLOR_INVERSION_COMPONENT_NAME.flattenToString())
        );
    }

    @Test
    public void notifyQuickSettingsTilesChanged_removeFrameworkTile_qsShortcutDisabled() {
        notifyQuickSettingsTilesChanged_addFrameworkTile_qsShortcutEnabled();
        Set<ComponentName> qsTiles = mA11yms.getCurrentUserState().getA11yQsTilesInQsPanel();
        qsTiles.remove(AccessibilityShortcutController.DALTONIZER_TILE_COMPONENT_NAME);

        mA11yms.notifyQuickSettingsTilesChanged(
                mA11yms.getCurrentUserState().mUserId,
                qsTiles.stream().toList()
        );

        assertThat(
                mA11yms.getCurrentUserState().getShortcutTargetsLocked(QUICK_SETTINGS)
        ).doesNotContain(
                AccessibilityShortcutController.DALTONIZER_COMPONENT_NAME.flattenToString());
    }

    @Test
    public void enableMagnificationAndZoomIn_magnificationAlreadyActive_doesNothing() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        when(mMockMagnificationController.isAnyMagnificationActivated(anyInt())).thenReturn(true);

        mA11yms.enableMagnificationAndZoomIn(TEST_DISPLAY);

        verify(mMockMagnificationController, after(1000).never())
                .zoomInMagnification(anyInt(), anyInt());
    }

    @Test
    public void enableMagnificationAndZoomIn_inputFilterNotInstalled_doesNothing() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        when(mMockMagnificationController.isAnyMagnificationActivated(anyInt())).thenReturn(false);
        mA11yms.onInputFilterInstalled(false);

        mA11yms.enableMagnificationAndZoomIn(TEST_DISPLAY);

        verify(mMockMagnificationController, after(1000).never())
                .zoomInMagnification(anyInt(), anyInt());
    }

    @Test
    public void enableMagnificationAndZoomIn_inputFilterInstalled_zoomIn() throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final AccessibilityUserState userState =
                mA11yms.mUserStates.get(mA11yms.getCurrentUserIdLocked());
        userState.setMagnificationModeLocked(
                TEST_DISPLAY, ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN);
        mA11yms.onInputFilterInstalled(true);
        when(mMockMagnificationConnectionManager.isConnected()).thenReturn(true);

        mA11yms.enableMagnificationAndZoomIn(TEST_DISPLAY);

        verify(mMockMagnificationController, timeout(1000))
                .zoomInMagnification(TEST_DISPLAY, ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN);
    }

    @Test
    public void restoreShortcutTargets_qs_a11yQsTargetsRestored() {
        String daltonizerTile =
                AccessibilityShortcutController.DALTONIZER_COMPONENT_NAME.flattenToString();
        String colorInversionTile =
                AccessibilityShortcutController.COLOR_INVERSION_COMPONENT_NAME.flattenToString();
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        userState.updateShortcutTargetsLocked(Set.of(daltonizerTile), QUICK_SETTINGS);
        mA11yms.mUserStates.put(userState.mUserId, userState);

        broadcastSettingRestored(
                ShortcutUtils.convertToKey(QUICK_SETTINGS),
                /*newValue=*/colorInversionTile, userState.mUserId);

        Set<String> expected = Set.of(daltonizerTile, colorInversionTile);
        assertThat(readStringsFromSetting(ShortcutUtils.convertToKey(QUICK_SETTINGS)))
                .containsExactlyElementsIn(expected);
        assertThat(userState.getShortcutTargetsLocked(QUICK_SETTINGS))
                .containsExactlyElementsIn(expected);
    }

    @Test
    @DisableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrectionShortcutTargets_flagOff_noBroadcast() {
        final String daltonizerShortcut =
                AccessibilityShortcutController.DALTONIZER_COMPONENT_NAME.flattenToString();
        verifyRestoreShortcutTargets(
                /* restoredPromptStatus= */ ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN,
                /* restoredValue= */ daltonizerShortcut,
                /* restoredFromSdk= */ Build.VERSION_CODES.BAKLAVA,
                /* expectBroadcast= */ false);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrectionShortcutTargets_beforeCinnamonBun_sendsBroadcast() {
        final String daltonizerShortcut =
                AccessibilityShortcutController.DALTONIZER_COMPONENT_NAME.flattenToString();
        verifyRestoreShortcutTargets(
                /* restoredPromptStatus= */ ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN,
                /* restoredValue= */ daltonizerShortcut,
                /* restoredFromSdk= */ Build.VERSION_CODES.BAKLAVA,
                /* expectBroadcast= */ true);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrectionShortcutTargets_cinnamonBun_noBroadcast() {
        final String daltonizerShortcut =
                AccessibilityShortcutController.DALTONIZER_COMPONENT_NAME.flattenToString();
        verifyRestoreShortcutTargets(
                /* restoredPromptStatus= */ ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN,
                /* restoredValue= */ daltonizerShortcut,
                /* restoredFromSdk= */ Build.VERSION_CODES.CINNAMON_BUN,
                /* expectBroadcast= */ false);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrectionShortcutTargets_afterCinnamonBun_noBroadcast() {
        final String daltonizerShortcut =
                AccessibilityShortcutController.DALTONIZER_COMPONENT_NAME.flattenToString();
        verifyRestoreShortcutTargets(
                /* restoredPromptStatus= */ ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN,
                /* restoredValue= */ daltonizerShortcut,
                /* restoredFromSdk= */ (Build.VERSION_CODES.CINNAMON_BUN + 1),
                /* expectBroadcast= */ false);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreColorCorrectionShortcutTargets_promptAlreadyShown_noBroadcast() {
        final String daltonizerShortcut =
                AccessibilityShortcutController.DALTONIZER_COMPONENT_NAME.flattenToString();
        verifyRestoreShortcutTargets(
                /* restoredPromptStatus= */ ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_SHOWN,
                /* restoredValue= */ daltonizerShortcut,
                /* restoredFromSdk= */ Build.VERSION_CODES.BAKLAVA,
                /* expectBroadcast= */ false);
    }

    @Test
    @EnableFlags(com.android.graphics.surfaceflinger.flags.Flags
            .FLAG_IMPROVE_COLOR_CORRECTION_NON_DESKTOP)
    public void restoreNonColorCorrectionShortcutTargets_noBroadcast() {
        final String nonDaltonizerShortcut =
                AccessibilityShortcutController.COLOR_INVERSION_COMPONENT_NAME.flattenToString();
        verifyRestoreShortcutTargets(
                /* restoredPromptStatus= */ ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN,
                /* restoredValue= */ nonDaltonizerShortcut,
                /* restoredFromSdk= */ Build.VERSION_CODES.BAKLAVA,
                /* expectBroadcast= */ false);
    }

    private void verifyRestoreShortcutTargets(
            int restoredPromptStatus,
            String restoredValue,
            int restoredFromSdk,
            boolean expectBroadcast) {
        final AccessibilityUserState userState = mA11yms.getCurrentUserState();

        Settings.Secure.putIntForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS,
                restoredPromptStatus,
                userState.mUserId);

        broadcastSettingRestored(
                Settings.Secure.ACCESSIBILITY_BUTTON_TARGETS,
                restoredValue,
                restoredFromSdk,
                userState.mUserId);

        if (expectBroadcast) {
            ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
            ArgumentCaptor<UserHandle> userCaptor = ArgumentCaptor.forClass(UserHandle.class);
            verify(mTestableContext.getMockContext())
                    .sendBroadcastAsUser(intentCaptor.capture(), userCaptor.capture());

            Intent capturedIntent = intentCaptor.getValue();
            assertThat(capturedIntent.getAction()).isEqualTo(
                    "com.android.settings.accessibility.ACTION_COLOR_CORRECTION_RESTORED");
            assertThat(capturedIntent.getPackage()).isEqualTo(
                    AccessibilityManagerService.getSettingsAppPackage(mTestableContext));
            assertThat(capturedIntent.getFlags() & Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                    .isEqualTo(0);
            assertThat(userCaptor.getValue().getIdentifier()).isEqualTo(userState.mUserId);
        } else {
            verify(mTestableContext.getMockContext(), never())
                    .sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
        }
    }

    @Test
    public void onHandleForceStop_dontDoIt_packageEnabled_returnsTrue() {
        setupShortcutTargetServices();
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        userState.mEnabledServices.addAll(
                userState.getInstalledServices().stream().map(
                        (AccessibilityServiceInfo::getComponentName)).toList());
        String[] packages = userState.mEnabledServices.stream().map(
                ComponentName::getPackageName).toList().toArray(new String[0]);

        PackageMonitor monitor = spy(mA11yms.getPackageMonitor());
        when(monitor.getChangingUserId()).thenReturn(userState.mUserId);
        mA11yms.setPackageMonitor(monitor);

        assertTrue(mA11yms.getPackageMonitor().onHandleForceStop(
                new Intent(),
                packages,
                userState.mUserId,
                false
        ));
    }

    @Test
    public void onHandleForceStop_doIt_packageEnabled_returnsFalse() {
        setupShortcutTargetServices();
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        userState.mEnabledServices.addAll(
                userState.getInstalledServices().stream().map(
                        (AccessibilityServiceInfo::getComponentName)).toList());
        String[] packages = userState.mEnabledServices.stream().map(
                ComponentName::getPackageName).toList().toArray(new String[0]);

        PackageMonitor monitor = spy(mA11yms.getPackageMonitor());
        when(monitor.getChangingUserId()).thenReturn(userState.mUserId);
        mA11yms.setPackageMonitor(monitor);

        assertFalse(mA11yms.getPackageMonitor().onHandleForceStop(
                new Intent(),
                packages,
                userState.mUserId,
                true
        ));
    }

    @Test
    public void onHandleForceStop_dontDoIt_packageNotEnabled_returnsFalse() {
        PackageMonitor monitor = spy(mA11yms.getPackageMonitor());
        when(monitor.getChangingUserId()).thenReturn(mA11yms.getCurrentUserIdLocked());
        mA11yms.setPackageMonitor(monitor);

        assertFalse(mA11yms.getPackageMonitor().onHandleForceStop(
                new Intent(),
                new String[]{"FOO", "BAR"},
                mA11yms.getCurrentUserIdLocked(),
                false
        ));
    }

    @Test
    @EnableFlags(Flags.FLAG_GUARD_PACKAGE_MONITOR_BOOT_CALLBACKS)
    public void onPackageUpdateFinished_serviceNotInitialized_returnsEarly() throws Exception {
        setupShortcutTargetServices();
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        assertFalse(userState.mInstalledServicesMap.isEmpty());

        PackageMonitor monitor = setupPackageMonitorForBootCallbackTesting();

        monitor.onPackageUpdateFinished(
                TARGET_STANDARD_A11Y_SERVICE.getPackageName(), 123);

        // If it returned early, mInstalledServicesMap is not cleared.
        assertFalse(userState.mInstalledServicesMap.isEmpty());

        // Verify that the background task didn't run and initialize the service prematurely
        mTestableLooper.processAllMessages();
        assertServiceInitialized(false);
    }

    @Test
    @EnableFlags(Flags.FLAG_GUARD_PACKAGE_MONITOR_BOOT_CALLBACKS)
    public void onPackageRemoved_serviceNotInitialized_returnsEarly() throws Exception {
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        userState.mEnabledServices.add(TARGET_STANDARD_A11Y_SERVICE);

        PackageMonitor monitor = setupPackageMonitorForBootCallbackTesting();

        monitor.onPackageRemoved(
                TARGET_STANDARD_A11Y_SERVICE.getPackageName(), 123);

        // If it returned early, the service is not removed from enabled list.
        assertTrue(userState.mEnabledServices.contains(TARGET_STANDARD_A11Y_SERVICE));

        // Verify that the background task didn't run and initialize the service prematurely
        mTestableLooper.processAllMessages();
        assertServiceInitialized(false);
    }

    @Test
    @EnableFlags(Flags.FLAG_GUARD_PACKAGE_MONITOR_BOOT_CALLBACKS)
    public void onHandleForceStop_serviceNotInitialized_returnsFalse() throws Exception {
        setupShortcutTargetServices();
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        userState.mEnabledServices.addAll(
                userState.getInstalledServices().stream().map(
                        (AccessibilityServiceInfo::getComponentName)).toList());
        String[] packages = userState.mEnabledServices.stream().map(
                ComponentName::getPackageName).toList().toArray(new String[0]);

        PackageMonitor monitor = setupPackageMonitorForBootCallbackTesting();

        // Normally returns true when an enabled continuous service is stopped,
        // but should return false if service is not initialized.
        assertFalse(monitor.onHandleForceStop(
                new Intent(),
                packages,
                userState.mUserId,
                false
        ));

        // Verify that the background task didn't run and initialize the service prematurely
        mTestableLooper.processAllMessages();
        assertServiceInitialized(false);
    }

    @Test
    public void bootComplete_initializesPermittedServicesCache() throws Exception {
        // Unregister observers of the default service to avoid conflicts (like key gesture handler)
        mA11yms.unregisterObservers();

        // Remove the service registered by setUp() to avoid "already registered" error
        LocalServices.removeServiceForTest(AccessibilityManagerInternal.class);

        // Re-create AMS to simulate early boot (before PHASE_BOOT_COMPLETED)
        AccessibilityManagerService testAms = new AccessibilityManagerService(
                mTestableContext,
                mHandler,
                mMockPackageManager,
                mMockSecurityPolicy,
                mMockSystemActionPerformer,
                mMockA11yWindowManager,
                mTestDisplayManagerWrapper,
                mMockMagnificationController,
                mInputFilter,
                mProxyManager,
                mFakePermissionEnforcer,
                mMockHearingDevicePhoneCallNotificationController);

        // Simulate early user switch (happens before PHASE_BOOT_COMPLETED)
        int userId = mTestableContext.getUserId();
        doReturn(userId).when(mMockSecurityPolicy).resolveProfileParentLocked(anyInt());
        testAms.switchUser(userId);
        mTestableLooper.processAllMessages();

        // At this point, the cache should be null (allow all).
        AccessibilityUserState userState = testAms.mUserStates.get(userId);
        assertThat(userState.isAccessibilityFeaturePermittedLocked(
                "com.example.package/com.example.package.Service")).isTrue();

        // Mock DPM to return a restricted list that does NOT include our test service.
        List<String> permittedServices = new ArrayList<>();
        permittedServices.add("some.other.package");
        when(mDevicePolicyManager.getPermittedAccessibilityServices(eq(userId)))
                .thenReturn(permittedServices);

        // Mock APM service to trigger the callback immediately upon registration
        doAnswer(invocation -> {
            IAdvancedProtectionFeatureCallback callback = invocation.getArgument(1);
            callback.onFeatureEnabledChanged(new ArrayList<>());
            return null;
        }).when(mMockAdvancedProtectionServiceBinder)
                .registerAdvancedProtectionFeatureCallback(any(), any());

        // Call onBootPhase(PHASE_BOOT_COMPLETED)
        testAms.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        flushBackgroundThread();
        flushBackgroundThread();
        mTestableLooper.processAllMessages();

        // The cache should now be updated to the restricted list
        // (which blocks "com.example.package").
        assertThat(userState.isAccessibilityFeaturePermittedLocked(
                "com.example.package/com.example.package.Service")).isFalse();
    }

    @Test
    public void bootComplete_ApmUnavailable() throws Exception {
        // Unregister observers of the default service to avoid conflicts (like key gesture handler)
        mA11yms.unregisterObservers();

        // Remove the service registered by setUp() to avoid "already registered" error
        LocalServices.removeServiceForTest(AccessibilityManagerInternal.class);

        // Re-create AMS to simulate early boot (before PHASE_BOOT_COMPLETED)
        AccessibilityManagerService testAms = new AccessibilityManagerService(
                mTestableContext,
                mHandler,
                mMockPackageManager,
                mMockSecurityPolicy,
                mMockSystemActionPerformer,
                mMockA11yWindowManager,
                mTestDisplayManagerWrapper,
                mMockMagnificationController,
                mInputFilter,
                mProxyManager,
                mFakePermissionEnforcer,
                mMockHearingDevicePhoneCallNotificationController);

        // Simulate APM unavailable
        mTestableContext.addMockSystemService(AdvancedProtectionManager.class, null);

        // Simulate early user switch (happens before PHASE_BOOT_COMPLETED)
        int userId = mTestableContext.getUserId();
        doReturn(userId).when(mMockSecurityPolicy).resolveProfileParentLocked(anyInt());
        testAms.switchUser(userId);
        mTestableLooper.processAllMessages();

        // At this point, the cache should be null (allow all).
        AccessibilityUserState userState = testAms.mUserStates.get(userId);
        assertThat(userState.isAccessibilityFeaturePermittedLocked(
                "com.example.package/com.example.package.Service")).isTrue();

        // Mock DPM to return a restricted list that does NOT include our test service.
        List<String> permittedServices = new ArrayList<>();
        permittedServices.add("some.other.package");
        when(mDevicePolicyManager.getPermittedAccessibilityServices(eq(userId)))
                .thenReturn(permittedServices);

        // Call onBootPhase(PHASE_BOOT_COMPLETED)
        testAms.onBootPhase(SystemService.PHASE_BOOT_COMPLETED);
        flushBackgroundThread();
        mTestableLooper.processAllMessages();

        // The cache should now be updated to the restricted list
        // (which blocks "com.example.package").
        assertThat(userState.isAccessibilityFeaturePermittedLocked(
                "com.example.package/com.example.package.Service")).isFalse();
    }

    private PackageMonitor setupPackageMonitorForBootCallbackTesting() throws Exception {
        // Simulate early boot by setting service to uninitialized state
        java.lang.reflect.Field field =
                AccessibilityManagerService.class.getDeclaredField("mInitialized");
        field.setAccessible(true);
        field.set(mA11yms, false);
        // Spy the package monitor to mock getChangingUserId
        PackageMonitor monitor = spy(mA11yms.getPackageMonitor());
        when(monitor.getChangingUserId()).thenReturn(mA11yms.getCurrentUserState().mUserId);
        mA11yms.setPackageMonitor(monitor);
        return monitor;
    }

    private void assertServiceInitialized(boolean expected) throws Exception {
        java.lang.reflect.Field field =
                AccessibilityManagerService.class.getDeclaredField("mInitialized");
        field.setAccessible(true);
        boolean actual = (boolean) field.get(mA11yms);
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    public void restoreShortcutTargets_hardware_targetsMerged() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final String servicePrevious = TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString();
        final String otherPrevious = TARGET_MAGNIFICATION;
        final String serviceRestored = TARGET_STANDARD_A11Y_SERVICE_NAME;
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        setupShortcutTargetServices(userState);
        putShortcutSettingForUser(HARDWARE, "", userState.mUserId);
        mA11yms.enableShortcutsForTargets(
                true, HARDWARE, List.of(servicePrevious, otherPrevious), userState.mUserId);

        broadcastSettingRestored(
                ShortcutUtils.convertToKey(HARDWARE),
                /*newValue=*/serviceRestored, userState.mUserId);

        final Set<String> expected = Set.of(servicePrevious, otherPrevious, serviceRestored);
        assertThat(readStringsFromSetting(ShortcutUtils.convertToKey(HARDWARE)))
                .containsExactlyElementsIn(expected);
        assertThat(userState.getShortcutTargetsLocked(HARDWARE))
                .containsExactlyElementsIn(expected);
    }

    @Test
    public void restoreShortcutTargets_hardware_alreadyHadDefaultService_doesNotClear() {
        final String serviceDefault = TARGET_STANDARD_A11Y_SERVICE_NAME;
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultAccessibilityService, serviceDefault);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        setupShortcutTargetServices(userState);

        // default is present in userState & setting, so it's not cleared
        putShortcutSettingForUser(HARDWARE, serviceDefault, userState.mUserId);
        userState.updateShortcutTargetsLocked(Set.of(serviceDefault), HARDWARE);

        broadcastSettingRestored(
                Settings.Secure.ACCESSIBILITY_SHORTCUT_TARGET_SERVICE,
                /*newValue=*/serviceDefault, userState.mUserId);

        final Set<String> expected = Set.of(serviceDefault);
        assertThat(readStringsFromSetting(ShortcutUtils.convertToKey(HARDWARE)))
                .containsExactlyElementsIn(expected);
        assertThat(userState.getShortcutTargetsLocked(HARDWARE))
                .containsExactlyElementsIn(expected);
    }

    @Test
    public void restoreShortcutTargets_hardware_didNotHaveDefaultService_clearsDefaultService() {
        final String serviceDefault = TARGET_STANDARD_A11Y_SERVICE_NAME;
        final String serviceRestored = TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString();
        // Restored value from the broadcast contains both default and non-default service.
        final String combinedRestored = String.join(":", serviceDefault, serviceRestored);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultAccessibilityService, serviceDefault);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        setupShortcutTargetServices(userState);
        putShortcutSettingForUser(HARDWARE, "", userState.mUserId);

        broadcastSettingRestored(ShortcutUtils.convertToKey(HARDWARE),
                /*newValue=*/combinedRestored, userState.mUserId);

        // The default service is cleared from the final restored value.
        final Set<String> expected = Set.of(serviceRestored);
        assertThat(readStringsFromSetting(ShortcutUtils.convertToKey(HARDWARE)))
                .containsExactlyElementsIn(expected);
        assertThat(userState.getShortcutTargetsLocked(HARDWARE))
                .containsExactlyElementsIn(expected);
    }

    @Test
    public void restoreShortcutTargets_hardware_nullSetting_clearsDefaultService() {
        final String serviceDefault = TARGET_STANDARD_A11Y_SERVICE_NAME;
        final String serviceRestored = TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString();
        // Restored value from the broadcast contains both default and non-default service.
        final String combinedRestored = String.join(":", serviceDefault, serviceRestored);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultAccessibilityService, serviceDefault);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        setupShortcutTargetServices(userState);

        // UserState has default, but setting is null (this emulates a typical scenario in SUW).
        userState.updateShortcutTargetsLocked(Set.of(serviceDefault), HARDWARE);
        putShortcutSettingForUser(HARDWARE, null, userState.mUserId);

        broadcastSettingRestored(ShortcutUtils.convertToKey(HARDWARE),
                /*newValue=*/combinedRestored, userState.mUserId);

        // The default service is cleared from the final restored value.
        final Set<String> expected = Set.of(serviceRestored);
        assertThat(readStringsFromSetting(ShortcutUtils.convertToKey(HARDWARE)))
                .containsExactlyElementsIn(expected);
        assertThat(userState.getShortcutTargetsLocked(HARDWARE))
                .containsExactlyElementsIn(expected);
    }

    @Test
    public void onNavButtonNavigation_migratesGestureTargets() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        setupShortcutTargetServices(userState);
        userState.updateShortcutTargetsLocked(
                Set.of(TARGET_STANDARD_A11Y_SERVICE_NAME), SOFTWARE);
        userState.updateShortcutTargetsLocked(
                Set.of(TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString()), GESTURE);

        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_3BUTTON, userState.mUserId);
        mA11yms.updateShortcutsForCurrentNavigationMode();

        assertShortcutUserStateAndSetting(userState, GESTURE, Set.of());
        assertShortcutUserStateAndSetting(userState, SOFTWARE, Set.of(
                TARGET_STANDARD_A11Y_SERVICE_NAME,
                TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString()
        ));
    }

    @Test
    public void onNavButtonNavigation_gestureTargets_noButtonTargets_navBarButtonMode() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        setupShortcutTargetServices(userState);
        userState.updateShortcutTargetsLocked(Set.of(), SOFTWARE);
        userState.updateShortcutTargetsLocked(
                Set.of(TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString()), GESTURE);
        ShortcutUtils.setButtonMode(
                mTestableContext, ACCESSIBILITY_BUTTON_MODE_FLOATING_MENU, userState.mUserId);

        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_3BUTTON, userState.mUserId);
        mA11yms.updateShortcutsForCurrentNavigationMode();

        assertThat(ShortcutUtils.getButtonMode(mTestableContext, userState.mUserId))
                .isEqualTo(ACCESSIBILITY_BUTTON_MODE_NAVIGATION_BAR);
    }

    @Test
    public void onGestureNavigation_floatingMenuMode() {
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        setupShortcutTargetServices(userState);
        ShortcutUtils.setButtonMode(
                mTestableContext, ACCESSIBILITY_BUTTON_MODE_NAVIGATION_BAR, userState.mUserId);

        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_GESTURAL, userState.mUserId);
        mA11yms.updateShortcutsForCurrentNavigationMode();

        assertThat(ShortcutUtils.getButtonMode(mTestableContext, userState.mUserId))
                .isEqualTo(ACCESSIBILITY_BUTTON_MODE_FLOATING_MENU);
    }

    @Test
    @EnableFlags(FLAG_ALLOW_A11Y_BUTTON_ON_LARGE_SCREEN)
    public void onGestureButtonMode_gestureNavigation_floatingMenuMode() {
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);

        ShortcutUtils.setButtonMode(
                mTestableContext, ACCESSIBILITY_BUTTON_MODE_GESTURE, userState.mUserId);
        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_GESTURAL, userState.mUserId);
        mA11yms.updateShortcutsForCurrentNavigationMode();

        assertThat(ShortcutUtils.getButtonMode(mTestableContext, userState.mUserId))
                .isEqualTo(ACCESSIBILITY_BUTTON_MODE_FLOATING_MENU);
    }

    @Test
    @EnableFlags(FLAG_ALLOW_A11Y_BUTTON_ON_LARGE_SCREEN)
    public void onGestureButtonMode_navBarNavigation_navBarMode() {
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);

        ShortcutUtils.setButtonMode(
                mTestableContext, ACCESSIBILITY_BUTTON_MODE_GESTURE, userState.mUserId);
        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_3BUTTON, userState.mUserId);
        mA11yms.updateShortcutsForCurrentNavigationMode();

        assertThat(ShortcutUtils.getButtonMode(mTestableContext, userState.mUserId))
                .isEqualTo(ACCESSIBILITY_BUTTON_MODE_NAVIGATION_BAR);
    }

    @Test
    @EnableFlags(FLAG_ALLOW_A11Y_BUTTON_ON_LARGE_SCREEN)
    public void onGestureNavigation_persistentNavBar_keepsNavBarMode() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        mTestableContext.getOrCreateTestableResources().addOverride(
                com.android.internal.R.bool.config_navBarCanMove, false);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        setupShortcutTargetServices(userState);
        ShortcutUtils.setButtonMode(
                mTestableContext, ACCESSIBILITY_BUTTON_MODE_NAVIGATION_BAR, userState.mUserId);

        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_GESTURAL, userState.mUserId);
        mA11yms.updateShortcutsForCurrentNavigationMode();

        assertThat(ShortcutUtils.getButtonMode(mTestableContext, userState.mUserId))
                .isEqualTo(ACCESSIBILITY_BUTTON_MODE_NAVIGATION_BAR);
    }

    @Test
    public void onNavigation_gestureNavigation_gestureButtonMode_migratesTargetsToGesture() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        setupShortcutTargetServices(userState);
        userState.updateShortcutTargetsLocked(Set.of(
                TARGET_STANDARD_A11Y_SERVICE_NAME,
                TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString()), SOFTWARE);
        userState.updateShortcutTargetsLocked(Set.of(), GESTURE);

        ShortcutUtils.setButtonMode(
                mTestableContext, ACCESSIBILITY_BUTTON_MODE_GESTURE, userState.mUserId);
        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_GESTURAL, userState.mUserId);
        mA11yms.updateShortcutsForCurrentNavigationMode();

        assertShortcutUserStateAndSetting(userState, SOFTWARE, Set.of());
        assertShortcutUserStateAndSetting(userState, GESTURE, Set.of(
                TARGET_STANDARD_A11Y_SERVICE_NAME,
                TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString()
        ));
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_A11Y_BUTTON_USABILITY_IMPROVEMENTS)
    public void showA11yTargetSelection_hardware_showSysUiDialog() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        userState.updateShortcutTargetsLocked(
                Set.of("Foo", "Bar"), HARDWARE);

        mA11yms.performAccessibilityShortcut(Display.DEFAULT_DISPLAY, HARDWARE, null);
        mTestableLooper.processAllMessages();

        assertSentSysUiDialogIntentWithExpectedParameters(mTestableContext.getMockContext(),
                HARDWARE);
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_A11Y_BUTTON_USABILITY_IMPROVEMENTS)
    public void showA11yTargetSelection_software_showSysUiDialog() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_3BUTTON, userState.mUserId);

        mA11yms.notifyAccessibilityButtonLongClicked(Display.DEFAULT_DISPLAY);
        mTestableLooper.processAllMessages();

        assertSentSysUiDialogIntentWithExpectedParameters(mTestableContext.getMockContext(),
                SOFTWARE);
    }

    @Test
    @DisableFlags(android.view.accessibility.Flags.FLAG_A11Y_BUTTON_USABILITY_IMPROVEMENTS)
    public void showAccessibilityTargetSelection_navBarNavigationMode_softwareExtra() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_3BUTTON, userState.mUserId);

        mA11yms.notifyAccessibilityButtonLongClicked(Display.DEFAULT_DISPLAY);
        mTestableLooper.processAllMessages();

        assertStartActivityWithExpectedParameters(mTestableContext.getMockContext(), SOFTWARE,
                AccessibilityButtonChooserActivity.class.getName());
    }

    @Test
    @DisableFlags(android.view.accessibility.Flags.FLAG_A11Y_BUTTON_USABILITY_IMPROVEMENTS)
    public void showAccessibilityTargetSelection_gestureNavigationMode_gestureExtra() {
        mFakePermissionEnforcer.grant(Manifest.permission.STATUS_BAR_SERVICE);
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_GESTURAL, userState.mUserId);

        mA11yms.notifyAccessibilityButtonLongClicked(Display.DEFAULT_DISPLAY);
        mTestableLooper.processAllMessages();

        assertStartActivityWithExpectedParameters(mTestableContext.getMockContext(), GESTURE,
                AccessibilityButtonChooserActivity.class.getName());
    }

    @Test
    @DisableFlags(android.view.accessibility.Flags.FLAG_A11Y_BUTTON_USABILITY_IMPROVEMENTS)
    public void showAccessibilityTargetSelection_hardwareButton_hardwareExtra() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final AccessibilityUserState userState = mA11yms.mUserStates.get(
                mA11yms.getCurrentUserIdLocked());
        userState.updateShortcutTargetsLocked(
                Set.of("Foo", "Bar"), HARDWARE);

        mA11yms.performAccessibilityShortcut(Display.DEFAULT_DISPLAY, HARDWARE, null);
        mTestableLooper.processAllMessages();

        assertStartActivityWithExpectedParameters(mTestableContext.getMockContext(), HARDWARE,
                AccessibilityShortcutChooserActivity.class.getName());
    }

    @Test
    public void registerUserInitializationCompleteCallback_isRegistered() {
        mA11yms.mUserInitializationCompleteCallbacks.clear();

        mA11yms.registerUserInitializationCompleteCallback(mUserInitializationCompleteCallback);

        assertThat(mA11yms.mUserInitializationCompleteCallbacks).containsExactly(
                mUserInitializationCompleteCallback);
    }

    @Test
    public void unregisterUserInitializationCompleteCallback_isUnregistered() {
        mA11yms.mUserInitializationCompleteCallbacks.clear();
        mA11yms.mUserInitializationCompleteCallbacks.add(mUserInitializationCompleteCallback);

        mA11yms.unregisterUserInitializationCompleteCallback(mUserInitializationCompleteCallback);

        assertThat(mA11yms.mUserInitializationCompleteCallbacks).isEmpty();
    }

    @Test
    public void switchUser_callsUserInitializationCompleteCallback() throws RemoteException {
        mA11yms.mUserInitializationCompleteCallbacks.add(mUserInitializationCompleteCallback);

        int newUserId = mA11yms.getCurrentUserIdLocked() + 1;
        switchUser(newUserId);

        verify(mUserInitializationCompleteCallback).onUserInitializationComplete(newUserId);
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGER_LIFECYCLE_USER_CHANGE)
    public void lifecycle_onUserSwitching_switchesUser() throws RemoteException {
        mA11yms.mUserInitializationCompleteCallbacks.add(mUserInitializationCompleteCallback);
        AccessibilityManagerService.Lifecycle lifecycle =
                new AccessibilityManagerService.Lifecycle(mTestableContext, mA11yms);
        int newUserId = mA11yms.getCurrentUserIdLocked() + 1;
        when(mMockSecurityPolicy.resolveProfileParentLocked(anyInt())).thenReturn(newUserId);

        lifecycle.onUserSwitching(
                new SystemService.TargetUser(new UserInfo(0, "USER", 0)),
                new SystemService.TargetUser(new UserInfo(newUserId, "USER", 0)));
        mTestableLooper.processAllMessages();

        verify(mUserInitializationCompleteCallback).onUserInitializationComplete(newUserId);
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGER_LIFECYCLE_USER_CHANGE)
    public void switchUser_sameParent_noChange() throws RemoteException {
        mA11yms.mUserInitializationCompleteCallbacks.add(mUserInitializationCompleteCallback);

        int newUserId = mA11yms.getCurrentUserIdLocked() + 1;
        mA11yms.switchUser(newUserId);

        verify(mUserInitializationCompleteCallback, never())
                .onUserInitializationComplete(newUserId);
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_NEW_SHORTCUT_LIFECYCLE)
    public void switchUser_removesRequireShortcutServicesFromSettings() throws Exception {
        AccessibilityServiceInfo requireShortcutServiceInfo = mockAccessibilityServiceInfo(
                TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE,
                /* isSystemApp= */ false,
                /* isAlwaysOnService= */ false);
        requireShortcutServiceInfo.flags |= AccessibilityServiceInfo.FLAG_REQUIRE_SHORTCUT;

        setUpMockInstalledServices(List.of(requireShortcutServiceInfo));

        int newUserId = mA11yms.getCurrentUserId() + 1;
        Settings.Secure.putStringForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString(),
                newUserId);

        switchUser(newUserId);

        final Set<String> enabledServices =
                readStringsFromSetting(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        assertThat(enabledServices).isEmpty();

        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        assertThat(userState.mEnabledServices).doesNotContain(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE);
    }

    @Test
    @DisableFlags(Flags.FLAG_MANAGER_LIFECYCLE_USER_CHANGE)
    public void intent_user_switched_switchesUser() throws RemoteException {
        mA11yms.mUserInitializationCompleteCallbacks.add(mUserInitializationCompleteCallback);
        int newUserId = mA11yms.getCurrentUserIdLocked() + 1;
        final Intent intent = new Intent(Intent.ACTION_USER_SWITCHED);
        intent.putExtra(Intent.EXTRA_USER_HANDLE, newUserId);
        when(mMockSecurityPolicy.resolveProfileParentLocked(anyInt())).thenReturn(newUserId);

        sendBroadcastToAccessibilityManagerService(intent, mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        verify(mUserInitializationCompleteCallback).onUserInitializationComplete(newUserId);
    }

    @Test
    public void getShortcutTypeForGenericShortcutCalls_gestureNavigationMode_gestureType() {
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_GESTURAL, userState.mUserId);

        assertThat(mA11yms.getShortcutTypeForGenericShortcutCalls(userState.mUserId))
                .isEqualTo(GESTURE);
    }

    @Test
    public void getShortcutTypeForGenericShortcutCalls_buttonNavigationMode_softwareType() {
        final AccessibilityUserState userState = new AccessibilityUserState(
                mA11yms.getCurrentUserIdLocked(), mTestableContext, mA11yms, new Object());
        mA11yms.mUserStates.put(userState.mUserId, userState);
        Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                NAVIGATION_MODE, NAV_BAR_MODE_3BUTTON, userState.mUserId);

        assertThat(mA11yms.getShortcutTypeForGenericShortcutCalls(userState.mUserId))
                .isEqualTo(SOFTWARE);
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGER_LIFECYCLE_USER_CHANGE)
    public void handleKeyGestureEvent_toggleMagnification() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MAGNIFICATION,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_M);

        // Send the expected broadcast for launching the system ui dialog
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG);
        assertThat(
                intentCaptor
                        .getValue()
                        .getIntExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, 0))
                .isEqualTo(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MAGNIFICATION);
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_SELECT_TO_SPEAK_KEY_GESTURES)
    public void handleKeyGestureEvent_activateSelectToSpeak_trustedService() {
        setupAccessibilityServiceConnection(FLAG_REQUEST_ACCESSIBILITY_BUTTON);
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        final AccessibilityServiceInfo trustedService = mockAccessibilityServiceInfo(
                new ComponentName("package_a", "class_a"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ true);
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        installedServices.add(trustedService);
        userState.buildInstalledServicesMapLocked(installedServices);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultSelectToSpeakService,
                trustedService.getComponentName().flattenToString());
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.array.config_trustedAccessibilityServices,
                new String[]{trustedService.getComponentName().flattenToString()});

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_S);

        // Send the expected broadcast for launching the system ui dialog
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG);
        assertThat(
                intentCaptor
                        .getValue()
                        .getIntExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, 0))
                .isEqualTo(KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK);
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_SELECT_TO_SPEAK_KEY_GESTURES)
    public void handleKeyGestureEvent_activateSelectToSpeak_preinstalledService() {
        setupAccessibilityServiceConnection(FLAG_REQUEST_ACCESSIBILITY_BUTTON);
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        final AccessibilityServiceInfo untrustedService = mockAccessibilityServiceInfo(
                new ComponentName("package_a", "class_a"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ true);
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        installedServices.add(untrustedService);
        userState.buildInstalledServicesMapLocked(installedServices);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultSelectToSpeakService,
                untrustedService.getComponentName().flattenToString());

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        mA11yms.handleKeyGestureEvent(new KeyGestureEvent.Builder().setKeyGestureType(
                KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK).setAction(
                KeyGestureEvent.ACTION_GESTURE_COMPLETE).build());

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_SELECT_TO_SPEAK_KEY_GESTURES)
    public void handleKeyGestureEvent_activateSelectToSpeak_downloadedService() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        final AccessibilityServiceInfo downloadedService = mockAccessibilityServiceInfo(
                new ComponentName("package_a", "class_a"),
                /* isSystemApp= */ false, /* isAlwaysOnService= */ true);
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        installedServices.add(downloadedService);
        userState.buildInstalledServicesMapLocked(installedServices);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultSelectToSpeakService,
                downloadedService.getComponentName().flattenToString());
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.array.config_trustedAccessibilityServices,
                new String[]{downloadedService.getComponentName().flattenToString()});

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        mA11yms.handleKeyGestureEvent(new KeyGestureEvent.Builder().setKeyGestureType(
                KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK).setAction(
                KeyGestureEvent.ACTION_GESTURE_COMPLETE).build());

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_SELECT_TO_SPEAK_KEY_GESTURES)
    public void handleKeyGestureEvent_activateSelectToSpeak_defaultNotInstalled() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        final AccessibilityServiceInfo installedService = mockAccessibilityServiceInfo(
                new ComponentName("package_a", "class_a"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ true);
        final AccessibilityServiceInfo defaultService = mockAccessibilityServiceInfo(
                new ComponentName("package_b", "class_b"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ true);
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        installedServices.add(installedService);
        userState.buildInstalledServicesMapLocked(installedServices);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultSelectToSpeakService,
                defaultService.getComponentName().flattenToString());
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.array.config_trustedAccessibilityServices,
                new String[]{defaultService.getComponentName().flattenToString()});

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        mA11yms.handleKeyGestureEvent(new KeyGestureEvent.Builder().setKeyGestureType(
                KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK).setAction(
                KeyGestureEvent.ACTION_GESTURE_COMPLETE).build());

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_SELECT_TO_SPEAK_KEY_GESTURES)
    public void handleKeyGestureEvent_activateSelectToSpeak_noDefault() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        final AccessibilityServiceInfo installedService = mockAccessibilityServiceInfo(
                new ComponentName("package_a", "class_a"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ true);
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        installedServices.add(installedService);
        userState.buildInstalledServicesMapLocked(installedServices);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.array.config_trustedAccessibilityServices,
                new String[]{installedService.getComponentName().flattenToString()});

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        mA11yms.handleKeyGestureEvent(new KeyGestureEvent.Builder().setKeyGestureType(
                KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK).setAction(
                KeyGestureEvent.ACTION_GESTURE_COMPLETE).build());

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        // Verify no dialog is launched
        verify(mTestableContext.getMockContext(), never())
                .sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void handleKeyGestureEvent_activateVoiceAccess_trustedService() {
        setupAccessibilityServiceConnection(FLAG_REQUEST_ACCESSIBILITY_BUTTON);
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        final AccessibilityServiceInfo trustedService = mockAccessibilityServiceInfo(
                new ComponentName("package_a", "class_a"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ true);
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        installedServices.add(trustedService);
        userState.buildInstalledServicesMapLocked(installedServices);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultVoiceAccessService,
                trustedService.getComponentName().flattenToString());
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.array.config_trustedAccessibilityServices,
                new String[]{trustedService.getComponentName().flattenToString()});

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_VOICE_ACCESS,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_V);

        // Send the expected broadcast for launching the system ui dialog
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG);
        assertThat(
                intentCaptor
                        .getValue()
                        .getIntExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, 0))
                .isEqualTo(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_VOICE_ACCESS);
    }

    @Test
    public void handleKeyGestureEvent_activateTalkBack_trustedService() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        final AccessibilityServiceInfo trustedService = mockAccessibilityServiceInfo(
                new ComponentName("package_a", "class_a"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ true);
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        installedServices.add(trustedService);
        userState.buildInstalledServicesMapLocked(installedServices);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultAccessibilityService,
                trustedService.getComponentName().flattenToString());
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.array.config_trustedAccessibilityServices,
                new String[]{trustedService.getComponentName().flattenToString()});

        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_T);

        // Send the expected broadcast for launching the system ui dialog
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG);
        assertThat(
                intentCaptor
                        .getValue()
                        .getIntExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, 0))
                .isEqualTo(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER);
    }

    @Test
    public void handleKeyGestureEvent_afterTalkBackEnabled_sendDismissDialog_trustedService() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final AccessibilityServiceInfo trustedService =
                mockAccessibilityServiceInfo(
                        new ComponentName("package_a", "class_a"),
                        /* isSystemApp= */ true,
                        /* isAlwaysOnService= */ true);
        final String targetName = trustedService.getComponentName().flattenToString();
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        installedServices.add(trustedService);
        userState.buildInstalledServicesMapLocked(installedServices);
        mTestableContext
                .getOrCreateTestableResources()
                .addOverride(R.string.config_defaultAccessibilityService, targetName);
        mTestableContext
                .getOrCreateTestableResources()
                .addOverride(
                        R.array.config_trustedAccessibilityServices, new String[]{targetName});
        // In production code, we enable shortcut in SysUi. For test here, we assume it already
        // enabled before the second-time pressing "Action + Alt + T".
        userState.updateShortcutTargetsLocked(Set.of(targetName), KEY_GESTURE);
        mTestableLooper.processAllMessages();
        assertThat(
                mA11yms.getAccessibilityShortcutTargets(
                        KEY_GESTURE, mA11yms.getCurrentUserIdLocked()))
                .containsExactly(targetName);

        // Simulate the second-time pressing "Action + Alt + T"
        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_T);

        // Send the expected broadcast for dismissing the system ui dialog
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_DISMISS_KEY_GESTURE_CONFIRM_DIALOG);
        assertThat(
                intentCaptor
                        .getValue()
                        .getIntExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, 0))
                .isEqualTo(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER);
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_SELECT_TO_SPEAK_KEY_GESTURES)
    public void handleKeyGestureEvent_activateSelectToSpeak_emptyDefault_doesNothing() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultSelectToSpeakService, "");

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_S);

        verify(mTestableContext.getMockContext(), never())
                .sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void handleKeyGestureEvent_toggleVoiceAccess_noDefault_doesNothing() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        // No resource for config_defaultVoiceAccessService

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_VOICE_ACCESS,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_V);

        verify(mTestableContext.getMockContext(), never())
                .sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void handleKeyGestureEvent_toggleVoiceAccess_emptyDefault_doesNothing() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultVoiceAccessService, "");

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_VOICE_ACCESS,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_V);

        verify(mTestableContext.getMockContext(), never())
                .sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void handleKeyGestureEvent_toggleScreenReader_noDefault_doesNothing() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);

        // No resource for config_defaultAccessibilityService

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_T);

        verify(mTestableContext.getMockContext(), never())
                .sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void handleKeyGestureEvent_toggleScreenReader_emptyDefault_doesNothing() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        mTestableContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultAccessibilityService, "");

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_T);

        verify(mTestableContext.getMockContext(), never())
                .sendBroadcastAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void handleKeyGestureEvent_toggleColorInversion() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_DISPLAY_COLOR_INVERSION,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_I);

        // Send the expected broadcast for launching the system ui dialog
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG);
        assertThat(
                intentCaptor
                        .getValue()
                        .getIntExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, 0))
                .isEqualTo(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_DISPLAY_COLOR_INVERSION);
    }

    @Test
    public void handleKeyGestureEvent_topRow_noAssignedFeature_sendBroadcastIntent() {
        assertThat(
                        ShortcutUtils.getShortcutTargetsFromSettings(
                                mTestableContext, TOP_ROW_KEY, mA11yms.getCurrentUserIdLocked()))
                .isEmpty();

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_TOP_ROW_ACCESSIBILITY_KEY,
                /* modifierState= */ 0,
                KeyEvent.KEYCODE_ACCESSIBILITY);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_ACCESSIBILITY_SHORTCUT_CHOOSER_DIALOG);
    }

    @Test
    public void handleKeyGestureEvent_topRow_oneAssignedFeature_noBroadcast() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final AccessibilityUserState userState = mA11yms.getCurrentUserState();
        clearShortcutType(TOP_ROW_KEY, userState.mUserId);
        setupShortcutTargetServices();
        userState.updateShortcutTargetsLocked(Set.of(TARGET_MAGNIFICATION), TOP_ROW_KEY);
        mTestableLooper.processAllMessages();
        assertThat(
                        mA11yms.getAccessibilityShortcutTargets(
                                        TOP_ROW_KEY, mA11yms.getCurrentUserIdLocked())
                                .size())
                .isEqualTo(1);

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_TOP_ROW_ACCESSIBILITY_KEY,
                /* modifierState= */ 0,
                KeyEvent.KEYCODE_ACCESSIBILITY);

        verify(mTestableContext.getMockContext(), never()).sendBroadcastAsUser(any(), any());
        verify(mInputFilter, timeout(100)).notifyMagnificationShortcutTriggered(anyInt());
    }

    @Test
    public void handleKeyGestureEvent_topRow_twoAssignedFeature_sendBroadcastIntent() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        final AccessibilityUserState userState = mA11yms.getCurrentUserState();
        setupShortcutTargetServices(userState);
        userState.updateShortcutTargetsLocked(
                Set.of(TARGET_ALWAYS_ON_A11Y_SERVICE.flattenToString(), TARGET_MAGNIFICATION),
                TOP_ROW_KEY);
        mTestableLooper.processAllMessages();
        assertThat(
                        mA11yms.getAccessibilityShortcutTargets(
                                        TOP_ROW_KEY, mA11yms.getCurrentUserIdLocked())
                                .size())
                .isEqualTo(2);

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_TOP_ROW_ACCESSIBILITY_KEY,
                /* modifierState= */ 0,
                KeyEvent.KEYCODE_ACCESSIBILITY);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_ACCESSIBILITY_SHORTCUT_CHOOSER_DIALOG);
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_KEYBOARD_A11Y_CONFIRMATION_DIALOGS)
    public void handleKeyGestureEvent_toggleBounceKeys() {
        assumeTrue(enableKeyboardA11yConfirmationDialogs());
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_BOUNCE_KEYS,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_3);

        // Send the expected broadcast for launching the system ui dialog
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG);
        assertThat(
                intentCaptor
                        .getValue()
                        .getIntExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, 0))
                .isEqualTo(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_BOUNCE_KEYS);
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_KEYBOARD_A11Y_CONFIRMATION_DIALOGS)
    public void handleKeyGestureEvent_toggleMouseKeys() {
        assumeTrue(enableKeyboardA11yConfirmationDialogs());
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MOUSE_KEYS,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_4);

        // Send the expected broadcast for launching the system ui dialog
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG);
        assertThat(
                intentCaptor
                        .getValue()
                        .getIntExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, 0))
                .isEqualTo(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MOUSE_KEYS);
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_KEYBOARD_A11Y_CONFIRMATION_DIALOGS)
    public void handleKeyGestureEvent_toggleStickyKeys() {
        assumeTrue(enableKeyboardA11yConfirmationDialogs());
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_STICKY_KEYS,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_5);

        // Send the expected broadcast for launching the system ui dialog
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG);
        assertThat(
                intentCaptor
                        .getValue()
                        .getIntExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, 0))
                .isEqualTo(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_STICKY_KEYS);
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_KEYBOARD_A11Y_CONFIRMATION_DIALOGS)
    public void handleKeyGestureEvent_toggleSlowKeys() {
        assumeTrue(enableKeyboardA11yConfirmationDialogs());
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        assertThat(ShortcutUtils.getShortcutTargetsFromSettings(mTestableContext, KEY_GESTURE,
                mA11yms.getCurrentUserIdLocked())).isEmpty();

        sendKeyGestureEventComplete(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SLOW_KEYS,
                KeyEvent.META_META_ON | KeyEvent.META_ALT_ON,
                KeyEvent.KEYCODE_6);

        // Send the expected broadcast for launching the system ui dialog
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mTestableContext.getMockContext())
                .sendBroadcastAsUser(intentCaptor.capture(), eq(UserHandle.SYSTEM));
        assertThat(intentCaptor.getValue().getAction())
                .isEqualTo(ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG);
        assertThat(
                intentCaptor
                        .getValue()
                        .getIntExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, 0))
                .isEqualTo(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SLOW_KEYS);
    }

    @Test
    public void displayListReturnsDisplays_containsAddedDisplays() {
        mTestDisplayManagerWrapper.mDisplays = createFakeDisplayList(
                Display.TYPE_INTERNAL,
                Display.TYPE_EXTERNAL,
                Display.TYPE_WIFI,
                Display.TYPE_OVERLAY,
                Display.TYPE_VIRTUAL
        );
        List<Integer> expectedDisplayIds = mTestDisplayManagerWrapper.mDisplays.stream()
                .map(Display::getDisplayId)
                .toList();

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            // In #setUp() we already have TYPE_INTERNAL and TYPE_EXTERNAL. Call the rest.
            for (int i = 2; i < mTestDisplayManagerWrapper.mDisplays.size(); i++) {
                mTestDisplayManagerWrapper.mRegisteredListener.onDisplayAdded(
                        mTestDisplayManagerWrapper.mDisplays.get(i).getDisplayId());
            }
        });

        List<Display> displays = mA11yms.getValidDisplayList();
        assertThat(displays).hasSize(5);
        assertThat(displays)
                .comparingElementsUsing(
                        Correspondence.transforming(Display::getDisplayId, "has display ID of"))
                .containsExactlyElementsIn(expectedDisplayIds);
    }

    @Test
    public void displayListReturnsDisplays_excludesVirtualPrivate() {
        DisplayManager dm = mTestableContext.getSystemService(DisplayManager.class);
        assumeTrue("Skipping test on multi-display target", dm.getDisplays().length <= 1);
        // Add a private virtual display whose uid is different from systemui.
        final List<Display> displays = createFakeDisplayList(Display.TYPE_INTERNAL,
                Display.TYPE_EXTERNAL);
        displays.add(createFakeVirtualPrivateDisplay(/* displayId= */ 2, FAKE_SYSTEMUI_UID + 100));
        mTestDisplayManagerWrapper.mDisplays = displays;
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            mTestDisplayManagerWrapper.mRegisteredListener.onDisplayAdded(2);
        });

        List<Display> validDisplays = mA11yms.getValidDisplayList();
        assertThat(validDisplays).hasSize(2);
        assertThat(validDisplays)
                .comparingElementsUsing(
                        Correspondence.transforming(Display::getType, "has a type of"))
                .doesNotContain(Display.TYPE_VIRTUAL);
    }

    @Test
    public void displayListReturnsDisplays_includesVirtualSystemUIPrivate() {
        DisplayManager dm = mTestableContext.getSystemService(DisplayManager.class);
        assumeTrue("Skipping test on multi-display target", dm.getDisplays().length <= 1);
        // Add a private virtual display whose uid is systemui.
        final List<Display> displays = createFakeDisplayList(Display.TYPE_INTERNAL,
                Display.TYPE_EXTERNAL);
        displays.add(createFakeVirtualPrivateDisplay(/* displayId= */ 2, FAKE_SYSTEMUI_UID));
        mTestDisplayManagerWrapper.mDisplays = displays;
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            mTestDisplayManagerWrapper.mRegisteredListener.onDisplayAdded(2);
        });

        List<Display> validDisplays = mA11yms.getValidDisplayList();
        assertThat(validDisplays).hasSize(3);
        assertThat(validDisplays)
                .comparingElementsUsing(
                        Correspondence.transforming(Display::getType, "has a type of"))
                .contains(Display.TYPE_VIRTUAL);
    }

    @Test
    @EnableFlags(Flags.FLAG_MANAGER_LIFECYCLE_USER_CHANGE)
    public void getAccessibilityShortcutTargets_userCurrent_getsCurrentTargets() {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        mFakePermissionEnforcer.grant(Manifest.permission.QUERY_ADMIN_POLICY);
        final String setting_a = "Foo";
        final String setting_b = "Bar";
        List<Integer> users = List.of(0, 1);
        mockUserStateWithInstalledShortcuts(0, List.of(setting_a), users);
        mockUserStateWithInstalledShortcuts(1, List.of(setting_b), users);
        clearAllShortcuts(0);
        clearAllShortcuts(1);

        mA11yms.enableShortcutsForTargets(true, SOFTWARE, List.of(setting_a), 0);
        mA11yms.enableShortcutsForTargets(true, SOFTWARE, List.of(setting_b), 1);
        mA11yms.mCurrentUserId = 1;
        mTestableLooper.processAllMessages();

        assertThat(mA11yms.getAccessibilityShortcutTargets(SOFTWARE, UserHandle.USER_CURRENT))
                .containsExactly(setting_b);
    }

    @Test
    @EnableFlags(FLAG_ENABLE_TRUSTED_ACCESSIBILITY_SERVICE_API)
    public void enableTrustedAccessibilityService_meetsAllRequirements_enablesService() {
        final AccessibilityServiceInfo info = getServiceInfoForEnableTrustedServiceTest(
                /*preinstalled=*/ true, /*onAllowlist=*/ true, /*samePackage=*/ true);
        // Do not actually start and bind the AccessibilityService
        mTestableContext.mIgnoreBindService = true;

        final boolean result = mA11yms.enableTrustedAccessibilityService(
                info.getComponentName(), mA11yms.mCurrentUserId);

        assertThat(result).isTrue();
        final Set<String> enabledServices =
                readStringsFromSetting(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        assertThat(enabledServices).containsExactly(info.getComponentName().flattenToString());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_TRUSTED_ACCESSIBILITY_SERVICE_API)
    public void enableTrustedAccessibilityService_notPreinstalled_doesNotEnableService() {
        final AccessibilityServiceInfo info = getServiceInfoForEnableTrustedServiceTest(
                /*preinstalled=*/ false, /*onAllowlist=*/ true, /*samePackage=*/ true);

        final boolean result = mA11yms.enableTrustedAccessibilityService(
                info.getComponentName(), mA11yms.mCurrentUserId);

        assertThat(result).isFalse();
        final Set<String> enabledServices =
                readStringsFromSetting(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        assertThat(enabledServices).isEmpty();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_TRUSTED_ACCESSIBILITY_SERVICE_API)
    public void enableTrustedAccessibilityService_notAllowlisted_doesNotEnableService() {
        final AccessibilityServiceInfo info = getServiceInfoForEnableTrustedServiceTest(
                /*preinstalled=*/ true, /*onAllowlist=*/ false, /*samePackage=*/ true);

        final boolean result = mA11yms.enableTrustedAccessibilityService(
                info.getComponentName(), mA11yms.mCurrentUserId);

        assertThat(result).isFalse();
        final Set<String> enabledServices =
                readStringsFromSetting(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        assertThat(enabledServices).isEmpty();
    }

    @Test
    @EnableFlags(FLAG_ENABLE_TRUSTED_ACCESSIBILITY_SERVICE_API)
    public void enableTrustedAccessibilityService_notSamePackage_doesNotEnableService() {
        final AccessibilityServiceInfo info = getServiceInfoForEnableTrustedServiceTest(
                /*preinstalled=*/ true, /*onAllowlist=*/ true, /*samePackage=*/ false);

        final boolean result = mA11yms.enableTrustedAccessibilityService(
                info.getComponentName(), mA11yms.mCurrentUserId);

        assertThat(result).isFalse();
        final Set<String> enabledServices =
                readStringsFromSetting(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        assertThat(enabledServices).isEmpty();
    }

    @Test
    public void testApmOff_clearsRestrictionAndDoesNotChangeUserState() {
        AccessibilityManagerService spyAms = spy(mA11yms);
        doNothing().when(spyAms).onUserStateChangedLocked(any(AccessibilityUserState.class));

        List<AdvancedProtectionFeature> features = new ArrayList<>();
        features.add(new AdvancedProtectionFeature(
                FEATURE_ID_RESTRICT_NON_TOOL_A11Y_SERVICES, false,
                AdvancedProtectionFeature.PROVISIONING_MODE_PROVISIONED_BY_DEFAULT));
        spyAms.handleAdvancedProtectionModeStateChanged(features);

        verify(mDevicePolicyManager).clearUserRestrictionGlobally(
                eq(ADVANCED_PROTECTION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_NON_TOOL_ACCESSIBILITY_SERVICE)
        );
        verify(spyAms, never()).onUserStateChangedLocked(any(AccessibilityUserState.class));
    }

    @Test
    public void testApmOn_addsRestrictionAndChangesUserState() {
        AccessibilityManagerService spyAms = spy(mA11yms);
        doNothing().when(spyAms).onUserStateChangedLocked(any(AccessibilityUserState.class));

        List<AdvancedProtectionFeature> features = new ArrayList<>();
        features.add(new AdvancedProtectionFeature(
                FEATURE_ID_RESTRICT_NON_TOOL_A11Y_SERVICES, true,
                AdvancedProtectionFeature.PROVISIONING_MODE_PROVISIONED_BY_DEFAULT));
        spyAms.handleAdvancedProtectionModeStateChanged(features);
        flushBackgroundThread();
        mTestableLooper.processAllMessages();

        verify(mDevicePolicyManager).addUserRestrictionGlobally(
                eq(ADVANCED_PROTECTION_SYSTEM_ENTITY),
                eq(UserManager.DISALLOW_NON_TOOL_ACCESSIBILITY_SERVICE)
        );
        verify(spyAms).onUserStateChangedLocked(any(AccessibilityUserState.class));
    }


    @Test
    public void testGetPermittedA11yServices_noPolicy_apmOn_returnPackageWithAllToolService() {
        final int userId = mA11yms.mCurrentUserId;
        setupApmUserRestriction(userId, true);

        List<AccessibilityServiceInfo> installedServices = new ArrayList<>();
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.system.tool", "ST"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.system.nontool", "SNT"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ false, /* isTool= */ false));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.user.tool", "UT"),
                /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.user.test", "testS1tool"),
                /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(
                mockAccessibilityServiceInfo(new ComponentName("com.user.test", "testS2nonTool"),
                        /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */
                        false));
        setUpMockInstalledServices(installedServices);

        Set<String> permitted = mA11yms.getPermittedAccessibilityServicePackages(null, userId);

        assertThat(permitted).containsExactly("com.system.tool", "com.user.tool");
    }

    @Test
    public void testGetPermittedA11yServices_withPolicy_apmOn_adminOverridesApm() {
        final int userId = mA11yms.mCurrentUserId;
        setupApmUserRestriction(userId, true);
        List<String> adminPermittedServices = Arrays.asList(
                "com.system.tool", "com.user.tool", "com.user.test"
        );

        List<AccessibilityServiceInfo> installedServices = new ArrayList<>();
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.system.tool", "ST"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.system.nontool", "SNT"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ false, /* isTool= */ false));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.user.tool", "UT"),
                /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.user.test", "testS1tool"),
                /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(
                mockAccessibilityServiceInfo(new ComponentName("com.user.test", "testS2nonTool"),
                        /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */
                        false));
        setUpMockInstalledServices(installedServices);

        Set<String> permitted = mA11yms.getPermittedAccessibilityServicePackages(
                adminPermittedServices, userId);

        // Expected: Admin policy overrides APM. APM logic is skipped, legacy logic applies.
        // Legacy logic keeps the admin allowlist AND appends any installed system apps.
        assertThat(permitted).containsExactly("com.system.tool", "com.user.tool", "com.user.test",
                "com.system.nontool");
    }

    @Test
    public void testGetPermittedA11yServices_noPolicy_apmOff_returnNull() {
        final int userId = mA11yms.mCurrentUserId;
        setupApmUserRestriction(userId, false);

        List<AccessibilityServiceInfo> installedServices = new ArrayList<>();
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.system.tool", "ST"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.system.nontool", "SNT"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ false, /* isTool= */ false));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.user.tool", "UT"),
                /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.user.test", "testS1tool"),
                /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(
                mockAccessibilityServiceInfo(new ComponentName("com.user.test", "testS2nonTool"),
                        /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */
                        false));
        setUpMockInstalledServices(installedServices);

        Set<String> permitted = mA11yms.getPermittedAccessibilityServicePackages(null, userId);

        assertThat(permitted).isNull();
    }

    @Test
    public void testGetPermittedA11yServices_withPolicy_apmOff_returnAdminAllowedWithSystemApp() {
        final int userId = mA11yms.mCurrentUserId;
        setupApmUserRestriction(userId, false);
        List<String> adminPermittedServices = Arrays.asList(
                "com.system.tool", "com.user.tool", "com.user.test"
        );

        List<AccessibilityServiceInfo> installedServices = new ArrayList<>();
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.system.tool", "ST"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.system.nontool", "SNT"),
                /* isSystemApp= */ true, /* isAlwaysOnService= */ false, /* isTool= */ false));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.user.tool", "UT"),
                /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(mockAccessibilityServiceInfo(
                new ComponentName("com.user.test", "testS1tool"),
                /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */ true));
        installedServices.add(
                mockAccessibilityServiceInfo(new ComponentName("com.user.test", "testS2nonTool"),
                        /* isSystemApp= */ false, /* isAlwaysOnService= */ false, /* isTool= */
                        false));
        setUpMockInstalledServices(installedServices);

        Set<String> permitted = mA11yms.getPermittedAccessibilityServicePackages(
                adminPermittedServices, userId);

        assertThat(permitted).containsExactly("com.system.tool", "com.user.tool", "com.user.test",
                "com.system.nontool");
    }

    @Test
    public void getA11yFeatureRestrictedCounts_calculatesStatsCorrectly() {
        mTestableContext.mIgnoreBindService = true;
        final int userId = mA11yms.mCurrentUserId;

        // 1. Setup Installed Services
        ComponentName toolComp = new ComponentName("com.pkg.tool", "ToolService");
        AccessibilityServiceInfo toolInfo = mockAccessibilityServiceInfo(toolComp, true, false,
                true);

        ComponentName nonToolComp = new ComponentName("com.pkg.nontool", "NonToolService");
        AccessibilityServiceInfo nonToolInfo = mockAccessibilityServiceInfo(
                nonToolComp, true, false, false);

        ComponentName nonToolShortcutComp = new ComponentName(
                "com.pkg.nontool2", "NonToolShortcutService");
        AccessibilityServiceInfo nonToolShortcutInfo = mockAccessibilityServiceInfo(
                nonToolShortcutComp, true, false, false);

        List<AccessibilityServiceInfo> installed = new ArrayList<>();
        installed.add(toolInfo);
        installed.add(nonToolInfo);
        installed.add(nonToolShortcutInfo);

        // 2. Enable Services in UserState and Settings
        mockUserStateWithInstalledShortcuts(userId, List.of(
                        toolComp.flattenToString(),
                        nonToolComp.flattenToString(),
                        nonToolShortcutComp.flattenToString(),
                        MAGNIFICATION_COMPONENT_NAME.flattenToString()),
                List.of(userId));
        AccessibilityUserState spyUserState = mA11yms.getUserStateLocked(userId);
        spyUserState.buildInstalledServicesMapLocked(installed);

        spyUserState.mEnabledServices.clear();
        spyUserState.mEnabledServices.add(toolComp);
        spyUserState.mEnabledServices.add(nonToolComp);
        writeStringsToSetting(Set.of(toolComp.flattenToString(),
                        nonToolComp.flattenToString()),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);

        spyUserState.updateShortcutTargetsLocked(Set.of(
                toolComp.flattenToString(),
                nonToolShortcutComp.flattenToString(),
                MAGNIFICATION_COMPONENT_NAME.flattenToString()), HARDWARE);
        writeStringsToSetting(Set.of(
                        toolComp.flattenToString(),
                        nonToolShortcutComp.flattenToString(),
                        MAGNIFICATION_COMPONENT_NAME.flattenToString()),
                ShortcutUtils.convertToKey(HARDWARE));

        doReturn(true).when(spyUserState).isAccessibilityFeaturePermittedLocked(
                eq(toolComp.flattenToString()), any());
        doReturn(true).when(spyUserState).isAccessibilityFeaturePermittedLocked(
                eq(MAGNIFICATION_COMPONENT_NAME.flattenToString()), any());
        doReturn(false).when(spyUserState).isAccessibilityFeaturePermittedLocked(
                eq(nonToolShortcutComp.flattenToString()), any());

        // 3. Mock DPM to return null so we calculate AAPM-specific restricted counts.
        // (If DPM returned a list, AAPM would be ignored).
        when(mDevicePolicyManager.getPermittedAccessibilityServices(anyInt()))
                .thenReturn(null);

        // 4. Verify Stats (calculate counts as if APM were enabled)
        AccessibilityFeatureRestrictedCounts counts =
                mA11yms.getA11yFeatureRestrictedCounts(userId);

        assertThat(counts.disabledServices()).isEqualTo(1);
        assertThat(counts.removedShortcuts()).isEqualTo(1);
    }

    @Test
    public void getA11yFeatureRestrictedCounts_apmOff_returnsZero() {
        // 1. Mock DPM to allow nothing (shouldn't matter if APM is off)
        when(mDevicePolicyManager.getPermittedAccessibilityServices(anyInt()))
                .thenReturn(new ArrayList<>());
        final int userId = mA11yms.getCurrentUserIdLocked();

        // 2. Trigger APM (ensure it's off)
        List<AdvancedProtectionFeature> features = new ArrayList<>();
        features.add(new AdvancedProtectionFeature(
                FEATURE_ID_RESTRICT_NON_TOOL_A11Y_SERVICES, false,
                AdvancedProtectionFeature.PROVISIONING_MODE_PROVISIONED_BY_DEFAULT));
        mA11yms.handleAdvancedProtectionModeStateChanged(features);

        // 3. Verify Stats
        AccessibilityFeatureRestrictedCounts counts =
                mA11yms.getA11yFeatureRestrictedCounts(userId);

        assertThat(counts.disabledServices()).isEqualTo(0);
        assertThat(counts.removedShortcuts()).isEqualTo(0);
    }

    @Test
    public void testRestoreLegacyDisplayMagnificationNavBarIfNeededLocked_addsMagnification() {
        final AccessibilityUserState userState = mA11yms.getCurrentUserState();
        userState.updateShortcutTargetsLocked(Set.of(), SOFTWARE);
        putShortcutSettingForUser(SOFTWARE, "", userState.mUserId);

        Intent intent = new Intent(Intent.ACTION_SETTING_RESTORED)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                .putExtra(Intent.EXTRA_SETTING_NAME,
                        Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_NAVBAR_ENABLED)
                .putExtra(Intent.EXTRA_SETTING_NEW_VALUE, "1")
                .putExtra(Intent.EXTRA_SETTING_RESTORED_FROM_SDK_INT, Build.VERSION_CODES.P);
        sendBroadcastToAccessibilityManagerService(intent, userState.mUserId);
        mTestableLooper.processAllMessages();

        assertThat(userState.getShortcutTargetsLocked(SOFTWARE)).contains(
                MAGNIFICATION_CONTROLLER_NAME);
        assertThat(Settings.Secure.getStringForUser(
                mTestableContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_BUTTON_TARGETS,
                userState.mUserId)).isEqualTo(MAGNIFICATION_CONTROLLER_NAME);
    }

    private AccessibilityServiceInfo getServiceInfoForEnableTrustedServiceTest(
            boolean preinstalled, boolean onAllowlist, boolean samePackage) {
        final AccessibilityServiceInfo info = mockAccessibilityServiceInfo(
                new ComponentName("package", "class"),
                /* isSystemApp= */ preinstalled);
        if (onAllowlist) {
            mTestableContext.getOrCreateTestableResources().addOverride(
                    R.array.config_trustedAccessibilityServices,
                    new String[]{info.getComponentName().flattenToString()});
        }
        when(mMockSecurityPolicy.isValidPackageForUid(
                eq(info.getComponentName().getPackageName()), anyInt()))
                .thenReturn(samePackage);
        final AccessibilityUserState userState = mA11yms.getCurrentUserState();
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        installedServices.add(info);
        userState.buildInstalledServicesMapLocked(installedServices);
        return info;
    }

    private Set<String> readStringsFromSetting(String setting) {
        final Set<String> result = new ArraySet<>();
        mA11yms.readColonDelimitedSettingToSet(
                setting, mA11yms.getCurrentUserIdLocked(), str -> str, result);
        return result;
    }

    private void writeStringsToSetting(Set<String> strings, String setting) {
        mA11yms.persistColonDelimitedSetToSettingLocked(
                setting, mA11yms.getCurrentUserIdLocked(), strings, str -> str);
    }

    private void broadcastSettingRestored(String setting, String newValue, @UserIdInt int userId) {
        Intent intent = new Intent(Intent.ACTION_SETTING_RESTORED)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                .putExtra(Intent.EXTRA_SETTING_NAME, setting)
                .putExtra(Intent.EXTRA_SETTING_NEW_VALUE, newValue);
        sendBroadcastToAccessibilityManagerService(intent, userId);
        mTestableLooper.processAllMessages();
    }

    private void broadcastSettingRestored(String setting, String newValue,
            int restoredFromSdk, @UserIdInt int userId) {
        Intent intent = new Intent(Intent.ACTION_SETTING_RESTORED)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                .putExtra(Intent.EXTRA_SETTING_NAME, setting)
                .putExtra(Intent.EXTRA_SETTING_NEW_VALUE, newValue)
                .putExtra(Intent.EXTRA_SETTING_RESTORED_FROM_SDK_INT, restoredFromSdk);
        sendBroadcastToAccessibilityManagerService(intent, userId);
        mTestableLooper.processAllMessages();
    }

    private void sendKeyGestureEventComplete(int gestureType, int modifierState, int keyCode) {
        mA11yms.handleKeyGestureEvent(
                new KeyGestureEvent.Builder()
                        .setKeyGestureType(gestureType)
                        .setModifierState(modifierState)
                        .setKeycodes(new int[]{keyCode})
                        .setAction(KeyGestureEvent.ACTION_GESTURE_COMPLETE)
                        .build());
    }

    private static AccessibilityServiceInfo mockAccessibilityServiceInfo(
            ComponentName componentName) {
        return mockAccessibilityServiceInfo(
                componentName, /* isSystemApp= */ false, /* isAlwaysOnService=*/ false);
    }

    private static AccessibilityServiceInfo mockAccessibilityServiceInfo(
            ComponentName componentName, boolean isSystemApp) {
        return mockAccessibilityServiceInfo(
                componentName, isSystemApp, /* isAlwaysOnService=*/ false);
    }

    private static AccessibilityServiceInfo mockAccessibilityServiceInfo(
            ComponentName componentName,
            boolean isSystemApp, boolean isAlwaysOnService) {
        return mockAccessibilityServiceInfo(componentName, isSystemApp,
                isAlwaysOnService, /*isTool*/ false);
    }

    private static AccessibilityServiceInfo mockAccessibilityServiceInfo(
            ComponentName componentName,
            boolean isSystemApp, boolean isAlwaysOnService, boolean isTool) {
        AccessibilityServiceInfo accessibilityServiceInfo =
                spy(new AccessibilityServiceInfo());
        accessibilityServiceInfo.setComponentName(componentName);
        ResolveInfo mockResolveInfo = mock(ResolveInfo.class);
        when(accessibilityServiceInfo.getResolveInfo()).thenReturn(mockResolveInfo);
        mockResolveInfo.serviceInfo = mock(ServiceInfo.class);
        mockResolveInfo.serviceInfo.applicationInfo = mock(ApplicationInfo.class);
        mockResolveInfo.serviceInfo.packageName = componentName.getPackageName();
        mockResolveInfo.serviceInfo.name = componentName.getClassName();
        when(mockResolveInfo.serviceInfo.applicationInfo.isSystemApp()).thenReturn(isSystemApp);
        if (isSystemApp) {
            mockResolveInfo.serviceInfo.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM;
        }
        doReturn(isTool).when(accessibilityServiceInfo).isAccessibilityTool();
        mockResolveInfo.serviceInfo.applicationInfo.targetSdkVersion =
                Build.VERSION_CODES.R;
        if (isAlwaysOnService) {
            accessibilityServiceInfo.flags |=
                    FLAG_REQUEST_ACCESSIBILITY_BUTTON;
        }
        return accessibilityServiceInfo;
    }

    private void setUpMockInstalledServices(List<AccessibilityServiceInfo> installedServices) {
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        userState.buildInstalledServicesMapLocked(installedServices);
    }

    private void setupApmUserRestriction(int userId, boolean enabled) {
        when(mMockUserManagerInternal.hasUserRestriction(
                eq(UserManager.DISALLOW_NON_TOOL_ACCESSIBILITY_SERVICE),
                eq(userId))).thenReturn(enabled);
    }

    // Single package intents can trigger multiple PackageMonitor callbacks.
    // Collect the state of the lock in a set, since tests only care if calls
    // were all locked or all unlocked.
    private AtomicReference<Set<Boolean>> collectLockStateWhilePackageScanning() {
        final AtomicReference<Set<Boolean>> lockState =
                new AtomicReference<>(new HashSet<Boolean>());
        doAnswer((Answer<XmlResourceParser>) invocation -> {
            lockState.updateAndGet(set -> {
                set.add(mA11yms.unsafeIsLockHeld());
                return set;
            });
            return null;
        }).when(mMockResolveInfo.serviceInfo).loadXmlMetaData(any(), any());
        return lockState;
    }

    private void assertSentSysUiDialogIntentWithExpectedParameters(Context mockContext,
            @UserShortcutType int shortcutType) {
        verify(mockContext).sendBroadcastAsUser(mIntentArgumentCaptor.capture(),
                any(UserHandle.class));
        assertThat(mIntentArgumentCaptor.getValue().getIntExtra(
                ShortcutChooserDialogConstants.SHORTCUT_TYPE, -1)).isEqualTo(shortcutType);
        assertThat(mIntentArgumentCaptor.getValue().getAction()).isEqualTo(
                ShortcutChooserDialogConstants.LAUNCH_SHORTCUT_CHOOSER_DIALOG_ACTION);
    }

    private void assertStartActivityWithExpectedParameters(Context mockContext,
            @UserShortcutType int shortcutType, String className) {
        verify(mockContext).startActivityAsUser(mIntentArgumentCaptor.capture(),
                any(Bundle.class), any(UserHandle.class));
        assertThat(mIntentArgumentCaptor.getValue().getIntExtra(
                EXTRA_TYPE_TO_CHOOSE, -1)).isEqualTo(shortcutType);
        assertThat(mIntentArgumentCaptor.getValue().getComponent().getClassName())
                .isEqualTo(className);
    }

    private void setupShortcutTargetServices() {
        setupShortcutTargetServices(mA11yms.getCurrentUserState());
    }

    private void setupShortcutTargetServices(AccessibilityUserState userState) {
        AccessibilityServiceInfo alwaysOnServiceInfo = mockAccessibilityServiceInfo(
                TARGET_ALWAYS_ON_A11Y_SERVICE,
                /* isSystemApp= */ false,
                /* isAlwaysOnService= */ true);
        when(alwaysOnServiceInfo.getTileServiceName())
                .thenReturn(TARGET_ALWAYS_ON_A11Y_SERVICE_TILE_CLASS);
        AccessibilityServiceInfo standardServiceInfo = mockAccessibilityServiceInfo(
                TARGET_STANDARD_A11Y_SERVICE,
                /* isSystemApp= */ false,
                /* isAlwaysOnService= */ false);
        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        installedServices.addAll(
                List.of(alwaysOnServiceInfo, standardServiceInfo));
        userState.buildInstalledServicesMapLocked(installedServices);
        ComponentName alwaysOnA11yServiceTile =
                new ComponentName(TARGET_ALWAYS_ON_A11Y_SERVICE.getPackageName(),
                        alwaysOnServiceInfo.getTileServiceName());
        TileServiceUtil.setupPackageManagerForValidTileService(
                mMockPackageManagerInternal,
                userState.mUserId,
                alwaysOnA11yServiceTile
        );
        userState.updateTileServiceMapForAccessibilityServiceLocked(
                Set.of(alwaysOnA11yServiceTile)
        );
    }

    private void sendBroadcastToAccessibilityManagerService(Intent intent, @UserIdInt int userId) {
        if (!mTestableContext.getBroadcastReceivers().containsKey(intent.getAction())) {
            return;
        }
        mTestableContext.getBroadcastReceivers().get(intent.getAction()).forEach(
                broadcastReceiver -> {
                    BroadcastReceiver.PendingResult result = mock(
                            BroadcastReceiver.PendingResult.class);
                    try {
                        FieldSetter.setField(result,
                                BroadcastReceiver.PendingResult.class.getDeclaredField(
                                        "mSendingUser"), userId);
                    } catch (NoSuchFieldException e) {
                        // do nothing
                    }
                    broadcastReceiver.setPendingResult(result);
                    broadcastReceiver.onReceive(mTestableContext, intent);
                });
    }

    private static List<Display> createFakeDisplayList(int... types) {
        final ArrayList<Display> displays = new ArrayList<>();
        for (int i = 0; i < types.length; i++) {
            final DisplayInfo info = new DisplayInfo();
            info.type = types[i];
            final Display display = new Display(DisplayManagerGlobal.getInstance(),
                    i, info, DisplayAdjustments.DEFAULT_DISPLAY_ADJUSTMENTS);
            displays.add(display);
        }
        return displays;
    }

    private static Display createFakeVirtualPrivateDisplay(int displayId, int uid) {
        final DisplayInfo info = new DisplayInfo();
        info.type = Display.TYPE_VIRTUAL;
        info.flags |= Display.FLAG_PRIVATE;
        info.ownerUid = uid;
        return new Display(DisplayManagerGlobal.getInstance(),
                displayId, info, DisplayAdjustments.DEFAULT_DISPLAY_ADJUSTMENTS);
    }

    private static class A11yTestableContext extends TestableContext {

        private final Context mMockContext;
        private final Map<String, List<BroadcastReceiver>> mBroadcastReceivers = new ArrayMap<>();
        private ArrayMap<Integer, Context> mMockUserContexts = new ArrayMap<>();
        private boolean mIgnoreBindService = false;
        private List<ServiceConnection> mUnboundServices = new ArrayList<>();

        A11yTestableContext(Context base) {
            super(base);
            mMockContext = mock(Context.class);

        }

        @Override
        public void unbindService(ServiceConnection conn) {
            mUnboundServices.add(conn);
            if (!mIgnoreBindService) {
                super.unbindService(conn);
            }
        }

        List<ServiceConnection> getUnboundServices() {
            return mUnboundServices;
        }

        @Override
        public void startActivityAsUser(Intent intent, Bundle options, UserHandle user) {
            mMockContext.startActivityAsUser(intent, options, user);
        }

        @Override
        public void sendBroadcastAsUser(Intent intent, UserHandle user) {
            mMockContext.sendBroadcastAsUser(intent, user);
        }

        @Override
        public boolean bindServiceAsUser(Intent service, ServiceConnection conn, int flags,
                UserHandle user) {
            if (mIgnoreBindService) {
                return true;
            }
            return super.bindServiceAsUser(service, conn, flags, user);
        }

        @Override
        public Intent registerReceiverAsUser(BroadcastReceiver receiver, UserHandle user,
                IntentFilter filter, String broadcastPermission, Handler scheduler) {
            trackReceiver(receiver, filter);
            return null;
        }

        @Override
        public Intent registerReceiverAsUser(BroadcastReceiver receiver, UserHandle user,
                IntentFilter filter, String broadcastPermission, Handler scheduler, int flags) {
            trackReceiver(receiver, filter);
            return null;
        }

        @Override
        public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter) {
            trackReceiver(receiver, filter);
            return null;
        }

        @Override
        public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter,
                String broadcastPermission, Handler scheduler) {
            trackReceiver(receiver, filter);
            return null;
        }

        @Override
        public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter, int flags) {
            trackReceiver(receiver, filter);
            return null;
        }

        @Override
        public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter,
                String broadcastPermission, Handler scheduler, int flags) {
            trackReceiver(receiver, filter);
            return null;
        }

        @Override
        public void unregisterReceiver(BroadcastReceiver receiver) {
            mBroadcastReceivers.values().forEach(list -> list.remove(receiver));
        }

        private void trackReceiver(BroadcastReceiver receiver, IntentFilter filter) {
            Iterator<String> actions = filter.actionsIterator();
            if (actions != null) {
                while (actions.hasNext()) {
                    String action = actions.next();
                    List<BroadcastReceiver> actionReceivers =
                            mBroadcastReceivers.getOrDefault(action, new ArrayList<>());
                    actionReceivers.add(receiver);
                    mBroadcastReceivers.put(action, actionReceivers);
                }
            }
        }

        Context getMockContext() {
            return mMockContext;
        }

        @Override
        @NonNull
        public Context createContextAsUser(UserHandle user, int flags) {
            if (mMockUserContexts.containsKey(user.getIdentifier())) {
                return mMockUserContexts.get(user.getIdentifier());
            }
            return super.createContextAsUser(user, flags);
        }

        Map<String, List<BroadcastReceiver>> getBroadcastReceivers() {
            return mBroadcastReceivers;
        }
    }

    private void putShortcutSettingForUser(@UserShortcutType int shortcutType,
            String shortcutValue, int userId) {
        Settings.Secure.putStringForUser(
                mTestableContext.getContentResolver(),
                ShortcutUtils.convertToKey(shortcutType),
                shortcutValue,
                userId);
    }

    private void assertShortcutUserStateAndSetting(AccessibilityUserState userState,
            @UserShortcutType int shortcutType, Set<String> value) {
        assertThat(userState.getShortcutTargetsLocked(shortcutType))
                .containsExactlyElementsIn(value);
        Set<String> setting = readStringsFromSetting(ShortcutUtils.convertToKey(shortcutType));
        assertThat(setting).containsExactlyElementsIn(value);
    }

    private void clearAllShortcuts(int userId) {
        for (int type : USER_SHORTCUT_TYPES) {
            clearShortcutType(type, userId);
        }
    }

    private void clearShortcutType(int shortcutType, int userId) {
        mA11yms.enableShortcutsForTargets(false,
                shortcutType,
                mA11yms.getAccessibilityShortcutTargets(shortcutType, userId),
                userId);
    }

    private void mockUserStateWithInstalledShortcuts(int userId, List<String> targets,
            List<Integer> users) {
        AccessibilityUserState userState = spy(mA11yms.getUserStateLocked(userId));
        for (String target : targets) {
            doReturn(true).when(userState).isShortcutTargetInstalledLocked(target);
            for (Integer user : users) {
                doReturn(true).when(userState).isAccessibilityFeaturePermittedLocked(target);
            }
        }
        mA11yms.mUserStates.put(userId, userState);
    }

    // Performs the additional setup required to successfully switch users in the test environment.
    private void switchUser(int newUserId) {
        doReturn(newUserId).when(mMockSecurityPolicy).resolveProfileParentLocked(anyInt());
        mA11yms.switchUser(newUserId);
        mTestableLooper.processAllMessages();
    }

    private AccessibilityServiceInfo createFakeAccessibilityServiceInfo(
            ComponentName componentName, boolean hasQsTile) {
        AccessibilityServiceInfo accessibilityServiceInfo = spy(new AccessibilityServiceInfo());
        accessibilityServiceInfo.setComponentName(componentName);
        ResolveInfo resolveInfo = new ResolveInfo();
        accessibilityServiceInfo.setResolveInfo(resolveInfo);
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = componentName.getPackageName();
        resolveInfo.serviceInfo.name = componentName.getShortClassName();
        resolveInfo.serviceInfo.applicationInfo = new ApplicationInfo();
        resolveInfo.serviceInfo.applicationInfo.packageName = componentName.getPackageName();
        resolveInfo.serviceInfo.applicationInfo.targetSdkVersion = Build.VERSION_CODES.BAKLAVA;
        if (hasQsTile) {
            when(accessibilityServiceInfo.getTileServiceName())
                    .thenReturn(componentName.flattenToString() + "_Tile");
            TileServiceUtil.setupPackageManagerForValidTileService(
                    mMockPackageManagerInternal, mTestableContext.getUserId(),
                    new ComponentName(componentName.getPackageName(),
                            accessibilityServiceInfo.getTileServiceName()));
        }

        return accessibilityServiceInfo;
    }

    private static class TestDisplayManagerWrapper extends
            AccessibilityDisplayListener.DisplayManagerWrapper {
        List<Display> mDisplays;
        DisplayManager.DisplayListener mRegisteredListener;

        TestDisplayManagerWrapper(Context context) {
            super(context);
        }

        @Override
        public Display[] getDisplays() {
            return mDisplays.toArray(new Display[0]);
        }

        @Override
        public Display getDisplay(int displayId) {
            for (final Display display : mDisplays) {
                if (display.getDisplayId() == displayId) {
                    return display;
                }
            }
            return null;
        }

        @Override
        public void registerDisplayListener(@NonNull DisplayManager.DisplayListener listener,
                @Nullable Handler handler) {
            mRegisteredListener = listener;
        }
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_NEW_SHORTCUT_LIFECYCLE)
    public void disableSelf_requireShortcutService_shortcutNotRemoved() throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        mTestableContext.mIgnoreBindService = true;
        AccessibilityServiceInfo requireShortcutServiceInfo = mockAccessibilityServiceInfo(
                TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE,
                /* isSystemApp= */ false,
                /* isAlwaysOnService= */ false);
        requireShortcutServiceInfo.flags |= AccessibilityServiceInfo.FLAG_REQUIRE_SHORTCUT;

        setUpMockInstalledServices(List.of(requireShortcutServiceInfo));
        AccessibilityUserState userState = mA11yms.getCurrentUserState();

        // 1. Assign shortcut
        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                SOFTWARE,
                List.of(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString()),
                mA11yms.getCurrentUserIdLocked());
        if (!com.android.server.accessibility.Flags.managerLifecycleUserChange()) {
            userState.updateShortcutTargetsLocked(
                    Set.of(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString()), SOFTWARE);
        }
        mTestableLooper.processAllMessages();

        // 2. Trigger shortcut to enable service
        mA11yms.performAccessibilityShortcut(
                Display.DEFAULT_DISPLAY, SOFTWARE,
                TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString());
        mTestableLooper.processAllMessages();

        assertThat(userState.mEnabledServices).contains(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE);
        assertThat(ShortcutUtils.isComponentIdExistingInSettings(
                mTestableContext, SOFTWARE, TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString()
        )).isTrue();

        // 3. Disable service (simulating disableSelf)
        mA11yms.disableAccessibilityServiceLocked(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE,
                mA11yms.getCurrentUserIdLocked());
        mTestableLooper.processAllMessages();

        // 4. Verify service is disabled but shortcut remains
        assertThat(userState.mEnabledServices).doesNotContain(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE);
        assertThat(ShortcutUtils.isComponentIdExistingInSettings(
                mTestableContext, SOFTWARE, TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString()
        )).isTrue();
    }

    private class TestAccessibilityServiceConnection extends AccessibilityServiceConnection {
        boolean mCallbackCalled = false;

        TestAccessibilityServiceConnection(AccessibilityUserState userState,
                ComponentName componentName, AccessibilityServiceInfo serviceInfo) {
            super(userState, mTestableContext, componentName, serviceInfo, 1, mHandler,
                    new Object(), mMockSecurityPolicy, mMockSystemSupport,
                    mA11yms.getTraceManager(), mMockWindowManagerService,
                    mMockSystemActionPerformer, mMockA11yWindowManager,
                    mMockActivityTaskManagerInternal, userState.mUserId);
        }

        @Override
        public void notifyAccessibilityButtonClickedLocked(int displayId) {
            super.notifyAccessibilityButtonClickedLocked(displayId);
            mCallbackCalled = true;
        }
    }

    private void registerMockInstalledService(AccessibilityServiceInfo serviceInfo) {
        mTestableContext.addMockService(serviceInfo.getComponentName(), mMockBinder);
        ResolveInfo resolveInfo = serviceInfo.getResolveInfo();
        when(mMockPackageManager.queryIntentServicesAsUser(any(), anyInt(), anyInt()))
                .thenReturn(List.of(resolveInfo));

        setUpMockInstalledServices(List.of(serviceInfo));
    }

    private void assignShortcutToService(ComponentName componentName, int shortcutType) {
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_ACCESSIBILITY);
        mA11yms.enableShortcutsForTargets(
                /* enable= */ true,
                shortcutType,
                List.of(componentName.flattenToString()),
                mA11yms.getCurrentUserIdLocked());
        AccessibilityUserState userState = mA11yms.getCurrentUserState();
        if (!com.android.server.accessibility.Flags.managerLifecycleUserChange()) {
            userState.updateShortcutTargetsLocked(
                    Set.of(componentName.flattenToString()), shortcutType);
        }
        mTestableLooper.processAllMessages();
    }

    private void bindTestConnection(TestAccessibilityServiceConnection connection) {
        mTestableContext.mIgnoreBindService = false;
        connection.bindLocked();
        mTestableLooper.processAllMessages();
        mTestableContext.mIgnoreBindService = true;
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_NEW_SHORTCUT_LIFECYCLE)
    public void performAccessibilityShortcut_bothFlagsSet_sendsCallbackWhenRunning()
            throws Exception {
        mTestableContext.mIgnoreBindService = true;
        when(mMockSystemSupport.getKeyEventDispatcher()).thenReturn(mock(KeyEventDispatcher.class));
        when(mMockSystemSupport.getMagnificationProcessor())
                .thenReturn(mock(MagnificationProcessor.class));

        AccessibilityServiceInfo serviceInfo = mockAccessibilityServiceInfo(
                TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE,
                /* isSystemApp= */ false,
                /* isAlwaysOnService= */ false);

        serviceInfo.flags |= AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON;
        serviceInfo.flags |= AccessibilityServiceInfo.FLAG_REQUIRE_SHORTCUT;

        when(mMockBinder.queryLocalInterface(any())).thenReturn(mMockServiceClient);

        // 1. Register and assign shortcut
        registerMockInstalledService(serviceInfo);
        assignShortcutToService(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE, SOFTWARE);

        AccessibilityUserState userState = mA11yms.getCurrentUserState();

        // 2. First trigger (enables service because autoEnable is false)
        mA11yms.performAccessibilityShortcut(
                Display.DEFAULT_DISPLAY, SOFTWARE,
                TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString());
        mTestableLooper.processAllMessages();

        // 3. Create connection and bind
        TestAccessibilityServiceConnection connection = new TestAccessibilityServiceConnection(
                userState, TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE, serviceInfo);
        bindTestConnection(connection);

        // 4. Trigger shortcut again (should send callback since service is running)
        mA11yms.performAccessibilityShortcut(
                Display.DEFAULT_DISPLAY, SOFTWARE,
                TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE.flattenToString());
        mTestableLooper.processAllMessages();

        // 5. Verify callback was sent
        assertThat(connection.mCallbackCalled).isTrue();
        assertThat(userState.mEnabledServices).contains(TARGET_REQUIRE_SHORTCUT_A11Y_SERVICE);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    @SuppressWarnings("GuardedBy")
    public void testGetUserAssignedToDisplayLocked_flagDisabled_queriesUserManagerInternal() {
        // Arrange
        final int testDisplayId = 123;
        final int testUserId = 100;
        when(mMockUserManagerInternal.getUserAssignedToDisplay(testDisplayId))
                .thenReturn(testUserId);

        // Act
        final int assignedUserId;
        synchronized (mA11yms.getLock()) {
            assignedUserId = mA11yms.getUserAssignedToDisplayLocked(testDisplayId);
        }

        // Assert
        assertThat(assignedUserId).isEqualTo(testUserId);
        verify(mMockUserManagerInternal).getUserAssignedToDisplay(testDisplayId);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    @SuppressWarnings("GuardedBy")
    public void testGetUserAssignedToDisplayLocked_flagEnabled_cacheMiss() {
        // Arrange
        final int testDisplayId = 123;
        final int initialUserId = 100;
        when(mMockUserManagerInternal.getUserAssignedToDisplay(testDisplayId))
                .thenReturn(initialUserId);

        // Act
        final int assignedUserId;
        synchronized (mA11yms.getLock()) {
            assignedUserId = mA11yms.getUserAssignedToDisplayLocked(testDisplayId);
        }

        // Assert
        assertThat(assignedUserId).isEqualTo(UserHandle.USER_NULL);
        verify(mMockUserManagerInternal, never()).getUserAssignedToDisplay(testDisplayId);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    @SuppressWarnings("GuardedBy")
    public void testGetUserAssignedToDisplayLocked_flagEnabled_cacheHit() {
        // Arrange
        final int testDisplayId = 123;
        final int initialUserId = 100;
        final DisplayInfo info = new DisplayInfo();
        info.type = Display.TYPE_WIFI;
        final Display testDisplay = new Display(DisplayManagerGlobal.getInstance(),
                testDisplayId, info, DisplayAdjustments.DEFAULT_DISPLAY_ADJUSTMENTS);
        mTestDisplayManagerWrapper.mDisplays.add(testDisplay);
        when(mMockUserManagerInternal.getUserAssignedToDisplay(testDisplayId))
                .thenReturn(initialUserId);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            mTestDisplayManagerWrapper.mRegisteredListener.onDisplayAdded(testDisplayId);
        });
        verify(mMockUserManagerInternal, atLeastOnce()).getUserAssignedToDisplay(testDisplayId);
        clearInvocations(mMockUserManagerInternal);

        // Act
        final int assignedUserId;
        synchronized (mA11yms.getLock()) {
            assignedUserId = mA11yms.getUserAssignedToDisplayLocked(testDisplayId);
        }

        // Assert
        assertThat(assignedUserId).isEqualTo(initialUserId);
        verify(mMockUserManagerInternal, never()).getUserAssignedToDisplay(testDisplayId);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    @TestableLooper.RunWithLooper(setAsMainLooper = true)
    public void
            testSendAccessibilityEvent_concurrentUiAutomation_backgroundUserWithUiAutomation()
            throws Exception {
        AccessibilityUserState userState2 = new AccessibilityUserState(TEST_USER_ID_2,
                mTestableContext, mA11yms, mA11yms.getLock());
        UiAutomationManager uiAutomationManager2 = userState2.getUiAutomationManager();

        synchronized (mA11yms.getLock()) {
            mA11yms.mUserStates.put(TEST_USER_ID_2, userState2);
        }

        IAccessibilityServiceClient mockClient = mock(IAccessibilityServiceClient.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockClient.asBinder()).thenReturn(mockBinder);

        IBinder mockOwner = new Binder();
        AccessibilityServiceInfo info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK;

        uiAutomationManager2.registerUiTestAutomationServiceLocked(
                mockOwner, mockClient, mTestableContext, info, 1,
                new Handler(Looper.getMainLooper()),
                mMockSecurityPolicy, mMockSystemSupport, mA11yms.getTraceManager(),
                mMockWindowManagerService, mMockSystemActionPerformer, mMockA11yWindowManager, 0);
        mTestableLooper.processAllMessages();

        when(mMockSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(TEST_USER_ID_2))
                .thenReturn(TEST_USER_ID_2);
        when(mMockSecurityPolicy.resolveValidReportedPackageLocked(any(), anyInt(),
                eq(TEST_USER_ID_2), anyInt())).thenReturn(TEST_PACKAGE_NAME);
        when(mMockSecurityPolicy.canDispatchAccessibilityEventLocked(eq(TEST_USER_ID_2), any()))
                .thenReturn(true);
        when(mMockSecurityPolicy.checkAccessibilityAccess(any())).thenReturn(true);

        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED);
        event.setPackageName(TEST_PACKAGE_NAME);

        mA11yms.sendAccessibilityEvent(event, TEST_USER_ID_2);
        mTestableLooper.processAllMessages();

        verify(mMockA11yWindowManager).updateActiveAndAccessibilityFocusedWindowLocked(
                eq(TEST_USER_ID_2), anyInt(), anyLong(), eq(AccessibilityEvent.TYPE_VIEW_CLICKED),
                anyInt());
        verify(mockClient).onAccessibilityEvent(any(), anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    public void
            testSendAccessibilityEvent_concurrentUiAutomation_backgroundUserWithoutUiAutomation()
            throws Exception {
        AccessibilityUserState userState2 = new AccessibilityUserState(TEST_USER_ID_2,
                mTestableContext, mA11yms, mA11yms.getLock());

        synchronized (mA11yms.getLock()) {
            mA11yms.mUserStates.put(TEST_USER_ID_2, userState2);
        }

        when(mMockSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(TEST_USER_ID_2))
                .thenReturn(TEST_USER_ID_2);
        when(mMockSecurityPolicy.resolveValidReportedPackageLocked(any(), anyInt(),
                eq(TEST_USER_ID_2), anyInt())).thenReturn(TEST_PACKAGE_NAME);

        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED);
        event.setPackageName(TEST_PACKAGE_NAME);

        mA11yms.sendAccessibilityEvent(event, TEST_USER_ID_2);
        mTestableLooper.processAllMessages();

        verify(mMockA11yWindowManager, never()).updateActiveAndAccessibilityFocusedWindowLocked(
                anyInt(), anyInt(), anyLong(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags({
            Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION,
            android.view.accessibility.Flags.FLAG_BATCH_ACCESSIBILITY_EVENTS
    })
    @TestableLooper.RunWithLooper(setAsMainLooper = true)
    public void testSendA11yEventBatched_concurrentUiAuto_bgUserWithUiAuto()
            throws Exception {
        AccessibilityUserState userState2 = new AccessibilityUserState(TEST_USER_ID_2,
                mTestableContext, mA11yms, mA11yms.getLock());
        UiAutomationManager uiAutomationManager2 = userState2.getUiAutomationManager();

        synchronized (mA11yms.getLock()) {
            mA11yms.mUserStates.put(TEST_USER_ID_2, userState2);
        }

        IAccessibilityServiceClient mockClient = mock(IAccessibilityServiceClient.class);
        IBinder mockBinder = mock(IBinder.class);
        when(mockClient.asBinder()).thenReturn(mockBinder);

        IBinder mockOwner = new Binder();
        AccessibilityServiceInfo info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK;

        uiAutomationManager2.registerUiTestAutomationServiceLocked(
                mockOwner, mockClient, mTestableContext, info, 1,
                new Handler(Looper.getMainLooper()),
                mMockSecurityPolicy, mMockSystemSupport, mA11yms.getTraceManager(),
                mMockWindowManagerService, mMockSystemActionPerformer, mMockA11yWindowManager, 0);
        mTestableLooper.processAllMessages();

        when(mMockSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(TEST_USER_ID_2))
                .thenReturn(TEST_USER_ID_2);
        when(mMockSecurityPolicy.resolveValidReportedPackageLocked(any(), anyInt(),
                eq(TEST_USER_ID_2), anyInt())).thenReturn(TEST_PACKAGE_NAME);
        when(mMockSecurityPolicy.canDispatchAccessibilityEventLocked(eq(TEST_USER_ID_2), any()))
                .thenReturn(true);
        when(mMockSecurityPolicy.checkAccessibilityAccess(any())).thenReturn(true);

        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED);
        event.setPackageName(TEST_PACKAGE_NAME);

        mA11yms.sendAccessibilityEvent(event, TEST_USER_ID_2);
        mTestableLooper.processAllMessages();

        verify(mMockA11yWindowManager).updateActiveAndAccessibilityFocusedWindowLocked(
                eq(TEST_USER_ID_2), anyInt(), anyLong(), eq(AccessibilityEvent.TYPE_VIEW_CLICKED),
                anyInt());
        verify(mockClient).onAccessibilityEvent(any(), anyBoolean());
    }

    @Test
    @EnableFlags({
            Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION,
            android.view.accessibility.Flags.FLAG_BATCH_ACCESSIBILITY_EVENTS
    })
    public void testSendA11yEventBatched_concurrentUiAuto_bgUserWithoutUiAuto()
            throws Exception {
        AccessibilityUserState userState2 = new AccessibilityUserState(TEST_USER_ID_2,
                mTestableContext, mA11yms, mA11yms.getLock());

        synchronized (mA11yms.getLock()) {
            mA11yms.mUserStates.put(TEST_USER_ID_2, userState2);
        }

        when(mMockSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(TEST_USER_ID_2))
                .thenReturn(TEST_USER_ID_2);
        when(mMockSecurityPolicy.resolveValidReportedPackageLocked(any(), anyInt(),
                eq(TEST_USER_ID_2), anyInt())).thenReturn(TEST_PACKAGE_NAME);

        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED);
        event.setPackageName(TEST_PACKAGE_NAME);

        mA11yms.sendAccessibilityEvent(event, TEST_USER_ID_2);
        mTestableLooper.processAllMessages();

        verify(mMockA11yWindowManager, never()).updateActiveAndAccessibilityFocusedWindowLocked(
                anyInt(), anyInt(), anyLong(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    @SuppressWarnings("GuardedBy")
    public void testOnClientChange_concurrentUiAutomationEnabled_routesToPassedUser() {
        final int userId;
        final int bgUserId = TEST_USER_ID_2;

        synchronized (mA11yms.getLock()) {
            userId = mA11yms.getCurrentUserIdLocked();
            // Set up foreground user state
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            userState.setMagnificationCapabilitiesLocked(ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
            userState.setMagnificationSingleFingerTripleTapEnabledLocked(true);

            // Set up background user state
            AccessibilityUserState bgUserState = new AccessibilityUserState(bgUserId,
                    mTestableContext, mA11yms, new Object());
            bgUserState.setMagnificationCapabilitiesLocked(ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
            bgUserState.setMagnificationSingleFingerTripleTapEnabledLocked(true);
            mA11yms.mUserStates.put(bgUserId, bgUserState);
        }

        // Mock bgUserId as visible background user, so its magnification update returns early
        when(mMockUserManagerInternal.isVisibleBackgroundFullUser(bgUserId)).thenReturn(true);
        when(mMockUserManagerInternal.isVisibleBackgroundFullUser(userId)).thenReturn(false);

        Mockito.clearInvocations(mMockMagnificationConnectionManager);

        // Invokes client change for background user.
        mA11yms.onClientChangeLocked(/* serviceInfoChanged= */ false, bgUserId);

        // Magnification connection should NOT be requested as it routed to bgUserId
        // which returned early.
        verify(mMockMagnificationConnectionManager, never()).requestConnection(anyBoolean());
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    @SuppressWarnings("GuardedBy")
    public void testOnClientChange_concurrentUiAutomationDisabled_routesToCurrentUser() {
        final int userId;
        final int bgUserId = TEST_USER_ID_2;

        synchronized (mA11yms.getLock()) {
            userId = mA11yms.getCurrentUserIdLocked();
            // Set up foreground user state
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            userState.setMagnificationCapabilitiesLocked(ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
            userState.setMagnificationSingleFingerTripleTapEnabledLocked(true);

            // Set up background user state
            AccessibilityUserState bgUserState = new AccessibilityUserState(bgUserId,
                    mTestableContext, mA11yms, new Object());
            bgUserState.setMagnificationCapabilitiesLocked(ACCESSIBILITY_MAGNIFICATION_MODE_ALL);
            bgUserState.setMagnificationSingleFingerTripleTapEnabledLocked(true);
            mA11yms.mUserStates.put(bgUserId, bgUserState);
        }

        // Mock bgUserId as visible background user
        when(mMockUserManagerInternal.isVisibleBackgroundFullUser(bgUserId)).thenReturn(true);
        when(mMockUserManagerInternal.isVisibleBackgroundFullUser(userId)).thenReturn(false);

        Mockito.clearInvocations(mMockMagnificationConnectionManager);

        // Invokes client change for background user.
        mA11yms.onClientChangeLocked(/* serviceInfoChanged= */ false, bgUserId);

        // Magnification connection SHOULD be requested because it routed to foreground user
        verify(mMockMagnificationConnectionManager).requestConnection(true);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    public void testGetActiveWindowId_concurrentUiAutomation_userNull_returnsUndefined() {
        assertThat(mA11yms.getActiveWindowId(UserHandle.USER_NULL))
                .isEqualTo(AccessibilityWindowInfo.UNDEFINED_WINDOW_ID);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    public void testA11yFocusOnlyInActiveWindow_concurrentUiAutomation_userNull_returnsFalse() {
        assertFalse(mA11yms.accessibilityFocusOnlyInActiveWindow(UserHandle.USER_NULL));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    @SuppressWarnings("GuardedBy")
    public void
            testSendStateToAllClients_concurrentUiAutomation_skipsGlobalClientsForBackgroundUser()
            throws Exception {
        IAccessibilityManagerClient globalClient = mock(IAccessibilityManagerClient.class);
        IBinder globalBinder = mock(IBinder.class);
        when(globalClient.asBinder()).thenReturn(globalBinder);

        IAccessibilityManagerClient bgUserClient = mock(IAccessibilityManagerClient.class);
        IBinder bgBinder = mock(IBinder.class);
        when(bgUserClient.asBinder()).thenReturn(bgBinder);

        final int bgUserId = TEST_USER_ID_2;

        when(mMockSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(
                eq(UserHandle.USER_ALL))).thenReturn(UserHandle.USER_ALL);
        when(mMockSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(eq(bgUserId)))
                .thenReturn(bgUserId);

        when(mMockSecurityPolicy.isCallerInteractingAcrossUsers(eq(UserHandle.USER_ALL)))
                .thenReturn(true);
        when(mMockSecurityPolicy.isCallerInteractingAcrossUsers(eq(bgUserId)))
                .thenReturn(true);

        mA11yms.addClient(globalClient, UserHandle.USER_ALL);
        mA11yms.addClient(bgUserClient, bgUserId);

        // Send state update for background user
        Method sendStateToAllClientsMethod = AccessibilityManagerService.class
                .getDeclaredMethod("sendStateToAllClients", int.class, int.class);
        sendStateToAllClientsMethod.setAccessible(true);
        sendStateToAllClientsMethod.invoke(mA11yms, 1, bgUserId);

        // Verify background user client received update, but global client was skipped
        verify(bgUserClient).setState(1);
        verify(globalClient, never()).setState(anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    public void testAddClient_crossUserCaller_registersBackgroundUserInUserClients()
            throws Exception {
        IAccessibilityManagerClient bgUserClient = mock(IAccessibilityManagerClient.class);
        IBinder bgBinder = mock(IBinder.class);
        when(bgUserClient.asBinder()).thenReturn(bgBinder);

        final int bgUserId = TEST_USER_ID_2;

        when(mMockSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(eq(bgUserId)))
                .thenReturn(bgUserId);
        when(mMockSecurityPolicy.isCallerInteractingAcrossUsers(eq(bgUserId)))
                .thenReturn(true);

        mA11yms.addClient(bgUserClient, bgUserId);

        synchronized (mA11yms.getLock()) {
            AccessibilityUserState bgUserState = mA11yms.getUserStateLocked(bgUserId);
            assertTrue(bgUserState.mUserClients.getRegisteredCallbackCount() > 0);
        }
    }

    private void flushBackgroundThread() {
        BackgroundThread.getHandler().runWithScissors(() -> {}, 0);
    }

    @SuppressWarnings("GuardedBy")
    private void runInitPanelButtonSettingsTest(int initCapability, int initMode,
            boolean expectEnabled) {
        synchronized (mA11yms.getLock()) {
            final int userId = mA11yms.getCurrentUserIdLocked();
            final AccessibilityUserState userState = mA11yms.mUserStates.get(userId);
            Settings.Secure.putStringForUser(mTestableContext.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_MAGNIFICATION_PANEL_BUTTON_ENABLED, null, userId);
            Settings.Secure.putIntForUser(mTestableContext.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY, initCapability, userId);
            userState.setMagnificationCapabilitiesLocked(initCapability);
            userState.setMagnificationModeLocked(android.view.Display.DEFAULT_DISPLAY, initMode);
            when(mMockMagnificationController.isMagnificationPanelButtonEnabled())
                    .thenReturn(!expectEnabled);

            mA11yms.readMagnificationPanelButtonEnabledLocked(userState);
            flushBackgroundThread();

            verify(mMockMagnificationController).setMagnificationPanelButtonEnabled(expectEnabled);
            assertThat(Settings.Secure.getIntForUser(mTestableContext.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY, 0, userId))
                    .isEqualTo(initMode);
        }
    }

    /**
     * Verifies that when accessibility services are updated, the list of bound service UIDs
     * is offloaded via handler to {@link AudioManagerInternal} and
     * {@link ActivityTaskManagerInternal}.
     */
    @Test
    public void updateServices_sendsAccessibilityServiceUidsToAudioAndActivityTaskManager() {
        final int testUid = 12345;
        setupAccessibilityServiceConnection(0);
        mMockResolveInfo.serviceInfo.applicationInfo.uid = testUid;

        synchronized (mA11yms.getLock()) {
            final AccessibilityUserState userState = mA11yms.mUserStates.get(
                    mA11yms.getCurrentUserIdLocked());
            userState.mEnabledServices.add(COMPONENT_NAME);
            mA11yms.onUserStateChangedLocked(userState);
        }

        // Process handler messages to execute offloaded sendAccessibilityServiceUids call
        mTestableLooper.processAllMessages();

        ArgumentCaptor<IntArray> audioUidCaptor = ArgumentCaptor.forClass(IntArray.class);
        ArgumentCaptor<IntArray> atmsUidCaptor = ArgumentCaptor.forClass(IntArray.class);

        verify(mMockAudioManagerInternal, atLeastOnce())
                .setAccessibilityServiceUids(audioUidCaptor.capture());
        verify(mMockActivityTaskManagerInternal, atLeastOnce())
                .setAccessibilityServiceUids(atmsUidCaptor.capture());

        assertThat(audioUidCaptor.getValue().size()).isGreaterThan(0);
        assertThat(audioUidCaptor.getValue().get(0)).isEqualTo(testUid);

        assertThat(atmsUidCaptor.getValue().size()).isGreaterThan(0);
        assertThat(atmsUidCaptor.getValue().get(0)).isEqualTo(testUid);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    @SuppressWarnings("GuardedBy")
    public void onUserStateChangedLocked_concurrentUiAutomation_filtersDisplaysForBackgroundUser() {
        assumeTrue(UserManager.isVisibleBackgroundFullUsersEnabled());

        final int foregroundUserId = 100;
        final int backgroundUserId = 101;
        final int foregroundDisplayId = 0;
        final int backgroundDisplayId = 1;

        final AccessibilityUserState bgUserState = new AccessibilityUserState(
                backgroundUserId, mTestableContext, mA11yms, new Object());
        synchronized (mA11yms.getLock()) {
            mA11yms.mCurrentUserId = foregroundUserId;
            mA11yms.mUserStates.put(backgroundUserId, bgUserState);
        }

        // Setup display list
        mTestDisplayManagerWrapper.mDisplays = createFakeDisplayList(
                Display.TYPE_INTERNAL, Display.TYPE_EXTERNAL);

        // Mock the background user's display visibility
        when(mProxyManager.canRetrieveInteractiveWindowsLocked()).thenReturn(true);
        when(mProxyManager.isProxyedDisplay(anyInt())).thenReturn(false);
        when(mMockUserManagerInternal.isUserVisible(eq(foregroundUserId), eq(foregroundDisplayId)))
                .thenReturn(true);
        when(mMockUserManagerInternal.isUserVisible(eq(foregroundUserId), eq(backgroundDisplayId)))
                .thenReturn(false);
        when(mMockUserManagerInternal.isUserVisible(eq(backgroundUserId), eq(foregroundDisplayId)))
                .thenReturn(false);
        when(mMockUserManagerInternal.isUserVisible(eq(backgroundUserId), eq(backgroundDisplayId)))
                .thenReturn(true);

        synchronized (mA11yms.getLock()) {
            mA11yms.onUserStateChangedLocked(bgUserState);
        }

        // Verify startTrackingWindows is called ONLY for the background user's display
        verify(mMockA11yWindowManager)
                .startTrackingWindows(eq(backgroundDisplayId), anyBoolean());
        verify(mMockA11yWindowManager, never())
                .startTrackingWindows(eq(foregroundDisplayId), anyBoolean());
    }
}
