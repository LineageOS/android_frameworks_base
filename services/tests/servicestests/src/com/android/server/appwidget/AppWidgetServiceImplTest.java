/*
 * Copyright (C) 2017 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.server.appwidget;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.AppGlobals;
import android.app.AppOpsManager;
import android.app.AppOpsManagerInternal;
import android.app.UiAutomation;
import android.app.admin.DevicePolicyManagerInternal;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetManagerInternal;
import android.appwidget.AppWidgetProviderInfo;
import android.appwidget.PendingHostUpdate;
import android.appwidget.flags.Flags;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.LauncherApps;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ParceledListSlice;
import android.content.pm.ShortcutServiceInternal;
import android.content.pm.UserInfo;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.TransactionTooLargeException;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.ArraySet;
import android.util.AtomicFile;
import android.util.SizeF;
import android.util.SparseArray;
import android.util.Xml;
import android.view.Display;
import android.widget.RemoteViews;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.frameworks.servicestests.R;
import com.android.internal.appwidget.IAppWidgetHost;
import com.android.internal.content.PackageMonitor;
import com.android.internal.os.BackgroundThread;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;
import com.android.server.LocalServices;
import com.android.server.ServiceThread;
import com.android.server.appwidget.AppWidgetServiceImpl.Host;
import com.android.server.appwidget.AppWidgetServiceImpl.Provider;
import com.android.server.appwidget.AppWidgetServiceImpl.Widget;
import com.android.server.uri.UriGrantsManagerInternal;

import libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;
import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;
import org.mockito.AdditionalAnswers;
import org.mockito.ArgumentCaptor;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Tests for {@link AppWidgetManager} and {@link AppWidgetServiceImpl}. To run: atest
 * FrameworksServicesTests:AppWidgetServiceImplTest
 */
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class AppWidgetServiceImplTest {

    @Rule public SetFlagsRule setFlagsRule = new SetFlagsRule();

    @Rule public TestRule compatChangeRule = new PlatformCompatChangeRule();

    private static final int HOST_ID = 42;

    private TestContext mTestContext;
    private String mPkgName;
    private AppWidgetServiceImpl mService;
    private PackageManager mSpiedPackageManager;
    private IPackageManager mMockIPm;
    private AppWidgetManager mManager;
    private File mTestPreviewsDir;

    private ShortcutServiceInternal mMockShortcutService;
    private PackageManagerInternal mMockPackageManager;
    private AppOpsManagerInternal mMockAppOpsManagerInternal;
    private IAppWidgetHost mMockHost;
    private IBinder mMockHostBinder;
    private UiAutomation mUiAutomation;

    @Before
    public void setUp() throws Exception {
        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
        LocalServices.removeServiceForTest(ShortcutServiceInternal.class);
        LocalServices.removeServiceForTest(AppWidgetManagerInternal.class);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.removeServiceForTest(AppOpsManagerInternal.class);

        mTestContext = new TestContext();
        mPkgName = mTestContext.getOpPackageName();

        // Spy the package manager to allow mocking specific methods like isPackageAppLockEnabled
        PackageManager realPackageManager = mTestContext.getBaseContext().getPackageManager();
        mSpiedPackageManager = spy(realPackageManager);
        mTestContext.setPackageManager(mSpiedPackageManager);

        doNothing().when(mSpiedPackageManager).registerPackageMonitorCallback(any(), anyInt());

        mTestPreviewsDir = new File(mTestContext.getDataDir(), "previews");
        mTestPreviewsDir.mkdirs();
        mMockIPm =
                mock(
                        IPackageManager.class,
                        AdditionalAnswers.delegatesTo(AppGlobals.getPackageManager()));
        AppWidgetPackageResolver packageResolver =
                new AppWidgetPackageResolver(mTestContext, mMockIPm);
        mService = new AppWidgetServiceImpl(mTestContext, packageResolver,
                new AppWidgetServiceImpl.PreviewFileProvider() {
                    @NonNull
                    @Override
                    protected File getWidgetPreviewsDirectory(int userId) throws IOException {
                        if (!mTestPreviewsDir.exists() && !mTestPreviewsDir.mkdirs()) {
                            throw new IOException("Unable to create widget preview directory "
                                    + mTestPreviewsDir.getPath());
                        }
                        return mTestPreviewsDir;
                    }
                });
        mManager = new AppWidgetManager(mTestContext, mService);

        mMockShortcutService = mock(ShortcutServiceInternal.class);
        mMockPackageManager = mock(PackageManagerInternal.class);
        mMockAppOpsManagerInternal = mock(AppOpsManagerInternal.class);
        mMockHost = mock(IAppWidgetHost.class);
        mMockHostBinder = mock(IBinder.class);
        when(mMockHost.asBinder()).thenReturn(mMockHostBinder);
        LocalServices.addService(ShortcutServiceInternal.class, mMockShortcutService);
        LocalServices.addService(PackageManagerInternal.class, mMockPackageManager);
        LocalServices.addService(AppOpsManagerInternal.class, mMockAppOpsManagerInternal);
        when(mMockPackageManager.filterAppAccess(anyString(), anyInt(), anyInt()))
                .thenReturn(false);
        when(mMockPackageManager.isSameApp(anyString(), anyInt(), anyInt())).thenReturn(true);
        mService.onStart();

        mService.systemServicesReady();

        // Flush threads to process any pending broadcasts from startup
        flushServiceThread();
        flushBackgroundThread();

        // Clear providers and loaded state to avoid flakiness from broadcast noise
        mService.resetStateForTest();

        mUiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
    }

    @After
    public void tearDown() throws Exception {
        if (mUiAutomation != null) {
            mUiAutomation.dropShellPermissionIdentity();
        }
        if (mTestPreviewsDir != null) {
            deleteDirectory(mTestPreviewsDir);
            mTestPreviewsDir = null;
        }
        if (mService != null && mService.getServiceThread() != null) {
            mService.getServiceThread().quitSafely();
        }
        flushBackgroundThread();

        // Clean up files to avoid cross-test pollution
        int userId = mTestContext.getUserId();
        File systemDir = Environment.getUserSystemDirectory(userId);
        new File(systemDir, "appwidgets.xml").delete();
        new File(systemDir, "appwidgets.xml.bak").delete();

        File ceDir = Environment.getDataSystemCeDirectory(userId);
        File previewsDir = new File(ceDir, "appwidget/previews");
        if (previewsDir.exists()) {
            File[] files = previewsDir.listFiles();
            if (files != null) {
                for (File file : files) {
                    file.delete();
                }
            }
            previewsDir.delete();
        }

        LocalServices.removeServiceForTest(ShortcutServiceInternal.class);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.removeServiceForTest(AppOpsManagerInternal.class);
        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
        LocalServices.removeServiceForTest(AppWidgetManagerInternal.class);
    }

    @Test
    public void testQueryIntentReceivers_errorOnFirstCall_successOnSecondCall() throws Exception {
        IPackageManager realIPm = AppGlobals.getPackageManager();

        doThrow(new RemoteException("Simulated error"))
                .when(mMockIPm)
                .queryIntentReceivers(any(), any(), anyLong(), anyInt());

        // The first call will hit the simulated error in queryIntentReceivers
        // and return an empty list, keeping the user in the unloaded state.
        List<AppWidgetProviderInfo> providers1 =
                mManager.getInstalledProvidersForPackage(mPkgName, null);
        assertTrue(
                "Providers should be empty on first call due to simulated error",
                providers1.isEmpty());

        // Override stubbing to succeed on subsequent calls
        doAnswer(invocation -> invocation.getMethod().invoke(realIPm, invocation.getArguments()))
                .when(mMockIPm)
                .queryIntentReceivers(any(), any(), anyLong(), anyInt());

        // The second call will succeed, load the providers and populate the widgets.
        List<AppWidgetProviderInfo> providers2 =
                mManager.getInstalledProvidersForPackage(mPkgName, null);
        assertFalse("Providers should be populated on second call", providers2.isEmpty());
    }

    @Test
    public void testLoadDescription() {
        AppWidgetProviderInfo info =
                mManager.getInstalledProvidersForPackage(mPkgName, null).get(0);
        assertEquals(info.loadDescription(mTestContext), "widget description string");
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_LOCK_WIDGET_REMOVAL)
    public void testAppLockEnabledProvidersIsNull() throws Exception {
        final int userId = mTestContext.getUserId();

        // Get the PackageMonitor and its handler via reflection for triggering and synchronization.
        final PackageMonitor packageMonitor = mService.mPackageMonitor;

        final ServiceThread serviceThread = mService.mServiceThread;
        final Handler handler = serviceThread.getThreadHandler();

        // Set the changing user ID via reflection, as it's not set when calling
        // onPackageAppLockEnabled directly.
        Field userIdField = PackageMonitor.class.getDeclaredField("mChangeUserId");
        userIdField.setAccessible(true);
        userIdField.set(packageMonitor, userId);

        // 1. Initial State: Provider should be available.
        doReturn(false).when(mMockIPm).isPackageAppLockEnabled(eq(mPkgName), anyInt());
        List<AppWidgetProviderInfo> providers =
                mManager.getInstalledProvidersForPackage(mPkgName, null);
        assertFalse("Providers should be available initially", providers.isEmpty());

        // 2. Simulate App Lock
        doReturn(true).when(mMockIPm).isPackageAppLockEnabled(eq(mPkgName), anyInt());
        final CountDownLatch lockLatch = new CountDownLatch(1);
        handler.post(
                () -> {
                    packageMonitor.onPackageAppLockEnabled(mPkgName);
                    lockLatch.countDown();
                });
        assertTrue(
                "Timed out waiting for onPackageAppLockEnabled",
                lockLatch.await(5, TimeUnit.SECONDS));
        flushBackgroundThread();
        flushServiceThread();

        // 3. Verify provider is gone
        providers = mManager.getInstalledProvidersForPackage(mPkgName, null);
        assertTrue("Providers should be gone when app is locked", providers.isEmpty());

        // 4. Simulate App Unlock
        doReturn(false).when(mMockIPm).isPackageAppLockEnabled(eq(mPkgName), anyInt());
        final CountDownLatch unlockLatch = new CountDownLatch(1);
        handler.post(
                () -> {
                    packageMonitor.onPackageAppLockDisabled(mPkgName);
                    unlockLatch.countDown();
                });
        assertTrue(
                "Timed out waiting for onPackageAppLockDisabled",
                unlockLatch.await(5, TimeUnit.SECONDS));
        flushBackgroundThread();
        flushServiceThread();

        // 5. Verify provider is back
        providers = mManager.getInstalledProvidersForPackage(mPkgName, null);
        assertFalse("Providers should be back when app is unlocked", providers.isEmpty());
    }

    @Test
    public void testParseSizeConfiguration() {
        AppWidgetProviderInfo info =
                mManager.getInstalledProvidersForPackage(mPkgName, null).get(0);

        assertThat(info.minWidth).isEqualTo(getDimensionResource(R.dimen.widget_min_width));
        assertThat(info.minHeight).isEqualTo(getDimensionResource(R.dimen.widget_min_height));
        assertThat(info.minResizeWidth)
                .isEqualTo(getDimensionResource(R.dimen.widget_min_resize_width));
        assertThat(info.minResizeHeight)
                .isEqualTo(getDimensionResource(R.dimen.widget_min_resize_height));
        assertThat(info.maxResizeWidth)
                .isEqualTo(getDimensionResource(R.dimen.widget_max_resize_width));
        assertThat(info.maxResizeHeight)
                .isEqualTo(getDimensionResource(R.dimen.widget_max_resize_height));
        assertThat(info.targetCellWidth)
                .isEqualTo(getIntegerResource(R.integer.widget_target_cell_width));
        assertThat(info.targetCellHeight)
                .isEqualTo(getIntegerResource(R.integer.widget_target_cell_height));
    }

    @Test
    public void testRequestPinAppWidget_otherProvider() {
        ComponentName otherProvider = null;
        for (AppWidgetProviderInfo provider : mManager.getInstalledProviders()) {
            if (!provider.provider.getPackageName().equals(mTestContext.getPackageName())) {
                otherProvider = provider.provider;
                break;
            }
        }
        assumeNotNull(otherProvider);
        when(mMockPackageManager.isSameApp(eq(otherProvider.getPackageName()), anyInt(), anyInt()))
                .thenReturn(false);
        assertFalse(mManager.requestPinAppWidget(otherProvider, null, null));
    }

    @Test
    public void testRequestPinAppWidget_otherProvider_installPackagesPermission() {
        mUiAutomation.adoptShellPermissionIdentity(Manifest.permission.INSTALL_PACKAGES);
        ComponentName otherProvider = null;
        int uid = 0;
        for (AppWidgetProviderInfo provider : mManager.getInstalledProviders()) {
            if (!provider.provider.getPackageName().equals(mTestContext.getPackageName())) {
                otherProvider = provider.provider;
                uid = provider.providerInfo.applicationInfo.uid;
                break;
            }
        }
        assumeNotNull(otherProvider);
        when(mMockShortcutService.requestPinAppWidget(
                        anyString(),
                        any(AppWidgetProviderInfo.class),
                        eq(null),
                        eq(null),
                        anyInt()))
                .thenReturn(true);
        when(mMockPackageManager.getPackageUid(
                        eq(otherProvider.getPackageName()), anyLong(), anyInt()))
                .thenReturn(uid);
        when(mMockPackageManager.isSameApp(eq(otherProvider.getPackageName()), anyInt(), anyInt()))
                .thenReturn(false);
        assertTrue(mManager.requestPinAppWidget(otherProvider, null, null));
    }

    @Test
    public void testRequestPinAppWidget() {
        ComponentName provider = new ComponentName(mTestContext, TestAppWidgetProvider.class);
        doReturn(true).when(mMockPackageManager).isSameApp(eq(mPkgName), anyInt(), anyInt());
        // Set up users.
        when(mMockShortcutService.requestPinAppWidget(
                        anyString(),
                        any(AppWidgetProviderInfo.class),
                        eq(null),
                        eq(null),
                        anyInt()))
                .thenReturn(true);
        assertTrue(mManager.requestPinAppWidget(provider, null, null));

        final ArgumentCaptor<AppWidgetProviderInfo> providerCaptor =
                ArgumentCaptor.forClass(AppWidgetProviderInfo.class);
        verify(mMockShortcutService, times(1))
                .requestPinAppWidget(
                        anyString(), providerCaptor.capture(), eq(null), eq(null), anyInt());
        assertEquals(provider, providerCaptor.getValue().provider);
    }

    @Test
    public void testIsRequestPinAppWidgetSupported() {
        // Set up users.
        when(mMockShortcutService.isRequestPinItemSupported(anyString(), anyInt(), anyInt()))
                .thenReturn(true, false);
        assertTrue(mManager.isRequestPinAppWidgetSupported());
        assertFalse(mManager.isRequestPinAppWidgetSupported());

        verify(mMockShortcutService, times(2))
                .isRequestPinItemSupported(
                        anyString(),
                        anyInt(),
                        eq(LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET));
    }

    @Test
    public void testProviderUpdatesReceived() throws Exception {
        int widgetId = setupHostAndWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);
        mManager.updateAppWidget(widgetId, view);
        mManager.updateAppWidget(widgetId, view);
        mManager.updateAppWidget(widgetId, view);
        mManager.updateAppWidget(widgetId, view);

        flushMainThread();
        verify(mMockHost, times(4)).updateAppWidget(eq(widgetId), any(RemoteViews.class));
    }

    @Test
    public void testUpdateAppWidget_transactionTooLarge_doesNotClearCallbacks() throws Exception {
        int widgetId = setupHostAndWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);

        doThrow(new TransactionTooLargeException())
                .doNothing()
                .when(mMockHost)
                .updateAppWidget(eq(widgetId), any(RemoteViews.class));

        // First update fails due to TransactionTooLargeException
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        // Second update should succeed because callback is not set to null
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        verify(mMockHost, times(2)).updateAppWidget(eq(widgetId), any(RemoteViews.class));
    }

    @Test
    public void testUpdateAppWidget_deadObject_keepsCallbacks_untilBinderDied() throws Exception {
        int widgetId = setupHostAndWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);

        // Capture the death recipient registered on the mock binder
        ArgumentCaptor<IBinder.DeathRecipient> recipientCaptor =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
        verify(mMockHostBinder).linkToDeath(recipientCaptor.capture(), eq(0));
        IBinder.DeathRecipient recipient = recipientCaptor.getValue();
        assertNotNull(recipient);

        // Configure the mock host to throw DeadObjectException on the first call
        doThrow(new DeadObjectException())
                .doNothing()
                .when(mMockHost)
                .updateAppWidget(eq(widgetId), any(RemoteViews.class));

        // First update fails due to DeadObjectException
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        // Second update should STILL be sent to the host mock because callbacks
        // are not cleared synchronously
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        verify(mMockHost, times(2)).updateAppWidget(eq(widgetId), any(RemoteViews.class));

        // Now trigger binder death
        recipient.binderDied(mMockHostBinder);

        // Third update should NOT be sent because callbacks were cleared by binderDied
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        // Total calls to mock host should remain 2 (not 3)
        verify(mMockHost, times(2)).updateAppWidget(eq(widgetId), any(RemoteViews.class));
    }

    @Test
    public void testUpdateAppWidget_remoteException_binderAlive_keepsCallbacks() throws Exception {
        int widgetId = setupHostAndWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);

        doThrow(new RemoteException("Temporary failure"))
                .doNothing()
                .when(mMockHost)
                .updateAppWidget(eq(widgetId), any(RemoteViews.class));

        // First update fails due to RemoteException
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        // Second update should succeed because callback is not set to null (binder is alive)
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        verify(mMockHost, times(2)).updateAppWidget(eq(widgetId), any(RemoteViews.class));
    }

    @Test
    public void testHostBinderDied_clearsCallbacks() throws Exception {
        int widgetId = setupHostAndWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);

        // Capture the death recipient registered on the mock binder
        ArgumentCaptor<IBinder.DeathRecipient> recipientCaptor =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
        verify(mMockHostBinder).linkToDeath(recipientCaptor.capture(), eq(0));
        IBinder.DeathRecipient recipient = recipientCaptor.getValue();
        assertNotNull(recipient);

        // Trigger binder death
        recipient.binderDied(mMockHostBinder);

        // Update should NOT be sent to the host mock because callbacks were cleared by binderDied
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        verify(mMockHost, times(0)).updateAppWidget(eq(widgetId), any(RemoteViews.class));
    }

    @Test
    public void testStopListening_unlinkToDeath_throwsNoSuchElementException_doesNotCrash()
            throws Exception {
        setupHostAndWidget();
        doThrow(new NoSuchElementException())
                .when(mMockHostBinder)
                .unlinkToDeath(any(IBinder.DeathRecipient.class), eq(0));

        // stopListening should handle NoSuchElementException gracefully without crashing
        mService.stopListening(mPkgName, HOST_ID);
    }

    @Test
    public void testStartListening_linkToDeath_remoteException_keepsCallbacksNull()
            throws Exception {
        doThrow(new RemoteException("Binder dead"))
                .when(mMockHostBinder)
                .linkToDeath(any(IBinder.DeathRecipient.class), eq(0));

        mService.startListening(mMockHost, mPkgName, HOST_ID, new int[0]);
        int widgetId = bindNewWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        verify(mMockHost, times(0)).updateAppWidget(eq(widgetId), any(RemoteViews.class));
    }

    @Test
    public void testHost_binderDied_fallback_clearsCallbacks() throws Exception {
        int widgetId = setupHostAndWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);

        ArgumentCaptor<IBinder.DeathRecipient> recipientCaptor =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
        verify(mMockHostBinder).linkToDeath(recipientCaptor.capture(), eq(0));
        IBinder.DeathRecipient recipient = recipientCaptor.getValue();
        assertNotNull(recipient);

        // Trigger 0-arg binderDied fallback
        recipient.binderDied();

        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        verify(mMockHost, times(0)).updateAppWidget(eq(widgetId), any(RemoteViews.class));
    }

    @Test
    public void testHost_binderDied_mismatchedBinder_doesNotClearCallbacks() throws Exception {
        int widgetId = setupHostAndWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);

        ArgumentCaptor<IBinder.DeathRecipient> recipientCaptor =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
        verify(mMockHostBinder).linkToDeath(recipientCaptor.capture(), eq(0));
        IBinder.DeathRecipient recipient = recipientCaptor.getValue();
        assertNotNull(recipient);

        IBinder differentBinder = mock(IBinder.class);
        // Trigger binderDied with a different binder
        recipient.binderDied(differentBinder);

        mManager.updateAppWidget(widgetId, view);
        flushMainThread();

        verify(mMockHost, times(1)).updateAppWidget(eq(widgetId), any(RemoteViews.class));
    }

    @Test
    public void testDump_withActiveAndStoppedHosts() throws Exception {
        setupHostAndWidget();
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);

        mService.dump(new FileDescriptor(), pw, new String[0]);
        String dumpOutput = sw.toString();
        assertTrue(dumpOutput.contains("hostId="));
        assertTrue(dumpOutput.contains("callbacks="));

        // Stop host and dump again to cover callbacks=null in dumpHost
        mService.stopListening(mPkgName, HOST_ID);
        sw = new StringWriter();
        pw = new PrintWriter(sw);
        mService.dump(new FileDescriptor(), pw, new String[0]);
        dumpOutput = sw.toString();
        assertTrue(dumpOutput.contains("callbacks=null"));
    }

    @Test
    public void testUpdateAppWidgetOptions_remoteException_doesNotCrash() throws Exception {
        int widgetId = setupHostAndWidget();
        doThrow(new RemoteException("Options update failed"))
                .when(mMockHost)
                .appWidgetOptionsChanged(anyInt(), any(Bundle.class));

        Bundle options = new Bundle();
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 100);
        mManager.updateAppWidgetOptions(widgetId, options);
        flushMainThread();
    }

    @Test
    public void testProviderUpdatesNotReceived() throws Exception {
        int widgetId = setupHostAndWidget();
        mService.stopListening(mPkgName, HOST_ID);
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);
        mManager.updateAppWidget(widgetId, view);
        mManager.notifyAppWidgetViewDataChanged(widgetId, 22);

        flushMainThread();
        verify(mMockHost, times(0)).updateAppWidget(anyInt(), any(RemoteViews.class));
    }

    @Test
    public void testNoUpdatesReceived_queueEmpty() {
        int widgetId = setupHostAndWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);
        mManager.updateAppWidget(widgetId, view);
        mManager.notifyAppWidgetViewDataChanged(widgetId, 22);
        mService.stopListening(mPkgName, HOST_ID);

        List<PendingHostUpdate> updates =
                mService.startListening(mMockHost, mPkgName, HOST_ID, new int[0]).getList();
        assertTrue(updates.isEmpty());
    }

    /**
     * Sends placeholder widget updates to {@link #mManager}.
     *
     * @param widgetId widget to update
     * @param viewIds a list of view ids for which {@link
     *     AppWidgetManager#notifyAppWidgetViewDataChanged} will be called
     */
    private void sendDummyUpdates(int widgetId, int... viewIds) {
        Random r = new Random();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);
        for (int i = r.nextInt(10) + 2; i >= 0; i--) {
            mManager.updateAppWidget(widgetId, view);
        }

        for (int viewId : viewIds) {
            mManager.notifyAppWidgetViewDataChanged(widgetId, viewId);
            for (int i = r.nextInt(3); i >= 0; i--) {
                mManager.updateAppWidget(widgetId, view);
            }
        }
    }

    @Test
    public void testNoUpdatesReceived_queueNonEmpty_noWidgetId() {
        int widgetId = setupHostAndWidget();
        mService.stopListening(mPkgName, HOST_ID);

        sendDummyUpdates(widgetId, 22, 23);
        List<PendingHostUpdate> updates =
                mService.startListening(mMockHost, mPkgName, HOST_ID, new int[0]).getList();
        assertTrue(updates.isEmpty());
    }

    @Test
    public void testUpdatesReceived_queueNotEmpty_widgetIdProvided() {
        int widgetId = setupHostAndWidget();
        int widgetId2 = bindNewWidget();
        mService.stopListening(mPkgName, HOST_ID);

        sendDummyUpdates(widgetId, 22, 23);
        sendDummyUpdates(widgetId2, 100, 101, 102);

        List<PendingHostUpdate> updates =
                mService.startListening(mMockHost, mPkgName, HOST_ID, new int[] {widgetId})
                        .getList();
        assertEquals(1, updates.size());
    }

    @Test
    public void testUpdatesReceived_queueNotEmpty_widgetIdProvided2() {
        int widgetId = setupHostAndWidget();
        int widgetId2 = bindNewWidget();
        mService.stopListening(mPkgName, HOST_ID);

        sendDummyUpdates(widgetId, 22, 23);
        sendDummyUpdates(widgetId2, 100, 101, 102);

        List<PendingHostUpdate> updates =
                mService.startListening(mMockHost, mPkgName, HOST_ID, new int[] {widgetId2})
                        .getList();
        assertEquals(1, updates.size());
    }

    @Test
    public void testReceiveBroadcastBehavior_enableAndUpdate() {
        TestAppWidgetProvider testAppWidgetProvider = new TestAppWidgetProvider();
        Intent intent =
                new Intent(AppWidgetManager.ACTION_APPWIDGET_ENABLE_AND_UPDATE)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, new int[] {2});

        testAppWidgetProvider.onReceive(mTestContext, intent);

        assertTrue(testAppWidgetProvider.isBehaviorSuccess());
    }

    @Test
    public void testUpdatesReceived_queueNotEmpty_multipleWidgetIdProvided() {
        int widgetId = setupHostAndWidget();
        int widgetId2 = bindNewWidget();
        mService.stopListening(mPkgName, HOST_ID);

        sendDummyUpdates(widgetId, 22, 23);
        sendDummyUpdates(widgetId2, 100, 101, 102);

        List<PendingHostUpdate> updates =
                mService.startListening(
                                mMockHost, mPkgName, HOST_ID, new int[] {widgetId, widgetId2})
                        .getList();
        assertEquals(2, updates.size());
    }

    @Test
    public void testUpdatesReceived_queueEmptyAfterStartListening() {
        int widgetId = setupHostAndWidget();
        int widgetId2 = bindNewWidget();
        mService.stopListening(mPkgName, HOST_ID);

        sendDummyUpdates(widgetId, 22, 23);
        sendDummyUpdates(widgetId2, 100, 101, 102);

        List<PendingHostUpdate> updates =
                mService.startListening(
                                mMockHost, mPkgName, HOST_ID, new int[] {widgetId, widgetId2})
                        .getList();
        assertEquals(2, updates.size());

        // Stop and start listening again
        mService.stopListening(mPkgName, HOST_ID);
        updates =
                mService.startListening(
                                mMockHost, mPkgName, HOST_ID, new int[] {widgetId, widgetId2})
                        .getList();
        assertTrue(updates.isEmpty());
    }

    @Test
    public void testIsFirstConfigActivityPending_without_config() {
        int widgetId = setupHostAndWidget();
        assertFalse(mService.isFirstConfigActivityPending(mPkgName, widgetId));
    }

    @Test
    public void testIsFirstConfigActivityPending_with_config() {
        mManager.updateAppWidgetProviderInfo(
                new ComponentName(mTestContext, TestAppWidgetProvider.class), "info_with_config");
        int widgetId = setupHostAndWidget();
        assertTrue(mService.isFirstConfigActivityPending(mPkgName, widgetId));

        mManager.setConfigActivityComplete(widgetId);
        assertFalse(mService.isFirstConfigActivityPending(mPkgName, widgetId));
    }

    @Test
    public void testGetInstalledProvidersForPackage() {
        List<AppWidgetProviderInfo> allProviders = mManager.getInstalledProviders();
        assertTrue(!allProviders.isEmpty());
        String packageName = allProviders.get(0).provider.getPackageName();
        List<AppWidgetProviderInfo> providersForPackage =
                mManager.getInstalledProvidersForPackage(packageName, null);
        // Remove providers from allProviders that don't have the given package name.
        Iterator<AppWidgetProviderInfo> iter = allProviders.iterator();
        while (iter.hasNext()) {
            if (!iter.next().provider.getPackageName().equals(packageName)) {
                iter.remove();
            }
        }
        assertEquals(allProviders.size(), providersForPackage.size());
        for (int i = 0; i < allProviders.size(); i++) {
            assertEquals(allProviders.get(i).provider, providersForPackage.get(i).provider);
        }
    }

    @Test
    public void testGetPreviewLayout() {
        AppWidgetProviderInfo info =
                mManager.getInstalledProvidersForPackage(mPkgName, null).get(0);

        assertThat(info.previewLayout).isEqualTo(R.layout.widget_preview);
    }

    @Test
    public void testWidgetProviderInfoPersistence() throws IOException {
        final AppWidgetProviderInfo original = new AppWidgetProviderInfo();
        original.minWidth = 40;
        original.minHeight = 40;
        original.maxResizeWidth = 250;
        original.maxResizeHeight = 120;
        original.targetCellWidth = 1;
        original.targetCellHeight = 1;
        original.updatePeriodMillis = 86400000;
        original.previewLayout = R.layout.widget_preview;
        original.label = "test";

        final File file = new File(mTestContext.getDataDir(), "appwidget_provider_info.xml");
        saveWidgetProviderInfoLocked(file, original);
        final AppWidgetProviderInfo target = loadAppWidgetProviderInfoLocked(file);

        assertThat(target.minWidth).isEqualTo(original.minWidth);
        assertThat(target.minHeight).isEqualTo(original.minHeight);
        assertThat(target.minResizeWidth).isEqualTo(original.minResizeWidth);
        assertThat(target.minResizeHeight).isEqualTo(original.minResizeHeight);
        assertThat(target.maxResizeWidth).isEqualTo(original.maxResizeWidth);
        assertThat(target.maxResizeHeight).isEqualTo(original.maxResizeHeight);
        assertThat(target.targetCellWidth).isEqualTo(original.targetCellWidth);
        assertThat(target.targetCellHeight).isEqualTo(original.targetCellHeight);
        assertThat(target.updatePeriodMillis).isEqualTo(original.updatePeriodMillis);
        assertThat(target.previewLayout).isEqualTo(original.previewLayout);
    }

    @Test
    public void testBackupRestoreControllerStatePersistence() throws IOException {
        // Setup mock data
        final Set<String> mockPrunedApps = getMockPrunedApps();
        final SparseArray<List<AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord>>
                mockUpdatesByProvider = getMockUpdates();
        final SparseArray<List<AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord>>
                mockUpdatesByHost = getMockUpdates();
        final AppWidgetServiceImpl.BackupRestoreController.State state =
                new AppWidgetServiceImpl.BackupRestoreController.State(
                        mockPrunedApps, mockUpdatesByProvider, mockUpdatesByHost);

        final File file = new File(mTestContext.getDataDir(), "state.xml");
        saveBackupRestoreControllerState(file, state);
        final AppWidgetServiceImpl.BackupRestoreController.State target = loadStateLocked(file);
        assertNotNull(target);
        final SparseArray<List<AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord>>
                actualUpdatesByProvider = target.getUpdatesByProvider();
        assertNotNull(actualUpdatesByProvider);
        final SparseArray<List<AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord>>
                actualUpdatesByHost = target.getUpdatesByHost();
        assertNotNull(actualUpdatesByHost);

        assertEquals(mockPrunedApps, target.getPrunedApps());
        for (int i = 0; i < mockUpdatesByProvider.size(); i++) {
            final int key = mockUpdatesByProvider.keyAt(i);
            verifyRestoreUpdateRecord(
                    actualUpdatesByProvider.get(key), mockUpdatesByProvider.get(key));
        }
        for (int i = 0; i < mockUpdatesByHost.size(); i++) {
            final int key = mockUpdatesByHost.keyAt(i);
            verifyRestoreUpdateRecord(actualUpdatesByHost.get(key), mockUpdatesByHost.get(key));
        }
    }

    @Test
    public void testProviderIdEquals_sameValues() {
        final int APP_ID = 10123;
        final int primaryUserId = 0;
        final int primaryProfileUid = UserHandle.getUid(primaryUserId, APP_ID);
        final ComponentName componentName = new ComponentName(mPkgName, "cls1");

        AppWidgetServiceImpl.ProviderId id1 =
                new AppWidgetServiceImpl.ProviderId(primaryProfileUid, componentName);
        AppWidgetServiceImpl.ProviderId id2 =
                new AppWidgetServiceImpl.ProviderId(primaryProfileUid, componentName);

        assertThat(id1.equals(id2)).isTrue();
        assertThat(id1.hashCode()).isEqualTo(id2.hashCode());
    }

    @Test
    public void testProviderIdEquals_differentUid_notEqual() {
        final int APP_ID = 10123;
        final int primaryUserId = 0;
        final int primaryProfileUid = UserHandle.getUid(primaryUserId, APP_ID);
        final int workProfileUserId = 10;
        final int workProfileUid = UserHandle.getUid(workProfileUserId, APP_ID);
        final ComponentName componentName = new ComponentName(mPkgName, "cls1");

        AppWidgetServiceImpl.ProviderId id1 =
                new AppWidgetServiceImpl.ProviderId(primaryProfileUid, componentName);
        AppWidgetServiceImpl.ProviderId id2 =
                new AppWidgetServiceImpl.ProviderId(workProfileUid, componentName);

        assertThat(id1.equals(id2)).isFalse();
    }

    @Test
    public void testProviderIdEquals_knownUid_differentComponent_notEqual() {
        final int APP_ID = 10123;
        final int primaryUserId = 0;
        final int primaryProfileUid = UserHandle.getUid(primaryUserId, APP_ID);
        final ComponentName componentName1 = new ComponentName(mPkgName, "cls1");
        final ComponentName componentName2 = new ComponentName(mPkgName, "cls2");

        AppWidgetServiceImpl.ProviderId id1 =
                new AppWidgetServiceImpl.ProviderId(primaryProfileUid, componentName1);
        AppWidgetServiceImpl.ProviderId id2 =
                new AppWidgetServiceImpl.ProviderId(primaryProfileUid, componentName2);

        assertThat(id1.equals(id2)).isFalse();
    }

    @Test
    public void testProviderIdEquals_unknownUid_differentRestoredProfileId_notEqual() {
        final int UNKNOWN_UID = -1;
        final int primaryUserId = 0;
        final int workUserId = 10;
        final ComponentName componentName = new ComponentName(mPkgName, "cls1");

        AppWidgetServiceImpl.ProviderId id1 =
                new AppWidgetServiceImpl.ProviderId(UNKNOWN_UID, componentName, primaryUserId);
        AppWidgetServiceImpl.ProviderId id2 =
                new AppWidgetServiceImpl.ProviderId(UNKNOWN_UID, componentName, workUserId);

        assertThat(id1.equals(id2)).isFalse();
    }

    @Test
    public void testProviderIdEquals_unknownUid_sameProfileId_areEqual() {
        final int unknownUid = -1;
        final int primaryUserId = 0;
        final ComponentName componentName = new ComponentName(mPkgName, "cls1");

        AppWidgetServiceImpl.ProviderId id1 =
                new AppWidgetServiceImpl.ProviderId(unknownUid, componentName, primaryUserId);
        AppWidgetServiceImpl.ProviderId id2 =
                new AppWidgetServiceImpl.ProviderId(unknownUid, componentName, primaryUserId);

        assertThat(id1.equals(id2)).isTrue();
        assertThat(id1.hashCode()).isEqualTo(id2.hashCode());
    }

    @Test
    @DisableCompatChanges({AppWidgetServiceImpl.ENFORCE_WIDGET_TOTAL_MEMORY_LIMIT})
    public void testWidgetViewsMemoryLimit_changeDisabled_bitmap() {
        RemoteViews viewsWithBitmapOverLimit =
                new RemoteViews(mTestContext.getPackageName(), R.layout.widget_preview);
        viewsWithBitmapOverLimit.setImageViewBitmap(R.id.widget_preview, createTooBigBitmap());
        Widget widget = setupWidgetWithTargetSdk(36, viewsWithBitmapOverLimit);
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    mService.ensureWidgetViewsMemoryLimitLocked(widget);
                });
    }

    @Test
    @DisableCompatChanges({AppWidgetServiceImpl.ENFORCE_WIDGET_TOTAL_MEMORY_LIMIT})
    public void testWidgetViewsMemoryLimit_changeDisabled_icon() {
        RemoteViews viewsWithIconOverLimit =
                new RemoteViews(mTestContext.getPackageName(), R.layout.widget_preview);
        viewsWithIconOverLimit.setImageViewIcon(
                R.id.widget_preview, Icon.createWithBitmap(createTooBigBitmap()));
        Widget widget = setupWidgetWithTargetSdk(36, viewsWithIconOverLimit);
        // The following will only log, not throw an error
        mService.ensureWidgetViewsMemoryLimitLocked(widget);
    }

    @Test
    @EnableCompatChanges({AppWidgetServiceImpl.ENFORCE_WIDGET_TOTAL_MEMORY_LIMIT})
    public void testWidgetViewsMemoryLimit_changeEnabled_bitmap() {
        RemoteViews viewsWithBitmapOverLimit =
                new RemoteViews(mTestContext.getPackageName(), R.layout.widget_preview);
        viewsWithBitmapOverLimit.setImageViewBitmap(R.id.widget_preview, createTooBigBitmap());

        Widget widget = setupWidgetWithTargetSdk(37, viewsWithBitmapOverLimit);
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    mService.ensureWidgetViewsMemoryLimitLocked(widget);
                });
    }

    @Test
    @EnableCompatChanges({AppWidgetServiceImpl.ENFORCE_WIDGET_TOTAL_MEMORY_LIMIT})
    public void testWidgetViewsMemoryLimit_changeEnabled_icon() {
        RemoteViews viewsWithIconOverLimit =
                new RemoteViews(mTestContext.getPackageName(), R.layout.widget_preview);
        viewsWithIconOverLimit.setImageViewIcon(
                R.id.widget_preview, Icon.createWithBitmap(createTooBigBitmap()));

        Widget widget = setupWidgetWithTargetSdk(37, viewsWithIconOverLimit);
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    mService.ensureWidgetViewsMemoryLimitLocked(widget);
                });
    }

    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    @Test
    public void testWidgetViewsMemoryLimit_remoteCompose_overLimit() {
        byte[] giantBytes = new byte[22 * 1024 * 1024]; // 22 MB
        RemoteViews.DrawInstructions drawInstructions =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(giantBytes)).build();
        RemoteViews composeViews = new RemoteViews(drawInstructions);

        Widget widget = setupWidgetWithTargetSdk(37, composeViews);
        assertThrows(
                IllegalArgumentException.class,
                () -> {
                    mService.ensureWidgetViewsMemoryLimitLocked(widget);
                });
    }

    @EnableFlags(Flags.FLAG_ENFORCE_REMOTE_COMPOSE_LIMITS)
    @Test
    public void testWidgetViewsMemoryLimit_remoteCompose_withinLimit() {
        byte[] smallBytes = new byte[21 * 1024 * 1024]; // 21 MB
        RemoteViews.DrawInstructions drawInstructions =
                new RemoteViews.DrawInstructions.Builder(java.util.List.of(smallBytes)).build();
        RemoteViews composeViews = new RemoteViews(drawInstructions);

        Widget widget = setupWidgetWithTargetSdk(37, composeViews);
        mService.ensureWidgetViewsMemoryLimitLocked(widget);
    }

    @EnableFlags(Flags.FLAG_WIDGET_DISPLAY_CHANGES)
    @Test
    public void testSerializeAppWidgetOptions() throws Exception {
        int minWidth = 50;
        int minHeight = 50;
        int maxWidth = 50;
        int maxHeight = 50;
        ArrayList<SizeF> sizes = new ArrayList<>(List.of(new SizeF(50, 50), new SizeF(100, 100)));
        int category = AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD;
        int displayId = 3;
        boolean restoreCompleted = true;

        Widget widget = new Widget();
        widget.host = new Host();
        Bundle options = new Bundle();
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, minWidth);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, minHeight);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, maxWidth);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, maxHeight);
        options.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, sizes);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, category);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_DISPLAY_ID, displayId);
        options.putBoolean(AppWidgetManager.OPTION_APPWIDGET_RESTORE_COMPLETED, restoreCompleted);
        widget.options = options;

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.resolveSerializer(out);
        serializer.startDocument(null, true);
        mService.serializeAppWidget(serializer, widget, /* saveRestoreCompleted= */ true);
        serializer.endDocument();
        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        TypedXmlPullParser parser = Xml.resolvePullParser(in);
        assertThat(parser.next()).isEqualTo(XmlPullParser.START_TAG);
        assertThat(parser.getName()).isEqualTo("g");
        Bundle bundle = mService.parseWidgetIdOptions(parser);
        assertThat(bundle.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)).isEqualTo(minWidth);
        assertThat(bundle.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT))
                .isEqualTo(minHeight);
        assertThat(bundle.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)).isEqualTo(maxWidth);
        assertThat(bundle.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
                .isEqualTo(maxHeight);
        assertThat(
                        bundle.getParcelableArrayList(
                                AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF.class))
                .containsExactlyElementsIn(sizes);
        assertThat(bundle.getInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY))
                .isEqualTo(category);
        assertThat(bundle.getInt(AppWidgetManager.OPTION_APPWIDGET_DISPLAY_ID))
                .isEqualTo(displayId);
        assertThat(bundle.getBoolean(AppWidgetManager.OPTION_APPWIDGET_RESTORE_COMPLETED))
                .isEqualTo(restoreCompleted);
    }

    @Test
    public void testUpdateAppWidgetById_contentUriPermissionDenied_throwsSecurityException() {
        setupMockUriGrantsManager(/* canAccess= */ false);
        int widgetId = setupHostAndWidget();

        assertThrows(
                SecurityException.class,
                () -> mManager.updateAppWidget(widgetId, createRemoteViewsWithContentUri()));
    }

    @Test
    public void testUpdateAppWidgetById_contentUriPermissionAllowed_passes() {
        UriGrantsManagerInternal mockUgm = setupMockUriGrantsManager(/* canAccess= */ true);
        int widgetId = setupHostAndWidget();

        mManager.updateAppWidget(widgetId, createRemoteViewsWithContentUri());

        verify(mockUgm, times(1)).checkUriPermission(any(), anyInt(), anyInt(), eq(true));
    }

    @Test
    public void testPartiallyUpdateAppWidgetById_uriPermissionDenied_throwsExp() {
        setupMockUriGrantsManager(/* canAccess= */ false);
        int widgetId = setupHostAndWidget();

        assertThrows(
                SecurityException.class,
                () ->
                        mManager.partiallyUpdateAppWidget(
                                widgetId, createRemoteViewsWithContentUri()));
    }

    @Test
    public void testPartiallyUpdateAppWidgetById_contentUriPermissionAllowed_passes() {
        UriGrantsManagerInternal mockUgm = setupMockUriGrantsManager(/* canAccess= */ true);
        int widgetId = setupHostAndWidget();

        mManager.partiallyUpdateAppWidget(widgetId, createRemoteViewsWithContentUri());

        verify(mockUgm, times(1)).checkUriPermission(any(), anyInt(), anyInt(), eq(true));
    }

    @Test
    public void testUpdateAppWidgetByProvider_contentUriPermissionDenied_throwsSecurityException() {
        setupMockUriGrantsManager(/* canAccess= */ false);
        ComponentName provider =
                mManager.getInstalledProvidersForPackage(mPkgName, null).get(0).provider;

        assertThrows(
                SecurityException.class,
                () -> mManager.updateAppWidget(provider, createRemoteViewsWithContentUri()));
    }

    @Test
    public void testUpdateAppWidgetByProvider_contentUriPermissionAllowed_passes() {
        UriGrantsManagerInternal mockUgm = setupMockUriGrantsManager(/* canAccess= */ true);
        ComponentName provider =
                mManager.getInstalledProvidersForPackage(mPkgName, null).get(0).provider;

        mManager.updateAppWidget(provider, createRemoteViewsWithContentUri());

        verify(mockUgm, times(1)).checkUriPermission(any(), anyInt(), anyInt(), eq(true));
    }

    @Test
    public void testSetWidgetPreview_contentUriPermissionDenied_throwsSecurityException() {
        setupMockUriGrantsManager(/* canAccess= */ false);
        ComponentName provider =
                mManager.getInstalledProvidersForPackage(mPkgName, null).get(0).provider;

        assertThrows(
                SecurityException.class,
                () ->
                        mManager.setWidgetPreview(
                                provider,
                                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                                createRemoteViewsWithContentUri()));
    }

    @Test
    public void testSetWidgetPreview_contentUriPermissionAllowed_passes() {
        UriGrantsManagerInternal mockUgm = setupMockUriGrantsManager(/* canAccess= */ true);
        ComponentName provider =
                mManager.getInstalledProvidersForPackage(mPkgName, null).get(0).provider;

        mManager.setWidgetPreview(
                provider,
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                createRemoteViewsWithContentUri());

        verify(mockUgm, times(1)).checkUriPermission(any(), anyInt(), anyInt(), eq(true));
    }

    @EnableFlags(Flags.FLAG_SERIALIZE_ALL_WIDGET_OPTIONS)
    @Test
    public void testSerializeAllAppWidgetOptions() throws Exception {
        Widget widget = new Widget();
        widget.host = new Host();
        Bundle options = new Bundle();
        options.putString("custom_key", "custom_value");
        options.putInt("another_custom_key", 12345);
        widget.options = options;

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.resolveSerializer(out);
        serializer.startDocument(null, true);
        AppWidgetServiceImpl.serializeAppWidget(
                serializer, widget, /* saveRestoreCompleted= */ true);
        serializer.endDocument();

        ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
        TypedXmlPullParser parser = Xml.resolvePullParser(in);
        assertThat(parser.next()).isEqualTo(XmlPullParser.START_TAG);
        assertThat(parser.getName()).isEqualTo("g");

        Bundle bundle = AppWidgetServiceImpl.parseWidgetIdOptions(parser);
        assertThat(bundle.getString("custom_key")).isEqualTo("custom_value");
        assertThat(bundle.getInt("another_custom_key")).isEqualTo(12345);
    }

    @Test
    public void testUpdateAppWidgetOptions_tooLarge_ignored() {
        int widgetId = setupHostAndWidget();

        Bundle largeOptions = new Bundle();
        byte[] largeArray = new byte[RemoteViews.MAX_SINGLE_PARCEL_SIZE + 100];
        largeOptions.putByteArray("large_data", largeArray);

        mManager.updateAppWidgetOptions(widgetId, largeOptions);

        Bundle updatedOptions = mManager.getAppWidgetOptions(widgetId);
        assertThat(updatedOptions.containsKey("large_data")).isFalse();
    }

    @EnableFlags(Flags.FLAG_SERIALIZE_ALL_WIDGET_OPTIONS)
    @Test
    public void testUpdateAppWidgetOptions_fromHost_sendsBroadcast() throws Exception {
        ComponentName otherProvider = null;
        for (AppWidgetProviderInfo provider : mManager.getInstalledProviders()) {
            if (!provider.provider.getPackageName().equals(mPkgName)) {
                otherProvider = provider.provider;
                break;
            }
        }
        assumeNotNull(otherProvider);

        mService.startListening(mMockHost, mPkgName, HOST_ID, new int[0]);
        int widgetId = bindNewWidget(otherProvider);

        Bundle options = new Bundle();
        options.putString("test_key", "test_value");

        mTestContext.mSentBroadcasts.clear();
        mManager.updateAppWidgetOptions(widgetId, options);
        flushMainThread();

        // Should NOT notify host via callback, because update is not from provider
        verify(mMockHost, times(0)).appWidgetOptionsChanged(anyInt(), any(Bundle.class));

        // Should send options changed broadcast to provider
        boolean broadcastSent = false;
        for (Intent intent : mTestContext.mSentBroadcasts) {
            if (AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED.equals(intent.getAction())
                    && otherProvider.equals(intent.getComponent())) {
                broadcastSent = true;
                break;
            }
        }
        assertTrue(
                "Broadcast ACTION_APPWIDGET_OPTIONS_CHANGED not sent to provider", broadcastSent);
    }

    @EnableFlags(Flags.FLAG_SERIALIZE_ALL_WIDGET_OPTIONS)
    @Test
    public void testUpdateAppWidgetOptions_fromProvider_samePackage_sendsBroadcast()
            throws Exception {
        int widgetId = setupHostAndWidget();

        Bundle options = new Bundle();
        options.putString("test_key", "test_value");

        mTestContext.mSentBroadcasts.clear();
        mManager.updateAppWidgetOptions(widgetId, options);
        flushMainThread();

        // Should NOT notify host via callback, because host and provider are in the same package
        verify(mMockHost, times(0)).appWidgetOptionsChanged(anyInt(), any(Bundle.class));

        // Should send options changed broadcast to provider
        boolean broadcastSent = false;
        for (Intent intent : mTestContext.mSentBroadcasts) {
            if (AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED.equals(intent.getAction())) {
                broadcastSent = true;
                break;
            }
        }
        assertTrue("Broadcast ACTION_APPWIDGET_OPTIONS_CHANGED should be sent", broadcastSent);
    }

    @EnableFlags(Flags.FLAG_SERIALIZE_ALL_WIDGET_OPTIONS)
    @Test
    public void testUpdateAppWidgetOptions_fromProvider_differentPackage_notifiesHost_noBroadcast()
            throws Exception {
        doNothing().when(mTestContext.getSpiedAppOpsManager()).checkPackage(anyInt(), anyString());
        mPkgName = "com.other.host";
        int widgetId = setupHostAndWidget();

        Bundle options = new Bundle();
        options.putString("test_key", "test_value");

        mTestContext.mSentBroadcasts.clear();
        mManager.updateAppWidgetOptions(widgetId, options);
        flushMainThread();

        // Should notify host via callback
        verify(mMockHost, times(1)).appWidgetOptionsChanged(eq(widgetId), any(Bundle.class));

        // Should NOT send options changed broadcast
        boolean broadcastSent = false;
        for (Intent intent : mTestContext.mSentBroadcasts) {
            if (AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED.equals(intent.getAction())) {
                broadcastSent = true;
                break;
            }
        }
        assertFalse(
                "Broadcast ACTION_APPWIDGET_OPTIONS_CHANGED should not be sent", broadcastSent);
    }

    private UriGrantsManagerInternal setupMockUriGrantsManager(boolean canAccess) {
        UriGrantsManagerInternal mockUgm = mock(UriGrantsManagerInternal.class);
        LocalServices.removeServiceForTest(UriGrantsManagerInternal.class);
        LocalServices.addService(UriGrantsManagerInternal.class, mockUgm);
        when(mockUgm.checkUriPermission(any(), anyInt(), anyInt(), eq(true))).thenReturn(canAccess);
        return mockUgm;
    }

    private RemoteViews createRemoteViewsWithContentUri() {
        RemoteViews views = new RemoteViews(mPkgName, R.layout.widget_preview);
        views.setImageViewUri(
                R.id.widget_preview, Uri.parse("content://com.example.provider/image.png"));
        return views;
    }

    @Test
    @EnableFlags(Flags.FLAG_REMOTE_VIEWS_PROTO)
    @DisableFlags(Flags.FLAG_SKIP_DESERIALIZATION_OF_PREVIEWS)
    public void testSetAndGetWidgetPreview_flagDisabled() throws Exception {
        setupHostAndWidget();
        ComponentName provider = new ComponentName(mTestContext, TestAppWidgetProvider.class);

        RemoteViews preview = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);

        assertTrue(mService.setWidgetPreview(provider,
            AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, preview));
        flushBackgroundThread();

        RemoteViews retrieved = mService.getWidgetPreview(mPkgName, provider,
            mTestContext.getUserId(), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);

        assertNotNull(retrieved);
        assertEquals(preview.getLayoutId(), retrieved.getLayoutId());
        assertEquals(preview.getPackage(), retrieved.getPackage());
    }

    @Test
    @EnableFlags({Flags.FLAG_REMOTE_VIEWS_PROTO, Flags.FLAG_SKIP_DESERIALIZATION_OF_PREVIEWS})
    public void testSetAndGetWidgetPreview_flagEnabled() throws Exception {
        setupHostAndWidget();
        ComponentName provider = new ComponentName(mTestContext, TestAppWidgetProvider.class);

        RemoteViews preview = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);

        assertTrue(mService.setWidgetPreview(provider,
            AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, preview));
        flushBackgroundThread();

        RemoteViews retrieved = mService.getWidgetPreview(mPkgName, provider,
            mTestContext.getUserId(), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);

        assertNotNull(retrieved);
        assertEquals(preview.getLayoutId(), retrieved.getLayoutId());
        assertEquals(preview.getPackage(), retrieved.getPackage());
    }

    @Test
    @EnableFlags({Flags.FLAG_REMOTE_VIEWS_PROTO, Flags.FLAG_SKIP_DESERIALIZATION_OF_PREVIEWS})
    public void testRemoveWidgetPreview_keepsOtherCategories() throws Exception {
        setupHostAndWidget();
        ComponentName provider = new ComponentName(mTestContext, TestAppWidgetProvider.class);

        RemoteViews previewA = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);
        RemoteViews previewB = new RemoteViews(mPkgName, android.R.layout.simple_list_item_2);

        // 1. Set previews for both categories A and B
        assertTrue(mService.setWidgetPreview(provider,
            AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, previewA));
        assertTrue(mService.setWidgetPreview(provider,
            AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD, previewB));
        flushBackgroundThread();

        // 2. Remove preview for Category A
        mService.removeWidgetPreview(provider, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);
        flushBackgroundThread();

        RemoteViews afterA = mService.getWidgetPreview(mPkgName, provider, mTestContext.getUserId(),
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);
        RemoteViews afterB = mService.getWidgetPreview(mPkgName, provider, mTestContext.getUserId(),
                AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD);

        // 3. Verify Category A is successfully removed (returns null)
        assertThat(afterA).isNull();

        // 4. Verify Category B remains available and is retrieved correctly
        assertThat(afterB).isNotNull();
        assertEquals(previewB.getLayoutId(), afterB.getLayoutId());
        assertEquals(previewB.getPackage(), afterB.getPackage());
    }


    /** Create a bitmap that is bigger than mMaxWidgetBitmapMemory. */
    private Bitmap createTooBigBitmap() {
        Display display = mTestContext.getDisplayNoVerify();
        Point size = new Point();
        display.getRealSize(size);
        return Bitmap.createBitmap(2 * size.x, 2 * size.y, Bitmap.Config.ARGB_8888);
    }

    private Widget setupWidgetWithTargetSdk(int targetSdk, RemoteViews views) {
        Widget widget = new Widget();
        widget.views = views;
        widget.provider = new Provider();
        widget.provider.id =
                new AppWidgetServiceImpl.ProviderId(
                        Process.myUid(),
                        new ComponentName(mPkgName, "Provider"),
                        mTestContext.getUserId());
        widget.provider.info = new AppWidgetProviderInfo();
        widget.provider.info.providerInfo = new ActivityInfo();
        widget.provider.info.providerInfo.applicationInfo = new ApplicationInfo();
        widget.provider.info.providerInfo.applicationInfo.targetSdkVersion = targetSdk;
        return widget;
    }

    private void verifyRestoreUpdateRecord(
            @NonNull
                    final List<AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord>
                            actualUpdates,
            @NonNull
                    final List<AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord>
                            expectedUpdates) {
        assertEquals(expectedUpdates.size(), actualUpdates.size());
        for (int i = 0; i < expectedUpdates.size(); i++) {
            final AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord expected =
                    expectedUpdates.get(i);
            final AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord actual =
                    actualUpdates.get(i);
            assertEquals(expected.oldId, actual.oldId);
            assertEquals(expected.newId, actual.newId);
            assertEquals(expected.notified, actual.notified);
        }
    }

    @NonNull
    private static Set<String> getMockPrunedApps() {
        final Set<String> mockPrunedApps = new ArraySet<>(10);
        for (int i = 0; i < 10; i++) {
            mockPrunedApps.add("com.example.app" + i);
        }
        return mockPrunedApps;
    }

    @NonNull
    private static SparseArray<
                    List<AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord>>
            getMockUpdates() {
        final SparseArray<List<AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord>>
                ret = new SparseArray<>(4);
        ret.put(0, new ArrayList<>());
        for (int i = 0; i < 5; i++) {
            final AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord record =
                    new AppWidgetServiceImpl.BackupRestoreController.RestoreUpdateRecord(5 - i, i);
            record.notified = (i % 2 == 1);
            final int key = (i < 3) ? 1 : 2;
            if (!ret.contains(key)) {
                ret.put(key, new ArrayList<>());
            }
            ret.get(key).add(record);
        }
        ret.put(3, new ArrayList<>());
        return ret;
    }

    private int setupHostAndWidget() {
        List<PendingHostUpdate> updates =
                mService.startListening(mMockHost, mPkgName, HOST_ID, new int[0]).getList();
        assertTrue(updates.isEmpty());
        return bindNewWidget();
    }

    private int bindNewWidget() {
        return bindNewWidget(new ComponentName(mTestContext, TestAppWidgetProvider.class));
    }

    private int bindNewWidget(ComponentName provider) {
        int widgetId = mService.allocateAppWidgetId(mPkgName, HOST_ID);
        assertTrue(mManager.bindAppWidgetIdIfAllowed(widgetId, provider));
        assertEquals(provider, mManager.getAppWidgetInfo(widgetId).provider);

        return widgetId;
    }

    private void flushMainThread() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        // Wait for main thread
        new Handler(mTestContext.getMainLooper()).post(latch::countDown);
        if (!latch.await(10, TimeUnit.SECONDS)) {
            throw new TimeoutException("MainThread timed out");
        }
        // Wait for service thread
        latch = new CountDownLatch(1);
        mService.getServiceThread().getThreadHandler().post(latch::countDown);
        if (!latch.await(10, TimeUnit.SECONDS)) {
            throw new TimeoutException("ServiceThread timed out");
        }
    }

    private int getDimensionResource(int resId) {
        return mTestContext.getResources().getDimensionPixelSize(resId);
    }

    private int getIntegerResource(int resId) {
        return mTestContext.getResources().getInteger(resId);
    }

    private static void saveBackupRestoreControllerState(
            @NonNull final File dst,
            @Nullable final AppWidgetServiceImpl.BackupRestoreController.State state)
            throws IOException {
        Objects.requireNonNull(dst);
        if (state == null) {
            return;
        }
        final AtomicFile file = new AtomicFile(dst);
        final FileOutputStream stream = file.startWrite();
        final TypedXmlSerializer out = Xml.resolveSerializer(stream);
        out.startDocument(null, true);
        AppWidgetXmlUtil.writeBackupRestoreControllerState(out, state);
        out.endDocument();
        file.finishWrite(stream);
    }

    private static AppWidgetServiceImpl.BackupRestoreController.State loadStateLocked(
            @NonNull final File dst) {
        Objects.requireNonNull(dst);
        final AtomicFile file = new AtomicFile(dst);
        try (FileInputStream stream = file.openRead()) {
            final TypedXmlPullParser parser = Xml.resolvePullParser(stream);
            int type;
            while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                    && type != XmlPullParser.START_TAG) {
                // drain whitespace, comments, etc.
            }
            return AppWidgetXmlUtil.readBackupRestoreControllerState(parser);
        } catch (IOException | XmlPullParserException e) {
            return null;
        }
    }

    private static void saveWidgetProviderInfoLocked(
            @NonNull final File dst, @Nullable final AppWidgetProviderInfo info)
            throws IOException {
        Objects.requireNonNull(dst);
        if (info == null) {
            return;
        }
        final AtomicFile file = new AtomicFile(dst);
        final FileOutputStream stream = file.startWrite();
        final TypedXmlSerializer out = Xml.resolveSerializer(stream);
        out.startDocument(null, true);
        out.startTag(null, "p");
        AppWidgetXmlUtil.writeAppWidgetProviderInfoLocked(out, info);
        out.endTag(null, "p");
        out.endDocument();
        file.finishWrite(stream);
    }

    public static AppWidgetProviderInfo loadAppWidgetProviderInfoLocked(@NonNull final File dst) {
        Objects.requireNonNull(dst);
        final AtomicFile file = new AtomicFile(dst);
        try (FileInputStream stream = file.openRead()) {
            final TypedXmlPullParser parser = Xml.resolvePullParser(stream);
            int type;
            while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                    && type != XmlPullParser.START_TAG) {
                // drain whitespace, comments, etc.
            }
            final String nodeName = parser.getName();
            if (!"p".equals(nodeName)) {
                return null;
            }
            return AppWidgetXmlUtil.readAppWidgetProviderInfoLocked(parser);
        } catch (IOException | XmlPullParserException e) {
            return null;
        }
    }

    private void flushBackgroundThread() throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        Handler handler = new Handler(BackgroundThread.get().getLooper());
        handler.post(latch::countDown);
        if (!latch.await(10, TimeUnit.SECONDS)) {
            throw new TimeoutException("BackgroundThread timed out");
        }
    }

    private void flushServiceThread() throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        Handler handler = mService.getServiceThread().getThreadHandler();
        handler.post(latch::countDown);
        if (!latch.await(10, TimeUnit.SECONDS)) {
            throw new TimeoutException("ServiceThread timed out");
        }
    }

    private void deleteDirectory(File directory) {
        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                deleteDirectory(file);
            }
        }
        directory.delete();
    }

    @Test
    public void restoreWidgetState_triggersUserStateLoad() throws Exception {
        int userId = mTestContext.getUserId();

        // Ensure memory is clean
        mService.resetStateForTest();

        // Prepare a minimal restore payload
        ByteArrayOutputStream outStream = new ByteArrayOutputStream();
        TypedXmlSerializer out = Xml.resolveSerializer(outStream);
        out.startDocument(null, true);
        out.startTag(null, "ws");
        out.attributeInt(null, "version", 1);
        out.attribute(null, "pkg", mPkgName);
        out.endTag(null, "ws");
        out.endDocument();
        byte[] restoredState = outStream.toByteArray();

        mService.restoreWidgetState(mPkgName, restoredState, userId);
        flushBackgroundThread();
        flushServiceThread();

        // If loading of data happened, getEnabledProfileIds must have been called.
        verify(mTestContext.getSpiedUserManager(), atLeastOnce()).getEnabledProfileIds(eq(userId));
    }

    @Test
    public void callbackHandler_usesCurrentCallbacks() throws Exception {
        int widgetId = setupHostAndWidget();

        Field handlerField = AppWidgetServiceImpl.class.getDeclaredField("mCallbackHandler");
        handlerField.setAccessible(true);
        Handler handler = (Handler) handlerField.get(mService);

        // Block the callback handler thread
        CountDownLatch blockLatch = new CountDownLatch(1);
        handler.post(
                () -> {
                    try {
                        blockLatch.await();
                    } catch (InterruptedException e) {
                        // Ignore
                    }
                });

        // Trigger update (message is queued behind the blocked runnable)
        RemoteViews views = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);
        mManager.updateAppWidget(widgetId, views);

        // Register Callback B (runs synchronously on test thread, updates host.callbacks)
        IAppWidgetHost mockHost2 = mock(IAppWidgetHost.class);
        IBinder mockHost2Binder = mock(IBinder.class);
        when(mockHost2.asBinder()).thenReturn(mockHost2Binder);
        mService.startListening(mockHost2, mPkgName, HOST_ID, new int[0]);

        // Unblock the callback handler
        blockLatch.countDown();

        // Flush threads to let the update be processed
        flushBackgroundThread();
        flushServiceThread();

        // The latest callback B must have received the update (not Callback A)
        verify(mockHost2, times(1)).updateAppWidget(eq(widgetId), any(RemoteViews.class));
        verify(mMockHost, never()).updateAppWidget(eq(widgetId), any(RemoteViews.class));
    }

    @Test
    public void packageAdded_resolvesAllPendingHosts() throws Exception {
        int restoredWidgetId1 = 43;
        int restoredWidgetId2 = 44;
        int hostId1 = 1025;
        int hostId2 = 1026;
        String pkgName = mPkgName;
        int myUid = Process.myUid();
        int userId = mTestContext.getUserId();

        // Prepare restored state with 2 hosts and 2 widgets.
        // Both hosts will get UID = -1 (simulated by package not found)
        ByteArrayOutputStream outStream = new ByteArrayOutputStream();
        TypedXmlSerializer out = Xml.newFastSerializer();
        out.setOutput(outStream, "UTF-8");
        out.startDocument(null, true);
        out.startTag(null, "ws");
        out.attributeInt(null, "version", 1);
        out.attribute(null, "pkg", pkgName);

        out.startTag(null, "p");
        out.attribute(null, "pkg", pkgName);
        out.attribute(null, "cl", "com.android.server.appwidget.TestAppWidgetProvider");
        out.endTag(null, "p");

        // Host 1
        out.startTag(null, "h");
        out.attribute(null, "pkg", pkgName);
        out.attributeIntHex(null, "id", hostId1);
        out.endTag(null, "h");

        // Host 2
        out.startTag(null, "h");
        out.attribute(null, "pkg", pkgName);
        out.attributeIntHex(null, "id", hostId2);
        out.endTag(null, "h");

        // Widget 1 on Host 1
        out.startTag(null, "g");
        out.attributeIntHex(null, "id", restoredWidgetId1);
        out.attributeIntHex(null, "h", 0); // index 0
        out.attributeIntHex(null, "p", 0);
        out.attributeBoolean(null, "restore_completed", true);
        out.attributeIntHex(null, "min_width", 16);
        out.endTag(null, "g");

        // Widget 2 on Host 2
        out.startTag(null, "g");
        out.attributeIntHex(null, "id", restoredWidgetId2);
        out.attributeIntHex(null, "h", 1); // index 1
        out.attributeIntHex(null, "p", 0);
        out.attributeBoolean(null, "restore_completed", true);
        out.attributeIntHex(null, "min_width", 32);
        out.endTag(null, "g");

        out.endTag(null, "ws");
        out.endDocument();
        byte[] restoredState = outStream.toByteArray();

        // Mock package manager to return null (simulate not installed) during restore
        when(mMockIPm.getPackageInfo(eq(pkgName), anyLong(), eq(userId))).thenReturn(null);

        // Restore state
        mService.restoreWidgetState(pkgName, restoredState, userId);
        flushBackgroundThread();
        flushServiceThread();

        // Verify access is denied to both widgets (hosts UID is -1)
        assertTrue(mService.getAppWidgetOptions(pkgName, restoredWidgetId1).isEmpty());
        assertTrue(mService.getAppWidgetOptions(pkgName, restoredWidgetId2).isEmpty());

        // Trigger resolution by sending broadcast
        // Update mock to return real UID now
        PackageInfo pi = new PackageInfo();
        pi.packageName = pkgName;
        pi.applicationInfo = new ApplicationInfo();
        pi.applicationInfo.uid = myUid;
        when(mMockIPm.getPackageInfo(eq(pkgName), anyLong(), eq(userId))).thenReturn(pi);

        // Stub getMainUser to return current test user
        doReturn(UserHandle.of(userId)).when(mTestContext.getSpiedUserManager()).getMainUser();
        doReturn(true)
                .when(mTestContext.getSpiedUserManager())
                .isUserUnlockingOrUnlocked(eq(userId));

        // Send package added broadcast
        Intent intent = new Intent(Intent.ACTION_PACKAGE_ADDED);
        intent.setData(Uri.parse("package:" + pkgName));
        intent.putExtra(Intent.EXTRA_UID, myUid);
        intent.putExtra(Intent.EXTRA_USER_HANDLE, userId);

        BroadcastReceiver receiver = mTestContext.getCapturedReceiver();
        assertNotNull("Receiver not registered", receiver);
        setPendingResult(receiver, userId);
        receiver.onReceive(mTestContext, intent);
        flushBackgroundThread();
        flushServiceThread();

        // Verify access is now allowed to BOTH widgets (both hosts resolved to myUid)
        ComponentName providerComponent =
                new ComponentName(pkgName, "com.android.server.appwidget.TestAppWidgetProvider");
        int[] localWidgetIds = mService.getAppWidgetIds(providerComponent);
        assertEquals("Should have 2 restored widgets", 2, localWidgetIds.length);

        // We don't strictly guarantee order, so check both options and match them
        Bundle optionsA = mService.getAppWidgetOptions(pkgName, localWidgetIds[0]);
        Bundle optionsB = mService.getAppWidgetOptions(pkgName, localWidgetIds[1]);

        assertFalse("Access denied to widget A", optionsA.isEmpty());
        assertFalse("Access denied to widget B", optionsB.isEmpty());

        int widthA = optionsA.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
        int widthB = optionsB.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);

        assertTrue("Expected width 16 or 32 for A, got " + widthA, widthA == 16 || widthA == 32);
        assertTrue("Expected width 16 or 32 for B, got " + widthB, widthB == 16 || widthB == 32);
        assertTrue("Both widgets have same width: " + widthA, widthA != widthB);
    }

    private void setPendingResult(BroadcastReceiver receiver, int sendingUserId) {
        try {
            Constructor<BroadcastReceiver.PendingResult> constructor =
                    BroadcastReceiver.PendingResult.class.getDeclaredConstructor(
                            int.class,
                            String.class,
                            Bundle.class,
                            int.class,
                            boolean.class,
                            boolean.class,
                            IBinder.class,
                            int.class,
                            int.class);
            constructor.setAccessible(true);
            BroadcastReceiver.PendingResult pendingResult =
                    constructor.newInstance(0, null, null, 0, false, false, null, sendingUserId, 0);

            Method setPendingResult =
                    BroadcastReceiver.class.getDeclaredMethod(
                            "setPendingResult", BroadcastReceiver.PendingResult.class);
            setPendingResult.setAccessible(true);
            setPendingResult.invoke(receiver, pendingResult);
        } catch (Exception e) {
            throw new RuntimeException("Failed to set pending result for testing", e);
        }
    }

    @Test
    public void restoreWidgetState_fullLifecycle() throws Exception {
        int restoredWidgetId = 42;
        int hostId = 1024;
        String pkgName = mPkgName;
        int myUid = Process.myUid();
        int userId = mTestContext.getUserId();

        // Start restore
        mService.systemRestoreStarting(userId);

        // Prepare restored state
        ByteArrayOutputStream outStream = new ByteArrayOutputStream();
        TypedXmlSerializer out = Xml.newFastSerializer();
        out.setOutput(outStream, "UTF-8");
        out.startDocument(null, true);
        out.startTag(null, "ws");
        out.attributeInt(null, "version", 1);
        out.attribute(null, "pkg", pkgName);

        out.startTag(null, "p");
        out.attribute(null, "pkg", "com.example.provider");
        out.attribute(null, "cl", "com.android.server.appwidget.TestAppWidgetProvider");
        out.endTag(null, "p");

        out.startTag(null, "h");
        out.attribute(null, "pkg", pkgName);
        out.attributeIntHex(null, "id", hostId);
        out.endTag(null, "h");

        out.startTag(null, "g");
        out.attributeIntHex(null, "id", restoredWidgetId);
        out.attributeIntHex(null, "h", 0);
        out.attributeIntHex(null, "p", 0);
        out.attributeBoolean(null, "restore_completed", true);
        out.endTag(null, "g");

        out.endTag(null, "ws");
        out.endDocument();
        byte[] restoredState = outStream.toByteArray();

        // Mock PM to return package info (installed)
        PackageInfo pi = new PackageInfo();
        pi.packageName = pkgName;
        pi.applicationInfo = new ApplicationInfo();
        pi.applicationInfo.uid = myUid;
        when(mMockIPm.getPackageInfo(eq(pkgName), anyLong(), eq(userId))).thenReturn(pi);

        // Restore state
        mService.restoreWidgetState(pkgName, restoredState, userId);
        flushBackgroundThread();
        flushServiceThread();

        // Verify no broadcasts yet (restore not finished)
        assertTrue(mTestContext.getSentBroadcasts().isEmpty());

        // Finish restore
        mService.systemRestoreFinished(userId);
        flushBackgroundThread();
        flushServiceThread();

        // Verify host broadcast is sent
        List<Intent> sent = mTestContext.getSentBroadcasts();
        assertEquals("Should have sent 1 broadcast", 1, sent.size());
        Intent intent = sent.get(0);
        assertEquals(AppWidgetManager.ACTION_APPWIDGET_HOST_RESTORED, intent.getAction());
        assertEquals(pkgName, intent.getPackage());
        assertEquals(hostId, intent.getIntExtra(AppWidgetManager.EXTRA_HOST_ID, -1));
        int[] oldIds = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_OLD_IDS);
        int[] newIds = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS);
        assertNotNull(oldIds);
        assertNotNull(newIds);
        assertEquals(1, oldIds.length);
        assertEquals(1, newIds.length);
        assertEquals(restoredWidgetId, oldIds[0]);
        assertTrue(newIds[0] >= 0);
    }

    @Test
    public void restoreWidgetState_hostAlreadyExists() throws Exception {
        int userId = mTestContext.getUserId();
        int hostId = HOST_ID;
        int restoredWidgetId = 99;
        int myUid = Process.myUid();

        String pkgName = mPkgName;

        // Setup host
        int existingWidgetId = setupHostAndWidget();

        // Prepare restored state
        ByteArrayOutputStream outStream = new ByteArrayOutputStream();
        TypedXmlSerializer out = Xml.newFastSerializer();
        out.setOutput(outStream, "UTF-8");
        out.startDocument(null, true);
        out.startTag(null, "ws");
        out.attributeInt(null, "version", 1);
        out.attribute(null, "pkg", pkgName);

        out.startTag(null, "p");
        out.attribute(null, "pkg", pkgName);
        out.attribute(null, "cl", "com.android.server.appwidget.TestAppWidgetProvider");
        out.endTag(null, "p");

        out.startTag(null, "h");
        out.attribute(null, "pkg", pkgName);
        out.attributeIntHex(null, "id", hostId);
        out.endTag(null, "h");

        out.startTag(null, "g");
        out.attributeIntHex(null, "id", restoredWidgetId);
        out.attributeIntHex(null, "h", 0);
        out.attributeIntHex(null, "p", 0);
        out.attributeBoolean(null, "restore_completed", true);
        out.endTag(null, "g");

        out.endTag(null, "ws");
        out.endDocument();
        byte[] restoredState = outStream.toByteArray();

        // Mock PM to return package info (installed)
        PackageInfo pi = new PackageInfo();
        pi.packageName = pkgName;
        pi.applicationInfo = new ApplicationInfo();
        pi.applicationInfo.uid = myUid;
        when(mMockIPm.getPackageInfo(eq(pkgName), anyLong(), eq(userId))).thenReturn(pi);

        // Restore state
        mService.restoreWidgetState(pkgName, restoredState, userId);
        flushBackgroundThread();
        flushServiceThread();

        // Verify we can get the restored widget ID
        ComponentName providerComponent =
                new ComponentName(pkgName, "com.android.server.appwidget.TestAppWidgetProvider");
        int[] localWidgetIds = mService.getAppWidgetIds(providerComponent);
        assertEquals("Should have 1 widget (existing was pruned)", 1, localWidgetIds.length);

        int restoredLocalId = localWidgetIds[0];
        assertTrue(existingWidgetId != restoredLocalId);

        // Verify access is allowed immediately
        assertFalse(mService.getAppWidgetOptions(pkgName, restoredLocalId).isEmpty());
    }

    @Test
    public void restoreWidgetState_packageMismatch() throws Exception {
        int userId = mTestContext.getUserId();
        String pkgName = mPkgName;
        String otherPkgName = "com.example.other";
        int myUid = Process.myUid();

        // Prepare restored state with pkg mismatch
        ByteArrayOutputStream outStream = new ByteArrayOutputStream();
        TypedXmlSerializer out = Xml.newFastSerializer();
        out.setOutput(outStream, "UTF-8");
        out.startDocument(null, true);
        out.startTag(null, "ws");
        out.attributeInt(null, "version", 1);
        out.attribute(null, "pkg", otherPkgName);
        out.endTag(null, "ws");
        out.endDocument();
        byte[] restoredState = outStream.toByteArray();

        // Mock PM to return package info (installed)
        PackageInfo pi = new PackageInfo();
        pi.packageName = pkgName;
        pi.applicationInfo = new ApplicationInfo();
        pi.applicationInfo.uid = myUid;
        when(mMockIPm.getPackageInfo(eq(pkgName), anyLong(), eq(userId))).thenReturn(pi);

        // Restore state
        mService.restoreWidgetState(pkgName, restoredState, userId);
        flushBackgroundThread();
        flushServiceThread();

        // If package mismatch, it should abort and not load anything.
        ComponentName providerComponent =
                new ComponentName(pkgName, "com.android.server.appwidget.TestAppWidgetProvider");
        int[] localWidgetIds = mService.getAppWidgetIds(providerComponent);
        assertEquals("Should have 0 widgets", 0, localWidgetIds.length);
    }

    @Test
    public void restoreWidgetState_versionUnsupported() throws Exception {
        int userId = mTestContext.getUserId();
        String pkgName = mPkgName;
        int myUid = Process.myUid();

        // Prepare restored state with version 3
        ByteArrayOutputStream outStream = new ByteArrayOutputStream();
        TypedXmlSerializer out = Xml.newFastSerializer();
        out.setOutput(outStream, "UTF-8");
        out.startDocument(null, true);
        out.startTag(null, "ws");
        out.attributeInt(null, "version", 3); // Unsupported version
        out.attribute(null, "pkg", pkgName);
        out.endTag(null, "ws");
        out.endDocument();
        byte[] restoredState = outStream.toByteArray();

        // Mock PM to return package info (installed)
        PackageInfo pi = new PackageInfo();
        pi.packageName = pkgName;
        pi.applicationInfo = new ApplicationInfo();
        pi.applicationInfo.uid = myUid;
        when(mMockIPm.getPackageInfo(eq(pkgName), anyLong(), eq(userId))).thenReturn(pi);

        // Restore state
        mService.restoreWidgetState(pkgName, restoredState, userId);
        flushBackgroundThread();
        flushServiceThread();

        // Should abort and not load anything
        ComponentName providerComponent =
                new ComponentName(pkgName, "com.android.server.appwidget.TestAppWidgetProvider");
        int[] localWidgetIds = mService.getAppWidgetIds(providerComponent);
        assertEquals("Should have 0 widgets", 0, localWidgetIds.length);
    }

    @Test
    @DisableFlags(Flags.FLAG_DELETE_WIDGET_SKIP_NULL_UPDATE)
    public void testDeleteWidgets_flagDisabled_sendsNullUpdateAndRemoved() throws Exception {
        int widgetId = setupHostAndWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();
        verify(mMockHost, times(1)).updateAppWidget(eq(widgetId), any(RemoteViews.class));

        int userId = mTestContext.getUserId();
        doReturn(true)
                .when(mTestContext.getSpiedUserManager())
                .isUserUnlockingOrUnlocked(anyInt());

        doReturn(new ParceledListSlice<>(Collections.emptyList()))
                .when(mMockIPm)
                .queryIntentReceivers(any(), any(), anyLong(), anyInt());

        PackageMonitor packageMonitor = mService.mPackageMonitor;
        Field userIdField = PackageMonitor.class.getDeclaredField("mChangeUserId");
        userIdField.setAccessible(true);
        userIdField.set(packageMonitor, userId);

        Handler handler = new Handler(mService.mServiceThread.getLooper());
        CountDownLatch latch = new CountDownLatch(1);
        handler.post(
                () -> {
                    packageMonitor.onPackageAppLockEnabled(mPkgName);
                    latch.countDown();
                });
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        flushBackgroundThread();
        flushServiceThread();
        flushMainThread();

        verify(mMockHost, times(1)).updateAppWidget(eq(widgetId), isNull());
        verify(mMockHost, times(1)).appWidgetRemoved(eq(widgetId));
    }

    @Test
    @EnableFlags(Flags.FLAG_DELETE_WIDGET_SKIP_NULL_UPDATE)
    public void testDeleteWidgets_flagEnabled_skipsNullUpdate() throws Exception {
        int widgetId = setupHostAndWidget();
        RemoteViews view = new RemoteViews(mPkgName, android.R.layout.simple_list_item_1);
        mManager.updateAppWidget(widgetId, view);
        flushMainThread();
        verify(mMockHost, times(1)).updateAppWidget(eq(widgetId), any(RemoteViews.class));

        int userId = mTestContext.getUserId();
        doReturn(true)
                .when(mTestContext.getSpiedUserManager())
                .isUserUnlockingOrUnlocked(anyInt());

        doReturn(new ParceledListSlice<>(Collections.emptyList()))
                .when(mMockIPm)
                .queryIntentReceivers(any(), any(), anyLong(), anyInt());

        PackageMonitor packageMonitor = mService.mPackageMonitor;
        Field userIdField = PackageMonitor.class.getDeclaredField("mChangeUserId");
        userIdField.setAccessible(true);
        userIdField.set(packageMonitor, userId);

        Handler handler = new Handler(mService.mServiceThread.getLooper());
        CountDownLatch latch = new CountDownLatch(1);
        handler.post(
                () -> {
                    packageMonitor.onPackageAppLockEnabled(mPkgName);
                    latch.countDown();
                });
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        flushBackgroundThread();
        flushServiceThread();
        flushMainThread();

        verify(mMockHost, never()).updateAppWidget(eq(widgetId), isNull());
        verify(mMockHost, times(1)).appWidgetRemoved(eq(widgetId));
    }

    @Test
    public void testOnShellCommand() {
        ShellCallback shellCallback = new ShellCallback();
        ResultReceiver resultReceiver = new ResultReceiver(new Handler(Looper.getMainLooper()));
        mService.onShellCommand(
                FileDescriptor.in,
                FileDescriptor.out,
                FileDescriptor.err,
                new String[]{"help"},
                shellCallback,
                resultReceiver);
    }

    @Test
    public void testGetInstalledProvidersForProfile_whenProfileIsLocked_doesNotThrow() {
        int callingUserId = mTestContext.getUserId();
        int profileId = 10;

        UserInfo profileInfo = new UserInfo(profileId, "Work Profile", UserInfo.FLAG_PROFILE);
        UserInfo parentInfo = new UserInfo(callingUserId, "Primary", UserInfo.FLAG_PRIMARY);
        doReturn(profileInfo).when(mTestContext.getSpiedUserManager()).getUserInfo(profileId);
        doReturn(parentInfo).when(mTestContext.getSpiedUserManager()).getUserInfo(callingUserId);
        doReturn(parentInfo).when(mTestContext.getSpiedUserManager()).getProfileParent(profileId);
        doReturn(new int[]{callingUserId, profileId})
                .when(mTestContext.getSpiedUserManager())
                .getEnabledProfileIds(callingUserId);

        doReturn(true)
                .when(mTestContext.getSpiedUserManager())
                .isUserUnlockingOrUnlocked(callingUserId);
        doReturn(false)
                .when(mTestContext.getSpiedUserManager())
                .isUserUnlockingOrUnlocked(profileId);

        ParceledListSlice<AppWidgetProviderInfo> providers =
                mService.getInstalledProvidersForProfile(
                        AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, profileId, null);

        assertThat(providers).isNotNull();
    }

    @Test
    public void testGetInstalledProvidersForProfile_whenSecondaryUserLocked_doesNotThrow() {
        int secondaryUserId = 10;

        UserInfo secondaryUserInfo =
                new UserInfo(secondaryUserId, "Secondary", UserInfo.FLAG_FULL);
        doReturn(secondaryUserInfo)
                .when(mTestContext.getSpiedUserManager())
                .getUserInfo(secondaryUserId);
        doReturn(null).when(mTestContext.getSpiedUserManager()).getProfileParent(secondaryUserId);
        doReturn(new int[]{secondaryUserId})
                .when(mTestContext.getSpiedUserManager())
                .getEnabledProfileIds(secondaryUserId);

        doReturn(false)
                .when(mTestContext.getSpiedUserManager())
                .isUserUnlockingOrUnlocked(secondaryUserId);

        ParceledListSlice<AppWidgetProviderInfo> providers =
                mService.getInstalledProvidersForProfile(
                        AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, secondaryUserId, null);

        assertThat(providers).isNotNull();
    }

    @Test
    public void testGetInstalledProvidersForProfile_whenSecondaryUserUnlocked_succeeds() {
        int secondaryUserId = 10;

        UserInfo secondaryUserInfo =
                new UserInfo(secondaryUserId, "Secondary", UserInfo.FLAG_FULL);
        doReturn(secondaryUserInfo)
                .when(mTestContext.getSpiedUserManager())
                .getUserInfo(secondaryUserId);
        doReturn(null).when(mTestContext.getSpiedUserManager()).getProfileParent(secondaryUserId);
        doReturn(new int[]{secondaryUserId})
                .when(mTestContext.getSpiedUserManager())
                .getEnabledProfileIds(secondaryUserId);

        doReturn(true)
                .when(mTestContext.getSpiedUserManager())
                .isUserUnlockingOrUnlocked(secondaryUserId);

        ParceledListSlice<AppWidgetProviderInfo> providers =
                mService.getInstalledProvidersForProfile(
                        AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, secondaryUserId, null);

        assertThat(providers).isNotNull();
    }

    private class TestContext extends ContextWrapper {
        private PackageManager mPackageManager;
        private UserManager mSpiedUserManager;
        private AppOpsManager mSpiedAppOpsManager;

        private @Nullable BroadcastReceiver mReceiver;
        private final List<Intent> mSentBroadcasts = new ArrayList<>();

        public TestContext() {
            super(InstrumentationRegistry.getInstrumentation().getTargetContext());
            mPackageManager = super.getPackageManager();
            UserManager realUserManager = getBaseContext().getSystemService(UserManager.class);
            mSpiedUserManager = spy(realUserManager);

            var realAppOpsManager = getBaseContext().getSystemService(AppOpsManager.class);
            mSpiedAppOpsManager = spy(realAppOpsManager);
        }

        void setPackageManager(PackageManager pm) {
            mPackageManager = pm;
        }

        UserManager getSpiedUserManager() {
            return mSpiedUserManager;
        }

        AppOpsManager getSpiedAppOpsManager() {
            return mSpiedAppOpsManager;
        }

        @Nullable
        BroadcastReceiver getCapturedReceiver() {
            return mReceiver;
        }

        List<Intent> getSentBroadcasts() {
            return mSentBroadcasts;
        }

        @Override
        public PackageManager getPackageManager() {
            return mPackageManager;
        }

        @Override
        public Object getSystemService(String name) {
            return switch (name) {
                case Context.USER_SERVICE -> mSpiedUserManager;
                case Context.APP_OPS_SERVICE -> mSpiedAppOpsManager;
                default -> super.getSystemService(name);
            };
        }

        @Override
        public Intent registerReceiverAsUser(
                BroadcastReceiver receiver,
                UserHandle user,
                IntentFilter filter,
                String broadcastPermission,
                Handler scheduler) {
            mReceiver = receiver;
            return null;
        }

        @Override
        public void unregisterReceiver(BroadcastReceiver receiver) {
            // ignore.
        }

        @Override
        public void enforceCallingOrSelfPermission(String permission, String message) {
            // ignore.
        }

        @Override
        public int checkCallingPermission(String permission) {
            return PackageManager.PERMISSION_GRANTED;
        }

        @Override
        public int checkCallingOrSelfPermission(String permission) {
            return PackageManager.PERMISSION_GRANTED;
        }

        @Override
        public void sendBroadcastAsUser(Intent intent, UserHandle user) {
            mSentBroadcasts.add(intent);
        }

        @Override
        public void sendBroadcastAsUser(
                Intent intent, UserHandle user, String receiverPermission, Bundle options) {
            mSentBroadcasts.add(intent);
        }
    }
}
