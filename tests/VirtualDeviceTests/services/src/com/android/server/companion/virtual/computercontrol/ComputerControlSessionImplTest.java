/*
 * Copyright 2025 The Android Open Source Project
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

import static android.companion.virtual.VirtualDeviceParams.DEVICE_POLICY_CUSTOM;
import static android.companion.virtual.VirtualDeviceParams.DEVICE_POLICY_DEFAULT;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_ACTIVITY;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_BLOCKED_ACTIVITY;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_DEFAULT_DEVICE_CAMERA_ACCESS;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_RECENTS;
import static android.companion.virtual.computercontrol.ComputerControlSession.BLOCK_REASON_AUTHENTICATION_PROMPT_REQUESTED;
import static android.companion.virtual.computercontrol.ComputerControlSession.BLOCK_REASON_CALLER_INITIATED;
import static android.companion.virtual.computercontrol.ComputerControlSession.BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH;
import static android.companion.virtual.computercontrol.ComputerControlSession.BLOCK_REASON_SECURE_CONTENT;
import static android.companion.virtual.computercontrol.ComputerControlSession.BLOCK_REASON_SUSPENDED;
import static android.companion.virtual.computercontrol.ComputerControlSession.CLOSE_REASON_CALLER_INITIATED;
import static android.companion.virtual.computercontrol.ComputerControlSession.CLOSE_REASON_SESSION_EMPTY;
import static android.companion.virtual.computercontrol.ComputerControlSession.CLOSE_REASON_SESSION_TIMED_OUT;

import static com.android.server.companion.virtual.computercontrol.ComputerControlSessionImpl.CLOSE_ON_DISPLAY_EMPTY_TIMEOUT_MS;
import static com.android.server.companion.virtual.computercontrol.ComputerControlSessionImpl.HANDOVER_FALLBACK_TIMEOUT_MS;
import static com.android.server.companion.virtual.computercontrol.ComputerControlSessionImpl.KEY_EVENT_DELAY_MS;
import static com.android.server.companion.virtual.computercontrol.ComputerControlSessionImpl.LONG_PRESS_TIMEOUT_MULTIPLIER;
import static com.android.server.companion.virtual.computercontrol.ComputerControlSessionImpl.PRODUCT_ID_TOUCHSCREEN;
import static com.android.server.companion.virtual.computercontrol.ComputerControlSessionImpl.SWIPE_STEPS;
import static com.android.server.companion.virtual.computercontrol.ComputerControlSessionImpl.TOUCH_EVENT_DELAY_MS;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.ActivityTaskManager;
import android.app.AppInteractionAccessServiceInterface;
import android.app.AppInteractionAttribution;
import android.app.IApplicationThread;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.TaskStackListener;
import android.companion.virtual.ActivityPolicyExemption;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.VirtualDeviceManager.VirtualDevice;
import android.companion.virtual.VirtualDeviceParams;
import android.companion.virtual.audio.AudioCapture;
import android.companion.virtual.audio.AudioInjection;
import android.companion.virtual.audio.VirtualAudioDevice;
import android.companion.virtual.computercontrol.ComputerControlConsentManager;
import android.companion.virtual.computercontrol.ComputerControlNotificationParams;
import android.companion.virtual.computercontrol.ComputerControlSession;
import android.companion.virtual.computercontrol.ComputerControlSessionParams;
import android.companion.virtual.computercontrol.ComputerControlUiSnapshot;
import android.companion.virtual.computercontrol.IComputerControlLifecycleCallback;
import android.companion.virtual.computercontrol.IComputerControlSession.IInteractionResultReceiver;
import android.companion.virtual.computercontrol.IComputerControlSession.IUiSnapshotResultReceiver;
import android.companion.virtual.computercontrol.IComputerControlSessionCallback;
import android.companion.virtual.computercontrol.IInteractiveMirror;
import android.companion.virtual.computercontrol.IStabilityListener;
import android.companion.virtual.computercontrol.ITargetPackagesAdditionCallback;
import android.companion.virtualdevice.flags.Flags;
import android.content.AttributionSource;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Insets;
import android.gui.DropInputMode;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.display.IDisplayManager;
import android.hardware.display.VirtualDisplay;
import android.hardware.display.VirtualDisplayConfig;
import android.hardware.input.IInputManager;
import android.hardware.input.InputManager;
import android.hardware.input.InputManagerGlobal;
import android.hardware.input.VirtualKeyboardConfig;
import android.hardware.input.VirtualTouchEvent;
import android.hardware.input.VirtualTouchscreen;
import android.hardware.input.VirtualTouchscreenConfig;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;
import android.view.DisplayAddress;
import android.view.DisplayInfo;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.view.autofill.AutofillManagerInternal;
import android.view.inputmethod.EditorInfo;
import android.window.ScreenCaptureInternal.ScreenshotHardwareBuffer;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.inputmethod.IRemoteComputerControlInputConnection;
import com.android.internal.os.IResultReceiver;
import com.android.internal.util.FunctionalUtils;
import com.android.server.LocalServices;
import com.android.server.appinteraction.AppInteractionService;
import com.android.server.companion.virtual.VirtualDeviceManagerInternal;
import com.android.server.input.InputManagerInternal;
import com.android.server.inputmethod.InputMethodManagerInternal;
import com.android.server.notification.NotificationManagerInternal;
import com.android.server.pm.LauncherAppsService.LauncherAppsServiceInternal;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.permission.PermissionManagerServiceInterface;
import com.android.server.wm.ActivityAssistInfo;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.SafeActivityOptions;
import com.android.server.wm.WindowManagerInternal;
import com.android.testing.wm.util.StubTransaction;

import junitparams.JUnitParamsRunner;
import junitparams.Parameters;

import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Run test: atest ComputerControlSessionImplTest
 */
@Presubmit
@RunWith(JUnitParamsRunner.class)
public class ComputerControlSessionImplTest {
    private static final int USER_ID = UserHandle.USER_SYSTEM;
    private static final int MAIN_DISPLAY_ID = 41;
    private static final int VIRTUAL_DISPLAY_ID = 42;
    private static final int DISPLAY_WIDTH = 600;
    private static final int DISPLAY_HEIGHT = 1000;
    private static final int DISPLAY_DPI = 480;
    private static final int LONG_PRESS_STEP_COUNT = 5;
    private static final int ALLOWED_TASK_ID = 123;
    private static final int DISALLOWED_TASK_ID = 999;
    private static final String TARGET_PACKAGE_1 = "com.android.foo";
    private static final String TARGET_PACKAGE_2 = "com.android.bar";
    private static final List<String> TARGET_PACKAGE_NAMES =
            List.of(TARGET_PACKAGE_1, TARGET_PACKAGE_2);
    private static final String UNDECLARED_TARGET_PACKAGE = "com.android.baz";
    private static final String TARGET_CLASS = "com.android.foo.FooActivity";
    private static final String ATTRIBUTION_TAG = "tag";
    private static final long GLOBAL_TIMEOUT_MILLIS = 10000L;
    private static final long SCHEDULER_IDLE_TIMEOUT_MS = 1000L;
    private static final long UI_THREAD_TIMEOUT_MS = 1000L;
    private static final long ASYNC_TIMEOUT_MS = 500L;
    private static final String AGENT_PACKAGE = "com.package";
    private static final String RANDOM_UUID_REGEX =
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";
    private final ArgumentCaptor<TaskStackListener> mTaskStackListenerCaptor =
            ArgumentCaptor.forClass(TaskStackListener.class);

    @BeforeClass
    public static void warmUpGraphics() {
        try {
            SurfaceControl sc = new SurfaceControl.Builder()
                    .setName("WarmUpSurfaceControl")
                    .setBufferSize(1, 1)
                    .build();
            Surface s = new Surface(sc);
            s.release();
            sc.release();
        } catch (Exception e) {
            // Ignore, just warming up
        }
    }
    private static final ComponentName TEST_COMPONENT = new ComponentName(TARGET_PACKAGE_1,
            TARGET_CLASS);
    private static final ComponentName BLOCKED_COMPONENT = new ComponentName(
            UNDECLARED_TARGET_PACKAGE, ".Activity");
    private static final AppInteractionAttribution APP_INTERACTION_ATTRIBUTION =
            new AppInteractionAttribution.Builder(
                            AppInteractionAttribution.INTERACTION_TYPE_USER_QUERY)
                    .build();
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

    @FunctionalInterface
    private interface Interactor {
        void interact(ComputerControlSessionImpl t) throws Exception;
    }

    private static final List<Interactor> ALL_INTERACTIONS = List.of(
            (session) -> session.tap(0, 0, null), (session) -> session.swipe(0, 0, 1, 1, null),
            (session) -> session.longPress(0, 0, null),
            (session) -> session.performAction(ComputerControlSession.ACTION_GO_BACK, null),
            (session) -> session.insertText("text", true, true, null)
    );

    private static class TestPolicy implements ComputerControlInteractionPolicy {
        private final int mResult;
        private final List<String> mCheckedInteractions = new ArrayList<>();
        private ScreenshotHardwareBuffer mCapturedScreenshot;
        private ComputerControlUiSnapshot mCapturedUiSnapshot;

        TestPolicy(int result) {
            mResult = result;
        }

        List<String> getCheckedInteractions() {
            return mCheckedInteractions;
        }

        ScreenshotHardwareBuffer getCapturedScreenshot() {
            return mCapturedScreenshot;
        }

        ComputerControlUiSnapshot getCapturedUiSnapshot() {
            return mCapturedUiSnapshot;
        }

        @Override
        public void checkInteractionFallback(String interactionName, Callback callback) {
            mCheckedInteractions.add(interactionName);
            callback.onResult(mResult);
        }

        @Override
        public void checkScreenshot(ScreenshotHardwareBuffer screenshot, Callback callback) {
            mCheckedInteractions.add("screenshot");
            mCapturedScreenshot = screenshot;
            callback.onResult(mResult);
        }

        @Override
        public void checkUiSnapshot(ComputerControlUiSnapshot snapshot, Callback callback) {
            mCheckedInteractions.add("uiSnapshot");
            mCapturedUiSnapshot = snapshot;
            callback.onResult(mResult);
        }
    }

    @FunctionalInterface
    private interface PolicyInteractionConsumer {
        void accept(ComputerControlSessionImpl session, IInteractionResultReceiver receiver)
                throws Exception;
    }

    private record PolicyInteractionTestCase(
            String name,
            PolicyInteractionConsumer interactor
    ) {}

    private static final List<PolicyInteractionTestCase> ALL_POLICY_INTERACTIONS = List.of(
            new PolicyInteractionTestCase(
                    "startActivity",
                    (session, receiver) -> {
                        Intent intent = new Intent(Intent.ACTION_VIEW).setPackage(TARGET_PACKAGE_1);
                        session.startActivity(intent, /* options= */ null, receiver);
                    }
            ),
            new PolicyInteractionTestCase(
                    "startShortcut",
                    (session, receiver) -> session.startShortcut(
                            TARGET_PACKAGE_1, "shortcut_id", /* options= */ null, receiver)
            ),
            new PolicyInteractionTestCase(
                    "tap",
                    (session, receiver) -> session.tap(10, 20, receiver)
            ),
            new PolicyInteractionTestCase(
                    "swipe",
                    (session, receiver) -> session.swipe(10, 20, 30, 40, receiver)
            ),
            new PolicyInteractionTestCase(
                    "longPress",
                    (session, receiver) -> session.longPress(10, 20, receiver)
            ),
            new PolicyInteractionTestCase(
                    "performAction",
                    (session, receiver) -> session.performAction(
                            ComputerControlSession.ACTION_GO_BACK, receiver)
            ),
            new PolicyInteractionTestCase(
                    "insertText",
                    (session, receiver) -> session.insertText(
                            "sample text",
                            /* replaceExisting= */ false,
                            /* commit= */ false,
                            receiver)
            )
    );

    @Rule
    public SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Mock
    private IDisplayManager mDisplayManager;
    @Mock
    private AccessibilityManager mAccessibilityManager;
    @Mock
    private ComputerControlSessionImpl.BinderDelegate mBinderDelegate;
    @Mock
    private PackageManager mOwnerPackageManager;
    @Mock
    private NotificationManager mNotificationManager;
    @Mock
    private NotificationManagerInternal mNotificationManagerInternal;
    @Mock
    private WindowManager mWindowManager;
    @Mock
    private WindowManagerInternal mWindowManagerInternal;
    @Mock
    private UserManagerInternal mUserManagerInternal;
    @Mock
    private InputMethodManagerInternal mInputMethodManagerInternal;
    @Mock
    private InputManagerInternal mInputManagerInternal;
    @Mock
    private ActivityTaskManager mMockActivityTaskManager;
    @Mock
    private ActivityTaskManagerInternal mActivityTaskManagerInternal;
    @Mock
    private ViewConfiguration mViewConfiguration;
    @Mock
    private ComputerControlSessionProcessor.VirtualDeviceFactory mVirtualDeviceFactory;
    @Mock
    private IComputerControlLifecycleCallback mLifecycleCallback;
    @Mock
    private Surface mClientSurface;
    @Mock
    private PowerManager mPowerManager;
    @Mock
    private PowerManager.WakeLock mPowerManagerWakeLock;
    @Mock
    private Consumer<ComputerControlSessionImpl> mOnClosedListener;
    @Mock
    private VirtualDevice mVirtualDevice;
    @Mock
    private VirtualDisplay mVirtualDisplay;
    @Mock
    private Display mDisplay;
    @Mock
    private IRemoteComputerControlInputConnection mRemoteComputerControlInputConnection;
    @Mock
    private IInputManager mIInputManager;
    private InputManagerGlobal.TestSession mInputManagerGlobalSession;
    @Mock
    private VirtualTouchscreen mVirtualTouchscreen;
    @Mock
    private VirtualAudioDevice mVirtualAudioDevice;
    @Mock
    private AudioInjection mAudioInjection;
    @Mock
    private AudioCapture mAudioCapture;
    @Mock
    private UserHandle mUserHandle;
    @Mock
    private IntentSender mIntentSender;
    @Mock
    private ComputerControlPackageManager mComputerControlPackageManager;
    @Mock
    private ComputerControlConsentController mConsentController;
    @Mock
    private PermissionManagerServiceInterface mPermissionManager;
    @Mock
    private VirtualDeviceManagerInternal mVirtualDeviceManagerInternal;
    @Mock
    private LauncherAppsServiceInternal mLauncherAppsServiceInternal;
    private ComputerControlPendingIntentFactory mPendingIntentFactory;
    @Mock
    private AppInteractionService mAppInteractionService;
    @Mock
    private AppInteractionAccessServiceInterface mAppInteractionAccessService;
    @Mock
    private IApplicationThread mAppThread;
    @Mock
    private IComputerControlSessionCallback mCallback;
    @Mock
    private AutofillManagerInternal mMockAutofillManagerInternal;
    @Mock
    private IInteractionResultReceiver mInteractionResultReceiver;
    @Mock
    private ITargetPackagesAdditionCallback mTargetPackagesAdditionCallback;
    @Mock
    private IResultReceiver mA11yEmbeddedConnectionReceiver;
    private TestPolicy mRemotePolicy;

    @Captor
    private ArgumentCaptor<Intent> mIntentArgumentCaptor;
    @Captor
    private ArgumentCaptor<Intent[]> mIntentArrayArgumentCaptor;
    @Captor
    private ArgumentCaptor<Bundle> mBundleArgumentCaptor;
    @Captor
    private ArgumentCaptor<VirtualDeviceParams> mVirtualDeviceParamsArgumentCaptor;
    @Captor
    private ArgumentCaptor<VirtualDisplayConfig> mVirtualDisplayConfigArgumentCaptor;
    @Captor
    private ArgumentCaptor<VirtualTouchscreenConfig> mVirtualTouchscreenConfigArgumentCaptor;
    @Captor
    private ArgumentCaptor<VirtualKeyboardConfig> mVirtualKeyboardConfigArgumentCaptor;
    @Captor
    private ArgumentCaptor<VirtualDeviceManager.ActivityListener> mActivityListenerArgumentCaptor;
    @Captor
    private ArgumentCaptor<SurfaceControl> mSurfaceControlArgumentCaptor;
    @Captor
    private ArgumentCaptor<Consumer<Boolean>> mWindowsDrawnCallbackCaptor;
    @Captor
    private ArgumentCaptor<WindowManager.LayoutParams> mLayoutParamsCaptor;

