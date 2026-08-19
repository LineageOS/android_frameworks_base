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

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.AccessibilityTrace;
import android.accessibilityservice.IAccessibilityServiceClient;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.annotation.UserIdInt;
import android.app.UiAutomation;
import android.content.ComponentName;
import android.content.Context;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.IBinder.DeathRecipient;
import android.os.Looper;
import android.os.RemoteCallback;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Slog;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

import com.android.internal.util.DumpUtils;
import com.android.internal.util.Preconditions;
import com.android.server.utils.Slogf;
import com.android.server.wm.WindowManagerInternal;

import java.io.FileDescriptor;
import java.io.PrintWriter;

/**
 * Class to manage UiAutomation.
 */
class UiAutomationManager {
    private static final ComponentName COMPONENT_NAME =
            new ComponentName("com.android.server.accessibility", "UiAutomation");
    private static final String LOG_TAG = UiAutomationManager.class.getSimpleName();

    /**
     * The initial delay between connection attempts when waiting for windows to be ready.
     * Connection retries use an exponential backoff strategy (doubling the delay on each
     * retry attempt) until {@link #MAX_CONNECTION_RETRY_DELAY_MS} is reached.
     */
    private static final long INITIAL_CONNECTION_RETRY_DELAY_MS = 10L;

    /**
     * The maximum delay cap between connection attempts (1000ms / 1 second). Once the retry delay
     * reaches this cap, the connection setup times out and completes anyway.
     */
    private static final long MAX_CONNECTION_RETRY_DELAY_MS = 1000L;

    private final Object mLock;

    private UiAutomationService mUiAutomationService;
    private IAccessibilityServiceClient mServiceClient;

    private AccessibilitySystemSupport mSystemSupport;

    private int mUiAutomationFlags;
    @UserIdInt
    private final int mAssignedUserId;

    UiAutomationManager(Object lock, @UserIdInt int userId) {
        mLock = lock;
        mAssignedUserId = userId;
    }

    private IBinder mUiAutomationServiceOwner;
    private final DeathRecipient mUiAutomationServiceOwnerDeathRecipient =
            new DeathRecipient() {
                @Override
                public void binderDied() {
                    mUiAutomationServiceOwner.unlinkToDeath(this, 0);
                    mUiAutomationServiceOwner = null;
                    destroyUiAutomationService();
                    Slog.v(LOG_TAG, "UiAutomation service owner died");
                }
            };

    /**
     * Register a UiAutomation if it uses the accessibility subsystem. Only one may be registered
     * at a time.
     *
     * @param owner A binder object owned by the process that owns the UiAutomation to be
     *              registered.
     * @param serviceClient The UiAutomation's service interface.
     * @param accessibilityServiceInfo The UiAutomation's service info
     * @param flags The UiAutomation's flags
     * @param id The id for the service connection
     * @see UiAutomation#FLAG_DONT_USE_ACCESSIBILITY
     */
    void registerUiTestAutomationServiceLocked(IBinder owner,
            IAccessibilityServiceClient serviceClient,
            Context context, AccessibilityServiceInfo accessibilityServiceInfo,
            int id, Handler mainHandler,
            AccessibilitySecurityPolicy securityPolicy,
            AccessibilitySystemSupport systemSupport,
            AccessibilityTrace trace,
            WindowManagerInternal windowManagerInternal,
            SystemActionPerformer systemActionPerformer,
            AccessibilityWindowManager awm, int flags) {
        accessibilityServiceInfo.setComponentName(COMPONENT_NAME);
        Slogf.i(LOG_TAG, "Registering UiTestAutomationService (id=%s, flags=0x%x) when"
                        + " called by user %d",
                accessibilityServiceInfo.getId(), flags,
                Binder.getCallingUserHandle().getIdentifier());
        if (mUiAutomationService != null) {
            throw new IllegalStateException(
                    "UiAutomationService " + mUiAutomationService.mClient + "already registered!");
        }

        try {
            owner.linkToDeath(mUiAutomationServiceOwnerDeathRecipient, 0);
        } catch (RemoteException re) {
            Slog.e(LOG_TAG, "Couldn't register for the death of a UiTestAutomationService!",
                    re);
            return;
        }

        mUiAutomationFlags = flags;
        mSystemSupport = systemSupport;
        mServiceClient = serviceClient;
        // Ignore registering UiAutomation if it is not allowed to use the accessibility
        // subsystem.
        if (!useAccessibility()) {
            return;
        }
        mUiAutomationService = new UiAutomationService(context, accessibilityServiceInfo, id,
                mainHandler, mLock, securityPolicy, systemSupport, trace, windowManagerInternal,
                systemActionPerformer, awm,
                Flags.enableConcurrentUiAutomation()
                        ? mAssignedUserId
                        : securityPolicy.getCurrentUserIdLocked());
        mUiAutomationServiceOwner = owner;
        mUiAutomationService.mClient = serviceClient;
        // Set mClientBinder to keep track of the client connection and allow the base class
        // to handle lifecycle check (isConnectedLocked) and death link unregistration.
        mUiAutomationService.mClientBinder = serviceClient.asBinder();
        try {
            mUiAutomationService.mClientBinder.linkToDeath(mUiAutomationService, 0);
        } catch (RemoteException re) {
            Slog.e(LOG_TAG, "Failed registering death link: " + re);
            destroyUiAutomationService();
            return;
        }

        // UiAutomationService#connectServiceUnknownThread posts to a handler
        // so this call should return immediately.
        mUiAutomationService.connectServiceUnknownThread();
    }

