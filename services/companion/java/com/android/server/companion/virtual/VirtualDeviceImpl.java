/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.server.companion.virtual;

import static android.Manifest.permission.ADD_ALWAYS_UNLOCKED_DISPLAY;
import static android.Manifest.permission.ADD_MIRROR_DISPLAY;
import static android.Manifest.permission.ADD_TRUSTED_DISPLAY;
import static android.Manifest.permission.MODIFY_AUDIO_ROUTING;
import static android.app.admin.DevicePolicyManager.NEARBY_STREAMING_ENABLED;
import static android.app.admin.DevicePolicyManager.NEARBY_STREAMING_NOT_CONTROLLED_BY_POLICY;
import static android.app.admin.DevicePolicyManager.NEARBY_STREAMING_SAME_MANAGED_ACCOUNT_ONLY;
import static android.companion.virtual.VirtualDeviceParams.DEVICE_POLICY_CUSTOM;
import static android.companion.virtual.VirtualDeviceParams.DEVICE_POLICY_DEFAULT;
import static android.companion.virtual.VirtualDeviceParams.NAVIGATION_POLICY_DEFAULT_ALLOWED;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_ACTIVITY;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_AUDIO;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_BLOCKED_ACTIVITY;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_CAMERA;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_CLIPBOARD;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_RECENTS;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_THERMAL;
import static android.companion.virtualdevice.flags.Flags.supportSingleAppMirroring;
import static android.media.AudioManager.AUDIO_SESSION_ID_GENERATE;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.StringRes;
import android.annotation.UserIdInt;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.AppOpsManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.app.compat.CompatChanges;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.virtual.ActivityPolicyExemption;
import android.companion.virtual.IVirtualDevice;
import android.companion.virtual.IVirtualDeviceActivityListener;
import android.companion.virtual.IVirtualDeviceIntentInterceptor;
import android.companion.virtual.IVirtualDeviceSoundEffectListener;
import android.companion.virtual.ViewConfigurationParams;
import android.companion.virtual.VirtualDevice;
import android.companion.virtual.VirtualDevice.DeviceProfile;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.VirtualDeviceParams;
import android.companion.virtual.audio.IAudioConfigChangedCallback;
import android.companion.virtual.audio.IAudioRoutingCallback;
import android.companion.virtual.camera.VirtualCameraConfig;
import android.companion.virtual.sensor.VirtualSensor;
import android.companion.virtual.sensor.VirtualSensorAdditionalInfo;
import android.companion.virtual.sensor.VirtualSensorEvent;
import android.companion.virtualdevice.flags.Flags;
import android.compat.annotation.ChangeId;
import android.compat.annotation.EnabledAfter;
import android.content.AttributionSource;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.IntentSender;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManagerGlobal;
import android.hardware.display.DisplayManagerInternal;
import android.hardware.display.IVirtualDisplayCallback;
import android.hardware.display.VirtualDisplayConfig;
import android.hardware.input.AidlVirtualKeyboardConfig;
import android.hardware.input.IVirtualDpad;
import android.hardware.input.IVirtualKeyboard;
import android.hardware.input.IVirtualMouse;
import android.hardware.input.IVirtualNavigationTouchpad;
import android.hardware.input.IVirtualRotaryEncoder;
import android.hardware.input.IVirtualStylus;
import android.hardware.input.IVirtualTouchscreen;
import android.hardware.input.VirtualDpadConfig;
import android.hardware.input.VirtualMouseConfig;
import android.hardware.input.VirtualNavigationTouchpadConfig;
import android.hardware.input.VirtualRotaryEncoderConfig;
import android.hardware.input.VirtualStylusConfig;
import android.hardware.input.VirtualTouchscreenConfig;
import android.media.AudioManager;
import android.media.audiopolicy.AudioMix;
import android.media.permission.ClearCallingIdentityContext;
import android.media.permission.SafeCloseable;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.LocaleList;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.SystemClock;
import android.os.Temperature;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.IntArray;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.IWindowManager;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.widget.Toast;
import android.window.DisplayWindowPolicyController;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.Initializer;
import com.android.internal.annotations.SystemServerLock;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.app.BlockedAppStreamingActivity;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.NamedLock;
import com.android.modules.expresslog.Counter;
import com.android.server.LocalServices;
import com.android.server.LockGuard;
import com.android.server.UiModeManagerInternal;
import com.android.server.companion.virtual.audio.VirtualAudioController;
import com.android.server.companion.virtual.camera.VirtualCameraController;
import com.android.server.inputmethod.InputMethodManagerInternal;
import com.android.server.power.thermal.ThermalManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;
import com.android.server.wm.WindowManagerInternal;

