/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.server.statusbar;

import static android.app.ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_TOP;
import static android.app.StatusBarManager.DISABLE2_GLOBAL_ACTIONS;
import static android.app.StatusBarManager.DISABLE2_MASK;
import static android.app.StatusBarManager.DISABLE2_NONE;
import static android.app.StatusBarManager.DISABLE2_NOTIFICATION_SHADE;
import static android.app.StatusBarManager.DISABLE2_QUICK_SETTINGS;
import static android.app.StatusBarManager.DISABLE2_ROTATE_SUGGESTIONS;
import static android.app.StatusBarManager.DISABLE_BACK;
import static android.app.StatusBarManager.DISABLE_CLOCK;
import static android.app.StatusBarManager.DISABLE_HOME;
import static android.app.StatusBarManager.DISABLE_MASK;
import static android.app.StatusBarManager.DISABLE_NONE;
import static android.app.StatusBarManager.DISABLE_RECENT;
import static android.app.StatusBarManager.DISABLE_SEARCH;
import static android.app.StatusBarManager.DISABLE_SYSTEM_INFO;
import static android.view.WindowManagerPolicyConstants.NAV_BAR_MODE_GESTURAL_OVERLAY;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.agenticon.AgentTaskEvent;
import android.agenticon.AgentTaskState;
import android.agenticon.AgentTaskUpdate;
import android.app.ActivityManagerInternal;
import android.app.Flags;
import android.app.PendingIntent;
import android.app.StatusBarManager;
import android.app.role.RoleManager;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.ComponentName;
import android.content.Intent;
import android.content.om.IOverlayManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Binder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.service.quicksettings.TileService;
import android.testing.TestableContext;

import androidx.test.InstrumentationRegistry;

import com.android.internal.R;
import com.android.internal.infra.AndroidFuture;
import com.android.internal.statusbar.IAddTileResultCallback;
import com.android.internal.statusbar.IAgentStateScreenLocationCallback;
import com.android.internal.statusbar.IAgentTaskCallback;
import com.android.internal.statusbar.IStatusBar;
import com.android.role.RoleManagerLocal;
import com.android.server.LocalServices;
import com.android.server.policy.GlobalActionsProvider;
import com.android.server.testutils.LocalManagerRegistryKeeperRule;
import com.android.server.uri.UriGrantsManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;

import libcore.junit.util.compat.CoreCompatChangeRule;

import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.stubbing.Answer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@RunWith(JUnit4.class)
public class StatusBarManagerServiceTest {

    private static final String TEST_PACKAGE = "test_pkg";
    private static final String TEST_SERVICE = "test_svc";
    private static final ComponentName TEST_COMPONENT = new ComponentName(TEST_PACKAGE,
            TEST_SERVICE);
    private static final CharSequence APP_NAME = "AppName";
    private static final CharSequence TILE_LABEL = "Tile label";
    private static final int SECONDARY_DISPLAY_ID = 2;

    @Rule
    public final TestableContext mContext =
            new NoBroadcastContextWrapper(InstrumentationRegistry.getContext());

    @Rule
    public TestRule mCompatChangeRule = new PlatformCompatChangeRule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public final LocalManagerRegistryKeeperRule mLocalManagerRegistryKeeperRule =
            new LocalManagerRegistryKeeperRule();

    @Mock
    private ActivityTaskManagerInternal mActivityTaskManagerInternal;
    @Mock
    private PackageManagerInternal mPackageManagerInternal;
    @Mock
    private ActivityManagerInternal mActivityManagerInternal;
    @Mock
    private ApplicationInfo mApplicationInfo;
    @Mock
    private IStatusBar.Stub mMockStatusBar;
    @Mock
    private IOverlayManager mOverlayManager;
    @Mock
    private PackageManager mPackageManager;
    @Captor
    private ArgumentCaptor<IAddTileResultCallback> mAddTileResultCallbackCaptor;
    @Mock
    private UriGrantsManagerInternal mUriGrantsManagerInternal;
    @Mock
    private IAgentTaskCallback mMockAgentTaskCallback;
    @Mock
    private IAgentStateScreenLocationCallback mMockLocationCallback;
    @Mock
    private RoleManagerLocal mRoleManagerLocal;

    private Icon mIcon;
    private StatusBarManagerService mStatusBarManagerService;