    void unregisterUiTestAutomationServiceLocked(IAccessibilityServiceClient serviceClient) {
        synchronized (mLock) {
            if (useAccessibility()
                    && ((mUiAutomationService == null)
                            || (serviceClient == null)
                            || (mUiAutomationService.mClient == null)
                            || (serviceClient.asBinder()
                                    != mUiAutomationService.mClient.asBinder()))) {
                throw new IllegalStateException("UiAutomationService " + serviceClient
                        + " not registered!");
            }
            destroyUiAutomationService();
        }
    }

    boolean ownsServiceClient(IAccessibilityServiceClient serviceClient) {
        if (serviceClient == null) {
            return false;
        }
        synchronized (mLock) {
            return mServiceClient != null
                    && mServiceClient.asBinder() == serviceClient.asBinder();
        }
    }

    void sendAccessibilityEventLocked(AccessibilityEvent event) {
        if (mUiAutomationService != null) {
            mUiAutomationService.notifyAccessibilityEvent(event);
        }
    }

    boolean isUiAutomationRunningLocked() {
        return (mUiAutomationService != null || !useAccessibility());
    }

    boolean suppressingAccessibilityServicesLocked() {
        return (mUiAutomationService != null || !useAccessibility())
                && ((mUiAutomationFlags
                & UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES) == 0);
    }

    boolean useAccessibility() {
        return ((mUiAutomationFlags & UiAutomation.FLAG_DONT_USE_ACCESSIBILITY) == 0);
    }

    boolean canIntrospect() {
        return mUiAutomationService != null;
    }

    boolean isTouchExplorationEnabledLocked() {
        return (mUiAutomationService != null)
                && mUiAutomationService.mRequestTouchExplorationMode;
    }

    boolean canRetrieveInteractiveWindowsLocked() {
        return (mUiAutomationService != null) && mUiAutomationService.mRetrieveInteractiveWindows;
    }

    int getRequestedEventMaskLocked() {
        if (mUiAutomationService == null) return 0;
        return mUiAutomationService.mEventTypes;
    }

    int getRelevantEventTypes() {
        UiAutomationService uiAutomationService;
        synchronized (mLock) {
            uiAutomationService = mUiAutomationService;
        }
        if (uiAutomationService == null) return 0;
        return uiAutomationService.getRelevantEventTypes();
    }

    @Nullable
    AccessibilityServiceInfo getServiceInfo() {
        UiAutomationService uiAutomationService;
        synchronized (mLock) {
            uiAutomationService = mUiAutomationService;
        }
        if (uiAutomationService == null) return null;
        return uiAutomationService.getServiceInfo();
    }

    void dumpUiAutomationService(FileDescriptor fd, final PrintWriter pw, String[] args) {
        UiAutomationService uiAutomationService;
        synchronized (mLock) {
            uiAutomationService = mUiAutomationService;
        }
        if (uiAutomationService != null) {
            uiAutomationService.dump(fd, pw, args);
        }
    }

