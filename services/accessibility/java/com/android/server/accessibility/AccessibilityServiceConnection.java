/*
 ** Copyright 2017, The Android Open Source Project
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

import static android.accessibilityservice.AccessibilityService.SoftKeyboardController.ENABLE_IME_FAIL_UNKNOWN;
import static android.accessibilityservice.AccessibilityService.SoftKeyboardController.ENABLE_IME_SUCCESS;
import static android.content.IntentFilter.SYSTEM_HIGH_PRIORITY;
import static android.os.Trace.TRACE_TAG_WINDOW_MANAGER;

import static com.android.internal.util.function.pooled.PooledLambda.obtainMessage;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.AccessibilityTrace;
import android.accessibilityservice.BrailleDisplayController;
import android.accessibilityservice.IAccessibilityServiceClient;
import android.accessibilityservice.IBrailleDisplayController;
import android.accessibilityservice.TouchInteractionController;
import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.annotation.UserIdInt;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ParceledListSlice;
import android.content.pm.ResolveInfo;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Message;
import android.os.Process;
import android.os.RemoteException;
import android.os.Trace;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Slog;
import android.view.Display;
import android.view.MotionEvent;

import com.android.internal.inputmethod.IAccessibilityInputMethodSession;
import com.android.internal.inputmethod.IAccessibilityInputMethodSessionCallback;
import com.android.internal.util.LatencyTracker;
import com.android.server.inputmethod.InputMethodManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.WindowManagerInternal;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * This class represents an accessibility service. It stores all per service
 * data required for the service management, provides API for starting/stopping the
 * service and is responsible for adding/removing the service in the data structures
 * for service management. The class also exposes configuration interface that is
 * passed to the service it represents as soon it is bound. It also serves as the
 * connection for the service.
 */
class AccessibilityServiceConnection extends AbstractAccessibilityServiceConnection {
    private static final String LOG_TAG = AccessibilityServiceConnection.class.getSimpleName();
    private static final int UID_UNKNOWN = -1;
    static final String LATENCY_TRACKING_TAG = "LatencyTrackerFrameWorkStart";

    /*
     Holding a weak reference so there isn't a loop of references. AccessibilityUserState keeps
     lists of bound and binding services. These are freed on user changes, but just in case it
     somehow gets lost the weak reference will let the memory get GCed.

     Having the reference be null when being called is a very bad sign, but we check the condition.
    */
    final WeakReference<AccessibilityUserState> mUserStateWeakReference;
    @UserIdInt
    final int mUserId;
    final Intent mIntent;
    final ActivityTaskManagerInternal mActivityTaskManagerService;

    private BrailleDisplayConnection mBrailleDisplayConnection;
    private List<Bundle> mTestBrailleDisplays = null;

    private final Handler mMainHandler;
    private UsbDeviceReceiver mUsbDeviceReceiverReceiver;
    // The serial number of the braille display which USB permission was last granted for. Needed to
    // automatically re-grant USB permission to this same braille display if unplugged and connected
    // again in the same accessibility service session.
    private String mConnectedBrailleDisplaySerialNumber = null;

    private static final class AccessibilityInputMethodSessionCallback
            extends IAccessibilityInputMethodSessionCallback.Stub {
        @UserIdInt
        private final int mUserId;

        AccessibilityInputMethodSessionCallback(@UserIdInt int userId) {
            mUserId = userId;
        }

        @RequiresNoPermission
        @Override
        public void sessionCreated(@NonNull IAccessibilityInputMethodSession session, int id) {
            Trace.traceBegin(TRACE_TAG_WINDOW_MANAGER, "ASC.sessionCreated");
            final long ident = Binder.clearCallingIdentity();
            try {
                InputMethodManagerInternal.get()
                        .onSessionForAccessibilityCreated(id, session, mUserId);
            } finally {
                Binder.restoreCallingIdentity(ident);
            }
            Trace.traceEnd(TRACE_TAG_WINDOW_MANAGER);
        }
    }