    @BeforeClass
    public static void oneTimeInitialization() {
        if (Looper.myLooper() == null) {
            Looper.prepare();
        }
    }

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        LocalServices.addService(ActivityTaskManagerInternal.class, mActivityTaskManagerInternal);
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.addService(ActivityManagerInternal.class, mActivityManagerInternal);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInternal);
        LocalServices.removeServiceForTest(UriGrantsManagerInternal.class);
        LocalServices.addService(UriGrantsManagerInternal.class, mUriGrantsManagerInternal);

        mLocalManagerRegistryKeeperRule.overrideLocalManager(
                RoleManagerLocal.class,
                mRoleManagerLocal
        );

        when(mMockStatusBar.asBinder()).thenReturn(mMockStatusBar);
        when(mMockStatusBar.isBinderAlive()).thenReturn(true);
        when(mApplicationInfo.loadLabel(any())).thenReturn(APP_NAME);
        when(mPackageManagerInternal.isSameApp(anyString(), anyInt(), anyInt()))
                .thenAnswer(inv -> {
                    String pkg = inv.getArgument(0);
                    int uid = inv.getArgument(1);
                    int userId = inv.getArgument(2);
                    PackageManagerInternal pm = (PackageManagerInternal) inv.getMock();
                    return UserHandle.getAppId(uid) == UserHandle.getAppId(
                            pm.getPackageUid(pkg, 0, userId));
                });
        mockHandleIncomingUser();

        mStatusBarManagerService = new StatusBarManagerService(mContext);
        LocalServices.removeServiceForTest(StatusBarManagerInternal.class);
        LocalServices.removeServiceForTest(GlobalActionsProvider.class);

        mContext.getSystemService(DisplayManager.class).unregisterDisplayListener(
                mStatusBarManagerService);

        mStatusBarManagerService.registerStatusBar(mMockStatusBar);
        mStatusBarManagerService.registerOverlayManager(mOverlayManager);

        mIcon = Icon.createWithResource(mContext, android.R.drawable.btn_plus);

        when(mRoleManagerLocal.getRolesAndHolders(anyInt())).thenReturn(new HashMap<>());

        when(mPackageManagerInternal.queryIntentActivities(
                any(),
                any(),
                anyLong(),
                anyInt(),
                anyInt())
        ).thenReturn(new ArrayList<>());
    }

    @Test
    @CoreCompatChangeRule.EnableCompatChanges(
            {StatusBarManagerService.REQUEST_LISTENING_MUST_MATCH_PACKAGE})
    public void testRequestActive_changeEnabled_OKCall() throws RemoteException {
        int user = 0;
        mockEverything(user);
        mStatusBarManagerService.requestTileServiceListeningState(TEST_COMPONENT, user);

        verify(mMockStatusBar).requestTileServiceListeningState(TEST_COMPONENT);
    }

    @Test
    @CoreCompatChangeRule.EnableCompatChanges(
            {StatusBarManagerService.REQUEST_LISTENING_MUST_MATCH_PACKAGE})
    public void testRequestActive_changeEnabled_differentPackage_fail() throws RemoteException {
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE, 0L, mContext.getUserId()))
                .thenReturn(Binder.getCallingUid() + 1);
        try {
            mStatusBarManagerService.requestTileServiceListeningState(TEST_COMPONENT, 0);
            fail("Should cause security exception");
        } catch (SecurityException e) {
        }
        verify(mMockStatusBar, never()).requestTileServiceListeningState(TEST_COMPONENT);
    }

    @Test
    @CoreCompatChangeRule.EnableCompatChanges(
            {StatusBarManagerService.REQUEST_LISTENING_MUST_MATCH_PACKAGE})
    public void testRequestActive_changeEnabled_notCurrentUser_fail() throws RemoteException {
        mockUidCheck();
        int user = 0;
        mockCurrentUserCheck(user);
        try {
            mStatusBarManagerService.requestTileServiceListeningState(TEST_COMPONENT, user + 1);
            fail("Should cause illegal argument exception");
        } catch (IllegalArgumentException e) {
        }

        // Do not call into SystemUI
        verify(mMockStatusBar, never()).requestTileServiceListeningState(TEST_COMPONENT);
    }

    @Test
    @CoreCompatChangeRule.DisableCompatChanges(
            {StatusBarManagerService.REQUEST_LISTENING_MUST_MATCH_PACKAGE})
    public void testRequestActive_changeDisabled_pass() throws RemoteException {
        int user = 0;
        mockEverything(user);
        mStatusBarManagerService.requestTileServiceListeningState(TEST_COMPONENT, user);

        verify(mMockStatusBar).requestTileServiceListeningState(TEST_COMPONENT);
    }

    @Test
    @CoreCompatChangeRule.DisableCompatChanges(
            {StatusBarManagerService.REQUEST_LISTENING_MUST_MATCH_PACKAGE})
    public void testRequestActive_changeDisabled_differentPackage_pass() throws RemoteException {
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE, 0L, mContext.getUserId()))
                .thenReturn(Binder.getCallingUid() + 1);
        mStatusBarManagerService.requestTileServiceListeningState(TEST_COMPONENT, 0);

        verify(mMockStatusBar).requestTileServiceListeningState(TEST_COMPONENT);
    }

    @Test
    @CoreCompatChangeRule.DisableCompatChanges(
            {StatusBarManagerService.REQUEST_LISTENING_MUST_MATCH_PACKAGE})
    public void testRequestActive_changeDisabled_notCurrentUser_pass() throws RemoteException {
        mockUidCheck();
        int user = 0;
        mockCurrentUserCheck(user);
        mStatusBarManagerService.requestTileServiceListeningState(TEST_COMPONENT, user + 1);

        verify(mMockStatusBar).requestTileServiceListeningState(TEST_COMPONENT);
    }

    @Test
    public void testHandleIncomingUserCalled() {
        int fakeUser = 17;
        try {
            mStatusBarManagerService.requestAddTile(
                    TEST_COMPONENT,
                    TILE_LABEL,
                    mIcon,
                    fakeUser,
                    new Callback()
            );
            fail("Should have SecurityException from uid check");
        } catch (SecurityException e) {
            verify(mActivityManagerInternal).handleIncomingUser(
                    eq(Binder.getCallingPid()),
                    eq(Binder.getCallingUid()),
                    eq(fakeUser),
                    eq(false),
                    eq(ActivityManagerInternal.ALLOW_NON_FULL),
                    anyString(),
                    eq(TEST_PACKAGE)
            );
        }
    }

    @Test
    public void testCheckUid_pass() {
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE, 0, mContext.getUserId()))
                .thenReturn(Binder.getCallingUid());
        try {
            mStatusBarManagerService.requestAddTile(
                    TEST_COMPONENT,
                    TILE_LABEL,
                    mIcon,
                    mContext.getUserId(),
                    new Callback()
            );
        } catch (SecurityException e) {
            fail("No SecurityException should be thrown");
        }
    }

    @Test
    public void testCheckUid_pass_differentUser() {
        int otherUserUid = UserHandle.getUid(17, UserHandle.getAppId(Binder.getCallingUid()));
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE, 0, mContext.getUserId()))
                .thenReturn(otherUserUid);
        try {
            mStatusBarManagerService.requestAddTile(
                    TEST_COMPONENT,
                    TILE_LABEL,
                    mIcon,
                    mContext.getUserId(),
                    new Callback()
            );
        } catch (SecurityException e) {
            fail("No SecurityException should be thrown");
        }
    }

    @Test
    public void testCheckUid_fail() {
        when(mPackageManagerInternal.getPackageUid(TEST_PACKAGE, 0, mContext.getUserId()))
                .thenReturn(Binder.getCallingUid() + 1);
        try {
            mStatusBarManagerService.requestAddTile(
                    TEST_COMPONENT,
                    TILE_LABEL,
                    mIcon,
                    mContext.getUserId(),
                    new Callback()
            );
            fail("Should throw SecurityException");
        } catch (SecurityException e) {
            // pass
        }
    }

    @Test
    public void testCurrentUser_fail() {
        mockUidCheck();
        int user = 0;
        when(mActivityManagerInternal.getCurrentUserId()).thenReturn(user + 1);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        assertEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_NOT_CURRENT_USER,
                callback.mUserResponse);
    }

    @Test
    public void testCurrentUser_pass() {
        mockUidCheck();
        int user = 0;
        when(mActivityManagerInternal.getCurrentUserId()).thenReturn(user);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        assertNotEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_NOT_CURRENT_USER,
                callback.mUserResponse);
    }

    @Test
    public void testValidComponent_fail_noComponentFound() {
        int user = 10;
        mockUidCheck();
        mockCurrentUserCheck(user);
        IntentMatcher im = new IntentMatcher(
                new Intent(TileService.ACTION_QS_TILE).setComponent(TEST_COMPONENT));
        when(mPackageManagerInternal.resolveService(argThat(im), nullable(String.class), eq(0L),
                eq(user), anyInt())).thenReturn(null);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        assertEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_BAD_COMPONENT, callback.mUserResponse);
    }

    @Test
    public void testValidComponent_fail_notEnabled() {
        int user = 10;
        mockUidCheck();
        mockCurrentUserCheck(user);

        ResolveInfo r = makeResolveInfo();
        r.serviceInfo.permission = Manifest.permission.BIND_QUICK_SETTINGS_TILE;

        IntentMatcher im = new IntentMatcher(
                new Intent(TileService.ACTION_QS_TILE).setComponent(TEST_COMPONENT));
        when(mPackageManagerInternal.resolveService(argThat(im), nullable(String.class), eq(0L),
                eq(user), anyInt())).thenReturn(r);
        when(mPackageManagerInternal.getComponentEnabledSetting(TEST_COMPONENT,
                Binder.getCallingUid(), user)).thenReturn(
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        assertEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_BAD_COMPONENT, callback.mUserResponse);
    }

    @Test
    public void testValidComponent_fail_noPermission() {
        int user = 10;
        mockUidCheck();
        mockCurrentUserCheck(user);

        ResolveInfo r = makeResolveInfo();

        IntentMatcher im = new IntentMatcher(
                new Intent(TileService.ACTION_QS_TILE).setComponent(TEST_COMPONENT));
        when(mPackageManagerInternal.resolveService(argThat(im), nullable(String.class), eq(0L),
                eq(user), anyInt())).thenReturn(r);
        when(mPackageManagerInternal.getComponentEnabledSetting(TEST_COMPONENT,
                Binder.getCallingUid(), user)).thenReturn(
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        assertEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_BAD_COMPONENT, callback.mUserResponse);
    }

    @Test
    public void testValidComponent_fail_notExported() {
        int user = 10;
        mockUidCheck();
        mockCurrentUserCheck(user);

        ResolveInfo r = makeResolveInfo();
        r.serviceInfo.permission = Manifest.permission.BIND_QUICK_SETTINGS_TILE;
        r.serviceInfo.exported = false;

        IntentMatcher im = new IntentMatcher(
                new Intent(TileService.ACTION_QS_TILE).setComponent(TEST_COMPONENT));
        when(mPackageManagerInternal.resolveService(argThat(im), nullable(String.class), eq(0L),
                eq(user), anyInt())).thenReturn(r);
        when(mPackageManagerInternal.getComponentEnabledSetting(TEST_COMPONENT,
                Binder.getCallingUid(), user)).thenReturn(
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        assertEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_BAD_COMPONENT, callback.mUserResponse);
    }

    @Test
    public void testValidComponent_pass() {
        int user = 10;
        mockUidCheck();
        mockCurrentUserCheck(user);

        ResolveInfo r = makeResolveInfo();
        r.serviceInfo.permission = Manifest.permission.BIND_QUICK_SETTINGS_TILE;
        r.serviceInfo.exported = true;

        IntentMatcher im = new IntentMatcher(
                new Intent(TileService.ACTION_QS_TILE).setComponent(TEST_COMPONENT));
        when(mPackageManagerInternal.resolveService(argThat(im), nullable(String.class), eq(0L),
                eq(user), anyInt())).thenReturn(r);
        when(mPackageManagerInternal.getComponentEnabledSetting(TEST_COMPONENT,
                Binder.getCallingUid(), user)).thenReturn(
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        assertNotEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_BAD_COMPONENT,
                callback.mUserResponse);
    }

    @Test
    public void testAppInForeground_fail() {
        int user = 10;
        mockUidCheck();
        mockCurrentUserCheck(user);
        mockComponentInfo(user);

        when(mActivityManagerInternal.getUidProcessState(Binder.getCallingUid())).thenReturn(
                PROCESS_STATE_FOREGROUND_SERVICE);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        assertEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_APP_NOT_IN_FOREGROUND,
                callback.mUserResponse);
    }

    @Test
    public void testAppInForeground_pass() {
        int user = 10;
        mockUidCheck();
        mockCurrentUserCheck(user);
        mockComponentInfo(user);

        when(mActivityManagerInternal.getUidProcessState(Binder.getCallingUid())).thenReturn(
                PROCESS_STATE_TOP);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        assertNotEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_APP_NOT_IN_FOREGROUND,
                callback.mUserResponse);
    }

    @Test
    public void testRequestToStatusBar() throws RemoteException {
        int user = 10;
        mockEverything(user);

        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user,
                new Callback());

        verify(mMockStatusBar).requestAddTile(
                eq(Binder.getCallingUid()),
                eq(TEST_COMPONENT),
                eq(APP_NAME),
                eq(TILE_LABEL),
                eq(mIcon),
                any()
        );
    }

    @Test
    public void testRequestInProgress_samePackage() throws RemoteException {
        int user = 10;
        mockEverything(user);

        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user,
                new Callback());

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        assertEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_REQUEST_IN_PROGRESS,
                callback.mUserResponse);
    }

    @Test
    public void testRequestInProgress_differentPackage() throws RemoteException {
        int user = 10;
        mockEverything(user);
        ComponentName otherComponent = new ComponentName("a", "b");
        mockUidCheck(otherComponent.getPackageName());
        mockComponentInfo(user, otherComponent);

        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user,
                new Callback());

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(otherComponent, TILE_LABEL, mIcon, user, callback);

        assertNotEquals(StatusBarManager.TILE_ADD_REQUEST_ERROR_REQUEST_IN_PROGRESS,
                callback.mUserResponse);
    }

    @Test
    public void testResponseForwardedToCallback_tileAdded() throws RemoteException {
        int user = 10;
        mockEverything(user);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        verify(mMockStatusBar).requestAddTile(
                eq(Binder.getCallingUid()),
                eq(TEST_COMPONENT),
                eq(APP_NAME),
                eq(TILE_LABEL),
                eq(mIcon),
                mAddTileResultCallbackCaptor.capture()
        );

        mAddTileResultCallbackCaptor.getValue().onTileRequest(
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED);
        assertEquals(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED, callback.mUserResponse);
    }

    @Test
    public void testResponseForwardedToCallback_tileNotAdded() throws RemoteException {
        int user = 10;
        mockEverything(user);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        verify(mMockStatusBar).requestAddTile(
                eq(Binder.getCallingUid()),
                eq(TEST_COMPONENT),
                eq(APP_NAME),
                eq(TILE_LABEL),
                eq(mIcon),
                mAddTileResultCallbackCaptor.capture()
        );

        mAddTileResultCallbackCaptor.getValue().onTileRequest(
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED);
        assertEquals(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED,
                callback.mUserResponse);
    }

    @Test
    public void testResponseForwardedToCallback_tileAlreadyAdded() throws RemoteException {
        int user = 10;
        mockEverything(user);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        verify(mMockStatusBar).requestAddTile(
                eq(Binder.getCallingUid()),
                eq(TEST_COMPONENT),
                eq(APP_NAME),
                eq(TILE_LABEL),
                eq(mIcon),
                mAddTileResultCallbackCaptor.capture()
        );

        mAddTileResultCallbackCaptor.getValue().onTileRequest(
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED);
        assertEquals(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED,
                callback.mUserResponse);
    }

    @Test
    public void testResponseForwardedToCallback_dialogDismissed() throws RemoteException {
        int user = 10;
        mockEverything(user);

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        verify(mMockStatusBar).requestAddTile(
                eq(Binder.getCallingUid()),
                eq(TEST_COMPONENT),
                eq(APP_NAME),
                eq(TILE_LABEL),
                eq(mIcon),
                mAddTileResultCallbackCaptor.capture()
        );

        mAddTileResultCallbackCaptor.getValue().onTileRequest(
                StatusBarManager.TILE_ADD_REQUEST_RESULT_DIALOG_DISMISSED);
        // This gets translated to TILE_NOT_ADDED
        assertEquals(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED,
                callback.mUserResponse);
    }

    @Test
    public void testInstaDenialAfterManyDenials() throws RemoteException {
        int user = 10;
        mockEverything(user);

        for (int i = 0; i < TileRequestTracker.MAX_NUM_DENIALS; i++) {
            mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user,
                    new Callback());

            verify(mMockStatusBar, times(i + 1)).requestAddTile(
                    eq(Binder.getCallingUid()),
                    eq(TEST_COMPONENT),
                    eq(APP_NAME),
                    eq(TILE_LABEL),
                    eq(mIcon),
                    mAddTileResultCallbackCaptor.capture()
            );
            mAddTileResultCallbackCaptor.getValue().onTileRequest(
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED);
        }

        Callback callback = new Callback();
        mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user, callback);

        // Only called MAX_NUM_DENIALS times
        verify(mMockStatusBar, times(TileRequestTracker.MAX_NUM_DENIALS)).requestAddTile(
                anyInt(),
                any(),
                any(),
                any(),
                any(),
                mAddTileResultCallbackCaptor.capture()
        );
        assertEquals(StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED,
                callback.mUserResponse);
    }

    @Test
    public void testDialogDismissalNotCountingAgainstDenials() throws RemoteException {
        int user = 10;
        mockEverything(user);

        for (int i = 0; i < TileRequestTracker.MAX_NUM_DENIALS * 2; i++) {
            mStatusBarManagerService.requestAddTile(TEST_COMPONENT, TILE_LABEL, mIcon, user,
                    new Callback());

            verify(mMockStatusBar, times(i + 1)).requestAddTile(
                    eq(Binder.getCallingUid()),
                    eq(TEST_COMPONENT),
                    eq(APP_NAME),
                    eq(TILE_LABEL),
                    eq(mIcon),
                    mAddTileResultCallbackCaptor.capture()
            );
            mAddTileResultCallbackCaptor.getValue().onTileRequest(
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_DIALOG_DISMISSED);
        }
    }

    @Test
    public void testSetNavBarMode_setsModeKids() throws Exception {
        mContext.setMockPackageManager(mPackageManager);
        when(mPackageManager.getPackageInfo(anyString(),
                any(PackageManager.PackageInfoFlags.class))).thenReturn(new PackageInfo());
        int navBarModeKids = StatusBarManager.NAV_BAR_MODE_KIDS;

        mStatusBarManagerService.setNavBarMode(navBarModeKids);

        assertEquals(navBarModeKids, mStatusBarManagerService.getNavBarMode());
        verify(mOverlayManager).setEnabledExclusiveInCategory(anyString(), anyInt());
    }

    @Test
    public void testSetNavBarMode_setsModeGestural() throws Exception {
        when(mOverlayManager.getDefaultOverlayPackages())
                .thenReturn(new String[]{NAV_BAR_MODE_GESTURAL_OVERLAY});
        when(mPackageManager.getPackageInfo(eq(NAV_BAR_MODE_GESTURAL_OVERLAY),
                any(PackageManager.PackageInfoFlags.class))).thenReturn(new PackageInfo());
        int navBarModeNone = StatusBarManager.NAV_BAR_MODE_DEFAULT;

        mStatusBarManagerService.setNavBarMode(navBarModeNone);

        assertEquals(navBarModeNone, mStatusBarManagerService.getNavBarMode());
        verify(mOverlayManager)
                .setEnabledExclusiveInCategory(eq(NAV_BAR_MODE_GESTURAL_OVERLAY), anyInt());
    }

    @Test
    public void testSetNavBarMode_invalidInputThrowsError() throws RemoteException {
        int navBarModeInvalid = -1;

        assertThrows(IllegalArgumentException.class,
                () -> mStatusBarManagerService.setNavBarMode(navBarModeInvalid));
        verify(mOverlayManager, never()).setEnabledExclusiveInCategory(anyString(), anyInt());
    }

    @Test
    public void testSetNavBarMode_noPackageDoesNotEnable() throws Exception {
        mContext.setMockPackageManager(mPackageManager);
        when(mPackageManager.getPackageInfo(anyString(),
                any(PackageManager.PackageInfoFlags.class))).thenReturn(null);
        int navBarModeKids = StatusBarManager.NAV_BAR_MODE_KIDS;

        mStatusBarManagerService.setNavBarMode(navBarModeKids);

        assertEquals(navBarModeKids, mStatusBarManagerService.getNavBarMode());
        verify(mOverlayManager, never()).setEnabledExclusiveInCategory(anyString(), anyInt());
    }

    @Test
    public void testGetDisableFlags() throws Exception {
        String packageName = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        mStatusBarManagerService.disable(DISABLE_NONE, mMockStatusBar, packageName);
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
    }

    @Test
    public void testDisableForAllDisplays() throws Exception {
        int user1Id = 0;
        mockUidCheck();
        mockCurrentUserCheck(user1Id);

        mStatusBarManagerService.onDisplayAdded(SECONDARY_DISPLAY_ID);

        int expectedFlags = DISABLE_MASK & DISABLE_BACK;
        String pkg = mContext.getPackageName();

        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, user1Id)[0]);

        // disable
        mStatusBarManagerService.disable(expectedFlags, mMockStatusBar, pkg);

        verify(mMockStatusBar, never()).disableForAllDisplays(any());
        verify(mMockStatusBar).disable(eq(0), eq(expectedFlags), eq(0));
    }

    @Test
    public void testSetHomeDisabled() throws Exception {
        int expectedFlags = DISABLE_MASK & DISABLE_HOME;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        // disable
        mStatusBarManagerService.disable(expectedFlags, mMockStatusBar, pkg);
        // check that disable works
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
    }

    @Test
    public void testSetSystemInfoDisabled() throws Exception {
        int expectedFlags = DISABLE_MASK & DISABLE_SYSTEM_INFO;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        // disable
        mStatusBarManagerService.disable(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
    }

    @Test
    public void testSetRecentDisabled() throws Exception {
        int expectedFlags = DISABLE_MASK & DISABLE_RECENT;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        // disable
        mStatusBarManagerService.disable(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
    }

    @Test
    public void testSetBackDisabled() throws Exception {
        int expectedFlags = DISABLE_MASK & DISABLE_BACK;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        // disable
        mStatusBarManagerService.disable(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
    }

    @Test
    public void testSetClockDisabled() throws Exception {
        int expectedFlags = DISABLE_MASK & DISABLE_CLOCK;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        // disable home
        mStatusBarManagerService.disable(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
    }

    @Test
    public void testSetSearchDisabled() throws Exception {
        int expectedFlags = DISABLE_MASK & DISABLE_SEARCH;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE, mStatusBarManagerService.getDisableFlags(mMockStatusBar,
                userId)[0]);
        // disable
        mStatusBarManagerService.disable(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
    }

    @Test
    public void testDisable2ForAllDisplays() throws Exception {
        int user1Id = 0;
        mockUidCheck();
        mockCurrentUserCheck(user1Id);

        mStatusBarManagerService.onDisplayAdded(SECONDARY_DISPLAY_ID);

        int expectedFlags = DISABLE2_MASK & DISABLE2_NOTIFICATION_SHADE;
        String pkg = mContext.getPackageName();

        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, user1Id)[0]);

        // disable
        mStatusBarManagerService.disable2(expectedFlags, mMockStatusBar, pkg);

        verify(mMockStatusBar, never()).disableForAllDisplays(any());
        verify(mMockStatusBar).disable(eq(0), eq(0), eq(expectedFlags));
    }

    @Test
    public void testSetQuickSettingsDisabled2() throws Exception {
        int expectedFlags = DISABLE2_MASK & DISABLE2_QUICK_SETTINGS;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE2_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
        // disable
        mStatusBarManagerService.disable2(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
    }

    @Test
    public void testSetSystemIconsDisabled2() throws Exception {
        int expectedFlags = DISABLE2_MASK & DISABLE2_QUICK_SETTINGS;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE, mStatusBarManagerService.getDisableFlags(mMockStatusBar,
                userId)[1]);
        // disable
        mStatusBarManagerService.disable2(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
    }

    @Test
    public void testSetNotificationShadeDisabled2() throws Exception {
        int expectedFlags = DISABLE2_MASK & DISABLE2_NOTIFICATION_SHADE;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE, mStatusBarManagerService.getDisableFlags(mMockStatusBar,
                userId)[1]);
        // disable
        mStatusBarManagerService.disable2(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
    }


    @Test
    public void testSetGlobalActionsDisabled2() throws Exception {
        int expectedFlags = DISABLE2_MASK & DISABLE2_GLOBAL_ACTIONS;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE, mStatusBarManagerService.getDisableFlags(mMockStatusBar,
                userId)[1]);
        // disable
        mStatusBarManagerService.disable2(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
    }

    @Test
    public void testSetRotateSuggestionsDisabled2() throws Exception {
        int expectedFlags = DISABLE2_MASK & DISABLE2_ROTATE_SUGGESTIONS;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
        // disable
        mStatusBarManagerService.disable2(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
    }

    @Test
    public void testSetTwoDisable2Flags() throws Exception {
        int expectedFlags = DISABLE2_MASK & DISABLE2_ROTATE_SUGGESTIONS & DISABLE2_QUICK_SETTINGS;
        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
        // disable
        mStatusBarManagerService.disable2(expectedFlags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
    }

    @Test
    public void testSetTwoDisableFlagsRemoveOne() throws Exception {
        int twoFlags = DISABLE_MASK & DISABLE_HOME & DISABLE_BACK;
        int expectedFlag = DISABLE_MASK & DISABLE_HOME;

        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        // disable
        mStatusBarManagerService.disable(twoFlags, mMockStatusBar, pkg);
        mStatusBarManagerService.disable(DISABLE_NONE, mMockStatusBar, pkg);
        mStatusBarManagerService.disable(expectedFlag, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlag,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
    }

    @Test
    public void testSetTwoDisable2FlagsRemoveOne() throws Exception {
        int twoFlags = DISABLE2_MASK & DISABLE2_ROTATE_SUGGESTIONS & DISABLE2_QUICK_SETTINGS;
        int expectedFlag = DISABLE2_MASK & DISABLE2_QUICK_SETTINGS;

        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE, mStatusBarManagerService.getDisableFlags(mMockStatusBar,
                userId)[1]);
        // disable
        mStatusBarManagerService.disable2(twoFlags, mMockStatusBar, pkg);
        mStatusBarManagerService.disable2(DISABLE2_NONE, mMockStatusBar, pkg);
        mStatusBarManagerService.disable2(expectedFlag, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(expectedFlag,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
    }

    @Test
    public void testDisableBothFlags() throws Exception {
        int disableFlags = DISABLE_MASK & DISABLE_BACK & DISABLE_HOME;
        int disable2Flags = DISABLE2_MASK & DISABLE2_QUICK_SETTINGS & DISABLE2_ROTATE_SUGGESTIONS;

        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE, mStatusBarManagerService.getDisableFlags(mMockStatusBar,
                userId)[0]);
        assertEquals(DISABLE2_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
        // disable
        mStatusBarManagerService.disable(disableFlags, mMockStatusBar, pkg);
        mStatusBarManagerService.disable2(disable2Flags, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(disableFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        assertEquals(disable2Flags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
    }

    @Test
    public void testDisableBothFlagsEnable1Flags() throws Exception {
        int disableFlags = DISABLE_MASK & DISABLE_BACK & DISABLE_HOME;
        int disable2Flags = DISABLE2_MASK & DISABLE2_QUICK_SETTINGS & DISABLE2_ROTATE_SUGGESTIONS;

        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        assertEquals(DISABLE2_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
        // disable
        mStatusBarManagerService.disable(disableFlags, mMockStatusBar, pkg);
        mStatusBarManagerService.disable2(disable2Flags, mMockStatusBar, pkg);
        // re-enable one
        mStatusBarManagerService.disable(DISABLE_NONE, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        assertEquals(disable2Flags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
    }

    @Test
    public void testDisableBothFlagsEnable2Flags() throws Exception {
        int disableFlags = DISABLE_MASK & DISABLE_BACK & DISABLE_HOME;
        int disable2Flags = DISABLE2_MASK & DISABLE2_QUICK_SETTINGS & DISABLE2_ROTATE_SUGGESTIONS;

        String pkg = mContext.getPackageName();
        int userId = 0;
        mockUidCheck();
        mockCurrentUserCheck(userId);
        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        assertEquals(DISABLE2_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
        // disable
        mStatusBarManagerService.disable(disableFlags, mMockStatusBar, pkg);
        mStatusBarManagerService.disable2(disable2Flags, mMockStatusBar, pkg);
        // re-enable one
        mStatusBarManagerService.disable2(DISABLE_NONE, mMockStatusBar, pkg);
        // check that right flag is disabled
        assertEquals(disableFlags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[0]);
        assertEquals(DISABLE2_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, userId)[1]);
    }

    @Test
    public void testDifferentUsersDisable() throws Exception {
        int user1Id = 0;
        mockUidCheck();
        mockCurrentUserCheck(user1Id);
        int user2Id = 14;
        mockComponentInfo(user2Id);
        mockEverything(user2Id);

        int expectedUser1Flags = DISABLE_MASK & DISABLE_BACK;
        int expectedUser2Flags = DISABLE_MASK & DISABLE_HOME;
        String pkg = mContext.getPackageName();

        // before disabling
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, user1Id)[0]);
        assertEquals(DISABLE_NONE,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, user2Id)[0]);
        // disable
        mStatusBarManagerService.disableForUser(expectedUser1Flags, mMockStatusBar, pkg, user1Id);
        mStatusBarManagerService.disableForUser(expectedUser2Flags, mMockStatusBar, pkg, user2Id);
        // check that right flag is disabled
        assertEquals(expectedUser1Flags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, user1Id)[0]);
        assertEquals(expectedUser2Flags,
                mStatusBarManagerService.getDisableFlags(mMockStatusBar, user2Id)[0]);
    }

    @Test
    public void testGlobalActionsDisabled_showGlobalActionsFromApp_disabledImmediate()
            throws Exception {
        String pkg = mContext.getPackageName();
        // disable
        mStatusBarManagerService.disable2(
                DISABLE2_MASK & DISABLE2_GLOBAL_ACTIONS,
                mMockStatusBar,
                pkg
        );
        // check that false is returned
        try {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .adoptShellPermissionIdentity(Manifest.permission.SHOW_POWER_MENU_PRIVILEGED);
            AndroidFuture<Integer> future = new AndroidFuture<>();

            mStatusBarManagerService.showGlobalActionsFromApp(future);
            assertEquals(StatusBarManager.SHOW_POWER_MENU_RESULT_DISABLED,
                    (int) future.getNow(-1000));
        } finally {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .dropShellPermissionIdentity();
        }
    }

    @Test
    public void showGlobalActionsFromApp_callsStatusBar() throws Exception {
        try {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .adoptShellPermissionIdentity(Manifest.permission.SHOW_POWER_MENU_PRIVILEGED);
            AndroidFuture<Integer> future = new AndroidFuture<>();

            mStatusBarManagerService.showGlobalActionsFromApp(future);
            verify(mMockStatusBar).showGlobalActionsMenu();
        } finally {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .dropShellPermissionIdentity();
        }
    }

    @Test
    public void showGlobalActionsFromApp_statusBarNoResponse_timeout() throws Exception {
        try {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .adoptShellPermissionIdentity(Manifest.permission.SHOW_POWER_MENU_PRIVILEGED);
            AndroidFuture<Integer> future = new AndroidFuture<>();

            mStatusBarManagerService.showGlobalActionsFromApp(future);
            assertThrows(TimeoutException.class, () -> future.get(1, TimeUnit.SECONDS));
        } finally {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .dropShellPermissionIdentity();
        }
    }

    @Test
    public void showGlobalActionsFromApp_powerMenuShowing_showingImmediately() throws Exception {
        try {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .adoptShellPermissionIdentity(Manifest.permission.SHOW_POWER_MENU_PRIVILEGED);
            AndroidFuture<Integer> future = new AndroidFuture<>();
            mStatusBarManagerService.onGlobalActionsShown();

            mStatusBarManagerService.showGlobalActionsFromApp(future);
            assertEquals(StatusBarManager.SHOW_POWER_MENU_RESULT_SHOWING,
                    (int) future.getNow(-1000));
        } finally {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .dropShellPermissionIdentity();
        }
    }

    @Test
    public void showGlobalActionsFromApp_powerMenuShows_thenReturnsTrue() throws Exception {
        try {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .adoptShellPermissionIdentity(Manifest.permission.SHOW_POWER_MENU_PRIVILEGED);
            AndroidFuture<Integer> future = new AndroidFuture<>();

            mStatusBarManagerService.showGlobalActionsFromApp(future);

            // Not done yet
            assertFalse(future.isDone());

            mStatusBarManagerService.onGlobalActionsShown();
            assertEquals(StatusBarManager.SHOW_POWER_MENU_RESULT_SHOWING,
                    (int) future.getNow(-1000));
        } finally {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .dropShellPermissionIdentity();
        }
    }



    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_okCall_delegatesToStatusBar() throws RemoteException {
        int userId = 0;
        mockUidCheck();
        enableAgentTaskFeature(TEST_PACKAGE, userId);
        AgentTaskUpdate update = createSimpleAgentTaskUpdate();

        mStatusBarManagerService.setAgentTask(TEST_PACKAGE, update, mMockAgentTaskCallback, userId);

        verify(mMockStatusBar)
                .setAgentTask(eq(update), eq(mMockAgentTaskCallback), eq(TEST_PACKAGE), eq(userId));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_handleIncomingUserThrows_fails() throws RemoteException {
        int userId = 10;
        enableAgentTaskFeature(TEST_PACKAGE, userId);
        AgentTaskUpdate update = createSimpleAgentTaskUpdate();
        when(mActivityManagerInternal.handleIncomingUser(anyInt(), anyInt(), eq(userId),
                anyBoolean(),
                anyInt(), anyString(), eq(TEST_PACKAGE)))
                .thenThrow(new SecurityException("Fake security exception"));

        assertThrows(SecurityException.class, () ->
                mStatusBarManagerService.setAgentTask(TEST_PACKAGE, update, mMockAgentTaskCallback,
                        userId));

        verify(mMockStatusBar, never()).setAgentTask(any(), any(), any(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_stateIconuriPermissionCheckFails_throwsSecurityException()
            throws RemoteException {
        int userId = 0;
        mockUidCheck();
        enableAgentTaskFeature(TEST_PACKAGE, userId);
        Uri badUri = Uri.parse("content://bad_provider/icon");
        Icon uriIcon = Icon.createWithContentUri(badUri);
        AgentTaskState state = new AgentTaskState.Builder(uriIcon, "description")
                .setClickAction(createPendingIntent())
                .build();
        AgentTaskUpdate update = new AgentTaskUpdate.Builder().setAgentTaskState(state).build();

        // Mock UriGrantsManagerInternal to throw SecurityException for this URI
        when(mUriGrantsManagerInternal.checkGrantUriPermission(
                anyInt(),
                nullable(String.class),
                eq(badUri),
                eq(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                anyInt()
        )).thenThrow(new SecurityException("No permission to URI"));

        assertThrows(SecurityException.class, () ->
                mStatusBarManagerService.setAgentTask(TEST_PACKAGE, update, mMockAgentTaskCallback,
                        userId));

        verify(mMockStatusBar, never()).setAgentTask(any(), any(), any(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_eventBackgroundUriPermissionCheckFails_throwsSecurityException()
            throws RemoteException {
        int userId = 0;
        enableAgentTaskFeature(TEST_PACKAGE, userId);
        Uri badUri = Uri.parse("content://bad_provider/icon");
        Icon uriIcon = Icon.createWithContentUri(badUri);
        AgentTaskEvent event = new AgentTaskEvent.Builder("text")
                .setClickAction(createPendingIntent())
                .setTextBackground(uriIcon)
                .build();
        AgentTaskUpdate update = new AgentTaskUpdate.Builder().setAgentTaskEvent(event).build();

        // Mock UriGrantsManagerInternal to throw SecurityException for this URI
        when(mUriGrantsManagerInternal.checkGrantUriPermission(
                anyInt(),
                nullable(String.class),
                eq(badUri),
                eq(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                anyInt()
        )).thenThrow(new SecurityException("No permission to URI"));

        assertThrows(SecurityException.class, () ->
                mStatusBarManagerService.setAgentTask(TEST_PACKAGE, update, mMockAgentTaskCallback,
                        userId));

        verify(mMockStatusBar, never()).setAgentTask(any(), any(), any(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_eventIconUriPermissionCheckFails_throwsSecurityException()
            throws RemoteException {
        int userId = 0;
        enableAgentTaskFeature(TEST_PACKAGE, userId);
        Uri badUri = Uri.parse("content://bad_provider/icon");
        Icon uriIcon = Icon.createWithContentUri(badUri);
        AgentTaskEvent event = new AgentTaskEvent.Builder("text")
                .setIcon(uriIcon)
                .build();
        AgentTaskUpdate update = new AgentTaskUpdate.Builder().setAgentTaskEvent(event).build();

        // Mock UriGrantsManagerInternal to throw SecurityException for this URI
        when(mUriGrantsManagerInternal.checkGrantUriPermission(
                anyInt(),
                nullable(String.class),
                eq(badUri),
                eq(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                anyInt()
        )).thenThrow(new SecurityException("No permission to URI"));

        assertThrows(SecurityException.class, () ->
                mStatusBarManagerService.setAgentTask(TEST_PACKAGE, update, mMockAgentTaskCallback,
                        userId));

        verify(mMockStatusBar, never()).setAgentTask(any(), any(), any(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_uriPermissionCheckPasses_delegatesToStatusBar()
            throws RemoteException {
        int userId = 0;
        mockUidCheck();
        enableAgentTaskFeature(TEST_PACKAGE, userId);
        Uri goodUri = Uri.parse("content://good_provider/icon");
        Icon uriIcon = Icon.createWithContentUri(goodUri);
        AgentTaskState state = new AgentTaskState.Builder(uriIcon, "description").build();
        AgentTaskUpdate update = new AgentTaskUpdate.Builder().setAgentTaskState(state).build();

        // Mock UriGrantsManagerInternal to succeed (do nothing)
        when(mUriGrantsManagerInternal.checkGrantUriPermission(
                anyInt(),
                nullable(String.class),
                eq(goodUri),
                eq(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                anyInt()
        )).thenReturn(0);

        mStatusBarManagerService.setAgentTask(TEST_PACKAGE, update, mMockAgentTaskCallback, userId);

        verify(mMockStatusBar)
                .setAgentTask(eq(update), eq(mMockAgentTaskCallback), eq(TEST_PACKAGE), eq(userId));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testCanSetAgentTask_returnsTrue() {
        int userId = 0;
        mockUidCheck();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 1,
                /* userId= */ userId
        );

        mockPackageAsAssistant(TEST_PACKAGE, userId);

        mockQueriedActivitiesForAgentTask(TEST_PACKAGE, userId);

        assertTrue(mStatusBarManagerService.canSetAgentTask(TEST_PACKAGE, userId));
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_flagDisabled_invokesOnErrorAndReturns() throws RemoteException {
        int userId = 0;
        mockUidCheck();
        AgentTaskUpdate update = createSimpleAgentTaskUpdate();

        mStatusBarManagerService.setAgentTask(TEST_PACKAGE, update, mMockAgentTaskCallback, userId);

        verify(mMockAgentTaskCallback).onError(
                "Package " + TEST_PACKAGE + " cannot currently set agent tasks for user "
                        + userId);
        verify(mMockStatusBar, never()).setAgentTask(any(), any(), any(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_featureUnsupported_invokesOnErrorAndReturns()
            throws RemoteException {
        int userId = 0;
        mockUidCheck();
        AgentTaskUpdate update = createSimpleAgentTaskUpdate();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                false
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 1,
                userId
        );
        mockPackageAsAssistant(TEST_PACKAGE, userId);

        mStatusBarManagerService.setAgentTask(
                TEST_PACKAGE,
                update,
                mMockAgentTaskCallback,
                userId
        );

        verify(mMockAgentTaskCallback).onError(
                "Package " + TEST_PACKAGE + " cannot currently set agent tasks for user " + userId
        );
        verify(mMockStatusBar, never()).setAgentTask(any(), any(), any(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_settingDisabled_invokesOnErrorAndReturns()
            throws RemoteException {
        int userId = 0;
        mockUidCheck();
        AgentTaskUpdate update = createSimpleAgentTaskUpdate();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 0,
                userId
        );
        mockPackageAsAssistant(TEST_PACKAGE, userId);

        mStatusBarManagerService.setAgentTask(
                TEST_PACKAGE,
                update,
                mMockAgentTaskCallback,
                userId
        );

        verify(mMockAgentTaskCallback).onError(
                "Package " + TEST_PACKAGE + " cannot currently set agent tasks for user " + userId
        );
        verify(mMockStatusBar, never()).setAgentTask(any(), any(), any(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_packageNotAssistant_invokesOnErrorAndReturns()
            throws RemoteException {
        int userId = 0;
        mockUidCheck();
        AgentTaskUpdate update = createSimpleAgentTaskUpdate();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 1,
                userId
        );
        // By default in setup, no package is assistant

        mStatusBarManagerService.setAgentTask(
                TEST_PACKAGE,
                update,
                mMockAgentTaskCallback,
                userId
        );

        verify(mMockAgentTaskCallback).onError(
                "Package " + TEST_PACKAGE + " cannot currently set agent tasks for user " + userId
        );
        verify(mMockStatusBar, never()).setAgentTask(any(), any(), any(), anyInt());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testSetAgentTask_otherPackageAssistant_invokesOnErrorAndReturns()
            throws RemoteException {
        int userId = 0;
        mockUidCheck();
        AgentTaskUpdate update = createSimpleAgentTaskUpdate();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 1,
                userId
        );
        mockPackageAsAssistant("bad_package", userId);

        mStatusBarManagerService.setAgentTask(
                TEST_PACKAGE,
                update,
                mMockAgentTaskCallback,
                userId
        );

        verify(mMockAgentTaskCallback).onError(
                "Package " + TEST_PACKAGE + " cannot currently set agent tasks for user " + userId
        );
        verify(mMockStatusBar, never()).setAgentTask(any(), any(), any(), anyInt());
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testCanSetAgentTask_flagDisabled_returnsFalse() {
        mockUidCheck();
        enableAgentTaskFeature(TEST_PACKAGE, 0);

        assertFalse(mStatusBarManagerService.canSetAgentTask(TEST_PACKAGE, 0));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testCanSetAgentTask_featureDisabled_returnsFalse() {
        int userId = 0;
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                false
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 1,
                /* userId= */ userId
        );
        mockPackageAsAssistant(TEST_PACKAGE, userId);

        assertFalse(mStatusBarManagerService.canSetAgentTask(TEST_PACKAGE, userId));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testCanSetAgentTask_settingDisabled_returnsFalse() {
        int userId = 0;
        mockUidCheck();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 0,
                /* userId= */ userId
        );
        mockPackageAsAssistant(TEST_PACKAGE, userId);

        assertFalse(mStatusBarManagerService.canSetAgentTask(TEST_PACKAGE, 0));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testCanSetAgentTask_packageNotSetAsAssistant_returnsFalse() {
        int userId = 0;
        mockUidCheck();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 1,
                /* userId= */ userId
        );
        // By default in setup, no package is assistant

        assertFalse(mStatusBarManagerService.canSetAgentTask(TEST_PACKAGE, 0));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testCanSetAgentTask_noDefaultActivity_returnsFalse() {
        int userId = 0;
        mockUidCheck();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 1,
                /* userId= */ userId
        );
        mockPackageAsAssistant(TEST_PACKAGE, userId);
        // By default in setup, no activity declares the intent action

        assertFalse(mStatusBarManagerService.canSetAgentTask(TEST_PACKAGE, 0));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testIsAgentTaskFeatureSupported_returnsTrue() {
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );

        assertTrue(mStatusBarManagerService.isAgentTaskFeatureSupported());
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testIsAgentTaskFeatureSupported_flagDisabled_returnsFalse() {
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );

        assertFalse(mStatusBarManagerService.isAgentTaskFeatureSupported());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testIsAgentTaskFeatureSupported_featureDisabled_returnsFalse() {
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                false
        );

        assertFalse(mStatusBarManagerService.isAgentTaskFeatureSupported());
    }

    @Test
    @DisableFlags(Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testIsAgentTaskLaunchSupported_flagDisabled_returnsFalse() {
        assertFalse(mStatusBarManagerService.doesAgentTaskSupportLaunching());
    }

    @Test
    @EnableFlags(Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testIsAgentTaskLaunchSupported_featureDisabled_returnsFalse() {
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                false
        );
        assertFalse(mStatusBarManagerService.doesAgentTaskSupportLaunching());
    }

    @Test
    @EnableFlags(Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testIsAgentTaskLaunchSupported_launchUnsupported_returnsFalse() {
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_doesAgentTaskFeatureSupportLaunching,
                false
        );
        assertFalse(mStatusBarManagerService.doesAgentTaskSupportLaunching());
    }

    @Test
    @EnableFlags(Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testIsAgentTaskLaunchSupported_launchSupported_returnsTrue() {
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_doesAgentTaskFeatureSupportLaunching,
                true
        );
        assertTrue(mStatusBarManagerService.doesAgentTaskSupportLaunching());
    }

    @Test
    @EnableFlags(Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testNullAgentTask_ok() throws RemoteException {
        int userId = 0;
        enableAgentTaskFeature(TEST_PACKAGE, userId);
        mockUidCheck();

        mStatusBarManagerService.setAgentTask(TEST_PACKAGE, null, mMockAgentTaskCallback, userId);

        verify(mMockStatusBar)
                .setAgentTask(isNull(), eq(mMockAgentTaskCallback), eq(TEST_PACKAGE), eq(userId));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testGetAgentStateScreenLocation_eligible_invokesStatusBar() throws RemoteException {
        int userId = 23;
        int displayId = 0;
        mockUidCheck();
        enableAgentTaskFeature(TEST_PACKAGE, userId);

        AndroidFuture<Rect> future = new AndroidFuture<Rect>();
        mStatusBarManagerService.getAgentStateScreenLocation(
                TEST_PACKAGE, userId, displayId, future);

        verify(mMockStatusBar).getAgentStateScreenLocation(
                eq(displayId), any(IAgentStateScreenLocationCallback.class));
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testGetAgentStateScreenLocation_flagDisabled_throwsException()
            throws RemoteException {
        int userId = 23;
        int displayId = 0;
        mockUidCheck();
        enableAgentTaskFeature(TEST_PACKAGE, userId);

        AndroidFuture<Rect> future = new AndroidFuture<Rect>();
        mStatusBarManagerService.getAgentStateScreenLocation(
                TEST_PACKAGE, userId, displayId, future);

        ExecutionException e = assertThrows(ExecutionException.class,
                () -> future.get(1, TimeUnit.SECONDS));
        assertTrue(e.getCause() instanceof IllegalStateException);
        verify(mMockStatusBar, never()).getAgentStateScreenLocation(anyInt(), any());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testGetAgentStateScreenLocation_featureDisabled_throwsException()
            throws RemoteException {
        int userId = 23;
        int displayId = 0;
        mockUidCheck();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                false
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 1,
                /* userId= */ userId
        );
        mockPackageAsAssistant(TEST_PACKAGE, userId);

        AndroidFuture<Rect> future = new AndroidFuture<Rect>();
        mStatusBarManagerService.getAgentStateScreenLocation(
                TEST_PACKAGE, userId, displayId, future);

        ExecutionException e = assertThrows(ExecutionException.class,
                () -> future.get(1, TimeUnit.SECONDS));
        assertTrue(e.getCause() instanceof IllegalStateException);
        verify(mMockStatusBar, never()).getAgentStateScreenLocation(anyInt(), any());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testGetAgentStateScreenLocation_settingDisabled_throwsException()
            throws RemoteException {
        int userId = 23;
        int displayId = 0;
        mockUidCheck();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 0,
                /* userId= */ userId
        );
        mockPackageAsAssistant(TEST_PACKAGE, userId);

        AndroidFuture<Rect> future = new AndroidFuture<Rect>();
        mStatusBarManagerService.getAgentStateScreenLocation(
                TEST_PACKAGE, userId, displayId, future);

        ExecutionException e = assertThrows(ExecutionException.class,
                () -> future.get(1, TimeUnit.SECONDS));
        assertTrue(e.getCause() instanceof IllegalStateException);
        verify(mMockStatusBar, never()).getAgentStateScreenLocation(anyInt(), any());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testGetAgentStateScreenLocation_packageNotSetAsAssistant_throwsException()
            throws RemoteException {
        int userId = 23;
        int displayId = 0;
        mockUidCheck();
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 1,
                /* userId= */ userId
        );
        // By default in setup, no package is assistant

        AndroidFuture<Rect> future = new AndroidFuture<Rect>();
        mStatusBarManagerService.getAgentStateScreenLocation(
                TEST_PACKAGE, userId, displayId, future);

        ExecutionException e = assertThrows(ExecutionException.class,
                () -> future.get(1, TimeUnit.SECONDS));
        assertTrue(e.getCause() instanceof IllegalStateException);
        verify(mMockStatusBar, never()).getAgentStateScreenLocation(anyInt(), any());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testGetAgentStateScreenLocation_differentDisplayId_invokesStatusBar()
            throws RemoteException {
        int userId = 23;
        mockUidCheck();
        enableAgentTaskFeature(TEST_PACKAGE, userId);

        AndroidFuture<Rect> future = new AndroidFuture<Rect>();
        mStatusBarManagerService.getAgentStateScreenLocation(
                TEST_PACKAGE, userId, SECONDARY_DISPLAY_ID, future);

        verify(mMockStatusBar).getAgentStateScreenLocation(
                eq(SECONDARY_DISPLAY_ID), any(IAgentStateScreenLocationCallback.class));
    }

    private void mockUidCheck() {
        mockUidCheck(TEST_PACKAGE);
    }

    private void mockUidCheck(String packageName) {
        when(mPackageManagerInternal.getPackageUid(eq(packageName), anyLong(), anyInt()))
                .thenReturn(Binder.getCallingUid());
    }

    private void mockCurrentUserCheck(int user) {
        when(mActivityManagerInternal.getCurrentUserId()).thenReturn(user);
    }

    private void mockComponentInfo(int user) {
        mockComponentInfo(user, TEST_COMPONENT);
    }

    private ResolveInfo makeResolveInfo() {
        ResolveInfo r = new ResolveInfo();
        r.serviceInfo = new ServiceInfo();
        r.serviceInfo.applicationInfo = mApplicationInfo;
        return r;
    }

    private void mockComponentInfo(int user, ComponentName componentName) {
        ResolveInfo r = makeResolveInfo();
        r.serviceInfo.exported = true;
        r.serviceInfo.permission = Manifest.permission.BIND_QUICK_SETTINGS_TILE;

        IntentMatcher im = new IntentMatcher(
                new Intent(TileService.ACTION_QS_TILE).setComponent(componentName));
        when(mPackageManagerInternal.resolveService(argThat(im), nullable(String.class), eq(0L),
                eq(user), anyInt())).thenReturn(r);
        when(mPackageManagerInternal.getComponentEnabledSetting(componentName,
                Binder.getCallingUid(), user)).thenReturn(
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED);
    }

    private void mockProcessState() {
        when(mActivityManagerInternal.getUidProcessState(Binder.getCallingUid())).thenReturn(
                PROCESS_STATE_TOP);
    }

    private void mockHandleIncomingUser() {
        when(mActivityManagerInternal.handleIncomingUser(anyInt(), anyInt(), anyInt(), anyBoolean(),
                anyInt(), anyString(), anyString())).thenAnswer(
                (Answer<Integer>) invocation -> {
                    return invocation.getArgument(2); // same user
                }
        );
    }

    private void mockEverything(int user) {
        mockUidCheck();
        mockCurrentUserCheck(user);
        mockComponentInfo(user);
        mockProcessState();
    }

    private static class Callback extends IAddTileResultCallback.Stub {
        int mUserResponse = -1;

        @Override
        public void onTileRequest(int userResponse) throws RemoteException {
            if (mUserResponse != -1) {
                throw new IllegalStateException(
                        "Setting response to " + userResponse + " but it already has "
                                + mUserResponse);
            }
            mUserResponse = userResponse;
        }
    }

    private static class IntentMatcher implements ArgumentMatcher<Intent> {
        private final Intent mIntent;

        IntentMatcher(Intent intent) {
            mIntent = intent;
        }

        @Override
        public boolean matches(Intent argument) {
            return argument != null && argument.filterEquals(mIntent);
        }

        @Override
        public String toString() {
            return "Expected: " + mIntent;
        }
    }

    private AgentTaskUpdate createSimpleAgentTaskUpdate() {
        AgentTaskState state = new AgentTaskState.Builder(mIcon, "description")
                .setClickAction(createPendingIntent())
                .build();
        return new AgentTaskUpdate.Builder().setAgentTaskState(state).build();
    }

    private PendingIntent createPendingIntent() {
        Intent intent = new Intent("test_action");
        return PendingIntent.getActivity(mContext, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private void mockPackageAsAssistant(String packageName, int userId) {
        HashMap<String, Set<String>> map = new HashMap<>();
        map.put(RoleManager.ROLE_ASSISTANT, Set.of(packageName));
        when(mRoleManagerLocal.getRolesAndHolders(userId)).thenReturn(map);
    }

    private void mockQueriedActivitiesForAgentTask(String packageName, int userId) {
        IntentMatcher im = new IntentMatcher(
                new Intent(StatusBarManager.ACTION_AGENT_TASK_MAIN)
                        .setPackage(packageName)
        );

        doReturn(List.of(makeResolveInfo()))
                .when(mPackageManagerInternal)
                .queryIntentActivities(
                        argThat(im),
                        any(),
                        eq(0L),
                        eq(0),
                        eq(userId)
                );
    }

    /**
     * Enables the Agent Task feature for the specified package and user by overriding the device
     * configuration resource, setting the secure setting to enabled (1), making the package
     * the current holder of ROLE_ASSISTANT, and adding an activity that responds to the correct
     * intent.
     */
    private void enableAgentTaskFeature(String packageName, int userId) {
        mContext.getOrCreateTestableResources().addOverride(
                R.bool.config_isAgentTaskFeatureSupported,
                true
        );
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
                /* value= */ 1,
                userId
        );
        mockPackageAsAssistant(packageName, userId);
        mockQueriedActivitiesForAgentTask(packageName, userId);
    }
}