    private void destroyUiAutomationService() {
        synchronized (mLock) {
            if (mUiAutomationService != null) {
                mUiAutomationService.onRemoved();
                mUiAutomationService.resetLocked();
                mUiAutomationService = null;
                if (mUiAutomationServiceOwner != null) {
                    mUiAutomationServiceOwner.unlinkToDeath(
                            mUiAutomationServiceOwnerDeathRecipient, 0);
                    mUiAutomationServiceOwner = null;
                }
            }
            mUiAutomationFlags = 0;
            mServiceClient = null;
            mSystemSupport.onClientChangeLocked(false, mAssignedUserId);
        }
    }

    private class UiAutomationService extends AbstractAccessibilityServiceConnection {
        private final Handler mMainHandler;

        UiAutomationService(Context context, AccessibilityServiceInfo accessibilityServiceInfo,
                int id, Handler mainHandler, Object lock,
                AccessibilitySecurityPolicy securityPolicy,
                AccessibilitySystemSupport systemSupport, AccessibilityTrace trace,
                WindowManagerInternal windowManagerInternal,
                SystemActionPerformer systemActionPerformer,
                AccessibilityWindowManager awm, @UserIdInt int userId) {
            super(context, COMPONENT_NAME, accessibilityServiceInfo, id, mainHandler, lock,
                    securityPolicy, systemSupport, trace, windowManagerInternal,
                    systemActionPerformer, awm, userId);
            final boolean isMainHandler = mainHandler.getLooper() == Looper.getMainLooper();
            final String errorMessage = "UiAutomationService must use the main handler";
            if (Build.IS_USERDEBUG || Build.IS_ENG) {
                Preconditions.checkArgument(isMainHandler, errorMessage);
            } else if (!isMainHandler) {
                Slog.e(LOG_TAG, errorMessage);
            }
            mMainHandler = mainHandler;
            setDisplayTypes(DISPLAY_TYPE_DEFAULT | DISPLAY_TYPE_PROXY);
        }

        void connectServiceUnknownThread() {
            // This needs to be done on the main thread
            mMainHandler.post(
                    new Runnable() {
                        private long mWaitTimeMs = INITIAL_CONNECTION_RETRY_DELAY_MS;

                        @Override
                        public void run() {
                            try {
                                final IAccessibilityServiceClient client;
                                final UiAutomationService uiAutomationService;
                                final boolean retrieveInteractiveWindows;
                                synchronized (mLock) {
                                    client = mClient;
                                    uiAutomationService = mUiAutomationService;
                                    retrieveInteractiveWindows = (uiAutomationService != null)
                                            && uiAutomationService.mRetrieveInteractiveWindows;
                                }
                                // If the client is null, the UiAutomation has been shut down on
                                // another thread.
                                if (client != null && uiAutomationService != null) {
                                    // WMS window updates are asynchronous. We must wait for the
                                    // first update to ensure windows are ready for the user
                                    // before completing the connection, otherwise the
                                    // automation client might get empty/stale windows.
                                    if (Flags.enableConcurrentUiAutomation()
                                            && retrieveInteractiveWindows
                                            && !mA11yWindowManager
                                                    .areWindowsReadyForUser(mAssignedUserId)) {
                                        // Exponential backoff: double mWaitTimeMs on each retry
                                        // (10ms -> 20ms -> 40ms -> 80ms -> 160ms -> 320ms -> 640ms)
                                        // until mWaitTimeMs > MAX_CONNECTION_RETRY_DELAY_MS
                                        // (1000ms) (~1.3s total wait across 7 retries).
                                        if (mWaitTimeMs <= MAX_CONNECTION_RETRY_DELAY_MS) {
                                            final long currentWait = mWaitTimeMs;
                                            mWaitTimeMs *= 2;
                                            Slog.w(LOG_TAG, "Windows not yet ready for user "
                                                    + mAssignedUserId
                                                    + ", postponing UiAutomation attempt by "
                                                    + currentWait + "ms");
                                            mMainHandler.postDelayed(this, currentWait);
                                            return;
                                        }
                                        Slog.w(LOG_TAG, "Timed out waiting for windows "
                                                + "to be ready for user " + mAssignedUserId
                                                + ", completing connection anyway.");
                                    }
                                    boolean isConnected = false;
                                    synchronized (mLock) {
                                        if (mUiAutomationService == uiAutomationService
                                                && uiAutomationService.isConnectedLocked()) {
                                            isConnected = true;
                                        }
                                    }
                                    if (isConnected) {
                                        uiAutomationService.addWindowTokensForAllDisplays();
                                        if (mTrace.isA11yTracingEnabledForTypes(
                                                AccessibilityTrace
                                                        .FLAGS_ACCESSIBILITY_SERVICE_CLIENT)) {
                                            mTrace.logTrace(
                                                    "UiAutomationService."
                                                            + "connectServiceUnknownThread",
                                                    AccessibilityTrace
                                                            .FLAGS_ACCESSIBILITY_SERVICE_CLIENT,
                                                    "serviceConnection="
                                                            + uiAutomationService
                                                            + ";connectionId="
                                                            + mId
                                                            + ";windowToken="
                                                            + mOverlayWindowTokens.get(
                                                                    Display.DEFAULT_DISPLAY));
                                        }
                                        client.init(
                                                uiAutomationService,
                                                mId,
                                                mOverlayWindowTokens.get(Display.DEFAULT_DISPLAY));
                                    } else {
                                        Slog.i(LOG_TAG, "UiAutomation connection was active but "
                                                + "disconnected before completing setup.");
                                    }
                                }
                            } catch (RemoteException re) {
                                Slog.w(LOG_TAG, "Error initializing connection", re);
                                destroyUiAutomationService();
                            }
                        }
                    });
        }

