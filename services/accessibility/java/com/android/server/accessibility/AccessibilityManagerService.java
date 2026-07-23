/*
 ** Copyright 2009, The Android Open Source Project
 **
 ** Licensed under the Apache License, Version 2.0 (the "License");
 ** you may not use this file except in compliance with the License.
 ** You may obtain a copy of the License at
 **
 **     http://www.apache.org/licenses/LICENSE-2.0
 **
 ** Unless required by applicable law or agreed to in writing, software
 ** distributed under the License is distributed on an "AS IS" BASIS,
 ** WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 ** See the License for the specific language governing permissions and
 ** limitations under the License.
 */

package com.android.server.accessibility;

import static android.Manifest.permission.INJECT_EVENTS;
import static android.Manifest.permission.INTERNAL_SYSTEM_WINDOW;
import static android.Manifest.permission.MANAGE_ACCESSIBILITY;
import static android.Manifest.permission.MANAGE_BIND_INSTANT_SERVICE;
import static android.Manifest.permission.MODIFY_ACCESSIBILITY_DATA;
import static android.Manifest.permission.RETRIEVE_WINDOW_CONTENT;
import static android.Manifest.permission.SET_SYSTEM_AUDIO_CAPTION;
import static android.Manifest.permission.STATUS_BAR_SERVICE;
import static android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON;
import static android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUIRE_SHORTCUT;
import static android.accessibilityservice.AccessibilityTrace.FLAGS_ACCESSIBILITY_MANAGER;
import static android.accessibilityservice.AccessibilityTrace.FLAGS_ACCESSIBILITY_MANAGER_CLIENT;
import static android.accessibilityservice.AccessibilityTrace.FLAGS_ACCESSIBILITY_SERVICE_CLIENT;
import static android.accessibilityservice.AccessibilityTrace.FLAGS_FINGERPRINT;
import static android.accessibilityservice.AccessibilityTrace.FLAGS_INPUT_FILTER;
import static android.accessibilityservice.AccessibilityTrace.FLAGS_MAGNIFICATION_CONNECTION;
import static android.accessibilityservice.AccessibilityTrace.FLAGS_PACKAGE_BROADCAST_RECEIVER;
import static android.accessibilityservice.AccessibilityTrace.FLAGS_USER_BROADCAST_RECEIVER;
import static android.accessibilityservice.AccessibilityTrace.FLAGS_WINDOW_MANAGER_INTERNAL;
import static android.content.Context.DEVICE_ID_DEFAULT;
import static android.provider.Settings.Secure.ACCESSIBILITY_BUTTON_MODE_FLOATING_MENU;
import static android.provider.Settings.Secure.ACCESSIBILITY_BUTTON_MODE_GESTURE;
import static android.provider.Settings.Secure.ACCESSIBILITY_BUTTON_MODE_NAVIGATION_BAR;
import static android.provider.Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_NAVBAR_ENABLED;
import static android.security.advancedprotection.AdvancedProtectionManager.ADVANCED_PROTECTION_SYSTEM_ENTITY;
import static android.security.advancedprotection.AdvancedProtectionManager.FEATURE_ID_RESTRICT_NON_TOOL_A11Y_SERVICES;
import static android.view.Display.INVALID_DISPLAY;
import static android.view.WindowManagerPolicyConstants.FLAG_INJECTED;
import static android.view.WindowManagerPolicyConstants.FLAG_PASS_TO_USER;
import static android.view.WindowManagerPolicyConstants.NAV_BAR_MODE_GESTURAL;
import static android.view.accessibility.AccessibilityManager.FlashNotificationReason;
import static android.view.accessibility.Flags.allowA11yButtonOnLargeScreen;
import static android.view.accessibility.Flags.enableMagnificationNewSettingsPage;

import static com.android.hardware.input.Flags.enableKeyboardA11yConfirmationDialogs;
import static com.android.hardware.input.Flags.enableSelectToSpeakKeyGestures;
import static com.android.internal.accessibility.AccessibilityShortcutController.ACCESSIBILITY_HEARING_AIDS_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.BOUNCE_KEYS_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.COLOR_INVERSION_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.MAGNIFICATION_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.MAGNIFICATION_CONTROLLER_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.MOUSE_KEYS_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.SLOW_KEYS_COMPONENT_NAME;
import static com.android.internal.accessibility.AccessibilityShortcutController.STICKY_KEYS_COMPONENT_NAME;
import static com.android.internal.accessibility.common.ShortcutConstants.CHOOSER_PACKAGE_NAME;
import static com.android.internal.accessibility.common.ShortcutConstants.USER_SHORTCUT_TYPES;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.ALL;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.GESTURE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.HARDWARE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.KEY_GESTURE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.QUICK_ACCESS;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.QUICK_SETTINGS;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.SOFTWARE;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.TOP_ROW_KEY;
import static com.android.internal.accessibility.common.ShortcutConstants.UserShortcutType.TRIPLETAP;
import static com.android.internal.accessibility.dialog.AccessibilityButtonChooserActivity.EXTRA_TYPE_TO_CHOOSE;
import static com.android.internal.accessibility.util.AccessibilityStatsLogUtils.logAccessibilityShortcutActivated;
import static com.android.internal.accessibility.util.AccessibilityUtils.isUserSetupCompleted;
import static com.android.internal.util.FunctionalUtils.ignoreRemoteException;
import static com.android.internal.util.function.pooled.PooledLambda.obtainMessage;
import static com.android.server.accessibility.AccessibilityUserState.doesShortcutTargetsStringContain;
import static com.android.server.accessibility.Flags.enableConcurrentUiAutomation;
import static com.android.server.pm.UserManagerService.enforceCurrentUserIfVisibleBackgroundEnabled;
import static com.android.settingslib.RestrictedLockUtils.EnforcedAdmin;

import android.accessibilityservice.AccessibilityGestureEvent;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.AccessibilityShortcutInfo;
import android.accessibilityservice.IAccessibilityServiceClient;
import android.accessibilityservice.MagnificationConfig;
import android.accessibilityservice.TouchInteractionController;
import android.annotation.EnforcePermission;
import android.annotation.Hide;
import android.annotation.MainThread;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.PendingIntent;
import android.app.RemoteAction;
import android.app.admin.DevicePolicyManager;
import android.app.ecm.EnhancedConfirmationManager;
import android.appwidget.AppWidgetManagerInternal;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.DialogInterface.OnClickListener;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ParceledListSlice;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.graphics.Matrix;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Region;
import android.hardware.display.DisplayManager;
import android.hardware.fingerprint.IFingerprintService;
import android.hardware.input.InputManager;
import android.hardware.input.KeyGestureEvent;
import android.media.AudioManagerInternal;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.PermissionEnforcer;
import android.os.PowerManager;
import android.os.Process;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.ServiceManager;
import android.os.ShellCallback;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.provider.Settings.Secure.AccessibilityMagnificationCursorFollowingMode;
import android.provider.SettingsStringUtil.SettingStringHelper;
import android.safetycenter.SafetyCenterManager;
import android.security.advancedprotection.AdvancedProtectionFeature;
import android.security.advancedprotection.AdvancedProtectionManager;
import android.text.TextUtils;
import android.text.TextUtils.SimpleStringSplitter;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.IntArray;
import android.util.Log;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.util.SparseIntArray;
import android.view.Display;
import android.view.IWindow;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MagnificationSpec;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.ViewConfiguration;
import android.view.WindowInfo;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityInteractionClient;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowAttributes;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.accessibility.IAccessibilityInteractionConnection;
import android.view.accessibility.IAccessibilityInteractionConnectionCallback;
import android.view.accessibility.IAccessibilityManager;
import android.view.accessibility.IAccessibilityManagerClient;
import android.view.accessibility.IMagnificationConnection;
import android.view.accessibility.IUserInitializationCompleteCallback;
import android.view.inputmethod.EditorInfo;
import android.window.ScreenCaptureInternal;

import com.android.internal.R;
import com.android.internal.accessibility.AccessibilityShortcutController;
import com.android.internal.accessibility.AccessibilityShortcutController.ExtraDimFrameworkFeatureInfo;
import com.android.internal.accessibility.AccessibilityShortcutController.FrameworkFeatureInfo;
import com.android.internal.accessibility.AccessibilityShortcutController.LaunchableFrameworkFeatureInfo;
import com.android.internal.accessibility.common.KeyGestureEventConstants;
import com.android.internal.accessibility.common.MagnificationConstants;
import com.android.internal.accessibility.common.ShortcutChooserDialogConstants;
import com.android.internal.accessibility.common.ShortcutConstants;
import com.android.internal.accessibility.common.ShortcutConstants.FloatingMenuSize;
import com.android.internal.accessibility.dialog.AccessibilityButtonChooserActivity;
import com.android.internal.accessibility.dialog.AccessibilityShortcutChooserActivity;
import com.android.internal.accessibility.util.AccessibilityUtils;
import com.android.internal.accessibility.util.ShortcutUtils;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.content.PackageMonitor;
import com.android.internal.inputmethod.IAccessibilityInputMethodSession;
import com.android.internal.inputmethod.IRemoteAccessibilityInputConnection;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.DumpUtils;
import com.android.internal.util.IntPair;
import com.android.internal.util.Preconditions;
import com.android.modules.expresslog.Counter;
import com.android.server.AccessibilityManagerInternal;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.accessibility.magnification.MagnificationConnectionManager;
import com.android.server.accessibility.magnification.MagnificationController;
import com.android.server.accessibility.magnification.MagnificationProcessor;
import com.android.server.accessibility.magnification.MagnificationScaleProvider;
import com.android.server.inputmethod.InputMethodManagerInternal;
import com.android.server.pm.UserManagerInternal;
import com.android.server.statusbar.StatusBarManagerInternal;
import com.android.server.utils.Slogf;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.WindowManagerInternal;
import com.android.settingslib.RestrictedLockUtils;

import org.xmlpull.v1.XmlPullParserException;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * This class is instantiated by the system as a system level service and can be
 * accessed only by the system. The task of this service is to be a centralized
 * event dispatch for {@link AccessibilityEvent}s generated across all processes
 * on the device. Events are dispatched to {@link AccessibilityService}s.
 */
public class AccessibilityManagerService extends IAccessibilityManager.Stub
        implements AccessibilitySystemSupport,
        AccessibilityUserState.ServiceInfoChangeListener,
        AccessibilityWindowManager.AccessibilityEventSender,
        AccessibilitySecurityPolicy.AccessibilityUserManager,
        SystemActionPerformer.SystemActionsChangedListener,
        SystemActionPerformer.DisplayUpdateCallBack, ProxyManager.SystemSupport {
    private static final String LOG_TAG = AccessibilityManagerService.class.getSimpleName();

    private static final boolean DEBUG = AccessibilityLogUtil.isDebugEnabled(LOG_TAG);

    private static final String COLOR_CORRECTION_RESTORED_BROADCAST_ACTION =
            "com.android.settings.accessibility.ACTION_COLOR_CORRECTION_RESTORED";

    // TODO: This is arbitrary. When there is time implement this by watching
    //       when that accessibility services are bound.
    private static final int WAIT_FOR_USER_STATE_FULLY_INITIALIZED_MILLIS = 3000;

    // TODO: Restructure service initialization so services aren't connected before all of
    //       their capabilities are ready.
    private static final int WAIT_INPUT_FILTER_INSTALL_TIMEOUT_MS = 1000;

    private static final int WAIT_MAGNIFICATION_CONNECTION_TIMEOUT_MILLIS = 1000;

    // This postpones state changes events when a window doesn't exist with the expectation that
    // a race condition will resolve. It is determined by observing elapsed time of the
    // corresponding window added.
    //TODO(b/230810909) : Fix it with a better idea.
    private static final int POSTPONE_WINDOW_STATE_CHANGED_EVENT_TIMEOUT_MILLIS = 500;

    private static final String FUNCTION_REGISTER_UI_TEST_AUTOMATION_SERVICE =
        "registerUiTestAutomationService";

    private static final String GET_WINDOW_TOKEN = "getWindowToken";

    private static final String SET_PIP_ACTION_REPLACEMENT =
            "setPictureInPictureActionReplacingConnection";

    /**
     * An intent action to launch Hearing devices dialog.
     */
    @VisibleForTesting
    static final String ACTION_LAUNCH_HEARING_DEVICES_DIALOG =
            "com.android.systemui.action.LAUNCH_HEARING_DEVICES_DIALOG";

    /** An intent action to launch first time use dialog. */
    @VisibleForTesting
    static final String ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG =
            "com.android.systemui.action.LAUNCH_KEY_GESTURE_CONFIRM_DIALOG";

    @VisibleForTesting
    static final String ACTION_DISMISS_KEY_GESTURE_CONFIRM_DIALOG =
            "com.android.systemui.action.DISMISS_KEY_GESTURE_CONFIRM_DIALOG";

    @VisibleForTesting
    static final String ACTION_LAUNCH_ACCESSIBILITY_SHORTCUT_CHOOSER_DIALOG =
            "com.android.systemui.action.LAUNCH_ACCESSIBILITY_SHORTCUT_CHOOSER_DIALOG";

    private static final char COMPONENT_NAME_SEPARATOR = ':';

    private static final int OWN_PROCESS_ID = android.os.Process.myPid();

    public static final int INVALID_SERVICE_ID = -1;

    // Each service has an ID. Also provide one for magnification gesture handling.
    // This ID is also used for mouse event handling.
    public static final int MAGNIFICATION_GESTURE_HANDLER_ID = 0;

    private static int sIdCounter = MAGNIFICATION_GESTURE_HANDLER_ID + 1;
    /**
     * The counter metric id tracking how many times users add qs shortcut for a11y features.
     *
     * <p>Defined in frameworks/proto_logging/stats/express/catalog/accessibility.cfg.
     */
    static final String METRIC_ID_QS_SHORTCUT_ADD = "accessibility.value_qs_shortcut_add";

    /**
     * The counter metric id tracking how many times users remove qs shortcut for a11y features.
     *
     * <p>Defined in frameworks/proto_logging/stats/express/catalog/accessibility.cfg.
     */
    static final String METRIC_ID_QS_SHORTCUT_REMOVE = "accessibility.value_qs_shortcut_remove";


    private final Context mContext;

    private final Object mLock = new Object();

    private final SimpleStringSplitter mStringColonSplitter =
            new SimpleStringSplitter(COMPONENT_NAME_SEPARATOR);

    private final Rect mTempRect = new Rect();
    private final Rect mTempRect1 = new Rect();

    private final PackageManager mPackageManager;

    private final PowerManager mPowerManager;

    private final WindowManagerInternal mWindowManagerService;

    private final AccessibilitySecurityPolicy mSecurityPolicy;

    private final AccessibilityWindowManager mA11yWindowManager;

    private final AccessibilityDisplayListener mA11yDisplayListener;

    private final ActivityTaskManagerInternal mActivityTaskManagerService;

    private final MagnificationController mMagnificationController;
    private final MagnificationProcessor mMagnificationProcessor;

    private final Handler mMainHandler;

    // Lazily initialized - access through getSystemActionPerformer()
    private SystemActionPerformer mSystemActionPerformer;

    private AlertDialog mEnableTouchExplorationDialog;

    private final InputManager mInputManager;

    private AccessibilityInputFilter mInputFilter;

    private boolean mHasInputFilter;

    private boolean mInputFilterInstalled;

    private KeyEventDispatcher mKeyEventDispatcher;

    private SparseArray<MotionEventInjector> mMotionEventInjectors;

    private FingerprintGestureDispatcher mFingerprintGestureDispatcher;

    private final Set<ComponentName> mTempComponentNameSet = new HashSet<>();

    private final IntArray mTempIntArray = new IntArray(0);

    private final RemoteCallbackList<IAccessibilityManagerClient> mGlobalClients =
            new RemoteCallbackList<>();

    private PackageMonitor mPackageMonitor;
    private AdvancedProtectionManager mAdvancedProtectionManager;
    private DevicePolicyManager mDevicePolicyManager;

    @VisibleForTesting
    final SparseArray<AccessibilityUserState> mUserStates = new SparseArray<>();

    // Maps each user ID to its dedicated InteractionBridge instance to ensure isolated focus
    // resolution and interaction handling in concurrent multi-user UiAutomation scenarios.
    private final SparseArray<InteractionBridge> mInteractionBridges = new SparseArray<>();

    private final UiAutomationManager mUiAutomationManager =
            new UiAutomationManager(mLock, UserHandle.USER_ALL);
    private final ProxyManager mProxyManager;
    private final AccessibilityTraceManager mTraceManager;
    private final CaptioningManagerImpl mCaptioningManagerImpl;

    private final List<SendWindowStateChangedEventRunnable> mSendWindowStateChangedEventRunnables =
            new ArrayList<>();

    @VisibleForTesting
    final HashSet<IUserInitializationCompleteCallback>
            mUserInitializationCompleteCallbacks =
            new HashSet<IUserInitializationCompleteCallback>();

    @GuardedBy("mLock")
    @VisibleForTesting
    public @UserIdInt int mCurrentUserId = UserHandle.USER_SYSTEM;

    // TODO(b/255426725): temporary workaround to support visible background users for UiAutomation:
    // when the UiAutomation is set in a visible background user, mCurrentUserId points to that user
    // and mRealCurrentUserId points to the "real" current user; otherwise, mRealCurrentUserId
    // is set as UserHandle.USER_CURRENT.
    @GuardedBy("mLock")
    private @UserIdInt int mRealCurrentUserId = UserHandle.USER_CURRENT;

    // TODO(b/255426725): temporary workaround to support visible background users for UiAutomation
    // purposes - in the long term, the whole service should be refactored so it handles "visible"
    // users, not current user. Notice that because this is temporary, it's not trying to optimize
    // performance / utilization (for example, it's not using an IntArray)
    @GuardedBy("mLock")
    @Nullable // only set when device supports visible background users
    private final SparseBooleanArray mVisibleBgUserIds;

    /**
     * Local cache mapping display IDs to their assigned user IDs.
     * Caching avoids querying {@link UserManagerInternal#getUserAssignedToDisplay} while holding
     * {@link #mLock}, which risks lock inversion with {@code UserVisibilityMediator#mLock}.
     */
    @NonNull
    @GuardedBy("mLock")
    private final SparseIntArray mDisplayToAssignedUser = new SparseIntArray(0);

    //TODO: Remove this hack
    private boolean mInitialized;

    private Point mTempPoint = new Point();
    private boolean mIsAccessibilityButtonShown;
    private boolean mInputBound;
    IRemoteAccessibilityInputConnection mRemoteInputConnection;
    EditorInfo mEditorInfo;
    boolean mRestarting;
    boolean mInputSessionRequested;
    private SparseArray<SurfaceControl> mA11yOverlayLayers = new SparseArray<>();
    private ComponentName mTrustedAccessibilityServiceForTesting = null;

    private final FlashNotificationsController mFlashNotificationsController;
    private final HearingDevicePhoneCallNotificationController mHearingDeviceNotificationController;
    private final UserManagerInternal mUmi;

    private AccessibilityContentObserver mAccessibilityContentObserver;
    private List<BroadcastReceiver> mRegisteredBroadcaseReveivers = new ArrayList<>();

    @NonNull
    private AccessibilityUserState getCurrentUserStateLocked() {
        return getUserStateLocked(mCurrentUserId);
    }

    /**
     * Changes the magnification mode on the given display.
     *
     * @param displayId the logical display
     * @param magnificationMode the target magnification mode
     */
    public void changeMagnificationMode(int displayId, int magnificationMode) {
        synchronized (mLock) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                persistMagnificationModeSettingsLocked(magnificationMode);
            } else {
                final AccessibilityUserState userState = getCurrentUserStateLocked();
                final int currentMode = userState.getMagnificationModeLocked(displayId);
                if (magnificationMode != currentMode) {
                    userState.setMagnificationModeLocked(displayId, magnificationMode);
                    updateMagnificationModeChangeSettingsLocked(userState, displayId);
                }
            }
        }
    }

    private static final class LocalServiceImpl extends AccessibilityManagerInternal {
        @NonNull
        private final AccessibilityManagerService mService;

        LocalServiceImpl(@NonNull AccessibilityManagerService service) {
            mService = service;
        }

        @Override
        public void setImeSessionEnabled(SparseArray<IAccessibilityInputMethodSession> sessions,
                boolean enabled) {
            mService.scheduleSetImeSessionEnabled(sessions, enabled);
        }

        @Override
        public void unbindInput() {
            mService.scheduleUnbindInput();
        }

        @Override
        public void bindInput() {
            mService.scheduleBindInput();
        }

        @Override
        public void createImeSession(ArraySet<Integer> ignoreSet) {
            mService.scheduleCreateImeSession(ignoreSet);
        }

        @Override
        public void startInput(
                IRemoteAccessibilityInputConnection remoteAccessibilityInputConnection,
                EditorInfo editorInfo, boolean restarting) {
            mService.scheduleStartInput(remoteAccessibilityInputConnection, editorInfo, restarting);
        }

        @Override
        public boolean performSystemAction(int actionId) {
            return mService.getSystemActionPerformer().performSystemAction(actionId);
        }

        @Override
        public boolean isTouchExplorationEnabled(@UserIdInt int userId) {
            synchronized (mService.mLock) {
                return mService.getUserStateLocked(userId).isTouchExplorationEnabledLocked();
            }
        }

        @Override
        public Set<String> getPermittedAccessibilityServicePackages(
                @Nullable List<String> adminPermittedServices, int userId) {
            return mService.getPermittedAccessibilityServicePackages(adminPermittedServices,
                    userId);
        }

        @Override
        public AccessibilityFeatureRestrictedCounts getA11yFeatureRestrictedCounts(int userId) {
            return mService.getA11yFeatureRestrictedCounts(userId);
        }
    }

    public static final class Lifecycle extends SystemService {
        private final AccessibilityManagerService mService;

        public Lifecycle(Context context) {
            super(context);
            mService = new AccessibilityManagerService(context);
        }

        @VisibleForTesting
        public Lifecycle(Context context, AccessibilityManagerService service) {
            super(context);
            mService = service;
        }

        @Override
        public void onStart() {
            LocalServices.addService(AccessibilityManagerInternal.class,
                    new LocalServiceImpl(mService));
            publishBinderService(Context.ACCESSIBILITY_SERVICE, mService);
        }

        @Override
        public void onBootPhase(int phase) {
            mService.onBootPhase(phase);
        }

        @Override
        public void onUserStarting(@androidx.annotation.NonNull TargetUser user) {
            super.onUserStarting(user);
            if (Flags.managerLifecycleUserChange()) {
                mService.switchUser(user.getUserIdentifier());
            }
        }

        @Override
        public void onUserSwitching(@androidx.annotation.Nullable TargetUser from,
                @androidx.annotation.NonNull TargetUser to) {
            super.onUserSwitching(from, to);
            if (Flags.managerLifecycleUserChange()) {
                mService.switchUser(to.getUserIdentifier());
            }
        }
    }

    private InputManager.KeyGestureEventHandler mKeyGestureEventHandler =
            (event, focusedToken) -> AccessibilityManagerService.this.handleKeyGestureEvent(event);

    @VisibleForTesting
    AccessibilityManagerService(
            Context context,
            Handler handler,
            PackageManager packageManager,
            AccessibilitySecurityPolicy securityPolicy,
            SystemActionPerformer systemActionPerformer,
            AccessibilityWindowManager a11yWindowManager,
            AccessibilityDisplayListener.DisplayManagerWrapper displayManagerWrapper,
            MagnificationController magnificationController,
            @Nullable AccessibilityInputFilter inputFilter,
            ProxyManager proxyManager,
            PermissionEnforcer permissionEnforcer,
            HearingDevicePhoneCallNotificationController hearingDeviceNotificationController) {
        super(permissionEnforcer);
        mContext = context;
        mPowerManager =  (PowerManager) mContext.getSystemService(Context.POWER_SERVICE);
        mWindowManagerService = LocalServices.getService(WindowManagerInternal.class);
        mTraceManager = AccessibilityTraceManager.getInstance(
                mWindowManagerService.getAccessibilityController(), this, mLock);
        mMainHandler = handler;
        mActivityTaskManagerService = LocalServices.getService(ActivityTaskManagerInternal.class);
        mPackageManager = packageManager;
        mSecurityPolicy = securityPolicy;
        mSystemActionPerformer = systemActionPerformer;
        mA11yWindowManager = a11yWindowManager;
        mUmi = LocalServices.getService(UserManagerInternal.class);
        mA11yDisplayListener = new AccessibilityDisplayListener(displayManagerWrapper,
                new MainHandler(Looper.getMainLooper()));
        mMagnificationController = magnificationController;
        mMagnificationProcessor = new MagnificationProcessor(mMagnificationController);
        mCaptioningManagerImpl = new CaptioningManagerImpl(mContext);
        mProxyManager = proxyManager;
        if (inputFilter != null) {
            mInputFilter = inputFilter;
            mHasInputFilter = true;
        }
        mFlashNotificationsController = new FlashNotificationsController(mContext);
        // TODO(b/255426725): not used on tests
        mVisibleBgUserIds = null;
        mInputManager = context.getSystemService(InputManager.class);
        if (com.android.settingslib.flags.Flags.hearingDevicesInputRoutingControl()) {
            mHearingDeviceNotificationController = hearingDeviceNotificationController;
        } else {
            mHearingDeviceNotificationController = null;
        }

        init();
    }

    /**
     * Creates a new instance.
     *
     * @param context A {@link Context} instance.
     */
    public AccessibilityManagerService(Context context) {
        super(PermissionEnforcer.fromContext(context));
        mContext = context;
        mPowerManager = context.getSystemService(PowerManager.class);
        mWindowManagerService = LocalServices.getService(WindowManagerInternal.class);
        mTraceManager = AccessibilityTraceManager.getInstance(
                mWindowManagerService.getAccessibilityController(), this, mLock);
        mMainHandler = new MainHandler(mContext.getMainLooper());
        mActivityTaskManagerService = LocalServices.getService(ActivityTaskManagerInternal.class);
        mPackageManager = mContext.getPackageManager();
        final PolicyWarningUIController policyWarningUIController = new PolicyWarningUIController(
                mMainHandler, context,
                new PolicyWarningUIController.NotificationController(context));
        mSecurityPolicy = new AccessibilitySecurityPolicy(policyWarningUIController, mContext,
                this, LocalServices.getService(PackageManagerInternal.class));
        mA11yWindowManager = new AccessibilityWindowManager(mLock, mMainHandler,
                mWindowManagerService, this, mSecurityPolicy, this, mTraceManager);
        mUmi = LocalServices.getService(UserManagerInternal.class);
        mA11yDisplayListener = new AccessibilityDisplayListener(
                new AccessibilityDisplayListener.DisplayManagerWrapper(mContext), mMainHandler);
        mMagnificationController = new MagnificationController(
                this,
                mLock,
                mContext,
                new MagnificationScaleProvider(mContext),
                Executors.newSingleThreadExecutor(),
                mContext.getMainLooper()
        );
        mMagnificationProcessor = new MagnificationProcessor(mMagnificationController);
        mCaptioningManagerImpl = new CaptioningManagerImpl(mContext);
        mProxyManager = new ProxyManager(mLock, mA11yWindowManager, mContext, mMainHandler,
                this);
        mFlashNotificationsController = new FlashNotificationsController(mContext);
        mInputManager = context.getSystemService(InputManager.class);

        if (UserManager.isVisibleBackgroundUsersEnabled()) {
            mVisibleBgUserIds = new SparseBooleanArray();
        } else {
            mVisibleBgUserIds = null;
        }
        if (UserManager.isVisibleBackgroundUsersEnabled()
                || enableConcurrentUiAutomation()) {
            mUmi.addUserVisibilityListener((u, v) -> onUserVisibilityChanged(u, v));
        }
        if (com.android.settingslib.flags.Flags.hearingDevicesInputRoutingControl()) {
            mHearingDeviceNotificationController = new HearingDevicePhoneCallNotificationController(
                    context);
        } else {
            mHearingDeviceNotificationController = null;
        }

        init();
    }

    private void init() {
        mSecurityPolicy.setAccessibilityWindowManager(mA11yWindowManager);
        registerBroadcastReceivers();
        mAccessibilityContentObserver = new AccessibilityContentObserver(mMainHandler);
        mAccessibilityContentObserver.register(mContext.getContentResolver());

        List<Integer> supportedGestures = new ArrayList<>();
        supportedGestures.add(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_DISPLAY_COLOR_INVERSION);
        if (enableSelectToSpeakKeyGestures()) {
            supportedGestures.add(KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK);
        }
        supportedGestures.add(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MAGNIFICATION);
        supportedGestures.add(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER);
        supportedGestures.add(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_VOICE_ACCESS);
        supportedGestures.add(
                KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_TOP_ROW_ACCESSIBILITY_KEY);
        if (enableKeyboardA11yConfirmationDialogs()) {
            supportedGestures.add(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_BOUNCE_KEYS);
            supportedGestures.add(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MOUSE_KEYS);
            supportedGestures.add(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_STICKY_KEYS);
            supportedGestures.add(KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SLOW_KEYS);
        }
        if (!supportedGestures.isEmpty()) {
            mInputManager.registerKeyGestureEventHandler(supportedGestures,
                    mKeyGestureEventHandler);
        }
        if (com.android.settingslib.flags.Flags.hearingDevicesInputRoutingControl()) {
            if (mHearingDeviceNotificationController != null) {
                mHearingDeviceNotificationController.startListenForCallState();
            }
        }
        disableAccessibilityMenuToMigrateIfNeeded();
    }

    /** The test only method to clean up registered observers / listeners. */
    @VisibleForTesting
    void unregisterObservers() {
        // Unregister in the reverse order of the registration.
        if (com.android.settingslib.flags.Flags.hearingDevicesInputRoutingControl()) {
            if (mHearingDeviceNotificationController != null) {
                mHearingDeviceNotificationController.stopListenForCallState();
            }
        }
        mInputManager.unregisterKeyGestureEventHandler(mKeyGestureEventHandler);
        mAccessibilityContentObserver.unregister(mContext.getContentResolver());
        for (final BroadcastReceiver receiver : mRegisteredBroadcaseReveivers) {
            mContext.unregisterReceiver(receiver);
        }
        mPackageMonitor.unregister();
    }

    /**
     * Returns if the current thread is holding {@link #mLock}. Used for testing
     * deadlock bug fixes.
     *
     * <p><strong>Warning:</strong> this should not be used for production logic
     * because by the time you receive an answer it may no longer be valid.
     * </p>
     */
    @VisibleForTesting
    boolean unsafeIsLockHeld() {
        return Thread.holdsLock(mLock);
    }

    /**
     * Returns if the service is initialized.
     *
     * The service is considered initialized when the user switch happened.
     */
    private boolean isServiceInitializedLocked() {
        return mInitialized;
    }

    @Override
    @GuardedBy("mLock")
    public int getCurrentUserIdLocked() {
        return mCurrentUserId;
    }

    /**
     * Gets the current user ID in a thread-safe manner.
     */
    public int getCurrentUserId() {
        synchronized (mLock) {
            return getCurrentUserIdLocked();
        }
    }

    @GuardedBy("mLock")
    @Override
    public SparseBooleanArray getVisibleUserIdsLocked() {
        return mVisibleBgUserIds;
    }

    @GuardedBy("mLock")
    @Override
    public int getUserAssignedToDisplayLocked(int displayId) {
        if (!enableConcurrentUiAutomation()) {
            return mUmi.getUserAssignedToDisplay(displayId);
        }
        final int index = mDisplayToAssignedUser.indexOfKey(displayId);
        if (index >= 0) {
            return mDisplayToAssignedUser.valueAt(index);
        }
        // Because valid displays are populated into both mDisplaysList and mDisplayToAssignedUser
        // atomically when initialized or added, any cache miss here indicates an invalid or
        // untracked display. We safely return USER_NULL rather than querying mUmi under mLock,
        // which would risk lock inversion with UserVisibilityMediator#mLock.
        Slog.w(LOG_TAG, "No assigned user cached for display " + displayId
                + "; returning USER_NULL");
        return UserHandle.USER_NULL;
    }

    /**
     * Gets the user assigned to the given display.
     */
    public int getUserAssignedToDisplay(int displayId) {
        synchronized (mLock) {
            return getUserAssignedToDisplayLocked(displayId);
        }
    }

    @Override
    public boolean isAccessibilityButtonShown() {
        return mIsAccessibilityButtonShown;
    }

    private String getTargetNameFromKeyGestureType(int gestureType) {
        // Magnification uses the package name rather than a component name.
        if (gestureType == KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MAGNIFICATION) {
            return MAGNIFICATION_CONTROLLER_NAME;
        }
        if (gestureType == KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_DISPLAY_COLOR_INVERSION) {
            return COLOR_INVERSION_COMPONENT_NAME.flattenToString();
        }
        if (enableKeyboardA11yConfirmationDialogs()) {
            if (gestureType == KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_BOUNCE_KEYS) {
                return BOUNCE_KEYS_COMPONENT_NAME.flattenToString();
            } else if (gestureType == KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MOUSE_KEYS) {
                return MOUSE_KEYS_COMPONENT_NAME.flattenToString();
            } else if (gestureType == KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_STICKY_KEYS) {
                return STICKY_KEYS_COMPONENT_NAME.flattenToString();
            } else if (gestureType == KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SLOW_KEYS) {
                return SLOW_KEYS_COMPONENT_NAME.flattenToString();
            }
        }

        String feature = switch (gestureType) {
            case KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK ->
                    ShortcutUtils.getSelectToSpeakTargetName(mContext);
            case KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_VOICE_ACCESS ->
                    ShortcutUtils.getVoiceAccessTargetName(mContext);
            case KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER ->
                    ShortcutUtils.getScreenReaderTargetName(mContext);
            default -> "";
        };

        ComponentName componentName = TextUtils.isEmpty(feature)
                        ? null : ComponentName.unflattenFromString(feature);
        return componentName != null ? componentName.flattenToString() : feature;
    }

    @VisibleForTesting
    void handleKeyGestureEvent(KeyGestureEvent event) {
        final boolean complete =
                event.getAction() == KeyGestureEvent.ACTION_GESTURE_COMPLETE
                        && !event.isCancelled();
        final int gestureType = event.getKeyGestureType();
        if (!complete) {
            return;
        }

        final int displayId =
                event.getDisplayId() != INVALID_DISPLAY
                        ? event.getDisplayId()
                        : getLastNonProxyTopFocusedDisplayId();

        // Integrated Top Row Key Logic
        if (gestureType == KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_TOP_ROW_ACCESSIBILITY_KEY) {
            performAccessibilityShortcutInternal(displayId, TOP_ROW_KEY, /* targetName= */ null);
            return;
        }

        String targetName;
        switch (gestureType) {
            case KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_DISPLAY_COLOR_INVERSION:
                targetName = getTargetNameFromKeyGestureType(gestureType);
                break;
            case KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_BOUNCE_KEYS:
            case KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MOUSE_KEYS:
            case KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_STICKY_KEYS:
            case KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SLOW_KEYS:
                if (enableKeyboardA11yConfirmationDialogs()) {
                    targetName = getTargetNameFromKeyGestureType(gestureType);
                    break;
                } else {
                    return;
                }
            case KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_MAGNIFICATION:
                targetName = ShortcutUtils.getTargetFromKeyGestureEvent(mContext, event);
                break;
            case KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK:
            case KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_VOICE_ACCESS:
            case KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER:
                targetName = ShortcutUtils.getTargetFromKeyGestureEvent(mContext, event);
                if (targetName == null) {
                    return;
                }

                final ComponentName targetServiceComponent = TextUtils.isEmpty(targetName)
                        ? null : ComponentName.unflattenFromString(targetName);
                AccessibilityServiceInfo accessibilityServiceInfo;
                synchronized (mLock) {
                    AccessibilityUserState userState = getCurrentUserStateLocked();
                    accessibilityServiceInfo =
                            userState.getInstalledServiceInfoLocked(targetServiceComponent);
                }
                if (accessibilityServiceInfo == null) {
                    return;
                }

                // Skip warning check if target is preinstalled screen reader.
                if (gestureType == KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER
                        && isAccessibilityServicePreinstalled(accessibilityServiceInfo)) {
                    break;
                }

                // Skip enabling if a warning dialog is required for the feature.
                // TODO(b/377752960): Explore better options to instead show the warning dialog
                //  in this scenario.
                if (isAccessibilityServiceWarningRequired(accessibilityServiceInfo)) {
                    Slog.w(LOG_TAG,
                            "Accessibility warning is required before this service can be "
                                    + "activated automatically via KEY_GESTURE shortcut.");
                    return;
                }
                break;
            default:
                Slog.w(LOG_TAG, "Received a key gesture " + event
                        + " that was not registered by this handler");
                return;
        }

        int userId;
        synchronized (mLock) {
            userId = mCurrentUserId;
        }

        List<String> shortcutTargets = getAccessibilityShortcutTargets(
                KEY_GESTURE, userId);
        if (!shortcutTargets.contains(targetName)) {
            // For the key gesture types above, there is one and only one keyCode.
            int[] keyCodes = event.getKeycodes();
            if (keyCodes.length != 1) {
                Slog.w(
                        LOG_TAG,
                        "Can't continue launching the dialog, because there should be one"
                                + " and only one keyCode for the gesture type instead of "
                                + keyCodes.length);
                return;
            }
            // Launch a systemui dialog to confirm enabling the service and to activate the first
            // time.
            processKeyGestureConfirmDialog(
                    ACTION_LAUNCH_KEY_GESTURE_CONFIRM_DIALOG,
                    gestureType,
                    event.getModifierState(),
                    keyCodes[0],
                    targetName,
                    displayId);
            return;
        }

        performAccessibilityShortcutInternal(displayId, KEY_GESTURE, targetName);

        // The user is expected to trigger the screen reader shortcut a second time, while the
        // dialog is already visible, in order to hide the dialog and enable the screen reader.
        // Therefore, for the screen reader shortcut we need to send another broadcast to SysUI for
        // this subsequent trigger (even though the shortcut is already set up) which SysUI will use
        // to instead dismiss the dialog.
        if (gestureType == KeyGestureEvent.KEY_GESTURE_TYPE_TOGGLE_SCREEN_READER) {
            // For the key gesture types above, there is one and only one keyCode.
            int[] keyCodes = event.getKeycodes();
            if (keyCodes.length != 1) {
                Slog.w(
                        LOG_TAG,
                        "Can't continue launching the dialog, because there should be one"
                                + " and only one keyCode for the gesture type instead of "
                                + keyCodes.length);
                return;
            }

            processKeyGestureConfirmDialog(
                    ACTION_DISMISS_KEY_GESTURE_CONFIRM_DIALOG,
                    gestureType,
                    event.getModifierState(),
                    keyCodes[0],
                    targetName,
                    displayId);
        }
    }

    @Override
    public Pair<float[], MagnificationSpec> getWindowTransformationMatrixAndMagnificationSpec(
            int windowId) {
        WindowInfo windowInfo;
        synchronized (mLock) {
            windowInfo = mA11yWindowManager.findWindowInfoByIdLocked(windowId);
        }
        if (windowInfo != null) {
            final MagnificationSpec spec = new MagnificationSpec();
            spec.setTo(windowInfo.mMagnificationSpec);
            return new Pair<>(windowInfo.mTransformMatrix, spec);
        } else {
            // If the framework doesn't track windows, we fall back to get the pair of
            // transformation matrix and MagnificationSpe from the WindowManagerService's
            // WindowState.
            IBinder token;
            synchronized (mLock) {
                token = mA11yWindowManager.getWindowTokenForUserAndWindowIdLocked(mCurrentUserId,
                        windowId);
            }
            Pair<Matrix, MagnificationSpec> pair =
                    mWindowManagerService.getWindowTransformationMatrixAndMagnificationSpec(token);
            final float[] outTransformationMatrix = new float[9];
            final Matrix tmpMatrix = pair.first;
            final MagnificationSpec spec = pair.second;
            if (!spec.isNop()) {
                tmpMatrix.postScale(spec.scale, spec.scale);
                tmpMatrix.postTranslate(spec.offsetX, spec.offsetY);
            }
            tmpMatrix.getValues(outTransformationMatrix);

            return new Pair<>(outTransformationMatrix, pair.second);
        }
    }

    @Override
    @RequiresNoPermission
    public IAccessibilityManager.WindowTransformationSpec getWindowTransformationSpec(
            int windowId) {
        IAccessibilityManager.WindowTransformationSpec windowTransformationSpec =
                new IAccessibilityManager.WindowTransformationSpec();
        Pair<float[], MagnificationSpec> result =
                getWindowTransformationMatrixAndMagnificationSpec(windowId);
        windowTransformationSpec.transformationMatrix = result.first;
        windowTransformationSpec.magnificationSpec = result.second;
        return windowTransformationSpec;
    }

    @Override
    public void onServiceInfoChangedLocked(AccessibilityUserState userState) {
        mSecurityPolicy.onBoundServicesChangedLocked(userState.mUserId,
                userState.mBoundServices);
        scheduleNotifyClientsOfServicesStateChangeLocked(userState);
    }

    @Nullable
    public FingerprintGestureDispatcher getFingerprintGestureDispatcher() {
        return mFingerprintGestureDispatcher;
    }

    /**
     * Called by the {@link AccessibilityInputFilter} when the filter install state changes.
     */
    public void onInputFilterInstalled(boolean installed) {
        synchronized (mLock) {
            mInputFilterInstalled = installed;
            mLock.notifyAll();
        }
    }

    // Called by the system, which holds QUERY_ADVANCED_PROTECTION_MODE.
    @SuppressLint("AndroidFrameworkRequiresPermission")
    void onBootPhase(int phase) {
        if (phase == SystemService.PHASE_SYSTEM_SERVICES_READY) {
            if (mPackageManager.hasSystemFeature(PackageManager.FEATURE_APP_WIDGETS)) {
                mSecurityPolicy.setAppWidgetManager(
                        LocalServices.getService(AppWidgetManagerInternal.class));
            }
        }

        // SafetyCenterService is ready after this phase.
        if (phase == SystemService.PHASE_THIRD_PARTY_APPS_CAN_START) {
            setNonA11yToolNotificationToMatchSafetyCenter();
        }

        if (phase == SystemService.PHASE_BOOT_COMPLETED) {
            mDevicePolicyManager = mContext.getSystemService(DevicePolicyManager.class);
            boolean callbackRegistered = false;
            mAdvancedProtectionManager =
                    mContext.getSystemService(AdvancedProtectionManager.class);
            if (mAdvancedProtectionManager != null) {
                mAdvancedProtectionManager.registerAdvancedProtectionFeatureCallback(
                        new int[]{FEATURE_ID_RESTRICT_NON_TOOL_A11Y_SERVICES},
                        new HandlerExecutor(BackgroundThread.getHandler()),
                        this::handleAdvancedProtectionModeStateChanged);
                callbackRegistered = true;
            }

            if (!callbackRegistered) {
                final int currentUserId;
                synchronized (mLock) {
                    currentUserId = mCurrentUserId;
                }
                scheduleUpdatePermittedServices(currentUserId);
            }
        }

    }

    private void setNonA11yToolNotificationToMatchSafetyCenter() {
        final boolean sendNotification = !mContext.getSystemService(
                SafetyCenterManager.class).isSafetyCenterEnabled();
        synchronized (mLock) {
            mSecurityPolicy.setSendingNonA11yToolNotificationLocked(sendNotification);
        }
    }

    /**
     * Returns the lock object for any synchronized test blocks.
     * External classes should only use for testing.
     * @return lock object.
     */
    @VisibleForTesting
    Object getLock() {
        return mLock;
    }

    AccessibilityUserState getCurrentUserState() {
        synchronized (mLock) {
            return getCurrentUserStateLocked();
        }
    }

    private AccessibilityUserState getUserState(int userId) {
        synchronized (mLock) {
            return getUserStateLocked(userId);
        }
    }

    @NonNull
    @VisibleForTesting
    public AccessibilityUserState getUserStateLocked(int userId) {
        AccessibilityUserState state = mUserStates.get(userId);
        if (state == null) {
            state = new AccessibilityUserState(userId, mContext, this, mLock);
            mUserStates.put(userId, state);
        }
        return state;
    }

    boolean getBindInstantServiceAllowed(int userId) {
        synchronized (mLock) {
            final AccessibilityUserState userState = getUserStateLocked(userId);
            return userState.getBindInstantServiceAllowedLocked();
        }
    }

    void setBindInstantServiceAllowed(int userId, boolean allowed) {
        mContext.enforceCallingOrSelfPermission(
                MANAGE_BIND_INSTANT_SERVICE, "setBindInstantServiceAllowed");
        synchronized (mLock) {
            final AccessibilityUserState userState = getUserStateLocked(userId);
            if (allowed != userState.getBindInstantServiceAllowedLocked()) {
                userState.setBindInstantServiceAllowedLocked(allowed);
                onUserStateChangedLocked(userState);
            }
        }
    }

    private void onSomePackagesChangedLocked(
            @Nullable List<AccessibilityServiceInfo> parsedAccessibilityServiceInfos,
            @Nullable List<AccessibilityShortcutInfo> parsedAccessibilityShortcutInfos,
            @NonNull Set<ComponentName> validA11yTileServices) {
        final AccessibilityUserState userState = getCurrentUserStateLocked();
        // Reload the installed services since some services may have different attributes
        // or resolve info (does not support equals), etc. Remove them then to force reload.
        userState.mInstalledServicesMap.clear();
        if (readConfigurationForUserStateLocked(
                userState, parsedAccessibilityServiceInfos, parsedAccessibilityShortcutInfos,
                validA11yTileServices)) {
            onUserStateChangedLocked(userState);
        }
    }

    private void onPackageRemovedLocked(String packageName) {
        final AccessibilityUserState userState = getCurrentUserState();
        final Predicate<ComponentName> filter =
                component -> component != null && component.getPackageName().equals(
                        packageName);
        userState.mBindingServices.removeIf(filter);
        userState.mCrashedServices.removeIf(filter);
        final Iterator<ComponentName> it = userState.mEnabledServices.iterator();
        boolean anyServiceRemoved = false;
        while (it.hasNext()) {
            final ComponentName comp = it.next();
            final String compPkg = comp.getPackageName();
            if (compPkg.equals(packageName)) {
                it.remove();
                userState.mTouchExplorationGrantedServices.remove(comp);
                anyServiceRemoved = true;
            }
        }
        if (anyServiceRemoved) {
            // Update the enabled services setting.
            persistComponentNamesToSettingLocked(
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    userState.mEnabledServices, mCurrentUserId);
            // Update the touch exploration granted services setting.
            persistComponentNamesToSettingLocked(
                    Settings.Secure.TOUCH_EXPLORATION_GRANTED_ACCESSIBILITY_SERVICES,
                    userState.mTouchExplorationGrantedServices, mCurrentUserId);
            onUserStateChangedLocked(userState);
        }
    }

    /**
     * Handles a package or packages being force stopped.
     * Will disable any relevant services,
     * and remove any shortcut targets of continuous services,
     * denoted by {@link AccessibilityServiceInfo#FLAG_REQUEST_ACCESSIBILITY_BUTTON}.
     * If the result is {@code true},
     * then {@link AccessibilityManagerService#onUserStateChangedLocked(
     * AccessibilityUserState, boolean)} should be called afterwards.
     *
     * @param packages list of packages that have stopped.
     * @param userState user state to be read & modified.
     * @return {@code true} if the lists of enabled services or shortcuts were changed,
     * {@code false} otherwise.
     */
    @VisibleForTesting
    boolean onPackagesForceStoppedLocked(
            String[] packages, AccessibilityUserState userState) {
        final Set<String> packageSet = new HashSet<>(List.of(packages));
        final Set<ComponentName> continuousServices =
                userState.getInstalledServices().stream().filter(service ->
                        (service.flags & FLAG_REQUEST_ACCESSIBILITY_BUTTON)
                                == FLAG_REQUEST_ACCESSIBILITY_BUTTON
                ).map(AccessibilityServiceInfo::getComponentName).collect(Collectors.toSet());

        // Filter out continuous packages that are not from the array of stopped packages.
        continuousServices.removeIf(
                continuousName -> !packageSet.contains(continuousName.getPackageName()));

        boolean enabledServicesChanged = false;
        final Iterator<ComponentName> it = userState.mEnabledServices.iterator();
        while (it.hasNext()) {
            final ComponentName comp = it.next();
            final String compPkg = comp.getPackageName();
            if (packageSet.contains(compPkg)) {
                it.remove();
                userState.getBindingServicesLocked().remove(comp);
                userState.getCrashedServicesLocked().remove(comp);
                enabledServicesChanged = true;
            }
        }
        if (enabledServicesChanged) {
            persistComponentNamesToSettingLocked(
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    userState.mEnabledServices, userState.mUserId);
        }

            boolean shortcutTargetsChanged = false;
            // Remove any shortcut targets that match any stopped continuous services
            List<String> shortcutTargetsToRemove = userState.getShortcutTargetsLocked(ALL)
                    .stream()
                    .filter(target ->
                            continuousServices.contains(ComponentName.unflattenFromString(target)))
                    .toList();
            if (!shortcutTargetsToRemove.isEmpty()) {
                shortcutTargetsChanged = true;
                enableShortcutsForTargets(
                        /* enable= */ false,
                        ALL,
                        shortcutTargetsToRemove,
                        userState.mUserId
                );
            }

            return enabledServicesChanged || shortcutTargetsChanged;
    }

    @VisibleForTesting
    PackageMonitor getPackageMonitor() {
        return mPackageMonitor;
    }

    @VisibleForTesting
    void setPackageMonitor(PackageMonitor monitor) {
        mPackageMonitor = monitor;
    }

    @SuppressLint("MissingPermission")
    private void registerBroadcastReceivers() {
        // package changes
        mPackageMonitor = new ManagerPackageMonitor(this);
        // Use a dedicated thread because the default BackgroundThread used by PackageMonitor
        // is shared by other components and can get busy, causing a delay and eventual ANR when
        // responding to broadcasts sent to this PackageMonitor.
        HandlerThread packageMonitorThread = new HandlerThread(LOG_TAG + " PackageMonitor",
                Process.THREAD_PRIORITY_BACKGROUND);
        packageMonitorThread.start();
        final Looper packageMonitorLooper = packageMonitorThread.getLooper();
        mPackageMonitor.register(mContext, packageMonitorLooper,  UserHandle.ALL, true);

        // user change and unlock
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(Intent.ACTION_USER_SWITCHED);
        intentFilter.addAction(Intent.ACTION_USER_UNLOCKED);
        intentFilter.addAction(Intent.ACTION_USER_REMOVED);
        intentFilter.addAction(Intent.ACTION_SETTING_RESTORED);

        Handler receiverHandler = BackgroundThread.getHandler();
        final BroadcastReceiver broadcastReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_USER_BROADCAST_RECEIVER)) {
                    mTraceManager.logTrace(
                            LOG_TAG + ".BR.onReceive",
                            FLAGS_USER_BROADCAST_RECEIVER,
                            "context=" + context + ";intent=" + intent);
                }

                String action = intent.getAction();
                if (Intent.ACTION_USER_SWITCHED.equals(action)) {
                    if (!Flags.managerLifecycleUserChange()) {
                        switchUser(intent.getIntExtra(Intent.EXTRA_USER_HANDLE, 0));
                    }
                } else if (Intent.ACTION_USER_UNLOCKED.equals(action)) {
                    unlockUser(intent.getIntExtra(Intent.EXTRA_USER_HANDLE, 0));
                } else if (Intent.ACTION_USER_REMOVED.equals(action)) {
                    removeUser(intent.getIntExtra(Intent.EXTRA_USER_HANDLE, 0));
                } else if (Intent.ACTION_SETTING_RESTORED.equals(action)) {
                    final String which = intent.getStringExtra(Intent.EXTRA_SETTING_NAME);
                    if (which == null) {
                        return;
                    }
                    final String previousValue =
                            intent.getStringExtra(Intent.EXTRA_SETTING_PREVIOUS_VALUE);
                    final String newValue =
                            intent.getStringExtra(Intent.EXTRA_SETTING_NEW_VALUE);
                    final int restoredFromSdk =
                            intent.getIntExtra(Intent.EXTRA_SETTING_RESTORED_FROM_SDK_INT, 0);
                    final int userId = getSendingUserId();
                    switch (which) {
                        case Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES -> {
                            synchronized (mLock) {
                                restoreEnabledAccessibilityServicesLocked(
                                        previousValue, newValue, restoredFromSdk, userId);
                            }
                        }
                        case ACCESSIBILITY_DISPLAY_MAGNIFICATION_NAVBAR_ENABLED -> {
                            synchronized (mLock) {
                                restoreLegacyDisplayMagnificationNavBarIfNeededLocked(
                                        newValue, restoredFromSdk, userId);
                            }
                        }
                        // Currently in SUW, the user can't see gesture shortcut option as the
                        // navigation system is set to button navigation. We'll rely on the
                        // SettingsBackupAgent to restore the settings since we don't
                        // need to merge an empty gesture target.
                        // Note: This means we would miss triggering the color correction
                        // migration notification if the user only had the gesture shortcut enabled.
                        case Settings.Secure.ACCESSIBILITY_BUTTON_TARGETS,
                             Settings.Secure.ACCESSIBILITY_QS_TARGETS,
                             Settings.Secure.ACCESSIBILITY_SHORTCUT_TARGET_SERVICE ->
                                restoreShortcutTargets(newValue,
                                        ShortcutUtils.convertToType(which),
                                        restoredFromSdk, userId);
                    }
                }
            }
        };
        mContext.registerReceiverAsUser(broadcastReceiver, UserHandle.ALL, intentFilter, null,
                receiverHandler);
        mRegisteredBroadcaseReveivers.add(broadcastReceiver);

        final IntentFilter safetyCenterFilter = new IntentFilter();
        safetyCenterFilter.addAction(SafetyCenterManager.ACTION_SAFETY_CENTER_ENABLED_CHANGED);
        final BroadcastReceiver safetyCenterReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                setNonA11yToolNotificationToMatchSafetyCenter();
            }
        };
        mContext.registerReceiverAsUser(
                safetyCenterReceiver, UserHandle.ALL, safetyCenterFilter, null, mMainHandler,
                Context.RECEIVER_EXPORTED);
        mRegisteredBroadcaseReveivers.add(safetyCenterReceiver);

        final IntentFilter dpmFilter = new IntentFilter();
        dpmFilter.addAction(DevicePolicyManager.ACTION_DEVICE_POLICY_MANAGER_STATE_CHANGED);
        final BroadcastReceiver dpmReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                final int currentUserId;
                synchronized (mLock) {
                    currentUserId = mCurrentUserId;
                }
                scheduleUpdatePermittedServices(currentUserId);
            }
        };
        // This receiver is required to keep the mPermittedAccessibilityServices cache in sync
        // with all Device Policy changes. While mAdvancedProtectionManager callback handles
        // APM toggles, other admins (e.g. Enterprise) can also change permitted services,
        // which triggers this broadcast but not the APM callback.
        mContext.registerReceiverAsUser(
                dpmReceiver, UserHandle.ALL, dpmFilter, null, mMainHandler,
                Context.RECEIVER_EXPORTED);
        mRegisteredBroadcaseReveivers.add(dpmReceiver);
    }

    @Nullable
    private Set<String> getPermittedAccessibilityServices(int userId) {
        if (mDevicePolicyManager == null) {
            return null;
        }
        final List<String> permittedList = Binder.withCleanCallingIdentity(() ->
                mDevicePolicyManager.getPermittedAccessibilityServices(userId));
        return permittedList != null ? new HashSet<>(permittedList) : null;
    }

    private void scheduleUpdatePermittedServices(int userId) {
        BackgroundThread.getHandler().post(() -> {
            final Set<String> permittedServices = getPermittedAccessibilityServices(userId);
            mMainHandler.post(() -> {
                synchronized (mLock) {
                    final AccessibilityUserState userState = getUserStateLocked(userId);
                    userState.setPermittedAccessibilityServicesLocked(permittedServices);
                    if (userId == mCurrentUserId) {
                        onUserStateChangedLocked(userState);
                    }
                }
            });
        });
    }

    /**
     * These counts are logged by AdvancedProtectionService before APM is actually enabled.
     * At the time of logging any A11yServices that will be shut down are still enabled;
     * those services will be shut down when we receive the signal that APM is actually enabled.
     */
    @VisibleForTesting
    AccessibilityManagerInternal.AccessibilityFeatureRestrictedCounts
            getA11yFeatureRestrictedCounts(int userId) {
        final Set<String> currentPermittedSet = getPermittedAccessibilityServices(userId);
        final List<String> currentPermittedList = currentPermittedSet != null
                ? new ArrayList<>(currentPermittedSet) : null;

        synchronized (mLock) {
            final AccessibilityUserState userState = getUserStateLocked(userId);
            final Set<String> finalAllowedPackages;
            if (currentPermittedList != null) {
                finalAllowedPackages = getPermittedServicesLegacy(currentPermittedList, userId);
            } else {
                finalAllowedPackages = getPermittedServicesStrictApm(userId);
            }

            return new AccessibilityManagerInternal.AccessibilityFeatureRestrictedCounts(
                    getServicesDisabledByDevicePolicyCountLocked(userState, finalAllowedPackages),
                    getShortcutsDisabledByDevicePolicyCountLocked(userState, finalAllowedPackages));
        }
    }

    @GuardedBy("mLock")
    private int getServicesDisabledByDevicePolicyCountLocked(AccessibilityUserState userState,
            Set<String> finalAllowedPackages) {
        int count = 0;
        for (ComponentName component : userState.mEnabledServices) {
            if (!finalAllowedPackages.contains(component.getPackageName())) {
                count++;
            }
        }
        return count;
    }

    @GuardedBy("mLock")
    private int getShortcutsDisabledByDevicePolicyCountLocked(AccessibilityUserState userState,
            Set<String> finalAllowedPackages) {
        int count = 0;
        final Set<String> targets = userState.getShortcutTargetsLocked(ALL);
        for (String target : targets) {
            if (!userState.isAccessibilityFeaturePermittedLocked(target, finalAllowedPackages)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Handles changes to the Advanced Protection Mode (APM) state by applying
     * a global user restriction on non-tool accessibility services.
     */
    void handleAdvancedProtectionModeStateChanged(List<AdvancedProtectionFeature> features) {
        if (mDevicePolicyManager == null) {
            Slog.e(LOG_TAG, "DevicePolicyManager is not available when handling APM state change");
            // if this happen, we need to check the timing when registering the call back to APM
            return;
        }
        boolean apmOn = false;
        for (int i = 0; i < features.size(); i++) {
            AdvancedProtectionFeature feature = features.get(i);
            if (feature.getId() == FEATURE_ID_RESTRICT_NON_TOOL_A11Y_SERVICES) {
                apmOn = feature.isEnabled();
                break;
            }
        }

        if (apmOn) {
            mDevicePolicyManager.addUserRestrictionGlobally(ADVANCED_PROTECTION_SYSTEM_ENTITY,
                    UserManager.DISALLOW_NON_TOOL_ACCESSIBILITY_SERVICE);
            if (DEBUG) {
                Slog.v(LOG_TAG,
                        "Added user restriction: UserManager"
                                + ".DISALLOW_NON_TOOL_ACCESSIBILITY_SERVICE_GLOBALLY");
            }
        } else {
            mDevicePolicyManager.clearUserRestrictionGlobally(ADVANCED_PROTECTION_SYSTEM_ENTITY,
                    UserManager.DISALLOW_NON_TOOL_ACCESSIBILITY_SERVICE);
            if (DEBUG) {
                Slog.v(LOG_TAG,
                        "Cleared user restriction: UserManager"
                                + ".DISALLOW_NON_TOOL_ACCESSIBILITY_SERVICE_GLOBALLY");
            }
        }
        final int currentUserId;
        synchronized (mLock) {
            currentUserId = mCurrentUserId;
        }
        scheduleUpdatePermittedServices(currentUserId);
    }

    /**
     * Disables the component returned by
     * {@link AccessibilityUtils#getAccessibilityMenuComponentToMigrate} so that it does not appear
     * in Settings or other places that query for installed accessibility services.
     *
     * <p>
     * SettingsProvider is responsible for migrating users off of Menu-outside-system,
     * which it performs in its initialization before AccessibilityManagerService is started.
     * </p>
     */
    private void disableAccessibilityMenuToMigrateIfNeeded() {
        int userId;
        synchronized (mLock) {
            userId = mCurrentUserId;
        }
        final ComponentName menuToMigrate =
                AccessibilityUtils.getAccessibilityMenuComponentToMigrate(mPackageManager, userId);
        if (menuToMigrate != null) {
            // PackageManager#setComponentEnabledSetting disables the component for only the user
            // linked to PackageManager's context, but mPackageManager is linked to the system user,
            // so grab a new PackageManager for the current user to support secondary users.
            final PackageManager userPackageManager =
                    mContext.createContextAsUser(UserHandle.of(userId), /* flags = */ 0)
                            .getPackageManager();
            userPackageManager.setComponentEnabledSetting(
                    menuToMigrate,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
        }
    }

    // Called only during settings restore; currently supports only the main user
    // TODO: http://b/374830726
    private void restoreLegacyDisplayMagnificationNavBarIfNeededLocked(
            String newSetting, int restoreFromSdkInt, int userId) {
        if (restoreFromSdkInt >= Build.VERSION_CODES.R) {
            return;
        }

        boolean displayMagnificationNavBarEnabled;
        try {
            displayMagnificationNavBarEnabled = Integer.parseInt(newSetting) == 1;
        } catch (NumberFormatException e) {
            Slog.w(LOG_TAG, "number format is incorrect" + e);
            return;
        }

        final AccessibilityUserState userState = getUserStateLocked(userId);
        final Set<String> targetsFromSetting = new ArraySet<>();
        readColonDelimitedSettingToSet(Settings.Secure.ACCESSIBILITY_BUTTON_TARGETS,
                userState.mUserId, str -> str, targetsFromSetting);
        final boolean targetsContainMagnification = targetsFromSetting.contains(
                MAGNIFICATION_CONTROLLER_NAME);
        if (targetsContainMagnification == displayMagnificationNavBarEnabled) {
            return;
        }

        if (displayMagnificationNavBarEnabled) {
            targetsFromSetting.add(MAGNIFICATION_CONTROLLER_NAME);
        } else {
            targetsFromSetting.remove(MAGNIFICATION_CONTROLLER_NAME);
        }
        persistShortcutTargetToSettingLocked(SOFTWARE,
                userState.mUserId, targetsFromSetting);
        readAccessibilityShortcutTargetsLocked(userState, SOFTWARE);
        onUserStateChangedLocked(userState);
    }

    @Override
    @RequiresNoPermission
    public long addClient(IAccessibilityManagerClient callback, int userId) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".addClient", FLAGS_ACCESSIBILITY_MANAGER,
                    "callback=" + callback + ";userId=" + userId);
        }

        synchronized (mLock) {
            // We treat calls from a profile as if made by its parent as profiles
            // share the accessibility state of the parent. The call below
            // performs the current profile parent resolution.
            final int resolvedUserId = mSecurityPolicy
                    .resolveCallingUserIdEnforcingPermissionsLocked(userId);

            AccessibilityUserState userState = getUserStateLocked(resolvedUserId);
            // Support a process moving from the default device to a single virtual
            // device.
            final int deviceId = mProxyManager.getFirstDeviceIdForUidLocked(
                    Binder.getCallingUid());
            final boolean isProxyedClient = mProxyManager.isProxyedDeviceId(deviceId);
            Client client = new Client(callback, Binder.getCallingUid(), userState, deviceId);
            final int state;
            if (isProxyedClient) {
                state = mProxyManager.getStateLocked(deviceId, resolvedUserId);
            } else if (resolvedUserId == mCurrentUserId) {
                state = getClientStateLocked(userState);
            } else {
                // If this client is not for the current user we do not return a state since it is
                // not for the foreground user. We will send the state to the client on a user
                // switch.
                state = 0;
            }
            final boolean global;
            // If the client is from a process that runs across users (such as the system UI)
            // AND the client is requesting a global/current user target, we add it to the
            // global client list. Explicit per-user requests (e.g. for a specific background
            // user) are registered under that user's per-user client list, even if the caller
            // has cross-user permissions (such as Shell).
            final boolean isGlobalTarget = userId == UserHandle.USER_ALL
                    || userId == UserHandle.USER_CURRENT
                    || userId == UserHandle.USER_CURRENT_OR_SELF;
            if (mSecurityPolicy.isCallerInteractingAcrossUsers(userId)
                    && (!enableConcurrentUiAutomation() || isGlobalTarget)) {
                global = true;
                mGlobalClients.register(callback, client);
            } else {
                global = false;
                userState.mUserClients.register(callback, client);
            }
            if (DEBUG) {
                if (isProxyedClient) {
                    Slog.v(LOG_TAG,
                            "Added " + (global ? "global" : "user") + " client for proxy-ed pid: "
                                    + Binder.getCallingPid() + " for device id " + deviceId
                                    + " with package names " + Arrays.toString(
                                    client.mPackageNames));
                } else {
                    Slog.i(LOG_TAG, "Added " + (global ? "global" : "user") + " client for pid:"
                            + Binder.getCallingPid());
                }
            }
            return IntPair.of(state, client.mLastSentRelevantEventTypes);
        }
    }

    @Override
    @RequiresNoPermission
    public boolean removeClient(IAccessibilityManagerClient callback, int userId) {
        // TODO(b/190216606): Add tracing for removeClient when implementation is the same in master

        synchronized (mLock) {
            final int resolvedUserId = mSecurityPolicy
                    .resolveCallingUserIdEnforcingPermissionsLocked(userId);

            AccessibilityUserState userState = getUserStateLocked(resolvedUserId);
            if (mSecurityPolicy.isCallerInteractingAcrossUsers(userId)) {
                boolean unregistered = mGlobalClients.unregister(callback);
                if (DEBUG) {
                    Slog.i(LOG_TAG,
                            "Removed global client for pid:" + Binder.getCallingPid() + "state: "
                                    + unregistered);
                }
                return unregistered;
            } else {
                boolean unregistered = userState.mUserClients.unregister(callback);
                if (DEBUG) {
                    Slog.i(LOG_TAG, "Removed user client for pid:" + Binder.getCallingPid()
                            + " and userId:" + resolvedUserId + "state: " + unregistered);
                }
                return unregistered;
            }
        }
    }

    @Override
    @RequiresNoPermission
    public void sendAccessibilityEvent(AccessibilityEvent event, int userId) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".sendAccessibilityEvent", FLAGS_ACCESSIBILITY_MANAGER,
                    "event=" + event + ";userId=" + userId);
        }

        if (android.view.accessibility.Flags.batchAccessibilityEvents()) {
            sendAccessibilityEventsInternal(List.of(event), userId);
            return;
        }

        // LINT.IfChange(sendAccessibilityEvent_legacy)
        boolean dispatchEvent = false;
        int resolvedUserId;

        synchronized (mLock) {
            if (mA11yWindowManager.isEmbeddedHierarchyWindowsLocked(
                            event.getRealWindowId())) {
                int hostWindowId =
                        mA11yWindowManager.resolveParentWindowIdLocked(event.getRealWindowId());
                event.setEmbeddingHostWindowId(hostWindowId);
            }

            if (event.getRealWindowId()
                    == AccessibilityWindowInfo.PICTURE_IN_PICTURE_ACTION_REPLACER_WINDOW_ID) {
                // The replacer window isn't shown to services. Move its events into the pip.
                AccessibilityWindowInfo pip = mA11yWindowManager.getPictureInPictureWindowLocked();
                if (pip != null) {
                    int pipId = pip.getId();
                    event.setWindowId(pipId);
                }
            }

            // We treat calls from a profile as if made by its parent as profiles
            // share the accessibility state of the parent. The call below
            // performs the current profile parent resolution.
            resolvedUserId = mSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(userId);

            // Make sure the reported package is one the caller has access to.
            event.setPackageName(mSecurityPolicy.resolveValidReportedPackageLocked(
                    event.getPackageName(), UserHandle.getCallingAppId(), resolvedUserId,
                    getCallingPid()));

            // Dispatch events for the foreground user, or for a background user if concurrent
            // UiAutomation is enabled and active for that user.
            boolean shouldDispatch = (resolvedUserId == mCurrentUserId);
            if (!shouldDispatch && enableConcurrentUiAutomation()) {
                shouldDispatch = getUiAutomationManagerLocked(resolvedUserId)
                        .isUiAutomationRunningLocked();
                if (shouldDispatch && DEBUG) {
                    Slogf.d(LOG_TAG,
                            "sendAccessibilityEvent: dispatching for background user %d"
                                    + " with active UiAutomation",
                            resolvedUserId);
                }
            }

            if (shouldDispatch) {
                final boolean canDispatch =
                        mSecurityPolicy.canDispatchAccessibilityEventLocked(resolvedUserId, event);
                if (canDispatch) {
                    mA11yWindowManager.updateActiveAndAccessibilityFocusedWindowLocked(
                            resolvedUserId, event.getRealWindowId(), event.getSourceNodeId(),
                            event.getEventType(), event.getAction());
                    mSecurityPolicy.updateEventSourceLocked(event);
                    dispatchEvent = true;
                }
                if (resolvedUserId == mCurrentUserId) {
                    if (mHasInputFilter && mInputFilter != null) {
                        mMainHandler.sendMessage(obtainMessage(
                                AccessibilityManagerService::sendAccessibilityEventToInputFilter,
                                this, AccessibilityEvent.obtain(event)));
                    }
                }
            }
        }

        if (dispatchEvent) {
            // Make sure clients receiving this event will be able to get the
            // current state of the windows as the window manager may be delaying
            // the computation for performance reasons.
            boolean shouldComputeWindows = false;
            int displayId = event.getDisplayId();
            final int windowId = event.getRealWindowId();
            if (windowId != AccessibilityWindowInfo.UNDEFINED_WINDOW_ID
                    && displayId == INVALID_DISPLAY) {
                displayId = mA11yWindowManager.getDisplayIdByUserIdAndWindowId(
                        resolvedUserId, windowId);
                event.setDisplayId(displayId);
            }
            synchronized (mLock) {
                if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        && displayId != INVALID_DISPLAY
                        && mA11yWindowManager.isTrackingWindowsLocked(displayId)) {
                    shouldComputeWindows = true;
                }
            }
            if (shouldComputeWindows) {
                if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_WINDOW_MANAGER_INTERNAL)) {
                    mTraceManager.logTrace("WindowManagerInternal.computeWindowsForAccessibility",
                            FLAGS_WINDOW_MANAGER_INTERNAL, "display=" + displayId);
                }
                final WindowManagerInternal wm = LocalServices.getService(
                        WindowManagerInternal.class);
                wm.computeWindowsForAccessibility(displayId);
                // The App side sends a event to notify that the window visible or focused,
                // but the window information in framework is not updated yet, so we postpone it.
                if (postponeWindowStateEvent(event, resolvedUserId)) {
                    return;
                }
            }

            synchronized (mLock) {
                dispatchAccessibilityEventLocked(event, resolvedUserId);
            }
        }

        if (OWN_PROCESS_ID != Binder.getCallingPid()) {
            event.recycle();
        }
        // LINT.ThenChange(AccessibilityManagerService.java:sendAccessibilityEvent_batching)
    }

    /**
     * Sends a list of accessibility events.
     *
     * @param events The events to send.
     * @param userId The user ID.
     */
    @RequiresNoPermission
    public void sendAccessibilityEvents(
            ParceledListSlice<AccessibilityEvent> events, int userId) {
        if (events == null || events.getList() == null) {
            return;
        }
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(
                    LOG_TAG + ".sendAccessibilityEvents",
                    FLAGS_ACCESSIBILITY_MANAGER,
                    "eventsCount=" + events.getList().size() + ";userId=" + userId);
        }
        sendAccessibilityEventsInternal(events.getList(), userId);
    }

    /**
     * Sends a list of accessibility events.
     *
     * To optimize performance and reduce lock contention in system_server, this method
     * processes the events in a 3-phase pipeline (Lock -> Unlock -> Lock):
     *
     * 1. **Phase 1 (Locked):** Sequentially processes all events, performs security checks,
     *    resolves user/package, and prepares the dispatch state under a single lock acquisition.
     * 2. **Phase 2 (Unlocked):** Releases the lock to perform potentially slow Window Manager
     *    computations (outside the lock to prevent deadlocks) and handles event postponement.
     * 3. **Phase 3 (Locked):** Re-acquires the lock to safely dispatch all prepared events.
     *
     * @param events The events to send.
     * @param userId The user ID.
     */
    // LINT.IfChange(sendAccessibilityEvent_batching)
    private void sendAccessibilityEventsInternal(List<AccessibilityEvent> events, int userId) {
        int size = events.size();
        List<AccessibilityEvent> dispatchEvents = new ArrayList<>(size);

        // Phase 1: Locked preparation (security checks and state updates)
        ArraySet<Integer> displaysTrackingWindows;
        final int resolvedUserId;
        synchronized (mLock) {
            // We treat calls from a profile as if made by its parent as profiles
            // share the accessibility state of the parent. The call below
            // performs the current profile parent resolution.
            resolvedUserId = mSecurityPolicy.resolveCallingUserIdEnforcingPermissionsLocked(userId);

            displaysTrackingWindows = mA11yWindowManager.getDisplaysTrackingWindowsLocked();

            for (int i = 0; i < size; i++) {
                AccessibilityEvent event = events.get(i);
                if (event == null) {
                    continue;
                }

                if (mA11yWindowManager.isEmbeddedHierarchyWindowsLocked(
                                event.getRealWindowId())) {
                    int hostWindowId =
                            mA11yWindowManager.resolveParentWindowIdLocked(event.getRealWindowId());
                    event.setEmbeddingHostWindowId(hostWindowId);
                }

                if (event.getRealWindowId()
                        == AccessibilityWindowInfo.PICTURE_IN_PICTURE_ACTION_REPLACER_WINDOW_ID) {
                    // The replacer window isn't shown to services. Move its events into the pip.
                    AccessibilityWindowInfo pip =
                            mA11yWindowManager.getPictureInPictureWindowLocked();
                    if (pip != null) {
                        int pipId = pip.getId();
                        event.setWindowId(pipId);
                    }
                }

                // Make sure the reported package is one the caller has access to.
                event.setPackageName(mSecurityPolicy.resolveValidReportedPackageLocked(
                        event.getPackageName(), UserHandle.getCallingAppId(), resolvedUserId,
                        getCallingPid()));

                boolean dispatchEvent = false;

                // Dispatch events for the foreground user, or for a background user if concurrent
                // UiAutomation is enabled and active for that user.
                boolean shouldDispatch = (resolvedUserId == mCurrentUserId);
                if (!shouldDispatch && enableConcurrentUiAutomation()) {
                    shouldDispatch = getUiAutomationManagerLocked(resolvedUserId)
                            .isUiAutomationRunningLocked();
                    if (shouldDispatch && DEBUG) {
                        Slogf.d(LOG_TAG,
                                "sendAccessibilityEventsInternal: "
                                        + "dispatching for background user %d"
                                        + " with active UiAutomation",
                                resolvedUserId);
                    }
                }

                if (shouldDispatch) {
                    if (mSecurityPolicy.canDispatchAccessibilityEventLocked(
                            resolvedUserId, event)) {
                        mA11yWindowManager.updateActiveAndAccessibilityFocusedWindowLocked(
                                resolvedUserId, event.getRealWindowId(), event.getSourceNodeId(),
                                event.getEventType(), event.getAction());
                        mSecurityPolicy.updateEventSourceLocked(event);
                        dispatchEvent = true;
                    }
                    if (resolvedUserId == mCurrentUserId) {
                        if (mHasInputFilter && mInputFilter != null) {
                            mMainHandler.sendMessage(obtainMessage(
                                    AccessibilityManagerService
                                            ::sendAccessibilityEventToInputFilter,
                                    this, new AccessibilityEvent(event)));
                        }
                    }
                }

                if (dispatchEvent) {
                    dispatchEvents.add(event);
                }
            }
        }

        // Phase 2: Unlocked processing (Window Manager calls)
        final SparseIntArray windowIdToDisplayId = new SparseIntArray();
        for (int i = 0; i < dispatchEvents.size(); i++) {
            final AccessibilityEvent event = dispatchEvents.get(i);
            int displayId = event.getDisplayId();
            final int windowId = event.getRealWindowId();

            if (windowId != AccessibilityWindowInfo.UNDEFINED_WINDOW_ID
                    && displayId == INVALID_DISPLAY) {
                int index = windowIdToDisplayId.indexOfKey(windowId);
                if (index >= 0) {
                    displayId = windowIdToDisplayId.valueAt(index);
                } else {
                    displayId = mA11yWindowManager.getDisplayIdByUserIdAndWindowId(
                            resolvedUserId, windowId);
                    windowIdToDisplayId.put(windowId, displayId);
                }
                event.setDisplayId(displayId);
            }

            if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    && displayId != INVALID_DISPLAY
                    && displaysTrackingWindows.contains(displayId)) {
                if (mTraceManager.isA11yTracingEnabledForTypes(
                        FLAGS_WINDOW_MANAGER_INTERNAL)) {
                    mTraceManager.logTrace(
                            "WindowManagerInternal.computeWindowsForAccessibility",
                            FLAGS_WINDOW_MANAGER_INTERNAL,
                            "display=" + displayId);
                }
                final WindowManagerInternal wm = LocalServices.getService(
                        WindowManagerInternal.class);

                wm.computeWindowsForAccessibility(displayId);

                if (postponeWindowStateEvent(event, resolvedUserId)) {
                    dispatchEvents.remove(i);
                    i--;
                }
            }
        }

        // Phase 3: Locked dispatch
        synchronized (mLock) {
            for (int i = 0; i < dispatchEvents.size(); i++) {
                dispatchAccessibilityEventLocked(dispatchEvents.get(i), resolvedUserId);
            }
        }
    }
    // LINT.ThenChange(AccessibilityManagerService.java:sendAccessibilityEvent_legacy)

    @GuardedBy("mLock")
    private void dispatchAccessibilityEventLocked(AccessibilityEvent event, @UserIdInt int userId) {
        if (mProxyManager.isProxyedDisplay(event.getDisplayId())) {
            mProxyManager.sendAccessibilityEventLocked(event);
        } else {
            notifyAccessibilityServicesDelayedLocked(event, false, userId);
            notifyAccessibilityServicesDelayedLocked(event, true, userId);
        }
        getUiAutomationManagerLocked(userId).sendAccessibilityEventLocked(event);
    }

    private void sendAccessibilityEventToInputFilter(AccessibilityEvent event) {
        synchronized (mLock) {
            if (mHasInputFilter && mInputFilter != null) {
                mInputFilter.notifyAccessibilityEvent(event);
            }
        }
        event.recycle();
    }

    /**
     * This is the implementation of AccessibilityManager system API.
     * System UI calls into this method through AccessibilityManager system API to register a
     * system action.
     */
    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public void registerSystemAction(RemoteAction action, int actionId) {
        registerSystemAction_enforcePermission();
        enforceCurrentUserIfVisibleBackgroundEnabled();
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".registerSystemAction",
                    FLAGS_ACCESSIBILITY_MANAGER, "action=" + action + ";actionId=" + actionId);
        }
        getSystemActionPerformer().registerSystemAction(actionId, action);
    }

    /**
     * This is the implementation of AccessibilityManager system API.
     * System UI calls into this method through AccessibilityManager system API to unregister a
     * system action.
     */
    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public void unregisterSystemAction(int actionId) {
        unregisterSystemAction_enforcePermission();
        enforceCurrentUserIfVisibleBackgroundEnabled();
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".unregisterSystemAction",
                    FLAGS_ACCESSIBILITY_MANAGER, "actionId=" + actionId);
        }

        getSystemActionPerformer().unregisterSystemAction(actionId);
    }

    private SystemActionPerformer getSystemActionPerformer() {
        if (mSystemActionPerformer == null) {
            mSystemActionPerformer =
                    new SystemActionPerformer(mContext, mWindowManagerService, null, this, this);
        }
        return mSystemActionPerformer;
    }

    @Override
    @RequiresNoPermission
    public ParceledListSlice<AccessibilityServiceInfo> getInstalledAccessibilityServiceList(
            int userId) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".getInstalledAccessibilityServiceList",
                    FLAGS_ACCESSIBILITY_MANAGER, "userId=" + userId);
        }

        final int resolvedUserId;
        final List<AccessibilityServiceInfo> serviceInfos;
        synchronized (mLock) {
            final int deviceId = mProxyManager.getFirstDeviceIdForUidLocked(
                    Binder.getCallingUid());
            if (mProxyManager.isProxyedDeviceId(deviceId)) {
                return new ParceledListSlice<>(
                        mProxyManager.getInstalledAndEnabledServiceInfosLocked(
                                AccessibilityServiceInfo.FEEDBACK_ALL_MASK, deviceId));
            }
            // We treat calls from a profile as if made by its parent as profiles
            // share the accessibility state of the parent. The call below
            // performs the current profile parent resolution.
            resolvedUserId = mSecurityPolicy
                    .resolveCallingUserIdEnforcingPermissionsLocked(userId);
            serviceInfos = new ArrayList<>(
                    getUserStateLocked(resolvedUserId).getInstalledServices());
        }

        if (Binder.getCallingPid() == OWN_PROCESS_ID) {
            return new ParceledListSlice<>(serviceInfos);
        }
        final PackageManagerInternal pm = LocalServices.getService(
                PackageManagerInternal.class);
        final int callingUid = Binder.getCallingUid();
        for (int i = serviceInfos.size() - 1; i >= 0; i--) {
            final AccessibilityServiceInfo serviceInfo = serviceInfos.get(i);
            if (pm.filterAppAccess(serviceInfo.getComponentName().getPackageName(), callingUid,
                    resolvedUserId)) {
                serviceInfos.remove(i);
            }
        }
        return new ParceledListSlice<>(serviceInfos);
    }

    @Override
    @RequiresNoPermission
    public List<AccessibilityServiceInfo> getEnabledAccessibilityServiceList(int feedbackType,
            int userId) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".getEnabledAccessibilityServiceList",
                    FLAGS_ACCESSIBILITY_MANAGER,
                    "feedbackType=" + feedbackType + ";userId=" + userId);
        }

        synchronized (mLock) {
            final int deviceId = mProxyManager.getFirstDeviceIdForUidLocked(
                    Binder.getCallingUid());
            if (mProxyManager.isProxyedDeviceId(deviceId)) {
                return mProxyManager.getInstalledAndEnabledServiceInfosLocked(feedbackType,
                        deviceId);
            }
            // We treat calls from a profile as if made by its parent as profiles
            // share the accessibility state of the parent. The call below
            // performs the current profile parent resolution.
            final int resolvedUserId = mSecurityPolicy
                    .resolveCallingUserIdEnforcingPermissionsLocked(userId);

            // The automation service can suppress other services.
            final AccessibilityUserState userState = getUserStateLocked(resolvedUserId);
            if (getUiAutomationManagerLocked(resolvedUserId)
                    .suppressingAccessibilityServicesLocked()) {
                return Collections.emptyList();
            }

            final List<AccessibilityServiceConnection> services = userState.mBoundServices;
            final int serviceCount = services.size();
            final List<AccessibilityServiceInfo> result = new ArrayList<>(serviceCount);
            for (int i = 0; i < serviceCount; ++i) {
                final AccessibilityServiceConnection service = services.get(i);
                if ((service.mFeedbackType & feedbackType) != 0
                        || feedbackType == AccessibilityServiceInfo.FEEDBACK_ALL_MASK) {
                    result.add(service.getServiceInfo());
                }
            }
            return result;
        }
    }

    @Override
    @RequiresNoPermission
    public void interrupt(int userId) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".interrupt",
                    FLAGS_ACCESSIBILITY_MANAGER, "userId=" + userId);
        }

        List<IAccessibilityServiceClient> interfacesToInterrupt;
        synchronized (mLock) {
            // We treat calls from a profile as if made by its parent as profiles
            // share the accessibility state of the parent. The call below
            // performs the current profile parent resolution.
            final int resolvedUserId = mSecurityPolicy
                    .resolveCallingUserIdEnforcingPermissionsLocked(userId);
            // This method does nothing for a background user.
            if (resolvedUserId != mCurrentUserId) {
                return;
            }

            final int deviceId = mProxyManager.getFirstDeviceIdForUidLocked(
                    Binder.getCallingUid());
            if (mProxyManager.isProxyedDeviceId(deviceId)) {
                interfacesToInterrupt = new ArrayList<>();
                mProxyManager.addServiceInterfacesLocked(interfacesToInterrupt, deviceId);
            } else {
                List<AccessibilityServiceConnection> services =
                        getUserStateLocked(resolvedUserId).mBoundServices;
                interfacesToInterrupt = new ArrayList<>(services.size());
                for (int i = 0; i < services.size(); i++) {
                    AccessibilityServiceConnection service = services.get(i);
                    IBinder a11yServiceBinder = service.mClientBinder;
                    IAccessibilityServiceClient a11yServiceInterface = service.mClient;
                    if ((a11yServiceBinder != null) && (a11yServiceInterface != null)) {
                        interfacesToInterrupt.add(a11yServiceInterface);
                    }
                }
            }
        }
        for (int i = 0, count = interfacesToInterrupt.size(); i < count; i++) {
            try {
                if (mTraceManager.isA11yTracingEnabledForTypes(
                        FLAGS_ACCESSIBILITY_SERVICE_CLIENT)) {
                    mTraceManager.logTrace(LOG_TAG + ".IAccessibilityServiceClient.onInterrupt",
                            FLAGS_ACCESSIBILITY_SERVICE_CLIENT);
                }
                interfacesToInterrupt.get(i).onInterrupt();
            } catch (RemoteException re) {
                Slog.e(LOG_TAG, "Error sending interrupt request to "
                        + interfacesToInterrupt.get(i), re);
            }
        }
    }

    @Override
    @RequiresNoPermission
    public int addAccessibilityInteractionConnection(IWindow windowToken, IBinder leashToken,
            IAccessibilityInteractionConnection connection, String packageName,
            int userId) throws RemoteException {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".addAccessibilityInteractionConnection",
                    FLAGS_ACCESSIBILITY_MANAGER,
                    "windowToken=" + windowToken + "leashToken=" + leashToken + ";connection="
                            + connection + "; packageName=" + packageName + ";userId=" + userId);
        }

        return mA11yWindowManager.addAccessibilityInteractionConnection(
                windowToken, leashToken, connection, packageName, userId);
    }

    @Override
    @RequiresNoPermission
    public void removeAccessibilityInteractionConnection(IWindow window) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".removeAccessibilityInteractionConnection",
                    FLAGS_ACCESSIBILITY_MANAGER, "window=" + window);
        }
        mA11yWindowManager.removeAccessibilityInteractionConnection(window);
    }

    @Override
    @EnforcePermission(MODIFY_ACCESSIBILITY_DATA)
    public void setPictureInPictureActionReplacingConnection(
            IAccessibilityInteractionConnection connection) throws RemoteException {
        setPictureInPictureActionReplacingConnection_enforcePermission();
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".setPictureInPictureActionReplacingConnection",
                    FLAGS_ACCESSIBILITY_MANAGER, "connection=" + connection);
        }
        final int userId;
        synchronized (mLock) {
            userId = mCurrentUserId;
        }
        mA11yWindowManager.setPictureInPictureActionReplacingConnection(userId, connection);
    }

    @Override
    @EnforcePermission(RETRIEVE_WINDOW_CONTENT)
    public void registerUiTestAutomationService(IBinder owner,
            IAccessibilityServiceClient serviceClient,
            AccessibilityServiceInfo accessibilityServiceInfo,
            int userId,
            int flags) {
        registerUiTestAutomationService_enforcePermission();
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".registerUiTestAutomationService",
                    FLAGS_ACCESSIBILITY_MANAGER,
                    "owner=" + owner + ";serviceClient=" + serviceClient
                    + ";accessibilityServiceInfo=" + accessibilityServiceInfo + ";flags=" + flags);
        }

        synchronized (mLock) {
            if (!enableConcurrentUiAutomation()) {
                changeCurrentUserForTestAutomationIfNeededLocked(userId);
            }
            getUiAutomationManagerLocked(userId)
                    .registerUiTestAutomationServiceLocked(owner, serviceClient,
                    mContext, accessibilityServiceInfo, sIdCounter++, mMainHandler,
                    mSecurityPolicy, this, getTraceManager(), mWindowManagerService,
                    getSystemActionPerformer(), mA11yWindowManager, flags);
            final AccessibilityUserState userState = enableConcurrentUiAutomation()
                    ? getUserStateLocked(userId)
                    : getCurrentUserStateLocked();
            onUserStateChangedLocked(userState);
        }
    }

    @Override
    @RequiresNoPermission
    public void unregisterUiTestAutomationService(IAccessibilityServiceClient serviceClient) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".unregisterUiTestAutomationService",
                    FLAGS_ACCESSIBILITY_MANAGER, "serviceClient=" + serviceClient);
        }
        synchronized (mLock) {
            // Find the UiAutomationManager that owns the serviceClient. We cannot rely on
            // getCallingUserId() because a privileged caller (e.g., Shell) might be
            // unregistering a service that was registered for another user.
            UiAutomationManager uiAutomationManager = null;
            int targetUserId = UserHandle.USER_NULL;
            for (int i = 0; i < mUserStates.size(); i++) {
                AccessibilityUserState userState = mUserStates.valueAt(i);
                if (userState.mUiAutomationManager.ownsServiceClient(serviceClient)) {
                    uiAutomationManager = userState.mUiAutomationManager;
                    targetUserId = userState.mUserId;
                    break;
                }
            }
            if (uiAutomationManager == null) {
                targetUserId = UserHandle.getCallingUserId();
                uiAutomationManager = getUiAutomationManagerLocked(targetUserId);
            }
            uiAutomationManager.unregisterUiTestAutomationServiceLocked(serviceClient);

            if (!enableConcurrentUiAutomation()) {
                restoreCurrentUserAfterTestAutomationIfNeededLocked();
            }
        }
    }

    // TODO(b/433826890): remove the workaround
    // TODO(b/255426725): temporary workaround to support visible background users for UiAutomation
    @GuardedBy("mLock")
    private void changeCurrentUserForTestAutomationIfNeededLocked(@UserIdInt int userId) {
        if (mVisibleBgUserIds == null) {
            Slogf.d(LOG_TAG, "changeCurrentUserForTestAutomationIfNeededLocked(%d): ignoring "
                    + "because device doesn't support visible background users", userId);
            return;
        }
        if (!mVisibleBgUserIds.get(userId)) {
            Slogf.wtf(LOG_TAG, "changeCurrentUserForTestAutomationIfNeededLocked(): cannot change "
                    + "current user to %d as it's not visible (mVisibleUsers=%s)",
                    userId, mVisibleBgUserIds);
            return;
        }
        if (mCurrentUserId == userId) {
            Slogf.d(LOG_TAG, "changeCurrentUserForTestAutomationIfNeededLocked(): NOT changing "
                    + "current user for test automation purposes as it is already %d",
                    mCurrentUserId);
            return;
        }
        Slogf.i(LOG_TAG, "changeCurrentUserForTestAutomationIfNeededLocked(): changing current user"
                + " from %d to %d for test automation purposes", mCurrentUserId, userId);
        mRealCurrentUserId = mCurrentUserId;
        switchUser(userId);
    }

    // TODO(b/433826890): remove the workaround
    // TODO(b/255426725): temporary workaround to support visible background users for UiAutomation
    @GuardedBy("mLock")
    private void restoreCurrentUserAfterTestAutomationIfNeededLocked() {
        if (mVisibleBgUserIds == null) {
            Slogf.d(LOG_TAG, "restoreCurrentUserForTestAutomationIfNeededLocked(): ignoring "
                    + "because device doesn't support visible background users");
            return;
        }
        if (mRealCurrentUserId == UserHandle.USER_CURRENT) {
            Slogf.d(LOG_TAG, "restoreCurrentUserForTestAutomationIfNeededLocked(): ignoring "
                    + "because mRealCurrentUserId is already USER_CURRENT");
            return;
        }
        Slogf.i(LOG_TAG, "restoreCurrentUserForTestAutomationIfNeededLocked(): restoring current "
                + "user to %d after using %d for test automation purposes",
                mRealCurrentUserId, mCurrentUserId);
        int currentUserId = mRealCurrentUserId;
        mRealCurrentUserId = UserHandle.USER_CURRENT;
        switchUser(currentUserId);
    }

    @Override
    @EnforcePermission(RETRIEVE_WINDOW_CONTENT)
    public IBinder getWindowToken(int windowId, int userId) {
        getWindowToken_enforcePermission();
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".getWindowToken",
                    FLAGS_ACCESSIBILITY_MANAGER, "windowId=" + windowId + ";userId=" + userId);
        }

        synchronized (mLock) {
            // We treat calls from a profile as if made by its parent as profiles
            // share the accessibility state of the parent. The call below
            // performs the current profile parent resolution.
            final int resolvedUserId = mSecurityPolicy
                    .resolveCallingUserIdEnforcingPermissionsLocked(userId);
            if (resolvedUserId != mCurrentUserId) {
                return null;
            }
            final AccessibilityWindowInfo accessibilityWindowInfo = mA11yWindowManager
                    .findA11yWindowInfoByIdLocked(resolvedUserId, windowId);
            if (accessibilityWindowInfo == null) {
                return null;
            }
            // We use AccessibilityWindowInfo#getId instead of windowId. When the windowId comes
            // from an embedded hierarchy, the system can't find correct window token because
            // embedded hierarchy doesn't have windowInfo. Calling
            // AccessibilityWindowManager#findA11yWindowInfoByIdLocked can look for its parent's
            // windowInfo, so it is safer to use AccessibilityWindowInfo#getId
            // to get window token to find real window.
            return mA11yWindowManager.getWindowTokenForUserAndWindowIdLocked(userId,
                    accessibilityWindowInfo.getId());
        }
    }

    /**
     * Invoked remotely over AIDL by SysUi when the accessibility button within the system's
     * navigation area has been clicked, or a gesture shortcut input has been performed.
     *
     * @param displayId The logical display id.
     * @param targetName The flattened {@link ComponentName} string or the class name of a system
     *        class implementing a supported accessibility feature, or {@code null} if there's no
     *        specified target.
     */
    @Override
    @EnforcePermission(STATUS_BAR_SERVICE)
    public void notifyAccessibilityButtonClicked(int displayId, String targetName) {
        notifyAccessibilityButtonClicked_enforcePermission();
        int currentUserId;
        synchronized (mLock) {
            currentUserId = mCurrentUserId;
        }
        enforceCurrentUserIfVisibleBackgroundEnabled();
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".notifyAccessibilityButtonClicked",
                    FLAGS_ACCESSIBILITY_MANAGER,
                    "displayId=" + displayId + ";targetName=" + targetName);
        }

        if (targetName == null) {
            synchronized (mLock) {
                final AccessibilityUserState userState = getCurrentUserStateLocked();
                targetName = userState.getTargetAssignedToAccessibilityButton();
            }
        }
        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::performAccessibilityShortcutInternal, this,
                displayId, getShortcutTypeForGenericShortcutCalls(currentUserId), targetName));
    }

    /**
     * AIDL-exposed method to show the dialog
     * for choosing the target for the gesture or button shortcuts.
     * The shortcut is determined by the current navigation mode.
     *
     * @param displayId The id for the display to show the dialog on.
     */
    @Override
    @EnforcePermission(STATUS_BAR_SERVICE)
    public void notifyAccessibilityButtonLongClicked(int displayId) {
        notifyAccessibilityButtonLongClicked_enforcePermission();
        int userId;
        synchronized (mLock) {
            userId = mCurrentUserId;
        }
        showAccessibilityTargetsSelection(displayId,
                getShortcutTypeForGenericShortcutCalls(userId), userId);
    }

    /**
     * Invoked remotely over AIDL by SysUi when the visibility of the accessibility
     * button within the system's navigation area has changed.
     *
     * @param shown {@code true} if the accessibility button is shown to the
     *                  user, {@code false} otherwise
     */
    @Override
    @EnforcePermission(STATUS_BAR_SERVICE)
    public void notifyAccessibilityButtonVisibilityChanged(boolean shown) {
        notifyAccessibilityButtonVisibilityChanged_enforcePermission();
        enforceCurrentUserIfVisibleBackgroundEnabled();
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".notifyAccessibilityButtonVisibilityChanged",
                    FLAGS_ACCESSIBILITY_MANAGER, "shown=" + shown);
        }

        synchronized (mLock) {
            notifyAccessibilityButtonVisibilityChangedLocked(shown);
        }
    }

    @Override
    @EnforcePermission(allOf = { STATUS_BAR_SERVICE, MANAGE_ACCESSIBILITY })
    public void notifyQuickSettingsTilesChanged(
            @UserIdInt int userId, @NonNull List<ComponentName> tileComponentNames) {
        notifyQuickSettingsTilesChanged_enforcePermission();

        final Set<ComponentName> newTileComponentNames = new ArraySet<>(tileComponentNames);
        final Set<ComponentName> addedTiles;
        final Set<ComponentName> removedTiles;
        final Map<ComponentName, AccessibilityServiceInfo> tileServiceToA11yServiceInfo;
        final Map<ComponentName, ComponentName> a11yFeatureToTileService;

        // update in-memory copy of QS_TILES in AccessibilityManager
        synchronized (mLock) {
            Slog.d(LOG_TAG,
                    "notifyQuickSettingsTilesChanged userId: " + userId + ", tileComponentNames: "
                            + tileComponentNames + ", userInitializationCompleted? "
                            + isServiceInitializedLocked());

            AccessibilityUserState userState = getUserStateLocked(userId);

            tileServiceToA11yServiceInfo = userState.getTileServiceToA11yServiceInfoMapLocked();
            a11yFeatureToTileService = userState.getA11yFeatureToTileService();

            ArraySet<ComponentName> currentTiles = userState.getA11yQsTilesInQsPanel();
            // Find newly added tiles
            addedTiles = newTileComponentNames
                    .stream()
                    .filter(tileComponentName -> !currentTiles.contains(tileComponentName))
                    .collect(Collectors.toSet());
            // Find newly removed tiles
            removedTiles = currentTiles
                    .stream()
                    .filter(tileComponentName -> !newTileComponentNames.contains(tileComponentName))
                    .collect(Collectors.toSet());

            if (addedTiles.isEmpty() && removedTiles.isEmpty()) {
                return;
            }

            userState.updateA11yTilesInQsPanelLocked(newTileComponentNames);
        }

        List<String> a11yFeaturesToEnable = new ArrayList<>();
        List<String> a11yFeaturesToRemove = new ArrayList<>();
        // Find the framework features to configure the qs shortcut on/off
        for (Map.Entry<ComponentName, ComponentName> frameworkFeatureWithTile :
                ShortcutConstants.A11Y_FEATURE_TO_FRAMEWORK_TILE.entrySet()) {
            String a11yFeature = frameworkFeatureWithTile.getKey().flattenToString();
            ComponentName tile = frameworkFeatureWithTile.getValue();
            if (addedTiles.contains(tile)) {
                a11yFeaturesToEnable.add(a11yFeature);
            } else if (removedTiles.contains(tile)) {
                a11yFeaturesToRemove.add(a11yFeature);
            }
        }
        // Find the accessibility service/activity to configure the qs shortcut on/off
        for (Map.Entry<ComponentName, ComponentName> a11yFeatureWithTileService :
                a11yFeatureToTileService.entrySet()) {
            String a11yFeature = a11yFeatureWithTileService.getKey().flattenToString();
            ComponentName tileService = a11yFeatureWithTileService.getValue();
            if (addedTiles.contains(tileService)) {
                AccessibilityServiceInfo serviceInfo = tileServiceToA11yServiceInfo.getOrDefault(
                        tileService, null);
                if (serviceInfo != null && isAccessibilityServiceWarningRequired(serviceInfo)) {
                    // TODO(b/314850435): show full device control warning if needed after
                    // SysUI QS Panel can update live
                    // The user attempts to add QS shortcut in QS Panel, but we don't actually
                    // turn on the shortcut due to lack of full device control permission
                    logMetricForQsShortcutConfiguration(/* enable= */ true, /* numOfFeatures= */ 1);
                    continue;
                }
                a11yFeaturesToEnable.add(a11yFeature);
            } else if (removedTiles.contains(tileService)) {
                a11yFeaturesToRemove.add(a11yFeature);
            }
        }
        // Turn on/off a11y qs shortcut for the a11y features based on the change in QS Panel
        if (!a11yFeaturesToEnable.isEmpty()) {
            enableShortcutForTargets(/* enable= */ true, QUICK_SETTINGS,
                    a11yFeaturesToEnable, userId);
        }

        if (!a11yFeaturesToRemove.isEmpty()) {
            enableShortcutForTargets(/* enable= */ false, QUICK_SETTINGS,
                    a11yFeaturesToRemove, userId);
        }
    }

    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public void enableMagnificationAndZoomIn(int displayId) {
        enableMagnificationAndZoomIn_enforcePermission();

        BackgroundThread.getHandler()
                .post(
                        () -> {
                            if (!waitForInputFilterInstalled()) {
                                Slog.w(
                                        LOG_TAG,
                                        "Cannot enableMagnificationAndZoomIn because the "
                                                + "AccessibilityInputFilter is not installed.");
                                return;
                            }

                            if (!waitForMagnificationConnection()) {
                                Slog.w(
                                        LOG_TAG,
                                        "Cannot enableMagnificationAndZoomIn because the "
                                                + "MagnificationConnection is not established.");
                                return;
                            }

                            getMagnificationController()
                                    .zoomInMagnification(
                                            displayId, getMagnificationMode(displayId));
                        });
    }

    @Override
    @EnforcePermission(android.Manifest.permission.STATUS_BAR_SERVICE)
    public void setMagnificationGestureExclusionBounds(@NonNull IBinder token, int displayId,
            @Nullable Rect bounds,
            @AccessibilityManager.MagnificationGestureExclusionType int type) {
        // Implement token-based multi-client region merging in a follow-up CL.
        // For now, we only pass the bounds to the controller, replacing any existing ones.
        setMagnificationGestureExclusionBounds_enforcePermission();
        if (!Flags.enableMagnificationSkipTripleTapOnKeyguard()) {
            return;
        }

        if (type == AccessibilityManager.MAGNIFICATION_GESTURE_EXCLUSION_TYPE_UNKNOWN) {
            throw new IllegalArgumentException("Unsupported exclusion type: " + type);
        }

        synchronized (mLock) {
            if (getMagnificationController() != null) {
                getMagnificationController().setMagnificationGestureExclusionBounds(
                        displayId, type, bounds);
            }
        }
    }


    /**
     * Called when a gesture is detected on a display by the framework.
     *
     * @param gestureEvent the detail of the gesture.
     * @return true if the event is handled.
     */
    public boolean onGesture(AccessibilityGestureEvent gestureEvent) {
        synchronized (mLock) {
            boolean handled = notifyGestureLocked(gestureEvent, false);
            if (!handled) {
                handled = notifyGestureLocked(gestureEvent, true);
            }
            return handled;
        }
    }

    /** Send a motion event to the services. */
    public boolean sendMotionEventToListeningServices(MotionEvent event) {
        boolean result;
        event = MotionEvent.obtain(event);
        if (DEBUG) {
            Slog.d(LOG_TAG, "Sending event to service: " + event);
        }
        result = scheduleNotifyMotionEvent(event);
        return result;
    }

    /**
     * Notifies services that the touch state on a given display has changed.
     */
    public boolean onTouchStateChanged(int displayId, int state) {
            if (DEBUG) {
                Slog.d(LOG_TAG, "Notifying touch state:"
                        + TouchInteractionController.stateToString(state));
            }
        return scheduleNotifyTouchState(displayId, state);
    }

    /**
     * Called when the system action list is changed.
     */
    @Override
    public void onSystemActionsChanged() {
        synchronized (mLock) {
            AccessibilityUserState state = getCurrentUserStateLocked();
            notifySystemActionsChangedLocked(state);
        }
    }

    @Override
    // TODO(b/276459590): Remove when this is resolved at the virtual device/input level.
    public void moveNonProxyTopFocusedDisplayToTopIfNeeded() {
        mA11yWindowManager.moveNonProxyTopFocusedDisplayToTopIfNeeded();
    }

    @Override
    // TODO(b/276459590): Remove when this is resolved at the virtual device/input level.
    public int getLastNonProxyTopFocusedDisplayId() {
        return mA11yWindowManager.getLastNonProxyTopFocusedDisplayId();
    }

    public int getTopFocusedDisplayId() {
        return mA11yWindowManager.getTopFocusedDisplayId();
    }

    @VisibleForTesting
    void notifySystemActionsChangedLocked(AccessibilityUserState userState) {
        for (int i = userState.mBoundServices.size() - 1; i >= 0; i--) {
            AccessibilityServiceConnection service = userState.mBoundServices.get(i);
            service.notifySystemActionsChangedLocked();
        }
    }

    @VisibleForTesting
    public boolean notifyKeyEvent(KeyEvent event, int policyFlags) {
        synchronized (mLock) {
            List<AccessibilityServiceConnection> boundServices =
                    getCurrentUserStateLocked().mBoundServices;
            if (boundServices.isEmpty()) {
                return false;
            }
            return getKeyEventDispatcher().notifyKeyEventLocked(event, policyFlags, boundServices);
        }
    }

    /**
     * Called by the MagnificationController when the state of display
     * magnification changes.
     *
     * <p>
     * It can notify window magnification change if the service supports controlling all the
     * magnification mode.
     * </p>
     *
     * @param displayId The logical display id
     * @param region The magnification region.
     *               If the config mode is
     *               {@link MagnificationConfig#MAGNIFICATION_MODE_FULLSCREEN},
     *               it is the region of the screen currently active for magnification.
     *               the returned region will be empty if the magnification is not active
     *               (e.g. scale is 1. And the magnification is active if magnification
     *               gestures are enabled or if a service is running that can control
     *               magnification.
     *               If the config mode is
     *               {@link MagnificationConfig#MAGNIFICATION_MODE_WINDOW},
     *               it is the region of screen projected on the magnification window.
     *               The region will be empty if magnification is not activated.
     * @param config The magnification config. That has magnification mode, the new scale and the
     *              new screen-relative center position
     */
    public void notifyMagnificationChanged(int displayId, @NonNull Region region,
            @NonNull MagnificationConfig config) {
        synchronized (mLock) {
            notifyClearAccessibilityCacheLocked();
            notifyMagnificationChangedLocked(displayId, region, config);
        }
    }

    /**
     * Called by AccessibilityInputFilter when it creates or destroys the motionEventInjector.
     * Not using a getter because the AccessibilityInputFilter isn't thread-safe
     *
     * @param motionEventInjectors The array of motionEventInjectors. May be null.
     *
     */
    void setMotionEventInjectors(SparseArray<MotionEventInjector> motionEventInjectors) {
        synchronized (mLock) {
            mMotionEventInjectors = motionEventInjectors;
            // We may be waiting on this object being set
            mLock.notifyAll();
        }
    }

    @Override
    public @Nullable MotionEventInjector getMotionEventInjectorForDisplayLocked(int displayId) {
        final long endMillis = SystemClock.uptimeMillis() + WAIT_INPUT_FILTER_INSTALL_TIMEOUT_MS;
        MotionEventInjector motionEventInjector = null;
        while ((mMotionEventInjectors == null) && (SystemClock.uptimeMillis() < endMillis)) {
            try {
                mLock.wait(endMillis - SystemClock.uptimeMillis());
            } catch (InterruptedException ie) {
                /* ignore */
            }
        }
        if (mMotionEventInjectors == null) {
            Slog.e(LOG_TAG, "MotionEventInjector installation timed out");
        } else {
            motionEventInjector = mMotionEventInjectors.get(displayId);
        }
        return motionEventInjector;
    }

    /**
     * Gets a point within the accessibility focused node where we can send down
     * and up events to perform a click.
     *
     * @param outPoint The click point to populate.
     * @return Whether accessibility a click point was found and set.
     */
    // TODO: (multi-display) Make sure this works for multiple displays.
    public boolean getAccessibilityFocusClickPointInScreen(Point outPoint, @UserIdInt int userId) {
        final int targetUserId = enableConcurrentUiAutomation() ? userId : getCurrentUserId();
        if (targetUserId == UserHandle.USER_NULL) {
            return false;
        }
        return getInteractionBridge(targetUserId)
                .getAccessibilityFocusClickPointInScreenNotLocked(outPoint);
    }

    /**
     * Perform an accessibility action on the view that currently has accessibility focus.
     * Has no effect if no item has accessibility focus, if the item with accessibility
     * focus does not expose the specified action, or if the action fails.
     *
     * @param action The action to perform.
     * @param userId The user id.
     * @return {@code true} if the action was performed. {@code false} if it was not.
     */
    public boolean performActionOnAccessibilityFocusedItem(
            AccessibilityNodeInfo.AccessibilityAction action, @UserIdInt int userId) {
        final int targetUserId = enableConcurrentUiAutomation() ? userId : getCurrentUserId();
        if (targetUserId == UserHandle.USER_NULL) {
            return false;
        }
        return getInteractionBridge(targetUserId)
                .performActionOnAccessibilityFocusedItemNotLocked(action);
    }

    /**
     * Returns true if accessibility focus is confined to the active window for a specific user.
     * @param userId The user id.
     * @return {@code true} if focus is confined to active window.
     */
    public boolean accessibilityFocusOnlyInActiveWindow(@UserIdInt int userId) {
        final int targetUserId = enableConcurrentUiAutomation() ? userId : getCurrentUserId();
        if (targetUserId == UserHandle.USER_NULL) {
            return false;
        }
        synchronized (mLock) {
            return mA11yWindowManager.accessibilityFocusOnlyInActiveWindowLocked(targetUserId);
        }
    }

    /**
     * Gets the bounds of a window.
     *
     * @param outBounds The output to which to write the bounds.
     */
    boolean getWindowBounds(int windowId, Rect outBounds) {
        IBinder token;
        synchronized (mLock) {
            token = getWindowToken(windowId, mCurrentUserId);
        }
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_WINDOW_MANAGER_INTERNAL)) {
            mTraceManager.logTrace("WindowManagerInternal.getWindowFrame",
                    FLAGS_WINDOW_MANAGER_INTERNAL, "token=" + token + ";outBounds=" + outBounds);
        }
        mWindowManagerService.getWindowFrame(token, outBounds);
        if (!outBounds.isEmpty()) {
            return true;
        }
        return false;
    }

    /**
     * Gets the active window ID for the given user.
     */
    public int getActiveWindowId(@UserIdInt int userId) {
        final int targetUserId = enableConcurrentUiAutomation() ? userId : getCurrentUserId();
        if (targetUserId == UserHandle.USER_NULL) {
            return AccessibilityWindowInfo.UNDEFINED_WINDOW_ID;
        }
        return mA11yWindowManager.getActiveWindowId(targetUserId);
    }

    /**
     * Triggers when touch interaction starts on a specific display.
     * @param displayId The display id.
     */
    public void onTouchInteractionStart(int displayId) {
        mA11yWindowManager.onTouchInteractionStart(displayId);
    }

    /**
     * Triggers when touch interaction ends on a specific display.
     * @param displayId The display id.
     */
    public void onTouchInteractionEnd(int displayId) {
        mA11yWindowManager.onTouchInteractionEnd(displayId);
    }

    @VisibleForTesting
    void switchUser(int userId) {
        mMagnificationController.updateUserIdIfNeeded(userId);
        List<AccessibilityServiceInfo> parsedAccessibilityServiceInfos;
        List<AccessibilityShortcutInfo> parsedAccessibilityShortcutInfos;
        Slog.d(LOG_TAG, "switchUser, userId to switch: " + userId);
        synchronized (mLock) {
            if (Flags.managerLifecycleUserChange()) {
                userId = mSecurityPolicy.resolveProfileParentLocked(userId);
            }
            if (mCurrentUserId == userId && mInitialized) {
                Slog.w(LOG_TAG, TextUtils.formatSimple(
                        "userId: %d is already initialized", userId));
                return;
            }
        }

        // parse outside of a lock, but after verifying userId
        parsedAccessibilityServiceInfos = parseAccessibilityServiceInfos(userId);
        parsedAccessibilityShortcutInfos = parseAccessibilityShortcutInfos(userId);
        final Set<String> permittedServices = getPermittedAccessibilityServices(userId);
        Set<ComponentName> validA11yTileServices = AccessibilityTileUtils.getValidA11yTileServices(
                mContext,
                LocalServices.getService(PackageManagerInternal.class),
                parsedAccessibilityServiceInfos,
                parsedAccessibilityShortcutInfos,
                userId
        );

        final List<IUserInitializationCompleteCallback> initializationCompleteCallbacks;
        final int currentUserId;

        synchronized (mLock) {
            // Disconnect from services for the old user.
            AccessibilityUserState oldUserState = getCurrentUserStateLocked();
            oldUserState.onSwitchToAnotherUserLocked();

            // Disable the local managers for the old user.
            if (oldUserState.mUserClients.getRegisteredCallbackCount() > 0) {
                mMainHandler.sendMessage(obtainMessage(
                        AccessibilityManagerService::sendStateToClients,
                        this, 0, oldUserState.mUserId));
            }

            // The user changed.
            mCurrentUserId = userId;
            AccessibilityUserState userState = getCurrentUserStateLocked();
            userState.setPermittedAccessibilityServicesLocked(permittedServices);

            cleanUpRequireShortcutServicesFromSettingsLocked(
                    userState, parsedAccessibilityServiceInfos);

            readConfigurationForUserStateLocked(userState,
                    parsedAccessibilityServiceInfos, parsedAccessibilityShortcutInfos,
                    validA11yTileServices);
            mSecurityPolicy.onSwitchUserLocked(mCurrentUserId, userState.mEnabledServices);
            // Even if reading did not yield change, we have to update
            // the state since the context in which the current user
            // state was used has changed since it was inactive.
            onUserStateChangedLocked(userState);
            // It's better to have this migration in SettingsProvider. Unfortunately,
            // SettingsProvider migrated database in a very early stage which A11yManagerService
            // haven't finished or started the initialization. We cannot get enough information from
            // A11yManagerService to execute these migrations in SettingsProvider. Passing 0 for
            // restoreFromSdkInt to have this migration check execute every time, because we did not
            // find out a way to detect the device finished the OTA and switch the user.
            migrateAccessibilityButtonSettingsIfNecessaryLocked(userState, null,
                    /* restoreFromSdkInt = */0);
            // Package components are disabled per user, so secondary users also need their migrated
            // Accessibility Menu component disabled.
            disableAccessibilityMenuToMigrateIfNeeded();

            // As an initialization step, update the shortcuts for the current user.
            updateShortcutsForCurrentNavigationMode();

            initializationCompleteCallbacks = new ArrayList<>(mUserInitializationCompleteCallbacks);
            currentUserId = mCurrentUserId;
        }

        for (IUserInitializationCompleteCallback callback : initializationCompleteCallbacks) {
            try {
                callback.onUserInitializationComplete(currentUserId);
            } catch (RemoteException re) {
                Slog.e(LOG_TAG,
                        "Error while dispatching userInitializationComplete callback: ",
                        re);
            }
        }
    }

    private void unlockUser(int userId) {
        synchronized (mLock) {
            int parentUserId = mSecurityPolicy.resolveProfileParentLocked(userId);
            if (parentUserId == mCurrentUserId) {
                AccessibilityUserState userState = getUserStateLocked(mCurrentUserId);
                onUserStateChangedLocked(userState);
            }
        }
    }

    private void removeUser(int userId) {
        final InteractionBridge bridge;
        synchronized (mLock) {
            mUserStates.remove(userId);
            bridge = mInteractionBridges.removeReturnOld(userId);
        }
        if (bridge != null) {
            bridge.clear();
        }
        getMagnificationController().onUserRemoved(userId);
    }

    // Called only during settings restore; currently supports only the main user
    // TODO: http://b/374830726
    void restoreEnabledAccessibilityServicesLocked(
            String oldSetting, String newSetting, int restoreFromSdkInt, int userId) {
        readComponentNamesFromStringLocked(oldSetting, mTempComponentNameSet, false);
        readComponentNamesFromStringLocked(newSetting, mTempComponentNameSet, true);

        AccessibilityUserState userState = getUserStateLocked(userId);
        userState.mEnabledServices.clear();
        userState.mEnabledServices.addAll(mTempComponentNameSet);
        persistComponentNamesToSettingLocked(
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                userState.mEnabledServices,
                userState.mUserId);
        onUserStateChangedLocked(userState);
        migrateAccessibilityButtonSettingsIfNecessaryLocked(userState, null, restoreFromSdkInt);
    }

    /**
     * User could configure accessibility shortcut during the SUW before restoring user data.
     * Merges the current value and the new value to make sure we don't lost the setting the user's
     * preferences of accessibility shortcut updated in SUW are not lost.
     *
     * <P>
     * Throws an exception if used with {@code TRIPLETAP}.
     * </P>
     */
    // Called only during settings restore; currently supports only the main user.
    // TODO: http://b/374830726
    @SuppressWarnings("AndroidFrameworkCompatChange")
    private void restoreShortcutTargets(String newValue,
            @UserShortcutType int shortcutType, int restoredFromSdk, int userId) {
        assertNoTapShortcut(shortcutType);

        synchronized (mLock) {
            final AccessibilityUserState userState = getUserStateLocked(userId);
            final Set<String> mergedTargets = (shortcutType == HARDWARE)
                    ? new ArraySet<>(ShortcutUtils.getShortcutTargetsFromSettings(
                            mContext, shortcutType, userState.mUserId))
                    : userState.getShortcutTargetsLocked(shortcutType);

            if (shortcutType == HARDWARE) {
                final String defaultService =
                        mContext.getString(R.string.config_defaultAccessibilityService);
                final ComponentName defaultServiceComponent = TextUtils.isEmpty(defaultService)
                        ? null : ComponentName.unflattenFromString(defaultService);
                boolean shouldClearDefaultService = defaultServiceComponent != null
                        && !stringSetContainsComponentName(mergedTargets, defaultServiceComponent);
                readColonDelimitedStringToSet(newValue, str -> str, mergedTargets,
                        /* doMerge = */ true);

                if (shouldClearDefaultService && stringSetContainsComponentName(
                        mergedTargets, defaultServiceComponent)) {
                    Slog.i(LOG_TAG, "Removing default service " + defaultService
                            + " from restore of "
                            + Settings.Secure.ACCESSIBILITY_SHORTCUT_TARGET_SERVICE);
                    mergedTargets.removeIf(str ->
                            defaultServiceComponent.equals(ComponentName.unflattenFromString(str)));
                }
                if (mergedTargets.isEmpty()) {
                    return;
                }
            } else {
                readColonDelimitedStringToSet(newValue, str -> str, mergedTargets,
                        /* doMerge = */ true);
            }

            userState.updateShortcutTargetsLocked(mergedTargets, shortcutType);
            persistShortcutTargetToSettingLocked(shortcutType,
                    userState.mUserId, mergedTargets);
            scheduleNotifyClientsOfServicesStateChangeLocked(userState);
            onUserStateChangedLocked(userState);
        }

        // If a user restores a color correction shortcut from an older SDK,
        // trigger the migration broadcast to show the user-facing
        // notification.
        if (com.android.graphics.surfaceflinger.flags.Flags.improveColorCorrectionNonDesktop()
                && restoredFromSdk < Build.VERSION_CODES.CINNAMON_BUN
                && newValue != null
                && newValue.contains(
                        AccessibilityShortcutController.DALTONIZER_COMPONENT_NAME
                                .flattenToString())) {
            final boolean alreadyPrompted =
                    Settings.Secure.getIntForUser(
                                    mContext.getContentResolver(),
                                    Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS,
                                    Settings.Secure
                                            .ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_UNKNOWN,
                                    userId)
                            == Settings.Secure.ACCESSIBILITY_COLOR_CORRECTION_PROMPT_STATUS_SHOWN;
            if (!alreadyPrompted) {
                final Intent migrationIntent = new Intent(
                        COLOR_CORRECTION_RESTORED_BROADCAST_ACTION)
                        .setPackage(getSettingsAppPackage(mContext));
                mContext.sendBroadcastAsUser(migrationIntent, UserHandle.of(userId));
            }
        }
    }

    private String getRawShortcutSetting(int userId, @UserShortcutType int shortcutType) {
        return Settings.Secure.getStringForUser(mContext.getContentResolver(),
                ShortcutUtils.convertToKey(shortcutType), userId);
    }


    /**
     * Returns {@code true} if the set contains the provided non-null {@link ComponentName}.
     *
     * <p>This ignores values in the set that are not valid {@link ComponentName}s.
     */
    private boolean stringSetContainsComponentName(Set<String> set,
            @NonNull ComponentName componentName) {
        return componentName != null && set.stream()
                .map(ComponentName::unflattenFromString)
                .anyMatch(componentName::equals);
    }

    private int getClientStateLocked(AccessibilityUserState userState) {
        return userState.getClientStateLocked(
            getUiAutomationManagerLocked(userState.mUserId).canIntrospect(),
            mTraceManager.getTraceStateForAccessibilityManagerClientState());
    }

    private InteractionBridge getInteractionBridge(@UserIdInt int userId) {
        synchronized (mLock) {
            InteractionBridge bridge = mInteractionBridges.get(userId);
            if (bridge == null) {
                bridge = new InteractionBridge(userId);
                mInteractionBridges.put(userId, bridge);
            }
            return bridge;
        }
    }

    private boolean notifyGestureLocked(AccessibilityGestureEvent gestureEvent, boolean isDefault) {
        // TODO: Now we are giving the gestures to the last enabled
        //       service that can handle them which is the last one
        //       in our list since we write the last enabled as the
        //       last record in the enabled services setting. Ideally,
        //       the user should make the call which service handles
        //       gestures. However, only one service should handle
        //       gestures to avoid user frustration when different
        //       behavior is observed from different combinations of
        //       enabled accessibility services.
        AccessibilityUserState state = getCurrentUserStateLocked();
        for (int i = state.mBoundServices.size() - 1; i >= 0; i--) {
            AccessibilityServiceConnection service = state.mBoundServices.get(i);
            if (service.mRequestTouchExplorationMode && service.mIsDefault == isDefault) {
                service.notifyGesture(gestureEvent);
                return true;
            }
        }
        return false;
    }

    private boolean scheduleNotifyMotionEvent(MotionEvent event) {
        boolean result = false;
        int displayId = event.getDisplayId();
        synchronized (mLock) {
            AccessibilityUserState state = getCurrentUserStateLocked();
            for (int i = state.mBoundServices.size() - 1; i >= 0; i--) {
                AccessibilityServiceConnection service = state.mBoundServices.get(i);
                if (service.wantsGenericMotionEvent(event)
                        || (event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                        && service.isServiceDetectsGesturesEnabled(displayId))) {
                    service.notifyMotionEvent(event);
                    result = true;
                }
            }
        }
        return result;
    }

    private boolean scheduleNotifyTouchState(int displayId, int touchState) {
        boolean result = false;
        synchronized (mLock) {
            AccessibilityUserState state = getCurrentUserStateLocked();
            for (int i = state.mBoundServices.size() - 1; i >= 0; i--) {
                AccessibilityServiceConnection service = state.mBoundServices.get(i);
                if (service.isServiceDetectsGesturesEnabled(displayId)) {
                    service.notifyTouchState(displayId, touchState);
                    result = true;
                }
            }
        }
        return result;
    }

    @Override
    public void notifyClearAccessibilityCacheLocked() {
        AccessibilityUserState state = getCurrentUserStateLocked();
        for (int i = state.mBoundServices.size() - 1; i >= 0; i--) {
            AccessibilityServiceConnection service = state.mBoundServices.get(i);
            service.notifyClearAccessibilityNodeInfoCache();
        }

        mProxyManager.clearCacheLocked();
    }

    @VisibleForTesting
    void updateShortcutsForCurrentNavigationMode() {
        synchronized (mLock) {
            AccessibilityUserState userState = getCurrentUserStateLocked();
            if (!isUserSetupCompleted(mContext)) {
                return;
            }
            final boolean isInGesturalNavigation = Settings.Secure.getIntForUser(
                    mContext.getContentResolver(), Settings.Secure.NAVIGATION_MODE,
                    -1, userState.mUserId) == NAV_BAR_MODE_GESTURAL;

            Set<String> gestureTargets = userState.getShortcutTargetsLocked(GESTURE);
            Set<String> softwareTargets = userState.getShortcutTargetsLocked(SOFTWARE);
            int buttonMode = ShortcutUtils.getButtonMode(mContext, userState.mUserId);

            // Gesture button mode indicates a migrating user.
            // Change the button mode to an appropriate mode,
            // and migrate software targets if necessary.
            if (allowA11yButtonOnLargeScreen() && buttonMode == ACCESSIBILITY_BUTTON_MODE_GESTURE) {
                if (isInGesturalNavigation) {
                    gestureTargets.addAll(softwareTargets);
                    softwareTargets.clear();
                    buttonMode = ACCESSIBILITY_BUTTON_MODE_FLOATING_MENU;
                } else {
                    buttonMode = ACCESSIBILITY_BUTTON_MODE_NAVIGATION_BAR;
                }
            }

            if (isInGesturalNavigation) {
                if (!allowA11yButtonOnLargeScreen()
                        && buttonMode == ACCESSIBILITY_BUTTON_MODE_GESTURE) {
                    // GESTURE button mode indicates migrating from old version
                    // User was using gesture, so move all targets into gesture
                    gestureTargets.addAll(softwareTargets);
                    softwareTargets.clear();
                }

                // Conditions to force floating menu mode:
                // 1. Flag is off (original behavior): Always use floating menu in gestural nav.
                // 2. Flag is on: Only use floating menu if nav bar can move (i.e. not persistent).
                final boolean navBarCanMove = mContext.getResources().getBoolean(
                        com.android.internal.R.bool.config_navBarCanMove);
                if (!allowA11yButtonOnLargeScreen() || navBarCanMove) {
                    buttonMode = ACCESSIBILITY_BUTTON_MODE_FLOATING_MENU;
                }
            } else {
                // Only change the current button mode if there are gesture targets
                // (indicating the user came from gesture mode or is migrating)
                if (!gestureTargets.isEmpty()) {
                    buttonMode = softwareTargets.isEmpty()
                            ? ACCESSIBILITY_BUTTON_MODE_NAVIGATION_BAR
                            : ACCESSIBILITY_BUTTON_MODE_FLOATING_MENU;

                    softwareTargets.addAll(gestureTargets);
                    gestureTargets.clear();
                }
            }

            updateShortcutTargetSets(userState, Set.of(
                    Pair.create(gestureTargets, GESTURE),
                    Pair.create(softwareTargets, SOFTWARE)
            ));
            ShortcutUtils.setButtonMode(mContext, buttonMode, userState.mUserId);
        }
    }

    private void notifyMagnificationChangedLocked(int displayId, @NonNull Region region,
            @NonNull MagnificationConfig config) {
        final AccessibilityUserState state = getCurrentUserStateLocked();
        for (int i = state.mBoundServices.size() - 1; i >= 0; i--) {
            final AccessibilityServiceConnection service = state.mBoundServices.get(i);
            service.notifyMagnificationChangedLocked(displayId, region, config);
        }
    }

    private void notifyMagnificationShortcutTriggered(int displayId) {
        synchronized (mLock) {
            if (mHasInputFilter && mInputFilter != null) {
                mInputFilter.notifyMagnificationShortcutTriggered(displayId);
            }
        }
    }

    /**
     * Routes the user to the correct UI to pick an accessibility service. This is called when a
     * shortcut is triggered but no service is assigned.
     */
    private void showAccessibilityTargetsSelection(int displayId, int shortcutType, int userId) {
        if (android.view.accessibility.Flags.a11yButtonUsabilityImprovements()
                || shortcutType == TOP_ROW_KEY) {
            // Top row keys usually interact with SystemUI directly via Broadcast
            launchShortcutChooserSystemUiDialog(displayId, shortcutType);
        } else {
            // TODO: b/447158132 - Replace `AccessibilityShortcutChooserActivity` to SystemUi dialog
            // above.
            // Software, Gestures, and Volume keys use Framework Activity Choosers
            launchShortcutChooserActivity(displayId, shortcutType, userId);
        }
    }

    private void launchShortcutChooserSystemUiDialog(int displayId, int shortcutType) {
        final Intent intent = new Intent(ACTION_LAUNCH_ACCESSIBILITY_SHORTCUT_CHOOSER_DIALOG);
        intent.setFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        // Routing specifically to SystemUI
        intent.setPackage(mContext.getString(com.android.internal.R.string.config_systemUi));
        intent.putExtra(ShortcutChooserDialogConstants.SHORTCUT_TYPE, shortcutType);
        intent.putExtra(ShortcutChooserDialogConstants.DISPLAY_ID, displayId);

        mContext.sendBroadcastAsUser(intent, UserHandle.SYSTEM);
    }

    private void launchShortcutChooserActivity(int displayId, int shortcutType, int userId) {
        final Intent intent = new Intent(AccessibilityManager.ACTION_CHOOSE_ACCESSIBILITY_BUTTON);

        // Determine the specific class based on the input method
        final String chooserClassName =
                (shortcutType == SOFTWARE || shortcutType == GESTURE)
                        ? AccessibilityButtonChooserActivity.class.getName()
                        : AccessibilityShortcutChooserActivity.class.getName();

        intent.setClassName(CHOOSER_PACKAGE_NAME, chooserClassName);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        intent.putExtra(EXTRA_TYPE_TO_CHOOSE, shortcutType);

        final Bundle bundle = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle();

        // Ensure we start the activity on the main thread to avoid window manager issues
        mMainHandler.post(
                () -> mContext.startActivityAsUser(intent, bundle, UserHandle.of(userId)));
    }

    private void launchShortcutTargetActivity(int displayId, ComponentName name) {
        final Intent intent = new Intent();
        final Bundle bundle = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle();
        intent.setComponent(name);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            mContext.startActivityAsUser(intent, bundle, UserHandle.of(mCurrentUserId));
        } catch (ActivityNotFoundException ignore) {
            // ignore the exception
        }
    }

    private void launchAccessibilitySubSettings(int displayId, ComponentName name) {
        final Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_DETAILS_SETTINGS);
        final Bundle bundle = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle();
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        intent.putExtra(Intent.EXTRA_COMPONENT_NAME, name.flattenToString());
        try {
            mContext.startActivityAsUser(intent, bundle, UserHandle.of(mCurrentUserId));
        } catch (ActivityNotFoundException ignore) {
            // ignore the exception
        }
    }

    private void launchHearingDevicesDialog() {
        final Intent intent = new Intent(ACTION_LAUNCH_HEARING_DEVICES_DIALOG);
        intent.setFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        intent.setPackage(
                mContext.getString(com.android.internal.R.string.config_systemUi));
        mContext.sendBroadcastAsUser(intent, UserHandle.SYSTEM);
    }

    private void processKeyGestureConfirmDialog(
            String intentAction,
            @KeyGestureEvent.KeyGestureType int type,
            int metaState,
            int keyCode,
            String targetName,
            int displayId) {
        final Intent intent = new Intent(intentAction);
        intent.setFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        intent.setPackage(mContext.getString(com.android.internal.R.string.config_systemUi));
        intent.putExtra(KeyGestureEventConstants.KEY_GESTURE_TYPE, type);
        intent.putExtra(KeyGestureEventConstants.META_STATE, metaState);
        intent.putExtra(KeyGestureEventConstants.KEY_CODE, keyCode);
        intent.putExtra(KeyGestureEventConstants.TARGET_NAME, targetName);
        intent.putExtra(KeyGestureEventConstants.DISPLAY_ID, displayId);
        mContext.sendBroadcastAsUser(intent, UserHandle.SYSTEM);
    }

    private void notifyAccessibilityButtonVisibilityChangedLocked(boolean available) {
        final AccessibilityUserState state = getCurrentUserStateLocked();
        mIsAccessibilityButtonShown = available;
        for (int i = state.mBoundServices.size() - 1; i >= 0; i--) {
            final AccessibilityServiceConnection clientConnection = state.mBoundServices.get(i);
            if (clientConnection.mRequestAccessibilityButton) {
                clientConnection.notifyAccessibilityButtonAvailabilityChangedLocked(
                        clientConnection.isAccessibilityButtonAvailableLocked(state));
            }
        }
    }

    /**
     * Finds packages that provide AccessibilityService interfaces, and parses
     * their metadata XML to build up {@link AccessibilityServiceInfo} objects.
     *
     * <p>
     * <strong>Note:</strong> XML parsing is a resource-heavy operation that may
     * stall, so this method should not be called while holding a lock.
     * </p>
     */
    private List<AccessibilityServiceInfo> parseAccessibilityServiceInfos(int userId) {
        List<AccessibilityServiceInfo> result = new ArrayList<>();

        int flags = PackageManager.GET_SERVICES
                | PackageManager.GET_META_DATA
                | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS
                | PackageManager.MATCH_DIRECT_BOOT_AWARE
                | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;

        synchronized (mLock) {
            if (getUserStateLocked(userId).getBindInstantServiceAllowedLocked()) {
                flags |= PackageManager.MATCH_INSTANT;
            }
        }

        List<ResolveInfo> installedServices = mPackageManager.queryIntentServicesAsUser(
                new Intent(AccessibilityService.SERVICE_INTERFACE), flags, userId);

        for (int i = 0, count = installedServices.size(); i < count; i++) {
            ResolveInfo resolveInfo = installedServices.get(i);
            ServiceInfo serviceInfo = resolveInfo.serviceInfo;

            if (!mSecurityPolicy.canRegisterService(serviceInfo)) {
                continue;
            }

            AccessibilityServiceInfo accessibilityServiceInfo;
            try {
                accessibilityServiceInfo = new AccessibilityServiceInfo(resolveInfo, mContext);
            } catch (XmlPullParserException | IOException xppe) {
                Slog.e(LOG_TAG, "Error while initializing AccessibilityServiceInfo", xppe);
                continue;
            }
            if (!accessibilityServiceInfo.isWithinParcelableSize()) {
                Slog.e(LOG_TAG, "Skipping service "
                        + accessibilityServiceInfo.getResolveInfo().getComponentInfo()
                        + " because service info size is larger than safe parcelable limits.");
                continue;
            }
            result.add(accessibilityServiceInfo);
        }
        return result;
    }

    private boolean readInstalledAccessibilityServiceLocked(AccessibilityUserState userState,
            @Nullable List<AccessibilityServiceInfo> parsedAccessibilityServiceInfos,
            @NonNull Set<ComponentName> validA11yTileServices) {
        for (int i = 0, count = parsedAccessibilityServiceInfos.size(); i < count; i++) {
            AccessibilityServiceInfo accessibilityServiceInfo =
                    parsedAccessibilityServiceInfos.get(i);
            if (userState.mCrashedServices.contains(accessibilityServiceInfo.getComponentName())) {
                // Restore the crashed attribute.
                accessibilityServiceInfo.crashed = true;
            }
        }
        boolean serviceInfosChanged = false;

        List<AccessibilityServiceInfo> installedServices = new ArrayList<>(
                userState.getInstalledServices());
        if (!parsedAccessibilityServiceInfos.equals(installedServices)) {
            userState.buildInstalledServicesMapLocked(parsedAccessibilityServiceInfos);
            serviceInfosChanged = true;
        }
        // Sometimes when the package changes is called (especially for the initial load), the
        // package manager may not be able to resolve the TileService at that time. Always
        // rebuild the feature to tileService map could solve the problem.
        userState.updateTileServiceMapForAccessibilityServiceLocked(validA11yTileServices);
        return serviceInfosChanged;
    }

    /**
     * Returns the {@link AccessibilityShortcutInfo}s of the installed
     * accessibility shortcut targets for the given user.
     *
     * <p>
     * <strong>Note:</strong> XML parsing is a resource-heavy operation that may
     * stall, so this method should not be called while holding a lock.
     * </p>
     */
    private List<AccessibilityShortcutInfo> parseAccessibilityShortcutInfos(int userId) {
        // TODO: b/297279151 - This should be implemented here, not by AccessibilityManager.
        return AccessibilityManager.getInstance(mContext)
                .getInstalledAccessibilityShortcutListAsUser(mContext, userId);
    }

    private boolean readInstalledAccessibilityShortcutLocked(AccessibilityUserState userState,
            List<AccessibilityShortcutInfo> parsedAccessibilityShortcutInfos,
            @NonNull Set<ComponentName> validA11yTileServices) {
        boolean shortcutInfosChanged = false;
        if (!parsedAccessibilityShortcutInfos.equals(userState.mInstalledShortcuts)) {
            List<String> componentNames = userState.mInstalledShortcuts.stream()
                    .filter(a11yActivity ->
                            !parsedAccessibilityShortcutInfos.contains(a11yActivity))
                    .map(a11yActivity -> a11yActivity.getComponentName().flattenToString())
                    .toList();
            if (!componentNames.isEmpty()) {
                enableShortcutsForTargets(
                        /* enable= */ false, UserShortcutType.ALL,
                        componentNames, userState.mUserId);
            }

            userState.mInstalledShortcuts.clear();
            userState.mInstalledShortcuts.addAll(parsedAccessibilityShortcutInfos);
            shortcutInfosChanged = true;
        }
        // Sometimes when the package changes is called (especially for the initial load), the
        // package manager may not be able to resolve the TileService at that time. Always
        // rebuild the feature to tileService map could solve the problem.
        userState.updateTileServiceMapForAccessibilityActivityLocked(validA11yTileServices);
        return shortcutInfosChanged;
    }

    private boolean readEnabledAccessibilityServicesLocked(AccessibilityUserState userState) {
        mTempComponentNameSet.clear();
        readComponentNamesFromSettingLocked(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                userState.mUserId, mTempComponentNameSet);
        if (!mTempComponentNameSet.equals(userState.mEnabledServices)) {
            userState.mEnabledServices.clear();
            userState.mEnabledServices.addAll(mTempComponentNameSet);
            mTempComponentNameSet.clear();
            return true;
        }
        mTempComponentNameSet.clear();
        return false;
    }

    @GuardedBy("mLock")
    private void cleanUpRequireShortcutServicesFromSettingsLocked(
            AccessibilityUserState userState,
            List<AccessibilityServiceInfo> parsedAccessibilityServiceInfos) {
        if (!android.view.accessibility.Flags.newShortcutLifecycle()) {
            return;
        }
        mTempComponentNameSet.clear();
        readComponentNamesFromSettingLocked(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                userState.mUserId, mTempComponentNameSet);

        boolean settingsMutated = false;
        final int size = parsedAccessibilityServiceInfos.size();
        for (int i = 0; i < size; i++) {
            final AccessibilityServiceInfo info = parsedAccessibilityServiceInfos.get(i);
            if ((info.flags & FLAG_REQUIRE_SHORTCUT) != 0) {
                if (mTempComponentNameSet.remove(info.getComponentName())) {
                    settingsMutated = true;
                }
            }
        }

        if (settingsMutated) {
            persistComponentNamesToSettingLocked(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    mTempComponentNameSet, userState.mUserId);
        }
        mTempComponentNameSet.clear();
    }

    private boolean readTouchExplorationGrantedAccessibilityServicesLocked(
            AccessibilityUserState userState) {
        mTempComponentNameSet.clear();
        readComponentNamesFromSettingLocked(
                Settings.Secure.TOUCH_EXPLORATION_GRANTED_ACCESSIBILITY_SERVICES,
                userState.mUserId, mTempComponentNameSet);
        if (!mTempComponentNameSet.equals(userState.mTouchExplorationGrantedServices)) {
            userState.mTouchExplorationGrantedServices.clear();
            userState.mTouchExplorationGrantedServices.addAll(mTempComponentNameSet);
            mTempComponentNameSet.clear();
            return true;
        }
        mTempComponentNameSet.clear();
        return false;
    }

    /**
     * Performs {@link AccessibilityService}s delayed notification. The delay is configurable
     * and denotes the period after the last event before notifying the service.
     *
     * @param event The event.
     * @param isDefault True to notify default listeners, not default services.
     * @param userId The user ID.
     */
    private void notifyAccessibilityServicesDelayedLocked(AccessibilityEvent event,
            boolean isDefault, @UserIdInt int userId) {
        try {
            AccessibilityUserState state = getUserStateLocked(userId);
            for (int i = 0, count = state.mBoundServices.size(); i < count; i++) {
                AccessibilityServiceConnection service = state.mBoundServices.get(i);

                if (service.mIsDefault == isDefault) {
                    service.notifyAccessibilityEvent(event);
                }
            }
        } catch (IndexOutOfBoundsException oobe) {
            // An out of bounds exception can happen if services are going away
            // as the for loop is running. If that happens, just bail because
            // there are no more services to notify.
        }
    }

    private void updateRelevantEventsLocked(AccessibilityUserState userState) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_SERVICE_CLIENT)) {
            mTraceManager.logTrace(LOG_TAG + ".updateRelevantEventsLocked",
                    FLAGS_ACCESSIBILITY_SERVICE_CLIENT, "userState=" + userState);
        }
        mMainHandler.post(() -> {
            broadcastToClients(userState, ignoreRemoteException(client -> {
                int relevantEventTypes;
                synchronized (mLock) {
                    relevantEventTypes = computeRelevantEventTypesLocked(userState, client);
                    if (!mProxyManager.isProxyedDeviceId(client.mDeviceId)) {
                        if (client.mLastSentRelevantEventTypes != relevantEventTypes) {
                            client.mLastSentRelevantEventTypes = relevantEventTypes;
                            client.mCallback.setRelevantEventTypes(relevantEventTypes);
                        }
                    }
                }
            }));
        });
    }

    private int computeRelevantEventTypesLocked(AccessibilityUserState userState, Client client) {
        int relevantEventTypes = 0;

        int serviceCount = userState.mBoundServices.size();
        for (int i = 0; i < serviceCount; i++) {
            AccessibilityServiceConnection service = userState.mBoundServices.get(i);
            relevantEventTypes |= isClientInPackageAllowlist(service.getServiceInfo(), client)
                    ? service.getRelevantEventTypes()
                    : 0;
        }

        relevantEventTypes |= isClientInPackageAllowlist(
                getUiAutomationManagerLocked(userState.mUserId).getServiceInfo(), client)
                ? getUiAutomationManagerLocked(userState.mUserId).getRelevantEventTypes()
                : 0;
        return relevantEventTypes;
    }

    private void updateMagnificationModeChangeSettingsLocked(AccessibilityUserState userState,
            int displayId) {
        if (userState.mUserId != mCurrentUserId) {
            return;
        }
        // New mode is invalid, so ignore and restore it.
        if (fallBackMagnificationModeSettingsLocked(userState, displayId)) {
            return;
        }
        mMagnificationController.transitionMagnificationModeLocked(
                displayId, userState.getMagnificationModeLocked(displayId),
                this::onMagnificationTransitionEndedLocked);
    }

    /**
     * Called when the magnification mode transition is completed. If the given display is default
     * display, we also need to fall back the mode in user settings.
     */
    void onMagnificationTransitionEndedLocked(int displayId, boolean success) {
        final AccessibilityUserState userState = getCurrentUserStateLocked();
        final int previousMode = userState.getMagnificationModeLocked(displayId)
                ^ Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL;
        if (!success && previousMode != 0) {
            userState.setMagnificationModeLocked(displayId, previousMode);
            if (displayId == Display.DEFAULT_DISPLAY) {
                persistMagnificationModeSettingsLocked(previousMode);
            }
        } else {
            mMainHandler.sendMessage(obtainMessage(
                    AccessibilityManagerService::notifyRefreshMagnificationModeToInputFilter,
                    this, displayId));
        }
    }

    private void notifyRefreshMagnificationModeToInputFilter(int displayId) {
        synchronized (mLock) {
            if (!mHasInputFilter) {
                return;
            }
            final ArrayList<Display> displays = getValidDisplayList();
            for (int i = 0; i < displays.size(); i++) {
                final Display display = displays.get(i);
                if (display != null && display.getDisplayId() == displayId) {
                    mInputFilter.refreshMagnificationMode(display);
                    return;
                }
            }
        }
    }

    static boolean isClientInPackageAllowlist(
            @Nullable AccessibilityServiceInfo serviceInfo, Client client) {
        if (serviceInfo == null) return false;

        String[] clientPackages = client.mPackageNames;
        boolean result = ArrayUtils.isEmpty(serviceInfo.packageNames);
        if (!result && clientPackages != null) {
            for (String packageName : clientPackages) {
                if (ArrayUtils.contains(serviceInfo.packageNames, packageName)) {
                    result = true;
                    break;
                }
            }
        }
        if (!result) {
            if (DEBUG) {
                Slog.d(LOG_TAG, "Dropping events: "
                        + Arrays.toString(clientPackages) + " -> "
                        + serviceInfo.getComponentName().flattenToShortString()
                        + " due to not being in package allowlist "
                        + Arrays.toString(serviceInfo.packageNames));
            }
        }

        return result;
    }

    private void broadcastToClients(
            AccessibilityUserState userState, Consumer<Client> clientAction) {
        mGlobalClients.broadcastForEachCookie(clientAction);
        userState.mUserClients.broadcastForEachCookie(clientAction);
    }

    /**
     * Populates a set with the {@link ComponentName}s stored in a colon
     * separated value setting for a given user.
     *
     * @param settingName The setting to parse.
     * @param userId The user id.
     * @param outComponentNames The output component names.
     */
    @VisibleForTesting
    void readComponentNamesFromSettingLocked(String settingName, int userId,
            Set<ComponentName> outComponentNames) {
        readColonDelimitedSettingToSet(settingName, userId,
                str -> ComponentName.unflattenFromString(str), outComponentNames);
    }

    /**
     * Populates a set with the {@link ComponentName}s contained in a colon-delimited string.
     *
     * @param names The colon-delimited string to parse.
     * @param outComponentNames The set of component names to be populated based on
     *    the contents of the <code>names</code> string.
     * @param doMerge If true, the parsed component names will be merged into the output
     *    set, rather than replacing the set's existing contents entirely.
     */
    private void readComponentNamesFromStringLocked(String names,
            Set<ComponentName> outComponentNames,
            boolean doMerge) {
        readColonDelimitedStringToSet(names, str -> ComponentName.unflattenFromString(str),
                outComponentNames, doMerge);
    }

    @Override
    public void persistComponentNamesToSettingLocked(String settingName,
            Set<ComponentName> componentNames, int userId) {
        persistColonDelimitedSetToSettingLocked(settingName, userId, componentNames,
                componentName -> componentName.flattenToShortString());
    }

    /**
     * Reads a colon delimited setting,
     * passes the values through a function,
     * then stores the values in a provided set.
     *
     * @param settingName Name of setting.
     * @param userId user id corresponding to setting.
     * @param toItem function mapping values to the output set.
     * @param outSet output set to write to.
     * @param <T> type of output set.
     */
    @VisibleForTesting
    <T> void readColonDelimitedSettingToSet(String settingName, int userId,
            Function<String, T> toItem, Set<T> outSet) {
        final String settingValue = Settings.Secure.getStringForUser(mContext.getContentResolver(),
                settingName, userId);
        readColonDelimitedStringToSet(settingValue, toItem, outSet, false);
    }

    private <T> void readColonDelimitedStringToSet(String names, Function<String, T> toItem,
            Set<T> outSet, boolean doMerge) {
        if (!doMerge) {
            outSet.clear();
        }
        if (!TextUtils.isEmpty(names)) {
            final TextUtils.SimpleStringSplitter splitter = mStringColonSplitter;
            splitter.setString(names);
            while (splitter.hasNext()) {
                final String str = splitter.next();
                if (TextUtils.isEmpty(str)) {
                    continue;
                }
                final T item = toItem.apply(str);
                if (item != null) {
                    outSet.add(item);
                }
            }
        }
    }

    @VisibleForTesting
    <T> void persistColonDelimitedSetToSettingLocked(String settingName, int userId,
            Set<T> set, Function<T, String> toString) {
        persistColonDelimitedSetToSettingLocked(settingName, userId, set,
                toString, /* defaultEmptyString= */ null);
    }

    private void persistShortcutTargetToSettingLocked(@UserShortcutType int shortcutType,
            int userId, Set<String> set) {
        final String settingName = ShortcutUtils.convertToKey(shortcutType);
        persistColonDelimitedSetToSettingLocked(settingName, userId, set,
                str -> str, /* defaultEmptyString= */ "");
    }

    private <T> void persistColonDelimitedSetToSettingLocked(String settingName, int userId,
            Set<T> set, Function<T, String> toString, String defaultEmptyString) {
        final StringBuilder builder = new StringBuilder();
        for (T item : set) {
            final String str = (item != null ? toString.apply(item) : null);
            if (TextUtils.isEmpty(str)) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(COMPONENT_NAME_SEPARATOR);
            }
            builder.append(str);
        }
        final String builderValue = builder.toString();
        final String settingValue = TextUtils.isEmpty(builderValue)
                ? defaultEmptyString : builderValue;
        final String currentValue = Settings.Secure.getStringForUser(
                mContext.getContentResolver(), settingName, userId);
        if (Objects.equals(settingValue, currentValue)) {
            // This logic exists to fix a bug where AccessibilityManagerService was writing
            // `null` to the ACCESSIBILITY_SHORTCUT_TARGET_SERVICE setting during early boot
            // during setup, due to a race condition in package scanning making A11yMS think
            // that the default service was not installed.
            //
            // Writing `null` was implicitly causing that Setting to have the default
            // `DEFAULT_OVERRIDEABLE_BY_RESTORE` property, which was preventing B&R for that
            // Setting altogether.
            //
            // The "quick fix" here is to not write `null` if the existing value is already
            // `null`. The ideal fix would be use the Settings.Secure#putStringForUser overload
            // that allows override-by-restore, but the full repercussions of using that here
            // have not yet been evaluated.
            // TODO: b/333457719 - Evaluate and fix AccessibilityManagerService's usage of
            //  "overridable by restore" when writing secure settings.
            return;
        }
        final long identity = Binder.clearCallingIdentity();
        try {
            Settings.Secure.putStringForUser(mContext.getContentResolver(),
                    settingName, settingValue, userId);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private void persistIntToSetting(int userId, String settingName, int settingValue) {
        final long identity = Binder.clearCallingIdentity();
        try {
            Settings.Secure.putIntForUser(
                    mContext.getContentResolver(), settingName, settingValue, userId);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @GuardedBy("mLock")
    private void updateServicesLocked(AccessibilityUserState userState) {
        Map<ComponentName, AccessibilityServiceConnection> componentNameToServiceMap =
                userState.mComponentNameToServiceMap;
        boolean isUnlockingOrUnlocked = mUmi.isUserUnlockingOrUnlocked(userState.mUserId);

        // Store the list of installed services.
        mTempComponentNameSet.clear();
        for (AccessibilityServiceInfo installedService : userState.getInstalledServices()) {
            ComponentName componentName = installedService.getComponentName();
            mTempComponentNameSet.add(componentName);

            AccessibilityServiceConnection service = componentNameToServiceMap.get(componentName);

            // Ignore non-encryption-aware services until user is unlocked
            if (!isUnlockingOrUnlocked && !installedService.isDirectBootAware()) {
                Slog.d(LOG_TAG, "Ignoring non-encryption-aware service " + componentName);
                continue;
            }

            // Skip the component since it may be in process.
            if (userState.getBindingServicesLocked().contains(componentName)) {
                continue;
            }

            if (userState.mEnabledServices.contains(componentName)
                    && !getUiAutomationManagerLocked(userState.mUserId)
                            .suppressingAccessibilityServicesLocked()) {
                // Skip the component since it may be crashed.
                if (userState.getCrashedServicesLocked().contains(componentName)) {
                    continue;
                }
                // Skip the enabling service disallowed by device admin policy.
                if (!userState.isAccessibilityFeaturePermittedLocked(
                        componentName.flattenToString())) {
                    Slog.d(LOG_TAG, "Skipping enabling service disallowed by device admin policy: "
                            + componentName);
                    disableAccessibilityServiceLocked(componentName, userState.mUserId);
                    continue;
                }
                if (service == null) {
                    service = new AccessibilityServiceConnection(userState, mContext, componentName,
                            installedService, sIdCounter++, mMainHandler, mLock, mSecurityPolicy,
                            this, getTraceManager(), mWindowManagerService,
                            getSystemActionPerformer(), mA11yWindowManager,
                            mActivityTaskManagerService, userState.mUserId);
                } else if (userState.mBoundServices.contains(service)) {
                    continue;
                }
                service.bindLocked();
            } else {
                if (service != null) {
                    service.unbindLocked();
                    removeShortcutTargetForUnboundServiceLocked(userState, service);
                }
                // Ensure any crashed connections are also cleaned up when disabled
                final Set<AccessibilityServiceConnection> connections =
                        new HashSet<>(userState.getServiceConnections());
                for (AccessibilityServiceConnection c : connections) {
                    if (c.getComponentName().equals(componentName)) {
                        c.unbindLocked();
                        removeShortcutTargetForUnboundServiceLocked(userState, c);
                    }
                }
            }
        }

        // Unbind any tracked connections that are no longer in the installed services list.
        // This ensures crashed connections are unbound when their packages are uninstalled.
        final Set<AccessibilityServiceConnection> connections =
                new HashSet<>(userState.getServiceConnections());
        for (AccessibilityServiceConnection service : connections) {
            if (!mTempComponentNameSet.contains(service.getComponentName())) {
                service.unbindLocked();
                removeShortcutTargetForUnboundServiceLocked(userState, service);
            }
        }

        final int count = userState.mBoundServices.size();
        mTempIntArray.clear();
        for (int i = 0; i < count; i++) {
            final ResolveInfo resolveInfo =
                    userState.mBoundServices.get(i).mAccessibilityServiceInfo.getResolveInfo();
            if (resolveInfo != null) {
                mTempIntArray.add(resolveInfo.serviceInfo.applicationInfo.uid);
            }
        }
        final IntArray uids = mTempIntArray.clone();
        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::sendAccessibilityServiceUids,
                this,
                uids));

        // If any services have been removed, remove them from the enabled list and the touch
        // exploration granted list.
        boolean anyServiceRemoved =
                userState.mEnabledServices.removeIf((comp) -> !mTempComponentNameSet.contains(comp))
                        || userState.mTouchExplorationGrantedServices.removeIf(
                                (comp) -> !mTempComponentNameSet.contains(comp));
        if (anyServiceRemoved) {
            // Update the enabled services setting.
            persistComponentNamesToSettingLocked(
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    userState.mEnabledServices,
                    userState.mUserId);
            // Update the touch exploration granted services setting.
            persistComponentNamesToSettingLocked(
                    Settings.Secure.TOUCH_EXPLORATION_GRANTED_ACCESSIBILITY_SERVICES,
                    userState.mTouchExplorationGrantedServices,
                    userState.mUserId);
        }
        updateAccessibilityEnabledSettingLocked(userState);
    }

    private void sendAccessibilityServiceUids(IntArray uids) {
        final AudioManagerInternal audioManager =
                LocalServices.getService(AudioManagerInternal.class);
        if (audioManager != null) {
            audioManager.setAccessibilityServiceUids(uids);
        }
        mActivityTaskManagerService.setAccessibilityServiceUids(uids);
    }

    void scheduleUpdateClientsIfNeededLocked(AccessibilityUserState userState) {
        scheduleUpdateClientsIfNeededLocked(userState, false);
    }

    void scheduleUpdateClientsIfNeededLocked(AccessibilityUserState userState,
            boolean forceUpdate) {
        final int clientState = getClientStateLocked(userState);
        if (((userState.getLastSentClientStateLocked() != clientState || forceUpdate))
                && (mGlobalClients.getRegisteredCallbackCount() > 0
                || userState.mUserClients.getRegisteredCallbackCount() > 0)) {
            userState.setLastSentClientStateLocked(clientState);
            mMainHandler.sendMessage(obtainMessage(
                    AccessibilityManagerService::sendStateToAllClients,
                    this, clientState,
                    userState.mUserId));
        }
    }

    private void sendStateToAllClients(int clientState, int userId) {
        if (!Flags.enableConcurrentUiAutomation()
                || userId == getCurrentUserId()) {
            sendStateToClients(clientState, mGlobalClients);
        }
        sendStateToClients(clientState, userId);
    }

    private void sendStateToClients(int clientState, int userId) {
        sendStateToClients(clientState, getUserState(userId).mUserClients);
    }

    private void sendStateToClients(int clientState,
            RemoteCallbackList<IAccessibilityManagerClient> clients) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER_CLIENT)) {
            mTraceManager.logTrace(LOG_TAG + ".sendStateToClients",
                    FLAGS_ACCESSIBILITY_MANAGER_CLIENT, "clientState=" + clientState);
        }
        clients.broadcastForEachCookie(ignoreRemoteException(
                client -> {
                    Client managerClient = ((Client) client);
                    if (!mProxyManager.isProxyedDeviceId(managerClient.mDeviceId)) {
                        managerClient.mCallback.setState(clientState);
                    }
                }));
    }

    private void scheduleNotifyClientsOfServicesStateChangeLocked(
            AccessibilityUserState userState) {
        updateRecommendedUiTimeoutLocked(userState);
        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::sendServicesStateChanged,
                this, userState.mUserClients, getRecommendedTimeoutMillisLocked(userState)));
    }

    private void sendServicesStateChanged(
            RemoteCallbackList<IAccessibilityManagerClient> userClients, long uiTimeout) {
        notifyClientsOfServicesStateChange(mGlobalClients, uiTimeout);
        notifyClientsOfServicesStateChange(userClients, uiTimeout);
    }

    private void notifyClientsOfServicesStateChange(
            RemoteCallbackList<IAccessibilityManagerClient> clients, long uiTimeout) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER_CLIENT)) {
            mTraceManager.logTrace(LOG_TAG + ".notifyClientsOfServicesStateChange",
                    FLAGS_ACCESSIBILITY_MANAGER_CLIENT, "uiTimeout=" + uiTimeout);
        }

        clients.broadcastForEachCookie(ignoreRemoteException(
                client -> {
                    Client managerClient = ((Client) client);
                    if (!mProxyManager.isProxyedDeviceId(managerClient.mDeviceId)) {
                        managerClient.mCallback.notifyServicesStateChanged(uiTimeout);
                    }
                }));
    }

    private void scheduleUpdateInputFilter(AccessibilityUserState userState) {
        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::updateInputFilter, this, userState));
    }

    private void scheduleUpdateFingerprintGestureHandling(AccessibilityUserState userState) {
        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::updateFingerprintGestureHandling,
                this, userState));
    }

    private void updateInputFilter(AccessibilityUserState userState) {
        boolean setInputFilter = false;
        AccessibilityInputFilter inputFilter = null;
        synchronized (mLock) {
            if (getUiAutomationManagerLocked(userState.mUserId)
                    .suppressingAccessibilityServicesLocked()) {
                return;
            }
            int flags = 0;
            if (userState.isMagnificationSingleFingerTripleTapEnabledLocked()) {
                flags |= AccessibilityInputFilter
                        .FLAG_FEATURE_MAGNIFICATION_SINGLE_FINGER_TRIPLE_TAP;
            }
            if (userState.isShortcutMagnificationEnabledLocked()) {
                flags |= AccessibilityInputFilter.FLAG_FEATURE_TRIGGERED_SCREEN_MAGNIFICATION;
            }
            if (userHasMagnificationServicesLocked(userState)) {
                flags |= AccessibilityInputFilter.FLAG_FEATURE_CONTROL_SCREEN_MAGNIFICATION;
            }
            // Touch exploration without accessibility makes no sense.
            if (userState.isHandlingAccessibilityEventsLocked()
                    && userState.isTouchExplorationEnabledLocked()) {
                flags |= AccessibilityInputFilter.FLAG_FEATURE_TOUCH_EXPLORATION;
                if (userState.isServiceHandlesDoubleTapEnabledLocked()) {
                    flags |= AccessibilityInputFilter.FLAG_SERVICE_HANDLES_DOUBLE_TAP;
                }
                if (userState.isMultiFingerGesturesEnabledLocked()) {
                    flags |= AccessibilityInputFilter.FLAG_REQUEST_MULTI_FINGER_GESTURES;
                }
                if (userState.isTwoFingerPassthroughEnabledLocked()) {
                    flags |= AccessibilityInputFilter.FLAG_REQUEST_2_FINGER_PASSTHROUGH;
                }
            }
            if (userState.isFilterKeyEventsEnabledLocked()) {
                flags |= AccessibilityInputFilter.FLAG_FEATURE_FILTER_KEY_EVENTS;
            }
            if (userState.isSendMotionEventsEnabled()) {
                flags |= AccessibilityInputFilter.FLAG_SEND_MOTION_EVENTS;
            }
            if (userState.isAutoclickEnabledLocked()) {
                flags |= AccessibilityInputFilter.FLAG_FEATURE_AUTOCLICK;
            }
            if (userState.isPerformGesturesEnabledLocked()) {
                flags |= AccessibilityInputFilter.FLAG_FEATURE_INJECT_MOTION_EVENTS;
            }
            int combinedGenericMotionEventSources = 0;
            int combinedMotionEventObservedSources = 0;
            for (AccessibilityServiceConnection connection : userState.mBoundServices) {
                combinedGenericMotionEventSources |= connection.mGenericMotionEventSources;
                combinedMotionEventObservedSources |= connection.mObservedMotionEventSources;
            }
            if (combinedGenericMotionEventSources != 0) {
                flags |= AccessibilityInputFilter.FLAG_FEATURE_INTERCEPT_GENERIC_MOTION_EVENTS;
            }
            if (userState.isMouseKeysEnabled()) {
                flags |= AccessibilityInputFilter.FLAG_FEATURE_MOUSE_KEYS;
            }
            if (flags != 0) {
                if (!mHasInputFilter) {
                    mHasInputFilter = true;
                    if (mInputFilter == null) {
                        mInputFilter =
                                new AccessibilityInputFilter(
                                        mContext, AccessibilityManagerService.this);
                    }
                    inputFilter = mInputFilter;
                    setInputFilter = true;
                }
                mInputFilter.setUserAndEnabledFeatures(userState.mUserId, flags);
                mInputFilter.setCombinedGenericMotionEventSources(
                        combinedGenericMotionEventSources);
                mInputFilter.setCombinedMotionEventObservedSources(
                        combinedMotionEventObservedSources);
            } else {
                if (mHasInputFilter) {
                    mHasInputFilter = false;
                    mInputFilter.setUserAndEnabledFeatures(userState.mUserId, 0);
                    mInputFilter.resetServiceDetectsGestures();
                    if (userState.isTouchExplorationEnabledLocked()) {
                        //  Service gesture detection is turned on and off on a per-display
                        // basis.
                        final ArrayList<Display> displays = getValidDisplayList();
                        for (Display display : displays) {
                            int displayId = display.getDisplayId();
                            boolean mode = userState.isServiceDetectsGesturesEnabled(displayId);
                            mInputFilter.setServiceDetectsGesturesEnabled(displayId, mode);
                        }
                    }
                    inputFilter = null;
                    setInputFilter = true;
                }
            }
        }
        if (setInputFilter) {
            if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_WINDOW_MANAGER_INTERNAL
                    | FLAGS_INPUT_FILTER)) {
                mTraceManager.logTrace("WindowManagerInternal.setInputFilter",
                        FLAGS_WINDOW_MANAGER_INTERNAL | FLAGS_INPUT_FILTER,
                        "inputFilter=" + inputFilter);
            }
            mWindowManagerService.setInputFilter(inputFilter);
            mProxyManager.setAccessibilityInputFilter(inputFilter);
        }
    }

    private void showEnableTouchExplorationDialog(final AccessibilityServiceConnection service) {
        synchronized (mLock) {
            String label = service.getServiceInfo().getResolveInfo()
                    .loadLabel(mContext.getPackageManager()).toString();

            final AccessibilityUserState userState = getCurrentUserStateLocked();
            if (userState.isTouchExplorationEnabledLocked()) {
                return;
            }
            if (mEnableTouchExplorationDialog != null
                    && mEnableTouchExplorationDialog.isShowing()) {
                return;
            }
            mEnableTouchExplorationDialog = new AlertDialog.Builder(mContext)
                .setIconAttribute(android.R.attr.alertDialogIcon)
                .setPositiveButton(android.R.string.ok, new OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        // The user allowed the service to toggle touch exploration.
                        userState.mTouchExplorationGrantedServices.add(service.mComponentName);
                        persistComponentNamesToSettingLocked(
                                Settings.Secure.TOUCH_EXPLORATION_GRANTED_ACCESSIBILITY_SERVICES,
                                userState.mTouchExplorationGrantedServices, userState.mUserId);
                        // Enable touch exploration.
                        userState.setTouchExplorationEnabledLocked(true);
                        final long identity = Binder.clearCallingIdentity();
                        try {
                            Settings.Secure.putIntForUser(mContext.getContentResolver(),
                                    Settings.Secure.TOUCH_EXPLORATION_ENABLED, 1,
                                    userState.mUserId);
                        } finally {
                            Binder.restoreCallingIdentity(identity);
                        }
                        onUserStateChangedLocked(userState);
                    }
                })
                .setNegativeButton(android.R.string.cancel, new OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                    }
                })
                .setTitle(R.string.enable_explore_by_touch_warning_title)
                .setMessage(mContext.getString(
                        R.string.enable_explore_by_touch_warning_message, label))
                .create();
             mEnableTouchExplorationDialog.getWindow().setType(
                     WindowManager.LayoutParams.TYPE_SYSTEM_ALERT);
             mEnableTouchExplorationDialog.getWindow().getAttributes().privateFlags
                     |= WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS;
             mEnableTouchExplorationDialog.setCanceledOnTouchOutside(true);
             mEnableTouchExplorationDialog.show();
        }
    }

    private void onUserVisibilityChanged(@UserIdInt int userId, boolean visible) {
        if (DEBUG) {
            Slogf.d(LOG_TAG, "onUserVisibilityChanged(): %d => %b", userId, visible);
        }
        // Post onto mMainHandler to serialize display-to-user cache updates with display lifecycle
        // events (onDisplayAdded/onDisplayRemoved), which also run on mMainHandler.
        mMainHandler.post(this::updateDisplayAssignedUsers);
        synchronized (mLock) {
            if (mVisibleBgUserIds != null) {
                if (visible) {
                    mVisibleBgUserIds.put(userId, visible);
                } else {
                    mVisibleBgUserIds.delete(userId);
                }
            }
        }
    }

    @MainThread
    private void updateDisplayAssignedUsers() {
        final boolean isMainThread = Looper.getMainLooper().isCurrentThread();
        final String errorMessage =
                "updateDisplayAssignedUsers must be called from the main thread";
        if (Build.IS_USERDEBUG || Build.IS_ENG) {
            Preconditions.checkState(isMainThread, errorMessage);
        } else if (!isMainThread) {
            Slog.e(LOG_TAG, errorMessage);
        }
        updateDisplayAssignedUsers(getValidDisplayList());
    }

    /**
     * Updates the cached display-to-user mappings for the given list of displays.
     *
     * @param displays The list of displays to update the mappings for.
     */
    private void updateDisplayAssignedUsers(@Nullable List<Display> displays) {
        updateDisplayAssignedUsers(displays, /* clear= */ false);
    }

    /**
     * Updates the cached display-to-user mappings for the given list of displays.
     *
     * @param displays The list of displays to update the mappings for.
     * @param clear If {@code true}, clears the existing cached mappings before adding the new ones.
     *              This is useful for full initialization or refresh. If {@code false}, only
     *              updates or adds the mappings for the provided list of displays.
     */
    private void updateDisplayAssignedUsers(@Nullable List<Display> displays, boolean clear) {
        if (!enableConcurrentUiAutomation() || displays == null) {
            return;
        }
        final SparseIntArray displayToUser = new SparseIntArray(displays.size());
        for (int i = 0; i < displays.size(); i++) {
            final Display display = displays.get(i);
            if (display != null) {
                if (mA11yDisplayListener != null && !mA11yDisplayListener.isValidDisplay(display)) {
                    continue;
                }
                final int displayId = display.getDisplayId();
                displayToUser.put(displayId, mUmi.getUserAssignedToDisplay(displayId));
            }
        }
        synchronized (mLock) {
            if (clear) {
                mDisplayToAssignedUser.clear();
            }
            for (int i = 0; i < displayToUser.size(); i++) {
                mDisplayToAssignedUser.put(displayToUser.keyAt(i), displayToUser.valueAt(i));
            }
        }
    }

    /**
     * Called when any property of the user state has changed.
     *
     * @param userState the new user state
     */
    @VisibleForTesting
    public void onUserStateChangedLocked(AccessibilityUserState userState) {
        onUserStateChangedLocked(userState, false);
    }

    /**
     * Called when any property of the user state has changed.
     *
     * @param userState the new user state
     * @param forceUpdate whether to force an update of the app Clients.
     */
    @GuardedBy("mLock")
    private void onUserStateChangedLocked(AccessibilityUserState userState, boolean forceUpdate) {
        Slog.v(LOG_TAG, TextUtils.formatSimple(
                "onUserStateChangedLocked for userId: %d, forceUpdate: %s",
                userState.mUserId, forceUpdate));

        // TODO: Remove this hack
        mInitialized = true;
        updateLegacyCapabilitiesLocked(userState);
        updateServicesLocked(userState);
        updateWindowsForAccessibilityCallbackLocked(userState);
        updateFilterKeyEventsLocked(userState);
        updateTouchExplorationLocked(userState);
        updatePerformGesturesLocked(userState);
        updateMagnificationLocked(userState);
        scheduleUpdateFingerprintGestureHandling(userState);
        scheduleUpdateInputFilter(userState);
        updateRelevantEventsLocked(userState);
        scheduleUpdateClientsIfNeededLocked(userState, forceUpdate);
        updateAccessibilityShortcutTargetsLocked(userState, HARDWARE);
        updateAccessibilityShortcutTargetsLocked(userState, SOFTWARE);
        updateAccessibilityShortcutTargetsLocked(userState, GESTURE);
        updateAccessibilityShortcutTargetsLocked(userState, QUICK_SETTINGS);
        updateAccessibilityShortcutTargetsLocked(userState, KEY_GESTURE);
        updateAccessibilityShortcutTargetsLocked(userState, TOP_ROW_KEY);
        updateAccessibilityShortcutTargetsLocked(userState, QUICK_ACCESS);
        // Update the capabilities before the mode because we will check the current mode is
        // invalid or not..
        updateMagnificationCapabilitiesSettingsChangeLocked(userState);
        updateMagnificationModeChangeSettingsForAllDisplaysLocked(userState);
        updateFocusAppearanceDataLocked(userState);
    }

    private void updateMagnificationModeChangeSettingsForAllDisplaysLocked(
            AccessibilityUserState userState) {
        final ArrayList<Display> displays = getValidDisplayList();
        for (int i = 0; i < displays.size(); i++) {
            final int displayId = displays.get(i).getDisplayId();
            updateMagnificationModeChangeSettingsLocked(userState, displayId);
        }
    }

    @GuardedBy("mLock")
    private void updateWindowsForAccessibilityCallbackLocked(AccessibilityUserState userState) {
        // We observe windows for accessibility only if there is at least
        // one bound service that can retrieve window content that specified
        // it is interested in accessing such windows. For services that are
        // binding we do an update pass after each bind event, so we run this
        // code and register the callback if needed.

        boolean observingWindows = getUiAutomationManagerLocked(userState.mUserId)
                .canRetrieveInteractiveWindowsLocked()
                || mProxyManager.canRetrieveInteractiveWindowsLocked();
        List<AccessibilityServiceConnection> boundServices = userState.mBoundServices;
        final int boundServiceCount = boundServices.size();
        for (int i = 0; !observingWindows && (i < boundServiceCount); i++) {
            AccessibilityServiceConnection boundService = boundServices.get(i);
            if (boundService.canRetrieveInteractiveWindowsLocked()) {
                userState.setAccessibilityFocusOnlyInActiveWindow(false);
                observingWindows = true;
            }
        }
        userState.setAccessibilityFocusOnlyInActiveWindow(true);

        // Gets all valid displays and start tracking windows of each display if there is at least
        // one bound service that can retrieve window content.
        final ArrayList<Display> displays = getValidDisplayList();
        final int targetUserId = enableConcurrentUiAutomation()
                ? userState.mUserId : mCurrentUserId;
        final boolean isVisibleBackgroundUsersEnabled =
                UserManager.isVisibleBackgroundUsersEnabled();
        for (int i = 0; i < displays.size(); i++) {
            final Display display = displays.get(i);
            if (display != null) {
                // When supporting visible background users, only track windows on the display
                // assigned to the target user. Proxied displays (Virtual Displays) are exempt
                // from this check as they bypass standard UMI visibility rules.
                if (isVisibleBackgroundUsersEnabled
                        && !mProxyManager.isProxyedDisplay(display.getDisplayId())
                        && !mUmi.isUserVisible(targetUserId, display.getDisplayId())) {
                    continue;
                }
                if (observingWindows) {
                    mA11yWindowManager.startTrackingWindows(display.getDisplayId(),
                            mProxyManager.isProxyedDisplay(display.getDisplayId()));
                } else {
                    mA11yWindowManager.stopTrackingWindows(display.getDisplayId());
                }
            }
        }
    }

    private void updateLegacyCapabilitiesLocked(AccessibilityUserState userState) {
        // Up to JB-MR1 we had a allowlist with services that can enable touch
        // exploration. When a service is first started we show a dialog to the
        // use to get a permission to allowlist the service.
        for (AccessibilityServiceInfo serviceInfo : userState.getInstalledServices()) {
            ResolveInfo resolveInfo = serviceInfo.getResolveInfo();
            if ((serviceInfo.getCapabilities()
                        & AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_TOUCH_EXPLORATION) == 0
                    && resolveInfo.serviceInfo.applicationInfo.targetSdkVersion
                        <= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                ComponentName componentName = new ComponentName(
                        resolveInfo.serviceInfo.packageName, resolveInfo.serviceInfo.name);
                if (userState.mTouchExplorationGrantedServices.contains(componentName)) {
                    serviceInfo.setCapabilities(serviceInfo.getCapabilities()
                            | AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_TOUCH_EXPLORATION);
                }
            }
        }
    }

    private void updatePerformGesturesLocked(AccessibilityUserState userState) {
        final int serviceCount = userState.mBoundServices.size();
        for (int i = 0; i < serviceCount; i++) {
            AccessibilityServiceConnection service = userState.mBoundServices.get(i);
            if ((service.getCapabilities()
                    & AccessibilityServiceInfo.CAPABILITY_CAN_PERFORM_GESTURES) != 0) {
                userState.setPerformGesturesEnabledLocked(true);
                return;
            }
        }
        userState.setPerformGesturesEnabledLocked(false);
    }

    private void updateFilterKeyEventsLocked(AccessibilityUserState userState) {
        final int serviceCount = userState.mBoundServices.size();
        for (int i = 0; i < serviceCount; i++) {
            AccessibilityServiceConnection service = userState.mBoundServices.get(i);
            if (service.mRequestFilterKeyEvents
                    && (service.getCapabilities()
                            & AccessibilityServiceInfo
                            .CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS) != 0) {
                userState.setFilterKeyEventsEnabledLocked(true);
                return;
            }
        }
        userState.setFilterKeyEventsEnabledLocked(false);
    }

    private boolean readConfigurationForUserStateLocked(
            AccessibilityUserState userState,
            List<AccessibilityServiceInfo> parsedAccessibilityServiceInfos,
            List<AccessibilityShortcutInfo> parsedAccessibilityShortcutInfos,
            @NonNull Set<ComponentName> validA11yTileServices) {
        boolean somethingChanged = readInstalledAccessibilityServiceLocked(
                userState, parsedAccessibilityServiceInfos, validA11yTileServices);
        somethingChanged |= readInstalledAccessibilityShortcutLocked(
                userState, parsedAccessibilityShortcutInfos, validA11yTileServices);
        somethingChanged |= readEnabledAccessibilityServicesLocked(userState);
        somethingChanged |= readTouchExplorationGrantedAccessibilityServicesLocked(userState);
        somethingChanged |= readTouchExplorationEnabledSettingLocked(userState);
        somethingChanged |= readHighTextContrastEnabledSettingLocked(userState);
        somethingChanged |= readAudioDescriptionEnabledSettingLocked(userState);
        somethingChanged |= readMagnificationEnabledSettingsLocked(userState);
        somethingChanged |= readAutoclickEnabledSettingLocked(userState);
        somethingChanged |= readAccessibilityShortcutTargetsLocked(userState, HARDWARE);
        somethingChanged |= readAccessibilityShortcutTargetsLocked(userState, QUICK_SETTINGS);
        somethingChanged |= readAccessibilityShortcutTargetsLocked(userState, SOFTWARE);
        somethingChanged |= readAccessibilityShortcutTargetsLocked(userState, GESTURE);
        somethingChanged |= readAccessibilityShortcutTargetsLocked(userState, KEY_GESTURE);
        somethingChanged |= readAccessibilityShortcutTargetsLocked(userState, TOP_ROW_KEY);
        somethingChanged |= readAccessibilityShortcutTargetsLocked(userState, QUICK_ACCESS);
        somethingChanged |= readAccessibilityButtonTargetComponentLocked(userState);
        somethingChanged |= readUserRecommendedUiTimeoutSettingsLocked(userState);
        somethingChanged |= readMagnificationModeForDefaultDisplayLocked(userState);
        somethingChanged |= readMagnificationCapabilitiesLocked(userState);
        somethingChanged |= readMagnificationCursorFollowingMode(userState);
        somethingChanged |= readMagnificationFollowTypingLocked(userState);
        somethingChanged |= readMagnificationFollowKeyboardLocked(userState);
        somethingChanged |= readAlwaysOnMagnificationLocked(userState);
        somethingChanged |= readMagnificationPanelButtonEnabledLocked(userState);
        somethingChanged |= readMouseKeysEnabledLocked(userState);
        somethingChanged |= readRepeatKeysSettingsLocked(userState);
        return somethingChanged;
    }

    @GuardedBy("mLock")
    private void updateAccessibilityEnabledSettingLocked(AccessibilityUserState userState) {
        final boolean isA11yEnabled =
                getUiAutomationManagerLocked(userState.mUserId).canIntrospect()
                        || userState.isHandlingAccessibilityEventsLocked();
        final long identity = Binder.clearCallingIdentity();
        try {
            Settings.Secure.putIntForUser(mContext.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    (isA11yEnabled) ? 1 : 0,
                    userState.mUserId);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private boolean readTouchExplorationEnabledSettingLocked(AccessibilityUserState userState) {
        final boolean touchExplorationEnabled = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.TOUCH_EXPLORATION_ENABLED, 0, userState.mUserId) == 1;
        if (touchExplorationEnabled != userState.isTouchExplorationEnabledLocked()) {
            userState.setTouchExplorationEnabledLocked(touchExplorationEnabled);
            return true;
        }
        return false;
    }

    private boolean readMagnificationEnabledSettingsLocked(AccessibilityUserState userState) {
        final boolean magnificationSingleFingerTripleTapEnabled = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_ENABLED,
                0, userState.mUserId) == 1;
        if ((magnificationSingleFingerTripleTapEnabled
                != userState.isMagnificationSingleFingerTripleTapEnabledLocked())) {
            userState.setMagnificationSingleFingerTripleTapEnabledLocked(
                    magnificationSingleFingerTripleTapEnabled);
            return true;
        }
        return false;
    }

    private boolean readAutoclickEnabledSettingLocked(AccessibilityUserState userState) {
        final boolean autoclickEnabled = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_AUTOCLICK_ENABLED,
                0, userState.mUserId) == 1;
        if (autoclickEnabled != userState.isAutoclickEnabledLocked()) {
            userState.setAutoclickEnabledLocked(autoclickEnabled);
            return true;
        }
        return false;
    }

    private boolean readHighTextContrastEnabledSettingLocked(AccessibilityUserState userState) {
        final boolean highTextContrastEnabled = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_HIGH_TEXT_CONTRAST_ENABLED, 0,
                userState.mUserId) == 1;
        if (highTextContrastEnabled != userState.isTextHighContrastEnabledLocked()) {
            userState.setTextHighContrastEnabledLocked(highTextContrastEnabled);
            return true;
        }
        return false;
    }

    private boolean readAudioDescriptionEnabledSettingLocked(AccessibilityUserState userState) {
        final boolean audioDescriptionByDefaultEnabled = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_AUDIO_DESCRIPTION_BY_DEFAULT, 0,
                userState.mUserId) == 1;
        if (audioDescriptionByDefaultEnabled
                    != userState.isAudioDescriptionByDefaultEnabledLocked()) {
            userState.setAudioDescriptionByDefaultEnabledLocked(audioDescriptionByDefaultEnabled);
            return true;
        }
        return false;
    }

    private void updateTouchExplorationLocked(AccessibilityUserState userState) {
        boolean touchExplorationEnabled = getUiAutomationManagerLocked(userState.mUserId)
                .isTouchExplorationEnabledLocked();
        boolean serviceHandlesDoubleTapEnabled = false;
        boolean requestMultiFingerGestures = false;
        boolean requestTwoFingerPassthrough = false;
        boolean sendMotionEvents = false;
        final int serviceCount = userState.mBoundServices.size();
        for (int i = 0; i < serviceCount; i++) {
            AccessibilityServiceConnection service = userState.mBoundServices.get(i);
            if (canRequestAndRequestsTouchExplorationLocked(service, userState)) {
                touchExplorationEnabled = true;
                serviceHandlesDoubleTapEnabled = service.isServiceHandlesDoubleTapEnabled();
                requestMultiFingerGestures = service.isMultiFingerGesturesEnabled();
                requestTwoFingerPassthrough = service.isTwoFingerPassthroughEnabled();
                sendMotionEvents = service.isSendMotionEventsEnabled();
                break;
            }
        }
        if (touchExplorationEnabled != userState.isTouchExplorationEnabledLocked()) {
            userState.setTouchExplorationEnabledLocked(touchExplorationEnabled);
            final long identity = Binder.clearCallingIdentity();
            try {
                Settings.Secure.putIntForUser(mContext.getContentResolver(),
                        Settings.Secure.TOUCH_EXPLORATION_ENABLED, touchExplorationEnabled ? 1 : 0,
                        userState.mUserId);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }
        // Service gesture detection is turned on and off on a per-display
        // basis.
        userState.resetServiceDetectsGestures();
        final ArrayList<Display> displays = getValidDisplayList();
        for (AccessibilityServiceConnection service: userState.mBoundServices) {
            for (Display display : displays) {
                int displayId = display.getDisplayId();
                if (service.isServiceDetectsGesturesEnabled(displayId)) {
                    userState.setServiceDetectsGesturesEnabled(displayId, true);
                }
            }
        }
        userState.setServiceHandlesDoubleTapLocked(serviceHandlesDoubleTapEnabled);
        userState.setMultiFingerGesturesLocked(requestMultiFingerGestures);
        userState.setTwoFingerPassthroughLocked(requestTwoFingerPassthrough);
        userState.setSendMotionEventsEnabled(sendMotionEvents);
    }

    /**
     * Throws an exception for {@code TRIPLETAP} types.
     */
    private boolean readAccessibilityShortcutTargetsLocked(AccessibilityUserState userState,
            @UserShortcutType int shortcutType) {
        assertNoTapShortcut(shortcutType);
        final String settingValue = getRawShortcutSetting(userState.mUserId, shortcutType);
        final Set<String> targetsFromSetting = new ArraySet<>();
        // If dealing with an empty hardware shortcut, fall back to the default value.
        if (shortcutType == HARDWARE && settingValue == null) {
            final String defaultService = mContext.getString(
                    R.string.config_defaultAccessibilityService);
            if (!TextUtils.isEmpty(defaultService)) {
                // Convert to component name to reformat the target if it has a relative path.
                ComponentName name = ComponentName.unflattenFromString(defaultService);
                if (name != null) {
                    targetsFromSetting.add(name.flattenToString());
                }
            }
        } else {
            readColonDelimitedStringToSet(settingValue, str -> str, targetsFromSetting, false);
        }

        if (userState.updateShortcutTargetsLocked(targetsFromSetting, shortcutType)) {
            scheduleNotifyClientsOfServicesStateChangeLocked(userState);
            return true;
        }
        return false;
    }

    private boolean readAccessibilityButtonTargetComponentLocked(AccessibilityUserState userState) {
        final String componentId = Settings.Secure.getStringForUser(mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_BUTTON_TARGET_COMPONENT, userState.mUserId);
        if (TextUtils.isEmpty(componentId)) {
            if (userState.getTargetAssignedToAccessibilityButton() == null) {
                return false;
            }
            userState.setTargetAssignedToAccessibilityButton(null);
            return true;
        }
        if (componentId.equals(userState.getTargetAssignedToAccessibilityButton())) {
            return false;
        }
        userState.setTargetAssignedToAccessibilityButton(componentId);
        return true;
    }

    private boolean readUserRecommendedUiTimeoutSettingsLocked(AccessibilityUserState userState) {
        final int nonInteractiveUiTimeout = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_NON_INTERACTIVE_UI_TIMEOUT_MS, 0,
                userState.mUserId);
        final int interactiveUiTimeout = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_INTERACTIVE_UI_TIMEOUT_MS, 0,
                userState.mUserId);

        mProxyManager.updateTimeoutsIfNeeded(nonInteractiveUiTimeout, interactiveUiTimeout);
        if (nonInteractiveUiTimeout != userState.getUserNonInteractiveUiTimeoutLocked()
                || interactiveUiTimeout != userState.getUserInteractiveUiTimeoutLocked()) {
            userState.setUserNonInteractiveUiTimeoutLocked(nonInteractiveUiTimeout);
            userState.setUserInteractiveUiTimeoutLocked(interactiveUiTimeout);
            scheduleNotifyClientsOfServicesStateChangeLocked(userState);
            return true;
        }
        return false;
    }

    private boolean canRequestAndRequestsTouchExplorationLocked(
            AccessibilityServiceConnection service, AccessibilityUserState userState) {
        // Service not ready or cannot request the feature - well nothing to do.
        if (!service.canReceiveEventsLocked() || !service.mRequestTouchExplorationMode) {
            return false;
        }
        if (service.getServiceInfo().getResolveInfo().serviceInfo.applicationInfo.targetSdkVersion
                <= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            // Up to JB-MR1 we had a allowlist with services that can enable touch
            // exploration. When a service is first started we show a dialog to the
            // use to get a permission to allowlist the service.
            if (userState.mTouchExplorationGrantedServices.contains(service.mComponentName)) {
                return true;
            } else if (mEnableTouchExplorationDialog == null
                    || !mEnableTouchExplorationDialog.isShowing()) {
                mMainHandler.sendMessage(obtainMessage(
                        AccessibilityManagerService::showEnableTouchExplorationDialog,
                        this, service));
            }
        } else {
            // Starting in JB-MR2 we request an accessibility service to declare
            // certain capabilities in its meta-data to allow it to enable the
            // corresponding features.
            if ((service.getCapabilities()
                    & AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_TOUCH_EXPLORATION) != 0) {
                return true;
            }
        }
        return false;
    }

    @GuardedBy("mLock")
    private void updateMagnificationLocked(AccessibilityUserState userState) {
        if (userState.mUserId != mCurrentUserId) {
            return;
        }

        if (getUiAutomationManagerLocked(userState.mUserId).suppressingAccessibilityServicesLocked()
                && mMagnificationController.isFullScreenMagnificationControllerInitialized()) {
            getMagnificationController().getFullScreenMagnificationController().unregisterAll();
            return;
        }

        // Get all valid displays and register them if global magnification is enabled.
        // We would skip overlay display because it uses overlay window to simulate secondary
        // displays in one display. It's not a real display and there's no input events for it.
        final ArrayList<Display> displays = getValidDisplayList();
        if (userState.isMagnificationSingleFingerTripleTapEnabledLocked()
                || userState.isShortcutMagnificationEnabledLocked()) {
            for (int i = 0; i < displays.size(); i++) {
                final Display display = displays.get(i);
                getMagnificationController().getFullScreenMagnificationController().register(
                        display.getDisplayId());
            }
            return;
        }

        // Register if display has listening magnification services.
        for (int i = 0; i < displays.size(); i++) {
            final Display display = displays.get(i);
            final int displayId = display.getDisplayId();
            if (userHasListeningMagnificationServicesLocked(userState, displayId)) {
                getMagnificationController().getFullScreenMagnificationController().register(
                        displayId);
            } else if (mMagnificationController.isFullScreenMagnificationControllerInitialized()) {
                getMagnificationController().getFullScreenMagnificationController().unregister(
                        displayId);
            }
        }
    }

    private void updateMagnificationConnectionIfNeeded(AccessibilityUserState userState) {
        // Magnification connection should not be requested for visible background users.
        // (b/332222893)
        if (mUmi.isVisibleBackgroundFullUser(userState.mUserId)) {
            return;
        }

        final boolean shortcutEnabled = (userState.isShortcutMagnificationEnabledLocked()
                || userState.isMagnificationSingleFingerTripleTapEnabledLocked());

        final boolean connect = shortcutEnabled || userHasMagnificationServicesLocked(userState);

        getMagnificationConnectionManager().requestConnection(connect);
    }

    /**
     * Returns whether the specified user has any services that are capable of
     * controlling magnification.
     */
    private boolean userHasMagnificationServicesLocked(AccessibilityUserState userState) {
        final List<AccessibilityServiceConnection> services = userState.mBoundServices;
        for (int i = 0, count = services.size(); i < count; i++) {
            final AccessibilityServiceConnection service = services.get(i);
            if (mSecurityPolicy.canControlMagnification(service)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether the specified user has any services that are capable of
     * controlling magnification and are actively listening for magnification updates.
     */
    private boolean userHasListeningMagnificationServicesLocked(AccessibilityUserState userState,
            int displayId) {
        final List<AccessibilityServiceConnection> services = userState.mBoundServices;
        for (int i = 0, count = services.size(); i < count; i++) {
            final AccessibilityServiceConnection service = services.get(i);
            if (mSecurityPolicy.canControlMagnification(service)
                    && service.isMagnificationCallbackEnabled(displayId)) {
                return true;
            }
        }
        return false;
    }

    private void updateFingerprintGestureHandling(AccessibilityUserState userState) {
        final List<AccessibilityServiceConnection> services;
        synchronized (mLock) {
            services = userState.mBoundServices;
            if ((mFingerprintGestureDispatcher == null)
                    &&  mPackageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)) {
                // Only create the controller when a service wants to use the feature
                int numServices = services.size();
                for (int i = 0; i < numServices; i++) {
                    if (services.get(i).isCapturingFingerprintGestures()) {
                        IFingerprintService service = null;
                        final long identity = Binder.clearCallingIdentity();
                        try {
                            service = IFingerprintService.Stub.asInterface(
                                    ServiceManager.getService(Context.FINGERPRINT_SERVICE));
                        } finally {
                            Binder.restoreCallingIdentity(identity);
                        }
                        if (service != null) {
                            mFingerprintGestureDispatcher = new FingerprintGestureDispatcher(
                                    service, mContext.getResources(), mLock);
                            break;
                        }
                    }
                }
            }
        }
        if (mFingerprintGestureDispatcher != null) {
            mFingerprintGestureDispatcher.updateClientList(services);
        }
    }

    /**
     * Adds or removes shortcut targets based on other attributes in the UserState.
     * <P></P>
     * Any target is removed if it is no longer installed on device.
     * For software shortcuts,
     * the function also updates the availability of the a11y button for services that request it.
     * For quick settings shortcuts,
     * targets are added if their service is enabled and has a corresponding QS panel.
     */
    private void updateAccessibilityShortcutTargetsLocked(
            AccessibilityUserState userState, @UserShortcutType int shortcutType) {
        if (shortcutType == SOFTWARE) {
            // Update accessibility button availability.
            for (int i = userState.mBoundServices.size() - 1; i >= 0; i--) {
                final AccessibilityServiceConnection service = userState.mBoundServices.get(i);
                if (service.mRequestAccessibilityButton) {
                    service.notifyAccessibilityButtonAvailabilityChangedLocked(
                            service.isAccessibilityButtonAvailableLocked(userState));
                }
            }
        }

        // Remove targets that are no longer installed on device.
        final Set<String> currentTargets =
                userState.getShortcutTargetsLocked(shortcutType);
        currentTargets.removeIf(
                name -> !userState.isShortcutTargetInstalledLocked(name));
        currentTargets.removeIf(
                name -> !userState.isAccessibilityFeaturePermittedLocked(name));
        if (shortcutType == QUICK_SETTINGS) {
            // Add the target if the a11y service is enabled and the tile exist in QS panel
            Set<ComponentName> enabledServices = userState.getEnabledServicesLocked();
            Map<ComponentName, ComponentName> a11yFeatureToTileService =
                    userState.getA11yFeatureToTileService();
            Set<ComponentName> currentA11yTilesInQsPanel = userState.getA11yQsTilesInQsPanel();
            for (ComponentName enabledService : enabledServices) {
                ComponentName tileService =
                        a11yFeatureToTileService.getOrDefault(enabledService, null);
                if (tileService != null && currentA11yTilesInQsPanel.contains(tileService)) {
                    currentTargets.add(enabledService.flattenToString());
                }
            }
        }
        // Update targets in userState
        if (!userState.updateShortcutTargetsLocked(currentTargets, shortcutType)) {
            return;
        }
        // If there was a change to the targets in userState, save the new targets to Settings.
        persistShortcutTargetToSettingLocked(shortcutType,
                userState.mUserId, currentTargets);
        scheduleNotifyClientsOfServicesStateChangeLocked(userState);

        // Log new shortcut targets in VERBOSE
        Slog.v(LOG_TAG,
                "UserState shortcut targets: userId: " + userState.mUserId
                        + ", type: " + ShortcutUtils.convertToKey(shortcutType)
                        + ", targets: " + currentTargets);
    }

    private void updateShortcutTargetSets(AccessibilityUserState userState,
            Set<Pair<Set<String>, Integer>> targetSets) {
        boolean somethingChanged = false;
        for (Pair<Set<String>, Integer> pair : targetSets) {
            Set<String> targets = pair.first;
            int type = pair.second;
            if (userState.updateShortcutTargetsLocked(targets, type)) {
                somethingChanged = true;
                persistShortcutTargetToSettingLocked(type,
                        userState.mUserId, targets);
            }
        }
        if (somethingChanged) {
            scheduleNotifyClientsOfServicesStateChangeLocked(userState);
        }
    }

    /**
     * 1) Check if the service assigned to accessibility button target sdk version > Q.
     *    If it isn't, remove it from the list and associated setting.
     *    (It happens when an accessibility service package is downgraded.)
     * 2) For a service targeting sdk version > Q and requesting a11y button (without
     *    requiring a shortcut), it should be in the enabled list if it is assigned
     *    to the accessibility button.
     *    (It happens when an accessibility service package is same graded, and updated requesting
     *     a11y button flag)
     * 3) Check if an enabled service targeting sdk version > Q and requesting a11y
     *    button or requiring a shortcut is assigned to a shortcut. If it isn't,
     *    assigns it to the default shortcut option for that feature.
     *    (It happens when an enabled accessibility service package is upgraded.)
     *
     * @param packageName The package name to check, or {@code null} to check all services.
     * @param restoreFromSdkInt The target sdk version of the restored source device, or {@code 0}
     *                          if the caller is not related to the restore.
     */
    private void migrateAccessibilityButtonSettingsIfNecessaryLocked(
            AccessibilityUserState userState, @Nullable String packageName, int restoreFromSdkInt) {
        // No need to migrate settings if they are restored from a version after Q.
        if (restoreFromSdkInt > Build.VERSION_CODES.Q) {
            return;
        }
        final Set<String> buttonTargets =
                userState.getShortcutTargetsLocked(SOFTWARE);
        buttonTargets.removeIf(name -> {
            if (packageName != null && name != null && !name.contains(packageName)) {
                return false;
            }
            final ComponentName componentName = ComponentName.unflattenFromString(name);
            if (componentName == null) {
                return false;
            }
            final AccessibilityServiceInfo serviceInfo =
                    userState.getInstalledServiceInfoLocked(componentName);
            if (serviceInfo == null) {
                return false;
            }
            if (serviceInfo.getResolveInfo().serviceInfo.applicationInfo
                    .targetSdkVersion <= Build.VERSION_CODES.Q) {
                // A11y services targeting sdk version <= Q should not be in the list.
                Slog.v(LOG_TAG, "Legacy service " + componentName
                        + " should not in the button");
                return true;
            }
            final boolean requestA11yButton = (serviceInfo.flags
                    & FLAG_REQUEST_ACCESSIBILITY_BUTTON) != 0;
            final boolean requireShortcut = android.view.accessibility.Flags.newShortcutLifecycle()
                    && (serviceInfo.flags & FLAG_REQUIRE_SHORTCUT) != 0;
            if (requestA11yButton && !requireShortcut
                    && !userState.mEnabledServices.contains(componentName)) {
                // An a11y service targeting sdk version > Q and requesting a11y button (without
                // requiring a shortcut) and assigned to a11y btn should be in the enabled list.
                Slog.v(LOG_TAG, "Service requesting a11y button (without requiring a shortcut) "
                        + "and be assigned to the button" + componentName
                        + " should be enabled state");
                return true;
            }
            return false;
        });

        final Set<String> currentQsShortcutTargets = Collections.unmodifiableSet(
                userState.getShortcutTargetsLocked(QUICK_SETTINGS));
        final Set<String> newQsShortcutTargets = new ArraySet<>(currentQsShortcutTargets);
        final Set<String> shortcutTargets = userState.getShortcutTargetsLocked(ALL);
        userState.mEnabledServices.forEach(componentName -> {
            if (packageName != null && componentName != null
                    && !packageName.equals(componentName.getPackageName())) {
                return;
            }
            final AccessibilityServiceInfo serviceInfo =
                    userState.getInstalledServiceInfoLocked(componentName);
            if (serviceInfo == null) {
                return;
            }
            final boolean requestA11yButton = (serviceInfo.flags
                    & FLAG_REQUEST_ACCESSIBILITY_BUTTON) != 0;
            final boolean requireShortcut = android.view.accessibility.Flags.newShortcutLifecycle()
                    && (serviceInfo.flags & FLAG_REQUIRE_SHORTCUT) != 0;
            final int targetSdkVersion = serviceInfo.getResolveInfo()
                    .serviceInfo.applicationInfo.targetSdkVersion;
            final boolean supportsShortcutLifecycle = requestA11yButton || requireShortcut;
            if (targetSdkVersion <= Build.VERSION_CODES.Q || !supportsShortcutLifecycle) {
                return;
            }
            final String serviceName = componentName.flattenToString();
            if (TextUtils.isEmpty(serviceName)) {
                return;
            }
            if (doesShortcutTargetsStringContain(shortcutTargets, serviceName)) {
                return;
            }
            // For enabled a11y services targeting sdk version > Q and requesting a11y button or
            // requiring a shortcut, they should be assigned to a shortcut if they aren't already.
            Slog.v(LOG_TAG, "An enabled service requesting a11y button or requiring a shortcut "
                    + componentName + " should be assigned to the button or shortcut.");
            boolean hasQsTile = !TextUtils.isEmpty(serviceInfo.getTileServiceName());
            boolean isAccessibilityTool = serviceInfo.isAccessibilityTool();
            if (hasQsTile && isAccessibilityTool) {
                newQsShortcutTargets.add(serviceName);
            } else {
                buttonTargets.add(serviceName);
            }
        });

        boolean softwareShortcutChanged = userState.updateShortcutTargetsLocked(
                buttonTargets, SOFTWARE);
        boolean qsShortcutChanged = userState.updateShortcutTargetsLocked(
                newQsShortcutTargets, QUICK_SETTINGS);
        if (!softwareShortcutChanged && !qsShortcutChanged) {
            return;
        }

        // Update setting key with new value.
        if (softwareShortcutChanged) {
            persistShortcutTargetToSettingLocked(
                    SOFTWARE,
                    userState.mUserId, buttonTargets);
        }
        if (qsShortcutChanged) {
            persistShortcutTargetToSettingLocked(QUICK_SETTINGS,
                    userState.mUserId, newQsShortcutTargets);

            mMainHandler.sendMessage(obtainMessage(
                    AccessibilityManagerService::updateA11yTileServicesInQuickSettingsPanel,
                    this, newQsShortcutTargets, currentQsShortcutTargets, userState.mUserId));
        }
        scheduleNotifyClientsOfServicesStateChangeLocked(userState);
    }

    /**
     * Removes the shortcut target for an unbound service if it only requested the accessibility
     * button (FRAB) without requiring a shortcut (FRS).
     *
     * <p>This cleanup is necessary when a FRAB-only service (targeting SDK > Q) disables
     * itself (e.g., via {@link android.accessibilityservice.AccessibilityService#disableSelf()})
     * to avoid stale shortcut targets. Shortcuts for services requiring a shortcut (FRS) are
     * preserved to support their on-demand lifecycle.
     *
     * @param userState The accessibility user state.
     * @param service The unbound service.
     */
    private void removeShortcutTargetForUnboundServiceLocked(AccessibilityUserState userState,
            AccessibilityServiceConnection service) {
        if (service.mRequireShortcut
                || !service.mRequestAccessibilityButton
                || service.getServiceInfo().getResolveInfo().serviceInfo.applicationInfo
                .targetSdkVersion <= Build.VERSION_CODES.Q) {
            return;
        }

        enableShortcutsForTargetsInternal(false, ALL,
                Collections.singletonList(service.getComponentName().flattenToString()),
                userState.mUserId);
    }

    private void updateRecommendedUiTimeoutLocked(AccessibilityUserState userState) {
        int newNonInteractiveUiTimeout = userState.getUserNonInteractiveUiTimeoutLocked();
        int newInteractiveUiTimeout = userState.getUserInteractiveUiTimeoutLocked();
        // read from a11y services if user does not specify value
        if (newNonInteractiveUiTimeout == 0 || newInteractiveUiTimeout == 0) {
            int serviceNonInteractiveUiTimeout = 0;
            int serviceInteractiveUiTimeout = 0;
            final List<AccessibilityServiceConnection> services = userState.mBoundServices;
            for (int i = 0; i < services.size(); i++) {
                int timeout = services.get(i).getServiceInfo().getInteractiveUiTimeoutMillis();
                if (serviceInteractiveUiTimeout < timeout) {
                    serviceInteractiveUiTimeout = timeout;
                }
                timeout = services.get(i).getServiceInfo().getNonInteractiveUiTimeoutMillis();
                if (serviceNonInteractiveUiTimeout < timeout) {
                    serviceNonInteractiveUiTimeout = timeout;
                }
            }
            if (newNonInteractiveUiTimeout == 0) {
                newNonInteractiveUiTimeout = serviceNonInteractiveUiTimeout;
            }
            if (newInteractiveUiTimeout == 0) {
                newInteractiveUiTimeout = serviceInteractiveUiTimeout;
            }
        }
        userState.setNonInteractiveUiTimeoutLocked(newNonInteractiveUiTimeout);
        userState.setInteractiveUiTimeoutLocked(newInteractiveUiTimeout);
    }

    @Override
    public KeyEventDispatcher getKeyEventDispatcher() {
        if (mKeyEventDispatcher == null) {
            mKeyEventDispatcher = new KeyEventDispatcher(
                    mMainHandler, MainHandler.MSG_SEND_KEY_EVENT_TO_INPUT_FILTER, mLock,
                    mPowerManager);
        }
        return mKeyEventDispatcher;
    }

    @Override
    @SuppressWarnings("AndroidFrameworkPendingIntentMutability")
    public PendingIntent getPendingIntentActivity(Context context, int requestCode, Intent intent,
            int flags) {
        return PendingIntent.getActivity(context, requestCode, intent, flags);
    }

    /**
     * AIDL-exposed method to be called when the accessibility shortcut key is enabled. Requires
     * permission to write secure settings, since someone with that permission can enable
     * accessibility services themselves.
     *
     * @param targetName The flattened {@link ComponentName} string or the class name of a system
     *        class implementing a supported accessibility feature, or {@code null} if there's no
     *        specified target.
     */
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    @Override
    public void performAccessibilityShortcut(
            int displayId, @UserShortcutType int shortcutType, String targetName) {
        performAccessibilityShortcut_enforcePermission();
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".performAccessibilityShortcut",
                    FLAGS_ACCESSIBILITY_MANAGER, "targetName=" + targetName);
        }

        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::performAccessibilityShortcutInternal, this,
                displayId, shortcutType, targetName));
    }

    /**
     * Perform the accessibility shortcut action.
     *
     * @param shortcutType The shortcut type.
     * @param displayId The display id the shortcut is being performed from.
     * @param targetName The flattened {@link ComponentName} string or the class name of a system
     *        class implementing a supported accessibility feature, or {@code null} if there's no
     *        specified target.
     */
    private void performAccessibilityShortcutInternal(int displayId,
            @UserShortcutType int shortcutType, @Nullable String targetName) {
        int userId;
        synchronized (mLock) {
            userId = mCurrentUserId;
        }

        final List<String> shortcutTargets = getAccessibilityShortcutTargetsInternal(
                shortcutType, userId);
        // Show a tutorial dialog for the top row key type.
        if (shortcutType == TOP_ROW_KEY && shortcutTargets.isEmpty()) {
            showAccessibilityTargetsSelection(
                    displayId, shortcutType, getCurrentUserState().mUserId);
            return;
        }
        if (shortcutTargets.isEmpty()) {
            Slog.d(LOG_TAG, "No target to perform shortcut, shortcutType=" + shortcutType);
            return;
        }
        // In case the caller specified a target name
        if (targetName != null && !doesShortcutTargetsStringContain(shortcutTargets,
                targetName)) {
            Slog.v(LOG_TAG, "Perform shortcut failed, invalid target name:" + targetName);
            targetName = null;
        }
        if (targetName == null) {
            // In case there are many targets assigned to the given shortcut.
            if (shortcutTargets.size() > 1) {
                showAccessibilityTargetsSelection(
                        displayId, shortcutType, getCurrentUserState().mUserId);
                return;
            }
            targetName = shortcutTargets.get(0);
        }
        // In case user assigned magnification to the given shortcut.
        if (targetName.equals(MAGNIFICATION_CONTROLLER_NAME)) {
            final boolean enabled =
                    !getMagnificationController().getFullScreenMagnificationController()
                            .isActivated(displayId);
            logAccessibilityShortcutActivated(mContext, MAGNIFICATION_COMPONENT_NAME, shortcutType,
                    enabled);
            notifyMagnificationShortcutTriggered(displayId);
            return;
        }
        final ComponentName targetComponentName = ComponentName.unflattenFromString(targetName);
        if (targetComponentName == null) {
            Slog.d(LOG_TAG, "Perform shortcut failed, invalid target name:" + targetName);
            return;
        }

        // In case user assigned an accessibility framework feature to the given shortcut.
        if (performAccessibilityFrameworkFeature(displayId, targetComponentName, shortcutType)) {
            return;
        }
        // In case user assigned an accessibility shortcut target to the given shortcut.
        if (performAccessibilityShortcutTargetActivity(displayId, targetComponentName)) {
            logAccessibilityShortcutActivated(mContext, targetComponentName, shortcutType);
            return;
        }
        // in case user assigned an accessibility service to the given shortcut.
        if (performAccessibilityShortcutTargetService(
                displayId, shortcutType, targetComponentName)) {
            return;
        }
    }

    private boolean performAccessibilityFrameworkFeature(int displayId,
            ComponentName assignedTarget, @UserShortcutType int shortcutType) {
        final Map<ComponentName, FrameworkFeatureInfo> frameworkFeatureMap =
                AccessibilityShortcutController.getFrameworkShortcutFeaturesMap();
        if (!frameworkFeatureMap.containsKey(assignedTarget)) {
            return false;
        }
        final int userId;
        synchronized (mLock) {
            userId = mCurrentUserId;
        }
        final FrameworkFeatureInfo featureInfo = frameworkFeatureMap.get(assignedTarget);
        final SettingStringHelper setting = new SettingStringHelper(mContext.getContentResolver(),
                featureInfo.getSettingKey(), mCurrentUserId);

        if (featureInfo instanceof LaunchableFrameworkFeatureInfo) {
            logAccessibilityShortcutActivated(mContext, assignedTarget, shortcutType,
                    /* serviceEnabled= */ true);
            launchAccessibilityFrameworkFeature(displayId, assignedTarget);
            return true;
        }

        if (featureInfo instanceof ExtraDimFrameworkFeatureInfo) {
            boolean serviceEnabled =
                    ((ExtraDimFrameworkFeatureInfo) featureInfo)
                            .activateShortcut(mContext, userId);
            logAccessibilityShortcutActivated(mContext, assignedTarget, shortcutType,
                    serviceEnabled);
            return true;
        }

        // Assuming that the default state will be to have the feature off
        if (!TextUtils.equals(featureInfo.getSettingOnValue(), setting.read())) {
            logAccessibilityShortcutActivated(mContext, assignedTarget, shortcutType,
                    /* serviceEnabled= */ true);
            setting.write(featureInfo.getSettingOnValue());
        } else {
            logAccessibilityShortcutActivated(mContext, assignedTarget, shortcutType,
                    /* serviceEnabled= */ false);
            setting.write(featureInfo.getSettingOffValue());
        }
        return true;
    }

    private boolean performAccessibilityShortcutTargetActivity(int displayId,
            ComponentName assignedTarget) {
        synchronized (mLock) {
            final AccessibilityUserState userState = getCurrentUserStateLocked();
            for (int i = 0; i < userState.mInstalledShortcuts.size(); i++) {
                final AccessibilityShortcutInfo shortcutInfo = userState.mInstalledShortcuts.get(i);
                if (!shortcutInfo.getComponentName().equals(assignedTarget)) {
                    continue;
                }
                launchShortcutTargetActivity(displayId, assignedTarget);
                return true;
            }
        }
        return false;
    }

    /**
     * Perform accessibility service shortcut action.
     *
     * 1) For services targeting SDK version <= Q:
     *    a) Hardware shortcut: Toggles the service ON/OFF.
     *    b) Software shortcut: Sends callback to service if bound and button requested.
     *
     * 2) For services targeting SDK version > Q:
     *    a) Pure Toggle Model (Does not request Accessibility Button OR only requires shortcut):
     *       Toggles the service ON/OFF.
     *    b) Callback & Control Model (Requests Accessibility Button or has both flags):
     *       - Turns ON the service if it is not enabled (For Hardware shortcut,
     *         or if it has both flags).
     *       - Sends callbacks to the service if it is bound and running.
     */
    private boolean performAccessibilityShortcutTargetService(int displayId,
            @UserShortcutType int shortcutType, ComponentName assignedTarget) {
        synchronized (mLock) {
            final AccessibilityUserState userState = getCurrentUserStateLocked();
            final AccessibilityServiceInfo installedServiceInfo =
                    userState.getInstalledServiceInfoLocked(assignedTarget);
            if (installedServiceInfo == null) {
                Slog.d(LOG_TAG, "Perform shortcut failed, invalid component name:"
                        + assignedTarget);
                return false;
            }

            final AccessibilityServiceConnection serviceConnection =
                    userState.getServiceConnectionLocked(assignedTarget);
            final int targetSdk = installedServiceInfo.getResolveInfo()
                    .serviceInfo.applicationInfo.targetSdkVersion;
            final boolean requestA11yButton = (installedServiceInfo.flags
                    & FLAG_REQUEST_ACCESSIBILITY_BUTTON) != 0;
            final boolean requireShortcut = android.view.accessibility.Flags.newShortcutLifecycle()
                    && (installedServiceInfo.flags & FLAG_REQUIRE_SHORTCUT) != 0;

            final boolean isLegacyService = targetSdk <= Build.VERSION_CODES.Q;
            final boolean isPureToggleService = !isLegacyService && !requestA11yButton;
            final boolean isCallbackAndControlService = !isLegacyService && requestA11yButton;

            // Toggle the service ON/OFF (Toggle Model)
            final boolean shouldToggleService = (isLegacyService && shortcutType == HARDWARE)
                    || isPureToggleService;
            if (shouldToggleService) {
                if (serviceConnection == null) {
                    logAccessibilityShortcutActivated(mContext, assignedTarget, shortcutType,
                            /* serviceEnabled= */ true);
                    enableAccessibilityServiceLocked(assignedTarget, mCurrentUserId);

                } else {
                    logAccessibilityShortcutActivated(mContext, assignedTarget, shortcutType,
                            /* serviceEnabled= */ false);
                    disableAccessibilityServiceLocked(assignedTarget, mCurrentUserId);
                }
                return true;
            }

            // Enable the service if it is not already running (Callback Model)
            final boolean shouldEnableService = isCallbackAndControlService
                    && (shortcutType == HARDWARE || requireShortcut);
            if (shouldEnableService) {
                if (!userState.getEnabledServicesLocked().contains(assignedTarget)) {
                    enableAccessibilityServiceLocked(assignedTarget, mCurrentUserId);
                    return true;
                }
            }
            // Callbacks to a11y service if it's bound and requests a11y button.
            // For services with new shortcut lifecycle, they also need to request the button
            // to receive callbacks; otherwise they use the toggle model and don't reach here.
            if (serviceConnection == null
                    || !userState.mBoundServices.contains(serviceConnection)
                    || !serviceConnection.mRequestAccessibilityButton) {
                Slog.d(LOG_TAG, "Perform shortcut failed, service is not ready:"
                        + assignedTarget);
                return false;
            }
            // ServiceConnection means service enabled.
            logAccessibilityShortcutActivated(mContext, assignedTarget, shortcutType,
                    /* serviceEnabled= */ true);
            serviceConnection.notifyAccessibilityButtonClickedLocked(displayId);
            return true;
        }
    }

    private void launchAccessibilityFrameworkFeature(int displayId, ComponentName assignedTarget) {
        if (assignedTarget.equals(ACCESSIBILITY_HEARING_AIDS_COMPONENT_NAME)) {
            launchHearingDevicesDialog();
        }
    }

    /**
     * Turns on or off a shortcut type of the accessibility features. The {@code shortcutTypes} is a
     * flag that contains values defined in the
     * {@link ShortcutConstants.USER_SHORTCUT_TYPES}.
     */
    @Hide
    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public void enableShortcutsForTargets(
            boolean enable, @UserShortcutType int shortcutTypes,
            @NonNull List<String> shortcutTargets, @UserIdInt int userId) {
        enableShortcutsForTargets_enforcePermission();

        enableShortcutsForTargetsInternal(enable, shortcutTypes, shortcutTargets, userId);
    }

    private void enableShortcutsForTargetsInternal(
            boolean enable, @UserShortcutType int shortcutTypes,
            @NonNull List<String> shortcutTargets, @UserIdInt int userId) {
        for (int shortcutType : USER_SHORTCUT_TYPES) {
            if ((shortcutTypes & shortcutType) == shortcutType) {
                enableShortcutForTargets(enable, shortcutType, shortcutTargets, userId);
            }
        }
    }

    private void enableShortcutForTargets(
            boolean enable, @UserShortcutType int shortcutType,
            @NonNull List<String> shortcutTargets, @UserIdInt int userId) {
        Slog.d(LOG_TAG,
                "enableShortcutForTargets: enable " + enable + ", shortcutType: " + shortcutType
                        + ", shortcutTargets: " + shortcutTargets + ", userId: " + userId);

        if (shortcutType == UserShortcutType.KEY_GESTURE) {
            if (!enableSelectToSpeakKeyGestures() && shortcutTargets.contains(
                    getTargetNameFromKeyGestureType(
                            KeyGestureEvent.KEY_GESTURE_TYPE_ACTIVATE_SELECT_TO_SPEAK
            ))) {
                Slog.w(LOG_TAG,
                        "KEY_GESTURE type select to speak shortcuts are disabled by feature "
                                + "flag");
                return;
            }
        }

        final String shortcutTypeSettingKey = ShortcutUtils.convertToKey(shortcutType);
        if (shortcutType == UserShortcutType.TRIPLETAP) {
            for (String target : shortcutTargets) {
                if (MAGNIFICATION_CONTROLLER_NAME.equals(target)) {
                    persistIntToSetting(
                            userId,
                            shortcutTypeSettingKey,
                            enable ? AccessibilityUtils.State.ON : AccessibilityUtils.State.OFF);
                } else {
                    Slog.w(LOG_TAG,
                            "Triple tap or two-fingers double-tap is not supported for " + target);
                }
            }
            return;
        }
        Set<String> validNewTargets;
        Set<String> currentTargets;

        Map<ComponentName, ComponentName> featureToTileMap =
                getA11yFeatureToTileMapInternal(userId);
        synchronized (mLock) {
            AccessibilityUserState userState = getUserStateLocked(userId);
            currentTargets =
                    ShortcutUtils.getShortcutTargetsFromSettings(mContext, shortcutType, userId);

            Set<String> newTargets = new ArraySet<>(currentTargets);
            if (enable) {
                newTargets.addAll(shortcutTargets);
            } else {
                newTargets.removeAll(shortcutTargets);
            }
            validNewTargets = newTargets;

            // filter out targets that doesn't have qs shortcut
            if (shortcutType == QUICK_SETTINGS) {
                validNewTargets = newTargets.stream().filter(target -> {
                    ComponentName targetComponent = ComponentName.unflattenFromString(target);
                    return featureToTileMap.containsKey(targetComponent);
                }).collect(Collectors.toUnmodifiableSet());
            }

            if (currentTargets.equals(validNewTargets)) {
                Slog.d(LOG_TAG, "shortcutTargets are the same: skip modifying: target: %s, "
                        + validNewTargets + ", shortcutType: " + shortcutType + ", userId: "
                        + userId);
                return;
            }
            Slog.d(LOG_TAG, "writing new shortcut targets: target: " + validNewTargets
                    + ", shortcutType: " + shortcutType + ", userId: " + userId);

            persistShortcutTargetToSettingLocked(
                    shortcutType,
                    userId,
                    validNewTargets
            );

            if (shortcutType == QUICK_SETTINGS) {
                int numOfFeatureChanged = Math.abs(currentTargets.size() - validNewTargets.size());
                logMetricForQsShortcutConfiguration(enable, numOfFeatureChanged);
                if (!Flags.managerLifecycleUserChange()) {
                    userState.updateShortcutTargetsLocked(validNewTargets, shortcutType);
                    scheduleNotifyClientsOfServicesStateChangeLocked(userState);
                    onUserStateChangedLocked(userState);
                }
            }
            if (Flags.managerLifecycleUserChange()) {
                userState.updateShortcutTargetsLocked(validNewTargets, shortcutType);
                scheduleNotifyClientsOfServicesStateChangeLocked(userState);
                onUserStateChangedLocked(userState);
            }
        }
        final long identity = Binder.clearCallingIdentity();
        try {
            ShortcutUtils.updateInvisibleToggleAccessibilityServiceEnableState(
                    mContext, new ArraySet<>(shortcutTargets), userId);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }

        // Add or Remove tile in QS Panel
        if (shortcutType == QUICK_SETTINGS) {
            mMainHandler.sendMessage(obtainMessage(
                    AccessibilityManagerService::updateA11yTileServicesInQuickSettingsPanel,
                    this, validNewTargets, currentTargets, userId));
        }

        if (!enable) {
            return;
        }
        if (shortcutType == HARDWARE) {
            skipVolumeShortcutDialogTimeoutRestriction(userId);
            persistIntToSetting(
                    userId,
                    Settings.Secure.ACCESSIBILITY_SHORTCUT_DIALOG_SHOWN,
                    AccessibilityShortcutController.DialogStatus.SHOWN
            );
        } else if (shortcutType == SOFTWARE) {
            // Update the A11y FAB size to large when the Magnification shortcut is
            // enabled and the user hasn't changed the floating button size
            if (shortcutTargets.contains(MAGNIFICATION_CONTROLLER_NAME)
                    && Settings.Secure.getIntForUser(mContext.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_FLOATING_MENU_SIZE,
                    FloatingMenuSize.UNKNOWN, userId) == FloatingMenuSize.UNKNOWN) {
                persistIntToSetting(
                        userId,
                        Settings.Secure.ACCESSIBILITY_FLOATING_MENU_SIZE,
                        FloatingMenuSize.LARGE);
            }
        }
    }

    /**
     * Add or remove the TileServices of the a11y features in the Quick Settings panel based on the
     * changes in the new targets and current targets.
     *
     * <p>
     * The framework tiles implemented in the SysUi are automatically added/removed via the
     * SystemUI's AutoAddable framework. This method only handles updating the TileServices
     * provided by AccessibilityService or Accessibility Activity.
     * </p>
     *
     * @see com.android.systemui.qs.pipeline.domain.model.AutoAddable AutoAddable QS Tiles
     */
    private void updateA11yTileServicesInQuickSettingsPanel(
            Set<String> newQsTargets,
            Set<String> currentQsTargets, @UserIdInt int userId) {
        Slog.d(LOG_TAG, "updateA11yTileServicesInQuickSettingsPanel: newQsTargets: " + newQsTargets
                + " , currentQsTargets: " + currentQsTargets + ", userId: " + userId);
        // Call StatusBarManager to add/remove tiles
        final StatusBarManagerInternal statusBarManagerInternal =
                LocalServices.getService(StatusBarManagerInternal.class);
        // In case it's not initialized yet
        if (statusBarManagerInternal == null) {
            Slog.d(LOG_TAG,
                    "statusBarManager is not yet initialized");
            return;
        }

        Map<ComponentName, ComponentName> a11yFeatureToTileMap =
                getA11yFeatureToTileMapInternal(userId);
        Set<String> targetWithNoTile = new ArraySet<>();

        // Add TileServices to QS Panel that are added to the new targets
        newQsTargets.stream()
                .filter(target -> !currentQsTargets.contains(target))
                .forEach(
                        target -> {
                            ComponentName targetComponent =
                                    ComponentName.unflattenFromString(target);
                            if (targetComponent == null
                                    || !a11yFeatureToTileMap.containsKey(targetComponent)) {
                                targetWithNoTile.add(target);
                                return;
                            }

                            if (ShortcutConstants.A11Y_FEATURE_TO_FRAMEWORK_TILE.containsKey(
                                    targetComponent)) {
                                // a11y framework tile is handled by the SysUi autoaddable framework
                                return;
                            }
                            statusBarManagerInternal.addQsTileToFrontOrEnd(
                                    a11yFeatureToTileMap.get(targetComponent), /* end= */ true);
                        }
                );

        // Remove TileServices from QS Panel that are no longer in the new targets.
        currentQsTargets.stream()
                .filter(target -> !newQsTargets.contains(target))
                .forEach(
                        target -> {
                            ComponentName targetComponent =
                                    ComponentName.unflattenFromString(target);
                            if (targetComponent == null
                                    || !a11yFeatureToTileMap.containsKey(targetComponent)) {
                                targetWithNoTile.add(target);
                                return;
                            }

                            if (ShortcutConstants.A11Y_FEATURE_TO_FRAMEWORK_TILE.containsKey(
                                    targetComponent)) {
                                // a11y framework tile is handled by the SysUi autoaddable framework
                                return;
                            }
                            statusBarManagerInternal.removeQsTile(
                                    a11yFeatureToTileMap.get(targetComponent));
                        }
                );

        if (!targetWithNoTile.isEmpty()) {
            Slog.e(LOG_TAG,
                    "Unable to add/remove Tiles for a11y features: " + targetWithNoTile
                            + "as the Tiles aren't provided");
        }
    }

    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public Bundle getA11yFeatureToTileMap(@UserIdInt int userId) {
        getA11yFeatureToTileMap_enforcePermission();
        Bundle bundle = new Bundle();
        Map<ComponentName, ComponentName> a11yFeatureToTile =
                getA11yFeatureToTileMapInternal(userId);
        for (Map.Entry<ComponentName, ComponentName> entry : a11yFeatureToTile.entrySet()) {
            bundle.putParcelable(entry.getKey().flattenToString(), entry.getValue());
        }
        return bundle;
    }



    /**
     * Returns accessibility feature's component and the provided tile map. This includes the
     * TileService provided by the AccessibilityService or Accessibility Activity and the tile
     * component provided by the framework's feature.
     *
     * @return a map of a feature's component name, and its provided tile's component name. The
     * returned map's keys and values are not null. If a feature doesn't provide a tile, it won't
     * have an entry in this map.
     *
     * @see ShortcutConstants.A11Y_FEATURE_TO_FRAMEWORK_TILE
     */
    @NonNull
    private Map<ComponentName, ComponentName> getA11yFeatureToTileMapInternal(
            @UserIdInt int userId) {
        final Map<ComponentName, ComponentName> a11yFeatureToTileService;
        Map<ComponentName, ComponentName> a11yFeatureToTile = new ArrayMap<>();
        final int resolvedUserId;

        synchronized (mLock) {
            resolvedUserId = mSecurityPolicy
                    .resolveCallingUserIdEnforcingPermissionsLocked(userId);
            AccessibilityUserState userState = getUserStateLocked(resolvedUserId);
            a11yFeatureToTileService = userState.getA11yFeatureToTileService();
        }
        final boolean shouldFilterAppAccess = Binder.getCallingPid() != OWN_PROCESS_ID;
        final int callingUid = Binder.getCallingUid();
        final PackageManagerInternal pm = LocalServices.getService(
                PackageManagerInternal.class);

        for (Map.Entry<ComponentName, ComponentName> entry :
                a11yFeatureToTileService.entrySet()) {
            if (shouldFilterAppAccess
                    && pm.filterAppAccess(
                    entry.getKey().getPackageName(), callingUid, resolvedUserId)) {
                continue;
            }
            a11yFeatureToTile.put(entry.getKey(), entry.getValue());
        }

        a11yFeatureToTile.putAll(ShortcutConstants.A11Y_FEATURE_TO_FRAMEWORK_TILE);
        return a11yFeatureToTile;
    }

    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public List<String> getAccessibilityShortcutTargets(@UserShortcutType int shortcutType,
            int userId) {
        getAccessibilityShortcutTargets_enforcePermission();
        if (userId == UserHandle.USER_CURRENT) {
            synchronized (mLock) {
                userId = mCurrentUserId;
            }
        }
        Slog.d(LOG_TAG, ".getAccessibilityShortcutTargets {shortcutType="
                + shortcutType + ", userId=" + userId + "}");
        return getAccessibilityShortcutTargetsInternal(shortcutType, userId);
    }

    private List<String> getAccessibilityShortcutTargetsInternal(
            @UserShortcutType int shortcutType, int userId) {
        synchronized (mLock) {
            final AccessibilityUserState userState = getUserStateLocked(userId);
            final ArrayList<String> shortcutTargets = new ArrayList<>(
                    userState.getShortcutTargetsLocked(shortcutType));
            if (shortcutType != SOFTWARE) {
                return shortcutTargets;
            }
            // Adds legacy a11y services requesting a11y button into the list.
            for (int i = userState.mBoundServices.size() - 1; i >= 0; i--) {
                final AccessibilityServiceConnection service = userState.mBoundServices.get(i);
                if (!service.mRequestAccessibilityButton
                        || service.getServiceInfo().getResolveInfo().serviceInfo.applicationInfo
                        .targetSdkVersion > Build.VERSION_CODES.Q) {
                    continue;
                }
                final String serviceName = service.getComponentName().flattenToString();
                if (!TextUtils.isEmpty(serviceName)) {
                    shortcutTargets.add(serviceName);
                }
            }
            userState.updateShortcutTargetsLocked(Set.copyOf(shortcutTargets), shortcutType);
            return shortcutTargets;
        }
    }

    @Override
    public boolean enableTrustedAccessibilityService(
            @NonNull ComponentName trustedAccessibilityService, @UserIdInt int userId) {
        if (!android.view.accessibility.Flags.enableTrustedAccessibilityServiceApi()) {
            return false;
        }
        if (!mSecurityPolicy.isValidPackageForUid(
                trustedAccessibilityService.getPackageName(), getCallingUid())) {
            return false;
        }
        synchronized (mLock) {
            final int resolvedUserId = mSecurityPolicy
                    .resolveCallingUserIdEnforcingPermissionsLocked(userId);
            if (resolvedUserId != mCurrentUserId) {
                return false;
            }
            final AccessibilityServiceInfo info = getCurrentUserStateLocked()
                    .getInstalledServiceInfoLocked(trustedAccessibilityService);
            if (info != null && isAccessibilityServicePreinstalledAndTrusted(info)) {
                enableAccessibilityServiceLocked(trustedAccessibilityService, resolvedUserId);
                return true;
            }
            return false;
        }
    }

    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public void setTrustedAccessibilityServiceForTesting(
            @Nullable ComponentName trustedAccessibilityService) {
        setTrustedAccessibilityServiceForTesting_enforcePermission();
        if (!android.view.accessibility.Flags.enableTrustedAccessibilityServiceApi()) {
            return;
        }
        mTrustedAccessibilityServiceForTesting = trustedAccessibilityService;
    }

    /**
     * Enables accessibility service specified by {@code componentName} for the {@code userId}.
     */
    private void enableAccessibilityServiceLocked(ComponentName componentName, int userId) {
        Set<ComponentName> enabledServices = new ArraySet<>();
        readComponentNamesFromSettingLocked(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                userId, enabledServices);
        enabledServices.add(componentName);
        persistComponentNamesToSettingLocked(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                enabledServices, userId);

        AccessibilityUserState userState = getUserStateLocked(userId);
        if (userState.mEnabledServices.add(componentName)) {
            onUserStateChangedLocked(userState);
        }
    }

    /**
     * Disables accessibility service specified by {@code componentName} for the {@code userId}.
     */
    @VisibleForTesting
    void disableAccessibilityServiceLocked(ComponentName componentName, int userId) {
        Set<ComponentName> enabledServices = new ArraySet<>();
        readComponentNamesFromSettingLocked(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                userId, enabledServices);
        enabledServices.remove(componentName);
        persistComponentNamesToSettingLocked(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                enabledServices, userId);

        AccessibilityUserState userState = getUserStateLocked(userId);
        if (userState.mEnabledServices.remove(componentName)) {
            onUserStateChangedLocked(userState);
        }
    }

    @Override
    public void sendAccessibilityEventForCurrentUserLocked(AccessibilityEvent event) {
        if (event.getWindowChanges() == AccessibilityEvent.WINDOWS_CHANGE_ADDED) {
            // We need to ensure the window is available before sending pending
            // window_state_changed events.
            sendPendingWindowStateChangedEventsForAvailableWindowLocked(event.getRealWindowId());
        }
        sendAccessibilityEventLocked(event, mCurrentUserId);
    }

    private void sendAccessibilityEventLocked(AccessibilityEvent event, int userId) {
        // Resync to avoid calling out with the lock held
        event.setEventTime(SystemClock.uptimeMillis());
        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::sendAccessibilityEvent,
                this, event, userId));
    }

    /**
     * AIDL-exposed method. System only.
     * Inform accessibility that a fingerprint gesture was performed
     *
     * @param gestureKeyCode The key code corresponding to the fingerprint gesture.
     * @return {@code true} if accessibility consumes the fingerprint gesture, {@code false} if it
     * doesn't.
     */
    @Override
    @RequiresNoPermission
    public boolean sendFingerprintGesture(int gestureKeyCode) {
        if (mTraceManager.isA11yTracingEnabledForTypes(
                FLAGS_ACCESSIBILITY_MANAGER | FLAGS_FINGERPRINT)) {
            mTraceManager.logTrace(LOG_TAG + ".sendFingerprintGesture",
                    FLAGS_ACCESSIBILITY_MANAGER | FLAGS_FINGERPRINT,
                    "gestureKeyCode=" + gestureKeyCode);
        }

        synchronized(mLock) {
            if (UserHandle.getAppId(Binder.getCallingUid()) != Process.SYSTEM_UID) {
                // TODO(b/333547153) remove the AIDL definitions for these functions that are
                // restricted to system server and move them to AccessibilityManagerInternal.
                throw new SecurityException("Only SYSTEM can call sendFingerprintGesture");
            }
        }
        if (mFingerprintGestureDispatcher == null) {
            return false;
        }
        return mFingerprintGestureDispatcher.onFingerprintGesture(gestureKeyCode);
    }

    /**
     * AIDL-exposed method. System only.
     * Gets accessibility window id from window token.
     *
     * @param windowToken Window token to get accessibility window id.
     * @return Accessibility window id for the window token. Returns -1 if no such token is
     *   registered.
     */
    @Override
    @RequiresNoPermission
    public int getAccessibilityWindowId(@Nullable IBinder windowToken) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".getAccessibilityWindowId",
                    FLAGS_ACCESSIBILITY_MANAGER, "windowToken=" + windowToken);
        }

        synchronized (mLock) {
            if (UserHandle.getAppId(Binder.getCallingUid()) != Process.SYSTEM_UID) {
                throw new SecurityException("Only SYSTEM can call getAccessibilityWindowId");
            }

            return mA11yWindowManager.findWindowIdLocked(mCurrentUserId, windowToken);
        }
    }

    /**
     * Get the recommended timeout of interactive controls and non-interactive controls.
     *
     * @return A long for pair of {@code int}s. First integer for interactive one, and second
     * integer for non-interactive one.
     */
    @Override
    @RequiresNoPermission
    public long getRecommendedTimeoutMillis() {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(
                    LOG_TAG + ".getRecommendedTimeoutMillis", FLAGS_ACCESSIBILITY_MANAGER);
        }

        synchronized(mLock) {
            final int deviceId = mProxyManager.getFirstDeviceIdForUidLocked(
                    Binder.getCallingUid());
            if (mProxyManager.isProxyedDeviceId(deviceId)) {
                return mProxyManager.getRecommendedTimeoutMillisLocked(deviceId);
            } else {
                final AccessibilityUserState userState = getCurrentUserStateLocked();
                return getRecommendedTimeoutMillisLocked(userState);
            }
        }
    }

    private long getRecommendedTimeoutMillisLocked(AccessibilityUserState userState) {
        return IntPair.of(userState.getInteractiveUiTimeoutLocked(),
                userState.getNonInteractiveUiTimeoutLocked());
    }

    @Override
    @EnforcePermission(STATUS_BAR_SERVICE)
    public void setMagnificationConnection(
            IMagnificationConnection connection) throws RemoteException {
        setMagnificationConnection_enforcePermission();
        if (mTraceManager.isA11yTracingEnabledForTypes(
                FLAGS_ACCESSIBILITY_MANAGER | FLAGS_MAGNIFICATION_CONNECTION)) {
            mTraceManager.logTrace(LOG_TAG + ".setMagnificationConnection",
                    FLAGS_ACCESSIBILITY_MANAGER | FLAGS_MAGNIFICATION_CONNECTION,
                    "connection=" + connection);
        }

        getMagnificationConnectionManager().setConnection(connection);

        if (connection == null
                && mMagnificationController.isFullScreenMagnificationControllerInitialized()) {
            // Since the connection does not exist, the system ui cannot provide the border
            // implementation for fullscreen magnification. So we call reset to deactivate the
            // fullscreen magnification to prevent the magnified but no border situation.
            final ArrayList<Display> displays = getValidDisplayList();
            for (int i = 0; i < displays.size(); i++) {
                final Display display = displays.get(i);
                getMagnificationController().getFullScreenMagnificationController()
                        .reset(display.getDisplayId(), false);
            }
        }
    }

    /**
     * Getter of {@link MagnificationConnectionManager}.
     *
     * @return MagnificationManager
     */
    public MagnificationConnectionManager getMagnificationConnectionManager() {
        synchronized (mLock) {
            return mMagnificationController.getMagnificationConnectionManager();
        }
    }

    /**
     * Getter of {@link MagnificationController}.
     *
     * @return MagnificationController
     */
    MagnificationController getMagnificationController() {
        return mMagnificationController;
    }

    @Override
    @RequiresNoPermission
    public void associateEmbeddedHierarchy(@NonNull IBinder host, @NonNull IBinder embedded) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".associateEmbeddedHierarchy",
                    FLAGS_ACCESSIBILITY_MANAGER, "host=" + host + ";embedded=" + embedded);
        }

        synchronized (mLock) {
            mA11yWindowManager.associateEmbeddedHierarchyLocked(host, embedded);
        }
    }

    @Override
    @RequiresNoPermission
    public void disassociateEmbeddedHierarchy(@NonNull IBinder token) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".disassociateEmbeddedHierarchy",
                    FLAGS_ACCESSIBILITY_MANAGER, "token=" + token);
        }

        synchronized (mLock) {
            mA11yWindowManager.disassociateEmbeddedHierarchyLocked(token);
        }
    }

    /**
     * Gets the stroke width of the focus rectangle.
     * @return The stroke width.
     */
    @Override
    @RequiresNoPermission
    public int getFocusStrokeWidth() {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".getFocusStrokeWidth", FLAGS_ACCESSIBILITY_MANAGER);
        }
        synchronized (mLock) {
            final int deviceId = mProxyManager.getFirstDeviceIdForUidLocked(
                    Binder.getCallingUid());
            if (mProxyManager.isProxyedDeviceId(deviceId)) {
                return mProxyManager.getFocusStrokeWidthLocked(deviceId);
            }
            final AccessibilityUserState userState = getCurrentUserStateLocked();

            return userState.getFocusStrokeWidthLocked();
        }
    }

    /**
     * Gets the color of the focus rectangle.
     * @return The color.
     */
    @Override
    @RequiresNoPermission
    public int getFocusColor() {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".getFocusColor", FLAGS_ACCESSIBILITY_MANAGER);
        }
        synchronized (mLock) {
            final int deviceId = mProxyManager.getFirstDeviceIdForUidLocked(
                    Binder.getCallingUid());
            if (mProxyManager.isProxyedDeviceId(deviceId)) {
                return mProxyManager.getFocusColorLocked(deviceId);
            }
            final AccessibilityUserState userState = getCurrentUserStateLocked();

            return userState.getFocusColorLocked();
        }
    }

    /**
     * Gets the status of the audio description preference.
     * @return {@code true} if the audio description is enabled, {@code false} otherwise.
     */
    @Override
    @RequiresNoPermission
    public boolean isAudioDescriptionByDefaultEnabled() {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".isAudioDescriptionByDefaultEnabled",
                    FLAGS_ACCESSIBILITY_MANAGER);
        }
        synchronized (mLock) {
            final AccessibilityUserState userState = getCurrentUserStateLocked();

            return userState.isAudioDescriptionByDefaultEnabledLocked();
        }
    }

    /**
     * Sets the {@link AccessibilityWindowAttributes} to the window associated with the given
     * window id.
     *
     * @param displayId The display id of the window.
     * @param windowId The id of the window
     * @param userId The user id.
     * @param attributes The accessibility window attributes.
     */
    @Override
    @RequiresNoPermission
    public void setAccessibilityWindowAttributes(int displayId, int windowId, int userId,
            AccessibilityWindowAttributes attributes) {
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_MANAGER)) {
            mTraceManager.logTrace(LOG_TAG + ".setAccessibilityWindowAttributes",
                    FLAGS_ACCESSIBILITY_MANAGER);
        }
        mA11yWindowManager.setAccessibilityWindowAttributes(displayId, windowId, userId,
                attributes);
    }

    @Override
    @EnforcePermission(SET_SYSTEM_AUDIO_CAPTION)
    public void setSystemAudioCaptioningEnabled(boolean isEnabled, int userId) {
        setSystemAudioCaptioningEnabled_enforcePermission();
        mCaptioningManagerImpl.setSystemAudioCaptioningEnabled(isEnabled, userId);
    }

    @Override
    @RequiresNoPermission
    public boolean isSystemAudioCaptioningUiEnabled(int userId) {
        return mCaptioningManagerImpl.isSystemAudioCaptioningUiEnabled(userId);
    }

    @Override
    @EnforcePermission(SET_SYSTEM_AUDIO_CAPTION)
    public void setSystemAudioCaptioningUiEnabled(boolean isEnabled, int userId) {
        setSystemAudioCaptioningUiEnabled_enforcePermission();
        mCaptioningManagerImpl.setSystemAudioCaptioningUiEnabled(isEnabled, userId);
    }

    @Override
    public boolean registerProxyForDisplay(IAccessibilityServiceClient client, int displayId)
            throws RemoteException {
        mSecurityPolicy.checkForAccessibilityPermissionOrDisplayOwnership(displayId);
        enforceCurrentUserIfVisibleBackgroundEnabled();
        if (client == null) {
            return false;
        }
        if (displayId < 0) {
            throw new IllegalArgumentException("The display id " + displayId + " is invalid.");
        }
        if (!isTrackedDisplay(displayId)) {
            throw new IllegalArgumentException("The display " + displayId + " does not exist or is"
                    + " not tracked by accessibility.");
        }
        if (mProxyManager.isProxyedDisplay(displayId)) {
            throw new IllegalArgumentException("The display " + displayId + " is already being"
                    + " proxy-ed");
        }

        final long identity = Binder.clearCallingIdentity();
        try {
            mProxyManager.registerProxy(client, displayId, sIdCounter++, mSecurityPolicy,
                    this, getTraceManager(), mWindowManagerService);

            synchronized (mLock) {
                notifyClearAccessibilityCacheLocked();
            }
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return true;
    }

    @Override
    public boolean unregisterProxyForDisplay(int displayId) {
        mSecurityPolicy.checkForAccessibilityPermissionOrDisplayOwnership(displayId);
        final long identity = Binder.clearCallingIdentity();
        try {
            return mProxyManager.unregisterProxy(displayId);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    public boolean isDisplayProxyed(int displayId) {
        return mProxyManager.isProxyedDisplay(displayId);
    }

    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public boolean startFlashNotificationSequence(String opPkg, @FlashNotificationReason int reason,
            IBinder token) {
        startFlashNotificationSequence_enforcePermission();
        return mFlashNotificationsController.startFlashNotificationSequence(opPkg, reason, token);
    }

    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public boolean stopFlashNotificationSequence(String opPkg) {
        stopFlashNotificationSequence_enforcePermission();
        return mFlashNotificationsController.stopFlashNotificationSequence(opPkg);
    }

    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public boolean startFlashNotificationEvent(String opPkg, @FlashNotificationReason int reason,
            String reasonPkg) {
        startFlashNotificationEvent_enforcePermission();
        return mFlashNotificationsController.startFlashNotificationEvent(opPkg, reason, reasonPkg);
    }

    @Override
    @RequiresNoPermission
    public boolean isAccessibilityServiceTargetAllowed(AccessibilityServiceInfo info, int userId) {
        synchronized (mLock) {
            final AccessibilityUserState userState = getUserStateLocked(userId);
            return userState.isAccessibilityFeaturePermittedLocked(
                    info.getComponentName().flattenToString());
        }
    }

    @Override
    @RequiresNoPermission
    public boolean sendRestrictedDialogIntent(AccessibilityServiceInfo info, int userId) {
        // The accessibility service is allowed. Don't show the restricted dialog.
        if (isAccessibilityServiceTargetAllowed(info, userId)) {
            return false;
        }

        final String packageName = info.getComponentName().getPackageName();
        final int uid = info.getResolveInfo().serviceInfo.applicationInfo.uid;
        final EnforcedAdmin admin =
                RestrictedLockUtilsInternal.checkIfAccessibilityServiceDisallowed(
                        mContext, packageName, userId);
        if (admin != null) {
            RestrictedLockUtils.sendShowAdminSupportDetailsIntent(mContext, admin);
            return true;
        }

        if (android.permission.flags.Flags.enhancedConfirmationModeApisEnabled()
                && android.security.Flags.extendEcmToAllSettings()) {
            try {
                Intent settingDialogIntent = mContext
                        .getSystemService(EnhancedConfirmationManager.class)
                        .createRestrictedSettingDialogIntent(packageName,
                                AppOpsManager.OPSTR_BIND_ACCESSIBILITY_SERVICE);
                mContext.startActivity(settingDialogIntent);
            } catch (PackageManager.NameNotFoundException e) {
                Log.e(LOG_TAG, "Exception when retrieving package:" + packageName, e);
            }
        } else {
            RestrictedLockUtils.sendShowRestrictedSettingDialogIntent(mContext,
                    packageName, uid);
        }
        return true;
    }

    @Override
    @EnforcePermission(MANAGE_ACCESSIBILITY)
    public boolean isAccessibilityServiceWarningRequired(AccessibilityServiceInfo info) {
        isAccessibilityServiceWarningRequired_enforcePermission();
        if (info == null) {
            Log.e(LOG_TAG, "Called isAccessibilityServiceWarningRequired with null service info");
            return true;
        }

        final ComponentName componentName = info.getComponentName();
        final AccessibilityUserState userState;

        // Warning is not required if the service is already enabled.
        synchronized (mLock) {
            userState = getCurrentUserStateLocked();
            if (userState.getEnabledServicesLocked().contains(componentName)) {
                return false;
            }
        }
        // Warning is not required if the service is already assigned to a shortcut.
        for (int shortcutType : ShortcutConstants.USER_SHORTCUT_TYPES) {
            if (getAccessibilityShortcutTargets(shortcutType, userState.mUserId).contains(
                    componentName.flattenToString())) {
                return false;
            }
        }
        // Warning is not required if the service is preinstalled and in the
        // trustedAccessibilityServices allowlist.
        if (isAccessibilityServicePreinstalledAndTrusted(info)) {
            return false;
        }

        // Warning is required by default.
        return true;
    }

    private boolean isAccessibilityServicePreinstalled(AccessibilityServiceInfo info) {
        return info.getResolveInfo().serviceInfo.applicationInfo.isSystemApp();
    }

    private boolean isAccessibilityServicePreinstalledAndTrusted(AccessibilityServiceInfo info) {
        final ComponentName componentName = info.getComponentName();
        if (componentName.equals(mTrustedAccessibilityServiceForTesting)) {
            return true;
        }
        final boolean isPreinstalled = isAccessibilityServicePreinstalled(info);
        if (isPreinstalled) {
            final String[] trustedAccessibilityServices =
                    mContext.getResources().getStringArray(
                            R.array.config_trustedAccessibilityServices);
            return Arrays.stream(trustedAccessibilityServices)
                    .map(ComponentName::unflattenFromString)
                    .anyMatch(componentName::equals);
        }
        return false;
    }

    @Override
    @PermissionManuallyEnforced // DUMP
    public void dump(FileDescriptor fd, final PrintWriter pw, String[] args) {
        if (!DumpUtils.checkDumpPermission(mContext, LOG_TAG, pw)) return;
        synchronized (mLock) {
            pw.println("ACCESSIBILITY MANAGER (dumpsys accessibility)");
            pw.println();
            pw.append("currentUserId=").append(String.valueOf(mCurrentUserId));
            if (mRealCurrentUserId != UserHandle.USER_CURRENT
                    && mCurrentUserId != mRealCurrentUserId) {
                pw.append(" (set for UiAutomation purposes; \"real\" current user is ")
                        .append(String.valueOf(mRealCurrentUserId)).append(")");
            }
            pw.println();
            if (mVisibleBgUserIds != null) {
                pw.append("visibleBgUserIds=").append(mVisibleBgUserIds.toString());
                pw.println();
            }
            pw.append("hasMagnificationConnection=").append(
                    String.valueOf(getMagnificationConnectionManager().isConnected()));
            pw.println();
            mMagnificationProcessor.dump(pw, getValidDisplayList());
            final int userCount = mUserStates.size();
            for (int i = 0; i < userCount; i++) {
                mUserStates.valueAt(i).dump(fd, pw, args);
            }
            if (mUiAutomationManager != null
                    && mUiAutomationManager.isUiAutomationRunningLocked()) {
                mUiAutomationManager.dumpUiAutomationService(fd, pw, args);
                pw.println();
            }
            mA11yWindowManager.dump(fd, pw, args);
            if (mHasInputFilter && mInputFilter != null) {
                mInputFilter.dump(fd, pw, args);
            }
            pw.println("Global client list info:{");
            mGlobalClients.dump(pw, "    Client list ");
            pw.println("    Registered clients:{");
            for (int i = 0; i < mGlobalClients.getRegisteredCallbackCount(); i++) {
                AccessibilityManagerService.Client client = (AccessibilityManagerService.Client)
                        mGlobalClients.getRegisteredCallbackCookie(i);
                pw.append(Arrays.toString(client.mPackageNames));
            }
            pw.println();
            mProxyManager.dump(fd, pw, args);
            mA11yDisplayListener.dump(fd, pw, args);
        }
    }

    //TODO remove after refactoring KeyEventDispatcherTest
    final class MainHandler extends Handler {
        public static final int MSG_SEND_KEY_EVENT_TO_INPUT_FILTER = 8;

        public MainHandler(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(Message msg) {
            if (msg.what == MSG_SEND_KEY_EVENT_TO_INPUT_FILTER) {
                KeyEvent event = (KeyEvent) msg.obj;
                final int policyFlags = msg.arg1;
                invokeWithInputFilter(filter -> filter.sendInputEvent(event, policyFlags));
                event.recycle();
            }
        }
    }

    @Override
    public MagnificationProcessor getMagnificationProcessor() {
        return mMagnificationProcessor;
    }

    @Override
    @GuardedBy("mLock")
    public void onClientChangeLocked(boolean serviceInfoChanged, @UserIdInt int userId) {
        int targetUserId = Flags.enableConcurrentUiAutomation()
                ? userId : mCurrentUserId;
        onClientChangeLocked(serviceInfoChanged, false, targetUserId);
    }

    /**
     * Called when the state of a service or proxy has changed
     * @param serviceInfoChanged if the service info has changed
     * @param forceUpdate whether to force an update of state for app clients
     * @param userId the user id associated with the client change
     */
    @GuardedBy("mLock")
    private void onClientChangeLocked(boolean serviceInfoChanged, boolean forceUpdate,
            @UserIdInt int userId) {
        AccessibilityUserState userState = getUserStateLocked(userId);
        onUserStateChangedLocked(userState, forceUpdate);
        if (serviceInfoChanged) {
            scheduleNotifyClientsOfServicesStateChangeLocked(userState);
        }
    }


    @Override
    public void onProxyChanged(int deviceId) {
        mProxyManager.onProxyChanged(deviceId);
    }

    /**
     * Removes the device from tracking. This will reset any AccessibilityManagerClients to be
     * associated with the default user id.
     */
    @Override
    @GuardedBy("mLock")
    public void removeDeviceIdLocked(int deviceId) {
        resetClientsLocked(deviceId, getCurrentUserStateLocked().mUserClients);
        resetClientsLocked(deviceId, mGlobalClients);
        // Force an update of A11yManagers if the state was previously a proxy state and needs to be
        // returned to the default device state.
        // We hardcode mCurrentUserId here because proxy devices are currently only tracked and
        // reset for the primary foreground user (getCurrentUserStateLocked()) and global clients.
        onClientChangeLocked(true, true, mCurrentUserId);
    }

    private void resetClientsLocked(int deviceId,
            RemoteCallbackList<IAccessibilityManagerClient> clients) {
        if (clients == null || clients.getRegisteredCallbackCount() == 0) {
            return;
        }
        synchronized (mLock) {
            for (int i = 0; i < clients.getRegisteredCallbackCount(); i++) {
                final Client appClient = ((Client) clients.getRegisteredCallbackCookie(i));
                if (appClient.mDeviceId == deviceId) {
                    appClient.mDeviceId = DEVICE_ID_DEFAULT;
                }
            }
        }
    }

    @Override
    @GuardedBy("mLock")
    public void updateWindowsForAccessibilityCallbackLocked() {
        updateWindowsForAccessibilityCallbackLocked(getUserStateLocked(mCurrentUserId));
    }

    @Override
    public RemoteCallbackList<IAccessibilityManagerClient> getGlobalClientsLocked() {
        return mGlobalClients;
    }

    @Override
    public RemoteCallbackList<IAccessibilityManagerClient> getCurrentUserClientsLocked() {
        return getCurrentUserState().mUserClients;
    }

    @GuardedBy("mLock")
    private UiAutomationManager getUiAutomationManagerLocked(@UserIdInt int userId) {
        if (enableConcurrentUiAutomation()) {
            return getUserStateLocked(userId).getUiAutomationManager();
        } else {
            return mUiAutomationManager;
        }
    }

    @Override
    @GuardedBy("mLock")
    public boolean canUiAutomationIntrospectLocked(@UserIdInt int userId) {
        return getUiAutomationManagerLocked(userId).canIntrospect();
    }

    @Override
    @GuardedBy("mLock")
    public int getUiAutomationRelevantEventTypesLocked(@UserIdInt int userId) {
        return getUiAutomationManagerLocked(userId).getRelevantEventTypes();
    }

    @Override
    @GuardedBy("mLock")
    public AccessibilityServiceInfo getUiAutomationServiceInfoLocked(@UserIdInt int userId) {
        return getUiAutomationManagerLocked(userId).getServiceInfo();
    }

    @Override
    @RequiresNoPermission
    public void onShellCommand(FileDescriptor in, FileDescriptor out,
            FileDescriptor err, String[] args, ShellCallback callback,
            ResultReceiver resultReceiver) {
        new AccessibilityShellCommand(mContext, this, mSystemActionPerformer)
                .exec(this, in, out, err, args, callback, resultReceiver);
    }

    private final class InteractionBridge {
        private final ComponentName COMPONENT_NAME =
                new ComponentName("com.android.server.accessibility", "InteractionBridge");

        private final Display mDefaultDisplay;
        private final int mConnectionId;
        private final AccessibilityInteractionClient mClient;

        InteractionBridge(@UserIdInt int userId) {
            final AccessibilityServiceInfo info = new AccessibilityServiceInfo();
            info.setCapabilities(AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT);
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            info.flags |= AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            info.setAccessibilityTool(true);
            // This constructor is only called from getInteractionBridge(userId),
            // which already holds mLock.
            final AccessibilityUserState userState = getUserStateLocked(userId);
            AccessibilityServiceConnection service = new AccessibilityServiceConnection(
                    userState, mContext,
                    COMPONENT_NAME, info, sIdCounter++, mMainHandler, mLock, mSecurityPolicy,
                    AccessibilityManagerService.this,
                    AccessibilityManagerService.this.getTraceManager(), mWindowManagerService,
                    getSystemActionPerformer(), mA11yWindowManager,
                    mActivityTaskManagerService, userState.mUserId) {
                @Override
                public boolean supportsFlagForNotImportantViews(AccessibilityServiceInfo info) {
                    return true;
                }
            };

            mConnectionId = service.mId;

            mClient = AccessibilityInteractionClient.getInstance(mContext);
            mClient.addConnection(mConnectionId, service, /*initializeCache=*/false);

            //TODO: (multi-display) We need to support multiple displays.
            DisplayManager displayManager = (DisplayManager)
                    mContext.getSystemService(Context.DISPLAY_SERVICE);
            mDefaultDisplay = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
        }

        void clear() {
            mClient.removeConnection(mConnectionId);
        }

        /**
         * Perform an accessibility action on the view that currently has accessibility focus.
         * Has no effect if no item has accessibility focus, if the item with accessibility
         * focus does not expose the specified action, or if the action fails.
         *
         * @param action The action to perform.
         *
         * @return {@code true} if the action was performed. {@code false} if it was not.
         */
        public boolean performActionOnAccessibilityFocusedItemNotLocked(
                AccessibilityNodeInfo.AccessibilityAction action) {
            AccessibilityNodeInfo focus = getAccessibilityFocusNotLocked();
            if ((focus == null) || !focus.getActionList().contains(action)) {
                return false;
            }
            return focus.performAction(action.getId());
        }

        public boolean getAccessibilityFocusClickPointInScreenNotLocked(Point outPoint) {
            AccessibilityNodeInfo focus = getAccessibilityFocusNotLocked();
            if (focus == null) {
                return false;
            }

            synchronized (mLock) {
                Rect boundsInScreenBeforeMagnification = mTempRect;

                focus.getBoundsInScreen(boundsInScreenBeforeMagnification);
                final Point nodeCenter = new Point(boundsInScreenBeforeMagnification.centerX(),
                        boundsInScreenBeforeMagnification.centerY());

                // Invert magnification if needed.
                final Pair<float[], MagnificationSpec> pair =
                        getWindowTransformationMatrixAndMagnificationSpec(focus.getRealWindowId());
                MagnificationSpec spec = null;
                if (pair != null && pair.second != null) {
                    spec = new MagnificationSpec();
                    spec.setTo(pair.second);
                }

                if (spec != null && !spec.isNop()) {
                    boundsInScreenBeforeMagnification.offset((int) -spec.offsetX,
                            (int) -spec.offsetY);
                    boundsInScreenBeforeMagnification.scale(1 / spec.scale);
                }

                //Clip to the window bounds.
                Rect windowBounds = mTempRect1;
                AccessibilityWindowInfo window =
                        mA11yWindowManager.findA11yWindowInfoByIdLocked(
                                mCurrentUserId, focus.getRealWindowId());
                if (window != null) {
                    window.getBoundsInScreen(windowBounds);
                }
                if (!boundsInScreenBeforeMagnification.intersect(windowBounds)) {
                    return false;
                }

                //Clip to the screen bounds.
                Point screenSize = mTempPoint;
                mDefaultDisplay.getRealSize(screenSize);
                if (!boundsInScreenBeforeMagnification.intersect(0, 0, screenSize.x,
                        screenSize.y)) {
                    return false;
                }

                outPoint.set(nodeCenter.x, nodeCenter.y);
            }

            return true;
        }

        private AccessibilityNodeInfo getAccessibilityFocusNotLocked() {
            final int focusedWindowId;
            synchronized (mLock) {
                focusedWindowId = mA11yWindowManager.getFocusedWindowId(
                        AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
                if (focusedWindowId == AccessibilityWindowInfo.UNDEFINED_WINDOW_ID) {
                    return null;
                }
            }
            return getAccessibilityFocusNotLocked(focusedWindowId);
        }

        private AccessibilityNodeInfo getAccessibilityFocusNotLocked(int windowId) {
            return mClient.findFocus(mConnectionId,
                    windowId, AccessibilityNodeInfo.ROOT_NODE_ID,
                    AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
        }
    }

    /**
     * Gets all currently valid logical displays.
     *
     * @return An array list containing all valid logical displays.
     */
    @Override
    public ArrayList<Display> getValidDisplayList() {
        if (mA11yDisplayListener == null) {
            // mA11yDisplayListener can be null during AccessibilityManagerService constructor
            // initialization before field assignment completes or if listener callbacks run early.
            return new ArrayList<>();
        }
        return mA11yDisplayListener.getValidDisplayList();
    }


    /**
     *  Returns {@code true} if the display id is in the list of currently valid logical displays
     *  being tracked by a11y.
     */
    private boolean isTrackedDisplay(int displayId) {
        final ArrayList<Display> displays = getValidDisplayList();
        for (Display display : displays) {
            if (display.getDisplayId() == displayId) {
                return true;
            }
        }
        return false;
    }

    /**
     * A Utility class to handle display state.
     */
    public class AccessibilityDisplayListener implements DisplayManager.DisplayListener {
        private final DisplayManagerWrapper mDisplayManager;
        private final ArrayList<Display> mDisplaysList = new ArrayList<>();
        private int mSystemUiUid = 0;

        AccessibilityDisplayListener(DisplayManagerWrapper displayManager, Handler handler) {
            // Avoid concerns about one thread adding displays while another thread removes
            // them by ensuring the looper is the main looper and the DisplayListener
            // callbacks are always executed on the one main thread.
            final boolean isMainHandler = handler.getLooper() == Looper.getMainLooper();
            final String errorMessage =
                    "AccessibilityDisplayListener must use the main handler";
            if (Build.IS_USERDEBUG || Build.IS_ENG) {
                Preconditions.checkArgument(isMainHandler, errorMessage);
            } else if (!isMainHandler) {
                Slog.e(LOG_TAG, errorMessage);
            }

            mDisplayManager = displayManager;
            mDisplayManager.registerDisplayListener(this, handler);
            initializeDisplayList();

            final PackageManagerInternal pm =
                    LocalServices.getService(PackageManagerInternal.class);
            if (pm != null) {
                mSystemUiUid = pm.getPackageUid(pm.getSystemUiServiceComponent().getPackageName(),
                        PackageManager.MATCH_SYSTEM_ONLY, mCurrentUserId);
            }
        }

        /**
         * Gets all currently valid logical displays.
         *
         * @return An array list containing all valid logical displays.
         */
        public ArrayList<Display> getValidDisplayList() {
            synchronized (mLock) {
                // Return a copy to prevent concurrent modification exceptions during
                // unsynchronized iterations outside mLock when displays are added/removed.
                return new ArrayList<>(mDisplaysList);
            }
        }

        private void initializeDisplayList() {
            final Display[] displays = mDisplayManager.getDisplays();
            final ArrayList<Display> validDisplays = new ArrayList<>(displays.length);
            for (int i = 0; i < displays.length; i++) {
                final Display display = displays[i];
                // Exclude overlay virtual displays. The display list is for A11yInputFilter
                // to create event handler per display. The events should be handled by the
                // display which is overlaid by it.
                if (isValidDisplay(display)) {
                    validDisplays.add(display);
                }
            }
            synchronized (mLock) {
                mDisplaysList.clear();
                mDisplaysList.addAll(validDisplays);
            }
            updateDisplayAssignedUsers(validDisplays, /* clear= */ true);
        }

        @Override
        public void onDisplayAdded(int displayId) {
            final boolean isMainThread = Looper.getMainLooper().isCurrentThread();
            final String errorMessage = "onDisplayAdded must be called from the main thread";
            if (Build.IS_USERDEBUG || Build.IS_ENG) {
                Preconditions.checkState(isMainThread, errorMessage);
            } else if (!isMainThread) {
                Slog.e(LOG_TAG, errorMessage);
            }
            final Display display = mDisplayManager.getDisplay(displayId);
            if (!isValidDisplay(display)) {
                return;
            }

            // Querying mUmi outside mLock avoids lock inversion with UserManager locks.
            // Note: Because onDisplayAdded and updateDisplayAssignedUsers (posted by
            // onUserVisibilityChanged) both execute serialized on mMainHandler, this prevents
            // late-writer TOCTOU races and ensures the cached mapping matches the final state.
            final int assignedUser = enableConcurrentUiAutomation()
                    ? mUmi.getUserAssignedToDisplay(displayId) : UserHandle.USER_NULL;
            final List<AccessibilityServiceConnection> services;
            synchronized (mLock) {
                mDisplaysList.add(display);
                if (enableConcurrentUiAutomation()) {
                    mDisplayToAssignedUser.put(displayId, assignedUser);
                }
                mA11yOverlayLayers.put(
                        displayId, mWindowManagerService.getA11yOverlayLayer(displayId));
                if (mInputFilter != null) {
                    mInputFilter.onDisplayAdded(display);
                }
                AccessibilityUserState userState = getCurrentUserStateLocked();
                services = new ArrayList<>(userState.mBoundServices);
                updateMagnificationLocked(userState);
                updateWindowsForAccessibilityCallbackLocked(userState);
                notifyClearAccessibilityCacheLocked();
            }
            if (displayId != Display.DEFAULT_DISPLAY) {
                for (int i = 0; i < services.size(); i++) {
                    AccessibilityServiceConnection boundClient = services.get(i);
                    boundClient.addWindowTokenForDisplay(displayId);
                }
            }
        }

        @Override
        public void onDisplayRemoved(int displayId) {
            final boolean isMainThread = Looper.getMainLooper().isCurrentThread();
            final String errorMessage = "onDisplayRemoved must be called from the main thread";
            if (Build.IS_USERDEBUG || Build.IS_ENG) {
                Preconditions.checkState(isMainThread, errorMessage);
            } else if (!isMainThread) {
                Slog.e(LOG_TAG, errorMessage);
            }
            synchronized (mLock) {
                if (!removeDisplayFromList(displayId)) {
                    return;
                }
                if (enableConcurrentUiAutomation()) {
                    mDisplayToAssignedUser.delete(displayId);
                }
                mA11yOverlayLayers.remove(displayId);
                if (mInputFilter != null) {
                    mInputFilter.onDisplayRemoved(displayId);
                }
                AccessibilityUserState userState = getCurrentUserStateLocked();
                if (displayId != Display.DEFAULT_DISPLAY) {
                    final List<AccessibilityServiceConnection> services = userState.mBoundServices;
                    for (int i = 0; i < services.size(); i++) {
                        AccessibilityServiceConnection boundClient = services.get(i);
                        boundClient.onDisplayRemoved(displayId);
                    }
                }
            }
            mMagnificationController.onDisplayRemoved(displayId);
            mA11yWindowManager.stopTrackingWindows(displayId);
        }

        @GuardedBy("mLock")
        private boolean removeDisplayFromList(int displayId) {
            for (int i = 0; i < mDisplaysList.size(); i++) {
                if (mDisplaysList.get(i).getDisplayId() == displayId) {
                    mDisplaysList.remove(i);
                    return true;
                }
            }
            return false;
        }

        @Override
        public void onDisplayChanged(int displayId) {
            /* do nothing */
        }

        void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
            pw.println("Accessibility Display Listener:");
            pw.println("    SystemUI uid: " + mSystemUiUid);
            int size = mDisplaysList.size();
            pw.printf("    %d valid display%s: ", size, (size == 1 ? "" : "s"));
            for (int i = 0; i < size; i++) {
                pw.print(mDisplaysList.get(i).getDisplayId());
                if (i < size - 1) {
                    pw.print(", ");
                }
            }
            pw.println();
        }

        private boolean isValidDisplay(@Nullable Display display) {
            if (display == null) {
                return false;
            }
            // Untrusted private virtual displays are created by an app and are not allowed to be
            // accessed by other apps. We assume we could ignore them.
            // Trusted private virtual displays can host activities, as long as they are launched
            // by the display owner or an app already on the display.
            // Another exception is bubbles. Because the bubbles use the activityView, and
            // the virtual display of the activityView is private, so if the owner UID of the
            // private virtual display is the one of system ui which creates the virtual display of
            // bubbles, then this private virtual display should track the windows.
            if (display.getType() == Display.TYPE_VIRTUAL
                    && (display.getFlags() & Display.FLAG_PRIVATE) != 0
                    && (display.getFlags() & Display.FLAG_TRUSTED) == 0
                    && display.getOwnerUid() != mSystemUiUid) {
                return false;
            }
            return true;
        }

        /** Wrapper of DisplayManager for testing. */
        @VisibleForTesting
        static class DisplayManagerWrapper {
            private final DisplayManager mDm;

            DisplayManagerWrapper(Context context) {
                mDm = context.getSystemService(DisplayManager.class);
            }

            /**
             * @see DisplayManager#registerDisplayListener(DisplayManager.DisplayListener, Handler)
             */
            public void registerDisplayListener(@NonNull DisplayManager.DisplayListener listener,
                    @Nullable Handler handler) {
                mDm.registerDisplayListener(listener, handler);
            }

            /** @see DisplayManager#getDisplays() */
            public Display[] getDisplays() {
                return mDm.getDisplays();
            }

            /** @see DisplayManager#getDisplay(int) */
            public Display getDisplay(int displayId) {
                return mDm.getDisplay(displayId);
            }
        }
    }

    /** Represents an {@link AccessibilityManager} */
    class Client {
        final IAccessibilityManagerClient mCallback;
        final String[] mPackageNames;
        int mLastSentRelevantEventTypes;
        int mUid;
        int mDeviceId = DEVICE_ID_DEFAULT;
        final int mUserId;

        private Client(IAccessibilityManagerClient callback, int clientUid,
                AccessibilityUserState userState, int deviceId) {
            mCallback = callback;
            mPackageNames = mPackageManager.getPackagesForUid(clientUid);
            mUid = clientUid;
            mDeviceId = deviceId;
            mUserId = userState.mUserId;
            synchronized (mLock) {
                if (mProxyManager.isProxyedDeviceId(deviceId)) {
                    mLastSentRelevantEventTypes =
                            mProxyManager.computeRelevantEventTypesLocked(this);
                } else {
                    mLastSentRelevantEventTypes = computeRelevantEventTypesLocked(userState, this);
                }
            }
        }
    }

    private final class AccessibilityContentObserver extends ContentObserver {

        private final Uri mTouchExplorationEnabledUri = Settings.Secure.getUriFor(
                Settings.Secure.TOUCH_EXPLORATION_ENABLED);

        private final Uri mMagnificationmSingleFingerTripleTapEnabledUri = Settings.Secure
                .getUriFor(Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_ENABLED);

        private final Uri mAutoclickEnabledUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_AUTOCLICK_ENABLED);

        private final Uri mEnabledAccessibilityServicesUri = Settings.Secure.getUriFor(
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);

        private final Uri mTouchExplorationGrantedAccessibilityServicesUri = Settings.Secure
                .getUriFor(Settings.Secure.TOUCH_EXPLORATION_GRANTED_ACCESSIBILITY_SERVICES);

        private final Uri mHighTextContrastUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_HIGH_TEXT_CONTRAST_ENABLED);

        private final Uri mAudioDescriptionByDefaultUri = Settings.Secure.getUriFor(
                Settings.Secure.ENABLED_ACCESSIBILITY_AUDIO_DESCRIPTION_BY_DEFAULT);

        private final Uri mAccessibilitySoftKeyboardModeUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_SOFT_KEYBOARD_MODE);

        private final Uri mShowImeWithHardKeyboardUri = Settings.Secure.getUriFor(
                Settings.Secure.SHOW_IME_WITH_HARD_KEYBOARD);

        private final Uri mAccessibilityShortcutServiceIdUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_SHORTCUT_TARGET_SERVICE);

        private final Uri mAccessibilityButtonComponentIdUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_BUTTON_TARGET_COMPONENT);

        private final Uri mAccessibilityButtonTargetsUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_BUTTON_TARGETS);

        private final Uri mAccessibilityGestureTargetsUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_GESTURE_TARGETS);

        private final Uri mAccessibilityKeyGestureTargetsUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_KEY_GESTURE_TARGETS);

        private final Uri mAccessibilityTopRowKeyTargetsUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_TOP_ROW_KEY_TARGETS);

        private final Uri mAccessibilityQuickAccessTargetsUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_QUICK_ACCESS_TARGETS);

        private final Uri mUserNonInteractiveUiTimeoutUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_NON_INTERACTIVE_UI_TIMEOUT_MS);

        private final Uri mUserInteractiveUiTimeoutUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_INTERACTIVE_UI_TIMEOUT_MS);

        private final Uri mMagnificationModeUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE);

        private final Uri mMagnificationCapabilityUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY);

        private final Uri mMagnificationPanelButtonEnabledUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_PANEL_BUTTON_ENABLED);

        private final Uri mMagnificationCursorFollowingModeUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE);

        private final Uri mMagnificationFollowTypingUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_FOLLOW_TYPING_ENABLED);

        private final Uri mMagnificationFollowKeyboardUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_FOLLOW_KEYBOARD_ENABLED);

        private final Uri mAlwaysOnMagnificationUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_ALWAYS_ON_ENABLED);

        private final Uri mMouseKeysUri = Settings.Secure.getUriFor(
                Settings.Secure.ACCESSIBILITY_MOUSE_KEYS_ENABLED);

        private final Uri mNavigationModeUri = Settings.Secure.getUriFor(
                Settings.Secure.NAVIGATION_MODE);

        private final Uri mUserSetupCompleteUri = Settings.Secure.getUriFor(
                Settings.Secure.USER_SETUP_COMPLETE);

        private final Uri mRepeatKeysEnabledUri = Settings.Secure.getUriFor(
                Settings.Secure.KEY_REPEAT_ENABLED);

        private final Uri mRepeatKeysTimeoutMsUri = Settings.Secure.getUriFor(
                Settings.Secure.KEY_REPEAT_TIMEOUT_MS);

        public AccessibilityContentObserver(Handler handler) {
            super(handler);
        }

        public void register(ContentResolver contentResolver) {
            contentResolver.registerContentObserver(mTouchExplorationEnabledUri,
                    false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(mMagnificationmSingleFingerTripleTapEnabledUri,
                    false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(mAutoclickEnabledUri,
                    false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(mEnabledAccessibilityServicesUri,
                    false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mTouchExplorationGrantedAccessibilityServicesUri,
                    false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mHighTextContrastUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mAudioDescriptionByDefaultUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mAccessibilitySoftKeyboardModeUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mShowImeWithHardKeyboardUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mAccessibilityShortcutServiceIdUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mAccessibilityButtonComponentIdUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mAccessibilityButtonTargetsUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mAccessibilityGestureTargetsUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mAccessibilityKeyGestureTargetsUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mAccessibilityTopRowKeyTargetsUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mAccessibilityQuickAccessTargetsUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mUserNonInteractiveUiTimeoutUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mUserInteractiveUiTimeoutUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mMagnificationModeUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mMagnificationCapabilityUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mMagnificationPanelButtonEnabledUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mMagnificationCursorFollowingModeUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mMagnificationFollowTypingUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mMagnificationFollowKeyboardUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mAlwaysOnMagnificationUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mMouseKeysUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mNavigationModeUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mUserSetupCompleteUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mRepeatKeysEnabledUri, false, this, UserHandle.USER_ALL);
            contentResolver.registerContentObserver(
                    mRepeatKeysTimeoutMsUri, false, this, UserHandle.USER_ALL);
        }

        public void unregister(ContentResolver contentResolver) {
            contentResolver.unregisterContentObserver(this);
        }

        @Override
        public void onChange(boolean selfChange, Uri uri) {
            synchronized (mLock) {
                // Profiles share the accessibility state of the parent. Therefore,
                // we are checking for changes only the parent settings.
                AccessibilityUserState userState = getCurrentUserStateLocked();

                if (mTouchExplorationEnabledUri.equals(uri)) {
                    if (readTouchExplorationEnabledSettingLocked(userState)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mMagnificationmSingleFingerTripleTapEnabledUri.equals(uri)) {
                    if (readMagnificationEnabledSettingsLocked(userState)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mAutoclickEnabledUri.equals(uri)) {
                    if (readAutoclickEnabledSettingLocked(userState)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mEnabledAccessibilityServicesUri.equals(uri)) {
                    if (readEnabledAccessibilityServicesLocked(userState)) {
                        mSecurityPolicy.onEnabledServicesChangedLocked(userState.mUserId,
                                userState.mEnabledServices);
                        userState.removeDisabledServicesFromTemporaryStatesLocked();
                        onUserStateChangedLocked(userState);
                    }
                } else if (mTouchExplorationGrantedAccessibilityServicesUri.equals(uri)) {
                    if (readTouchExplorationGrantedAccessibilityServicesLocked(userState)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mHighTextContrastUri.equals(uri)) {
                    if (readHighTextContrastEnabledSettingLocked(userState)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mAudioDescriptionByDefaultUri.equals(uri)) {
                    if (readAudioDescriptionEnabledSettingLocked(userState)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mAccessibilitySoftKeyboardModeUri.equals(uri)
                        || mShowImeWithHardKeyboardUri.equals(uri)) {
                    userState.reconcileSoftKeyboardModeWithSettingsLocked();
                } else if (mAccessibilityShortcutServiceIdUri.equals(uri)) {
                    if (readAccessibilityShortcutTargetsLocked(userState, HARDWARE)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mAccessibilityButtonComponentIdUri.equals(uri)) {
                    if (readAccessibilityButtonTargetComponentLocked(userState)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mAccessibilityButtonTargetsUri.equals(uri)) {
                    if (readAccessibilityShortcutTargetsLocked(userState, SOFTWARE)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mAccessibilityGestureTargetsUri.equals(uri)) {
                    if (readAccessibilityShortcutTargetsLocked(userState, GESTURE)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mAccessibilityKeyGestureTargetsUri.equals(uri)) {
                    if (readAccessibilityShortcutTargetsLocked(userState, KEY_GESTURE)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mAccessibilityTopRowKeyTargetsUri.equals(uri)) {
                    if (readAccessibilityShortcutTargetsLocked(userState, TOP_ROW_KEY)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mAccessibilityQuickAccessTargetsUri.equals(uri)) {
                    if (readAccessibilityShortcutTargetsLocked(userState, QUICK_ACCESS)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mUserNonInteractiveUiTimeoutUri.equals(uri)
                        || mUserInteractiveUiTimeoutUri.equals(uri)) {
                    readUserRecommendedUiTimeoutSettingsLocked(userState);
                } else if (mMagnificationModeUri.equals(uri)) {
                    if (readMagnificationModeForDefaultDisplayLocked(userState)) {
                        updateMagnificationModeChangeSettingsLocked(userState,
                                Display.DEFAULT_DISPLAY);
                    }
                } else if (mMagnificationCapabilityUri.equals(uri)) {
                    if (readMagnificationCapabilitiesLocked(userState)) {
                        updateMagnificationCapabilitiesSettingsChangeLocked(userState);
                    }
                } else if (mMagnificationPanelButtonEnabledUri.equals(uri)) {
                    readMagnificationPanelButtonEnabledLocked(userState);
                } else if (mMagnificationCursorFollowingModeUri.equals(uri)) {
                    readMagnificationCursorFollowingMode(userState);
                } else if (mMagnificationFollowTypingUri.equals(uri)) {
                    readMagnificationFollowTypingLocked(userState);
                } else if (mMagnificationFollowKeyboardUri.equals(uri)) {
                    readMagnificationFollowKeyboardLocked(userState);
                } else if (mAlwaysOnMagnificationUri.equals(uri)) {
                    readAlwaysOnMagnificationLocked(userState);
                } else if (mMouseKeysUri.equals(uri)) {
                    if (readMouseKeysEnabledLocked(userState)) {
                        onUserStateChangedLocked(userState);
                    }
                } else if (mNavigationModeUri.equals(uri) || mUserSetupCompleteUri.equals(uri)) {
                    updateShortcutsForCurrentNavigationMode();
                } else if (mRepeatKeysEnabledUri.equals(uri)
                        || mRepeatKeysTimeoutMsUri.equals(uri)) {
                    readRepeatKeysSettingsLocked(userState);
                }
            }
        }
    }

    private void updateMagnificationCapabilitiesSettingsChangeLocked(
            AccessibilityUserState userState) {
        final ArrayList<Display> displays = getValidDisplayList();
        for (int i = 0; i < displays.size(); i++) {
            final int displayId = displays.get(i).getDisplayId();
            if (fallBackMagnificationModeSettingsLocked(userState, displayId)) {
                updateMagnificationModeChangeSettingsLocked(userState, displayId);
            }
        }
        updateMagnificationConnectionIfNeeded(userState);

        final boolean magnificationEnabled =
                userState.isMagnificationSingleFingerTripleTapEnabledLocked()
                || userState.isShortcutMagnificationEnabledLocked();
        final int capabilities = userState.getMagnificationCapabilitiesLocked();
        final boolean capabilitiesAllOrFullscreen = capabilities
                == Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL
                || capabilities == Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN;
        // Remove magnification button UI when magnification is disabled or the capability is not
        // all or fullscreen mode.
        if (!magnificationEnabled || !capabilitiesAllOrFullscreen) {
            for (int i = 0; i < displays.size(); i++) {
                final int displayId = displays.get(i).getDisplayId();
                getMagnificationConnectionManager().removeMagnificationButton(displayId);
            }
        }
    }

    private boolean fallBackMagnificationModeSettingsLocked(AccessibilityUserState userState,
            int displayId) {
        if (userState.isValidMagnificationModeLocked(displayId)) {
            return false;
        }
        Slog.w(LOG_TAG, "displayId " + displayId + ", invalid magnification mode:"
                + userState.getMagnificationModeLocked(displayId));
        final int capabilities = userState.getMagnificationCapabilitiesLocked();
        int fallbackMode = capabilities;
        if (fallbackMode == Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL
                || (fallbackMode == Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW
                        && !mMagnificationController.isWindowMagnificationSupported())) {
            fallbackMode = Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN;
        }
        userState.setMagnificationModeLocked(displayId, fallbackMode);
        if (displayId == Display.DEFAULT_DISPLAY) {
            persistMagnificationModeSettingsLocked(fallbackMode);
        }
        return true;
    }

    private void persistMagnificationModeSettingsLocked(int mode) {
        BackgroundThread.getHandler().post(() -> {
            final long identity = Binder.clearCallingIdentity();
            try {
                Settings.Secure.putIntForUser(mContext.getContentResolver(),
                        Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE, mode, mCurrentUserId);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        });
    }

    /**
     * Gets the magnification mode of the specified display.
     *
     * @param displayId The logical displayId.
     * @return magnification mode. It's either ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN or
     * ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW.
     */
    public int getMagnificationMode(int displayId) {
        synchronized (mLock) {
            return getCurrentUserStateLocked().getMagnificationModeLocked(displayId);
        }
    }

    // Only the value of the default display is from user settings because not each of displays has
    // a unique id.
    private boolean readMagnificationModeForDefaultDisplayLocked(AccessibilityUserState userState) {
        final int magnificationMode = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE,
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN, userState.mUserId);
        if (magnificationMode != userState.getMagnificationModeLocked(Display.DEFAULT_DISPLAY)) {
            userState.setMagnificationModeLocked(Display.DEFAULT_DISPLAY, magnificationMode);
            return true;
        }
        return false;
    }

    private boolean readMagnificationCapabilitiesLocked(AccessibilityUserState userState) {
        final int capabilities = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY,
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN, userState.mUserId);

        // The magnification capabilities in UserState and MagnificationController might be out of
        // sync. Check them both to ensure the value is updated correctly.
        if (capabilities != userState.getMagnificationCapabilitiesLocked()
                || capabilities != mMagnificationController.getMagnificationCapabilities()) {
            userState.setMagnificationCapabilitiesLocked(capabilities);
            mMagnificationController.setMagnificationCapabilities(capabilities);
            return true;
        }

        return false;
    }

    /**
     * Gets the magnification cursor following mode.
     *
     * @return cursor following mode.
     */
    @AccessibilityMagnificationCursorFollowingMode
    public int getMagnificationCursorFollowingMode() {
        synchronized (mLock) {
            return getCurrentUserStateLocked().getMagnificationCursorFollowingMode();
        }
    }

    boolean readMagnificationCursorFollowingMode(AccessibilityUserState userState) {
        @AccessibilityMagnificationCursorFollowingMode
        final int cursorFollowingMode = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE,
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CURSOR_FOLLOWING_MODE_CONTINUOUS,
                userState.mUserId);
        @AccessibilityMagnificationCursorFollowingMode
        final int userCursorFollowingMode = userState.getMagnificationCursorFollowingMode();

        if (cursorFollowingMode != userCursorFollowingMode) {
            userState.setMagnificationCursorFollowingMode(cursorFollowingMode);
            if (mHasInputFilter && mInputFilter != null) {
                mInputFilter.setCursorFollowingMode(cursorFollowingMode);
            }
            return true;
        }
        return false;
    }

    boolean readMagnificationFollowTypingLocked(AccessibilityUserState userState) {
        final boolean followTypeEnabled = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_FOLLOW_TYPING_ENABLED,
                1, userState.mUserId) == 1;
        if (followTypeEnabled != userState.isMagnificationFollowTypingEnabled()) {
            userState.setMagnificationFollowTypingEnabled(followTypeEnabled);
            mMagnificationController.setMagnificationFollowTypingEnabled(followTypeEnabled);
            return true;
        }
        return false;
    }

    boolean readMagnificationFollowKeyboardLocked(AccessibilityUserState userState) {
        final boolean followKeyboardEnabled = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_FOLLOW_KEYBOARD_ENABLED,
                1, userState.mUserId) == 1;
        if (followKeyboardEnabled != userState.isMagnificationFollowKeyboardEnabled()) {
            userState.setMagnificationFollowKeyboardEnabled(followKeyboardEnabled);
            mMagnificationController.setMagnificationFollowKeyboardEnabled(followKeyboardEnabled);
            return true;
        }
        return false;
    }

    boolean readMagnificationPanelButtonEnabledLocked(AccessibilityUserState userState) {
        int settingValue = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_PANEL_BUTTON_ENABLED,
                -1, userState.mUserId);

        if (enableMagnificationNewSettingsPage() && (settingValue == -1)) {
            settingValue = initMagnificationPanelButtonSettingLocked(userState);
        }

        final boolean panelButtonEnabled = (settingValue == 1);
        if (panelButtonEnabled != userState.isMagnificationPanelButtonEnabled()) {
            userState.setMagnificationPanelButtonEnabled(panelButtonEnabled);
            mMagnificationController.setMagnificationPanelButtonEnabled(panelButtonEnabled);
            return true;
        }
        return false;
    }

    /**
     * Assigns initial value to ACCESSIBILITY_MAGNIFICATION_PANEL_BUTTON_ENABLED for
     * any user who does not yet have this setting set.
     */
    private int initMagnificationPanelButtonSettingLocked(AccessibilityUserState userState) {
        final int capabilities = userState.getMagnificationCapabilitiesLocked();
        final int settingValue =
                (capabilities == Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN)
                        ? 0
                        : 1;
        final int targetCapability =
                (capabilities == Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL)
                        ? userState.getMagnificationModeLocked(Display.DEFAULT_DISPLAY)
                        : capabilities;

        BackgroundThread.getHandler().post(() -> {
            Settings.Secure.putIntForUser(mContext.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_MAGNIFICATION_PANEL_BUTTON_ENABLED,
                    settingValue, userState.mUserId);
            if (targetCapability != capabilities) {
                Settings.Secure.putIntForUser(mContext.getContentResolver(),
                        Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY,
                        targetCapability, userState.mUserId);
            }
        });
        return settingValue;
    }


    /**
     * Called when always on magnification feature flag flips to check if the feature should be
     * enabled for current user state.
     */
    public void updateAlwaysOnMagnification() {
        synchronized (mLock) {
            readAlwaysOnMagnificationLocked(getCurrentUserState());
        }
    }

    @GuardedBy("mLock")
    boolean readAlwaysOnMagnificationLocked(AccessibilityUserState userState) {
        final boolean isAlwaysOnConfigSupported = mMagnificationController
                .isAlwaysOnMagnificationConfigSupported();
        // Settings on by default
        final boolean isAlwaysOnSettingsEnabled = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_ALWAYS_ON_ENABLED,
                MagnificationConstants.ALWAYS_ON_SETTINGS_PREFERENCE_DEFAULT_ENABLED,
                userState.mUserId) == AccessibilityUtils.State.ON;
        final boolean isAlwaysOnEnabled = isAlwaysOnConfigSupported && isAlwaysOnSettingsEnabled;
        if (isAlwaysOnEnabled != userState.isAlwaysOnMagnificationEnabled()) {
            userState.setAlwaysOnMagnificationEnabled(isAlwaysOnEnabled);
            mMagnificationController.setAlwaysOnMagnificationEnabled(isAlwaysOnEnabled);
            return true;
        }
        return false;
    }

    boolean readRepeatKeysSettingsLocked(AccessibilityUserState userState) {
        final boolean isRepeatKeysEnabled = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.KEY_REPEAT_ENABLED,
                1, userState.mUserId) == 1;
        final int repeatKeysTimeoutMs = Settings.Secure.getIntForUser(
                mContext.getContentResolver(), Settings.Secure.KEY_REPEAT_TIMEOUT_MS,
                ViewConfiguration.DEFAULT_LONG_PRESS_TIMEOUT, userState.mUserId);
        mMagnificationController.setRepeatKeysEnabled(isRepeatKeysEnabled);
        mMagnificationController.setRepeatKeysTimeoutMs(repeatKeysTimeoutMs);

        // No need to update any other state, so always return false.
        return false;
    }

    boolean readMouseKeysEnabledLocked(AccessibilityUserState userState) {
        final boolean isMouseKeysEnabled =
                Settings.Secure.getIntForUser(mContext.getContentResolver(),
                Settings.Secure.ACCESSIBILITY_MOUSE_KEYS_ENABLED, 0, userState.mUserId) == 1;
        if (isMouseKeysEnabled != userState.isMouseKeysEnabled()) {
            userState.setMouseKeysEnabled(isMouseKeysEnabled);
            return true;
        }
        return false;
    }

    @Override
    public void setGestureDetectionPassthroughRegion(int displayId, Region region) {
        mMainHandler.sendMessage(
                obtainMessage(
                        AccessibilityManagerService::setGestureDetectionPassthroughRegionInternal,
                        this,
                        displayId,
                        region));
    }

    @Override
    public void setTouchExplorationPassthroughRegion(int displayId, Region region) {
        mMainHandler.sendMessage(
                obtainMessage(
                        AccessibilityManagerService::setTouchExplorationPassthroughRegionInternal,
                        this,
                        displayId,
                        region));
    }

    private void setTouchExplorationPassthroughRegionInternal(int displayId, Region region) {
        synchronized (mLock) {
            if (mHasInputFilter && mInputFilter != null) {
                mInputFilter.setTouchExplorationPassthroughRegion(displayId, region);
            }
        }
    }

    private void setGestureDetectionPassthroughRegionInternal(int displayId, Region region) {
        synchronized (mLock) {
            if (mHasInputFilter && mInputFilter != null) {
                mInputFilter.setGestureDetectionPassthroughRegion(displayId, region);
            }
        }
    }

    @Override
    public void setServiceDetectsGesturesEnabled(int displayId, boolean mode) {
        mMainHandler.sendMessage(
                obtainMessage(AccessibilityManagerService::setServiceDetectsGesturesInternal, this,
                        displayId, mode));
    }

    private void setServiceDetectsGesturesInternal(int displayId, boolean mode) {
        synchronized (mLock) {
            getCurrentUserStateLocked().setServiceDetectsGesturesEnabled(displayId, mode);
            if (mHasInputFilter && mInputFilter != null) {
                mInputFilter.setServiceDetectsGesturesEnabled(displayId, mode);
            }
        }
    }

    @Override
    public void requestTouchExploration(int displayId) {
        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::requestTouchExplorationInternal, this, displayId));
    }

    private void invokeWithInputFilter(Consumer<AccessibilityInputFilter> consumer) {
        AccessibilityInputFilter inputFilter = null;
        synchronized (mLock) {
            if (mHasInputFilter && mInputFilter != null) {
                inputFilter = mInputFilter;
            }
        }
        if (inputFilter != null) {
            consumer.accept(inputFilter);
        }
    }

    private void requestTouchExplorationInternal(int displayId) {
        invokeWithInputFilter(filter -> filter.requestTouchExploration(displayId));
    }

    @Override
    public void requestDragging(int displayId, int pointerId) {
        mMainHandler.sendMessage(obtainMessage(AccessibilityManagerService::requestDraggingInternal,
                this, displayId, pointerId));
    }

    private void requestDraggingInternal(int displayId, int pointerId) {
        invokeWithInputFilter(filter -> filter.requestDragging(displayId, pointerId));
    }

    @Override
    public void requestDelegating(int displayId) {
        mMainHandler.sendMessage(
                obtainMessage(
                        AccessibilityManagerService::requestDelegatingInternal, this, displayId));
    }

    private void requestDelegatingInternal(int displayId) {
        invokeWithInputFilter(filter -> filter.requestDelegating(displayId));
    }

    @Override
    public void onDoubleTap(int displayId) {
        mMainHandler.sendMessage(obtainMessage(AccessibilityManagerService::onDoubleTapInternal,
                this, displayId));
    }

    private void onDoubleTapInternal(int displayId) {
        AccessibilityInputFilter inputFilter = null;
        synchronized (mLock) {
            if (mHasInputFilter && mInputFilter != null) {
                inputFilter = mInputFilter;
            }
        }
        if (inputFilter != null) {
            inputFilter.onDoubleTap(displayId);
        }
    }

    @Override
    public void onDoubleTapAndHold(int displayId) {
        mMainHandler
                .sendMessage(obtainMessage(AccessibilityManagerService::onDoubleTapAndHoldInternal,
                        this, displayId));
    }

    @Override
    public void requestImeLocked(AbstractAccessibilityServiceConnection connection) {
        if (!(connection instanceof AccessibilityServiceConnection)
                || (connection instanceof ProxyAccessibilityServiceConnection)) {
            if (DEBUG) {
                Slog.d(LOG_TAG, "The connection should be a real connection but was "
                        + connection);
            }
            return;
        }
        AccessibilityServiceConnection realConnection = (AccessibilityServiceConnection) connection;
        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::createSessionForConnection, this, realConnection));
        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::bindAndStartInputForConnection, this, realConnection));
    }

    @Override
    public void unbindImeLocked(AbstractAccessibilityServiceConnection connection) {
        if (!(connection instanceof AccessibilityServiceConnection)
                || (connection instanceof ProxyAccessibilityServiceConnection)) {
            if (DEBUG) {
                Slog.d(LOG_TAG, "The connection should be a real connection but was "
                        + connection);
            }
            return;
        }
        AccessibilityServiceConnection realConnection = (AccessibilityServiceConnection) connection;
        mMainHandler.sendMessage(obtainMessage(
                AccessibilityManagerService::unbindInputForConnection, this, realConnection));
    }

    private void createSessionForConnection(AccessibilityServiceConnection connection) {
        synchronized (mLock) {
            if (mInputSessionRequested) {
                connection.createImeSessionLocked();
            }
        }
    }

    private void bindAndStartInputForConnection(AccessibilityServiceConnection connection) {
        synchronized (mLock) {
            if (mInputBound) {
                connection.bindInputLocked();
                connection.startInputLocked(mRemoteInputConnection, mEditorInfo, mRestarting);
            }
        }
    }

    private void unbindInputForConnection(AccessibilityServiceConnection connection) {
        InputMethodManagerInternal.get()
                .unbindAccessibilityFromCurrentClient(connection.mId, connection.mUserId);
        synchronized (mLock) {
            connection.unbindInputLocked();
        }
    }

    private void onDoubleTapAndHoldInternal(int displayId) {
        invokeWithInputFilter(filter -> filter.onDoubleTapAndHold(displayId));
    }

    private void updateFocusAppearanceDataLocked(AccessibilityUserState userState) {
        if (userState.mUserId != mCurrentUserId) {
            return;
        }
        if (mTraceManager.isA11yTracingEnabledForTypes(FLAGS_ACCESSIBILITY_SERVICE_CLIENT)) {
            mTraceManager.logTrace(LOG_TAG + ".updateFocusAppearanceDataLocked",
                    FLAGS_ACCESSIBILITY_SERVICE_CLIENT, "userState=" + userState);
        }
        mMainHandler.post(() -> {
            broadcastToClients(userState, ignoreRemoteException(client -> {
                if (!mProxyManager.isProxyedDeviceId(client.mDeviceId)) {
                    client.mCallback.setFocusAppearance(userState.getFocusStrokeWidthLocked(),
                            userState.getFocusColorLocked());
                }
            }));
        });

    }

    public AccessibilityTraceManager getTraceManager() {
        return mTraceManager;
    }

    /**
     * Bind input for accessibility services which request ime capabilities.
     */
    public void scheduleBindInput() {
        mMainHandler.sendMessage(obtainMessage(AccessibilityManagerService::bindInput, this));
    }

    private void bindInput() {
        synchronized (mLock) {
            // Keep records of these in case new Accessibility Services are enabled.
            mInputBound = true;
            AccessibilityUserState userState = getCurrentUserStateLocked();
            for (int i = userState.mBoundServices.size() - 1; i >= 0; i--) {
                final AccessibilityServiceConnection service = userState.mBoundServices.get(i);
                if (service.requestImeApis()) {
                    service.bindInputLocked();
                }
            }
        }
    }

    /**
     * Unbind input for accessibility services which request ime capabilities.
     */
    public void scheduleUnbindInput() {
        mMainHandler.sendMessage(obtainMessage(AccessibilityManagerService::unbindInput, this));
    }

    private void unbindInput() {
        synchronized (mLock) {
            mInputBound = false;
            AccessibilityUserState userState = getCurrentUserStateLocked();
            for (int i = userState.mBoundServices.size() - 1; i >= 0; i--) {
                final AccessibilityServiceConnection service = userState.mBoundServices.get(i);
                if (service.requestImeApis()) {
                    service.unbindInputLocked();
                }
            }
        }
    }

    /**
     * Start input for accessibility services which request ime capabilities.
     */
    public void scheduleStartInput(IRemoteAccessibilityInputConnection connection,
            EditorInfo editorInfo, boolean restarting) {
        mMainHandler.sendMessage(obtainMessage(AccessibilityManagerService::startInput, this,
                connection, editorInfo, restarting));
    }

    private void startInput(IRemoteAccessibilityInputConnection connection, EditorInfo editorInfo,
            boolean restarting) {
        synchronized (mLock) {
            // Keep records of these in case new Accessibility Services are enabled.
            mRemoteInputConnection = connection;
            mEditorInfo = editorInfo;
            mRestarting = restarting;
            AccessibilityUserState userState = getCurrentUserStateLocked();
            for (int i = userState.mBoundServices.size() - 1; i >= 0; i--) {
                final AccessibilityServiceConnection service = userState.mBoundServices.get(i);
                if (service.requestImeApis()) {
                    service.startInputLocked(connection, editorInfo, restarting);
                }
            }
        }
    }

    /**
     * Request input sessions from all accessibility services which request ime capabilities and
     * whose id is not in the ignoreSet
     */
    public void scheduleCreateImeSession(ArraySet<Integer> ignoreSet) {
        mMainHandler.sendMessage(obtainMessage(AccessibilityManagerService::createImeSession,
                this, ignoreSet));
    }

    private void createImeSession(ArraySet<Integer> ignoreSet) {
        synchronized (mLock) {
            mInputSessionRequested = true;
            AccessibilityUserState userState = getCurrentUserStateLocked();
            for (int i = userState.mBoundServices.size() - 1; i >= 0; i--) {
                final AccessibilityServiceConnection service = userState.mBoundServices.get(i);
                if ((!ignoreSet.contains(service.mId)) && service.requestImeApis()) {
                    service.createImeSessionLocked();
                }
            }
        }
    }

    /**
     * Enable or disable the sessions.
     *
     * @param sessions Sessions to enable or disable.
     * @param enabled True if enable the sessions or false if disable the sessions.
     */
    public void scheduleSetImeSessionEnabled(SparseArray<IAccessibilityInputMethodSession> sessions,
            boolean enabled) {
        mMainHandler.sendMessage(obtainMessage(AccessibilityManagerService::setImeSessionEnabled,
                this, sessions, enabled));
    }

    private void setImeSessionEnabled(SparseArray<IAccessibilityInputMethodSession> sessions,
            boolean enabled) {
        synchronized (mLock) {
            AccessibilityUserState userState = getCurrentUserStateLocked();
            for (int i = userState.mBoundServices.size() - 1; i >= 0; i--) {
                final AccessibilityServiceConnection service = userState.mBoundServices.get(i);
                if (sessions.contains(service.mId) && service.requestImeApis()) {
                    service.setImeSessionEnabledLocked(sessions.get(service.mId), enabled);
                }
            }
        }
    }

    @Override
    @RequiresNoPermission
    public void registerUserInitializationCompleteCallback(
            IUserInitializationCompleteCallback callback) {
        boolean isInitialized = false;
        int currentUserId = 0;
        synchronized (mLock) {
            mUserInitializationCompleteCallbacks.add(callback);
            if (isServiceInitializedLocked()) {
                isInitialized = true;
                currentUserId = getCurrentUserIdLocked();
            }
        }
        if (isInitialized) {
            // If the user has been initialized before the caller register the callback,
            // send the userInitializationComplete directly.
            try {
                callback.onUserInitializationComplete(currentUserId);
            } catch (RemoteException e) {
                Slog.e(
                        LOG_TAG,
                        "Error while dispatching userInitializationComplete callback: ",
                        e);
            }
        }
    }

    @Override
    @RequiresNoPermission
    public void unregisterUserInitializationCompleteCallback(
            IUserInitializationCompleteCallback callback) {
        synchronized (mLock) {
            mUserInitializationCompleteCallbacks.remove(callback);
        }
    }

    @Override
    @EnforcePermission(INJECT_EVENTS)
    public void injectInputEventToInputFilter(InputEvent event) {
        injectInputEventToInputFilter_enforcePermission();

        if (waitForInputFilterInstalled()) {
            mInputFilter.onInputEvent(event, FLAG_PASS_TO_USER | FLAG_INJECTED);
        } else {
            Slog.w(LOG_TAG, "Cannot injectInputEventToInputFilter because the "
                    + "AccessibilityInputFilter is not installed.");
        }
    }

    private final class SendWindowStateChangedEventRunnable implements Runnable {

        private final AccessibilityEvent mPendingEvent;
        private final int mWindowId;
        private final int mUserId;

        SendWindowStateChangedEventRunnable(@NonNull AccessibilityEvent event,
                @UserIdInt int userId, int windowId) {
            mPendingEvent = event;
            mWindowId = windowId;
            mUserId = userId;
        }

        @Override
        public void run() {
            synchronized (mLock) {
                Slog.w(LOG_TAG, " wait for adding window timeout: " + mWindowId);
                sendPendingEventLocked();
            }
        }

        @GuardedBy("mLock")
        private void sendPendingEventLocked() {
            mSendWindowStateChangedEventRunnables.remove(this);
            int userId = enableConcurrentUiAutomation() ? mUserId : mCurrentUserId;
            dispatchAccessibilityEventLocked(mPendingEvent, userId);
        }

        private int getWindowId() {
            return mWindowId;
        }
    }

    @VisibleForTesting
    public static class ManagerPackageMonitor extends PackageMonitor {
        private final AccessibilityManagerService mManagerService;
        public ManagerPackageMonitor(AccessibilityManagerService managerService) {
            super(/* supportsPackageRestartQuery = */ true);
            mManagerService = managerService;
        }

        @Override
        public void onSomePackagesChanged() {
            if (mManagerService.mTraceManager.isA11yTracingEnabledForTypes(
                    FLAGS_PACKAGE_BROADCAST_RECEIVER)) {
                mManagerService.mTraceManager.logTrace(LOG_TAG + ".PM.onSomePackagesChanged",
                        FLAGS_PACKAGE_BROADCAST_RECEIVER);
            }

            final int userId = getChangingUserId();
            List<AccessibilityServiceInfo> parsedAccessibilityServiceInfos = mManagerService
                    .parseAccessibilityServiceInfos(userId);
            List<AccessibilityShortcutInfo> parsedAccessibilityShortcutInfos = mManagerService
                    .parseAccessibilityShortcutInfos(userId);
            Set<ComponentName> validA11yTileServices =
                    AccessibilityTileUtils.getValidA11yTileServices(
                            mManagerService.mContext,
                            LocalServices.getService(PackageManagerInternal.class),
                            parsedAccessibilityServiceInfos,
                            parsedAccessibilityShortcutInfos,
                            userId
                    );
            synchronized (mManagerService.getLock()) {
                // Only continue setting up the packages if the service has been initialized.
                // See: b/340927041
                if (!mManagerService.isServiceInitializedLocked()) {
                    Slog.w(LOG_TAG,
                            "onSomePackagesChanged: service not initialized, skip the callback.");
                    return;
                }

                // Only the profile parent can install accessibility services.
                // Therefore we ignore packages from linked profiles.
                if (userId != mManagerService.getCurrentUserIdLocked()) {
                    return;
                }
                mManagerService.scheduleUpdatePermittedServices(userId);
                mManagerService.onSomePackagesChangedLocked(parsedAccessibilityServiceInfos,
                        parsedAccessibilityShortcutInfos, validA11yTileServices);
            }
        }

        @Override
        public void onPackageUpdateFinished(String packageName, int uid) {
            // The package should already be removed from mBoundServices, and added into
            // mBindingServices in binderDied() during updating. Remove services from  this
            // package from mBindingServices, and then update the user state to re-bind new
            // versions of them.
            if (mManagerService.mTraceManager.isA11yTracingEnabledForTypes(
                    FLAGS_PACKAGE_BROADCAST_RECEIVER)) {
                mManagerService.mTraceManager.logTrace(
                        LOG_TAG + ".PM.onPackageUpdateFinished",
                        FLAGS_PACKAGE_BROADCAST_RECEIVER,
                        "packageName=" + packageName + ";uid=" + uid);
            }
            final int userId = getChangingUserId();
            List<AccessibilityServiceInfo> parsedAccessibilityServiceInfos = mManagerService
                    .parseAccessibilityServiceInfos(userId);
            List<AccessibilityShortcutInfo> parsedAccessibilityShortcutInfos =
                    mManagerService.parseAccessibilityShortcutInfos(userId);
            Set<ComponentName> validA11yTileServices =
                    AccessibilityTileUtils.getValidA11yTileServices(
                            mManagerService.mContext,
                            LocalServices.getService(PackageManagerInternal.class),
                            parsedAccessibilityServiceInfos,
                            parsedAccessibilityShortcutInfos,
                            userId
                    );
            synchronized (mManagerService.getLock()) {
                // Only continue setting up the packages if the service has been initialized.
                // See: b/340927041
                if (Flags.guardPackageMonitorBootCallbacks()
                        && !mManagerService.isServiceInitializedLocked()) {
                    Slog.w(LOG_TAG,
                            "onPackageUpdateFinished: service not initialized, skip the callback.");
                    return;
                }

                if (userId != mManagerService.getCurrentUserIdLocked()) {
                    return;
                }
                mManagerService.scheduleUpdatePermittedServices(userId);
                final AccessibilityUserState userState = mManagerService.getUserStateLocked(userId);
                final boolean reboundAService = userState.getBindingServicesLocked().removeIf(
                        component -> component != null
                                && component.getPackageName().equals(packageName))
                        || userState.mCrashedServices.removeIf(component -> component != null
                        && component.getPackageName().equals(packageName));
                // Reloads the installed services info to make sure the rebound service could
                // get a new one.
                userState.mInstalledServicesMap.clear();
                final boolean configurationChanged;
                configurationChanged = mManagerService.readConfigurationForUserStateLocked(
                        userState, parsedAccessibilityServiceInfos,
                        parsedAccessibilityShortcutInfos,
                        validA11yTileServices
                );
                if (reboundAService || configurationChanged) {
                    mManagerService.onUserStateChangedLocked(userState);
                }
                // Passing 0 for restoreFromSdkInt to have this migration check execute each
                // time. It can make sure a11y button settings are correctly if there's an a11y
                // service updated and modifies the a11y button configuration.
                mManagerService.migrateAccessibilityButtonSettingsIfNecessaryLocked(
                        userState, packageName, /* restoreFromSdkInt = */0);
            }
        }

        @Override
        public void onPackageRemoved(String packageName, int uid) {
            if (mManagerService.mTraceManager.isA11yTracingEnabledForTypes(
                    FLAGS_PACKAGE_BROADCAST_RECEIVER)) {
                mManagerService.mTraceManager.logTrace(LOG_TAG + ".PM.onPackageRemoved",
                        FLAGS_PACKAGE_BROADCAST_RECEIVER,
                        "packageName=" + packageName + ";uid=" + uid);
            }

            final int userId = getChangingUserId();
            synchronized (mManagerService.getLock()) {
                // Only continue setting up the packages if the service has been initialized.
                // See: b/340927041
                if (Flags.guardPackageMonitorBootCallbacks()
                        && !mManagerService.isServiceInitializedLocked()) {
                    Slog.w(LOG_TAG,
                            "onPackageRemoved: service not initialized, skip the callback.");
                    return;
                }

                // Only the profile parent can install accessibility services.
                // Therefore we ignore packages from linked profiles.
                if (userId != mManagerService.getCurrentUserIdLocked()) {
                    return;
                }
                mManagerService.scheduleUpdatePermittedServices(userId);
                mManagerService.onPackageRemovedLocked(packageName);
            }
        }

        /**
         * Handles instances in which a package or packages have forcibly stopped.
         *
         * @param intent intent containing package event information.
         * @param uid linux process user id (different from Android user id).
         * @param packages array of package names that have stopped.
         * @param doit whether to try and handle the stop or just log the trace.
         *
         * @return {@code true} if doit == {@code false}
         * and at least one of the provided packages is enabled.
         * In any other case, returns {@code false}.
         * This is to indicate whether further action is necessary.
         */
        @Override
        public boolean onHandleForceStop(Intent intent, String[] packages,
                int uid, boolean doit) {
            if (mManagerService.mTraceManager.isA11yTracingEnabledForTypes(
                    FLAGS_PACKAGE_BROADCAST_RECEIVER)) {
                mManagerService.mTraceManager.logTrace(LOG_TAG + ".PM.onHandleForceStop",
                        FLAGS_PACKAGE_BROADCAST_RECEIVER,
                        "intent=" + intent + ";packages=" + Arrays.toString(packages)
                                + ";uid=" + uid + ";doit=" + doit);
            }
            synchronized (mManagerService.getLock()) {
                final int userId = getChangingUserId();
                // Only continue setting up the packages if the service has been initialized.
                // See: b/340927041
                if (Flags.guardPackageMonitorBootCallbacks()
                        && !mManagerService.isServiceInitializedLocked()) {
                    Slog.w(LOG_TAG,
                            "onHandleForceStop: service not initialized, skip the callback.");
                    return false;
                }

                // Only the profile parent can install accessibility services.
                // Therefore we ignore packages from linked profiles.
                if (userId != mManagerService.getCurrentUserIdLocked()) {
                    return false;
                }
                final AccessibilityUserState userState = mManagerService.getUserStateLocked(userId);

                if (!doit) {
                    // if we're not handling the stop here, then we only need to know
                    // if any of the force-stopped packages are currently enabled.
                    return userState.mEnabledServices.stream().anyMatch(
                            (comp) -> Arrays.stream(packages).anyMatch(
                                    (pkg) -> pkg.equals(comp.getPackageName()))
                    );
                } else if (mManagerService.onPackagesForceStoppedLocked(packages, userState)) {
                    mManagerService.onUserStateChangedLocked(userState);
                }
                return false;
            }
        }

        @Override
        public boolean onPackageChanged(String packageName, int uid, String[] components) {
            // We care about all package changes, not just the whole package itself which is
            // default behavior.
            return true;
        }
    }

    void sendPendingWindowStateChangedEventsForAvailableWindowLocked(int windowId) {
        final int eventSize =  mSendWindowStateChangedEventRunnables.size();
        for (int i = eventSize - 1; i >= 0; i--) {
            final SendWindowStateChangedEventRunnable runnable =
                    mSendWindowStateChangedEventRunnables.get(i);
            if (runnable.getWindowId() == windowId) {
                mMainHandler.removeCallbacks(runnable);
                runnable.sendPendingEventLocked();
            }
        }
    }

    /**
     * Postpones the {@link AccessibilityEvent} with
     * {@link AccessibilityEvent#TYPE_WINDOW_STATE_CHANGED}
     * which doesn't have the corresponding window until the window is added or timeout.
     *
     * @param event The event.
     * @param userId The user ID.
     * @return {@code true} if the event is postponed.
     */
    private boolean postponeWindowStateEvent(AccessibilityEvent event, @UserIdInt int userId) {
        synchronized (mLock) {
            final int resolvedWindowId = mA11yWindowManager.resolveParentWindowIdLocked(
                    event.getRealWindowId());
            if (mA11yWindowManager.findWindowInfoByIdLocked(resolvedWindowId) != null) {
                return false;
            }
            final SendWindowStateChangedEventRunnable pendingRunnable =
                    new SendWindowStateChangedEventRunnable(new AccessibilityEvent(event), userId,
                            resolvedWindowId);
            mMainHandler.postDelayed(pendingRunnable,
                    POSTPONE_WINDOW_STATE_CHANGED_EVENT_TIMEOUT_MILLIS);
            mSendWindowStateChangedEventRunnables.add(pendingRunnable);
            return true;
        }
    }

    /** Used to attach accessibility overlays from the system itself i.e. magnification. */
    @EnforcePermission(INTERNAL_SYSTEM_WINDOW)
    @Override
    public void attachAccessibilityOverlayToDisplay(int displayId, SurfaceControl sc) {
        attachAccessibilityOverlayToDisplay_enforcePermission();
        mMainHandler.sendMessage(
                obtainMessage(
                        AccessibilityManagerService::attachAccessibilityOverlayToDisplayInternal,
                        this,
                        -1,
                        displayId,
                        sc,
                        null));
    }

    /** Called by services to attach accessibility overlays. */
    @Override
    public void attachAccessibilityOverlayToDisplay(
            int interactionId,
            int displayId,
            SurfaceControl sc,
            IAccessibilityInteractionConnectionCallback callback) {
        mMainHandler.sendMessage(
                obtainMessage(
                        AccessibilityManagerService::attachAccessibilityOverlayToDisplayInternal,
                        this,
                        interactionId,
                        displayId,
                        sc,
                        callback));
    }

    @Override
    public int performScreenCapture(
            ScreenCaptureInternal.LayerCaptureArgs captureArgs,
            ScreenCaptureInternal.ScreenCaptureListener captureListener) {
        return ScreenCaptureInternal.captureLayers(captureArgs, captureListener);
    }

    @VisibleForTesting
    int getShortcutTypeForGenericShortcutCalls(int userId) {
        int navigationMode = Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.NAVIGATION_MODE, -1, userId);
        return (navigationMode == NAV_BAR_MODE_GESTURAL) ? GESTURE : SOFTWARE;
    }

    void attachAccessibilityOverlayToDisplayInternal(
            int interactionId,
            int displayId,
            SurfaceControl sc,
            IAccessibilityInteractionConnectionCallback callback) {
        int result;
        if (!mA11yOverlayLayers.contains(displayId)) {
            mA11yOverlayLayers.put(displayId, mWindowManagerService.getA11yOverlayLayer(displayId));
        }
        SurfaceControl parent = mA11yOverlayLayers.get(displayId);
        if (parent == null) {
            Slog.e(LOG_TAG, "Unable to get accessibility overlay SurfaceControl.");
            mA11yOverlayLayers.remove(displayId);
            result = AccessibilityService.OVERLAY_RESULT_INVALID;
        } else {
            SurfaceControl.Transaction t = new SurfaceControl.Transaction();
            t.reparent(sc, parent).setTrustedOverlay(sc, true).apply();
            t.close();
            result = AccessibilityService.OVERLAY_RESULT_SUCCESS;
        }

        sc.release();

        if (callback != null) {
            // Send the result back to the service.
            try {
                callback.sendAttachOverlayResult(result, interactionId);
            } catch (RemoteException re) {
                Slog.e(LOG_TAG, "Exception while attaching overlay.", re);
                // the other side will time out
            }
        }
    }

    /**
     * Bypasses the timeout restriction if volume key shortcut assigned.
     */
    private void skipVolumeShortcutDialogTimeoutRestriction(int userId) {
        persistIntToSetting(
                userId,
                Settings.Secure.SKIP_ACCESSIBILITY_SHORTCUT_DIALOG_TIMEOUT_RESTRICTION,
                /* true */ 1);
    }

    /**
     * Log the metric when the user add/remove qs shortcut for accessibility features. Use the
     * callingUid to know where the users configure the a11y qs shortcuts.
     */
    private void logMetricForQsShortcutConfiguration(boolean enable, int numOfFeatures) {
        if (numOfFeatures <= 0) {
            // Skip logging metric if no a11y features are configured
            return;
        }
        String metricId = enable ? METRIC_ID_QS_SHORTCUT_ADD : METRIC_ID_QS_SHORTCUT_REMOVE;
        Counter.logIncrementWithUid(metricId, Binder.getCallingUid(), numOfFeatures);
    }

    private void assertNoTapShortcut(@UserShortcutType int shortcutType) {
        if ((shortcutType & TRIPLETAP) != 0) {
            throw new IllegalArgumentException("Tap shortcuts are not supported.");
        }
    }

    /**
     * Returns true if AccessibilityInputFilter is installed and ready to receive injected events.
     */
    protected boolean canInjectInputEvents() {
        return waitForInputFilterInstalled();
    }

    /**
     * Returns true if the input filter is installed before time-out. This method should not be
     * called on the main thread as it can block.
     */
    private boolean waitForInputFilterInstalled() {
        synchronized (mLock) {
            final long endMillis =
                    SystemClock.uptimeMillis() + WAIT_INPUT_FILTER_INSTALL_TIMEOUT_MS;
            while (!mInputFilterInstalled && (SystemClock.uptimeMillis() < endMillis)) {
                try {
                    mLock.wait(endMillis - SystemClock.uptimeMillis());
                } catch (InterruptedException ie) {
                    /* ignore */
                }
            }
        }
        return mInputFilterInstalled && mInputFilter != null;
    }

    /**
     * Returns true if MagnificationConnection is available before time-out. This method should not
     * be called on the main thread as it can block.
     */
    private boolean waitForMagnificationConnection() {
        synchronized (mLock) {
            final long endMillis =
                    SystemClock.uptimeMillis() + WAIT_MAGNIFICATION_CONNECTION_TIMEOUT_MILLIS;
            while (!getMagnificationConnectionManager().isConnected()
                    && (SystemClock.uptimeMillis() < endMillis)) {
                try {
                    mLock.wait(endMillis - SystemClock.uptimeMillis());
                } catch (InterruptedException ie) {
                    /* ignore */
                }
            }
        }
        return getMagnificationConnectionManager().isConnected();
    }

    Set<String> getPermittedAccessibilityServicePackages(
            @Nullable List<String> adminPermittedServices, int userId) {

        // If an Enterprise Admin explicitly set an allowlist, Admin intent overrides AAPM.
        if (adminPermittedServices != null) {
            return getPermittedServicesLegacy(adminPermittedServices, userId);
        }

        final boolean apmOn = mUmi.hasUserRestriction(
                UserManager.DISALLOW_NON_TOOL_ACCESSIBILITY_SERVICE, userId);

        if (!apmOn) {
            return getPermittedServicesLegacy(adminPermittedServices, userId);
        }

        return getPermittedServicesStrictApm(userId);
    }

    private Set<String> getPermittedServicesLegacy(
            @Nullable List<String> adminPermittedServices, int userId) {

        // If adminPermittedServices is null, it means no admin policy is set.
        if (adminPermittedServices == null) {
            return null;
        }
        Set<String> resultSet = new HashSet<>(adminPermittedServices);

        // Find all installed system services
        List<AccessibilityServiceInfo> installedServices = getInstalledAccessibilityServiceList(
                userId).getList();
        if (installedServices != null) {
            for (AccessibilityServiceInfo service : installedServices) {
                ServiceInfo serviceInfo = service.getResolveInfo().serviceInfo;
                if (serviceInfo != null
                        && (serviceInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                    resultSet.add(serviceInfo.packageName);
                }
            }
        }
        return resultSet;
    }

    private Set<String> getPermittedServicesStrictApm(int userId) {

        List<AccessibilityServiceInfo> installedServices = getInstalledAccessibilityServiceList(
                userId).getList();

        if (installedServices == null || installedServices.isEmpty()) {
            return new HashSet<>();
        }

        // Find all packages that contain at least one non-tool service
        Set<String> packagesWithNonTools = new HashSet<>();
        for (AccessibilityServiceInfo service : installedServices) {
            if (!service.isAccessibilityTool()) {
                ServiceInfo serviceInfo = service.getResolveInfo().serviceInfo;
                if (serviceInfo != null) {
                    if (DEBUG) {
                        Slog.d(LOG_TAG, "non tool package name: " + serviceInfo.packageName);
                    }
                    packagesWithNonTools.add(serviceInfo.packageName);
                }
            }
        }

        /*
         * Filters installed accessibility services to determine which packages are permitted
         * to run, particularly when Advanced Protection Mode (APM) is active.
         *
         * Note: If an Enterprise Admin policy is active, it takes precedence and this method
         * is not called (handled in getPermittedAccessibilityServicePackages).
         *
         * * Packages must satisfy these conditions:
         * 1. Be a system app OR an explicitly marked accessibility tool (isSystem || isTool).
         * 2. The package must NOT contain any non-tool accessibility service (enforcing the
         * policy that one non-tool service blocks the entire package).
         */
        Set<String> finalAllowedPackageNames = new HashSet<>();
        for (AccessibilityServiceInfo service : installedServices) {
            ServiceInfo serviceInfo = service.getResolveInfo().serviceInfo;
            if (serviceInfo == null || serviceInfo.applicationInfo == null) continue;

            String packageName = serviceInfo.packageName;
            boolean isSystem =
                    (serviceInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            boolean isTool = service.isAccessibilityTool();

            // Must be System OR Tool
            if (isSystem || isTool) {
                // Must NOT contain any non-tool service
                boolean packageContainsNonToolService = packagesWithNonTools.contains(packageName);

                if (!packageContainsNonToolService) {
                    finalAllowedPackageNames.add(packageName);
                }
            }
        }

        return finalAllowedPackageNames;
    }

    @VisibleForTesting
    static String getSettingsAppPackage(Context context) {
        String settingsAppPackage = null;
        PackageManager packageManager = context.getPackageManager();
        if (packageManager != null) {
            List<ResolveInfo> results = packageManager.queryIntentActivities(
                    new Intent(Settings.ACTION_SETTINGS),
                    PackageManager.MATCH_SYSTEM_ONLY);
            if (!results.isEmpty()) {
                settingsAppPackage = results.getFirst().activityInfo.applicationInfo.packageName;
            }
        }
        return !TextUtils.isEmpty(settingsAppPackage)
                ? settingsAppPackage : "com.android.settings";
    }
}