import dalvik.annotation.optimization.FastNative;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class VirtualDeviceImpl extends IVirtualDevice.Stub implements IBinder.DeathRecipient {

    private static final String TAG = "VirtualDeviceImpl";

    /**
     * Do not show a toast on the virtual display when a secure surface is shown after
     * {@link android.os.Build.VERSION_CODES#VANILLA_ICE_CREAM}. VDM clients should use
     * {@link VirtualDeviceManager.ActivityListener#onSecureWindowShown} instead to provide
     * a custom notification if desired.
     */
    @ChangeId
    @EnabledAfter(targetSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    public static final long DO_NOT_SHOW_TOAST_WHEN_SECURE_SURFACE_SHOWN = 311101667L;

    /**
     * Check the {@link android.Manifest.permission.ADD_MIRROR_DISPLAY} permission instead of
     * relying on the app streaming role. VDM clients must declare the new permission
     * after {@link android.os.Build.VERSION_CODES#BAKLAVA}.
     */
    @ChangeId
    @EnabledAfter(targetSdkVersion = Build.VERSION_CODES.BAKLAVA)
    public static final long CHECK_ADD_MIRROR_DISPLAY_PERMISSION = 378605160L;

    private static final int DEFAULT_VIRTUAL_DISPLAY_FLAGS =
            DisplayManager.VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_FOCUS;

    private static final String PERSISTENT_ID_PREFIX_CDM_ASSOCIATION = "companion:";

    private static final List<Integer> DEVICE_PROFILES_ALLOWING_MIRROR_DISPLAYS = List.of(
            VirtualDevice.DEVICE_PROFILE_APP_STREAMING);

    /**
     * Timeout until {@link #launchPendingIntent} stops waiting for an activity to be launched.
     */
    private static final long PENDING_TRAMPOLINE_TIMEOUT_MS = 5000;

    /**
     * Global lock for this Virtual Device.
     *
     * Never call outside this class while holding this lock. A number of other system services like
     * WindowManager, DisplayManager, etc. call into this device to get device-specific information,
     * while holding their own global locks.
     *
     * Making a call to another service while holding this lock creates lock order inversion and
     * will potentially cause a deadlock.
     */
    @SystemServerLock(LockGuard.INDEX_VIRTUAL_DEVICE_MANAGER_DEVICE)
    private final Object mVirtualDeviceLock = NamedLock.create("VirtualDevice");

    private final int mBaseVirtualDisplayFlags;

    @NonNull
    private final Context mContext;
    @Nullable
    private final AssociationInfo mAssociationInfo;
    @NonNull
    private final VirtualDeviceManagerService mService;
    @NonNull
    private final PendingTrampolineCallback mPendingTrampolineCallback;
    // UID of the creator and owner of this virtual device.
    private final int mOwnerUid;
    // AttributionSource of the client on whose behalf the virtual device is created
    // (defaults to mAttributionSource).
    @NonNull
    private final AttributionSource mClientAttributionSource;
    @NonNull
    private final VirtualDeviceLog mVirtualDeviceLog;
    @NonNull
    private final String mOwnerPackageName;
    @NonNull
    private final AttributionSource mAttributionSource;
    private final int mDeviceId;
    @DeviceProfile
    private final int mDeviceProfile;
    @Nullable
    private final String mPersistentDeviceId;
    @NonNull
    private final InputController mInputController;
    @NonNull
    private final SensorController mSensorController;
    @Nullable
    private final CameraAccessController mCameraAccessController;
    @Nullable
    private final ViewConfigurationController mViewConfigurationController;
    @Nullable // Null if virtual camera flag is off.
    private final VirtualCameraController mVirtualCameraController;
    @Nullable
    private VirtualAudioController mVirtualAudioController;
    // The IBinder token for a separate audio focus environment for the virtual device. VD owner
    // apps can have an outside of VDM implementation for the audio policies, so keep the audio
    // focus environment as part of the virtual device and not in the mVirtualAudioController
    // Reusing the app Binder token, though it can be null if the virtual device doesn't have
    // a custom audio policy
    @Nullable
    private IBinder mAudioFocusEnvToken = null;
    @NonNull
    private final IBinder mAppToken;
    @NonNull
    private final VirtualDeviceParams mParams;
    @GuardedBy("mVirtualDeviceLock")
    private final SparseIntArray mDevicePolicies;
    @GuardedBy("mVirtualDeviceLock")
    private final SparseArray<VirtualDisplayWrapper> mVirtualDisplays = new SparseArray<>();
    @NonNull
    private IVirtualDeviceActivityListener mActivityListener;
    @Nullable
    private GenericWindowPolicyController.ActivityListener mActivityListenerAdapter = null;
    @Nullable
    private IVirtualDeviceSoundEffectListener mSoundEffectListener;
    @NonNull
    private final DisplayManager mDisplayManager;
    @NonNull
    private final DisplayManagerGlobal mDisplayManagerGlobal;
    @NonNull
    private final DisplayManagerInternal mDisplayManagerInternal;
    @NonNull
    private final UiModeManagerInternal mUiModeManagerInternal;
    @NonNull
    private final ThermalManagerInternal mThermalManagerInternal;
    @NonNull
    private final ActivityTaskManagerInternal mActivityTaskManagerInternal;
    @NonNull
    private final WindowManagerInternal mWmInternal;

    @NonNull
    private final PowerManager mPowerManager;
    @NonNull
    private final IWindowManager mWindowManager;
    @Nullable
    private final AudioManager mAudioManager;
    @GuardedBy("mIntentInterceptors")
    private final Map<IBinder, IntentFilter> mIntentInterceptors = new ArrayMap<>();

    // Mapping from displayId to all UID+PackageName running on that display.
    @GuardedBy("mVirtualDeviceLock")
    private final SparseArray<ArraySet<Pair<Integer, String>>> mRunningUidPackagePairsPerDisplay =
            new SparseArray<>();
    @GuardedBy("mVirtualDeviceLock")
    private ArraySet<Pair<Integer, String>> mAllRunningUidPackagePairs = new ArraySet<>();
    @GuardedBy("mVirtualDeviceLock")
    private ArraySet<Integer> mRunningUids = new ArraySet<>();
    @GuardedBy("mVirtualDeviceLock")
    private final IntArray mRestrictedAppOps = new IntArray();
    private final AppOpsManager mAppOps;
    private boolean mRestoreSystemAlertWindow = false;
    private boolean mRestoreSystemApplicationOverlay = false;

    // The default setting for showing the pointer on new displays.
    @GuardedBy("mVirtualDeviceLock")
    private boolean mDefaultShowPointerIcon = true;
    @GuardedBy("mVirtualDeviceLock")
    @Nullable
    private LocaleList mLocaleList = null;

    // Lock for power operations for this virtual device that allow calling PowerManager.
    private final Object mPowerLock = new Object();
    @GuardedBy("mPowerLock")
    private boolean mLockdownActive = false;
    @GuardedBy("mPowerLock")
    private boolean mRequestedToBeAwake = true;

    @NonNull
    private final VirtualDevice mPublicVirtualDeviceObject;

    @GuardedBy("mVirtualDeviceLock")
    @NonNull
    private final Set<ComponentName> mActivityPolicyExemptions;
    @GuardedBy("mVirtualDeviceLock")
    @NonNull
    private final Set<String> mActivityPolicyPackageExemptions = new ArraySet<>();

    private class GwpcActivityListener implements GenericWindowPolicyController.ActivityListener {

        @Override
        public void onTopActivityChanged(int displayId, @NonNull ComponentName topActivity,
                @UserIdInt int userId) {
            try {
                mActivityListener.onTopActivityChanged(displayId, topActivity, userId);
            } catch (RemoteException e) {
                Slog.w(TAG, "Unable to call mActivityListener for display: " + displayId, e);
            }
        }

        @Override
        public void onDisplayEmpty(int displayId) {
            try {
                mActivityListener.onDisplayEmpty(displayId);
            } catch (RemoteException e) {
                Slog.w(TAG, "Unable to call mActivityListener for display: " + displayId, e);
            }
        }

        @Override
        public void onActivityLaunchBlocked(int displayId, @NonNull ActivityInfo activityInfo,
                @Nullable IntentSender intentSender) {
            Intent intent =
                    BlockedAppStreamingActivity.createIntent(activityInfo, getDisplayName());
            if (shouldShowBlockedActivityDialog(
                    activityInfo.getComponentName(), intent.getComponent())) {
                mContext.startActivityAsUser(
                        intent.addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK),
                        ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle(),
                        UserHandle.SYSTEM);
            }

            try {
                mActivityListener.onActivityLaunchBlocked(
                        displayId,
                        activityInfo.getComponentName(),
                        UserHandle.getUserHandleForUid(activityInfo.applicationInfo.uid),
                        intentSender);
            } catch (RemoteException e) {
                Slog.w(TAG, "Unable to call mActivityListener for display: " + displayId, e);
            }
        }

        @Override
        public void onSecureWindowShown(int displayId, @NonNull ComponentName componentName,
                int uid) {
            try {
                mActivityListener.onSecureWindowShown(displayId, componentName,
                        UserHandle.getUserHandleForUid(uid));
            } catch (RemoteException e) {
                Slog.w(TAG, "Unable to call mActivityListener for display: " + displayId, e);
            }

            if (CompatChanges.isChangeEnabled(DO_NOT_SHOW_TOAST_WHEN_SECURE_SURFACE_SHOWN,
                    mOwnerPackageName, UserHandle.getUserHandleForUid(mOwnerUid))) {
                return;
            }

            // If a virtual display isn't secure, the screen can't be captured. Show a warning toast
            // if the secure window is shown on a non-secure virtual display.
            DisplayManager displayManager = mContext.getSystemService(DisplayManager.class);
            Display display = displayManager.getDisplay(displayId);
            if (display != null) {
                if ((display.getFlags() & Display.FLAG_SECURE) == 0) {
                    showToastWhereUidIsRunning(uid,
                            com.android.internal.R.string.vdm_secure_window,
                            Toast.LENGTH_LONG, mContext.getMainLooper());

                    Counter.logIncrementWithUid(
                            "virtual_devices.value_secure_window_blocked_count",
                            mAttributionSource.getUid());
                }
            } else {
                Slog.e(TAG, "Calling onSecureWindowShown on a non existent/connected display: "
                        + displayId);
            }
        }

        @Override
        public void onSecureWindowHidden(int displayId) {
            try {
                mActivityListener.onSecureWindowHidden(displayId);
            } catch (RemoteException e) {
                Slog.w(TAG, "Unable to call mActivityListener for display: " + displayId, e);
            }
        }

        /**
         * Intercepts intent when matching any of the IntentFilter of any interceptor. Returns true
         * if the intent matches any filter notifying the DisplayPolicyController to abort the
         * activity launch to be replaced by the interception.
         */
        @Override
        public boolean shouldInterceptIntent(@NonNull Intent intent) {
            synchronized (mIntentInterceptors) {
                boolean hasInterceptedIntent = false;
                for (Map.Entry<IBinder, IntentFilter> interceptor
                        : mIntentInterceptors.entrySet()) {
                    IntentFilter intentFilter = interceptor.getValue();
                    // Explicitly match the actions because the intent filter will match any intent
                    // without an explicit action. If the intent has no action, then require that
                    // there are no actions specified in the filter either.
                    boolean explicitActionMatch =
                            intent.getAction() != null || intentFilter.countActions() == 0;
                    if (explicitActionMatch && intentFilter.match(
                            intent.getAction(), intent.getType(), intent.getScheme(),
                            intent.getData(), intent.getCategories(), TAG) >= 0) {
                        try {
                            // For privacy reasons, only returning the intents action and data.
                            // Any other required field will require a review.
                            IVirtualDeviceIntentInterceptor.Stub.asInterface(interceptor.getKey())
                                    .onIntentIntercepted(
                                            new Intent(intent.getAction(), intent.getData()));
                            hasInterceptedIntent = true;
                        } catch (RemoteException e) {
                            Slog.w(TAG, "Unable to call mActivityListener", e);
                        }
                    }
                }
                return hasInterceptedIntent;
            }
        }

        @SuppressWarnings("AndroidFrameworkRequiresPermission")
        @Override
        public void onRunningAppsChanged(int displayId,
                @NonNull ArraySet<Pair<Integer, String>> uidPackagePairs) {
            final ArraySet<Pair<Integer, String>> newAllRunningUidPackagePairs;
            final ArraySet<Integer> changedUids = new ArraySet<>();
            final ArraySet<Integer> runningUids = new ArraySet<>();
            synchronized (mVirtualDeviceLock) {
                if (Objects.equals(uidPackagePairs,
                        mRunningUidPackagePairsPerDisplay.get(displayId))) {
                    return;
                }
                if (uidPackagePairs.isEmpty()) {
                    mRunningUidPackagePairsPerDisplay.remove(displayId);
                } else {
                    mRunningUidPackagePairsPerDisplay.put(displayId, uidPackagePairs);
                }

                newAllRunningUidPackagePairs = new ArraySet<>();
                for (int i = 0; i < mRunningUidPackagePairsPerDisplay.size(); i++) {
                    newAllRunningUidPackagePairs.addAll(
                            mRunningUidPackagePairsPerDisplay.valueAt(i));
                }
                if (newAllRunningUidPackagePairs.equals(mAllRunningUidPackagePairs)) {
                    return;
                }
                for (int i = 0; i < newAllRunningUidPackagePairs.size(); i++) {
                    runningUids.add(newAllRunningUidPackagePairs.valueAt(i).first);
                }

                if (mRestrictedAppOps.size() > 0) {
                    for (int i = 0; i < runningUids.size(); i++) {
                        int uid = runningUids.valueAt(i);
                        if (!mRunningUids.contains(uid)) {
                            changedUids.add(uid);
                        }
                    }
                    for (int i = 0; i < mRunningUids.size(); i++) {
                        int uid = mRunningUids.valueAt(i);
                        if (!runningUids.contains(uid)) {
                            changedUids.add(uid);
                        }
                    }
                }
                mAllRunningUidPackagePairs = newAllRunningUidPackagePairs;
                mRunningUids = runningUids;
            }

            if (!changedUids.isEmpty()) {
                mService.updateRestrictedAppOpsForUids(changedUids);
            }

            ArraySet<Integer> runningUidsSet = new ArraySet<>(runningUids);

            mService.onRunningAppsChanged(
                    mDeviceId, mOwnerPackageName, runningUidsSet, newAllRunningUidPackagePairs);
            if (mVirtualAudioController != null) {
                mVirtualAudioController.onRunningAppsChanged(runningUidsSet);
            }
            if (mCameraAccessController != null) {
                mCameraAccessController.blockCameraAccessIfNeeded(runningUidsSet);
            }
        }

        @Override
        public void onActivityLaunchRequested(int displayId, @NonNull ComponentName componentName,
                @NonNull UserHandle user) {
            try {
                mActivityListener.onActivityLaunchRequested(displayId, componentName, user);
            } catch (RemoteException e) {
                Slog.w(TAG, "Unable to call mActivityListener for activity launch request: "
                        + componentName, e);
            }
        }
    }

    VirtualDeviceImpl(
            @NonNull Context context,
            @Nullable AssociationInfo associationInfo,
            @NonNull VirtualDeviceManagerService service,
            @NonNull VirtualDeviceLog virtualDeviceLog,
            @NonNull IBinder token,
            @NonNull AttributionSource attributionSource,
            int deviceId,
            @DeviceProfile int deviceProfile,
            @Nullable CameraAccessController cameraAccessController,
            @NonNull PendingTrampolineCallback pendingTrampolineCallback,
            @NonNull IVirtualDeviceActivityListener activityListener,
            @Nullable IVirtualDeviceSoundEffectListener soundEffectListener,
            @NonNull VirtualDeviceParams params) {
        this(
                context,
                associationInfo,
                service,
                virtualDeviceLog,
                token,
                attributionSource,
                deviceId,
                deviceProfile,
                /* inputController= */ null,
                cameraAccessController,
                pendingTrampolineCallback,
                activityListener,
                soundEffectListener,
                params,
                DisplayManagerGlobal.getInstance(),
                WindowManagerGlobal.getWindowManagerService(),
                isVirtualCameraEnabled()
                        ? new VirtualCameraController(
                                params.getDevicePolicy(POLICY_TYPE_CAMERA), deviceId)
                        : null,
                android.content.res.Flags.rroConstraints()
                        && Flags.viewconfigurationApis()
                        ? new ViewConfigurationController(context) : null);
    }

    @VisibleForTesting
    VirtualDeviceImpl(
            @NonNull Context context,
            @Nullable AssociationInfo associationInfo,
            @NonNull VirtualDeviceManagerService service,
            @NonNull VirtualDeviceLog virtualDeviceLog,
            @NonNull IBinder token,
            @NonNull AttributionSource attributionSource,
            int deviceId,
            @DeviceProfile int deviceProfile,
            @Nullable InputController inputController,
            @Nullable CameraAccessController cameraAccessController,
            @NonNull PendingTrampolineCallback pendingTrampolineCallback,
            @NonNull IVirtualDeviceActivityListener activityListener,
            @Nullable IVirtualDeviceSoundEffectListener soundEffectListener,
            @NonNull VirtualDeviceParams params,
            @NonNull DisplayManagerGlobal displayManagerGlobal,
            @NonNull IWindowManager windowManager,
            @Nullable VirtualCameraController virtualCameraController,
            @Nullable ViewConfigurationController viewConfigurationController) {
        mVirtualDeviceLog = virtualDeviceLog;
        mOwnerPackageName = Objects.requireNonNull(attributionSource.getPackageName());
        mAttributionSource = attributionSource;
        UserHandle ownerUserHandle = UserHandle.getUserHandleForUid(attributionSource.getUid());
        mContext = context.createContextAsUser(ownerUserHandle, 0);
        mAssociationInfo = associationInfo;
        mPersistentDeviceId = associationInfo == null
                ? null
                : createPersistentDeviceId(associationInfo.getId());
        mService = service;
        mPendingTrampolineCallback = pendingTrampolineCallback;
        mActivityListener = activityListener;
        mSoundEffectListener = soundEffectListener;
        mOwnerUid = attributionSource.getUid();
        mClientAttributionSource =
                mOwnerUid == Process.SYSTEM_UID && params.getClientAttributionSource() != null
                        ? params.getClientAttributionSource()
                        : attributionSource;
        mDeviceId = deviceId;
        mDeviceProfile = deviceProfile;
        mAppToken = token;
        mParams = params;
        mDevicePolicies = params.getDevicePolicies();
        mDisplayManagerGlobal = displayManagerGlobal;
        mWindowManager = windowManager;
        mDisplayManagerInternal = LocalServices.getService(DisplayManagerInternal.class);
        mUiModeManagerInternal = LocalServices.getService(UiModeManagerInternal.class);
        mActivityTaskManagerInternal = LocalServices.getService(ActivityTaskManagerInternal.class);
        mThermalManagerInternal = LocalServices.getService(ThermalManagerInternal.class);
        mWmInternal = LocalServices.getService(WindowManagerInternal.class);
        mPowerManager = Objects.requireNonNull(context.getSystemService(PowerManager.class));
        mAudioManager = context.getSystemService(AudioManager.class);
        mDisplayManager = Objects.requireNonNull(context.getSystemService(DisplayManager.class));
        mAppOps = Objects.requireNonNull(context.getSystemService(AppOpsManager.class));

        if (mDevicePolicies.get(POLICY_TYPE_CLIPBOARD, DEVICE_POLICY_DEFAULT)
                != DEVICE_POLICY_DEFAULT) {
            if (mContext.checkCallingOrSelfPermission(ADD_TRUSTED_DISPLAY)
                    != PackageManager.PERMISSION_GRANTED) {
                throw new SecurityException("Requires ADD_TRUSTED_DISPLAY permission to "
                        + "set a custom clipboard policy.");
            }
        }

        int flags = DEFAULT_VIRTUAL_DISPLAY_FLAGS;
        if (mParams.getLockState() == VirtualDeviceParams.LOCK_STATE_ALWAYS_UNLOCKED) {
            if (mContext.checkCallingOrSelfPermission(ADD_ALWAYS_UNLOCKED_DISPLAY)
                    != PackageManager.PERMISSION_GRANTED) {
                throw new SecurityException("Requires ADD_ALWAYS_UNLOCKED_DISPLAY permission to "
                        + "create an always unlocked virtual device.");
            }
            flags |= DisplayManager.VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED;
        }
        mBaseVirtualDisplayFlags = flags;

        if (mParams.isLocalDeviceOnly() && Binder.getCallingUid() != Process.SYSTEM_UID) {
            throw new SecurityException("Only system_server can create a local-only "
                    + "virtual device.");
        }

        if (inputController == null) {
            mInputController = new InputController(mContext, mAttributionSource);
        } else {
            mInputController = inputController;
        }
        mSensorController = new SensorController(this, mDeviceId, mAttributionSource,
                mParams.getVirtualSensorCallback(), mParams.getVirtualSensorConfigs());
        mCameraAccessController = cameraAccessController;
        if (mCameraAccessController != null) {
            mCameraAccessController.startObservingIfNeeded();
        }
        mVirtualCameraController = virtualCameraController;
        mViewConfigurationController = viewConfigurationController;
        try {
            token.linkToDeath(this, 0);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        Slog.d(TAG, "Creating virtual device with deviceId: " + deviceId);
        mVirtualDeviceLog.logCreated(deviceId, mClientAttributionSource.getUid(), mDeviceProfile);

        mPublicVirtualDeviceObject = new VirtualDevice(
                this, getDeviceId(),
                Flags.publicDeviceProfile() ? mDeviceProfile : VirtualDevice.DEVICE_PROFILE_UNKNOWN,
                getPersistentDeviceId(), mParams.getName(), getDisplayName());

        mActivityPolicyExemptions = new ArraySet<>(
                mParams.getDevicePolicy(POLICY_TYPE_ACTIVITY) == DEVICE_POLICY_DEFAULT
                        ? mParams.getBlockedActivities()
                        : mParams.getAllowedActivities());

        if (mParams.getInputMethodComponent() != null) {
            final String imeId = mParams.getInputMethodComponent().flattenToShortString();
            Slog.d(TAG, "Setting custom input method " + imeId + " as default for virtual device "
                    + deviceId);
            InputMethodManagerInternal.get().setVirtualDeviceInputMethodForAllUsers(
                    mDeviceId, imeId);
        }
        // VirtualDevices can have either custom external handling of the audio DAPs or through the
        // internal VirtualAudioDevice. If the playback audio policies are handled externally,
        // create the audio focus environment with the VirtualDevice
        if (hasCustomAudioOutputSession()) {
            createAudioFocusEnvironment(token);
        }
        final long appOpsToken = Binder.clearCallingIdentity();
        try {
            grantTemporaryOverlayAppOpsIfNeeded();
        } finally {
            Binder.restoreCallingIdentity(appOpsToken);
        }
    }

    void onLockdownChanged(boolean lockdownActive) {
        synchronized (mPowerLock) {
            if (lockdownActive != mLockdownActive) {
                mLockdownActive = lockdownActive;
                if (mLockdownActive) {
                    goToSleepInternal(PowerManager.GO_TO_SLEEP_REASON_DISPLAY_GROUPS_TURNED_OFF);
                } else if (mRequestedToBeAwake) {
                    wakeUpInternal(PowerManager.WAKE_REASON_DISPLAY_GROUP_TURNED_ON,
                            "android.server.companion.virtual:LOCKDOWN_ENDED");
                }
            }
        }
    }

    void applyViewConfigurationParams(@Nullable ViewConfigurationParams viewConfigurationParams) {
        if (mViewConfigurationController != null) {
            mViewConfigurationController.applyViewConfigurationParams(mDeviceId,
                    viewConfigurationParams);
        }
    }

    void onUserStarting(int userId) {
        if (mViewConfigurationController != null) {
            mViewConfigurationController.applyViewConfigurationParamsForUser(userId, mDeviceId,
                    mParams.getViewConfigurationParams());
        }
    }

    void monitor() {
        synchronized (mVirtualDeviceLock) { /* no-op */ }
        synchronized (mPowerLock) { /* no-op */ }
        synchronized (mIntentInterceptors) { /* no-op */ }
        mInputController.monitor();
        mSensorController.monitor();
        if (mCameraAccessController != null) {
            mCameraAccessController.monitor();
        }
        if (mViewConfigurationController != null) {
            mViewConfigurationController.monitor();
        }
        if (mVirtualCameraController != null) {
            mVirtualCameraController.monitor();
        }
        VirtualAudioController audioController;
        synchronized (mVirtualDeviceLock) {
            audioController = mVirtualAudioController;
        }
        if (audioController != null) {
            audioController.monitor();
        }
        final List<VirtualDisplayWrapper> virtualDisplaysSnapshot = new ArrayList<>();
        synchronized (mVirtualDeviceLock) {
            for (int i = 0; i < mVirtualDisplays.size(); i++) {
                virtualDisplaysSnapshot.add(mVirtualDisplays.valueAt(i));
            }
        }
        for (int i = 0; i < virtualDisplaysSnapshot.size(); i++) {
            virtualDisplaysSnapshot.get(i).getWindowPolicyController().monitor();
        }
    }

    @VisibleForTesting
    SensorController getSensorControllerForTest() {
        return mSensorController;
    }

    static String createPersistentDeviceId(int associationId) {
        return PERSISTENT_ID_PREFIX_CDM_ASSOCIATION + associationId;
    }

    /**
     * Returns the flags that should be added to any virtual displays created on this virtual
     * device.
     */
    int getBaseVirtualDisplayFlags() {
        return mBaseVirtualDisplayFlags;
    }

    /** Returns the camera access controller of this device. */
    @Nullable
    CameraAccessController getCameraAccessController() {
        return mCameraAccessController;
    }

    /** Returns the device display name. */
    CharSequence getDisplayName() {
        return mAssociationInfo == null ? mParams.getName() : mAssociationInfo.getDisplayName();
    }

    @DeviceProfile
    public int getDeviceProfile() {
        return mDeviceProfile;
    }

    /** Returns the public representation of the device. */
    @NonNull
    VirtualDevice getPublicVirtualDeviceObject() {
        return mPublicVirtualDeviceObject;
    }

    /** Returns the locale of the device. */
    @Nullable
    LocaleList getDeviceLocaleList() {
        synchronized (mVirtualDeviceLock) {
            return mLocaleList;
        }
    }

    /**
     * Setter for listeners that live in the client process, namely in
     * {@link android.companion.virtual.VirtualDeviceInternal}.
     *
     * This is needed for virtual devices that are created by the system, as the VirtualDeviceImpl
     * object is created before the returned VirtualDeviceInternal one.
     */
    @Initializer
    @Override // Binder call
    public void setListeners(@NonNull IVirtualDeviceActivityListener activityListener,
            @NonNull IVirtualDeviceSoundEffectListener soundEffectListener) {
        checkCallerIsDeviceOwner();
        mActivityListener = Objects.requireNonNull(activityListener);
        mSoundEffectListener = Objects.requireNonNull(soundEffectListener);
    }

    @Override  // Binder call
    public @VirtualDeviceParams.DevicePolicy int getDevicePolicy(
            @VirtualDeviceParams.PolicyType int policyType) {
        synchronized (mVirtualDeviceLock) {
            return mDevicePolicies.get(policyType, DEVICE_POLICY_DEFAULT);
        }
    }

    @Override // Binder call
    public void transferTasksFromVirtualDisplay(int fromDisplayId, int toDisplayId) {
        if (!supportSingleAppMirroring()) {
            throw new UnsupportedOperationException("Task transfer is not supported.");
        }
        if (fromDisplayId == toDisplayId) {
            return;
        }
        checkCallerIsDeviceOwner();
        synchronized (mVirtualDeviceLock) {
            checkDisplayOwnedByVirtualDeviceLocked(fromDisplayId);
        }

        if (mDisplayManager.getDisplay(toDisplayId) == null) {
            throw new IllegalArgumentException("Invalid destination displayId " + toDisplayId);
        }

        final int callingPid = Binder.getCallingPid();
        final int callingUid = Binder.getCallingUid();

        Binder.withCleanCallingIdentity(
                () -> {
                    mActivityTaskManagerInternal.moveAllTasks(fromDisplayId, toDisplayId,
                            callingPid, callingUid);
                });
    }

    @Override // Binder call
    public void transferMirroredTasksToVirtualDisplay(int displayId) {
        if (!supportSingleAppMirroring()) {
            throw new UnsupportedOperationException("Task transfer is not supported.");
        }
        checkCallerIsDeviceOwner();
        synchronized (mVirtualDeviceLock) {
            checkDisplayOwnedByVirtualDeviceLocked(displayId);
        }

        if (!mWmInternal.isRecordingContentTask(displayId)) {
            throw new IllegalArgumentException(
                    "Target display "
                            + displayId
                            + " must be configured for single-app mirroring.");
        }

        final int callingPid = Binder.getCallingPid();
        final int callingUid = Binder.getCallingUid();

        Binder.withCleanCallingIdentity(
                () -> {
                    mActivityTaskManagerInternal.moveRecordedTask(displayId,
                            callingPid, callingUid);
                });
    }

    /** Returns device-specific audio session id for playback. */
    public int getAudioPlaybackSessionId() {
        return mParams.getAudioPlaybackSessionId();
    }

    /** Returns device-specific audio session id for recording. */
    public int getAudioRecordingSessionId() {
        return mParams.getAudioRecordingSessionId();
    }

    /**
     * Returns the token for the audio focus environment associated with this device.
     */
    @Nullable
    public IBinder getAudioFocusEnvironment() {
        return mAudioFocusEnvToken;
    }

    /** Returns the unique device ID of this device. */
    @Override // Binder call
    public int getDeviceId() {
        return mDeviceId;
    }

    /** Returns the unique device ID of this device. */
    @Override // Binder call
    public @Nullable String getPersistentDeviceId() {
        return mPersistentDeviceId;
    }

    @Override // Binder call
    public int getAssociationId() {
        return mAssociationInfo == null
                ? VirtualDeviceManagerService.CDM_ASSOCIATION_ID_NONE
                : mAssociationInfo.getId();
    }

    @Override // Binder call
    public void goToSleep() {
        checkCallerIsDeviceOwner();
        synchronized (mPowerLock) {
            mRequestedToBeAwake = false;
        }
        final long ident = Binder.clearCallingIdentity();
        try {
            goToSleepInternal(PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override // Binder call
    public void wakeUp() {
        checkCallerIsDeviceOwner();
        synchronized (mPowerLock) {
            mRequestedToBeAwake = true;
            if (mLockdownActive) {
                Slog.w(TAG, "Cannot wake up device during lockdown.");
                return;
            }
        }
        final long ident = Binder.clearCallingIdentity();
        try {
            wakeUpInternal(PowerManager.WAKE_REASON_POWER_BUTTON,
                    "android.server.companion.virtual:DEVICE_ON");
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override // Binder call
    public void launchPendingIntent(int displayId, PendingIntent pendingIntent,
            ResultReceiver resultReceiver) {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(pendingIntent);
        synchronized (mVirtualDeviceLock) {
            checkDisplayOwnedByVirtualDeviceLocked(displayId);
        }
        if (pendingIntent.isActivity()) {
            try {
                sendPendingIntent(displayId, pendingIntent);
                resultReceiver.send(VirtualDeviceManager.LAUNCH_SUCCESS, null);
            } catch (PendingIntent.CanceledException e) {
                Slog.w(TAG, "Pending intent canceled", e);
                resultReceiver.send(
                        VirtualDeviceManager.LAUNCH_FAILURE_PENDING_INTENT_CANCELED, null);
            }
        } else {
            PendingTrampoline pendingTrampoline = new PendingTrampoline(pendingIntent,
                    resultReceiver, displayId);
            mPendingTrampolineCallback.startWaitingForPendingTrampoline(pendingTrampoline);
            mContext.getMainThreadHandler().postDelayed(() -> {
                pendingTrampoline.mResultReceiver.send(
                        VirtualDeviceManager.LAUNCH_FAILURE_NO_ACTIVITY, null);
                mPendingTrampolineCallback.stopWaitingForPendingTrampoline(pendingTrampoline);
            }, PENDING_TRAMPOLINE_TIMEOUT_MS);
            try {
                sendPendingIntent(displayId, pendingIntent);
            } catch (PendingIntent.CanceledException e) {
                Slog.w(TAG, "Pending intent canceled", e);
                resultReceiver.send(
                        VirtualDeviceManager.LAUNCH_FAILURE_PENDING_INTENT_CANCELED, null);
                mPendingTrampolineCallback.stopWaitingForPendingTrampoline(pendingTrampoline);
            }
        }
    }

    @Override // Binder call
    public void addActivityPolicyExemption(@NonNull ActivityPolicyExemption exemption) {
        checkCallerIsDeviceOwner();
        final int displayId = exemption.getDisplayId();
        synchronized (mVirtualDeviceLock) {
            if (displayId != Display.INVALID_DISPLAY) {
                checkDisplayOwnedByVirtualDeviceLocked(displayId);
                if (exemption.getComponentName() != null) {
                    mVirtualDisplays.get(displayId).getWindowPolicyController()
                            .addActivityPolicyExemption(exemption.getComponentName());
                } else if (exemption.getPackageName() != null) {
                    mVirtualDisplays.get(displayId).getWindowPolicyController()
                            .addActivityPolicyExemption(exemption.getPackageName());
                }
            } else {
                if (exemption.getComponentName() != null
                        && mActivityPolicyExemptions.add(exemption.getComponentName())) {
                    for (int i = 0; i < mVirtualDisplays.size(); i++) {
                        mVirtualDisplays.valueAt(i).getWindowPolicyController()
                                .addActivityPolicyExemption(exemption.getComponentName());
                    }
                } else if (exemption.getPackageName() != null
                        && mActivityPolicyPackageExemptions.add(exemption.getPackageName())) {
                    for (int i = 0; i < mVirtualDisplays.size(); i++) {
                        mVirtualDisplays.valueAt(i).getWindowPolicyController()
                                .addActivityPolicyExemption(exemption.getPackageName());
                    }
                }
            }
        }
    }

    @Override // Binder call
    public void removeActivityPolicyExemption(@NonNull ActivityPolicyExemption exemption) {
        checkCallerIsDeviceOwner();
        final int displayId = exemption.getDisplayId();
        synchronized (mVirtualDeviceLock) {
            if (displayId != Display.INVALID_DISPLAY) {
                checkDisplayOwnedByVirtualDeviceLocked(displayId);
                if (exemption.getComponentName() != null) {
                    mVirtualDisplays.get(displayId).getWindowPolicyController()
                            .removeActivityPolicyExemption(exemption.getComponentName());
                } else if (exemption.getPackageName() != null) {
                    mVirtualDisplays.get(displayId).getWindowPolicyController()
                            .removeActivityPolicyExemption(exemption.getPackageName());
                }
            } else {
                if (exemption.getComponentName() != null
                        && mActivityPolicyExemptions.remove(exemption.getComponentName())) {
                    for (int i = 0; i < mVirtualDisplays.size(); i++) {
                        mVirtualDisplays.valueAt(i).getWindowPolicyController()
                                .removeActivityPolicyExemption(exemption.getComponentName());
                    }
                } else if (exemption.getPackageName() != null
                        && mActivityPolicyPackageExemptions.remove(exemption.getPackageName())) {
                    for (int i = 0; i < mVirtualDisplays.size(); i++) {
                        mVirtualDisplays.valueAt(i).getWindowPolicyController()
                                .removeActivityPolicyExemption(exemption.getPackageName());
                    }
                }
            }
        }
    }

    private void sendPendingIntent(int displayId, PendingIntent pendingIntent)
            throws PendingIntent.CanceledException {
        final ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId);
        options.setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
        pendingIntent.send(
                mContext,
                /* code= */ 0,
                /* intent= */ null,
                /* onFinished= */ null,
                /* handler= */ null,
                /* requiredPermission= */ null,
                options.toBundle());
    }

    @Override // Binder call
    public void close() {
        checkCallerIsDeviceOwner();
        // Remove about-to-be-closed virtual device from the service before butchering it.
        if (!mService.removeVirtualDevice(mDeviceId)) {
            // Device is already closed.
            return;
        }

        Slog.d(TAG, "Closing virtual device with deviceId: " + mDeviceId);
        mVirtualDeviceLog.logClosed(mDeviceId, mClientAttributionSource.getUid(), mDeviceProfile);

        final long ident = Binder.clearCallingIdentity();
        try {
            revokeTemporaryOverlayAppOpsIfNeeded();
            VirtualDisplayWrapper[] virtualDisplaysToBeReleased;
            synchronized (mVirtualDeviceLock) {
                if (mVirtualAudioController != null) {
                    mVirtualAudioController.stopListening();
                    mVirtualAudioController = null;
                }
                mLocaleList = null;
                virtualDisplaysToBeReleased = new VirtualDisplayWrapper[mVirtualDisplays.size()];
                for (int i = 0; i < mVirtualDisplays.size(); i++) {
                    virtualDisplaysToBeReleased[i] = mVirtualDisplays.valueAt(i);
                }
                mVirtualDisplays.clear();
            }
            // Destroy the display outside locked section.
            for (VirtualDisplayWrapper virtualDisplayWrapper : virtualDisplaysToBeReleased) {
                mDisplayManagerGlobal.releaseVirtualDisplay(virtualDisplayWrapper.getToken(),
                        virtualDisplayWrapper.getDisplayId());
                // The releaseVirtualDisplay call above won't trigger
                // VirtualDeviceImpl.onVirtualDisplayRemoved callback because we already removed the
                // virtual device from the service - we release the other display-tied resources
                // here with the guarantee it will be done exactly once.
                releaseOwnedVirtualDisplayResources(virtualDisplayWrapper);
            }

            mAppToken.unlinkToDeath(this, 0);
            if (mCameraAccessController != null) {
                mCameraAccessController.stopObservingIfNeeded();
            }

            // Clear any previously set custom IME components.
            if (mParams.getInputMethodComponent() != null) {
                InputMethodManagerInternal.get().setVirtualDeviceInputMethodForAllUsers(
                        mDeviceId, null);
            }

            mInputController.close();
            mSensorController.close();

            if (getDevicePolicy(POLICY_TYPE_THERMAL) == DEVICE_POLICY_CUSTOM) {
                mThermalManagerInternal.notifyDeviceThermalStatusChanged(
                        mDeviceId, PowerManager.THERMAL_STATUS_INVALID);
            }
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
        destroyAudioFocusEnvironment();
        if (mVirtualCameraController != null) {
            mVirtualCameraController.close();
        }
        if (mViewConfigurationController != null) {
            mViewConfigurationController.close();
        }
    }

    @Override
    public void binderDied() {
        Slog.d(TAG, "Binder died, closing virtual device with deviceId: " + mDeviceId);
        close();
    }

    @VisibleForTesting
    @Nullable
    VirtualAudioController getVirtualAudioControllerForTesting() {
        return mVirtualAudioController;
    }

    @Override // Binder call
    public void onAudioSessionStarting(int displayId,
            @NonNull IAudioRoutingCallback routingCallback,
            @Nullable IAudioConfigChangedCallback configChangedCallback) {
        checkCallerIsDeviceOwner();
        synchronized (mVirtualDeviceLock) {
            checkDisplayOwnedByVirtualDeviceLocked(displayId);
            if (mVirtualAudioController == null) {
                mVirtualAudioController = new VirtualAudioController(mContext, mAttributionSource);
                mVirtualAudioController.startListening(routingCallback, configChangedCallback);
            }
        }
        // create an audio focus stack for the internal audio session if not already done
        // for the custom external audio playback policies
        if (!hasCustomAudioOutputSession()) {
            createAudioFocusEnvironment(mAppToken);
        }
    }

    @Override // Binder call
    public void onAudioSessionEnded() {
        checkCallerIsDeviceOwner();
        synchronized (mVirtualDeviceLock) {
            if (mVirtualAudioController != null) {
                mVirtualAudioController.stopListening();
                mVirtualAudioController = null;
            }
        }
        // destroy an audio focus stack for the internal audio session if not needed by the
        // custom external audio playback policies
        if (!hasCustomAudioOutputSession()) {
            destroyAudioFocusEnvironment();
        }
    }

    @Override // Binder call
    public void setDevicePolicy(@VirtualDeviceParams.DynamicPolicyType int policyType,
            @VirtualDeviceParams.DevicePolicy int devicePolicy) {
        checkCallerIsDeviceOwner();

        switch (policyType) {
            case POLICY_TYPE_RECENTS:
                synchronized (mVirtualDeviceLock) {
                    mDevicePolicies.put(policyType, devicePolicy);
                    for (int i = 0; i < mVirtualDisplays.size(); i++) {
                        VirtualDisplayWrapper wrapper = mVirtualDisplays.valueAt(i);
                        if (wrapper.isTrusted()) {
                            wrapper.getWindowPolicyController()
                                    .setShowInHostDeviceRecents(
                                            devicePolicy == DEVICE_POLICY_DEFAULT);
                        }
                    }
                }
                break;
            case POLICY_TYPE_ACTIVITY:
                synchronized (mVirtualDeviceLock) {
                    if (getDevicePolicy(policyType) != devicePolicy) {
                        mActivityPolicyExemptions.clear();
                        mActivityPolicyPackageExemptions.clear();
                    }
                    mDevicePolicies.put(policyType, devicePolicy);
                    for (int i = 0; i < mVirtualDisplays.size(); i++) {
                        mVirtualDisplays.valueAt(i).getWindowPolicyController()
                                .setActivityLaunchDefaultAllowed(
                                        devicePolicy == DEVICE_POLICY_DEFAULT);
                    }
                }
                break;
            case POLICY_TYPE_CLIPBOARD:
                if (devicePolicy == DEVICE_POLICY_CUSTOM
                            && mContext.checkCallingOrSelfPermission(ADD_TRUSTED_DISPLAY)
                            != PackageManager.PERMISSION_GRANTED) {
                    throw new SecurityException("Requires ADD_TRUSTED_DISPLAY permission to "
                            + "set a custom clipboard policy.");
                }
                synchronized (mVirtualDeviceLock) {
                    for (int i = 0; i < mVirtualDisplays.size(); i++) {
                        VirtualDisplayWrapper wrapper = mVirtualDisplays.valueAt(i);
                        if (!wrapper.isTrusted()) {
                            throw new SecurityException("All displays must be trusted for "
                                    + "devices with custom clipboard policy.");
                        }
                    }
                    mDevicePolicies.put(policyType, devicePolicy);
                }
                break;
            case POLICY_TYPE_BLOCKED_ACTIVITY:
                synchronized (mVirtualDeviceLock) {
                    mDevicePolicies.put(policyType, devicePolicy);
                }
                break;
            default:
                throw new IllegalArgumentException("Device policy " + policyType
                        + " cannot be changed at runtime. ");
        }
    }

    @Override // Binder call
    public void setDevicePolicyForDisplay(int displayId,
            @VirtualDeviceParams.DynamicDisplayPolicyType int policyType,
            @VirtualDeviceParams.DevicePolicy int devicePolicy) {
        checkCallerIsDeviceOwner();
        synchronized (mVirtualDeviceLock) {
            checkDisplayOwnedByVirtualDeviceLocked(displayId);
            switch (policyType) {
                case POLICY_TYPE_RECENTS:
                    VirtualDisplayWrapper wrapper = mVirtualDisplays.get(displayId);
                    if (wrapper.isTrusted()) {
                        wrapper.getWindowPolicyController()
                                .setShowInHostDeviceRecents(devicePolicy == DEVICE_POLICY_DEFAULT);
                    }
                    break;
                case POLICY_TYPE_ACTIVITY:
                    mVirtualDisplays.get(displayId).getWindowPolicyController()
                            .setActivityLaunchDefaultAllowed(devicePolicy == DEVICE_POLICY_DEFAULT);
                    break;
                default:
                    throw new IllegalArgumentException("Device policy " + policyType
                            + " cannot be changed for a specific display. ");
            }
        }
    }

    @Override // Binder call
    public IVirtualDpad createVirtualDpad(@NonNull VirtualDpadConfig config,
            @NonNull IBinder deviceToken) {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(config);
        Objects.requireNonNull(deviceToken);
        checkVirtualInputDeviceDisplayIdAssociation(config.getAssociatedDisplayId());
        return Binder.withCleanCallingIdentity(() ->
                mInputController.createDpad(deviceToken, config));
    }

    @Override // Binder call
    public IVirtualKeyboard createVirtualKeyboard(@NonNull AidlVirtualKeyboardConfig config,
            @NonNull IBinder deviceToken) {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(config);
        Objects.requireNonNull(config.baseConfig);
        Objects.requireNonNull(deviceToken);
        checkVirtualInputDeviceDisplayIdAssociation(config.baseConfig.associatedDisplayId);
        IVirtualKeyboard device = Binder.withCleanCallingIdentity(() ->
                mInputController.createKeyboard(deviceToken, config));
        synchronized (mVirtualDeviceLock) {
            mLocaleList = LocaleList.forLanguageTags(config.languageTag);
        }
        return device;
    }

    @Override // Binder call
    public IVirtualMouse createVirtualMouse(@NonNull VirtualMouseConfig config,
            @NonNull IBinder deviceToken) {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(config);
        Objects.requireNonNull(deviceToken);
        checkVirtualInputDeviceDisplayIdAssociation(config.getAssociatedDisplayId());
        return Binder.withCleanCallingIdentity(() ->
                mInputController.createMouse(deviceToken, config));
    }

    @Override // Binder call
    public IVirtualTouchscreen createVirtualTouchscreen(@NonNull VirtualTouchscreenConfig config,
            @NonNull IBinder deviceToken) {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(config);
        Objects.requireNonNull(deviceToken);
        checkVirtualInputDeviceDisplayIdAssociation(config.getAssociatedDisplayId());
        return Binder.withCleanCallingIdentity(() ->
                mInputController.createTouchscreen(deviceToken, config));
    }

    @Override // Binder call
    public IVirtualNavigationTouchpad createVirtualNavigationTouchpad(
            @NonNull VirtualNavigationTouchpadConfig config, @NonNull IBinder deviceToken) {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(config);
        Objects.requireNonNull(deviceToken);
        checkVirtualInputDeviceDisplayIdAssociation(config.getAssociatedDisplayId());
        return Binder.withCleanCallingIdentity(() ->
                mInputController.createNavigationTouchpad(deviceToken, config));
    }

    @Override // Binder call
    public IVirtualStylus createVirtualStylus(@NonNull VirtualStylusConfig config,
            @NonNull IBinder deviceToken) {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(config);
        Objects.requireNonNull(deviceToken);
        checkVirtualInputDeviceDisplayIdAssociation(config.getAssociatedDisplayId());
        return Binder.withCleanCallingIdentity(() ->
                mInputController.createStylus(deviceToken, config));
    }

    @Override // Binder call
    public IVirtualRotaryEncoder createVirtualRotaryEncoder(
            @NonNull VirtualRotaryEncoderConfig config, @NonNull IBinder deviceToken) {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(config);
        Objects.requireNonNull(deviceToken);
        checkVirtualInputDeviceDisplayIdAssociation(config.getAssociatedDisplayId());
        return Binder.withCleanCallingIdentity(() ->
                mInputController.createRotaryEncoder(deviceToken, config));
    }

    @Override // Binder call
    public void setShowPointerIcon(boolean showPointerIcon) {
        checkCallerIsDeviceOwner();
        final long ident = Binder.clearCallingIdentity();
        try {
            synchronized (mVirtualDeviceLock) {
                mDefaultShowPointerIcon = showPointerIcon;
                for (int i = 0; i < mVirtualDisplays.size(); i++) {
                    VirtualDisplayWrapper wrapper = mVirtualDisplays.valueAt(i);
                    if (wrapper.isTrusted()) {
                        mInputController.setShowPointerIcon(
                                mDefaultShowPointerIcon, mVirtualDisplays.keyAt(i));
                    }
                }
            }
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override // Binder call
    public void setDisplayImePolicy(int displayId, @WindowManager.DisplayImePolicy int policy) {
        checkCallerIsDeviceOwner();
        synchronized (mVirtualDeviceLock) {
            checkDisplayOwnedByVirtualDeviceLocked(displayId);
        }
        final long ident = Binder.clearCallingIdentity();
        try {
            mInputController.setDisplayImePolicy(displayId, policy);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override // Binder call
    public void setDisplayInTouchMode(int displayId, boolean inTouchMode) {
        checkCallerIsDeviceOwner();
        synchronized (mVirtualDeviceLock) {
            checkDisplayOwnedByVirtualDeviceLocked(displayId);
            VirtualDisplayWrapper wrapper = mVirtualDisplays.get(displayId);
            if (!wrapper.isTrusted()) {
                throw new SecurityException("Cannot set touch mode on untrusted display");
            }
        }
        Binder.withCleanCallingIdentity(
                () -> mWindowManager.setInTouchMode(inTouchMode, displayId));
    }

    @Override // Binder call
    public void setDisplayUiMode(int displayId, int uiMode) {
        checkCallerIsDeviceOwner();
        if ((uiMode & Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_CAR
                && mDeviceProfile != VirtualDevice.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION) {
            throw new SecurityException("Setting car UI mode requires "
                    + AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION);
        }
        synchronized (mVirtualDeviceLock) {
            checkDisplayOwnedByVirtualDeviceLocked(displayId);
            VirtualDisplayWrapper wrapper = mVirtualDisplays.get(displayId);
            if (!wrapper.isTrusted()) {
                throw new SecurityException("Cannot set UI mode on untrusted display");
            }
        }
        Binder.withCleanCallingIdentity(
                () -> mUiModeManagerInternal.setDisplayUiMode(displayId, uiMode));
    }

    @Override // Binder call
    public void setCurrentThermalStatus(@PowerManager.ThermalStatus int status) {
        checkCallerIsDeviceOwner();
        if (getDevicePolicy(POLICY_TYPE_THERMAL) != DEVICE_POLICY_CUSTOM) {
            throw new UnsupportedOperationException(
                    "Setting thermal status requires POLICY_TYPE_THERMAL to be custom");
        }
        if (!Temperature.isValidStatus(status)) {
            throw new IllegalArgumentException("Not a valid thermal status: " + status);
        }
        Binder.withCleanCallingIdentity(
                () -> mThermalManagerInternal.notifyDeviceThermalStatusChanged(mDeviceId, status));
    }

    @Override // Binder call
    @Nullable
    public List<VirtualSensor> getVirtualSensorList() {
        checkCallerIsDeviceOwner();
        return mSensorController.getSensorList();
    }

    @Nullable
    VirtualSensor getVirtualSensorByHandle(int handle) {
        return mSensorController.getSensorByHandle(handle);
    }

    @Override // Binder call
    public boolean sendSensorEvent(@NonNull IBinder token, @NonNull VirtualSensorEvent event) {
        checkCallerIsDeviceOwner();
        final long ident = Binder.clearCallingIdentity();
        try {
            return mSensorController.sendSensorEvent(token, event);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override // Binder call
    public boolean sendSensorAdditionalInfo(@NonNull IBinder token,
            @NonNull VirtualSensorAdditionalInfo info) {
        checkCallerIsDeviceOwner();
        final long ident = Binder.clearCallingIdentity();
        try {
            return mSensorController.sendSensorAdditionalInfo(token, info);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @Override // Binder call
    public void registerIntentInterceptor(IVirtualDeviceIntentInterceptor intentInterceptor,
            IntentFilter filter) {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(intentInterceptor);
        Objects.requireNonNull(filter);
        synchronized (mIntentInterceptors) {
            mIntentInterceptors.put(intentInterceptor.asBinder(), filter);
        }
    }

    @Override // Binder call
    public void unregisterIntentInterceptor(
            @NonNull IVirtualDeviceIntentInterceptor intentInterceptor) {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(intentInterceptor);
        synchronized (mIntentInterceptors) {
            mIntentInterceptors.remove(intentInterceptor.asBinder());
        }
    }

    @Override // Binder call
    public void registerVirtualCamera(@NonNull VirtualCameraConfig cameraConfig)
            throws RemoteException {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(cameraConfig);
        if (mVirtualCameraController == null) {
            throw new UnsupportedOperationException("Virtual camera controller is not available");
        }
        mVirtualCameraController.registerCamera(cameraConfig, mAttributionSource);
    }

    @Override // Binder call
    public void unregisterVirtualCamera(@NonNull VirtualCameraConfig cameraConfig)
            throws RemoteException {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(cameraConfig);
        if (mVirtualCameraController == null) {
            throw new UnsupportedOperationException("Virtual camera controller is not available");
        }
        mVirtualCameraController.unregisterCamera(cameraConfig);
    }

    @Override // Binder call
    public String getVirtualCameraId(@NonNull VirtualCameraConfig cameraConfig)
            throws RemoteException {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(cameraConfig);
        if (mVirtualCameraController == null) {
            throw new UnsupportedOperationException("Virtual camera controller is not available");
        }
        return mVirtualCameraController.getCameraId(cameraConfig);
    }

    @Override // Binder call
    public void closeVirtualCameraSession(@NonNull VirtualCameraConfig cameraConfig)
            throws RemoteException {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(cameraConfig);
        if (mVirtualCameraController == null) {
            throw new UnsupportedOperationException("Virtual camera controller is not available");
        }
        mVirtualCameraController.closeVirtualCameraSession(cameraConfig);
    }

    @Override // Binder call
    public void notifyVirtualCameraRequestError(@NonNull VirtualCameraConfig cameraConfig,
            long frameId) throws RemoteException {
        checkCallerIsDeviceOwner();
        Objects.requireNonNull(cameraConfig);
        if (mVirtualCameraController == null) {
            throw new UnsupportedOperationException("Virtual camera controller is not available");
        }
        mVirtualCameraController.notifyCameraRequestError(cameraConfig, frameId);
    }

    @Override
    public boolean hasCustomAudioInputSupport() throws RemoteException {
        return hasCustomAudioInputSupportInternal();
    }

    IntArray getRestrictedAppOps() {
        synchronized (mVirtualDeviceLock) {
            return mRestrictedAppOps.clone();
        }
    }

    ArraySet<Integer> getRunningUids() {
        synchronized (mVirtualDeviceLock) {
            return new ArraySet<>(mRunningUids);
        }
    }

    void setAppOpsRestricted(int[] opCodes, boolean restricted) {
        if (!Flags.vdmAppOps()) {
            return;
        }
        boolean changed = false;
        synchronized (mVirtualDeviceLock) {
            for (int opCode : opCodes) {
                int index = mRestrictedAppOps.indexOf(opCode);
                if (restricted) {
                    if (index < 0) {
                        mRestrictedAppOps.add(opCode);
                        changed = true;
                    }
                } else {
                    if (index >= 0) {
                        mRestrictedAppOps.remove(index);
                        changed = true;
                    }
                }
            }
            Slog.d(TAG, "setAppOpsRestricted: opCodes=" + Arrays.toString(opCodes)
                    + " restricted=" + restricted + " changed=" + changed
                    + " new restricted ops: " + mRestrictedAppOps);
        }
        if (changed) {
            mService.updateRestrictedAppOpsForUids(getRunningUids());
        }
    }

    @Override
    public boolean canCreateMirrorDisplays() {
        if (Flags.vdmMirrorDisplayPermission()
                && CompatChanges.isChangeEnabled(CHECK_ADD_MIRROR_DISPLAY_PERMISSION,
                    mOwnerPackageName, UserHandle.getUserHandleForUid(mOwnerUid))) {
            return mContext.checkCallingOrSelfPermission(ADD_MIRROR_DISPLAY)
                    == PackageManager.PERMISSION_GRANTED;
        }

        // If the VDM owner app targets B or earlier, we rely on the role instead of the permission.
        return DEVICE_PROFILES_ALLOWING_MIRROR_DISPLAYS.contains(mDeviceProfile);
    }

    /**
     * Temporarily elevates {@link AppOpsManager#OP_SYSTEM_ALERT_WINDOW} and
     * {@link AppOpsManager#OP_SYSTEM_APPLICATION_OVERLAY} to {@link AppOpsManager#MODE_ALLOWED}
     * during mirroring session initialization.
     *
     * <p>This ensures that virtual device owner applications (such as recording or streaming apps)
     * can display system alert windows or receive Trusted Overlay status on primary display layers,
     * explicitly matching {@link com.android.server.media.projection.MediaProjectionManagerService}
     * screen capture behavior.
     *
     * <p>Note: This method requires that you are inside a
     * {@link Binder#clearCallingIdentity()} / {@link Binder#restoreCallingIdentity()} block
     * (as is done in the constructor), because elevating AppOps for another UID requires
     * system identity.
     */
    private void grantTemporaryOverlayAppOpsIfNeeded() {
        if (!Flags.supportSingleAppMirroring() || !canCreateMirrorDisplays()) {
            return;
        }
        try {
            final PackageManager pm = mContext.getPackageManager();
            final PackageInfo packageInfo = pm.getPackageInfoAsUser(
                    mOwnerPackageName, PackageManager.GET_PERMISSIONS,
                    UserHandle.getUserId(mOwnerUid));
            // Elevate SYSTEM_ALERT_WINDOW only if declared in the application manifest
            // and currently in the default state.
            if (ArrayUtils.contains(packageInfo.requestedPermissions,
                    Manifest.permission.SYSTEM_ALERT_WINDOW)) {
                final int currentMode = mAppOps.unsafeCheckOpRawNoThrow(
                        AppOpsManager.OP_SYSTEM_ALERT_WINDOW, mOwnerUid, mOwnerPackageName);
                if (currentMode == AppOpsManager.MODE_DEFAULT) {
                    mAppOps.setMode(AppOpsManager.OP_SYSTEM_ALERT_WINDOW, mOwnerUid,
                            mOwnerPackageName, AppOpsManager.MODE_ALLOWED);
                    mRestoreSystemAlertWindow = true;
                }
            }
            // Elevate SYSTEM_APPLICATION_OVERLAY unconditionally for mirroring sessions
            // to allow Trusted Overlay status on primary display layers.
            final int appOverlayMode = mAppOps.unsafeCheckOpRawNoThrow(
                    AppOpsManager.OP_SYSTEM_APPLICATION_OVERLAY, mOwnerUid, mOwnerPackageName);
            if (appOverlayMode == AppOpsManager.MODE_DEFAULT) {
                mAppOps.setUidMode(AppOpsManager.OP_SYSTEM_APPLICATION_OVERLAY, mOwnerUid,
                        AppOpsManager.MODE_ALLOWED);
                mRestoreSystemApplicationOverlay = true;
            }
        } catch (PackageManager.NameNotFoundException e) {
            Slog.w(TAG, "Package not found when assessing overlay permissions: "
                    + mOwnerPackageName, e);
        }
    }

    /**
     * Revokes temporary overlay AppOp elevations granted during session initialization, restoring
     * them to {@link AppOpsManager#MODE_DEFAULT}.
     *
     * <p>Note: This method requires that you are inside a
     * {@link Binder#clearCallingIdentity()} / {@link Binder#restoreCallingIdentity()} block
     * (as is done in {@link #close()}), because revoking AppOps for another UID requires
     * system identity.
     */
    private void revokeTemporaryOverlayAppOpsIfNeeded() {
        if (!Flags.supportSingleAppMirroring()) {
            return;
        }
        // Restore SYSTEM_ALERT_WINDOW back to MODE_DEFAULT if we previously elevated it.
        if (mRestoreSystemAlertWindow) {
            final int currentMode = mAppOps.unsafeCheckOpRawNoThrow(
                    AppOpsManager.OP_SYSTEM_ALERT_WINDOW, mOwnerUid, mOwnerPackageName);
            if (currentMode == AppOpsManager.MODE_ALLOWED) {
                mAppOps.setMode(AppOpsManager.OP_SYSTEM_ALERT_WINDOW, mOwnerUid,
                        mOwnerPackageName, AppOpsManager.MODE_DEFAULT);
            }
            mRestoreSystemAlertWindow = false;
        }
        // Restore SYSTEM_APPLICATION_OVERLAY back to MODE_DEFAULT if we previously elevated it.
        if (mRestoreSystemApplicationOverlay) {
            final int appOverlayMode = mAppOps.unsafeCheckOpRawNoThrow(
                    AppOpsManager.OP_SYSTEM_APPLICATION_OVERLAY, mOwnerUid, mOwnerPackageName);
            if (appOverlayMode == AppOpsManager.MODE_ALLOWED) {
                mAppOps.setUidMode(AppOpsManager.OP_SYSTEM_APPLICATION_OVERLAY, mOwnerUid,
                        AppOpsManager.MODE_DEFAULT);
            }
            mRestoreSystemApplicationOverlay = false;
        }
    }

    // MODIFY_AUDIO_ROUTING is used, though not mandated
    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private void createAudioFocusEnvironment(@NonNull IBinder token) {
        if (mAudioManager == null || getDevicePolicy(POLICY_TYPE_AUDIO) != DEVICE_POLICY_CUSTOM
                || mAudioFocusEnvToken != null) {
            return;
        }

        if (mContext.checkCallingOrSelfPermission(MODIFY_AUDIO_ROUTING)
                != PackageManager.PERMISSION_GRANTED) {
            Slog.w(TAG, "Can't create a separate audio focus environment for the virtual "
                    + "device " + mDeviceId + " without the MODIFY_AUDIO_ROUTING permission.");
            return;
        }

        // If the virtual device has a custom audio policy and the VD owner has the
        // MODIFY_AUDIO_ROUTING permission create a separate audio focus environment
        // and reuse the app token for it
        if (mAudioManager.createFocusEnvironment(token)) {
            Slog.d(TAG, "Created a separate audio focus environment for the virtual "
                    + "device with id " + mDeviceId + " using token: " + token);
            mAudioFocusEnvToken = token;
        } else {
            Slog.e(TAG, "Failed to create a separate audio focus environment for the virtual"
                    + " device with id " + mDeviceId + " using token: " + token);
            mAudioFocusEnvToken = null;
        }
    }

    // MODIFY_AUDIO_ROUTING is used, though not mandated
    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private void destroyAudioFocusEnvironment() {
        if (mAudioFocusEnvToken == null || mAudioManager == null) {
            return;
        }

        if (mContext.checkCallingOrSelfPermission(MODIFY_AUDIO_ROUTING)
                != PackageManager.PERMISSION_GRANTED) {
            // Just log if permission is not available at close (since it was enforced at creation)
            Slog.w(TAG, "MODIFY_AUDIO_ROUTING missing at closing of the audio focus environment"
                    + " for the virtual device " + mDeviceId);
        }

        // use the VDM system identity to always destroy the audio focus environment
        try (SafeCloseable ignored = ClearCallingIdentityContext.create()) {
            if (mAudioManager.destroyFocusEnvironment(mAudioFocusEnvToken)) {
                Slog.d(TAG, "Destroyed the separate audio focus environment: " + mAudioFocusEnvToken
                        + " for the virtual device " + mDeviceId);
            } else {
                Slog.e(TAG, "Failed to destroy the separate audio focus environment: "
                        + mAudioFocusEnvToken + " for the virtual device " + mDeviceId);
            }
        }
        mAudioFocusEnvToken = null;
    }

    private boolean hasCustomAudioOutputSession() {
        return getAudioPlaybackSessionId() != AUDIO_SESSION_ID_GENERATE;
    }

    private boolean hasCustomAudioInputSupportInternal() {
        if (mAudioManager == null) {
            return false;
        }

        if (getDevicePolicy(POLICY_TYPE_AUDIO) == DEVICE_POLICY_CUSTOM) {
            return true;
        }
        final long token = Binder.clearCallingIdentity();
        try {
            for (AudioMix mix : mAudioManager.getRegisteredPolicyMixes()) {
                if (mix.matchesVirtualDeviceId(getDeviceId())
                        && mix.getMixType() == AudioMix.MIX_TYPE_RECORDERS) {
                    return true;
                }
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        return false;
    }

    @Override
    protected void dump(@NonNull FileDescriptor fd, @NonNull PrintWriter fout,
            @Nullable String[] args) {
        String indent = "    ";
        fout.println("  VirtualDevice: ");
        fout.println(indent + "mDeviceId: " + mDeviceId);
        fout.println(indent + "mAssociationId: " + getAssociationId());
        fout.println(indent + "mDeviceProfile: "
                + VirtualDeviceLog.deviceProfileToString(mDeviceProfile));
        fout.println(indent + "mOwnerPackageName: " + mOwnerPackageName);
        fout.println(indent + "mClientAttributionSource: " + mClientAttributionSource);
        fout.println(indent + "mParams: ");
        mParams.dump(fout, indent + indent);
        synchronized (mVirtualDeviceLock) {
            StringBuilder displays = new StringBuilder();
            for (int i = 0; i < mVirtualDisplays.size(); i++) {
                displays.append(mVirtualDisplays.keyAt(i));
                if (i < mVirtualDisplays.size() - 1) {
                    displays.append(", ");
                }
            }
            fout.println(indent + "mVirtualDisplayIds: " + displays);
            fout.println(indent + "mDevicePolicies: " + mDevicePolicies);
            fout.println(indent + "mDefaultShowPointerIcon: " + mDefaultShowPointerIcon);
        }
        mInputController.dump(fout, indent);
        mSensorController.dump(fout, indent);
        if (mVirtualCameraController != null) {
            mVirtualCameraController.dump(fout, indent);
        }
        fout.println(
                indent + "hasCustomAudioInputSupport: " + hasCustomAudioInputSupportInternal());
    }

    private GenericWindowPolicyController createWindowPolicyController(
            @NonNull Set<String> displayCategories) {
        final boolean activityLaunchAllowedByDefault =
                getDevicePolicy(POLICY_TYPE_ACTIVITY) == DEVICE_POLICY_DEFAULT;
        final boolean crossTaskNavigationAllowedByDefault =
                mParams.getDefaultNavigationPolicy() == NAVIGATION_POLICY_DEFAULT_ALLOWED;
        final boolean showTasksInHostDeviceRecents =
                getDevicePolicy(POLICY_TYPE_RECENTS) == DEVICE_POLICY_DEFAULT;

        synchronized (mVirtualDeviceLock) {
            if (mActivityListenerAdapter == null) {
                mActivityListenerAdapter = new GwpcActivityListener();
            }

            return new GenericWindowPolicyController(
                    mAttributionSource,
                    getAllowedUserHandles(),
                    activityLaunchAllowedByDefault,
                    mActivityPolicyExemptions,
                    mActivityPolicyPackageExemptions,
                    crossTaskNavigationAllowedByDefault,
                    /* crossTaskNavigationExemptions= */crossTaskNavigationAllowedByDefault
                            ? mParams.getBlockedCrossTaskNavigations()
                            : mParams.getAllowedCrossTaskNavigations(),
                    mActivityListenerAdapter,
                    displayCategories,
                    showTasksInHostDeviceRecents,
                    mParams.getHomeComponent(),
                    mParams.isLocalDeviceOnly());
        }
    }

    @Override // Binder call
    public int createVirtualDisplay(@NonNull VirtualDisplayConfig virtualDisplayConfig,
            @NonNull IVirtualDisplayCallback callback) {
        checkCallerIsDeviceOwner();

        final boolean isTrustedDisplay =
                (virtualDisplayConfig.getFlags() & DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED)
                        == DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED;
        if (!isTrustedDisplay && getDevicePolicy(POLICY_TYPE_CLIPBOARD) != DEVICE_POLICY_DEFAULT) {
            throw new SecurityException(
                "All displays must be trusted for devices with custom clipboard policy.");
        }

        GenericWindowPolicyController gwpc =
                createWindowPolicyController(virtualDisplayConfig.getDisplayCategories());

        // Create the display outside of the lock to avoid deadlock. DisplayManagerService will
        // acquire the global WM lock while creating the display. At the same time, WM may query
        // VDM and this virtual device to get policies, display ownership, etc.
        // We have already verified that the caller is the owner or the system, so pass the display
        // owner uid explicitly to allow creation of displays with clean identity.
        int displayId = mDisplayManagerInternal.createVirtualDisplay(virtualDisplayConfig,
                    callback, this, gwpc, mOwnerPackageName, mOwnerUid);
        if (displayId == Display.INVALID_DISPLAY) {
            return displayId;
        }

        // DisplayManagerService will call onVirtualDisplayCreated() after the display is created,
        // while holding its own lock to ensure that this device knows about the display before any
        // other display listeners are notified about the display creation.
        VirtualDisplayWrapper displayWrapper;
        boolean showPointer;
        synchronized (mVirtualDeviceLock) {
            if (!mVirtualDisplays.contains(displayId)) {
                throw new IllegalStateException("Virtual device was not notified about the "
                        + "creation of display with ID " + displayId);
            }
            displayWrapper = mVirtualDisplays.get(displayId);
            showPointer = mDefaultShowPointerIcon;
        }

        Binder.withCleanCallingIdentity(() -> {
            mInputController.setMouseScalingEnabled(false, displayId);
            mInputController.setDisplayEligibilityForPointerCapture(/* isEligible= */ false,
                    displayId);
            if (displayWrapper.isTrusted()) {
                mInputController.setShowPointerIcon(showPointer, displayId);
                mInputController.setDisplayImePolicy(displayId,
                        WindowManager.DISPLAY_IME_POLICY_LOCAL);
            } else {
                gwpc.setShowInHostDeviceRecents(true);
            }
        });

        Counter.logIncrementWithUid(
                "virtual_devices.value_virtual_display_created_count",
                mAttributionSource.getUid());
        return displayId;
    }

    private boolean shouldShowBlockedActivityDialog(ComponentName blockedComponent,
            ComponentName blockedAppStreamingActivityComponent) {
        if (Objects.equals(blockedComponent, blockedAppStreamingActivityComponent)) {
            // Do not show the dialog if it was blocked for some reason already to avoid
            // infinite blocking loop.
            return false;
        }
        // Do not show the dialog if disabled by policy.
        return getDevicePolicy(POLICY_TYPE_BLOCKED_ACTIVITY) == DEVICE_POLICY_DEFAULT;
    }

    @VisibleForTesting
    ArraySet<UserHandle> getAllowedUserHandles() {
        ArraySet<UserHandle> result = new ArraySet<>();
        final long token = Binder.clearCallingIdentity();
        try {
            List<Context> contexts = new ArrayList<>();
            contexts.add(mContext);
            if (mOwnerUid == Process.SYSTEM_UID
                    && mClientAttributionSource.getUid() != mOwnerUid) {
                // For the specific case where the system is creating a device on behalf of
                // another client (e.g. ComputerControl session), ensure the client's user
                // is also allowed access when it's different from the system user.
                final UserHandle clientUser =
                        UserHandle.getUserHandleForUid(mClientAttributionSource.getUid());
                if (!mContext.getUser().equals(clientUser)) {
                    contexts.add(mContext.createContextAsUser(clientUser, 0));
                }
            }
            for (Context context : contexts) {
                DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
                UserManager userManager = context.getSystemService(UserManager.class);
                if (userManager != null && dpm != null) {
                    for (UserHandle profile : userManager.getAllProfiles()) {
                        if (isInAllowedUsers(profile)
                                && isAllowedByNearbyAppStreamingPolicy(
                                        dpm.getNearbyAppStreamingPolicy(profile.getIdentifier()),
                                        profile)) {
                            result.add(profile);
                        }
                    }
                }
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        return result;
    }

    /** Returns whether the user is allowed based on {@link VirtualDeviceParams#getAllowedUsers}. */
    private boolean isInAllowedUsers(UserHandle profile) {
        return mParams.getAllowedUsers().isEmpty()
                || mParams.getAllowedUsers().contains(profile);
    }

    /**
     * Returns whether the user is allowed based on
     * {@link VirtualDeviceParams#getUsersWithMatchingAccounts()}.
     */
    private boolean isAllowedByNearbyAppStreamingPolicy(
            int nearbyAppStreamingPolicy, UserHandle profile) {
        return nearbyAppStreamingPolicy == NEARBY_STREAMING_ENABLED
                || nearbyAppStreamingPolicy == NEARBY_STREAMING_NOT_CONTROLLED_BY_POLICY
                || (nearbyAppStreamingPolicy == NEARBY_STREAMING_SAME_MANAGED_ACCOUNT_ONLY
                    && mParams.getUsersWithMatchingAccounts().contains(profile));
    }

    /**
     * DisplayManagerService is notifying this virtual device about the display creation. This
     * should happen before the DisplayManagerInternal#createVirtualDisplay() call above
     * returns.
     * This is called while holding the DisplayManagerService lock, so no heavy-weight work must
     * be done here and especially *** no calls to WindowManager! ***
     */
    public void onVirtualDisplayCreated(int displayId, IVirtualDisplayCallback callback,
            DisplayWindowPolicyController dwpc) {
        final int flags = mDisplayManagerInternal.getDisplayInfo(displayId).flags;
        final boolean isTrustedDisplay = (flags & Display.FLAG_TRUSTED) == Display.FLAG_TRUSTED;
        final boolean isSecureDisplay = (flags & Display.FLAG_SECURE) == Display.FLAG_SECURE;
        final boolean isContentModeSwitchAllowed =
                (flags & Display.FLAG_ALLOWS_CONTENT_MODE_SWITCH)
                        == Display.FLAG_ALLOWS_CONTENT_MODE_SWITCH;
        GenericWindowPolicyController gwpc = (GenericWindowPolicyController) dwpc;
        // If content mode switch is allowed, then set the list to an empty list so all modes
        // become supported on this virtual display.
        if (isContentModeSwitchAllowed) {
            gwpc.setSupportedWindowingModes(new ArraySet<>());
        }
        if (!isSecureDisplay) {
            gwpc.setInterestedWindowFlags(WindowManager.LayoutParams.FLAG_SECURE,
                    WindowManager.LayoutParams.SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS);
        }
        gwpc.setDisplayId(displayId, isSecureDisplay);
        synchronized (mVirtualDeviceLock) {
            if (mVirtualDisplays.contains(displayId)) {
                Slog.wtf(TAG, "Virtual device already has a virtual display with ID " + displayId);
                return;
            }
            mVirtualDisplays.put(displayId,
                    new VirtualDisplayWrapper(callback, displayId, gwpc, isTrustedDisplay));
        }
    }

    /**
     * This is callback invoked by VirtualDeviceManagerService when VirtualDisplay was released
     * by DisplayManager (most probably caused by someone calling VirtualDisplay.close()).
     * At this point, the display is already released, but we still need to clean up.
     *
     * Note that when the display is destroyed during VirtualDeviceImpl.close() call,
     * this callback won't be invoked because the display is removed from
     * VirtualDeviceManagerService before any resources are released.
     */
    void onVirtualDisplayRemoved(int displayId) {
        VirtualDisplayWrapper virtualDisplayWrapper;
        synchronized (mVirtualDeviceLock) {
            virtualDisplayWrapper = mVirtualDisplays.removeReturnOld(displayId);
        }

        if (virtualDisplayWrapper == null) {
            Slog.w(TAG, "Virtual device " + mDeviceId + " doesn't have a virtual display with ID "
                    + displayId);
            return;
        }

        final long ident = Binder.clearCallingIdentity();
        try {
            releaseOwnedVirtualDisplayResources(virtualDisplayWrapper);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private void checkVirtualInputDeviceDisplayIdAssociation(int displayId) {
        // The INJECT_EVENTS permission allows for injecting input to any window / display.
        if (mContext.checkCallingOrSelfPermission(android.Manifest.permission.INJECT_EVENTS)
                    != PackageManager.PERMISSION_GRANTED) {
            synchronized (mVirtualDeviceLock) {
                checkDisplayOwnedByVirtualDeviceLocked(displayId);
                VirtualDisplayWrapper wrapper = mVirtualDisplays.get(displayId);
                if (!wrapper.isTrusted()) {
                    throw new SecurityException(
                            "Cannot create input device associated with an untrusted display");
                }
            }
        }
    }

    @GuardedBy("mVirtualDeviceLock")
    private void checkDisplayOwnedByVirtualDeviceLocked(int displayId) {
        if (!mVirtualDisplays.contains(displayId)) {
            throw new SecurityException(
                    "Invalid displayId: Display " + displayId
                            + " is not associated with this virtual device");
        }
    }

    private void checkCallerIsDeviceOwner() {
        final int callingUid = Binder.getCallingUid();
        checkUidIsDeviceOwner(callingUid);
    }

    private void checkUidIsDeviceOwner(int uid) {
        if (uid != mOwnerUid && uid != Process.SYSTEM_UID) {
            throw new SecurityException(
                    "Caller is not the owner of this virtual device");
        }
    }

    void goToSleepInternal(@PowerManager.GoToSleepReason int reason) {
        final long now = SystemClock.uptimeMillis();
        IntArray displayIds = new IntArray();
        synchronized (mVirtualDeviceLock) {
            for (int i = 0; i < mVirtualDisplays.size(); i++) {
                VirtualDisplayWrapper wrapper = mVirtualDisplays.valueAt(i);
                if (!wrapper.isTrusted()) {
                    continue;
                }
                int displayId = mVirtualDisplays.keyAt(i);
                displayIds.add(displayId);
            }
        }
        for (int i = 0; i < displayIds.size(); ++i) {
            int displayId = displayIds.get(i);
            if (isVirtualDeviceDisplayGroup(displayId)) {
                mPowerManager.goToSleep(displayId, now, reason, /* flags= */ 0);
            }
        }
    }

    void wakeUpInternal(@PowerManager.WakeReason int reason, String details) {
        final long now = SystemClock.uptimeMillis();
        IntArray displayIds = new IntArray();
        synchronized (mVirtualDeviceLock) {
            for (int i = 0; i < mVirtualDisplays.size(); i++) {
                VirtualDisplayWrapper wrapper = mVirtualDisplays.valueAt(i);
                if (!wrapper.isTrusted()) {
                    continue;
                }
                int displayId = mVirtualDisplays.keyAt(i);
                displayIds.add(displayId);
            }
        }
        for (int i = 0; i < displayIds.size(); ++i) {
            int displayId = displayIds.get(i);
            if (isVirtualDeviceDisplayGroup(displayId)) {
                mPowerManager.wakeUp(now, reason, details, displayId);
            }
        }
    }

    /**
     * Returns whether the given display is in a display group associated with the virtual device.
     *
     * <p>This returns false for any mirror displays, as mirror displays created with VDM always
     * belong to the default display group (the API to mirror non-default display is hidden).</p>
     *
     * <p>Technically, we should check whether the display group is associated with this virtual
     * device instead of relying on the default display group. I.e. all displays that belong to that
     * group should be owned by this virtual device. However, this is a good enough heuristic for
     * now.</p>
     */
    private boolean isVirtualDeviceDisplayGroup(int displayId) {
        final DisplayInfo displayInfo = mDisplayManagerInternal.getDisplayInfo(displayId);
        return displayInfo != null && displayInfo.displayGroupId != Display.DEFAULT_DISPLAY_GROUP;
    }

    /**
     * Release resources tied to virtual display owned by this VirtualDevice instance.
     *
     * Note that this method won't release the virtual display itself.
     *
     * @param virtualDisplayWrapper - VirtualDisplayWrapper to release resources for.
     */
    private void releaseOwnedVirtualDisplayResources(VirtualDisplayWrapper virtualDisplayWrapper) {
        // Notify the clients that nothing is running on this display anymore.
        if (mActivityListenerAdapter != null) {
            mActivityListenerAdapter.onRunningAppsChanged(virtualDisplayWrapper.getDisplayId(),
                    new ArraySet<>());
        }
        // UiModeManagerService keeps all UI mode overrides in a map, so this call effectively
        // removes the entry for this display.
        mUiModeManagerInternal.setDisplayUiMode(
                virtualDisplayWrapper.getDisplayId(),
                Configuration.UI_MODE_TYPE_UNDEFINED | Configuration.UI_MODE_NIGHT_UNDEFINED);
    }

    int getOwnerUid() {
        return mOwnerUid;
    }

    String getOwnerPackageName() {
        return mOwnerPackageName;
    }

    long getDimDurationMillis() {
        return mParams.getDimDuration().toMillis();
    }

    long getScreenOffTimeoutMillis() {
        return mParams.getScreenOffTimeout().toMillis();
    }

    @Override  // Binder call
    public int[] getDisplayIds() {
        synchronized (mVirtualDeviceLock) {
            final int size = mVirtualDisplays.size();
            int[] displayIds = new int[size];
            for (int i = 0; i < size; i++) {
                displayIds[i] = mVirtualDisplays.keyAt(i);
            }
            return displayIds;
        }
    }

    @VisibleForTesting
    @Nullable
    GenericWindowPolicyController getDisplayWindowPolicyControllerForTest(int displayId) {
        VirtualDisplayWrapper virtualDisplayWrapper;
        synchronized (mVirtualDeviceLock) {
            virtualDisplayWrapper = mVirtualDisplays.get(displayId);
        }
        return virtualDisplayWrapper != null ? virtualDisplayWrapper.getWindowPolicyController()
                : null;
    }

    /**
     * Returns true if an app with the given {@code uid} is currently running on this virtual
     * device.
     */
    boolean isAppRunningOnVirtualDevice(int uid) {
        synchronized (mVirtualDeviceLock) {
            for (int i = 0; i < mVirtualDisplays.size(); i++) {
                if (mVirtualDisplays.valueAt(i).getWindowPolicyController().containsUid(uid)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Shows a toast on virtual displays owned by this device which have a given uid running.
     */
    void showToastWhereUidIsRunning(int uid, @StringRes int resId, @Toast.Duration int duration,
            Looper looper) {
        showToastWhereUidIsRunning(uid, mContext.getString(resId), duration, looper);
    }

    /**
     * Shows a toast on virtual displays owned by this device which have a given uid running.
     */
    void showToastWhereUidIsRunning(int uid, String text, @Toast.Duration int duration,
            Looper looper) {
        IntArray displayIdsForUid = getDisplayIdsWhereUidIsRunning(uid);
        for (int i = 0; i < displayIdsForUid.size(); i++) {
            showToastOnDisplay(displayIdsForUid.get(i), text, duration, looper);
        }
    }

    private void showToastOnDisplay(int displayId, String text, @Toast.Duration int duration,
            Looper looper) {
        Display display = mDisplayManager.getDisplay(displayId);
        if (display != null && display.isValid()) {
            Toast.makeText(mContext.createDisplayContext(display), looper, text, duration).show();
        }
    }

    private IntArray getDisplayIdsWhereUidIsRunning(int uid) {
        IntArray displayIdsForUid = new IntArray();
        synchronized (mVirtualDeviceLock) {
            for (int i = 0; i < mVirtualDisplays.size(); i++) {
                if (mVirtualDisplays.valueAt(i).getWindowPolicyController().containsUid(uid)) {
                    displayIdsForUid.add(mVirtualDisplays.keyAt(i));
                }
            }
        }
        return displayIdsForUid;
    }

    boolean isDisplayOwnedByVirtualDevice(int displayId) {
        synchronized (mVirtualDeviceLock) {
            return mVirtualDisplays.contains(displayId);
        }
    }

    boolean isInputDeviceOwnedByVirtualDevice(int inputDeviceId) {
        return mInputController.isInputDevicePresent(inputDeviceId);
    }

    void playSoundEffect(int effectType) {
        final int callingUid = Binder.getCallingUid();
        // Allow virtual device owner and apps running on the virtual device to play sound effects.
        if (!isAppRunningOnVirtualDevice(callingUid)) {
            checkUidIsDeviceOwner(callingUid);
        }
        if (mSoundEffectListener == null) {
            return;
        }
        try {
            mSoundEffectListener.onPlaySoundEffect(effectType);
        } catch (RemoteException exception) {
            Slog.w(TAG, "Unable to invoke sound effect listener", exception);
        }
    }

    void onAuthenticationPrompt(int displayId, String packageName) {
        try {
            mActivityListener.onAuthenticationPrompt(displayId, packageName);
        } catch (RemoteException e) {
            Slog.w(TAG, "Unable to invoke activity listener", e);
        }
        if (mDeviceProfile != VirtualDevice.DEVICE_PROFILE_COMPUTER_CONTROL) {
            showToastOnDisplay(displayId,
                    mContext.getString(
                            R.string.app_streaming_blocked_message_for_fingerprint_dialog),
                    Toast.LENGTH_LONG, Looper.getMainLooper());
        }
    }

    interface PendingTrampolineCallback {
        /**
         * Called when the callback should start waiting for the given pending trampoline.
         * Implementations should try to listen for activity starts associated with the given
         * {@code pendingTrampoline}, and launch the activity on the display with
         * {@link PendingTrampoline#mDisplayId}.
         */
        void startWaitingForPendingTrampoline(PendingTrampoline pendingTrampoline);

        /**
         * Called when the callback should stop waiting for the given pending trampoline. This can
         * happen, for example, when the pending intent failed to send.
         */
        void stopWaitingForPendingTrampoline(PendingTrampoline pendingTrampoline);
    }

    /**
     * A data class storing a pending trampoline this device is expecting.
     */
    static class PendingTrampoline {

        /**
         * The original pending intent sent, for which a trampoline activity launch is expected.
         */
        final PendingIntent mPendingIntent;

        /**
         * The result receiver associated with this pending call. {@link Activity#RESULT_OK} will
         * be sent to the receiver if the trampoline activity was captured successfully.
         * {@link Activity#RESULT_CANCELED} is sent otherwise.
         */
        final ResultReceiver mResultReceiver;

        /**
         * The display ID to send the captured trampoline activity launch to.
         */
        final int mDisplayId;

        private PendingTrampoline(PendingIntent pendingIntent, ResultReceiver resultReceiver,
                int displayId) {
            mPendingIntent = pendingIntent;
            mResultReceiver = resultReceiver;
            mDisplayId = displayId;
        }

        @Override
        public String toString() {
            return "PendingTrampoline{"
                    + "pendingIntent=" + mPendingIntent
                    + ", resultReceiver=" + mResultReceiver
                    + ", displayId=" + mDisplayId + "}";
        }
    }

    /** Data class wrapping resources tied to single virtual display. */
    private static final class VirtualDisplayWrapper {
        private final IVirtualDisplayCallback mToken;
        private final GenericWindowPolicyController mWindowPolicyController;
        private final boolean mIsTrusted;
        private final int mDisplayId;

        VirtualDisplayWrapper(@NonNull IVirtualDisplayCallback token, int displayId,
                @NonNull GenericWindowPolicyController windowPolicyController, boolean isTrusted) {
            mToken = Objects.requireNonNull(token);
            mWindowPolicyController = Objects.requireNonNull(windowPolicyController);
            mIsTrusted = isTrusted;
            mDisplayId = displayId;
        }

        GenericWindowPolicyController getWindowPolicyController() {
            return mWindowPolicyController;
        }

        boolean isTrusted() {
            return mIsTrusted;
        }

        IVirtualDisplayCallback getToken() {
            return mToken;
        }

        int getDisplayId() {
            return mDisplayId;
        }
    }

    private static boolean isVirtualCameraEnabled() {
        return nativeVirtualCameraServiceBuildFlagEnabled();
    }

    // Returns true if virtual_camera service is enabled in this build.
    @FastNative
    private static native boolean nativeVirtualCameraServiceBuildFlagEnabled();
}