        @Override
        public void binderDied() {
            destroyUiAutomationService();
        }

        @Override
        protected boolean hasRightsToCurrentUserLocked() {
            // Allow UiAutomation to work for any user
            return true;
        }

        @Override
        protected int resolveCallingUserId() {
            // Limit concurrent user scope to UiAutomation.
            // TODO(b/517676587): Lift this override to the base class once
            // concurrent A11yServices are supported.
            if (Flags.enableConcurrentUiAutomation() && mAssignedUserId != UserHandle.USER_NULL) {
                return mAssignedUserId;
            }
            return super.resolveCallingUserId();
        }

        @Override
        protected boolean supportsFlagForNotImportantViews(AccessibilityServiceInfo info) {
            return true;
        }

        @Override
        public void resetLocked() {
            mSystemSupport.getKeyEventDispatcher().flush(mUiAutomationService);
            super.resetLocked();
        }

        @PermissionManuallyEnforced
        @Override
        public void dump(FileDescriptor fd, final PrintWriter pw, String[] args) {
            if (!DumpUtils.checkDumpPermission(mContext, LOG_TAG, pw)) return;
            synchronized (mLock) {
                pw.append("Ui Automation[eventTypes="
                        + AccessibilityEvent.eventTypeToString(mEventTypes));
                pw.append(", notificationTimeout=" + mNotificationTimeout);
                pw.append("]");
            }
        }

        // Since this isn't really an accessibility service, several methods are just stubbed here.
        @RequiresNoPermission
        @Override
        public boolean setSoftKeyboardShowMode(int mode) {
            return false;
        }

        @RequiresNoPermission
        @Override
        public int getSoftKeyboardShowMode() {
            return 0;
        }

        @RequiresNoPermission
        @Override
        public boolean switchToInputMethod(String imeId) {
            return false;
        }

        @RequiresNoPermission
        @Override
        public int setInputMethodEnabled(String imeId, boolean enabled) {
            return AccessibilityService.SoftKeyboardController.ENABLE_IME_FAIL_UNKNOWN;
        }

        @RequiresNoPermission
        @Override
        public boolean isAccessibilityButtonAvailable() {
            return false;
        }

        @RequiresNoPermission
        @Override
        public void disableSelf() {}

        @Override
        public void onServiceConnected(ComponentName componentName, IBinder service) {}

        @Override
        public void onServiceDisconnected(ComponentName componentName) {}

        @Override
        public boolean isCapturingFingerprintGestures() {
            return false;
        }

        @Override
        public void onFingerprintGestureDetectionActiveChanged(boolean active) {}

        @Override
        public void onFingerprintGesture(int gesture) {}

        @RequiresNoPermission
        @Override
        public void takeScreenshot(int displayId, RemoteCallback callback) {}
    }
}