    private class UsbDeviceReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            UsbDevice device =
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice.class);
            if (device != null) {
                String action = intent.getAction();
                if (action != null && action.equals(UsbManager.ACTION_USB_DEVICE_ATTACHED)) {
                    onDeviceAttached(device);
                }
            }
        }
    }

    AccessibilityServiceConnection(@Nullable AccessibilityUserState userState,
            Context context, ComponentName componentName,
            AccessibilityServiceInfo accessibilityServiceInfo, int id, Handler mainHandler,
            Object lock, AccessibilitySecurityPolicy securityPolicy,
            AccessibilitySystemSupport systemSupport,
            AccessibilityTrace trace, WindowManagerInternal windowManagerInternal,
            SystemActionPerformer systemActionPerfomer, AccessibilityWindowManager awm,
            ActivityTaskManagerInternal activityTaskManagerService, @UserIdInt int userId) {
        super(context, componentName, accessibilityServiceInfo, id, mainHandler, lock,
                securityPolicy, systemSupport, trace, windowManagerInternal, systemActionPerfomer,
                awm, userId);
        mUserStateWeakReference = new WeakReference<AccessibilityUserState>(userState);
        // the user ID doesn't matter when userState is null, because it is null only when this is a
        // ProxyAccessibilityServiceConnection, for which it never creates an IME session and uses
        // the user ID.
        mUserId = userState == null ? UserHandle.USER_NULL : userState.mUserId;
        mIntent = new Intent().setComponent(mComponentName);
        mMainHandler = mainHandler;
        mIntent.putExtra(Intent.EXTRA_CLIENT_LABEL,
                com.android.internal.R.string.accessibility_binding_label);
        mActivityTaskManagerService = activityTaskManagerService;
        final long identity = Binder.clearCallingIdentity();
        try {
            mIntent.putExtra(Intent.EXTRA_CLIENT_INTENT, mSystemSupport.getPendingIntentActivity(
                    mContext, 0, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                    PendingIntent.FLAG_IMMUTABLE));
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    public void bindLocked() {
        AccessibilityUserState userState = mUserStateWeakReference.get();
        if (userState == null) return;
        final long identity = Binder.clearCallingIdentity();
        try {
            int flags = Context.BIND_AUTO_CREATE
                    | Context.BIND_FOREGROUND_SERVICE_WHILE_AWAKE
                    | Context.BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS
                    | Context.BIND_INCLUDE_CAPABILITIES;
            if (userState.getBindInstantServiceAllowedLocked()) {
                flags |= Context.BIND_ALLOW_INSTANT;
            }
            if (mClientBinder == null) {
                userState.getBindingServicesLocked().add(mComponentName);
                userState.addServiceConnectionLocked(this);
                if (android.view.accessibility.Flags.newShortcutLifecycle()) {
                    mMainHandler.postAtTime(
                            () -> LatencyTracker.getInstance(mContext).onActionStart(
                                    LatencyTracker.ACTION_A11Y_SERVICE_STARTUP_FRAMEWORK,
                                    mComponentName.flattenToString()),
                            LATENCY_TRACKING_TAG,
                            android.os.SystemClock.uptimeMillis());
                }
                if (!mContext.bindServiceAsUser(
                        mIntent, this, flags, new UserHandle(userState.mUserId))) {
                    userState.getBindingServicesLocked().remove(mComponentName);
                    userState.removeServiceConnectionLocked(this);
                }
            }
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        mActivityTaskManagerService.setAllowAppSwitches(mComponentName.flattenToString(),
                mAccessibilityServiceInfo.getResolveInfo().serviceInfo.applicationInfo.uid,
                userState.mUserId);

        if (isInSetupWizard()) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
            filter.setPriority(SYSTEM_HIGH_PRIORITY);
            mUsbDeviceReceiverReceiver = new UsbDeviceReceiver();
            mContext.registerReceiver(mUsbDeviceReceiverReceiver, filter);
        }
    }

    public void unbindLocked() {
        if (requestImeApis()) {
            mSystemSupport.unbindImeLocked(this);
        }
        mContext.unbindService(this);
        AccessibilityUserState userState = mUserStateWeakReference.get();
        if (userState == null) return;
        userState.removeServiceLocked(this);
        userState.removeServiceConnectionLocked(this);
        mSystemSupport.getMagnificationProcessor().resetAllIfNeeded(mId);
        mActivityTaskManagerService.setAllowAppSwitches(mComponentName.flattenToString(), -1,
                userState.mUserId);
        resetLocked();
        if (mUsbDeviceReceiverReceiver != null) {
            mContext.unregisterReceiver(mUsbDeviceReceiverReceiver);
            mConnectedBrailleDisplaySerialNumber = null;
        }
    }

    public boolean canRetrieveInteractiveWindowsLocked() {
        return mSecurityPolicy.canRetrieveWindowContentLocked(this) && mRetrieveInteractiveWindows;
    }

    @RequiresNoPermission
    @Override
    public void disableSelf() {
        if (svcConnTracingEnabled()) {
            logTraceSvcConn("disableSelf", "");
        }
        synchronized (mLock) {
            AccessibilityUserState userState = mUserStateWeakReference.get();
            if (userState == null) return;
            if (userState.getEnabledServicesLocked().remove(mComponentName)) {
                final long identity = Binder.clearCallingIdentity();
                try {
                    mSystemSupport.persistComponentNamesToSettingLocked(
                            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                            userState.getEnabledServicesLocked(), userState.mUserId);

                    mSystemSupport.onClientChangeLocked(false, mAssignedUserId);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
        }
    }

    /**
     * The binder that is currently in the process of being connected during
     * {@link #onServiceConnected}. This is used to deduplicate rapid, redundant OS callbacks
     * before they can trigger state modifications or window token leaks.
     *
     * <p>This differs from {@link AbstractAccessibilityServiceConnection#mClientBinder}, which
     * stores the finalized, established binder that has been fully initialized and linked
     * to death.</p>
     */
    private IBinder mConnectingService = null;

    @Override
    public void onServiceConnected(ComponentName componentName, IBinder service) {
        AccessibilityUserState userState = mUserStateWeakReference.get();
        if (Flags.fixA11yServiceConnectionRace()) {
            synchronized (mLock) {
                // if we are already connecting to this EXACT binder, ignore. This prevents
                // concurrent duplicate callbacks from leaking tokens or destroying them.
                if (mClientBinder == service || mConnectingService == service) {
                    return;
                }
                // Check if this connection was already unbound/cancelled.
                if (userState == null || !userState.getServiceConnections().contains(this)) {
                    return;
                }
                mConnectingService = service;
            }
        }

        if (!Flags.enableConcurrentUiAutomation()) {
            if (userState != null) {
                addWindowTokensForAllDisplays();
            }
        }

        boolean abortAndCleanupTokens = false;
        boolean shouldLogLatency = false;
        synchronized (mLock) {
            if (Flags.fixA11yServiceConnectionRace()) {
                if (userState == null || !userState.getServiceConnections().contains(this)) {
                    // If the userState is gone, or this connection was removed from the active
                    // list (meaning it was unbound/cancelled) while adding tokens, we abort.
                    abortAndCleanupTokens = true;
                } else {
                    if (mClientBinder != null) {
                        mClientBinder.unlinkToDeath(this, 0);
                    }
                    mClientBinder = service;
                    try {
                        mClientBinder.linkToDeath(this, 0);
                    } catch (RemoteException re) {
                        Slog.e(LOG_TAG, "Failed registering death link");
                        binderDied();
                        return;
                    }
                    mClient = IAccessibilityServiceClient.Stub.asInterface(service);
                    userState.addServiceLocked(this);
                    mSystemSupport.onClientChangeLocked(false, mAssignedUserId);
                    if (android.view.accessibility.Flags.newShortcutLifecycle()) {
                        shouldLogLatency = true;
                    }
                    // Initialize the service on the main handler after we're done setting up for
                    // the new configuration (for example, initializing the input filter).
                    mMainHandler.sendMessage(obtainMessage(
                            AccessibilityServiceConnection::initializeService, this));
                    if (requestImeApis()) {
                        mSystemSupport.requestImeLocked(this);
                    }
                }
            } else {
                if (mClientBinder != service) {
                    if (mClientBinder != null) {
                        mClientBinder.unlinkToDeath(this, 0);
                    }
                    mClientBinder = service;
                    try {
                        mClientBinder.linkToDeath(this, 0);
                    } catch (RemoteException re) {
                        Slog.e(LOG_TAG, "Failed registering death link");
                        binderDied();
                        return;
                    }
                }
                mClient = IAccessibilityServiceClient.Stub.asInterface(service);
                if (userState == null) return;
                userState.addServiceLocked(this);
                mSystemSupport.onClientChangeLocked(false, mAssignedUserId);
                if (android.view.accessibility.Flags.newShortcutLifecycle()) {
                    shouldLogLatency = true;
                }
                // Initialize the service on the main handler after we're done setting up for
                // the new configuration (for example, initializing the input filter).
                mMainHandler.sendMessage(obtainMessage(
                        AccessibilityServiceConnection::initializeService, this));
                if (requestImeApis()) {
                    mSystemSupport.requestImeLocked(this);
                }
            }
        }

        if (shouldLogLatency) {
            LatencyTracker.getInstance(mContext).onActionEnd(
                    LatencyTracker.ACTION_A11Y_SERVICE_STARTUP_FRAMEWORK);
            LatencyTracker.getInstance(mContext).onActionStart(
                    LatencyTracker.ACTION_A11Y_SERVICE_STARTUP_CLIENT_INIT,
                    mComponentName.flattenToString());
            LatencyTracker.getInstance(mContext).onActionStart(
                    LatencyTracker.ACTION_A11Y_SERVICE_STARTUP_CLIENT_UI,
                    mComponentName.flattenToString());
        }

        if (abortAndCleanupTokens) {
            onRemoved();
        }

        if (Flags.enableConcurrentUiAutomation()) {
            if (userState != null && !abortAndCleanupTokens) {
                addWindowTokensForAllDisplays();
            }
        }
    }

    @RequiresNoPermission
    @Override
    public AccessibilityServiceInfo getServiceInfo() {
        return mAccessibilityServiceInfo;
    }

    private void initializeService() {
        IAccessibilityServiceClient client = null;
        synchronized (mLock) {
            AccessibilityUserState userState = mUserStateWeakReference.get();
            if (Flags.fixA11yServiceConnectionRace()) {
                // If the connection was already unbound or reset (mClient == null), we must
                // return immediately to avoid stealing the binding token from a newly
                // initiated connection.
                if (userState == null || mClient == null) return;
            } else {
                if (userState == null) return;
            }
            final Set<ComponentName> bindingServices = userState.getBindingServicesLocked();
            final Set<ComponentName> crashedServices = userState.getCrashedServicesLocked();
            if (bindingServices.contains(mComponentName)
                    || crashedServices.contains(mComponentName)) {
                bindingServices.remove(mComponentName);
                crashedServices.remove(mComponentName);
                mAccessibilityServiceInfo.crashed = false;
                client = mClient;
            }
            // There's a chance that service is removed from enabled_accessibility_services setting
            // key, but skip unbinding because of it's in binding state. Unbinds it if it's
            // not in enabled service list.
            if (client != null && !userState.getEnabledServicesLocked().contains(mComponentName)) {
                mSystemSupport.onClientChangeLocked(false, mAssignedUserId);
                return;
            }

            if (Flags.fixA11yServiceConnectionRace()) {
                // If the token was already consumed (client == null) but we are still connected
                // and healthy (mClient != null), it means a previous redundant initializeService
                // message already ran and succeeded. We can safely ignore this duplicate.
                if (client == null && mClient != null) {
                    return;
                }
            }
        }
        if (client == null) {
            binderDied();
            return;
        }
        try {
            if (svcClientTracingEnabled()) {
                logTraceSvcClient("init",
                        this + "," + mId + "," + mOverlayWindowTokens.get(Display.DEFAULT_DISPLAY));
            }
            client.init(this, mId, mOverlayWindowTokens.get(Display.DEFAULT_DISPLAY));
        } catch (RemoteException re) {
            Slog.w(LOG_TAG, "Error while setting connection for service: " + client, re);
            binderDied();
        }
    }

    @Override
    public void onServiceDisconnected(ComponentName componentName) {
        binderDied();
        AccessibilityUserState userState = mUserStateWeakReference.get();
        if (userState != null) {
            mActivityTaskManagerService.setAllowAppSwitches(mComponentName.flattenToString(), -1,
                    userState.mUserId);
        }
    }

    @Override
    public void onNullBinding(ComponentName componentName) {
        // Per guidance from ServiceConnection we must call Context#unbindService here to
        // release the tracking resources associated with the ServiceConnection, to prevent
        // Background Activity Launches (BAL).
        synchronized (mLock) {
            unbindLocked();
        }
    }

    @Override
    protected boolean hasRightsToCurrentUserLocked() {
        // We treat calls from a profile as if made by its parent as profiles
        // share the accessibility state of the parent. The call below
        // performs the current profile parent resolution.
        final int callingUid = Binder.getCallingUid();
        if (callingUid == Process.ROOT_UID
                || callingUid == Process.SYSTEM_UID
                || callingUid == Process.SHELL_UID) {
            return true;
        }
        if (mSecurityPolicy.resolveProfileParentLocked(UserHandle.getUserId(callingUid))
                == mSystemSupport.getCurrentUserIdLocked()) {
            return true;
        }
        if (mSecurityPolicy.hasPermission(Manifest.permission.INTERACT_ACROSS_USERS)
                || mSecurityPolicy.hasPermission(Manifest.permission.INTERACT_ACROSS_USERS_FULL)) {
            return true;
        }
        return false;
    }

    @RequiresNoPermission
    @Override
    public boolean setSoftKeyboardShowMode(int showMode) {
        if (svcConnTracingEnabled()) {
            logTraceSvcConn("setSoftKeyboardShowMode", "showMode=" + showMode);
        }
        synchronized (mLock) {
            if (!hasRightsToCurrentUserLocked()) {
                return false;
            }
            final AccessibilityUserState userState = mUserStateWeakReference.get();
            if (userState == null) return false;

            final long identity = Binder.clearCallingIdentity();
            try {
                return userState.setSoftKeyboardModeLocked(showMode, mComponentName);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }
    }

    @RequiresNoPermission
    @Override
    public int getSoftKeyboardShowMode() {
        if (svcConnTracingEnabled()) {
            logTraceSvcConn("getSoftKeyboardShowMode", "");
        }
        final AccessibilityUserState userState = mUserStateWeakReference.get();
        final long identity = Binder.clearCallingIdentity();
        try {
            return (userState != null) ? userState.getSoftKeyboardShowModeLocked() : 0;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @RequiresNoPermission
    @Override
    public boolean switchToInputMethod(String imeId) {
        if (svcConnTracingEnabled()) {
            logTraceSvcConn("switchToInputMethod", "imeId=" + imeId);
        }
        synchronized (mLock) {
            if (!hasRightsToCurrentUserLocked()) {
                return false;
            }
        }
        final boolean result;
        final int callingUserId = UserHandle.getCallingUserId();
        final long identity = Binder.clearCallingIdentity();
        try {
            result = InputMethodManagerInternal.get().switchToInputMethod(imeId, callingUserId);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return result;
    }

    @RequiresNoPermission
    @Override
    @AccessibilityService.SoftKeyboardController.EnableImeResult
    public int setInputMethodEnabled(String imeId, boolean enabled) throws SecurityException {
        if (svcConnTracingEnabled()) {
            logTraceSvcConn("switchToInputMethod", "imeId=" + imeId);
        }
        synchronized (mLock) {
            if (!hasRightsToCurrentUserLocked()) {
                return ENABLE_IME_FAIL_UNKNOWN;
            }
        }

        final int callingUserId = UserHandle.getCallingUserId();
        final InputMethodManagerInternal inputMethodManagerInternal =
                InputMethodManagerInternal.get();

        final @AccessibilityService.SoftKeyboardController.EnableImeResult int checkResult;
        final long identity = Binder.clearCallingIdentity();
        try {
            checkResult = mSecurityPolicy.canEnableDisableInputMethod(imeId, this, callingUserId);
            if (checkResult != ENABLE_IME_SUCCESS) {
                return checkResult;
            }
            if (inputMethodManagerInternal.setInputMethodEnabled(imeId,
                        enabled, callingUserId)) {
                return ENABLE_IME_SUCCESS;
            }
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return ENABLE_IME_FAIL_UNKNOWN;
    }

    @RequiresNoPermission
    @Override
    public boolean isAccessibilityButtonAvailable() {
        if (svcConnTracingEnabled()) {
            logTraceSvcConn("isAccessibilityButtonAvailable", "");
        }
        synchronized (mLock) {
            if (!hasRightsToCurrentUserLocked()) {
                return false;
            }

            final long identity = Binder.clearCallingIdentity();
            try {
                AccessibilityUserState userState = mUserStateWeakReference.get();
                return (userState != null) && isAccessibilityButtonAvailableLocked(userState);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }
    }

    @Override
    public void binderDied() {
        synchronized (mLock) {
            // It is possible that this service's package was force stopped during
            // whose handling the death recipient is unlinked and still get a call
            // on binderDied since the call was made before we unlink but was
            // waiting on the lock we held during the force stop handling.
            if (!isConnectedLocked()) {
                return;
            }
            if (requestImeApis()) {
                mSystemSupport.unbindImeLocked(this);
            }
            mAccessibilityServiceInfo.crashed = true;
            AccessibilityUserState userState = mUserStateWeakReference.get();
            if (userState != null) {
                userState.serviceDisconnectedLocked(this);
            }
            mSystemSupport.getKeyEventDispatcher().flush(this);
            resetLocked();
            mSystemSupport.getMagnificationProcessor().resetAllIfNeeded(mId);
            mSystemSupport.onClientChangeLocked(false, mAssignedUserId);
        }
    }

    @Override
    public void resetLocked() {
        super.resetLocked();
        if (Flags.fixA11yServiceConnectionRace()) {
            mConnectingService = null;
        }
        if (android.view.accessibility.Flags.brailleDisplayHid()) {
            if (mBrailleDisplayConnection != null) {
                mBrailleDisplayConnection.disconnect();
            }
        }
    }

    public boolean isAccessibilityButtonAvailableLocked(AccessibilityUserState userState) {
        // If the service does not request the accessibility button, it isn't available
        if (!mRequestAccessibilityButton) {
            return false;
        }
        // If the accessibility button isn't currently shown, it cannot be available to services
        if (!mSystemSupport.isAccessibilityButtonShown()) {
            return false;
        }
        return true;
    }

    @Override
    public boolean isCapturingFingerprintGestures() {
        return (mClient != null)
                && mSecurityPolicy.canCaptureFingerprintGestures(this)
                && mCaptureFingerprintGestures;
    }

    @Override
    public void onFingerprintGestureDetectionActiveChanged(boolean active) {
        if (!isCapturingFingerprintGestures()) {
            return;
        }
        IAccessibilityServiceClient client;
        synchronized (mLock) {
            client = mClient;
        }
        if (client != null) {
            try {
                if (svcClientTracingEnabled()) {
                    logTraceSvcClient(
                            "onFingerprintCapturingGesturesChanged", String.valueOf(active));
                }
                mClient.onFingerprintCapturingGesturesChanged(active);
            } catch (RemoteException e) {
            }
        }
    }

    @Override
    public void onFingerprintGesture(int gesture) {
        if (!isCapturingFingerprintGestures()) {
            return;
        }
        IAccessibilityServiceClient client;
        synchronized (mLock) {
            client = mClient;
        }
        if (client != null) {
            try {
                if (svcClientTracingEnabled()) {
                    logTraceSvcClient("onFingerprintGesture", String.valueOf(gesture));
                }
                mClient.onFingerprintGesture(gesture);
            } catch (RemoteException e) {
            }
        }
    }

    @RequiresNoPermission
    @Override
    public void dispatchGesture(int sequence, ParceledListSlice gestureSteps, int displayId) {
        synchronized (mLock) {
            if (mClient != null && mSecurityPolicy.canPerformGestures(this)) {
                final long identity = Binder.clearCallingIdentity();
                try {
                    MotionEventInjector motionEventInjector =
                            mSystemSupport.getMotionEventInjectorForDisplayLocked(displayId);
                    if (wmTracingEnabled()) {
                        logTraceWM("isTouchOrFaketouchDevice", "");
                    }
                    if (motionEventInjector != null
                            && mWindowManagerService.isTouchOrFaketouchDevice()) {
                        motionEventInjector.injectEvents(
                                gestureSteps.getList(), mClient, sequence, displayId,
                                mAccessibilityServiceInfo.isAccessibilityTool());
                    } else {
                        try {
                            if (svcClientTracingEnabled()) {
                                logTraceSvcClient("onPerformGestureResult", sequence + ", false");
                            }
                            mClient.onPerformGestureResult(sequence, false);
                        } catch (RemoteException re) {
                            Slog.e(
                                    LOG_TAG,
                                    "Error sending motion event injection failure to " + mClient,
                                    re);
                        }
                    }
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }

            }
        }
    }

    @RequiresNoPermission
    @Override
    public void setFocusAppearance(int strokeWidth, int color) {
        AccessibilityUserState userState = mUserStateWeakReference.get();
        if (userState == null) {
            return;
        }

        synchronized (mLock) {
            if (!hasRightsToCurrentUserLocked()) {
                return;
            }

            if (!mSecurityPolicy.checkAccessibilityAccess(this)) {
                return;
            }

            if (userState.getFocusStrokeWidthLocked() == strokeWidth
                    && userState.getFocusColorLocked() == color) {
                return;
            }

            final long identity = Binder.clearCallingIdentity();
            try {
                // Sets the appearance data in the A11yUserState.
                userState.setFocusAppearanceLocked(strokeWidth, color);
                // Updates the appearance data in the A11yManager.
                mSystemSupport.onClientChangeLocked(false, mAssignedUserId);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }
    }

    public void notifyMotionEvent(MotionEvent event) {
        final Message msg = obtainMessage(
                AccessibilityServiceConnection::notifyMotionEventInternal,
                AccessibilityServiceConnection.this, event);
        mMainHandler.sendMessage(msg);
    }

    public void notifyTouchState(int displayId, int state) {
        final Message msg = obtainMessage(
                AccessibilityServiceConnection::notifyTouchStateInternal,
                AccessibilityServiceConnection.this, displayId, state);
        mMainHandler.sendMessage(msg);
    }

    public boolean requestImeApis() {
        return mRequestImeApis;
    }

    @Override
    protected void createImeSessionInternal() {
        final IAccessibilityServiceClient client = getClientSafely();
        if (client != null) {
            try {
                if (svcClientTracingEnabled()) {
                    logTraceSvcClient("createImeSession", "");
                }
                AccessibilityInputMethodSessionCallback
                        callback = new AccessibilityInputMethodSessionCallback(mUserId);
                client.createImeSession(callback);
            } catch (RemoteException re) {
                Slog.e(LOG_TAG, "Error requesting IME session from " + mClientBinder, re);
            }
        }
    }

    private void notifyMotionEventInternal(MotionEvent event) {
        final IAccessibilityServiceClient client = getClientSafely();
        if (client != null) {
            try {
                if (mTrace.isA11yTracingEnabled()) {
                    logTraceSvcClient(".onMotionEvent ",
                            event.toString());
                }
                client.onMotionEvent(event);
            } catch (RemoteException re) {
                Slog.e(LOG_TAG, "Error sending motion event to" + mClientBinder, re);
            }
        }
    }

    private void notifyTouchStateInternal(int displayId, int state) {
        final IAccessibilityServiceClient client = getClientSafely();
        if (client != null) {
            try {
                if (mTrace.isA11yTracingEnabled()) {
                    logTraceSvcClient(".onTouchStateChanged ",
                            TouchInteractionController.stateToString(state));
                }
                client.onTouchStateChanged(displayId, state);
            } catch (RemoteException re) {
                Slog.e(LOG_TAG, "Error sending motion event to" + mClientBinder, re);
            }
        }
    }

    private void checkAccessibilityAccessLocked() {
        if (!hasRightsToCurrentUserLocked()
                || !mSecurityPolicy.checkAccessibilityAccess(this)) {
            throw new SecurityException("Caller does not have accessibility access");
        }
    }

    /**
     * Sets up a BrailleDisplayConnection interface for the requested Bluetooth-connected
     * Braille display.
     *
     * @param bluetoothAddress The address from
     *                         {@link android.bluetooth.BluetoothDevice#getAddress()}.
     */
    @Override
    @EnforcePermission(Manifest.permission.BLUETOOTH_CONNECT)
    public void connectBluetoothBrailleDisplay(
            @NonNull String bluetoothAddress, @NonNull IBrailleDisplayController controller) {
        connectBluetoothBrailleDisplay_enforcePermission();
        if (!android.view.accessibility.Flags.brailleDisplayHid()) {
            throw new IllegalStateException("Flag BRAILLE_DISPLAY_HID not enabled");
        }
        Objects.requireNonNull(bluetoothAddress);
        Objects.requireNonNull(controller);
        if (!BluetoothAdapter.checkBluetoothAddress(bluetoothAddress)) {
            throw new IllegalArgumentException(
                    bluetoothAddress + " is not a valid Bluetooth address");
        }
        final BluetoothManager bluetoothManager =
                mContext.getSystemService(BluetoothManager.class);
        final String bluetoothDeviceName = bluetoothManager == null ? null :
                bluetoothManager.getAdapter().getBondedDevices().stream()
                        .filter(device -> device.getAddress().equalsIgnoreCase(bluetoothAddress))
                        .map(BluetoothDevice::getName)
                        .findFirst().orElse(null);
        synchronized (mLock) {
            checkAccessibilityAccessLocked();
            if (mBrailleDisplayConnection != null) {
                throw new IllegalStateException(
                        "This service already has a connected Braille display");
            }
            BrailleDisplayConnection connection = new BrailleDisplayConnection(mLock, this);
            if (mTestBrailleDisplays != null) {
                connection.setTestData(mTestBrailleDisplays);
            }
            connection.connectLocked(
                    bluetoothAddress,
                    bluetoothDeviceName,
                    BrailleDisplayConnection.BUS_BLUETOOTH,
                    controller);
        }
    }

    /**
     * Sets up a BrailleDisplayConnection interface for the requested USB-connected
     * Braille display.
     *
     * <p>The caller package must already have USB permission for this {@link UsbDevice}.
     */
    @RequiresNoPermission
    @Override
    @NonNull
    public void connectUsbBrailleDisplay(@NonNull UsbDevice usbDevice,
            @NonNull IBrailleDisplayController controller) {
        if (!android.view.accessibility.Flags.brailleDisplayHid()) {
            throw new IllegalStateException("Flag BRAILLE_DISPLAY_HID not enabled");
        }
        Objects.requireNonNull(usbDevice);
        Objects.requireNonNull(controller);
        final UsbManager usbManager = (UsbManager) mContext.getSystemService(Context.USB_SERVICE);
        final String usbSerialNumber;
        final int uid = Binder.getCallingUid();
        final int pid = Binder.getCallingPid();
        final long identity = Binder.clearCallingIdentity();
        try {
            if (usbManager == null || !usbManager.hasPermission(
                    usbDevice, mComponentName.getPackageName(), /*pid=*/ pid, /*uid=*/ uid)) {
                throw new SecurityException(
                        "Caller does not have permission to access this UsbDevice");
            }
            usbSerialNumber = usbDevice.getSerialNumber();
            if (TextUtils.isEmpty(usbSerialNumber)) {
                // If the UsbDevice does not report a serial number for locating the HIDRAW
                // node then notify connection error ERROR_BRAILLE_DISPLAY_NOT_FOUND.
                try {
                    controller.onConnectionFailed(BrailleDisplayController.BrailleDisplayCallback
                            .FLAG_ERROR_BRAILLE_DISPLAY_NOT_FOUND);
                } catch (RemoteException e) {
                    Slog.e(LOG_TAG, "Error calling onConnectionFailed", e);
                }
                return;
            }
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        synchronized (mLock) {
            checkAccessibilityAccessLocked();
            if (mBrailleDisplayConnection != null) {
                throw new IllegalStateException(
                        "This service already has a connected Braille display");
            }
            BrailleDisplayConnection connection = new BrailleDisplayConnection(mLock, this);
            if (mTestBrailleDisplays != null) {
                connection.setTestData(mTestBrailleDisplays);
            }
            connection.connectLocked(
                    usbSerialNumber,
                    usbDevice.getProductName(),
                    BrailleDisplayConnection.BUS_USB,
                    controller);
        }
    }

    private void onDeviceAttached(UsbDevice device) {
        if (isInSetupWizard() || (mConnectedBrailleDisplaySerialNumber != null
                && mConnectedBrailleDisplaySerialNumber.equals(device.getSerialNumber()))) {
            // Uid of client's app
            int clientUid = getClientUid();
            if (clientUid == UID_UNKNOWN) {
                return;
            }

            UsbManager usbManager = mContext.getSystemService(UsbManager.class);
            usbManager.grantPermission(device, getClientPackageName(), clientUid);

            String usbSerialNumber = device.getSerialNumber();
            if (!TextUtils.isEmpty(usbSerialNumber)) {
                // Store the serial number to re-grant USB permission to this braille display if it
                // is unplugged and reconnected.
                mConnectedBrailleDisplaySerialNumber = usbSerialNumber;
            }
        }
    }

    private @NonNull String getClientPackageName() {
        ResolveInfo resolveInfo = mAccessibilityServiceInfo.getResolveInfo();
        if (resolveInfo != null && resolveInfo.serviceInfo != null
                && resolveInfo.serviceInfo.applicationInfo != null) {
            return resolveInfo.serviceInfo.applicationInfo.packageName;
        }

        return "";
    }

    private int getClientUid() {
        ResolveInfo resolveInfo = mAccessibilityServiceInfo.getResolveInfo();
        if (resolveInfo != null && resolveInfo.serviceInfo != null
                && resolveInfo.serviceInfo.applicationInfo != null) {
            return resolveInfo.serviceInfo.applicationInfo.uid;
        }

        return UID_UNKNOWN;
    }

    private boolean isInSetupWizard() {
        return Settings.Secure.getIntForUser(mContext.getContentResolver(),
                Settings.Secure.USER_SETUP_COMPLETE, 0, mUserId) == 0;
    }

    @Override
    @EnforcePermission(Manifest.permission.MANAGE_ACCESSIBILITY)
    public void setTestBrailleDisplayData(List<Bundle> brailleDisplays) {
        setTestBrailleDisplayData_enforcePermission();
        // Enforce that this TestApi is only called by trusted (test) callers.
        mTestBrailleDisplays = brailleDisplays;
    }

    void onBrailleDisplayConnectedLocked(BrailleDisplayConnection connection) {
        mBrailleDisplayConnection = connection;
    }

    // Reset state when the BrailleDisplayConnection object disconnects itself.
    void onBrailleDisplayDisconnectedLocked() {
        mBrailleDisplayConnection = null;
    }
}