    private SurfaceControl.Transaction mTransaction;
    private AutoCloseable mMockitoSession;
    private ComputerControlSessionImpl mSession;
    private final IBinder mAppToken = new Binder();
    private final ComputerControlSessionParams mDefaultParams =
            new ComputerControlSessionParams.Builder()
                    .setName(ComputerControlSessionImplTest.class.getSimpleName())
                    .setTargetPackageNames(TARGET_PACKAGE_NAMES)
                    .setAppInteractionAttribution(APP_INTERACTION_ATTRIBUTION)
                    .setNotificationParams(NOTIFICATION_PARAMS)
                    .setTargetComputerControlVersion(
                            ComputerControlSessionParams
                                .MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17)
                    .setPreviewIntent(Mockito.mock(PendingIntent.class))
                    .build();
    private final Context mContext =
            spy(new ContextWrapper(
                    InstrumentationRegistry.getInstrumentation().getTargetContext()));
    private final EditorInfo mEditorInfo = new EditorInfo();
    private ScheduledExecutorService mScheduler =
            Executors.newSingleThreadScheduledExecutor();

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);
        mTransaction = spy(new StubTransaction());

        final Context ownerContext = spy(new ContextWrapper(
                InstrumentationRegistry.getInstrumentation().getTargetContext()));
        when(mContext.createContextAsUser(UserHandle.of(USER_ID), /* flags = */ 0))
                .thenReturn(ownerContext);
        when(ownerContext.getPackageManager()).thenReturn(mOwnerPackageManager);
        when(ownerContext.getSystemService(Context.NOTIFICATION_SERVICE))
                .thenReturn(mNotificationManager);

        final Context displayContext = spy(new ContextWrapper(
                InstrumentationRegistry.getInstrumentation().getTargetContext()));
        doReturn(displayContext).when(mContext).createDisplayContext(any());
        doReturn(mWindowManager).when(displayContext).getSystemService(WindowManager.class);
        doReturn(mAccessibilityManager).when(mContext).getSystemService(AccessibilityManager.class);
        doReturn(mPowerManager).when(mContext).getSystemService(PowerManager.class);
        doReturn(mPowerManagerWakeLock)
                .when(mPowerManager).newWakeLock(anyInt(), anyString(), anyInt());

        LocalServices.removeAllServicesForTest();
        LocalServices.addService(AutofillManagerInternal.class, mMockAutofillManagerInternal);
        LocalServices.addService(NotificationManagerInternal.class, mNotificationManagerInternal);
        LocalServices.addService(WindowManagerInternal.class, mWindowManagerInternal);
        LocalServices.addService(UserManagerInternal.class, mUserManagerInternal);
        LocalServices.addService(InputMethodManagerInternal.class, mInputMethodManagerInternal);
        LocalServices.addService(InputManagerInternal.class, mInputManagerInternal);
        LocalServices.addService(ActivityTaskManagerInternal.class, mActivityTaskManagerInternal);
        LocalServices.addService(PermissionManagerServiceInterface.class, mPermissionManager);
        LocalServices.addService(VirtualDeviceManagerInternal.class, mVirtualDeviceManagerInternal);
        LocalServices.addService(LauncherAppsServiceInternal.class, mLauncherAppsServiceInternal);
        LocalServices.addService(
                AppInteractionAccessServiceInterface.class, mAppInteractionAccessService);
        if (android.app.appfunctions.flags.Flags.enableAppInteractionApi()) {
            LocalServices.addService(AppInteractionService.class, mAppInteractionService);
        }
        ViewConfiguration.setInstanceForTesting(mContext, mViewConfiguration);

        when(mCallback.asBinder()).thenReturn(mAppToken);

        when(mUserManagerInternal.getMainDisplayAssignedToUser(anyInt()))
                .thenReturn(MAIN_DISPLAY_ID);
        when(mInputMethodManagerInternal
                .getComputerControlInputConnectionData(anyInt(), eq(VIRTUAL_DISPLAY_ID)))
                .thenReturn(new InputMethodManagerInternal.ComputerControlInputConnectionData(
                        mRemoteComputerControlInputConnection, mEditorInfo));

        mockDisplay(MAIN_DISPLAY_ID);
        mockDisplay(VIRTUAL_DISPLAY_ID);

        doReturn(mMockActivityTaskManager).when(mContext)
                .getSystemService(ActivityTaskManager.class);

        when(mVirtualDeviceFactory.createVirtualDevice(any(), any(), any()))
                .thenReturn(mVirtualDevice);

        mInputManagerGlobalSession = InputManagerGlobal.createTestSession(mIInputManager);
        when(mVirtualDevice.createVirtualDisplay(any(), any(), any())).thenReturn(mVirtualDisplay);
        when(mVirtualDisplay.getDisplay()).thenReturn(mDisplay);
        when(mDisplay.getDisplayId()).thenReturn(VIRTUAL_DISPLAY_ID);

        when(mVirtualDevice.createVirtualTouchscreen(any())).thenReturn(mVirtualTouchscreen);
        when(mViewConfiguration.getLongPressTimeoutMillis()).thenReturn(1000);
        when(mVirtualDevice.createVirtualAudioDevice(any(), any(), any())).thenReturn(
                mVirtualAudioDevice);
        when(mVirtualAudioDevice.startAudioCapture(any())).thenReturn(mAudioCapture);
        when(mVirtualAudioDevice.startAudioInjection(any())).thenReturn(mAudioInjection);
        when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                anyString(), anyString(), anyInt())).thenReturn(true);
        when(mConsentController.getUserConsent(anyInt(), anyString(), anyString()))
                .thenReturn(ComputerControlConsentManager.ALLOWED);
        when(mOwnerPackageManager.getLaunchIntentForPackage(anyString()))
                .thenAnswer(invocation -> {
                    String pkg = invocation.getArgument(0);
                    return new Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_LAUNCHER)
                            .setPackage(pkg);
                });
        when(mOwnerPackageManager.resolveActivity(any(Intent.class),
                any(PackageManager.ResolveInfoFlags.class)))
                .thenReturn(new ResolveInfo());

        mPendingIntentFactory = mock(ComputerControlPendingIntentFactory.class);
        when(mPendingIntentFactory.create(any(), anyInt(), any()))
                .thenReturn(mock(PendingIntent.class));

        doAnswer(invocation -> {
            FunctionalUtils.ThrowingRunnable runnable = invocation.getArgument(0);
            try {
                runnable.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            return null;
        }).when(mBinderDelegate).withCleanCallingIdentity(
                any(FunctionalUtils.ThrowingRunnable.class));

        doAnswer(invocation -> {
            FunctionalUtils.ThrowingSupplier<?> supplier = invocation.getArgument(0);
            try {
                return supplier.get();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).when(mBinderDelegate).withCleanCallingIdentity(
                any(FunctionalUtils.ThrowingSupplier.class));

        mRemotePolicy = new TestPolicy(IInteractionResultReceiver.Result.SUCCESS);
    }

    private void mockDisplay(int displayId) throws Exception {
        DisplayInfo info = new DisplayInfo();
        info.logicalWidth = DISPLAY_WIDTH;
        info.logicalHeight = DISPLAY_HEIGHT;
        info.logicalDensityDpi = DISPLAY_DPI;
        info.rotation = Surface.ROTATION_0;

        when(mDisplayManager.getDisplayInfo(displayId)).thenReturn(info);
    }

    @After
    public void tearDown() throws Exception {
        if (mSession != null) {
            mSession.close();
            mSession = null;
        }
        LocalServices.removeServiceForTest(VirtualDeviceManagerInternal.class);
        mMockitoSession.close();
        if (mInputManagerGlobalSession != null) {
            mInputManagerGlobalSession.close();
        }
    }

    @Test
    public void createSession_appliesCorrectParams() throws Exception {
        createComputerControlSession(mDefaultParams);

        verify(mVirtualDeviceFactory).createVirtualDevice(
                eq(mAppToken), any(), mVirtualDeviceParamsArgumentCaptor.capture());
        assertThat(mVirtualDeviceParamsArgumentCaptor.getValue().getName())
                .isEqualTo(mDefaultParams.getName());
        assertTrue(mVirtualDeviceParamsArgumentCaptor.getValue().isLocalDeviceOnly());
        assertThat(mVirtualDeviceParamsArgumentCaptor.getValue()
                .getDevicePolicy(POLICY_TYPE_RECENTS))
                .isEqualTo(DEVICE_POLICY_DEFAULT);
        assertThat(mVirtualDeviceParamsArgumentCaptor.getValue()
                .getDevicePolicy(POLICY_TYPE_BLOCKED_ACTIVITY))
                .isEqualTo(DEVICE_POLICY_CUSTOM);
        assertThat(mVirtualDeviceParamsArgumentCaptor.getValue()
                .getDevicePolicy(POLICY_TYPE_DEFAULT_DEVICE_CAMERA_ACCESS))
                .isEqualTo(DEVICE_POLICY_CUSTOM);
        assertThat(mVirtualDeviceParamsArgumentCaptor.getValue()
                .getClientAttributionSource().getUid())
                .isEqualTo(UserHandle.getUid(USER_ID, 0));

        verify(mVirtualDevice).createVirtualDisplay(
                mVirtualDisplayConfigArgumentCaptor.capture(), any(), any());
        VirtualDisplayConfig virtualDisplayConfig = mVirtualDisplayConfigArgumentCaptor.getValue();
        assertThat(virtualDisplayConfig.getName()).matches(RANDOM_UUID_REGEX);

        assertThat(virtualDisplayConfig.getDensityDpi()).isEqualTo(DISPLAY_DPI);
        assertThat(virtualDisplayConfig.getHeight()).isEqualTo(DISPLAY_HEIGHT);
        assertThat(virtualDisplayConfig.getWidth()).isEqualTo(DISPLAY_WIDTH);
        assertThat(virtualDisplayConfig.getSurface()).isNull();
        assertThat(virtualDisplayConfig.isIgnoreActivitySizeRestrictions()).isTrue();

        final int expectedDisplayFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED;
        assertThat(virtualDisplayConfig.getFlags()).isEqualTo(expectedDisplayFlags);

        verify(mVirtualDevice).setDisplayImePolicy(
                VIRTUAL_DISPLAY_ID, WindowManager.DISPLAY_IME_POLICY_HIDE);

        verify(mVirtualDevice).createVirtualTouchscreen(
                mVirtualTouchscreenConfigArgumentCaptor.capture());
        VirtualTouchscreenConfig virtualTouchscreenConfig =
                mVirtualTouchscreenConfigArgumentCaptor.getValue();
        assertThat(virtualTouchscreenConfig.getAssociatedDisplayId()).isEqualTo(VIRTUAL_DISPLAY_ID);
        assertThat(virtualTouchscreenConfig.getWidth()).isEqualTo(DISPLAY_WIDTH);
        assertThat(virtualTouchscreenConfig.getHeight()).isEqualTo(DISPLAY_HEIGHT);
        assertThat(virtualTouchscreenConfig.getInputDeviceName()).matches(RANDOM_UUID_REGEX);
        assertThat(virtualTouchscreenConfig.getProductId()).isEqualTo(PRODUCT_ID_TOUCHSCREEN);
    }

    @SuppressWarnings("unused") // Parameter for parametrized tests
    private static Integer[] getAllDisplayRotations() {
        return new Integer[]{
                Surface.ROTATION_0,
                Surface.ROTATION_90,
                Surface.ROTATION_180,
                Surface.ROTATION_270,
        };
    }

    @Parameters(method = "getAllDisplayRotations")
    @Test
    public void createSession_inRotatedDisplay_createsVirtualDisplayInNaturalOrientation(
            @Surface.Rotation int rotation)
            throws Exception {
        mDisplayManager.getDisplayInfo(MAIN_DISPLAY_ID).rotation = rotation;

        createComputerControlSession(mDefaultParams);

        verify(mVirtualDevice).createVirtualDisplay(
                mVirtualDisplayConfigArgumentCaptor.capture(), any(), any());
        VirtualDisplayConfig virtualDisplayConfig = mVirtualDisplayConfigArgumentCaptor.getValue();
        assertThat(virtualDisplayConfig.getDensityDpi()).isEqualTo(DISPLAY_DPI);
        switch (rotation) {
            case Surface.ROTATION_0, Surface.ROTATION_180 -> {
                assertThat(virtualDisplayConfig.getHeight()).isEqualTo(DISPLAY_HEIGHT);
                assertThat(virtualDisplayConfig.getWidth()).isEqualTo(DISPLAY_WIDTH);

            }
            case Surface.ROTATION_90, Surface.ROTATION_270 -> {
                assertThat(virtualDisplayConfig.getHeight()).isEqualTo(DISPLAY_WIDTH);
                assertThat(virtualDisplayConfig.getWidth()).isEqualTo(DISPLAY_HEIGHT);
            }
        }
    }

    @Test
    public void createSession_usesConfiguredDisplayDimensions() throws Exception {
        // Setup: Define a secondary display with a specific physical address and dimensions
        final long physicalAddress = 123456789L;
        final int secondaryDisplayId = 55;
        final int secondaryWidth = 1234;
        final int secondaryHeight = 5678;
        DisplayInfo secondaryInfo = new DisplayInfo();
        secondaryInfo.logicalWidth = secondaryWidth;
        secondaryInfo.logicalHeight = secondaryHeight;
        secondaryInfo.logicalDensityDpi = DISPLAY_DPI;
        secondaryInfo.address = DisplayAddress.fromPhysicalDisplayId(
                physicalAddress, /* port= */ 0);
        when(mDisplayManager.getDisplayIds(true)).thenReturn(
                new int[]{MAIN_DISPLAY_ID, secondaryDisplayId});
        when(mDisplayManager.getDisplayInfo(secondaryDisplayId)).thenReturn(secondaryInfo);

        createComputerControlSession(mDefaultParams, GLOBAL_TIMEOUT_MILLIS,
                new ComputerControlDisplayConfig(String.valueOf(physicalAddress), -1, -1, -1));

        verify(mVirtualDevice).createVirtualDisplay(
                mVirtualDisplayConfigArgumentCaptor.capture(), any(), any());
        VirtualDisplayConfig config = mVirtualDisplayConfigArgumentCaptor.getValue();
        assertThat(config.getWidth()).isEqualTo(secondaryWidth);
        assertThat(config.getHeight()).isEqualTo(secondaryHeight);
    }

    @Test
    public void createSession_doesNotSetAllowedUsers() throws Exception {
        createComputerControlSession(mDefaultParams);

        verify(mVirtualDeviceFactory).createVirtualDevice(
                eq(mAppToken), any(), mVirtualDeviceParamsArgumentCaptor.capture());
        assertThat(mVirtualDeviceParamsArgumentCaptor.getValue()
                .getAllowedUsers()).isEmpty();
    }

    @Test
    public void createSession_doesNotCreateKeyboard() throws Exception {
        createComputerControlSession(mDefaultParams);

        verify(mVirtualDeviceFactory).createVirtualDevice(
                eq(mAppToken), any(), mVirtualDeviceParamsArgumentCaptor.capture());
        verify(mVirtualDevice, never()).createVirtualKeyboard(any());
    }

    @Test
    public void createSession_canCloseSessionBeforeInitializing() throws Exception {
        createComputerControlSessionWithoutInitializing(mDefaultParams,
                GLOBAL_TIMEOUT_MILLIS);
        mSession.close();
        waitForIdle();

        verify(mOnClosedListener).accept(eq(mSession));
    }

    @Test
    public void createSession_virtualDeviceCreationFails_throwsException() {
        // Setup: Configure the virtual device factory to throw a RuntimeException upon creation.
        // This simulates a failure during virtual device creation, for example, due to invalid
        // parameters or a system service issue. The change being tested wraps this call in
        // Binder.withCleanCallingIdentity() to prevent SecurityExceptions, so testing general
        // exception propagation is important.
        final RuntimeException expectedException = new RuntimeException("Creation failed");
        when(mVirtualDeviceFactory.createVirtualDevice(any(), any(), any()))
                .thenThrow(expectedException);

        // Action & Verification: Assert that creating the session throws the same exception,
        // ensuring that creation failures are propagated to the caller.
        final RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> createComputerControlSessionWithoutInitializing(
                        mDefaultParams, GLOBAL_TIMEOUT_MILLIS));
        assertThat(thrown).isEqualTo(expectedException);
    }

    @Test
    public void createSession_noActivityPolicy() throws Exception {
        createComputerControlSession(mDefaultParams);

        verify(mVirtualDevice, never()).setDevicePolicy(eq(POLICY_TYPE_ACTIVITY), anyInt());
        verify(mVirtualDevice, never()).addActivityPolicyExemption(
                any(ActivityPolicyExemption.class));
    }

    @Test
    public void createSession_postsSessionNotification() throws Exception {
        createComputerControlSession(mDefaultParams);

        verify(mNotificationManager).notifyAsPackage(mSession.getOwnerPackageName(),
                NOTIFICATION_TAG, NOTIFICATION_ID, NOTIFICATION);
    }

    @Test
    public void closeSession_makesSessionNotificationCancellable() throws Exception {
        createComputerControlSession(mDefaultParams);

        mSession.close();
        waitForIdle();

        verify(mNotificationManagerInternal).removeComputerControlFlagFromNotification(
                mSession.getOwnerPackageName(), NOTIFICATION_TAG, NOTIFICATION_ID, USER_ID);
    }

    @Test
    public void closeSession_closesVirtualDevice() throws Exception {
        createComputerControlSession(mDefaultParams);

        mSession.close();

        waitForIdle();
        verify(mVirtualDevice).close();
        verify(mOnClosedListener).accept(mSession);
        verify(mLifecycleCallback).onClosed(eq(CLOSE_REASON_CALLER_INITIATED));
    }

    @Test
    public void closeSessionInternal_closesWithProvidedReason() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.close(123);
        waitForIdle();
        verify(mLifecycleCallback).onClosed(eq(123));
    }

    @Test
    public void getVirtualDisplayId_returnsCreatedDisplay() {
        createComputerControlSession(mDefaultParams);
        assertThat(mSession.getVirtualDisplayId()).isEqualTo(VIRTUAL_DISPLAY_ID);
    }

    @Test
    public void getVirtualDisplayWidth_returnsConfiguredWidth() {
        createComputerControlSession(mDefaultParams);
        assertThat(mSession.getVirtualDisplayWidth()).isEqualTo(DISPLAY_WIDTH);
    }

    @Test
    public void getVirtualDisplayHeight_returnsConfiguredHeight() {
        createComputerControlSession(mDefaultParams);
        assertThat(mSession.getVirtualDisplayHeight()).isEqualTo(DISPLAY_HEIGHT);
    }

    @Test
    public void createSession_withCustomDimensions_usesCustomDimensions() {
        createComputerControlSession(mDefaultParams, GLOBAL_TIMEOUT_MILLIS,
                new ComputerControlDisplayConfig(null, 1080, 2400, 480));

        assertThat(mSession.getVirtualDisplayWidth()).isEqualTo(1080);
        assertThat(mSession.getVirtualDisplayHeight()).isEqualTo(2400);
    }

    @Test
    public void createSession_withUnconfiguredCustomDimensions_fallsBackToReferenceDimensions() {
        createComputerControlSession(mDefaultParams, GLOBAL_TIMEOUT_MILLIS,
                ComputerControlDisplayConfig.EMPTY_DISPLAY_CONFIG);

        assertThat(mSession.getVirtualDisplayWidth()).isEqualTo(DISPLAY_WIDTH);
        assertThat(mSession.getVirtualDisplayHeight()).isEqualTo(DISPLAY_HEIGHT);
    }

    @Test
    public void createSession_disablesAnimationsOnDisplay() {
        createComputerControlSession(mDefaultParams);
        verify(mWindowManagerInternal).setAnimationsDisabledForDisplay(VIRTUAL_DISPLAY_ID, true);
    }

    @Test
    public void launchApplication_launchesApplication() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        when(mOwnerPackageManager.queryIntentActivities(any(), any()))
                .thenReturn(List.of(new ResolveInfo()));

        mSession.launchApplication(TARGET_PACKAGE_1, TARGET_CLASS);

        assertLaunchedApplication(TARGET_PACKAGE_1);
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags
            .FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY)
    public void launchApplication_withFlagEnabled_doesNotUseCleanCallingIdentity()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        when(mOwnerPackageManager.queryIntentActivities(any(), any()))
                .thenReturn(List.of(new ResolveInfo()));

        mSession.launchApplication(TARGET_PACKAGE_1, TARGET_CLASS);

        assertLaunchedApplication(TARGET_PACKAGE_1);
        verify(mBinderDelegate, never()).withCleanCallingIdentity(
                any(FunctionalUtils.ThrowingRunnable.class));
    }

    @Test
    @DisableFlags(android.companion.virtualdevice.flags.Flags
            .FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY)
    public void launchApplication_withFlagDisabled_usesCleanCallingIdentity()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        when(mOwnerPackageManager.queryIntentActivities(any(), any()))
                .thenReturn(List.of(new ResolveInfo()));

        // Stub mBinderDelegate.withCleanCallingIdentity to run the runnable
        doAnswer(invocation -> {
            FunctionalUtils.ThrowingRunnable runnable = invocation.getArgument(0);
            try {
                runnable.run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            return null;
        }).when(mBinderDelegate).withCleanCallingIdentity(
                any(FunctionalUtils.ThrowingRunnable.class));

        mSession.launchApplication(TARGET_PACKAGE_1, TARGET_CLASS);

        assertLaunchedApplication(TARGET_PACKAGE_1);
        verify(mBinderDelegate, times(1)).withCleanCallingIdentity(
                any(FunctionalUtils.ThrowingRunnable.class));
    }

    @Test
    @DisableFlags(android.companion.virtualdevice.flags.Flags
            .FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY)
    public void startActivity_withFlagDisabled_throwsException()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        Intent intent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(TARGET_PACKAGE_1, TARGET_CLASS);

        assertThrows(UnsupportedOperationException.class,
                () -> mSession.startActivity(intent, /* options= */ null,
                        mInteractionResultReceiver));
        verifyNoInteractions(mInteractionResultReceiver);
    }


    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags
            .FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY)
    public void startActivity_withFlagEnabled_startsActivity()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        when(mOwnerPackageManager.queryIntentActivities(any(), any()))
                .thenReturn(List.of(new ResolveInfo()));
        Intent intent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(TARGET_PACKAGE_1, TARGET_CLASS);

        mSession.startActivity(intent, /* options= */ null, mInteractionResultReceiver);
        waitForIdle();

        assertLaunchedApplication(TARGET_PACKAGE_1);
        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    @EnableFlags(android.companion.virtualdevice.flags.Flags
            .FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY)
    public void startActivity_throwsSecurityException_deliversResultFailed()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        when(mOwnerPackageManager.queryIntentActivities(any(), any()))
                .thenReturn(List.of(new ResolveInfo()));
        doThrow(new SecurityException("No permission to start activity"))
                .when(mActivityTaskManagerInternal).startActivitiesInPackage(
                        anyInt(), anyInt(), anyInt(), anyString(), any(), any(), any(), any(),
                        any(), anyInt(), anyBoolean(), any(), anyBoolean());
        Intent intent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(TARGET_PACKAGE_1, TARGET_CLASS);

        mSession.startActivity(intent, /* options= */ null, mInteractionResultReceiver);
        waitForIdle();

        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.FAILED);
    }

    @Test
    @EnableFlags({
            Flags.FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY,
            Flags.FLAG_COMPUTER_CONTROL_START_SHORTCUT
    })
    public void startShortcut_startsShortcut() throws Exception {
        createComputerControlSession(mDefaultParams);

        when(mLauncherAppsServiceInternal.startShortcut(
                anyInt(), anyInt(), anyString(), anyString(), any(), anyString(), any(),
                any(), anyInt()))
                .thenReturn(true);

        // Call startShortcut
        mSession.startShortcut(TARGET_PACKAGE_1, "shortcut_id", /* options= */ null,
                mInteractionResultReceiver);
        waitForIdle();

        // Verify delegation to LauncherAppsServiceInternal.startShortcut
        ArgumentCaptor<Bundle> optionsCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(mLauncherAppsServiceInternal).startShortcut(
                anyInt(),
                anyInt(),
                eq(AGENT_PACKAGE),
                eq(TARGET_PACKAGE_1),
                eq(ATTRIBUTION_TAG),
                eq("shortcut_id"),
                isNull(),
                optionsCaptor.capture(),
                eq(USER_ID));

        assertThat(
                ActivityOptions.fromBundle(optionsCaptor.getValue()).getLaunchDisplayId())
                .isEqualTo(VIRTUAL_DISPLAY_ID);
        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    @DisableFlags(Flags.FLAG_COMPUTER_CONTROL_START_SHORTCUT)
    public void startShortcut_withFlagDisabled_throwsException() throws Exception {
        createComputerControlSession(mDefaultParams);
        assertThrows(UnsupportedOperationException.class,
                () -> mSession.startShortcut(TARGET_PACKAGE_1, "shortcut_id",
                        /* options= */ null, mInteractionResultReceiver));
        verifyNoInteractions(mInteractionResultReceiver);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPUTER_CONTROL_START_SHORTCUT)
    public void startShortcut_withUndeclaredTargetPackage_throwsIllegalArgumentException()
            throws Exception {
        createComputerControlSession(mDefaultParams);

        assertThrows(IllegalArgumentException.class,
                () -> mSession.startShortcut(UNDECLARED_TARGET_PACKAGE,
                        "shortcut_id", /* options= */ null, mInteractionResultReceiver));
        verifyNoInteractions(mInteractionResultReceiver);
    }

    @Test
    @EnableFlags({
            Flags.FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY,
            Flags.FLAG_COMPUTER_CONTROL_START_SHORTCUT
    })
    public void startShortcut_whenSessionNotActive_doesNotStartShortcut() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyBlocked();
        waitForIdle();

        mSession.startShortcut(TARGET_PACKAGE_1, "shortcut_id", /* options= */ null,
                mInteractionResultReceiver);

        verify(mLauncherAppsServiceInternal, never()).startShortcut(
                anyInt(), anyInt(), any(), any(), any(), any(), any(), any(), anyInt());
        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.NOT_PERMITTED);
    }

    @Test
    @EnableFlags({
            Flags.FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY,
            Flags.FLAG_COMPUTER_CONTROL_START_SHORTCUT
    })
    public void startShortcut_cancelsOngoingSwipe() throws Exception {
        when(mLauncherAppsServiceInternal.startShortcut(
                anyInt(), anyInt(), anyString(), anyString(), any(), anyString(), any(),
                any(), anyInt()))
                .thenReturn(true);
        assertActionCancelsOngoingSwipe(
                (session)
                        -> session.startShortcut(TARGET_PACKAGE_1,
                        "shortcut_id", /* options= */ null, mInteractionResultReceiver));
    }

    @Test
    @EnableFlags({
            Flags.FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY,
            Flags.FLAG_COMPUTER_CONTROL_START_SHORTCUT
    })
    public void startShortcut_shortcutNotFound_deliversResultFailed() throws Exception {
        createComputerControlSession(mDefaultParams);

        when(mLauncherAppsServiceInternal.startShortcut(
                anyInt(), anyInt(), anyString(), anyString(), any(), anyString(), any(),
                any(), anyInt()))
                .thenReturn(false);

        mSession.startShortcut(TARGET_PACKAGE_1, "shortcut_id",
                /* options= */ null, mInteractionResultReceiver);
        waitForIdle();
        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.FAILED);
    }

    @Test
    public void tap_whenSessionNotActive_deliversNotPermitted() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyBlocked();
        waitForIdle();

        mSession.tap(100, 200, mInteractionResultReceiver);
        waitForIdle();

        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.NOT_PERMITTED);
        verify(mVirtualTouchscreen, never()).sendTouchEvent(any());
    }

    @Test
    public void swipe_whenSessionNotActive_deliversNotPermitted() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyBlocked();
        waitForIdle();

        mSession.swipe(100, 200, 300, 400, mInteractionResultReceiver);
        waitForIdle();

        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.NOT_PERMITTED);
        verify(mVirtualTouchscreen, never()).sendTouchEvent(any());
    }

    @Test
    public void performAction_whenSessionNotActive_deliversNotPermitted() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyBlocked();
        waitForIdle();

        mSession.performAction(ComputerControlSession.ACTION_GO_BACK, mInteractionResultReceiver);
        waitForIdle();

        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.NOT_PERMITTED);
        verify(mIInputManager, never()).injectInputEventToTarget(any(), anyInt(), anyInt());
    }

    @Test
    public void insertText_whenSessionNotActive_deliversNotPermitted() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyBlocked();
        waitForIdle();

        IRemoteComputerControlInputConnection ic = mock(
                IRemoteComputerControlInputConnection.class);
        InputMethodManagerInternal.ComputerControlInputConnectionData data =
                new InputMethodManagerInternal.ComputerControlInputConnectionData(
                        ic, new EditorInfo());
        when(mInputMethodManagerInternal.getComputerControlInputConnectionData(anyInt(), anyInt()))
                .thenReturn(data);

        mSession.insertText("test", false, false, mInteractionResultReceiver);
        waitForIdle();

        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.NOT_PERMITTED);
        verifyNoInteractions(ic);
    }

    @Test
    public void insertText_whenSessionNotActive_noInputConnectionData_deliversNotPermitted()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyBlocked();
        waitForIdle();

        when(mInputMethodManagerInternal.getComputerControlInputConnectionData(anyInt(), anyInt()))
                .thenReturn(null);

        mSession.insertText("test", false, false, mInteractionResultReceiver);
        waitForIdle();

        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.NOT_PERMITTED);
    }

    @Test
    public void launchApplication_doesNotLaunchUndeclaredTargetPackage() throws Exception {
        createComputerControlSession(mDefaultParams);
        when(mOwnerPackageManager.queryIntentActivities(any(), any()))
                .thenReturn(List.of(new ResolveInfo()));

        assertThrows(IllegalArgumentException.class,
                () -> mSession.launchApplication(UNDECLARED_TARGET_PACKAGE, TARGET_CLASS));
    }

    @Test
    public void launchApplication_noLaunchIntent_throws() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        when(mOwnerPackageManager
                .resolveActivity(any(), any(PackageManager.ResolveInfoFlags.class)))
                .thenReturn(null);

        assertThrows(IllegalArgumentException.class,
                () -> mSession.launchApplication(TARGET_PACKAGE_1, TARGET_CLASS));
    }


    @Test
    public void tap_sendsTouchscreenEvents() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.tap(60, 200, mInteractionResultReceiver);
        waitForIdle();
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
        verify(mVirtualTouchscreen).sendTouchEvent(argThat(
                new MatchesTouchEvent(60, 200, VirtualTouchEvent.ACTION_DOWN)));
        verify(mVirtualTouchscreen).sendTouchEvent(argThat(
                new MatchesTouchEvent(60, 200, VirtualTouchEvent.ACTION_UP)));
    }

    @Test
    public void swipe_sendsTouchscreenEvents() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.swipe(60, 200, 180, 400, mInteractionResultReceiver);
        waitForIdle();
        verify(mVirtualTouchscreen).sendTouchEvent(argThat(
                new MatchesTouchEvent(60, 200, VirtualTouchEvent.ACTION_DOWN)));
        verify(mVirtualTouchscreen).sendTouchEvent(argThat(
                new MatchesTouchEvent(60, 200, VirtualTouchEvent.ACTION_MOVE)));
        verify(mVirtualTouchscreen,
                timeout(TOUCH_EVENT_DELAY_MS * (SWIPE_STEPS + 1)).times(SWIPE_STEPS))
                .sendTouchEvent(argThat(new MatchesTouchEvent(VirtualTouchEvent.ACTION_MOVE)));
        verify(mVirtualTouchscreen, timeout(2 * TOUCH_EVENT_DELAY_MS))
                .sendTouchEvent(argThat(
                        new MatchesTouchEvent(180, 400, VirtualTouchEvent.ACTION_MOVE)));

        verify(mInteractionResultReceiver, timeout(2 * TOUCH_EVENT_DELAY_MS)).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
        verify(mVirtualTouchscreen).sendTouchEvent(
                argThat(new MatchesTouchEvent(180, 400, VirtualTouchEvent.ACTION_UP)));
    }

    @Test
    public void longPress_sendsTouchscreenEvents() throws Exception {
        when(mViewConfiguration.getLongPressTimeoutMillis()).thenReturn(
                LONG_PRESS_STEP_COUNT
                        * (int) (TOUCH_EVENT_DELAY_MS / LONG_PRESS_TIMEOUT_MULTIPLIER));
        createComputerControlSession(mDefaultParams);

        mSession.longPress(100, 200, mInteractionResultReceiver);
        waitForIdle();
        verify(mVirtualTouchscreen).sendTouchEvent(argThat(
                new MatchesTouchEvent(100, 200, VirtualTouchEvent.ACTION_DOWN)));
        verify(mVirtualTouchscreen, timeout(TOUCH_EVENT_DELAY_MS * (LONG_PRESS_STEP_COUNT + 1)))
                .sendTouchEvent(
                        argThat(new MatchesTouchEvent(100, 200, VirtualTouchEvent.ACTION_MOVE)));
        verify(mInteractionResultReceiver,
                timeout(TOUCH_EVENT_DELAY_MS * (LONG_PRESS_STEP_COUNT + 2)))
                .onInteractionResult(IInteractionResultReceiver.Result.SUCCESS);
        verify(mVirtualTouchscreen).sendTouchEvent(
                argThat(new MatchesTouchEvent(100, 200, VirtualTouchEvent.ACTION_UP)));
    }

    @Test
    public void newTouchGesture_cancelsOngoingGesture() throws Exception {
        createComputerControlSession(mDefaultParams);

        mSession.swipe(100, 200, 300, 400, mInteractionResultReceiver);
        waitForIdle();

        mSession.swipe(400, 300, 200, 100, mInteractionResultReceiver);
        waitForIdle();
        verify(mVirtualTouchscreen,
                timeout(TOUCH_EVENT_DELAY_MS * (SWIPE_STEPS + 1)).times(1)).sendTouchEvent(
                argThat(new MatchesTouchEvent(VirtualTouchEvent.ACTION_CANCEL)));
        verify(mInteractionResultReceiver,
                timeout(TOUCH_EVENT_DELAY_MS * (SWIPE_STEPS + 1)).times(1)).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);

        mSession.longPress(100, 200, mInteractionResultReceiver);
        waitForIdle();
        verify(mVirtualTouchscreen, times(2)).sendTouchEvent(
                argThat(new MatchesTouchEvent(VirtualTouchEvent.ACTION_CANCEL)));
        verify(mInteractionResultReceiver, times(2)).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);

        mSession.longPress(300, 400, mInteractionResultReceiver);
        waitForIdle();
        verify(mVirtualTouchscreen, times(3)).sendTouchEvent(
                argThat(new MatchesTouchEvent(VirtualTouchEvent.ACTION_CANCEL)));
        verify(mInteractionResultReceiver, times(3)).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);

        mSession.tap(500, 600, mInteractionResultReceiver);
        waitForIdle();
        verify(mVirtualTouchscreen, times(4)).sendTouchEvent(
                argThat(new MatchesTouchEvent(VirtualTouchEvent.ACTION_CANCEL)));
        verify(mInteractionResultReceiver, times(4)).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);
    }

    @Test
    public void swipe_explicitCancellation_cancelsOngoingInteraction() throws Exception {
        createComputerControlSession(mDefaultParams);

        android.os.ICancellationSignal signal = mSession.swipe(100, 200, 300, 400,
                mInteractionResultReceiver);
        waitForIdle();
        signal.cancel();

        verify(mInteractionResultReceiver,
                timeout(TOUCH_EVENT_DELAY_MS * (SWIPE_STEPS + 1))).onInteractionResult(
                IInteractionResultReceiver.Result.CANCELLED);
        verify(mVirtualTouchscreen).sendTouchEvent(
                argThat(new MatchesTouchEvent(VirtualTouchEvent.ACTION_CANCEL)));
    }

    @Test
    public void longPress_explicitCancellation_cancelsOngoingInteraction() throws Exception {
        when(mViewConfiguration.getLongPressTimeoutMillis()).thenReturn(
                LONG_PRESS_STEP_COUNT * (int) (TOUCH_EVENT_DELAY_MS
                        / LONG_PRESS_TIMEOUT_MULTIPLIER));
        createComputerControlSession(mDefaultParams);

        android.os.ICancellationSignal signal = mSession.longPress(100, 200,
                mInteractionResultReceiver);
        waitForIdle();
        signal.cancel();

        verify(mInteractionResultReceiver,
                timeout(TOUCH_EVENT_DELAY_MS * (LONG_PRESS_STEP_COUNT + 1))).onInteractionResult(
                IInteractionResultReceiver.Result.CANCELLED);
        verify(mVirtualTouchscreen).sendTouchEvent(
                argThat(new MatchesTouchEvent(VirtualTouchEvent.ACTION_CANCEL)));
    }


    private enum CancelingAction {
        TAP {
            @Override
            void execute(ComputerControlSessionImplTest test, ComputerControlSessionImpl session)
                    throws Exception {
                session.tap(1, 1, null);
                test.waitForIdle();
            }
        },
        INSERT_TEXT {
            @Override
            void execute(ComputerControlSessionImplTest test, ComputerControlSessionImpl session)
                    throws Exception {
                session.insertText("text", false, false, null);
                test.waitForIdle();
            }
        },
        PERFORM_ACTION {
            @Override
            void execute(ComputerControlSessionImplTest test, ComputerControlSessionImpl session)
                    throws Exception {
                session.performAction(ComputerControlSession.ACTION_GO_BACK, null);
                test.waitForIdle();
            }
        },
        LAUNCH_APPLICATION {
            @Override
            void execute(ComputerControlSessionImplTest test, ComputerControlSessionImpl session)
                    throws Exception {
                when(test.mOwnerPackageManager.queryIntentActivities(any(), any()))
                        .thenReturn(List.of(new ResolveInfo()));
                session.launchApplication(TARGET_PACKAGE_1, TARGET_CLASS);
            }
        },
        ENTERING_BLOCKED_STATE {
            @Override
            void execute(ComputerControlSessionImplTest test, ComputerControlSessionImpl session)
                    throws Exception {
                verify(test.mVirtualDevice).addActivityListener(any(),
                        test.mActivityListenerArgumentCaptor.capture());
                test.mActivityListenerArgumentCaptor.getValue()
                        .onSecureWindowShown(
                                VIRTUAL_DISPLAY_ID, TEST_COMPONENT, test.mUserHandle);
                test.waitForIdle();
            }
        },
        CLOSE {
            @Override
            void execute(ComputerControlSessionImplTest test, ComputerControlSessionImpl session)
                    throws Exception {
                session.close();
                test.waitForIdle();
            }
        };

        abstract void execute(
                ComputerControlSessionImplTest test, ComputerControlSessionImpl session)
                throws Exception;
    }

    private static List<CancelingAction> getCancelingActionsForSwipe() {
        return List.of(CancelingAction.values());
    }

    private static List<CancelingAction> getCancelingActionsForInsertText() {
        return List.of(
                CancelingAction.TAP,
                CancelingAction.PERFORM_ACTION,
                CancelingAction.LAUNCH_APPLICATION,
                CancelingAction.ENTERING_BLOCKED_STATE,
                CancelingAction.CLOSE);
    }

    @Test
    @Parameters(method = "getCancelingActionsForInsertText")
    public void action_cancelsOngoingInsertText(CancelingAction action) throws Exception {
        assertActionCancelsOngoingInsertText(session -> action.execute(this, session));
    }

    @Test
    @Parameters(method = "getCancelingActionsForSwipe")
    public void action_cancelsOngoingSwipe(CancelingAction action) throws Exception {
        assertActionCancelsOngoingSwipe(session -> action.execute(this, session));
    }

    @Test
    public void insertText_callsCommitTextOnAvailableInputConnection() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        mSession.insertText("text", false /* replaceExisting */, false /* commit */,
                mInteractionResultReceiver);
        waitForIdle();
        verify(mRemoteComputerControlInputConnection).commitText(any(), eq("text"), eq(1));
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void insertTextWithReplaceExisting_callsReplaceTextOnAvailableInputConnection()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        mSession.insertText("text", true /* replaceExisting */, false /* commit */,
                mInteractionResultReceiver);
        waitForIdle();
        verify(mRemoteComputerControlInputConnection).replaceText(any(), eq(0),
                eq(Integer.MAX_VALUE), eq("text"), eq(1));
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void insertTextWithCommit_ifNoDefaultEditorAction_sendsEnterKeyOnInputConnection()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        mEditorInfo.imeOptions = EditorInfo.IME_ACTION_NONE;

        mSession.insertText("text", false /* replaceExisting */, true /* commit */,
                mInteractionResultReceiver);
        waitForIdle();
        verify(mRemoteComputerControlInputConnection).commitText(any(), eq("text"), eq(1));

        verify(mInteractionResultReceiver, timeout(2 * KEY_EVENT_DELAY_MS)).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
        verify(mRemoteComputerControlInputConnection).sendKeyEvent(
                any(), argThat(new MatchesKeyEvent(KeyEvent.KEYCODE_ENTER, KeyEvent.ACTION_DOWN)));
        verify(mRemoteComputerControlInputConnection).sendKeyEvent(
                any(), argThat(new MatchesKeyEvent(KeyEvent.KEYCODE_ENTER, KeyEvent.ACTION_UP)));
    }

    @Test
    public void insertTextWithCommit_performsDefaultEditorAction()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        mEditorInfo.imeOptions = EditorInfo.IME_ACTION_DONE;

        mSession.insertText("text", false /* replaceExisting */, true /* commit */,
                mInteractionResultReceiver);
        waitForIdle();
        verify(mRemoteComputerControlInputConnection).commitText(any(), eq("text"), eq(1));
        verify(mRemoteComputerControlInputConnection,
                timeout(2 * KEY_EVENT_DELAY_MS)).performEditorAction(any(),
                eq(EditorInfo.IME_ACTION_DONE));
        verify(mRemoteComputerControlInputConnection, never()).sendKeyEvent(any(), any());
        verify(mInteractionResultReceiver, timeout(2 * KEY_EVENT_DELAY_MS)).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void insertText_explicitCancellation_cancelsOngoingInteraction() throws Exception {
        createComputerControlSession(mDefaultParams);
        mEditorInfo.imeOptions = EditorInfo.IME_ACTION_DONE;

        android.os.ICancellationSignal signal = mSession.insertText("text", false, true,
                mInteractionResultReceiver);
        waitForIdle();
        signal.cancel();

        verify(mRemoteComputerControlInputConnection,
                after(KEY_EVENT_DELAY_MS * 2).never()).performEditorAction(any(), anyInt());
        verify(mRemoteComputerControlInputConnection, never()).sendKeyEvent(any(), any());
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.CANCELLED);
    }

    @Test
    public void performActionBack_injectsBackKey()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);

        mSession.performAction(ComputerControlSession.ACTION_GO_BACK, mInteractionResultReceiver);
        waitForIdle();
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
        verify(mIInputManager).injectInputEventToTarget(
                argThat(new MatchesKeyEvent(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN)),
                eq(InputManager.INJECT_INPUT_EVENT_MODE_ASYNC),
                eq(Process.INVALID_UID));
        verify(mIInputManager).injectInputEventToTarget(
                argThat(new MatchesKeyEvent(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP)),
                eq(InputManager.INJECT_INPUT_EVENT_MODE_ASYNC),
                eq(Process.INVALID_UID));
    }

    @Test
    public void sessionCloses_afterGlobalTimeout() throws Exception {
        final long timeoutMs = 100L;
        createComputerControlSession(
                mDefaultParams, /* globalSessionTimeoutDurationMs= */ timeoutMs);

        verify(mLifecycleCallback, timeout(2 * timeoutMs))
                .onClosed(eq(CLOSE_REASON_SESSION_TIMED_OUT));
    }

    @Test
    public void sessionCloses_afterGlobalTimeout_timerPausedWhenBlocked() throws Exception {
        final long timeoutMs = 200L;
        createComputerControlSession(
                mDefaultParams, /* globalSessionTimeoutDurationMs= */ timeoutMs);

        // Enter blocked state, which should pause the timer.
        mSession.notifyBlocked();
        waitForIdle();

        // Verify the session does NOT time out while blocked, even after waiting longer than the
        // global timeout.
        verify(mLifecycleCallback, after(timeoutMs * 2).never())
                .onClosed(eq(CLOSE_REASON_SESSION_TIMED_OUT));

        // Exit blocked state, which should resume the timer.
        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();

        // Verify that the session does time out after being resumed.
        verify(mLifecycleCallback, timeout(timeoutMs * 2))
                .onClosed(eq(CLOSE_REASON_SESSION_TIMED_OUT));
    }

    @Test
    public void createInteractiveMirror_successfullyReturnsInitializedMirror()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        final var displayMirror = mockDisplayMirror();
        when(mWindowManagerInternal.createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID))
                .thenReturn(displayMirror);

        final var returnedMirrorSurface = Mockito.mock(SurfaceControl.class);
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, returnedMirrorSurface);

        final var mirrorSurface = displayMirror.getMirrorSurfaceControl();
        verify(mWindowManagerInternal).createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID);
        assertThat(mirror).isNotNull();
        verify(mTransaction).reparent(eq(mirrorSurface), mSurfaceControlArgumentCaptor.capture());
        verify(returnedMirrorSurface).copyFrom(eq(mSurfaceControlArgumentCaptor.getValue()), any());
        assertThat(mSurfaceControlArgumentCaptor.getValue()).isNotEqualTo(mirrorSurface);
        verify(mTransaction).setDropInputMode(eq(mirrorSurface), eq(DropInputMode.ALL));
        verify(mInputManagerInternal).setForceShowTouchesOnDisplay(VIRTUAL_DISPLAY_ID, true);
    }

    @Test
    public void createInteractiveMirror_whenMirroringFails_returnsNull() throws Exception {
        createComputerControlSession(mDefaultParams);
        when(mWindowManagerInternal.createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID))
                .thenReturn(null);

        final var returnedMirrorSurface = new SurfaceControl();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, returnedMirrorSurface);

        verify(mWindowManagerInternal).createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID);
        assertThat(mirror).isNull();
    }

    @Test
    public void closeInteractiveMirror_removesMirrorSurface() throws Exception {
        createComputerControlSession(mDefaultParams);
        final var displayMirror = mockDisplayMirror();
        when(mWindowManagerInternal.createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID))
                .thenReturn(displayMirror);
        final var returnedMirrorSurface = Mockito.mock(SurfaceControl.class);
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, returnedMirrorSurface);
        assertThat(mirror).isNotNull();
        verify(mWindowManagerInternal).createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID);
        verify(returnedMirrorSurface).copyFrom(mSurfaceControlArgumentCaptor.capture(), any());
        clearInvocations(mTransaction, mAudioCapture, mAudioInjection);

        mirror.close();

        verify(displayMirror).close();
        verify(mTransaction).remove(mSurfaceControlArgumentCaptor.getValue());
        verify(mInputManagerInternal).setForceShowTouchesOnDisplay(VIRTUAL_DISPLAY_ID, false);
    }

    @Test
    public void closeSession_removesAllInteractiveMirrors() throws Exception {
        createComputerControlSession(mDefaultParams);
        final var displayMirror1 = mockDisplayMirror();
        when(mWindowManagerInternal.createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID))
                .thenReturn(displayMirror1);
        IInteractiveMirror mirror1 = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        assertThat(mirror1).isNotNull();
        verify(mInputManagerInternal).setForceShowTouchesOnDisplay(VIRTUAL_DISPLAY_ID, true);
        final var displayMirror2 = mockDisplayMirror();
        when(mWindowManagerInternal.createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID))
                .thenReturn(displayMirror2);
        IInteractiveMirror mirror2 = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        assertThat(mirror2).isNotNull();
        verify(mWindowManagerInternal, times(2)).createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID);
        clearInvocations(mTransaction);

        mSession.close();
        waitForIdle();

        verify(displayMirror1).close();
        verify(displayMirror2).close();
        verify(mInputManagerInternal).setForceShowTouchesOnDisplay(VIRTUAL_DISPLAY_ID, false);
    }

    @Test
    public void duplicateCloseInteractiveMirrorCall_doesNothing() throws Exception {
        createComputerControlSession(mDefaultParams);
        final var displayMirror = mockDisplayMirror();
        when(mWindowManagerInternal.createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID))
                .thenReturn(displayMirror);
        final var returnedMirrorSurface = Mockito.mock(SurfaceControl.class);
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, returnedMirrorSurface);
        assertThat(mirror).isNotNull();
        mirror.close();
        clearInvocations(mTransaction, displayMirror);

        mirror.close();
        mirror.close();
        mSession.close();
        waitForIdle();

        verifyNoInteractions(displayMirror, mTransaction);
    }

    @Test
    public void attachNotificationInfo_targetVersionV5AndAbove_doesNothing() throws Exception {
        createComputerControlSession(mDefaultParams);
        final int notificationId = 5;
        final String notificationTag = "hello";

        mSession.attachNotificationInfo(notificationId, notificationTag);

        ComputerControlSessionImpl.NotificationInfo info = mSession.getNotificationInfo();
        assertThat(info).isNull();
    }

    @Test
    public void attachNotificationInfo_targetVersionLessThanv5_attachesNotificationInfo()
            throws Exception {
        createComputerControlSession(
                new ComputerControlSessionParams.Builder()
                        .setName(ComputerControlSessionImplTest.class.getSimpleName())
                        .setTargetPackageNames(TARGET_PACKAGE_NAMES)
                        .setTargetComputerControlVersion(
                                ComputerControlSessionParams
                                        .MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17 - 1)
                        .build());
        final int notificationId = 5;
        final String notificationTag = "hello";

        mSession.attachNotificationInfo(notificationId, notificationTag);

        ComputerControlSessionImpl.NotificationInfo info = mSession.getNotificationInfo();
        assertThat(info).isEqualTo(
                new ComputerControlSessionImpl.NotificationInfo(notificationId, notificationTag));
    }

    @Test
    public void attachNotificationInfo_alreadyAttached_throwsException() throws Exception {
        createComputerControlSession(
                new ComputerControlSessionParams.Builder()
                        .setName(ComputerControlSessionImplTest.class.getSimpleName())
                        .setTargetPackageNames(TARGET_PACKAGE_NAMES)
                        .setTargetComputerControlVersion(
                                ComputerControlSessionParams
                                        .MIN_COMPUTER_CONTROL_VERSION_FOR_ANDROID_17 - 1)
                        .build());
        final int notificationId = 5;
        final String notificationTag = "hello";

        mSession.attachNotificationInfo(notificationId, notificationTag);

        assertThrows(IllegalStateException.class,
                () -> mSession.attachNotificationInfo(3, "hello2"));
    }

    @Test
    public void addPackagesForAutomation_consentAllowed_sendsPendingIntent() throws Exception {
        createComputerControlSession(mDefaultParams);
        final String newPackage = "com.android.new";
        when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                eq(newPackage), anyString(), anyInt()))
                .thenReturn(true);
        when(mConsentController.getUserConsent(anyInt(), anyString(), eq(newPackage)))
                .thenReturn(ComputerControlConsentManager.ALLOWED);
        IntentSender intentSender = Mockito.mock(IntentSender.class);
        when(mPendingIntentFactory.createConsentIntentSender(
                any(), anyInt(), anyString(), any(), anyInt(), anyBoolean(), any(), any()))
                .thenReturn(intentSender);

        mSession.addPackagesForAutomation(List.of(newPackage), mTargetPackagesAdditionCallback);

        verify(mTargetPackagesAdditionCallback).onTargetPackagesAdditionPending(intentSender);
    }

    @Test
    public void addPackagesForAutomation_consentDefault_sendsPendingIntent() throws Exception {
        createComputerControlSession(mDefaultParams);
        final String newPackage = "com.android.new";
        when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                eq(newPackage), anyString(), anyInt()))
                .thenReturn(true);
        when(mConsentController.getUserConsent(anyInt(), anyString(), eq(newPackage)))
                .thenReturn(ComputerControlConsentManager.DEFAULT);
        IntentSender intentSender = Mockito.mock(IntentSender.class);
        when(mPendingIntentFactory.createConsentIntentSender(
                any(), anyInt(), anyString(), any(), anyInt(), anyBoolean(), any(), any()))
                .thenReturn(intentSender);

        mSession.addPackagesForAutomation(List.of(newPackage), mTargetPackagesAdditionCallback);

        verify(mTargetPackagesAdditionCallback).onTargetPackagesAdditionPending(intentSender);
    }

    @Test
    public void addPackagesForAutomation_consentNotAllowed_fails() throws Exception {
        createComputerControlSession(mDefaultParams);
        final String newPackage = "com.android.new";
        when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                eq(newPackage), anyString(), anyInt()))
                .thenReturn(true);
        when(mConsentController.getUserConsent(anyInt(), anyString(), eq(newPackage)))
                .thenReturn(ComputerControlConsentManager.NOT_ALLOWED);

        mSession.addPackagesForAutomation(List.of(newPackage), mTargetPackagesAdditionCallback);

        verify(mTargetPackagesAdditionCallback).onTargetPackagesAdditionFailure(
                ComputerControlSession.ERROR_PERMISSION_DENIED);
        assertThat(mSession.isAutomatingPackage(newPackage)).isFalse();
    }

    @Test
    public void addPackagesForAutomation_emptyList_throws() {
        createComputerControlSession(mDefaultParams);

        assertThrows(IllegalArgumentException.class,
                () -> mSession.addPackagesForAutomation(List.of(),
                        mTargetPackagesAdditionCallback));
    }

    @Test
    public void addPackagesForAutomation_tooManyPackages_throws() {
        createComputerControlSession(mDefaultParams);

        assertThrows(IllegalArgumentException.class,
                () -> mSession.addPackagesForAutomation(List.of("p3", "p4", "p5", "p6", "p7"),
                        mTargetPackagesAdditionCallback));
    }

    @Test
    public void addPackagesForAutomation_nonAutomatable_throws() {
        createComputerControlSession(mDefaultParams);
        final String newPackage = "com.android.new";
        when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                eq(newPackage), anyString(), anyInt()))
                .thenReturn(false);

        assertThrows(IllegalArgumentException.class,
                () -> mSession.addPackagesForAutomation(List.of(newPackage),
                        mTargetPackagesAdditionCallback));
    }

    @Test
    public void onSecureWindowShown_entersBlockedState()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());

        mActivityListenerArgumentCaptor.getValue().onSecureWindowShown(VIRTUAL_DISPLAY_ID,
                TEST_COMPONENT, mUserHandle);
        waitForIdle();

        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_SECURE_CONTENT, TARGET_PACKAGE_1);
        verify(mAudioCapture, never()).stop();
        verify(mAudioInjection, never()).stop();
    }

    @Test
    public void onSecureWindowHidden_exitsBlockedState_afterRequestUnblock()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();
        activityListener.onSecureWindowShown(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_SECURE_CONTENT, TARGET_PACKAGE_1);
        clearInvocations(mVirtualDisplay, mLifecycleCallback, mAudioCapture, mAudioInjection);

        activityListener.onSecureWindowHidden(VIRTUAL_DISPLAY_ID);
        waitForIdle();

        verify(mLifecycleCallback, never()).onActive();

        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();

        verify(mLifecycleCallback).onActive();
        verify(mAudioCapture, never()).startRecording();
        verify(mAudioInjection, never()).play();
    }

    @Test
    @EnableFlags(android.app.appfunctions.flags.Flags.FLAG_ENABLE_APP_INTERACTION_API)
    public void onActivityLaunchRequested_whenActivityIsAllowed_reportsAppInteraction()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice)
                .addActivityListener(any(), mActivityListenerArgumentCaptor.capture());

        mActivityListenerArgumentCaptor
                .getValue()
                .onActivityLaunchRequested(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();

        verify(mAppInteractionService)
                .noteAppInteraction(
                        eq(AGENT_PACKAGE),
                        eq(TEST_COMPONENT.getPackageName()),
                        eq(APP_INTERACTION_ATTRIBUTION),
                        anyLong(),
                        eq(USER_ID));
    }

    @Test
    @EnableFlags(android.app.appfunctions.flags.Flags.FLAG_ENABLE_APP_INTERACTION_API)
    public void onActivityLaunchRequested_whenActivityIsBlocked_doesNotReportAppInteraction()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice)
                .addActivityListener(any(), mActivityListenerArgumentCaptor.capture());

        mActivityListenerArgumentCaptor
                .getValue()
                .onActivityLaunchRequested(VIRTUAL_DISPLAY_ID, BLOCKED_COMPONENT, mUserHandle);
        waitForIdle();

        verify(mAppInteractionService, never())
                .noteAppInteraction(any(), any(), any(), anyLong(), anyInt());
    }

    @Test
    public void onAuthenticationPrompt_entersBlockedState() throws RemoteException {
        int displayId = Display.DEFAULT_DISPLAY;
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());

        mActivityListenerArgumentCaptor.getValue().onAuthenticationPrompt(
                displayId, TEST_COMPONENT.getPackageName());
        waitForIdle();

        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_AUTHENTICATION_PROMPT_REQUESTED,
                TEST_COMPONENT.getPackageName());
    }

    @Test
    public void onAuthenticationPrompt_canExitBlockedStateOnRequest() throws RemoteException {
        int displayId = Display.DEFAULT_DISPLAY;
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        mActivityListenerArgumentCaptor.getValue().onAuthenticationPrompt(
                displayId, TEST_COMPONENT.getPackageName());
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_AUTHENTICATION_PROMPT_REQUESTED,
                TEST_COMPONENT.getPackageName());
        clearInvocations(mLifecycleCallback);

        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();

        verify(mLifecycleCallback).onActive();
    }

    @Test
    @DisableFlags(android.app.appfunctions.flags.Flags.FLAG_ENABLE_APP_INTERACTION_API)
    public void onActivityLaunchRequested_whenFlagIsDisabled_doesNotCrash()
            throws RemoteException {
        assertThat(LocalServices.getService(AppInteractionService.class)).isNull();

        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice)
                .addActivityListener(any(), mActivityListenerArgumentCaptor.capture());

        mActivityListenerArgumentCaptor
                .getValue()
                .onActivityLaunchRequested(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();
    }

    @Test
    public void onActivityLaunchRequested_whenActivityIsBlocked_entersBlockedState()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());

        mActivityListenerArgumentCaptor.getValue().onActivityLaunchRequested(VIRTUAL_DISPLAY_ID,
                BLOCKED_COMPONENT, mUserHandle);
        waitForIdle();

        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH,
                UNDECLARED_TARGET_PACKAGE);
    }

    @Test
    public void onTopActivityChanged_toAllowedPackage_exitsBlockedState_afterRequestUnblock()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();
        activityListener.onActivityLaunchRequested(VIRTUAL_DISPLAY_ID, BLOCKED_COMPONENT,
                mUserHandle);
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH,
                UNDECLARED_TARGET_PACKAGE);
        clearInvocations(mLifecycleCallback);

        activityListener.onTopActivityChanged(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, USER_ID);
        waitForIdle();

        verify(mLifecycleCallback, never()).onActive();

        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();

        verify(mLifecycleCallback).onActive();
    }

    @Test
    public void onTopActivityChanged_toDisallowedPackage_remainsBlocked_afterRequestUnblock()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();
        activityListener.onActivityLaunchRequested(VIRTUAL_DISPLAY_ID, BLOCKED_COMPONENT,
                mUserHandle);
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH,
                UNDECLARED_TARGET_PACKAGE);
        clearInvocations(mLifecycleCallback);

        activityListener.onTopActivityChanged(VIRTUAL_DISPLAY_ID, BLOCKED_COMPONENT, USER_ID);
        waitForIdle();

        verifyNoInteractions(mLifecycleCallback);

        mSession.requestResume();
        waitForIdle();

        verify(mLifecycleCallback, never()).onActive();
    }

    @Test
    public void blockedState_activityBlockReasonIsPreferred() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();

        // First secure window, then blocked activity.
        activityListener.onSecureWindowShown(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_SECURE_CONTENT, TARGET_PACKAGE_1);
        clearInvocations(mLifecycleCallback);

        activityListener.onActivityLaunchRequested(VIRTUAL_DISPLAY_ID, BLOCKED_COMPONENT,
                mUserHandle);
        waitForIdle();
        verifyNoInteractions(mLifecycleCallback);
        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH,
                UNDECLARED_TARGET_PACKAGE);
        clearInvocations(mLifecycleCallback);

        // Unblock secure window, should remain blocked.
        activityListener.onSecureWindowHidden(VIRTUAL_DISPLAY_ID);
        waitForIdle();
        assertThat(mSession.requestResume()).isFalse();
        waitForIdle();
        verifyNoInteractions(mLifecycleCallback);

        // Unblock activity, session becomes active on next unblock request.
        activityListener.onTopActivityChanged(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, USER_ID);
        waitForIdle();
        verify(mLifecycleCallback, never()).onActive();

        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();

        verify(mLifecycleCallback).onActive();
    }

    @Test
    public void blockedState_activityBlockReasonIsPreferred_reverseOrder() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();

        // First blocked activity, then secure window.
        activityListener.onActivityLaunchRequested(VIRTUAL_DISPLAY_ID, BLOCKED_COMPONENT,
                mUserHandle);
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH,
                UNDECLARED_TARGET_PACKAGE);
        clearInvocations(mLifecycleCallback);

        activityListener.onSecureWindowShown(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();
        // onBlocked should not be called again.
        assertThat(mSession.requestResume()).isFalse();
        waitForIdle();
        verifyNoInteractions(mLifecycleCallback);

        // Unblock activity, block reason changes after unblock request.
        activityListener.onTopActivityChanged(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, USER_ID);
        waitForIdle();
        verifyNoInteractions(mLifecycleCallback);
        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_SECURE_CONTENT, TARGET_PACKAGE_1);
        clearInvocations(mLifecycleCallback);

        // Unblock secure window, should remain blocked.
        activityListener.onSecureWindowHidden(VIRTUAL_DISPLAY_ID);
        waitForIdle();
        verify(mLifecycleCallback, never()).onActive();

        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();

        verify(mLifecycleCallback).onActive();
    }

    @Test
    public void requestResume_whenNotBlocked_returnsFalse() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        clearInvocations(mLifecycleCallback);

        assertThat(mSession.requestResume()).isFalse();
        waitForIdle();

        verify(mLifecycleCallback, never()).onActive();
    }

    @Test
    public void requestResume_exitsCallerInitiatedBlock_returnsTrue() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        mSession.notifyBlocked();
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_CALLER_INITIATED, null);
        clearInvocations(mLifecycleCallback);

        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();

        verify(mLifecycleCallback).onActive();
    }

    @Test
    public void notifyBlocked_entersBlockedState() throws RemoteException {
        createComputerControlSession(mDefaultParams);

        mSession.notifyBlocked();
        waitForIdle();

        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_CALLER_INITIATED, null);
    }

    @Test
    public void notifySuspend_entersBlockedState() throws RemoteException {
        createComputerControlSession(mDefaultParams);

        mSession.notifySuspend();
        waitForIdle();

        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_SUSPENDED, null);
    }

    @Test
    public void requestResume_afterNotifySuspend_returnsToActive_returnsTrue()
            throws RemoteException {
        createComputerControlSession(mDefaultParams);

        mSession.notifySuspend();
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_SUSPENDED, null);
        clearInvocations(mLifecycleCallback);

        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();

        verify(mLifecycleCallback).onActive();
    }

    @Test
    public void cannotEnterBlockedState_afterSessionIsClosed() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();

        mSession.close();
        waitForIdle();
        clearInvocations(mLifecycleCallback);

        activityListener.onSecureWindowShown(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();
        activityListener.onActivityLaunchBlocked(VIRTUAL_DISPLAY_ID, BLOCKED_COMPONENT, mUserHandle,
                mIntentSender);
        waitForIdle();

        verify(mLifecycleCallback, never()).onBlocked(anyInt(), any());
    }

    @Test
    public void notifyActivityListener_beforeInitialization_doesNotSetSurface() {
        createComputerControlSessionWithoutInitializing(mDefaultParams, GLOBAL_TIMEOUT_MILLIS);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());

        mActivityListenerArgumentCaptor.getValue().onDisplayEmpty(VIRTUAL_DISPLAY_ID);
        waitForIdle();
        verify(mVirtualDisplay, never()).setSurface(any());
    }

    @Test
    public void blockedState_doesNotUpdateDisplaySurface() throws Exception {
        createComputerControlSession(mDefaultParams);
        clearInvocations(mVirtualDisplay);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            // Entering the blocked state should not trigger a new surface update
            verify(mVirtualDisplay, never()).setSurface(any());
        }
        verify(mVirtualDisplay, never()).setSurface(any());
    }

    @Test
    public void activeState_allowsAllInteractions() throws Exception {
        createComputerControlSession(mDefaultParams);

        final var interactionDevices = List.of(
                mIInputManager,
                mVirtualTouchscreen,
                mRemoteComputerControlInputConnection
        );

        for (Interactor interactor : ALL_INTERACTIONS) {
            interactionDevices.forEach(Mockito::clearInvocations);

            interactor.interact(mSession);
            waitForIdle();

            assertTrue("There were no interactions with any devices in the active state",
                    interactionDevices.stream()
                            .map((d) -> Mockito.mockingDetails(d).getInvocations().size())
                            .anyMatch((i) -> (i > 0)));
        }
    }

    @Test
    public void blockedState_allowsNoInteractions() throws Exception {
        createComputerControlSession(mDefaultParams);

        final var interactionDevices = List.of(
                mIInputManager,
                mVirtualTouchscreen,
                mRemoteComputerControlInputConnection
        );

        try (InBlockedState inBlockedState = new InBlockedState()) {
            for (Interactor interactor : ALL_INTERACTIONS) {
                interactionDevices.forEach(Mockito::clearInvocations);

                interactor.interact(mSession);
                waitForIdle();

                assertTrue("There was an unexpected interaction with a device in blocked state",
                        interactionDevices.stream()
                                .map((d) -> Mockito.mockingDetails(d).getInvocations().size())
                                .allMatch((i) -> (i == 0)));
            }
        }
    }

    @Test
    public void handOverApplications_closesSession() throws Exception {
        createComputerControlSession(mDefaultParams);

        mSession.handOverApplications(mInteractionResultReceiver);
        waitForIdle();
        waitForIdle();

        verify(mLifecycleCallback).onClosed(CLOSE_REASON_CALLER_INITIATED);
        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void handOverApplications_withRunningActivity_waitsForDisplayEmptyBeforeClosing()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        mSession.handOverApplications(mInteractionResultReceiver);
        waitForIdle();
        waitForIdle();

        verify(mActivityTaskManagerInternal).moveAllTasks(
                eq(VIRTUAL_DISPLAY_ID), eq(MAIN_DISPLAY_ID), anyInt(), anyInt());
        verify(mLifecycleCallback, never()).onClosed(anyInt());

        mActivityListenerArgumentCaptor.getValue().onDisplayEmpty(VIRTUAL_DISPLAY_ID);
        waitForIdle();

        verify(mLifecycleCallback, timeout(CLOSE_ON_DISPLAY_EMPTY_TIMEOUT_MS * 2)).onClosed(
                CLOSE_REASON_CALLER_INITIATED);
        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void handOverApplications_displayNotEmpty_closesSessionAfterFallbackTimeout()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        mSession.handOverApplications(mInteractionResultReceiver);
        waitForIdle();
        waitForIdle();

        verify(mActivityTaskManagerInternal).moveAllTasks(
                eq(VIRTUAL_DISPLAY_ID), eq(MAIN_DISPLAY_ID), anyInt(), anyInt());
        verify(mLifecycleCallback, never()).onClosed(anyInt());

        verify(mLifecycleCallback, timeout(HANDOVER_FALLBACK_TIMEOUT_MS * 2)).onClosed(
                CLOSE_REASON_CALLER_INITIATED);
        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void handOverApplications_invokedMultipleTimes_doesNotOverrideFallbackTimer()
            throws Exception {
        ScheduledExecutorService mockScheduler = mock(ScheduledExecutorService.class);
        doAnswer((inv) -> {
            ((Runnable) inv.getArguments()[0]).run();
            return null;
        }).when(mockScheduler).execute(any(Runnable.class));

        ScheduledFuture<?> mockFuture = mock(ScheduledFuture.class);

        doReturn(mockFuture)
                .when(mockScheduler).schedule(any(Runnable.class), eq(HANDOVER_FALLBACK_TIMEOUT_MS),
                        eq(TimeUnit.MILLISECONDS));

        mScheduler = mockScheduler;

        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        mSession.handOverApplications(mInteractionResultReceiver);
        waitForIdle();
        waitForIdle();

        verify(mockScheduler, times(1)).schedule(any(Runnable.class),
                eq(HANDOVER_FALLBACK_TIMEOUT_MS), eq(TimeUnit.MILLISECONDS));
        verify(mockFuture, never()).cancel(anyBoolean());

        mSession.handOverApplications(mInteractionResultReceiver);
        waitForIdle();
        waitForIdle();

        // The fallback timer must not be overridden or cancelled
        verify(mockScheduler, times(1)).schedule(any(Runnable.class),
                eq(HANDOVER_FALLBACK_TIMEOUT_MS), eq(TimeUnit.MILLISECONDS));
        verify(mockFuture, never()).cancel(anyBoolean());
    }

    @Test
    public void handOverApplications_withRunningActivity_cancelsFallbackTimerOnReleaseResources()
            throws Exception {
        ScheduledExecutorService mockScheduler = mock(ScheduledExecutorService.class);
        doAnswer((inv) -> {
            ((Runnable) inv.getArguments()[0]).run();
            return null;
        }).when(mockScheduler).execute(any(Runnable.class));

        ScheduledFuture<?> mockFallbackFuture = mock(ScheduledFuture.class);
        ScheduledFuture<?> mockDisplayEmptyFuture = mock(ScheduledFuture.class);

        doReturn(mockFallbackFuture)
                .when(mockScheduler)
                .schedule(any(Runnable.class), eq(HANDOVER_FALLBACK_TIMEOUT_MS),
                        eq(TimeUnit.MILLISECONDS));
        doReturn(mockDisplayEmptyFuture)
                .when(mockScheduler)
                .schedule(any(Runnable.class), eq(CLOSE_ON_DISPLAY_EMPTY_TIMEOUT_MS),
                        eq(TimeUnit.MILLISECONDS));

        mScheduler = mockScheduler;

        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        mSession.handOverApplications(mInteractionResultReceiver);
        waitForIdle();
        waitForIdle();

        verify(mockFallbackFuture, never()).cancel(anyBoolean());

        mActivityListenerArgumentCaptor.getValue().onDisplayEmpty(VIRTUAL_DISPLAY_ID);
        waitForIdle();

        // onDisplayEmpty must not cancel the fallback timer
        verify(mockFallbackFuture, never()).cancel(anyBoolean());

        // When the session is closed, releaseResources cancels the fallback timer
        ArgumentCaptor<Runnable> closeRunnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mockScheduler).schedule(closeRunnableCaptor.capture(),
                eq(CLOSE_ON_DISPLAY_EMPTY_TIMEOUT_MS), eq(TimeUnit.MILLISECONDS));
        closeRunnableCaptor.getValue().run();
        waitForIdle();

        verify(mockFallbackFuture).cancel(/* mayInterruptIfRunning= */ false);
    }

    @Test
    public void handOverApplications_throwsException_deliversResultFailed() throws Exception {
        createComputerControlSession(mDefaultParams);
        doThrow(new SecurityException("Permission error"))
                .when(mBinderDelegate).withCleanCallingIdentity(
                        any(FunctionalUtils.ThrowingRunnable.class));

        mSession.handOverApplications(mInteractionResultReceiver);
        waitForIdle();

        verify(mInteractionResultReceiver)
                .onInteractionResult(IInteractionResultReceiver.Result.FAILED);
    }

    @Test
    public void displayEmpty_closesSessionAfterTimeout() throws Exception {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();

        activityListener.onDisplayEmpty(VIRTUAL_DISPLAY_ID);
        waitForIdle();

        verify(mLifecycleCallback, never()).onClosed(anyInt());
        verify(mLifecycleCallback, timeout(CLOSE_ON_DISPLAY_EMPTY_TIMEOUT_MS * 2)).onClosed(
                CLOSE_REASON_SESSION_EMPTY);
    }

    @Test
    public void transientDisplayEmpty_doesNotCloseSession() throws Exception {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();

        activityListener.onDisplayEmpty(VIRTUAL_DISPLAY_ID);
        waitForIdle();
        activityListener.onTopActivityChanged(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, USER_ID);
        waitForIdle();

        verify(mLifecycleCallback,
                timeout(CLOSE_ON_DISPLAY_EMPTY_TIMEOUT_MS * 2).times(0))
                .onClosed(anyInt());
    }

    @Test
    public void requestScreenshot_enablesHardwareRendererOutput() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);
        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(anyInt(), anyLong(), any(),
                any())).thenReturn(true);

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();

        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(eq(VIRTUAL_DISPLAY_ID),
                eq(1000L), mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void requestScreenshot_inBlockedState_returnsTrue() throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            mSession.requestScreenshot(mInteractionResultReceiver);
            waitForIdle();
            verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(
                    eq(VIRTUAL_DISPLAY_ID), anyLong(), mWindowsDrawnCallbackCaptor.capture(),
                    any());
            mWindowsDrawnCallbackCaptor.getValue().accept(true);
            verify(mInteractionResultReceiver).onInteractionResult(
                    IInteractionResultReceiver.Result.SUCCESS);
        }
    }
    @Test
    public void requestScreenshot_inBlockedState_secureContent_returnsNotPermitted()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        mActivityListenerArgumentCaptor.getValue().onSecureWindowShown(VIRTUAL_DISPLAY_ID,
                TEST_COMPONENT, mUserHandle);
        waitForIdle();

        mSession.requestScreenshot(mInteractionResultReceiver);
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.NOT_PERMITTED);
    }

    @Test
    public void requestScreenshot_whenClosedState_returnsFailed() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.close();
        waitForIdle();

        mSession.requestScreenshot(mInteractionResultReceiver);
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);
    }

    @Test
    public void requestScreenshot_inBlockedState_afterVirtualDisplayTopFocused_returnsNotPermitted()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);
        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            mSession.onTopFocusedDisplayChanged(VIRTUAL_DISPLAY_ID);
            waitForIdle();

            mSession.requestScreenshot(mInteractionResultReceiver);
            verify(mInteractionResultReceiver).onInteractionResult(
                    IInteractionResultReceiver.Result.NOT_PERMITTED);
        }
    }

    @Test
    public void requestScreenshot_afterVirtualDisplayTopFocused_thenActive_returnsTrue()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);
        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            mSession.onTopFocusedDisplayChanged(VIRTUAL_DISPLAY_ID);
            waitForIdle();

            mSession.requestScreenshot(mInteractionResultReceiver);
            verify(mInteractionResultReceiver).onInteractionResult(
                    IInteractionResultReceiver.Result.NOT_PERMITTED);
            clearInvocations(mInteractionResultReceiver);
        }

        clearInvocations(mWindowManagerInternal);

        // State is now Active again
        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();

        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), anyLong(), mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);

        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void requestScreenshot_acquiresAndReleasesWakeLock() throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);


        try (InBlockedState inBlockedState = new InBlockedState()) {
            clearInvocations(mVirtualDevice);

            mSession.requestScreenshot(mInteractionResultReceiver);
            waitForIdle();

            verify(mPowerManagerWakeLock).acquire();
            verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(anyInt(), anyLong(),
                    mWindowsDrawnCallbackCaptor.capture(), any());

            Consumer<Boolean> callback = mWindowsDrawnCallbackCaptor.getValue();
            callback.accept(true);
            mSession.notifyScreenshotResult();

            verify(mVirtualDevice).goToSleep();
        }
    }

    /**
     * Verifies the entire display wakeup and frame rendering synchronization pipeline during a
     * screenshot request when the display starts in the OFF state under the Blocked state.
     */
    @Test
    public void requestScreenshot_fromDisplayOff_fullSequence() throws Exception {
        ScheduledExecutorService mockScheduler = Mockito.mock(ScheduledExecutorService.class);
        Mockito.doAnswer((inv) -> {
            ((Runnable) inv.getArguments()[0]).run();
            return null;
        }).when(mockScheduler).execute(any(Runnable.class));

        mScheduler = mockScheduler;

        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        ArgumentCaptor<VirtualDisplay.Callback> callbackCaptor =
                ArgumentCaptor.forClass(VirtualDisplay.Callback.class);
        verify(mVirtualDevice).createVirtualDisplay(any(), any(), callbackCaptor.capture());
        VirtualDisplay.Callback displayCallback = callbackCaptor.getValue();

        ArgumentCaptor<VirtualDeviceManager.ActivityListener> activityListenerCaptor =
                ArgumentCaptor.forClass(VirtualDeviceManager.ActivityListener.class);
        verify(mVirtualDevice).addActivityListener(
                any(), activityListenerCaptor.capture());
        VirtualDeviceManager.ActivityListener activityListener =
                activityListenerCaptor.getValue();

        // Step 1: Start with the display in the OFF state and transition the session to the
        // Blocked state to ensure that mShouldTurnOffWhenInactive is true.
        displayCallback.onPaused();

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);

        mSession.notifySuspend();
        waitForIdle();
        verify(mLifecycleCallback).onBlocked(BLOCK_REASON_SUSPENDED, null);
        clearInvocations(mLifecycleCallback);

        waitForIdle();
        clearInvocations(mWindowManagerInternal);

        // Step 2: Request a screenshot interaction. Since the display is currently OFF, this
        // initiates the display wakeup sequence and requests a wake lock to keep it awake.
        mSession.requestScreenshot(mInteractionResultReceiver);
        verify(mVirtualDevice).wakeUp();

        // Step 3: Simulate the display reporting ON. This triggers the 1-second delay task,
        // which in turn forces a window draw and enables the hardware renderer output.
        displayCallback.onResumed();

        ArgumentCaptor<Runnable> delayTaskCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mockScheduler).schedule(delayTaskCaptor.capture(), eq(1L), eq(TimeUnit.SECONDS));
        delayTaskCaptor.getValue().run();

        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), eq(1000L),
                mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);

        verify(mWindowManagerInternal, times(2)).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), eq(1000L),
                mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);

        // Step 4: Notify that the screenshot is complete. This releases all active interaction
        // handles and verify that the display successfully powers down (goes to sleep).
        mSession.notifyScreenshotResult();

        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);

        verify(mVirtualDevice, Mockito.times(2)).goToSleep();

        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();
    }

    /**
     * Verifies the display wakeup, forced frame rendering, and touchscreen interaction pipeline
     * when a tap interaction is requested while the display starts in the OFF state.
     */
    @Test
    public void tap_fromDisplayOff_fullSequence() throws Exception {
        ScheduledExecutorService mockScheduler = Mockito.mock(ScheduledExecutorService.class);
        Mockito.doAnswer((inv) -> {
            ((Runnable) inv.getArguments()[0]).run();
            return null;
        }).when(mockScheduler).execute(any(Runnable.class));

        mScheduler = mockScheduler;

        createComputerControlSession(mDefaultParams);

        ArgumentCaptor<VirtualDisplay.Callback> callbackCaptor =
                ArgumentCaptor.forClass(VirtualDisplay.Callback.class);
        verify(mVirtualDevice).createVirtualDisplay(any(), any(), callbackCaptor.capture());
        VirtualDisplay.Callback displayCallback = callbackCaptor.getValue();

        ArgumentCaptor<VirtualDeviceManager.ActivityListener> activityListenerCaptor =
                ArgumentCaptor.forClass(VirtualDeviceManager.ActivityListener.class);
        verify(mVirtualDevice).addActivityListener(
                any(), activityListenerCaptor.capture());
        VirtualDeviceManager.ActivityListener activityListener =
                activityListenerCaptor.getValue();

        // Step 1: Start with the display in the OFF state while the session is in the Active
        // state (meaning mShouldTurnOffWhenInactive starts as false).
        displayCallback.onPaused();

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);

        clearInvocations(mVirtualDevice, mWindowManagerInternal);

        // Step 2: Request a tap interaction. Since the display is currently OFF, this
        // initiates the display wakeup sequence.
        mSession.tap(60, 200, mInteractionResultReceiver);
        verify(mVirtualDevice).wakeUp();

        // Step 3: Simulate the display reporting ON, triggering the 1-second delay and forced
        // window draw. Verify that touch events are successfully sent once display is ready.
        displayCallback.onResumed();

        ArgumentCaptor<Runnable> delayTaskCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mockScheduler).schedule(delayTaskCaptor.capture(), eq(1L), eq(TimeUnit.SECONDS));
        delayTaskCaptor.getValue().run();

        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), eq(1000L),
                mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);

        verify(mVirtualTouchscreen).sendTouchEvent(argThat(
                new MatchesTouchEvent(60, 200, VirtualTouchEvent.ACTION_DOWN)));
        verify(mVirtualTouchscreen).sendTouchEvent(argThat(
                new MatchesTouchEvent(60, 200, VirtualTouchEvent.ACTION_UP)));

        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);

        verify(mVirtualDevice, never()).goToSleep();

        // Step 4: Transition the session to the Blocked state. This sets
        // mShouldTurnOffWhenInactive to true and immediately powers down the display
        // (goToSleep) since no handles are held.
        activityListener.onSecureWindowShown(
                VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();
        verify(mVirtualDevice).goToSleep();

        activityListener.onSecureWindowHidden(VIRTUAL_DISPLAY_ID);
        waitForIdle();
    }

    @Test
    public void requestScreenshot_waitingForCallback_returnsFalse() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(anyInt(), anyLong(), any(),
                any())).thenReturn(true);

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        mSession.notifyScreenshotResult();
        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();

        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);
    }

    @Test
    public void requestScreenshot_waitingForClientResult_returnsFalse() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(anyInt(), anyLong(), any(),
                any())).thenReturn(true);

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();

        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);
    }

    @Test
    public void requestScreenshot_callbackDisablesHardwareRendererOutput() throws RemoteException {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(anyInt(), anyLong(), any(),
                any())).thenReturn(true);

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();

        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(anyInt(), anyLong(),
                mWindowsDrawnCallbackCaptor.capture(), any());

        Consumer<Boolean> callback = mWindowsDrawnCallbackCaptor.getValue();
        callback.accept(true);
        mSession.notifyScreenshotResult();

        verify(mWindowManagerInternal)
                .requestHardwareRendererOutputDisabled(eq(VIRTUAL_DISPLAY_ID));

        // Should be able to request again
        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mWindowManagerInternal, times(2)).requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any());
    }

    @Test
    public void requestScreenshot_withInteractiveMirror_doesNotDisableHardwareRendererOutput()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);
        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(anyInt(), anyLong(), any(),
                any())).thenReturn(true);
        setupMockMirror();

        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        assertThat(mirror).isNotNull();

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mWindowManagerInternal, times(2)).requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), mWindowsDrawnCallbackCaptor.capture(), any());

        Consumer<Boolean> callback = mWindowsDrawnCallbackCaptor.getValue();
        callback.accept(true);
        mSession.notifyScreenshotResult();

        verify(mWindowManagerInternal, never()).requestHardwareRendererOutputDisabled(anyInt());
    }

    @Test
    public void createInteractiveMirror_enablesHardwareRendererOutput() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();

        mSession.createInteractiveMirror(mA11yEmbeddedConnectionReceiver, new SurfaceControl());

        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(eq(VIRTUAL_DISPLAY_ID),
                eq(0L), any(), any());
    }

    @Test
    public void closeInteractiveMirror_disablesHardwareRendererOutput() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        clearInvocations(mWindowManagerInternal);

        mirror.close();

        verify(mWindowManagerInternal)
                .requestHardwareRendererOutputDisabled(eq(VIRTUAL_DISPLAY_ID));
    }

    @Test
    public void closeInteractiveMirror_pendingScreenshot_doesNotDisableHardwareRendererOutput()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);
        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(anyInt(), anyLong(), any(),
                any())).thenReturn(true);
        setupMockMirror();

        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        clearInvocations(mWindowManagerInternal);

        mirror.close();

        verify(mWindowManagerInternal, never()).requestHardwareRendererOutputDisabled(anyInt());
    }

    @Test
    public void updateInsets_appliesInsetsToVirtualDisplay() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        Insets insets = Insets.of(10, 20, 30, 40);

        mirror.updateInsets(insets);

        verify(mWindowManager, timeout(UI_THREAD_TIMEOUT_MS)).addView(any(),
                mLayoutParamsCaptor.capture());

        WindowManager.LayoutParams lp = mLayoutParamsCaptor.getValue();
        assertThat(lp.providedInsets).hasLength(4);
        assertThat(lp.providedInsets[0].getInsetsSize()).isEqualTo(Insets.of(10, 0, 0, 0));
        assertThat(lp.providedInsets[1].getInsetsSize()).isEqualTo(Insets.of(0, 20, 0, 0));
        assertThat(lp.providedInsets[2].getInsetsSize()).isEqualTo(Insets.of(0, 0, 30, 0));
        assertThat(lp.providedInsets[3].getInsetsSize()).isEqualTo(Insets.of(0, 0, 0, 40));
    }

    @Test
    public void updateInsets_scaled_appliesScaledInsetsToVirtualDisplay() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.updateScale(/* sessionToMirrorScale= */0.5f);
        Insets insets = Insets.of(10, 20, 30, 40);

        mirror.updateInsets(insets);

        verify(mWindowManager, timeout(UI_THREAD_TIMEOUT_MS))
                .addView(any(), mLayoutParamsCaptor.capture());

        WindowManager.LayoutParams lp = mLayoutParamsCaptor.getValue();
        assertThat(lp.providedInsets).hasLength(4);
        assertThat(lp.providedInsets[0].getInsetsSize()).isEqualTo(Insets.of(20, 0, 0, 0));
        assertThat(lp.providedInsets[1].getInsetsSize()).isEqualTo(Insets.of(0, 40, 0, 0));
        assertThat(lp.providedInsets[2].getInsetsSize()).isEqualTo(Insets.of(0, 0, 60, 0));
        assertThat(lp.providedInsets[3].getInsetsSize()).isEqualTo(Insets.of(0, 0, 0, 80));
    }

    @Test
    public void updateInsets_subsequentUpdate_callsUpdateViewLayout() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        Insets initialInsets = Insets.of(10, 20, 30, 40);

        // First update should add the view
        mirror.updateInsets(initialInsets);
        verify(mWindowManager, timeout(UI_THREAD_TIMEOUT_MS)).addView(any(), any());

        Insets newInsets = Insets.of(15, 25, 35, 45);

        // Subsequent update should update the view layout instead of adding a new one
        mirror.updateInsets(newInsets);
        verify(mWindowManager, timeout(UI_THREAD_TIMEOUT_MS)).updateViewLayout(any(),
                mLayoutParamsCaptor.capture());

        WindowManager.LayoutParams lp = mLayoutParamsCaptor.getValue();
        assertThat(lp.providedInsets).hasLength(4);
        assertThat(lp.providedInsets[0].getInsetsSize()).isEqualTo(Insets.of(15, 0, 0, 0));
        assertThat(lp.providedInsets[1].getInsetsSize()).isEqualTo(Insets.of(0, 25, 0, 0));
        assertThat(lp.providedInsets[2].getInsetsSize()).isEqualTo(Insets.of(0, 0, 35, 0));
        assertThat(lp.providedInsets[3].getInsetsSize()).isEqualTo(Insets.of(0, 0, 0, 45));
    }

    @Test
    public void updateInsets_toNone_removesView() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        Insets initialInsets = Insets.of(10, 20, 30, 40);

        // First update should add the view
        mirror.updateInsets(initialInsets);
        verify(mWindowManager, timeout(UI_THREAD_TIMEOUT_MS)).addView(any(), any());

        // Updating to Insets.NONE should remove the view
        mirror.updateInsets(Insets.NONE);
        verify(mWindowManager, timeout(UI_THREAD_TIMEOUT_MS)).removeViewImmediate(any());
    }

    @Test
    public void closeInteractiveMirror_removesInsets() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        Insets insets = Insets.of(10, 20, 30, 40);
        mirror.updateInsets(insets);
        verify(mWindowManager, timeout(UI_THREAD_TIMEOUT_MS)).addView(any(), any());

        mirror.close();

        verify(mWindowManager, timeout(UI_THREAD_TIMEOUT_MS)).removeViewImmediate(any());
    }

    @Test
    public void setHostDisplayId_updatesImePolicy() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyBlocked();
        waitForIdle();
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(true);
        waitForIdle();

        mirror.setHostDisplayId(MAIN_DISPLAY_ID);

        verify(mWindowManagerInternal, timeout(UI_THREAD_TIMEOUT_MS))
                .setFallbackDisplayForImeOnDisplay(VIRTUAL_DISPLAY_ID, MAIN_DISPLAY_ID);
    }

    @Test
    public void updatePowerState_blockedState_sleepsDevice() throws Exception {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();
        clearInvocations(mVirtualDevice);

        activityListener.onSecureWindowShown(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();

        verify(mVirtualDevice).goToSleep();
    }

    @Test
    public void updatePowerState_activeState_wakesDevice() throws Exception {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();
        // Transition to blocked first to ensure we can wake up.
        activityListener.onSecureWindowShown(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();
        verify(mVirtualDevice).goToSleep();
        clearInvocations(mVirtualDevice);

        activityListener.onSecureWindowHidden(VIRTUAL_DISPLAY_ID);
        waitForIdle();
        assertThat(mSession.requestResume()).isTrue();
        waitForIdle();

        verify(mVirtualDevice).wakeUp();
    }

    @Test
    public void updatePowerState_blockedState_withMirror_doesNotSleep() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        mSession.createInteractiveMirror(mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();
        clearInvocations(mVirtualDevice);

        activityListener.onSecureWindowShown(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();

        verify(mVirtualDevice, never()).goToSleep();
    }

    @Test
    public void updatePowerState_addMirrorWhileBlocked_wakesDevice() throws Exception {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();
        activityListener.onSecureWindowShown(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();
        verify(mVirtualDevice).goToSleep();
        clearInvocations(mVirtualDevice);

        setupMockMirror();
        mSession.createInteractiveMirror(mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        waitForIdle();

        verify(mPowerManagerWakeLock).acquire();
    }

    @Test
    public void updatePowerState_removeMirrorWhileBlocked_sleepsDevice() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();
        activityListener.onSecureWindowShown(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();
        clearInvocations(mVirtualDevice);

        mirror.close();
        waitForIdle();

        verify(mVirtualDevice).goToSleep();
    }

    @Test
    public void updatePowerState_closeSession_doesNotChangePowerState() throws Exception {
        createComputerControlSession(mDefaultParams);
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        final var activityListener = mActivityListenerArgumentCaptor.getValue();
        // Block to sleep
        activityListener.onSecureWindowShown(VIRTUAL_DISPLAY_ID, TEST_COMPONENT, mUserHandle);
        waitForIdle();
        verify(mVirtualDevice).goToSleep();
        clearInvocations(mVirtualDevice);

        mSession.close();
        waitForIdle();

        verify(mPowerManagerWakeLock, never()).acquire();
        verify(mVirtualDevice, never()).goToSleep();
    }

    @Test
    public void requestScreenshot_noActivitiesOnDisplay_returnsFalse() throws Exception {
        createComputerControlSession(mDefaultParams);

        doReturn(List.of()).when(mActivityTaskManagerInternal)
                .getTopVisibleActivities(VIRTUAL_DISPLAY_ID);

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);
    }

    @Test
    public void requestScreenshot_afterDisplayEmpty_trustIsRevoked() throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        mActivityListenerArgumentCaptor.getValue().onDisplayEmpty(VIRTUAL_DISPLAY_ID);
        waitForIdle();

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);
    }

    @Test
    public void requestScreenshot_allowedAfterApplicationLaunch() throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);
        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), anyLong(), any(), any()))
                .thenReturn(true);

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), anyLong(), mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void getTopTaskId_picksFirstActivityFromList() throws Exception {
        createComputerControlSession(mDefaultParams);

        startAppAndAdoptTask(ALLOWED_TASK_ID);
        // Set-up multi-activity scenario where the
        // Authorized task is on top of the Unauthorized task.

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), anyLong(), mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void requestScreenshot_multipleTasksOfSameAllowedPackage_allAllowed() throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        int secondTaskId = 456;
        mockRunningTaskInfo(secondTaskId, TEST_COMPONENT);

        // Trigger the listener for the new Task ID. We pass TEST_COMPONENT,
        // which belongs to allowed package, TARGET_PACKAGE_1.
        moveTaskToFront(secondTaskId, TEST_COMPONENT);
        mActivityListenerArgumentCaptor.getValue().onTopActivityChanged(
                VIRTUAL_DISPLAY_ID, TEST_COMPONENT, USER_ID);
        waitForIdle();

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), anyLong(), mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void requestScreenshot_blockedWhenTaskNotAllowed() throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        ComponentName blockedComponent = new ComponentName("com.enemy.app", ".Main");
        mockRunningTaskInfo(DISALLOWED_TASK_ID, blockedComponent);

        moveTaskToFront(DISALLOWED_TASK_ID, blockedComponent);
        mActivityListenerArgumentCaptor.getValue().onTopActivityChanged(
                VIRTUAL_DISPLAY_ID, blockedComponent, USER_ID);
        waitForIdle();

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), anyLong(), any(), any()))
                .thenReturn(true);

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.NOT_PERMITTED);
        verify(mWindowManagerInternal, never()).requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any());
    }

    @Test
    public void requestScreenshot_transitionFromAllowedToDisallowedTask_blocked() throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID); // Allowed originally

        ComponentName blockedComponent = new ComponentName("com.enemy.app", ".Main");
        // Switch to disallowed task
        int disallowedTaskId = 987;
        mockRunningTaskInfo(disallowedTaskId, blockedComponent);

        moveTaskToFront(disallowedTaskId, blockedComponent);
        mActivityListenerArgumentCaptor.getValue().onTopActivityChanged(
                VIRTUAL_DISPLAY_ID, blockedComponent, USER_ID);
        waitForIdle();

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.NOT_PERMITTED);
    }

    @Test
    public void requestScreenshot_transitionFromDisallowedToAllowedTask_success() throws Exception {
        createComputerControlSession(mDefaultParams);

        // Force mock verify to capture the listener
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());

        ComponentName blockedComponent = new ComponentName("com.enemy.blocked", ".Main");
        // Adopt disallowed task manually (no launch needed, we just trigger onTopActivityChanged)
        mockRunningTaskInfo(DISALLOWED_TASK_ID, blockedComponent);

        moveTaskToFront(DISALLOWED_TASK_ID, blockedComponent);
        mActivityListenerArgumentCaptor.getValue().onTopActivityChanged(
                VIRTUAL_DISPLAY_ID, blockedComponent, USER_ID);
        waitForIdle();

        // Verify blocked initially
        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.NOT_PERMITTED);

        // Clear previous invocations to verify new success response
        clearInvocations(mInteractionResultReceiver);

        // Switch to allowed task
        mockRunningTaskInfo(ALLOWED_TASK_ID, TEST_COMPONENT);

        moveTaskToFront(ALLOWED_TASK_ID, TEST_COMPONENT);
        mActivityListenerArgumentCaptor.getValue().onTopActivityChanged(
                VIRTUAL_DISPLAY_ID, TEST_COMPONENT, USER_ID);
        waitForIdle();

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);

        mSession.requestScreenshot(mInteractionResultReceiver);
        waitForIdle();
        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), anyLong(), mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void requestScreenshot_cacheVerificationForAllowedAndDisallowedTasks() throws Exception {
        createComputerControlSession(mDefaultParams);

        // Force mock verify to capture the listener
        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());

        ComponentName blockedComponent = new ComponentName("com.enemy.blocked", ".Main");
        // 1. Trigger check for ALLOWED_TASK_ID.
        mockRunningTaskInfo(ALLOWED_TASK_ID, TEST_COMPONENT);

        // Use a blocked component for topActivity so short-circuiting evaluates the task cache
        moveTaskToFront(ALLOWED_TASK_ID, blockedComponent, TEST_COMPONENT);
        mActivityListenerArgumentCaptor.getValue().onTopActivityChanged(
                VIRTUAL_DISPLAY_ID, blockedComponent, USER_ID);
        waitForIdle();

        // Verify mock getTasks was NEVER called because we pre-populated the cache
        verify(mMockActivityTaskManager, never())
                .getTasks(anyInt(), anyBoolean(), anyBoolean(), anyInt());

        // 2. Trigger ALLOWED_TASK_ID again. Mock getTasks should still NOT be called.
        mActivityListenerArgumentCaptor.getValue().onTopActivityChanged(
                VIRTUAL_DISPLAY_ID, blockedComponent, USER_ID);
        waitForIdle();
        verify(mMockActivityTaskManager, never())
                .getTasks(anyInt(), anyBoolean(), anyBoolean(), anyInt());

        // 3. Trigger check for DISALLOWED_TASK_ID.
        ComponentName blockedComponent2 = new ComponentName("com.enemy.app", ".Main");
        mockRunningTaskInfo(DISALLOWED_TASK_ID, blockedComponent2);

        moveTaskToFront(DISALLOWED_TASK_ID, blockedComponent2, blockedComponent2);
        mActivityListenerArgumentCaptor.getValue().onTopActivityChanged(
                VIRTUAL_DISPLAY_ID, blockedComponent2, USER_ID);
        waitForIdle();

        // Verify mock getTasks was NEVER called
        verify(mMockActivityTaskManager, never())
                .getTasks(anyInt(), anyBoolean(), anyBoolean(), anyInt());

        // 4. Trigger DISALLOWED_TASK_ID again. Mock getTasks should still NOT be called.
        mActivityListenerArgumentCaptor.getValue().onTopActivityChanged(
                VIRTUAL_DISPLAY_ID, blockedComponent2, USER_ID);
        waitForIdle();
        verify(mMockActivityTaskManager, never())
                .getTasks(anyInt(), anyBoolean(), anyBoolean(), anyInt());
    }

    @Test
    public void setInteractive_inBlockedState_enablesInteractivity() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(false);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            clearInvocations(mTransaction);
            mirror.setInteractive(true);

            verify(mTransaction).setDropInputMode(
                    any(), eq(DropInputMode.OBSCURED_ALLOW_PARENT_CROP));
        }
    }

    @Test
    public void setInteractive_inBlockedState_disablesInteractivity() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());

        try (InBlockedState inBlockedState = new InBlockedState()) {
            mirror.setInteractive(true);
            clearInvocations(mTransaction);

            mirror.setInteractive(false);

            verify(mTransaction).setDropInputMode(any(), eq(DropInputMode.ALL));
        }
    }

    @Test
    public void setInteractive_toggleOnOffOn_inBlockedState_updatesCorrectly() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());

        try (InBlockedState inBlockedState = new InBlockedState()) {
            mirror.setInteractive(true);
            verify(mTransaction).setDropInputMode(
                    any(), eq(DropInputMode.OBSCURED_ALLOW_PARENT_CROP));
            clearInvocations(mTransaction);

            mirror.setInteractive(false);
            verify(mTransaction).setDropInputMode(any(), eq(DropInputMode.ALL));
            clearInvocations(mTransaction);

            mirror.setInteractive(true);
            verify(mTransaction).setDropInputMode(
                    any(), eq(DropInputMode.OBSCURED_ALLOW_PARENT_CROP));
        }
    }

    @Test
    public void setInteractive_inActiveState_doesNotEnableInteractivity() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());

        clearInvocations(mTransaction);
        mirror.setInteractive(true);

        verify(mTransaction, never()).setDropInputMode(
                any(), eq(DropInputMode.OBSCURED_ALLOW_PARENT_CROP));
    }

    @Test
    public void setInteractive_transitionToBlocked_enablesInteractivity() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(true);
        clearInvocations(mTransaction);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            verify(mTransaction).setDropInputMode(
                    any(), eq(DropInputMode.OBSCURED_ALLOW_PARENT_CROP));
        }
    }

    @Test
    public void setInteractive_transitionToActive_disablesInteractivity() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());

        try (InBlockedState inBlockedState = new InBlockedState()) {
            mirror.setInteractive(true);
            clearInvocations(mTransaction);
        }

        verify(mTransaction).setDropInputMode(any(), eq(DropInputMode.ALL));
    }

    @Test
    public void setInteractive_inBlockedState_enablesA11yForwarding() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(false);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            clearInvocations(mWindowManagerInternal);
            mirror.setInteractive(true);

            verify(mWindowManagerInternal).setFocusedA11yEmbeddedConnectionReceiverOnDisplay(
                    eq(VIRTUAL_DISPLAY_ID), eq(mA11yEmbeddedConnectionReceiver));
        }

        verify(mWindowManagerInternal).setFocusedA11yEmbeddedConnectionReceiverOnDisplay(
                eq(VIRTUAL_DISPLAY_ID), eq(null));
    }

    @Test
    public void setInteractive_inBlockedState_setsImePolicyFallbackDisplay() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(false);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            clearInvocations(mVirtualDevice);
            mirror.setInteractive(true);

            // Verifies that the IME policy is set to FALLBACK_DISPLAY when the mirror becomes
            // interactive
            verify(mVirtualDevice).setDisplayImePolicy(
                    eq(VIRTUAL_DISPLAY_ID), eq(WindowManager.DISPLAY_IME_POLICY_FALLBACK_DISPLAY));
            verify(mWindowManagerInternal).setFallbackDisplayForImeOnDisplay(
                    eq(VIRTUAL_DISPLAY_ID), anyInt());
        }

        // Verifies that the IME policy is reverted to HIDE when the session becomes active
        // (non-interactive mirror)
        verify(mVirtualDevice).setDisplayImePolicy(
                eq(VIRTUAL_DISPLAY_ID), eq(WindowManager.DISPLAY_IME_POLICY_HIDE));
    }

    @Test
    public void setInteractive_inBlockedState_setsImePolicyHide() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());

        try (InBlockedState inBlockedState = new InBlockedState()) {
            mirror.setInteractive(true);
            clearInvocations(mVirtualDevice);

            mirror.setInteractive(false);

            // Verifies that the IME policy is set to HIDE when the mirror becomes non-interactive
            verify(mVirtualDevice).setDisplayImePolicy(
                    eq(VIRTUAL_DISPLAY_ID), eq(WindowManager.DISPLAY_IME_POLICY_HIDE));
        }
    }

    @Test
    public void isSessionActive_activeState_returnsTrue() throws Exception {
        createComputerControlSession(mDefaultParams);
        assertThat(mSession.isSessionActive()).isTrue();
    }

    @Test
    public void isSessionActive_blockedState_returnsFalse() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyBlocked();
        waitForIdle();

        assertThat(mSession.isSessionActive()).isFalse();
    }

    @Test
    public void isSessionActive_closedState_returnsFalse() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.close();
        waitForIdle();

        assertThat(mSession.isSessionActive()).isFalse();
    }

    @Test
    public void onActive_notifiesAutofillOfRestriction() throws Exception {
        createComputerControlSession(mDefaultParams);

        verify(mMockAutofillManagerInternal).onDisplayRestrictionChanged(
                eq(VIRTUAL_DISPLAY_ID), eq(true));
    }

    @Test
    public void onActive_defaultDisplay_doesNotNotifyAutofill() throws Exception {
        createComputerControlSessionWithDisplay(Display.DEFAULT_DISPLAY);

        verify(mMockAutofillManagerInternal, never()).onDisplayRestrictionChanged(
                eq(VIRTUAL_DISPLAY_ID), eq(false));
    }

    @Test
    public void onActive_mainUserDisplay_doesNotNotifyAutofill() throws Exception {
        createComputerControlSessionWithDisplay(MAIN_DISPLAY_ID);

        verify(mMockAutofillManagerInternal, never()).onDisplayRestrictionChanged(
                eq(MAIN_DISPLAY_ID), eq(false));
    }

    @Test
    public void onBlocked_liftsAutofillRestriction() throws Exception {
        createComputerControlSession(mDefaultParams);

        mSession.notifyBlocked();
        waitForIdle();

        // Verify Autofill is told that the restriction is lifted (restricted = false)
        // This allows the user to use Autofill during mirroring/ handover.
        verify(mMockAutofillManagerInternal).onDisplayRestrictionChanged(
                eq(VIRTUAL_DISPLAY_ID), eq(false));
    }

    @Test
    @DisableFlags(Flags.FLAG_VDM_APP_OPS)
    public void onActive_startsAudio() throws Exception {
        createComputerControlSession(mDefaultParams);
        waitForIdle();

        verify(mAudioCapture, timeout(ASYNC_TIMEOUT_MS)).startRecording();
        verify(mAudioInjection, timeout(ASYNC_TIMEOUT_MS)).play();
    }

    @Test
    @DisableFlags(Flags.FLAG_VDM_APP_OPS)
    public void onBlocked_keepsAudioSuppressed() throws Exception {
        createComputerControlSession(mDefaultParams);

        // Clear invocations from startup
        clearInvocations(mAudioCapture, mAudioInjection);

        mSession.notifyBlocked();
        waitForIdle();

        verify(mAudioCapture, never()).stop();
        verify(mAudioInjection, never()).stop();
    }

    @Test
    @DisableFlags(Flags.FLAG_VDM_APP_OPS)
    public void onBlocked_withInteractiveMirror_allowsAudio() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(true);
        waitForIdle();

        // Clear invocations from startup and mirror creation
        clearInvocations(mAudioCapture, mAudioInjection);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            verify(mAudioCapture, timeout(ASYNC_TIMEOUT_MS)).stop();
            verify(mAudioInjection, timeout(ASYNC_TIMEOUT_MS)).stop();
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_VDM_APP_OPS)
    public void mirrorBecomesInteractive_allowsAudio() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(false);
        waitForIdle();

        try (InBlockedState inBlockedState = new InBlockedState()) {
            // Initially, mirror is not interactive, so audio remains suppressed
            verify(mAudioCapture, never()).stop();
            verify(mAudioInjection, never()).stop();

            clearInvocations(mAudioCapture, mAudioInjection);

            // Mirror becomes interactive
            mirror.setInteractive(true);
            waitForIdle();

            verify(mAudioCapture, timeout(ASYNC_TIMEOUT_MS)).stop();
            verify(mAudioInjection, timeout(ASYNC_TIMEOUT_MS)).stop();
        }
    }

    @Test
    @DisableFlags(Flags.FLAG_VDM_APP_OPS)
    public void mirrorBecomesNonInteractive_suppressesAudio() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(true);
        waitForIdle();

        try (InBlockedState inBlockedState = new InBlockedState()) {
            // Verify it was allowed
            verify(mAudioCapture, timeout(ASYNC_TIMEOUT_MS)).stop();
            verify(mAudioInjection, timeout(ASYNC_TIMEOUT_MS)).stop();

            clearInvocations(mAudioCapture, mAudioInjection);

            // Mirror becomes non-interactive
            mirror.setInteractive(false);
            waitForIdle();

            verify(mAudioCapture, timeout(ASYNC_TIMEOUT_MS)).startRecording();
            verify(mAudioInjection, timeout(ASYNC_TIMEOUT_MS)).play();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void onActive_appOpsRestrictsAudio() throws Exception {
        createComputerControlSession(mDefaultParams);
        waitForIdle();

        verify(mVirtualDeviceManagerInternal, timeout(ASYNC_TIMEOUT_MS)).setAppOpsRestricted(
                anyInt(),
                argThat(ops -> Arrays.equals(ops,
                        ComputerControlSessionImpl.PRIVACY_RESTRICTED_APP_OPS)),
                eq(true));
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void onBlocked_appOpsKeepsAudioSuppressed() throws Exception {
        createComputerControlSession(mDefaultParams);

        clearInvocations(mVirtualDeviceManagerInternal);

        mSession.notifyBlocked();
        waitForIdle();

        verify(mVirtualDeviceManagerInternal, never()).setAppOpsRestricted(
                anyInt(),
                argThat(ops -> Arrays.equals(ops,
                        ComputerControlSessionImpl.PRIVACY_RESTRICTED_APP_OPS)),
                eq(false));
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void onBlocked_withInteractiveMirror_appOpsAllowsAudio() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(true);
        waitForIdle();

        clearInvocations(mVirtualDeviceManagerInternal);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            verify(mVirtualDeviceManagerInternal, timeout(ASYNC_TIMEOUT_MS)).setAppOpsRestricted(
                    anyInt(),
                    argThat(ops -> Arrays.equals(ops,
                            ComputerControlSessionImpl.PRIVACY_RESTRICTED_APP_OPS)),
                    eq(false));
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void mirrorBecomesInteractive_appOpsAllowsAudio() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(false);
        waitForIdle();

        try (InBlockedState inBlockedState = new InBlockedState()) {
            verify(mVirtualDeviceManagerInternal, never()).setAppOpsRestricted(
                    anyInt(),
                    argThat(ops -> Arrays.equals(ops,
                            ComputerControlSessionImpl.PRIVACY_RESTRICTED_APP_OPS)),
                    eq(false));

            clearInvocations(mVirtualDeviceManagerInternal);

            mirror.setInteractive(true);
            waitForIdle();

            verify(mVirtualDeviceManagerInternal, timeout(ASYNC_TIMEOUT_MS)).setAppOpsRestricted(
                    anyInt(),
                    argThat(ops -> Arrays.equals(ops,
                            ComputerControlSessionImpl.PRIVACY_RESTRICTED_APP_OPS)),
                    eq(false));
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_APP_OPS)
    public void mirrorBecomesNonInteractive_appOpsSuppressesAudio() throws Exception {
        createComputerControlSession(mDefaultParams);
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        mirror.setInteractive(true);
        waitForIdle();

        try (InBlockedState inBlockedState = new InBlockedState()) {
            verify(mVirtualDeviceManagerInternal, timeout(ASYNC_TIMEOUT_MS)).setAppOpsRestricted(
                    anyInt(),
                    argThat(ops -> Arrays.equals(ops,
                            ComputerControlSessionImpl.PRIVACY_RESTRICTED_APP_OPS)),
                    eq(false));

            clearInvocations(mVirtualDeviceManagerInternal);

            mirror.setInteractive(false);
            waitForIdle();

            verify(mVirtualDeviceManagerInternal, timeout(ASYNC_TIMEOUT_MS)).setAppOpsRestricted(
                    anyInt(),
                    argThat(ops -> Arrays.equals(ops,
                            ComputerControlSessionImpl.PRIVACY_RESTRICTED_APP_OPS)),
                    eq(true));
        }
    }

    @Test
    public void onClosed_liftsAutofillRestriction() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.close();
        waitForIdle();

        // Verify Autofill is told that the restriction is lifted (restricted = false)
        // This allows the user to use Autofill during mirroring/ handover.
        verify(mMockAutofillManagerInternal).onDisplayRestrictionChanged(
                eq(VIRTUAL_DISPLAY_ID), eq(false));
    }

    @Test
    public void surfaceManagement_transitionsCorrectly() throws Exception {
        // 1. Initialize session. Surface should be null initially (no app running)
        createComputerControlSession(mDefaultParams);
        waitForIdle();
        verify(mVirtualDisplay, never()).setSurface(mClientSurface);

        // 2. Launch allowed app. Surface should become mClientSurface.
        startAppAndAdoptTask(ALLOWED_TASK_ID);
        waitForIdle();
        verify(mVirtualDisplay).setSurface(mClientSurface);
        clearInvocations(mVirtualDisplay);

        // 3. Enter blocked state (session suspended).
        // Since we haven't focused the display yet (no interaction), it should still be allowed.
        mSession.notifySuspend();
        waitForIdle();
        verify(mVirtualDisplay, never()).setSurface(any());

        // 4. Focus the virtual display (interaction).
        // Now blocked + focused -> screenshots DISALLOWED.
        mSession.onTopFocusedDisplayChanged(VIRTUAL_DISPLAY_ID);
        waitForIdle();
        ArgumentCaptor<Surface> surfaceCaptor = ArgumentCaptor.forClass(Surface.class);
        verify(mVirtualDisplay).setSurface(surfaceCaptor.capture());
        assertThat(surfaceCaptor.getValue()).isNotNull();
        assertThat(surfaceCaptor.getValue()).isNotEqualTo(mClientSurface);
        clearInvocations(mVirtualDisplay);

        // 5. Request resume.
        // Transitions to Active -> allowed.
        assertThat(mSession.requestResume()).isTrue();
        verify(mVirtualDisplay, timeout(1000)).setSurface(mClientSurface);
    }

    private void setupMockMirror() {
        WindowManagerInternal.DisplayMirror displayMirror = mockDisplayMirror();
        when(mWindowManagerInternal.createMirrorForDisplayContent(VIRTUAL_DISPLAY_ID))
                .thenReturn(displayMirror);
    }

    /** A default way to enter the blocked state to test block state functionality. */
    private class InBlockedState implements AutoCloseable {
        InBlockedState() throws Exception {
            mSession.notifyBlocked();
            waitForIdle();
            verify(mLifecycleCallback).onBlocked(BLOCK_REASON_CALLER_INITIATED, null);
            clearInvocations(mLifecycleCallback);
        }

        @Override
        public void close() throws Exception {
            assertThat(mSession.requestResume()).isTrue();
            waitForIdle();
            verify(mLifecycleCallback).onActive();
            clearInvocations(mLifecycleCallback);
        }
    }

    private void createComputerControlSession(ComputerControlSessionParams params) {
        createComputerControlSession(params, GLOBAL_TIMEOUT_MILLIS);
    }

    private void createComputerControlSession(
            ComputerControlSessionParams params, long globalSessionTimeoutDurationMs) {
        createComputerControlSession(params,
                globalSessionTimeoutDurationMs, ComputerControlDisplayConfig.EMPTY_DISPLAY_CONFIG);
    }

    private void createComputerControlSession(
            ComputerControlSessionParams params, long globalSessionTimeoutDurationMs,
            ComputerControlDisplayConfig displayConfig) {
        createComputerControlSessionWithoutInitializing(params, globalSessionTimeoutDurationMs,
                displayConfig);
        mSession.initialize(mLifecycleCallback, mClientSurface);
        waitForIdle();
    }

    private void createComputerControlSessionWithoutInitializing(
            ComputerControlSessionParams params, long globalSessionTimeoutDurationMs) {
        createComputerControlSessionWithoutInitializing(
                params, globalSessionTimeoutDurationMs,
                ComputerControlDisplayConfig.EMPTY_DISPLAY_CONFIG);
    }

    private void createComputerControlSessionWithoutInitializing(
            ComputerControlSessionParams params, long globalSessionTimeoutDurationMs,
            ComputerControlDisplayConfig displayConfig) {
        DisplayManagerGlobal displayManagerGlobal = new DisplayManagerGlobal(mDisplayManager);
        displayManagerGlobal.disableLocalDisplayInfoCaches();
        var attributionSource = new AttributionSource(
                UserHandle.getUid(USER_ID, 0), AGENT_PACKAGE, ATTRIBUTION_TAG);
        var request = ComputerControlSessionRequest.create(
                mContext, mAppThread, attributionSource, params, mCallback);
        mSession = new ComputerControlSessionImpl(
                mContext, displayManagerGlobal, mComputerControlPackageManager, mConsentController,
                mViewConfiguration, globalSessionTimeoutDurationMs, () -> mTransaction, request,
                mVirtualDeviceFactory, mPendingIntentFactory, mOnClosedListener, Runnable::run,
                displayConfig, mScheduler, mBinderDelegate,
                Mockito.mock(BiConsumer.class), java.util.function.Function.identity(),
                mRemotePolicy);
        verify(mActivityTaskManagerInternal)
                .registerTaskStackListener(mTaskStackListenerCaptor.capture());

        // Ensure custom target packages are considered automatable by mocking the
        // package manager
        for (String pkg : params.getTargetPackageNames()) {
            when(mComputerControlPackageManager.isPackageTargetableForInteractor(
                eq(pkg), anyString(), anyInt())).thenReturn(true);
        }
    }

    private void createComputerControlSessionWithDisplay(int displayId) throws Exception {
        when(mDisplay.getDisplayId()).thenReturn(displayId);
        mockDisplay(displayId);

        createComputerControlSession(mDefaultParams);
    }

    private void assertActionCancelsOngoingSwipe(Interactor action) throws Exception {
        createComputerControlSession(mDefaultParams);

        // Start a swipe, which is asynchronous.
        mSession.swipe(100, 200, 300, 400, mInteractionResultReceiver);
        waitForIdle();

        // Perform the action.
        action.interact(mSession);
        waitForIdle();

        // Verify the ongoing swipe was cancelled.
        verify(mInteractionResultReceiver,
                timeout(TOUCH_EVENT_DELAY_MS * (SWIPE_STEPS + 1))).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);
        verify(mVirtualTouchscreen).sendTouchEvent(
                argThat(new MatchesTouchEvent(VirtualTouchEvent.ACTION_CANCEL)));
    }

    private void assertActionCancelsOngoingInsertText(Interactor action) throws Exception {
        createComputerControlSession(mDefaultParams);
        mEditorInfo.imeOptions = EditorInfo.IME_ACTION_DONE;

        // Start an insertText with a delayed commit action.
        mSession.insertText("text", false /* replaceExisting */, true /* commit */,
                mInteractionResultReceiver);
        waitForIdle();

        // Perform the action.
        action.interact(mSession);
        waitForIdle();

        // Verify the commit action was cancelled.
        verify(mInteractionResultReceiver).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);
        verify(mRemoteComputerControlInputConnection, after(KEY_EVENT_DELAY_MS * 2).never())
                .performEditorAction(any(), anyInt());
        verify(mRemoteComputerControlInputConnection, never()).sendKeyEvent(any(), any());
    }

    private ActivityAssistInfo mockActivityAssistInfo(int taskId) {
        return mockActivityAssistInfo(taskId, TEST_COMPONENT);
    }

    private ActivityAssistInfo mockActivityAssistInfo(int taskId, ComponentName componentName) {
        ActivityAssistInfo info = Mockito.mock(ActivityAssistInfo.class);
        doReturn(taskId).when(info).getTaskId();
        doReturn(componentName).when(info).getComponentName();
        return info;
    }

    private ActivityManager.RunningTaskInfo mockRunningTaskInfo(int taskId,
            ComponentName baseActivity) {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = taskId;
        taskInfo.baseActivity = baseActivity;
        when(mMockActivityTaskManager.getTasks(anyInt(), anyBoolean(), anyBoolean(), anyInt()))
                .thenReturn(List.of(taskInfo));
        return taskInfo;
    }

    private void startAppAndAdoptTask(int taskId) throws RemoteException {
        startAppAndAdoptTask(taskId, TEST_COMPONENT);
    }

    private void startAppAndAdoptTask(int taskId, ComponentName baseActivity)
            throws RemoteException {
        when(mOwnerPackageManager.queryIntentActivities(any(Intent.class),
                any(PackageManager.ResolveInfoFlags.class)))
                .thenReturn(List.of(new ResolveInfo()));

        mockRunningTaskInfo(taskId, baseActivity);

        mSession.launchApplication(baseActivity.getPackageName(), baseActivity.getClassName());

        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        moveTaskToFront(taskId, baseActivity);
        mActivityListenerArgumentCaptor.getValue().onTopActivityChanged(
                VIRTUAL_DISPLAY_ID, baseActivity, USER_ID);
        waitForIdle();
    }

    @SuppressLint("MissingPermission")
    private void assertLaunchedApplication(String packageName) {
        // Verifying resolution.
        verify(mOwnerPackageManager).resolveActivity(mIntentArgumentCaptor.capture(),
                any(PackageManager.ResolveInfoFlags.class));
        assertLaunchIntent(mIntentArgumentCaptor.getValue(), packageName);
        // Verifying start.
        if (Flags.fixComputerControlStartActivityIdentity()) {
            verify(mActivityTaskManagerInternal).startActivitiesInPackage(
                    eq(UserHandle.getUid(USER_ID, 0)),
                    anyInt(),
                    eq(UserHandle.getUid(USER_ID, 0)),
                    eq(AGENT_PACKAGE),
                    eq(ATTRIBUTION_TAG),
                    mIntentArrayArgumentCaptor.capture(),
                    any(),
                    isNull(),
                    any(SafeActivityOptions.class),
                    eq(USER_ID),
                    eq(false),
                    isNull(),
                    eq(false));
            assertLaunchIntent(mIntentArrayArgumentCaptor.getValue()[0], packageName);
        } else {
            verify(mActivityTaskManagerInternal).startActivityAsUser(
                    eq(mAppThread), eq(AGENT_PACKAGE), eq(ATTRIBUTION_TAG),
                    mIntentArgumentCaptor.capture(), isNull(), eq(Intent.FLAG_ACTIVITY_NEW_TASK),
                    mBundleArgumentCaptor.capture(), eq(USER_ID));
            assertLaunchIntent(mIntentArgumentCaptor.getValue(), packageName);
            ActivityOptions options =
                    ActivityOptions.fromBundle(mBundleArgumentCaptor.getValue());
            assertThat(options.getLaunchDisplayId()).isEqualTo(VIRTUAL_DISPLAY_ID);
        }
    }

    private void assertLaunchIntent(Intent intent, String packageName) {
        assertThat(intent.getAction()).isEqualTo(Intent.ACTION_MAIN);
        assertThat(intent.getCategories()).containsExactly(Intent.CATEGORY_LAUNCHER);
        assertThat(intent.getComponent()).isEqualTo(new ComponentName(packageName, TARGET_CLASS));
        assertThat(intent.getParcelableExtra(Intent.EXTRA_REFERRER, Uri.class)).isEqualTo(
                new Uri.Builder().scheme("android-app").authority(AGENT_PACKAGE).build());
    }

    private void waitForIdle() {
        final var future = new CompletableFuture<Void>();
        mScheduler.execute(() -> future.complete(null));
        try {
            future.get(SCHEDULER_IDLE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static final class MatchesTouchEvent implements ArgumentMatcher<VirtualTouchEvent> {
        private final int mX;
        private final int mY;
        private final int mAction;
        private final int mToolType;

        MatchesTouchEvent(int action) {
            this(-1, -1, action);
        }

        MatchesTouchEvent(int x, int y, int action) {
            mX = x;
            mY = y;
            mAction = action;
            mToolType =
                    mAction == VirtualTouchEvent.ACTION_CANCEL ? VirtualTouchEvent.TOOL_TYPE_PALM
                            : VirtualTouchEvent.TOOL_TYPE_FINGER;
        }

        @Override
        public boolean matches(VirtualTouchEvent event) {
            if (event.getMajorAxisSize() != 1
                    || event.getPointerId() != 4
                    || event.getPressure() != 255
                    || event.getAction() != mAction
                    || event.getToolType() != mToolType) {
                return false;
            }
            if (mX == -1 || mY == -1) {
                return true;
            }
            return mX == event.getX() && mY == event.getY();
        }

        @Override
        public String toString() {
            return "MatchesTouchEvent{"
                    + "mX=" + mX
                    + ", mY=" + mY
                    + ", mAction=" + mAction
                    + ", mToolType=" + mToolType
                    + '}';
        }
    }


    private static final class MatchesKeyEvent implements ArgumentMatcher<KeyEvent> {
        private final int mKeyCode;

        private final int mAction;

        MatchesKeyEvent(int keyCode, int action) {
            mKeyCode = keyCode;
            mAction = action;
        }

        @Override
        public boolean matches(KeyEvent event) {
            return mKeyCode == event.getKeyCode() && mAction == event.getAction();
        }
    }

    @Test
    public void registerAccessibilityProxy_registersOnActiveAndUnregistersOnBlockedOrClosed()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        verify(mAccessibilityManager).registerDisplayProxy(
                any(ComputerControlAccessibilityProxy.class));

        mSession.notifyBlocked();
        waitForIdle();
        verify(mAccessibilityManager).unregisterDisplayProxy(
                any(ComputerControlAccessibilityProxy.class));

        mSession.requestResume();
        waitForIdle();
        verify(mAccessibilityManager, times(2)).registerDisplayProxy(
                any(ComputerControlAccessibilityProxy.class));

        mSession.close();
        waitForIdle();
        verify(mAccessibilityManager, times(2)).unregisterDisplayProxy(
                any(ComputerControlAccessibilityProxy.class));
    }



    @Test
    public void stabilityListener_forwardsTriggers() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        waitForIdle();
        when(mOwnerPackageManager.queryIntentActivities(any(), any()))
                .thenReturn(List.of(new ResolveInfo()));

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        // This should trigger the unstable state automatically via launchApplication
        mSession.launchApplication(TARGET_PACKAGE_1, TARGET_CLASS);
        waitForIdle();

        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION);
        // Verify onSessionStable is not called immediately
        verify(remoteListener, after(50L).never()).onSessionStable();
        // Eventually it should be called (after the 100ms idle timeout has elapsed)
        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void stabilityListener_tap_forwardsTriggers() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        waitForIdle();

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        mSession.tap(10, 20, mock(IInteractionResultReceiver.class));
        waitForIdle();

        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION);
        // Verify onSessionStable is not called immediately
        verify(remoteListener, after(50L).never()).onSessionStable();
        // Eventually it should be called (after the 100ms idle timeout has elapsed)
        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void requestUiSnapshot_returnsSuccess() throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        IUiSnapshotResultReceiver receiver = mock(IUiSnapshotResultReceiver.class);
        mSession.requestUiSnapshot(receiver);

        verify(receiver, timeout(500L)).onUiSnapshotResult(
                any(), eq(IInteractionResultReceiver.Result.SUCCESS));
    }



    @Test
    public void requestUiSnapshot_inBlockedState_returnsSuccess() throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            IUiSnapshotResultReceiver receiver = mock(IUiSnapshotResultReceiver.class);
            mSession.requestUiSnapshot(receiver);

            verify(receiver, timeout(500L)).onUiSnapshotResult(
                    any(), eq(IInteractionResultReceiver.Result.SUCCESS));
        }
    }

    @Test
    public void requestUiSnapshot_inBlockedState_secureContent_returnsNotPermitted()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        verify(mVirtualDevice).addActivityListener(any(),
                mActivityListenerArgumentCaptor.capture());
        mActivityListenerArgumentCaptor.getValue().onSecureWindowShown(VIRTUAL_DISPLAY_ID,
                TEST_COMPONENT, mUserHandle);
        waitForIdle();

        IUiSnapshotResultReceiver receiver = mock(IUiSnapshotResultReceiver.class);
        mSession.requestUiSnapshot(receiver);

        verify(receiver, timeout(500L)).onUiSnapshotResult(
                isNull(), eq(IInteractionResultReceiver.Result.NOT_PERMITTED));
    }

    @Test
    public void requestUiSnapshot_inBlockedState_afterVirtualDisplayTopFocused_returnsNotPermitted()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        try (InBlockedState inBlockedState = new InBlockedState()) {
            mSession.onTopFocusedDisplayChanged(VIRTUAL_DISPLAY_ID);
            waitForIdle();

            IUiSnapshotResultReceiver receiver = mock(IUiSnapshotResultReceiver.class);
            mSession.requestUiSnapshot(receiver);

            verify(receiver, timeout(500L)).onUiSnapshotResult(
                    isNull(), eq(IInteractionResultReceiver.Result.NOT_PERMITTED));
        }
    }

    @Test
    public void notifyFirstFrameReceived_allowsSessionToBecomeStable() throws Exception {
        createComputerControlSession(mDefaultParams);
        when(mOwnerPackageManager.queryIntentActivities(any(), any()))
                .thenReturn(List.of(new ResolveInfo()));

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        mSession.launchApplication(TARGET_PACKAGE_1, TARGET_CLASS);
        waitForIdle();
        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION);

        // Verify that it does NOT become stable yet, because first frame has not been received.
        // We wait for some time (e.g. 200ms) to ensure it doesn't fire.
        verify(remoteListener, after(200L).never()).onSessionStable();

        // Notify first frame received
        mSession.notifyFirstFrameReceived();
        waitForIdle();

        // Now it should become stable!
        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void stabilityListener_interactionCancelled_stillFiresStable() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        waitForIdle();

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        IInteractionResultReceiver receiver = mock(IInteractionResultReceiver.class);
        var cancellationSignal = mSession.swipe(10, 20, 30, 40, receiver);
        cancellationSignal.cancel();
        waitForIdle();

        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION);
        verify(receiver, timeout(500L)).onInteractionResult(
                IInteractionResultReceiver.Result.CANCELLED);
        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void stabilityListener_interactionFailed_stillFiresStable() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        waitForIdle();

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        IInteractionResultReceiver receiver = mock(IInteractionResultReceiver.class);
        mSession.performAction(999, receiver); // 999 is invalid action
        waitForIdle();

        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION);
        verify(receiver, timeout(500L)).onInteractionResult(
                IInteractionResultReceiver.Result.FAILED);
        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void stabilityListener_interactionBlocked_stillFiresStable() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        mSession.notifyBlocked();
        waitForIdle();

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        IInteractionResultReceiver receiver = mock(IInteractionResultReceiver.class);
        mSession.tap(10, 20, receiver);
        waitForIdle();

        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION);
        verify(receiver, timeout(500L)).onInteractionResult(
                IInteractionResultReceiver.Result.NOT_PERMITTED);
        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void stabilityListener_accessibilityEvent_extendsTimeout() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        waitForIdle();

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        mSession.tap(10, 20, mock(IInteractionResultReceiver.class));
        waitForIdle();

        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION);

        ArgumentCaptor<ComputerControlAccessibilityProxy> proxyCaptor =
                ArgumentCaptor.forClass(ComputerControlAccessibilityProxy.class);
        verify(mAccessibilityManager).registerDisplayProxy(proxyCaptor.capture());
        ComputerControlAccessibilityProxy a11yProxy = proxyCaptor.getValue();

        for (int i = 0; i < 4; i++) {
            SystemClock.sleep(60);
            a11yProxy.onAccessibilityEvent(null);
        }
        verify(remoteListener, never()).onSessionStable();

        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void stabilityListener_additionalInteractions_extendsTimeout() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        waitForIdle();

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        mSession.tap(10, 20, mock(IInteractionResultReceiver.class));
        waitForIdle();

        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION);

        for (int i = 0; i < 4; i++) {
            SystemClock.sleep(60);
            mSession.tap(10, 20, mock(IInteractionResultReceiver.class));
            waitForIdle();
        }
        verify(remoteListener, never()).onSessionStable();

        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void stabilityListener_updateInsets_firesCallback() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        waitForIdle();

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        mirror.updateInsets(Insets.of(0, 10, 0, 0));
        waitForIdle();

        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_INSETS_CHANGE);
        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void stabilityListener_unstableReasonCanChange() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        setupMockMirror();
        IInteractiveMirror mirror = mSession.createInteractiveMirror(
                mA11yEmbeddedConnectionReceiver, new SurfaceControl());
        waitForIdle();

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        mirror.updateInsets(Insets.of(0, 10, 0, 0));
        waitForIdle();
        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_INSETS_CHANGE);

        mSession.tap(10, 20, mock(IInteractionResultReceiver.class));
        waitForIdle();

        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION);

        mirror.updateInsets(Insets.of(0, 20, 0, 0));
        waitForIdle();
        verify(remoteListener, timeout(500L).times(2)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_INSETS_CHANGE);

        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void stabilityListener_asyncInteraction_keepsSessionUnstableUntilResult()
            throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        waitForIdle();

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        when(remoteListener.asBinder()).thenReturn(new Binder());

        mSession.addStabilityListener(100L, remoteListener);

        IInteractionResultReceiver receiver = mock(IInteractionResultReceiver.class);
        mSession.swipe(10, 20, 30, 40, receiver);

        verify(remoteListener, timeout(500L)).onSessionUnstable(
                ComputerControlSession.UNSTABLE_REASON_CALLER_INTERACTION);

        SystemClock.sleep(200);
        verify(remoteListener, never()).onSessionStable();

        verify(receiver, timeout(5000L)).onInteractionResult(
                IInteractionResultReceiver.Result.SUCCESS);
        verify(remoteListener, timeout(500L)).onSessionStable();
    }

    @Test
    public void removeStabilityListener_removesListenerAndUnlinksDeathRecipient() throws Exception {
        createComputerControlSession(mDefaultParams);
        mSession.notifyFirstFrameReceived();
        waitForIdle();

        IStabilityListener remoteListener = mock(IStabilityListener.class);
        IBinder binder = mock(IBinder.class);
        when(remoteListener.asBinder()).thenReturn(binder);

        mSession.addStabilityListener(100L, remoteListener);

        mSession.removeStabilityListener(remoteListener);
        waitForIdle();

        verify(binder).unlinkToDeath(any(), eq(0));
    }

    @Test
    @EnableFlags({
            Flags.FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY,
            Flags.FLAG_COMPUTER_CONTROL_START_SHORTCUT
    })
    public void remotePolicy_allowsInteraction_runsForAllMethods() throws Exception {
        when(mLauncherAppsServiceInternal.startShortcut(
                anyInt(), anyInt(), anyString(), anyString(), any(), anyString(), any(),
                any(), anyInt()))
                .thenReturn(true);
        TestPolicy testPolicy = new TestPolicy(IInteractionResultReceiver.Result.SUCCESS);
        createComputerControlSessionWithRemotePolicy(mDefaultParams, testPolicy);

        for (PolicyInteractionTestCase testCase : ALL_POLICY_INTERACTIONS) {
            IInteractionResultReceiver receiver = mock(IInteractionResultReceiver.class);
            testCase.interactor().accept(mSession, receiver);
            waitForIdle();
            assertThat(testPolicy.getCheckedInteractions()).contains(testCase.name());
            // Wait for up to 5 seconds to wait for asynchronous multi-step interactions
            // (e.g., swipe, longPress) to complete.
            verify(receiver, timeout(5000L))
                    .onInteractionResult(IInteractionResultReceiver.Result.SUCCESS);
        }
    }

    @Test
    @EnableFlags({
            Flags.FLAG_FIX_COMPUTER_CONTROL_START_ACTIVITY_IDENTITY,
            Flags.FLAG_COMPUTER_CONTROL_START_SHORTCUT
    })
    public void remotePolicy_deniesInteraction_blocksAllMethods() throws Exception {
        when(mLauncherAppsServiceInternal.startShortcut(
                anyInt(), anyInt(), anyString(), anyString(), any(), anyString(), any(),
                any(), anyInt()))
                .thenReturn(true);
        TestPolicy denyPolicy = new TestPolicy(IInteractionResultReceiver.Result.NOT_PERMITTED);
        createComputerControlSessionWithRemotePolicy(mDefaultParams, denyPolicy);

        for (PolicyInteractionTestCase testCase : ALL_POLICY_INTERACTIONS) {
            IInteractionResultReceiver receiver = mock(IInteractionResultReceiver.class);
            testCase.interactor().accept(mSession, receiver);
            waitForIdle();
            assertThat(denyPolicy.getCheckedInteractions()).contains(testCase.name());
            verify(receiver).onInteractionResult(IInteractionResultReceiver.Result.NOT_PERMITTED);
        }
    }

    @Test
    public void remotePolicy_allowsScreenshot_passesBufferAndDeliversSuccess() throws Exception {
        TestPolicy testPolicy = new TestPolicy(IInteractionResultReceiver.Result.SUCCESS);
        createComputerControlSessionWithRemotePolicy(mDefaultParams, testPolicy);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);
        ScreenshotHardwareBuffer mockBuffer = mock(ScreenshotHardwareBuffer.class);
        when(mWindowManagerInternal.takeContextualSearchScreenshot(
                anyInt(), eq(VIRTUAL_DISPLAY_ID))).thenReturn(mockBuffer);

        IInteractionResultReceiver receiver = mock(IInteractionResultReceiver.class);
        mSession.requestScreenshot(receiver);
        waitForIdle();

        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), anyLong(), mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);
        waitForIdle();

        verify(mWindowManagerInternal).takeContextualSearchScreenshot(
                eq(mSession.getOwnerUid()), eq(VIRTUAL_DISPLAY_ID));
        assertThat(testPolicy.getCheckedInteractions()).contains("screenshot");
        assertThat(testPolicy.getCapturedScreenshot()).isEqualTo(mockBuffer);
        verify(mockBuffer).close();
        verify(receiver).onInteractionResult(IInteractionResultReceiver.Result.SUCCESS);
    }

    @Test
    public void remotePolicy_deniesScreenshot_deliversNotPermittedAndCleansUp() throws Exception {
        TestPolicy denyPolicy = new TestPolicy(IInteractionResultReceiver.Result.NOT_PERMITTED);
        createComputerControlSessionWithRemotePolicy(mDefaultParams, denyPolicy);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        when(mWindowManagerInternal.requestHardwareRendererOutputEnabled(
                anyInt(), anyLong(), any(), any())).thenReturn(true);
        ScreenshotHardwareBuffer mockBuffer = mock(ScreenshotHardwareBuffer.class);
        when(mWindowManagerInternal.takeContextualSearchScreenshot(
                anyInt(), eq(VIRTUAL_DISPLAY_ID))).thenReturn(mockBuffer);

        IInteractionResultReceiver receiver = mock(IInteractionResultReceiver.class);
        mSession.requestScreenshot(receiver);
        waitForIdle();

        verify(mWindowManagerInternal).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), anyLong(), mWindowsDrawnCallbackCaptor.capture(), any());
        mWindowsDrawnCallbackCaptor.getValue().accept(true);
        waitForIdle();

        assertThat(denyPolicy.getCheckedInteractions()).contains("screenshot");
        assertThat(denyPolicy.getCapturedScreenshot()).isEqualTo(mockBuffer);
        verify(mockBuffer).close();
        verify(receiver).onInteractionResult(IInteractionResultReceiver.Result.NOT_PERMITTED);

        // Verify subsequent request works because waiting state was cleaned up
        IInteractionResultReceiver secondReceiver = mock(IInteractionResultReceiver.class);
        mSession.requestScreenshot(secondReceiver);
        waitForIdle();
        verify(mWindowManagerInternal, times(2)).requestHardwareRendererOutputEnabled(
                eq(VIRTUAL_DISPLAY_ID), anyLong(), any(), any());
    }

    @Test
    public void remotePolicy_allowsUiSnapshot_deliversSnapshotAndSuccess() throws Exception {
        TestPolicy testPolicy = new TestPolicy(IInteractionResultReceiver.Result.SUCCESS);
        createComputerControlSessionWithRemotePolicy(mDefaultParams, testPolicy);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        IUiSnapshotResultReceiver receiver = mock(IUiSnapshotResultReceiver.class);
        mSession.requestUiSnapshot(receiver);
        waitForIdle();

        assertThat(testPolicy.getCheckedInteractions()).contains("uiSnapshot");
        assertThat(testPolicy.getCapturedUiSnapshot()).isNotNull();
        verify(receiver).onUiSnapshotResult(
                eq(testPolicy.getCapturedUiSnapshot()),
                eq(IInteractionResultReceiver.Result.SUCCESS));
    }

    @Test
    public void remotePolicy_deniesUiSnapshot_deliversNullAndNotPermitted() throws Exception {
        TestPolicy denyPolicy = new TestPolicy(IInteractionResultReceiver.Result.NOT_PERMITTED);
        createComputerControlSessionWithRemotePolicy(mDefaultParams, denyPolicy);
        startAppAndAdoptTask(ALLOWED_TASK_ID);

        IUiSnapshotResultReceiver receiver = mock(IUiSnapshotResultReceiver.class);
        mSession.requestUiSnapshot(receiver);
        waitForIdle();

        assertThat(denyPolicy.getCheckedInteractions()).contains("uiSnapshot");
        verify(receiver).onUiSnapshotResult(
                isNull(), eq(IInteractionResultReceiver.Result.NOT_PERMITTED));
    }

    private void createComputerControlSessionWithRemotePolicy(
            ComputerControlSessionParams params, ComputerControlInteractionPolicy remotePolicy) {
        mRemotePolicy = (TestPolicy) remotePolicy;
        createComputerControlSession(params);
    }

    private static WindowManagerInternal.DisplayMirror mockDisplayMirror() {
        final var mirror = Mockito.mock(WindowManagerInternal.DisplayMirror.class);
        when(mirror.getMirrorSurfaceControl()).thenReturn(new SurfaceControl());
        return mirror;
    }

    private void moveTaskToFront(int taskId, ComponentName topActivity) {
        moveTaskToFront(taskId, topActivity, topActivity);
    }

    private void moveTaskToFront(
            int taskId, ComponentName topActivity, ComponentName baseActivity) {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = taskId;
        taskInfo.displayId = VIRTUAL_DISPLAY_ID;
        taskInfo.topActivity = topActivity;
        taskInfo.baseActivity = baseActivity;
        try {
            mTaskStackListenerCaptor.getValue().onTaskMovedToFront(taskInfo);
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
        waitForIdle();
    }
}
