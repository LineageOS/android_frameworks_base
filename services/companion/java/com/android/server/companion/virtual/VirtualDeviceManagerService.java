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

package com.android.server.companion.virtual;

import static android.Manifest.permission.ACCESS_ALL_VIRTUAL_DEVICES;
import static android.Manifest.permission.CAMERA;
import static android.Manifest.permission.INTERACT_ACROSS_USERS;
import static android.Manifest.permission.INTERACT_ACROSS_USERS_FULL;
import static android.Manifest.permission.RECORD_AUDIO;
import static android.companion.virtual.VirtualDeviceParams.DEVICE_POLICY_DEFAULT;
import static android.companion.virtual.VirtualDeviceParams.DEVICE_POLICY_INVALID;
import static android.companion.virtual.VirtualDeviceParams.POLICY_TYPE_DEFAULT_DEVICE_CAMERA_ACCESS;
import static android.media.AudioManager.AUDIO_SESSION_ID_GENERATE;
import static android.os.IServiceManager.DUMP_FLAG_PRIORITY_NORMAL;

import static com.android.server.wm.ActivityInterceptorCallback.VIRTUAL_DEVICE_SERVICE_ORDERED_ID;

import android.Manifest;
import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresPermission;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.ActivityManagerInternal;
import android.app.ActivityOptions;
import android.app.AppOpsManagerInternal;
import android.app.IApplicationThread;
import android.app.compat.CompatChanges;
import android.app.role.RoleManager;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.CompanionDeviceManager;
import android.companion.virtual.IVirtualDevice;
import android.companion.virtual.IVirtualDeviceActivityListener;
import android.companion.virtual.IVirtualDeviceListener;
import android.companion.virtual.IVirtualDeviceManager;
import android.companion.virtual.IVirtualDeviceSoundEffectListener;
import android.companion.virtual.VirtualDevice;
import android.companion.virtual.VirtualDevice.DeviceProfile;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.VirtualDeviceParams;
import android.companion.virtual.computercontrol.ComputerControlNotificationParams;
import android.companion.virtual.computercontrol.ComputerControlSessionParams;
import android.companion.virtual.computercontrol.IAutomatedPackageListener;
import android.companion.virtual.computercontrol.IComputerControlConsentManager;
import android.companion.virtual.computercontrol.IComputerControlSessionCallback;
import android.companion.virtual.sensor.VirtualSensor;
import android.companion.virtualdevice.flags.Flags;
import android.companion.virtualnative.IVirtualDeviceManagerNative;
import android.compat.annotation.ChangeId;
import android.compat.annotation.EnabledAfter;
import android.content.AttributionSource;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.hardware.display.DisplayManagerInternal;
import android.hardware.display.IVirtualDisplayCallback;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.LocaleList;
import android.os.Looper;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.ParcelUuid;
import android.os.Process;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.UserHandle;
import android.permission.IPermissionManager;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.ExceptionUtils;
import android.util.IndentingPrintWriter;
import android.util.IntArray;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;
import android.view.Display;
import android.widget.Toast;
import android.window.DisplayWindowPolicyController;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.Initializer;
import com.android.internal.annotations.SystemServerLock;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.DumpUtils;
import com.android.internal.util.NamedLock;
import com.android.internal.widget.LockPatternUtils;
import com.android.modules.expresslog.Counter;
import com.android.server.LocalServices;
import com.android.server.LockGuard;
import com.android.server.SystemService;
import com.android.server.Watchdog;
import com.android.server.companion.virtual.VirtualDeviceImpl.PendingTrampoline;
import com.android.server.companion.virtual.computercontrol.AutomatedPackagesRepository;
import com.android.server.companion.virtual.computercontrol.ComputerControlSessionProcessor;
import com.android.server.companion.virtual.computercontrol.ComputerControlSessionRequest;
import com.android.server.pm.pkg.AndroidPackage;
import com.android.server.wm.ActivityInterceptorCallback;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@SuppressLint("LongLogTag")
public class VirtualDeviceManagerService extends SystemService implements Watchdog.Monitor {

    private static final String TAG = "VirtualDeviceManagerService";
    private static final String[] SYSTEM_AUDIO_ROLES = new String[] {
            "android.app.role.SYSTEM_SPEECH_RECOGNIZER",
            "android.app.role.SYSTEM_AMBIENT_AUDIO_INTELLIGENCE",
            "android.app.role.SYSTEM_AUDIO_INTELLIGENCE"
    };

    private static final String VIRTUAL_DEVICE_NATIVE_SERVICE = "virtualdevice_native";

    private static final List<String> VIRTUAL_DEVICE_COMPANION_DEVICE_PROFILES = Arrays.asList(
            AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION,
            AssociationRequest.DEVICE_PROFILE_APP_STREAMING,
            AssociationRequest.DEVICE_PROFILE_NEARBY_DEVICE_STREAMING,
            AssociationRequest.DEVICE_PROFILE_VIRTUAL_DEVICE);

    /** Enable default device camera access for apps running on virtual devices. */
    @ChangeId
    @EnabledAfter(targetSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    public static final long ENABLE_DEFAULT_DEVICE_CAMERA_ACCESS = 371173368L;

    /**
     * A virtual device association id corresponding to no CDM association.
     */
    static final int CDM_ASSOCIATION_ID_NONE = 0;

    /**
     * Global VDM lock.
     *
     * Never call outside this class while holding this lock. A number of other system services like
     * WindowManager, DisplayManager, etc. call into VDM to get device-specific information, while
     * holding their own global locks.
     *
     * Making a call to another service while holding this lock creates lock order inversion and
     * will potentially cause a deadlock.
     */
    @SystemServerLock(LockGuard.INDEX_VIRTUAL_DEVICE_MANAGER)
    private final Object mVirtualDeviceManagerLock = NamedLock.create("VirtualDeviceManager");

    @Nullable
    private ActivityTaskManagerInternal mActivityTaskManagerInternal;
    @Nullable
    private ActivityManagerInternal mActivityManagerInternal;
    @Nullable
    private AppOpsManagerInternal mAppOpsManagerInternal;
    private final VirtualDeviceManagerImpl mImpl;
    private final VirtualDeviceManagerNativeImpl mNativeImpl;
    private final VirtualDeviceManagerInternal mLocalService;
    private final ComputerControlPeripheralManagerInternal mComputerControlPeripheralService;
    private final VirtualDeviceLog mVirtualDeviceLog = new VirtualDeviceLog(getContext());
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final PendingTrampolineMap mPendingTrampolines = new PendingTrampolineMap(mHandler);
    private final ComputerControlSessionProcessor mComputerControlSessionProcessor;
    private final IComputerControlConsentManager mComputerControlConsentManager;
    private final AutomatedPackagesRepository mAutomatedPackagesRepository;

    private static final AtomicInteger sNextUniqueIndex = new AtomicInteger(
            Context.DEVICE_ID_DEFAULT + 1);

    @GuardedBy("mVirtualDeviceManagerLock")
    private ArrayMap<String, AssociationInfo> mActiveAssociations = new ArrayMap<>();

    private class StrongAuthTracker extends LockPatternUtils.StrongAuthTracker {
        final Set<Integer> mUsersInLockdown = new ArraySet<>();

        synchronized boolean isLockdownActive() {
            return !mUsersInLockdown.isEmpty();
        }

        StrongAuthTracker(Context context) {
            super(context);
        }

        @Override
        public synchronized void onStrongAuthRequiredChanged(int userId) {
            if ((getStrongAuthForUser(userId) & STRONG_AUTH_REQUIRED_AFTER_USER_LOCKDOWN) > 0) {
                if (mUsersInLockdown.add(userId) && mUsersInLockdown.size() == 1) {
                    onLockdownChanged(true);
                }
            } else if (mUsersInLockdown.remove(userId) && mUsersInLockdown.isEmpty()) {
                onLockdownChanged(false);
            }
        }
    }

    @Nullable
    private StrongAuthTracker mStrongAuthTracker;

    private final RemoteCallbackList<IVirtualDeviceListener> mVirtualDeviceListeners =
            new RemoteCallbackList<>();

    @GuardedBy("mVirtualDeviceManagerLock")
    private final ArrayList<VirtualDeviceManagerInternal.AppsOnVirtualDeviceListener>
            mAppsOnVirtualDeviceListeners = new ArrayList<>();
    @GuardedBy("mVirtualDeviceManagerLock")
    private final ArrayList<Consumer<String>> mPersistentDeviceIdRemovedListeners =
            new ArrayList<>();

    /**
     * Mapping from device IDs to virtual devices.
     */
    @GuardedBy("mVirtualDeviceManagerLock")
    private final SparseArray<VirtualDeviceImpl> mVirtualDevices = new SparseArray<>();

    /**
     * Mapping from UID to the set of AppOp codes currently restricted for it.
     */
    @GuardedBy("mVirtualDeviceManagerLock")
    private final SparseArray<IntArray> mRestrictedAppOpsByUid = new SparseArray<>();

    public VirtualDeviceManagerService(Context context) {
        super(context);
        mImpl = new VirtualDeviceManagerImpl();
        mNativeImpl = new VirtualDeviceManagerNativeImpl();
        mLocalService = new LocalService();
        mComputerControlPeripheralService = new ComputerControlPeripheralLocalService();
        mComputerControlSessionProcessor =
                new ComputerControlSessionProcessor(context, mLocalService,
                        (token, attributionSource, params) ->
                                new VirtualDeviceManager.VirtualDevice(context,
                                        mImpl.createLocalVirtualDevice(
                                                token, attributionSource, params,
                                                VirtualDevice.DEVICE_PROFILE_COMPUTER_CONTROL)));
        mComputerControlConsentManager = new ComputerControlConsentManagerImpl();
        mAutomatedPackagesRepository = new AutomatedPackagesRepository(mHandler,
                mComputerControlSessionProcessor::addSessionStateListener,
                mComputerControlSessionProcessor::addTargetPackagesListener,
                mComputerControlSessionProcessor::getPreviewIntent);
        Watchdog.getInstance().addMonitor(this);
    }

    private final ActivityInterceptorCallback mActivityInterceptorCallback =
            new ActivityInterceptorCallback() {

                @Nullable
                @Override
                public ActivityInterceptResult onInterceptActivityLaunch(@NonNull
                        ActivityInterceptorInfo info) {
                    Integer overrideDisplayId = getOverrideDisplayIdForPendingTrampoline(info);
                    if (overrideDisplayId == null) {
                        overrideDisplayId = getOverrideDisplayIdForCrossDisplayLaunches(info);
                    }

                    if (overrideDisplayId == null) {
                        return null;
                    }
                    ActivityOptions options = info.getCheckedOptions();
                    if (options == null) {
                        options = ActivityOptions.makeBasic();
                    }
                    return new ActivityInterceptResult(
                            info.getIntent(), options.setLaunchDisplayId(overrideDisplayId));
                }

                @Nullable
                private Integer getOverrideDisplayIdForPendingTrampoline(
                        ActivityInterceptorInfo info) {
                    if (info.getCallingPackage() == null) {
                        return null;
                    }
                    PendingTrampoline pt = mPendingTrampolines.remove(info.getCallingPackage());
                    if (pt == null) {
                        return null;
                    }
                    pt.mResultReceiver.send(VirtualDeviceManager.LAUNCH_SUCCESS, null);
                    return pt.mDisplayId;
                }

                @Nullable
                private Integer getOverrideDisplayIdForCrossDisplayLaunches(
                        ActivityInterceptorInfo info) {
                    final int sourceDisplayId = info.getSourceDisplayId();
                    if (mComputerControlSessionProcessor.isComputerControlDisplay(
                            sourceDisplayId)) {
                        // Prevent cross-display activity launches for computer control sessions.
                        // TODO: b/450304983 - Consider migrating this to a VirtualDevice policy.
                        return sourceDisplayId;
                    }
                    return null;
                }
            };

    @Override
    public void monitor() {
        synchronized (mVirtualDeviceManagerLock) { /* no-op */ }
        mComputerControlSessionProcessor.monitor();
        mAutomatedPackagesRepository.monitor();
        final ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
        for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
            virtualDevicesSnapshot.get(i).monitor();
        }
    }

    @Initializer
    @Override
    @RequiresPermission(Manifest.permission.MANAGE_COMPANION_DEVICES)
    public void onStart() {
        mComputerControlSessionProcessor.initialize();
        publishLocalService(
                ComputerControlPeripheralManagerInternal.class, mComputerControlPeripheralService);

        final Context context = getContext();
        final boolean isWatch =
                context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH);
        // No need for any of the below initializations on Wear, as VDM is used only
        // for syncing cross-device notifications for ComputerControl on Wear.
        if (isWatch) {
            return;
        }

        publishBinderService(Context.VIRTUAL_DEVICE_SERVICE, mImpl, /* allowIsolated= */ false,
                DUMP_FLAG_PRIORITY_NORMAL);
        publishBinderService(VIRTUAL_DEVICE_NATIVE_SERVICE, mNativeImpl);
        publishLocalService(VirtualDeviceManagerInternal.class, mLocalService);
        mActivityTaskManagerInternal = getLocalService(ActivityTaskManagerInternal.class);
        mActivityTaskManagerInternal.registerActivityStartInterceptor(
                VIRTUAL_DEVICE_SERVICE_ORDERED_ID,
                mActivityInterceptorCallback);
        mActivityManagerInternal = getLocalService(ActivityManagerInternal.class);

        CompanionDeviceManager cdm = context.getSystemService(CompanionDeviceManager.class);
        if (cdm != null) {
            onCdmAssociationsChanged(cdm.getAllAssociations(UserHandle.USER_ALL));
            // The associations received in the callback can provide a stale state so always get
            // the accurate list of associations from the single source of truth
            cdm.addOnAssociationsChangedListener(context.getMainExecutor(),
                    associations -> onCdmAssociationsChanged(
                            cdm.getAllAssociations(UserHandle.USER_ALL)), UserHandle.USER_ALL);
        } else {
            Slog.e(TAG, "Failed to find CompanionDeviceManager. No CDM association info "
                    + " will be available.");
        }

        mStrongAuthTracker = new StrongAuthTracker(context);
        new LockPatternUtils(context).registerStrongAuthTracker(mStrongAuthTracker);
    }

    @Override
    public void onUserStarting(@NonNull TargetUser user) {
        super.onUserStarting(user);
        ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
        for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
            VirtualDeviceImpl virtualDevice = virtualDevicesSnapshot.get(i);
            virtualDevice.onUserStarting(user.getUserIdentifier());
        }
    }

    @Override
    public void onUserSwitching(@Nullable TargetUser from, @NonNull TargetUser to) {
        mComputerControlSessionProcessor.onUserSwitchingTo(to);
    }

    // Called when the global lockdown state changes, i.e. lockdown is considered active if any user
    // is in lockdown mode, and inactive if no users are in lockdown mode.
    void onLockdownChanged(boolean lockdownActive) {
        ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
        for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
            virtualDevicesSnapshot.get(i).onLockdownChanged(lockdownActive);
        }
    }

    private void onCameraAccessBlocked(int appUid) {
        ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
        for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
            VirtualDeviceImpl virtualDevice = virtualDevicesSnapshot.get(i);
            virtualDevice.showToastWhereUidIsRunning(appUid,
                    getContext().getString(
                            R.string.vdm_camera_access_denied,
                            virtualDevice.getDisplayName()),
                    Toast.LENGTH_LONG, Looper.myLooper());
        }
    }

    @Nullable
    private CameraAccessController getCameraAccessController(UserHandle userHandle,
            VirtualDeviceParams params, String callingPackage) {
        if (CompatChanges.isChangeEnabled(ENABLE_DEFAULT_DEVICE_CAMERA_ACCESS, callingPackage,
                userHandle)
                && (params.getDevicePolicy(POLICY_TYPE_DEFAULT_DEVICE_CAMERA_ACCESS)
                    == DEVICE_POLICY_DEFAULT)) {
            return null;
        }
        int userId = userHandle.getIdentifier();
        ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
        for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
            final CameraAccessController cameraAccessController =
                    virtualDevicesSnapshot.get(i).getCameraAccessController();
            if (cameraAccessController != null
                    && cameraAccessController.getUserId() == userId) {
                return cameraAccessController;
            }
        }        Context userContext = getContext().createContextAsUser(userHandle, 0);
        return new CameraAccessController(userContext, mLocalService, this::onCameraAccessBlocked);
    }

    @VisibleForTesting
    VirtualDeviceManagerInternal getLocalServiceInstance() {
        return mLocalService;
    }

    @VisibleForTesting
    void onRunningAppsChanged(int deviceId, @NonNull String deviceOwnerPackageName,
            @NonNull ArraySet<Integer> runningUids,
            @NonNull ArraySet<Pair<Integer, String>> uidPackagePairs) {
        final List<VirtualDeviceManagerInternal.AppsOnVirtualDeviceListener> listeners;
        synchronized (mVirtualDeviceManagerLock) {
            listeners = List.copyOf(mAppsOnVirtualDeviceListeners);
        }
        mHandler.post(() -> {
            for (int i = 0; i < listeners.size(); ++i) {
                listeners.get(i).onAppsRunningOnVirtualDeviceChanged(deviceId, runningUids);
            }
        });

        if (mComputerControlSessionProcessor.isComputerControlSession(deviceId)) {
            mAutomatedPackagesRepository.update(deviceId, deviceOwnerPackageName, uidPackagePairs);
        }
    }

    @VisibleForTesting
    void onPersistentDeviceIdsRemoved(Set<String> removedPersistentDeviceIds) {
        final List<Consumer<String>> listeners;
        synchronized (mVirtualDeviceManagerLock) {
            listeners = List.copyOf(mPersistentDeviceIdRemovedListeners);
        }
        mHandler.post(() -> {
            for (String persistentDeviceId : removedPersistentDeviceIds) {
                for (int i = 0; i < listeners.size(); ++i) {
                    listeners.get(i).accept(persistentDeviceId);
                }
            }
        });
    }

    @VisibleForTesting
    void addVirtualDevice(VirtualDeviceImpl virtualDevice) {
        synchronized (mVirtualDeviceManagerLock) {
            mVirtualDevices.put(virtualDevice.getDeviceId(), virtualDevice);
        }
    }

    /**
     * Removes the virtual device and notifies all registered listeners about this.
     *
     * @param deviceId deviceId to be removed
     * @return {@code true} if the device was removed, {@code false} if the operation was a no-op
     */
    boolean removeVirtualDevice(int deviceId) {
        final VirtualDeviceImpl device;
        synchronized (mVirtualDeviceManagerLock) {
            device = mVirtualDevices.get(deviceId);
            if (device == null) {
                return false;
            }
            mVirtualDevices.remove(deviceId);
        }

        if (Flags.vdmAppOps()) {
            updateRestrictedAppOpsForUids(device.getRunningUids());
        }

        notifyListeners(virtualDeviceListener -> {
            try {
                virtualDeviceListener.onVirtualDeviceClosed(deviceId);
            } catch (RemoteException e) {
                Slog.i(TAG, "Failed to invoke onVirtualDeviceClosed listener: "
                        + e.getMessage());
            }
        }, device);

        return true;
    }

    /**
     * Lazily retrieves the AppOpsManagerInternal service.
     * This lazy initialization is necessary for tests where the AppOpsManagerInternal might not
     * be readily available or mocked at the time of the service's onStart() method.
     */
    private AppOpsManagerInternal getAppOpsManagerInternal() {
        if (mAppOpsManagerInternal == null) {
            mAppOpsManagerInternal = getLocalService(AppOpsManagerInternal.class);
        }
        return mAppOpsManagerInternal;
    }

    /**
     * Updates the local record of restricted app ops for the specified UIDs and notifies
     * the AppOpsManager if any changes in the restricted ops state are detected.
     *
     * @param uids The set of UIDs whose restricted app ops should be re-evaluated.
     */
    void updateRestrictedAppOpsForUids(ArraySet<Integer> uids) {
        if (!Flags.vdmAppOps()) {
            return;
        }
        AppOpsManagerInternal appOpsManagerInternal = getAppOpsManagerInternal();
        if (appOpsManagerInternal == null) {
            return;
        }
        ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
        for (int i = 0; i < uids.size(); i++) {
            int uid = uids.valueAt(i);
            IntArray restrictedOps = getRestrictedAppOpsForUid(uid,
                    virtualDevicesSnapshot);
            final IntArray oldRestrictedOps;
            synchronized (mVirtualDeviceManagerLock) {
                oldRestrictedOps = mRestrictedAppOpsByUid.get(uid);
                if (restrictedOps.size() == 0) {
                    mRestrictedAppOpsByUid.remove(uid);
                } else {
                    mRestrictedAppOpsByUid.put(uid, restrictedOps);
                }
            }
            int[] changedOps = computeSymmetricDifference(oldRestrictedOps, restrictedOps);
            if (changedOps.length > 0) {
                final long token = Binder.clearCallingIdentity();
                try {
                    appOpsManagerInternal.notifyAppOpsChangedForUid(changedOps, uid);
                } finally {
                    Binder.restoreCallingIdentity(token);
                }
            }
        }
    }

    /**
     * Iterates through active virtual devices to aggregate the complete set of restricted
     * app operations that apply to a specific application UID.
     *
     * @param uid The UID of the application to check.
     * @param virtualDevicesSnapshot A snapshot list of active virtual devices.
     * @return An IntArray of app op codes that are restricted for the given UID.
     */
    private IntArray getRestrictedAppOpsForUid(
            int uid, List<VirtualDeviceImpl> virtualDevicesSnapshot) {
        IntArray restrictedOps = new IntArray();
        for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
            VirtualDeviceImpl vd = virtualDevicesSnapshot.get(i);
            if (vd.isAppRunningOnVirtualDevice(uid)) {
                IntArray vdOps = vd.getRestrictedAppOps();
                for (int j = 0; j < vdOps.size(); j++) {
                    int op = vdOps.get(j);
                    if (!restrictedOps.contains(op)) {
                        restrictedOps.add(op);
                    }
                }
            }
        }
        return restrictedOps;
    }

    /**
     * Computes the symmetric difference between two arrays without modifying the originals.
     *
     * Calculates the set of items that exist in one of the arrays, but not both.
     *
     * @param arrayA The first array of elements (can be null).
     * @param arrayB The second array of elements (can be empty, but assumes non-null).
     * @return A new int[] representing the symmetric difference of the two arrays.
     */
    private int[] computeSymmetricDifference(IntArray arrayA, IntArray arrayB) {
        IntArray changed = new IntArray();
        if (arrayB != null) {
            for (int i = 0; i < arrayB.size(); i++) {
                changed.add(arrayB.get(i));
            }
        }
        if (arrayA != null) {
            for (int i = 0; i < arrayA.size(); i++) {
                int a = arrayA.get(i);
                int index = changed.indexOf(a);
                if (index >= 0) {
                    changed.remove(index);
                } else {
                    changed.add(a);
                }
            }
        }
        return changed.toArray();
    }

    void onCdmAssociationsChanged(List<AssociationInfo> associations) {
        ArrayMap<String, AssociationInfo> vdmAssociations = new ArrayMap<>();
        for (int i = 0; i < associations.size(); ++i) {
            AssociationInfo association = associations.get(i);
            if (VIRTUAL_DEVICE_COMPANION_DEVICE_PROFILES.contains(association.getDeviceProfile())
                    && !association.isRevoked()) {
                String persistentId =
                        VirtualDeviceImpl.createPersistentDeviceId(association.getId());
                vdmAssociations.put(persistentId, association);
            }
        }
        Set<VirtualDeviceImpl> virtualDevicesToRemove = new HashSet<>();
        Set<String> removedPersistentDeviceIds;
        synchronized (mVirtualDeviceManagerLock) {
            removedPersistentDeviceIds = new ArraySet<>(mActiveAssociations.keySet());
            removedPersistentDeviceIds.removeAll(vdmAssociations.keySet());
            mActiveAssociations = vdmAssociations;

            for (int i = 0; i < mVirtualDevices.size(); i++) {
                VirtualDeviceImpl virtualDevice = mVirtualDevices.valueAt(i);
                if (removedPersistentDeviceIds.contains(virtualDevice.getPersistentDeviceId())) {
                    virtualDevicesToRemove.add(virtualDevice);
                }
            }
        }

        for (VirtualDeviceImpl virtualDevice : virtualDevicesToRemove) {
            Slog.d(TAG, "onCdmAssociationsChanged, removing virtual device with deviceId: "
                    + virtualDevice.getDeviceId());
            virtualDevice.close();
        }

        if (!removedPersistentDeviceIds.isEmpty()) {
            onPersistentDeviceIdsRemoved(removedPersistentDeviceIds);
        }
    }

    private ArrayList<VirtualDeviceImpl> getVirtualDevicesSnapshot() {
        synchronized (mVirtualDeviceManagerLock) {
            ArrayList<VirtualDeviceImpl> virtualDevices = new ArrayList<>(mVirtualDevices.size());
            for (int i = 0; i < mVirtualDevices.size(); i++) {
                virtualDevices.add(mVirtualDevices.valueAt(i));
            }
            return virtualDevices;
        }
    }

    VirtualDeviceImpl getVirtualDeviceForId(int deviceId) {
        synchronized (mVirtualDeviceManagerLock) {
            return mVirtualDevices.get(deviceId);
        }
    }

    IVirtualDevice createShellVirtualDevice(
            IBinder token, AttributionSource attributionSource, VirtualDeviceParams params) {
        return mImpl.createLocalVirtualDevice(
                token, attributionSource, params, VirtualDevice.DEVICE_PROFILE_SHELL);
    }

    @Nullable
    private String getDeviceOwnerForDisplayId(int displayId) {
        if (displayId == Display.INVALID_DISPLAY || displayId == Display.DEFAULT_DISPLAY) {
            return null;
        }
        ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
        for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
            VirtualDeviceImpl virtualDevice = virtualDevicesSnapshot.get(i);
            if (virtualDevice.isDisplayOwnedByVirtualDevice(displayId)) {
                return virtualDevice.getOwnerPackageName();
            }
        }
        return null;
    }

    @Nullable
    private VirtualDeviceImpl getVirtualDeviceForDisplayId(int displayId) {
        if (displayId == Display.INVALID_DISPLAY || displayId == Display.DEFAULT_DISPLAY) {
            return null;
        }
        ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
        for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
            VirtualDeviceImpl virtualDevice = virtualDevicesSnapshot.get(i);
            if (virtualDevice.isDisplayOwnedByVirtualDevice(displayId)) {
                return virtualDevice;
            }
        }
        return null;
    }

    private void notifyListeners(@NonNull Consumer<IVirtualDeviceListener> consumer,
            @NonNull VirtualDeviceImpl device) {
        mHandler.post(
                () -> {
                    int i = mVirtualDeviceListeners.beginBroadcast();
                    try {
                        while (i > 0) {
                            i--;
                            final int listenerUid =
                                    (Integer) mVirtualDeviceListeners.getBroadcastCookie(i);
                            if (!isDeviceVisibleToUid(device, listenerUid)) {
                                continue;
                            }
                            consumer.accept(mVirtualDeviceListeners.getBroadcastItem(i));
                        }
                    } finally {
                        mVirtualDeviceListeners.finishBroadcast();
                    }
                });
    }

    // TODO(b/442624418): Replace this explicit role holder check with a new role permission.
    @SuppressLint("AndroidFrameworkRequiresPermission")
    private void checkCallerIsRecentsOrHomeRoleHolder() {
        final int callingUid = Binder.getCallingUid();
        final UserHandle userHandle = UserHandle.getUserHandleForUid(callingUid);
        if (isCallerRecents(callingUid)) {
            return;
        }
        final long token = Binder.clearCallingIdentity();
        try {
            final RoleManager roleManager = getContext().getSystemService(RoleManager.class);
            if (roleManager == null) {
                throw new SecurityException("RoleManager is unavailable");
            }
            final List<String> homePackages = roleManager.getRoleHoldersAsUser(
                    RoleManager.ROLE_HOME, userHandle);
            final String[] callerPackages =
                    getContext().getPackageManager().getPackagesForUid(callingUid);
            if (callerPackages != null) {
                for (int i = 0; i < callerPackages.length; i++) {
                    if (homePackages.contains(callerPackages[i])) {
                        return;
                    }
                }
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        throw new SecurityException("Caller is neither recents, nor a HOME role holder for user "
                + userHandle.getIdentifier());
    }

    private boolean isCallerRecents(int callingUid) {
        if (mActivityTaskManagerInternal == null) {
            mActivityTaskManagerInternal =
                    LocalServices.getService(ActivityTaskManagerInternal.class);
        }
        return mActivityTaskManagerInternal.isCallerRecents(callingUid);
    }

    private boolean isDeviceVisibleToUid(@Nullable VirtualDeviceImpl device, int uid) {
        if (device == null) {
            return false;
        }
        if (!Flags.normalizeComputerControl()) {
            return true;
        }
        if (device.getDeviceProfile() != VirtualDevice.DEVICE_PROFILE_COMPUTER_CONTROL) {
            return true;
        }
        if (getContext().checkPermission(ACCESS_ALL_VIRTUAL_DEVICES, -1, uid)
                == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        if (isCallerRecents(uid)) {
            return true;
        }
        return false;
    }

    private boolean callerHasCrossUserPermission() {
        int uid = Binder.getCallingUid();
        return getContext().checkPermission(INTERACT_ACROSS_USERS, -1, uid)
                        == PackageManager.PERMISSION_GRANTED
                || getContext().checkPermission(INTERACT_ACROSS_USERS_FULL, -1, uid)
                        == PackageManager.PERMISSION_GRANTED;
    }

    class VirtualDeviceManagerImpl extends IVirtualDeviceManager.Stub {

        private final VirtualDeviceImpl.PendingTrampolineCallback mPendingTrampolineCallback =
                new VirtualDeviceImpl.PendingTrampolineCallback() {
                    @Override
                    public void startWaitingForPendingTrampoline(
                            PendingTrampoline pendingTrampoline) {
                        PendingTrampoline existing = mPendingTrampolines.put(
                                pendingTrampoline.mPendingIntent.getCreatorPackage(),
                                pendingTrampoline);
                        if (existing != null) {
                            existing.mResultReceiver.send(
                                    VirtualDeviceManager.LAUNCH_FAILURE_NO_ACTIVITY, null);
                        }
                    }

                    @Override
                    public void stopWaitingForPendingTrampoline(
                            PendingTrampoline pendingTrampoline) {
                        mPendingTrampolines.remove(
                                pendingTrampoline.mPendingIntent.getCreatorPackage(),
                                pendingTrampoline);
                    }
                };

        @PermissionManuallyEnforced
        @Override // Binder call
        public void requestComputerControlSession(
                @NonNull IApplicationThread appThread,
                @NonNull AttributionSource attributionSource,
                @NonNull ComputerControlSessionParams params,
                @NonNull IComputerControlSessionCallback callback) {
            if (!android.companion.virtualdevice.flags.Flags.computerControlAccess()) {
                throw new IllegalStateException(
                        "Cannot create ComputerControlSession - flag disabled");
            }
            Objects.requireNonNull(appThread);
            Objects.requireNonNull(attributionSource);
            Objects.requireNonNull(params);
            Objects.requireNonNull(callback);

            mComputerControlSessionProcessor.processNewSessionRequest(
                    ComputerControlSessionRequest.create(
                            getContext(), appThread, attributionSource, params, callback));
        }

        @Override // Binder call
        public IComputerControlConsentManager getComputerControlConsentManager() {
            return mComputerControlConsentManager;
        }

        @EnforcePermission(Manifest.permission.CREATE_VIRTUAL_DEVICE)
        @Override // Binder call
        public IVirtualDevice createVirtualDevice(
                IBinder token,
                AttributionSource attributionSource,
                int associationId,
                @NonNull VirtualDeviceParams params,
                @NonNull IVirtualDeviceActivityListener activityListener,
                @NonNull IVirtualDeviceSoundEffectListener soundEffectListener) {
            createVirtualDevice_enforcePermission();
            Objects.requireNonNull(activityListener);
            Objects.requireNonNull(soundEffectListener);
            final String packageName = attributionSource.getPackageName();
            AssociationInfo associationInfo = getAssociationInfo(packageName, associationId);
            if (associationInfo == null) {
                throw new IllegalArgumentException("No association with ID " + associationId);
            } else if (!VIRTUAL_DEVICE_COMPANION_DEVICE_PROFILES.contains(
                    associationInfo.getDeviceProfile())) {
                throw new IllegalArgumentException("Unsupported CDM Association device profile "
                        + associationInfo.getDeviceProfile() + " for virtual device creation.");
            } else {
                synchronized (mVirtualDeviceManagerLock) {
                    mActiveAssociations.put(
                            VirtualDeviceImpl.createPersistentDeviceId(associationInfo.getId()),
                            associationInfo);
                }
            }
            return createVirtualDevice(token, attributionSource, associationInfo, params,
                    activityListener, soundEffectListener, getDeviceProfile(associationInfo));
        }

        private IVirtualDevice createLocalVirtualDevice(
                IBinder token,
                AttributionSource attributionSource,
                @NonNull VirtualDeviceParams params,
                @DeviceProfile int deviceProfile) {
            IVirtualDeviceActivityListener stubActivityListener =
                    new IVirtualDeviceActivityListener.Default();
            return createVirtualDevice(token, attributionSource, /* associationInfo= */ null,
                    params, /* activityListener= */ stubActivityListener,
                    /* soundEffectListener= */ null, deviceProfile);
        }

        private IVirtualDevice createVirtualDevice(
                IBinder token,
                @NonNull AttributionSource attributionSource,
                @Nullable AssociationInfo associationInfo,
                @NonNull VirtualDeviceParams params,
                @NonNull IVirtualDeviceActivityListener activityListener,
                @Nullable IVirtualDeviceSoundEffectListener soundEffectListener,
                @DeviceProfile int deviceProfile) {
            attributionSource.enforceCallingUid();
            final String packageName = attributionSource.getPackageName();
            PermissionUtils.validateCallingPackageName(getContext(), packageName);

            Objects.requireNonNull(params);
            if (deviceProfile == VirtualDevice.DEVICE_PROFILE_UNKNOWN) {
                throw new IllegalArgumentException("Device profile must be specified");
            }

            final UserHandle userHandle = getCallingUserHandle();
            final CameraAccessController cameraAccessController =
                    getCameraAccessController(userHandle, params,
                            attributionSource.getPackageName());
            final int deviceId = sNextUniqueIndex.getAndIncrement();
            VirtualDeviceImpl virtualDevice = new VirtualDeviceImpl(getContext(), associationInfo,
                    VirtualDeviceManagerService.this, mVirtualDeviceLog, token, attributionSource,
                    deviceId, deviceProfile, cameraAccessController, mPendingTrampolineCallback,
                    activityListener,
                    soundEffectListener, params);
            Counter.logIncrement("virtual_devices.value_virtual_devices_created_count");

            synchronized (mVirtualDeviceManagerLock) {
                mVirtualDevices.put(deviceId, virtualDevice);
            }

            // Seed the per-device lockdown cache from current global state. Must run
            // AFTER mVirtualDevices.put() so a concurrent onStrongAuthRequiredChanged()
            // edge cannot fall between the snapshot and the insertion.
            if (mStrongAuthTracker != null && mStrongAuthTracker.isLockdownActive()) {
                virtualDevice.onLockdownChanged(true);
            }

            if (Flags.virtualDeviceOwnerSelfPermissions()) {
                grantSelfPermissions(virtualDevice.getPersistentDeviceId(), userHandle,
                        packageName, params, deviceId);
            }

            if (Flags.vdmPropagateDeviceIdToAttributionContext()) {
                grantRolesDeviceAwareAudioPermissions(virtualDevice.getPersistentDeviceId(),
                        userHandle, params, deviceId);
            }

            if (Flags.viewconfigurationApis()) {
                virtualDevice.applyViewConfigurationParams(params.getViewConfigurationParams());
            }

            notifyListeners(virtualDeviceListener -> {
                try {
                    virtualDeviceListener.onVirtualDeviceCreated(deviceId);
                } catch (RemoteException e) {
                    Slog.i(TAG, "Failed to invoke onVirtualDeviceCreated listener: "
                            + e.getMessage());
                }
            }, virtualDevice);

            Counter.logIncrementWithUid(
                    "virtual_devices.value_virtual_devices_created_with_uid_count",
                    attributionSource.getUid());
            return virtualDevice;
        }

        private void grantSelfPermissions(@Nullable String persistentDeviceId,
                UserHandle userHandle, String packageName, VirtualDeviceParams params,
                int deviceId) {
            if (persistentDeviceId == null) {
                Slog.w(TAG, "Virtual device has no persistent device ID, "
                        + "skipping self-permission grant");
                return;
            }
            final int userId = userHandle.getIdentifier();
            final PackageManagerInternal pmi = LocalServices.getService(
                    PackageManagerInternal.class);
            final AndroidPackage pkg = pmi != null ? pmi.getPackage(packageName) : null;

            if (pkg == null) {
                return;
            }
            final Set<String> requestedPermissions = pkg.getRequestedPermissions();
            final IPermissionManager permissionManager = IPermissionManager.Stub
                    .asInterface(ServiceManager.getService("permissionmgr"));

            if (permissionManager == null) {
                Slog.w(TAG, "Failed to get PermissionManager, skipping self-permission grant");
                return;
            }
            final long identity = Binder.clearCallingIdentity();
            try {
                if (params.getDevicePolicy(VirtualDeviceParams.POLICY_TYPE_CAMERA)
                        == VirtualDeviceParams.DEVICE_POLICY_CUSTOM
                        && requestedPermissions.contains(CAMERA)) {
                    try {
                        permissionManager.grantRuntimePermission(packageName,
                                CAMERA, persistentDeviceId, userId);
                    } catch (Exception e) {
                        Slog.e(TAG, "Failed to grant CAMERA permission to "
                                + packageName
                                + " for virtual device " + deviceId, e);
                    }
                }
                if (params.getDevicePolicy(VirtualDeviceParams.POLICY_TYPE_AUDIO)
                        == VirtualDeviceParams.DEVICE_POLICY_CUSTOM
                        && requestedPermissions.contains(RECORD_AUDIO)) {
                    try {
                        permissionManager.grantRuntimePermission(packageName,
                                RECORD_AUDIO, persistentDeviceId, userId);
                    } catch (Exception e) {
                        Slog.e(TAG, "Failed to grant RECORD_AUDIO permission to "
                                + packageName
                                + " for virtual device " + deviceId, e);
                    }
                }
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        private void grantRolesDeviceAwareAudioPermissions(
                @Nullable String persistentDeviceId, UserHandle userHandle,
                @NonNull VirtualDeviceParams params, int deviceId) {
            if (persistentDeviceId == null) {
                Slog.w(TAG, "Virtual device has no persistent device ID, "
                        + "skipping device aware audio permissions grant for roles");
                return;
            }
            if (params.getDevicePolicy(VirtualDeviceParams.POLICY_TYPE_AUDIO)
                    != VirtualDeviceParams.DEVICE_POLICY_CUSTOM) {
                return;
            }
            final long identity = Binder.clearCallingIdentity();
            try {
                final RoleManager roleManager = getContext().getSystemService(RoleManager.class);
                if (roleManager == null) {
                    Slog.w(TAG, "Failed to get RoleManager, "
                            + "skipping device aware audio permissions grant for roles");
                    return;
                }

                final Set<String> audioRoleHolders = new ArraySet<>();
                for (String role : SYSTEM_AUDIO_ROLES) {
                    if (roleManager.isRoleAvailable(role)) {
                        audioRoleHolders.addAll(roleManager.getRoleHoldersAsUser(role, userHandle));
                    }
                }

                if (audioRoleHolders.isEmpty()) {
                    return;
                }

                final IPermissionManager permissionManager = IPermissionManager.Stub
                        .asInterface(ServiceManager.getService("permissionmgr"));
                if (permissionManager == null) {
                    Slog.w(TAG, "Failed to get PermissionManager, "
                            + "skipping device aware audio permissions grant for roles");
                    return;
                }

                final int userId = userHandle.getIdentifier();
                final Context userContext = getContext().createContextAsUser(userHandle, 0);
                final PackageManager pm = userContext.getPackageManager();
                for (String roleHolder : audioRoleHolders) {
                    if (pm.checkPermission(RECORD_AUDIO, roleHolder)
                            == PackageManager.PERMISSION_GRANTED) {
                        Slog.i(TAG, "System package " + roleHolder
                                + " has RECORD_AUDIO from role; granting on virtual device "
                                + deviceId);
                        try {
                            permissionManager.grantRuntimePermission(roleHolder,
                                    RECORD_AUDIO, persistentDeviceId, userId);
                        } catch (Exception e) {
                            Slog.e(TAG, "Failed to grant RECORD_AUDIO permission to "
                                    + roleHolder + " for virtual device " + deviceId, e);
                        }
                    }
                }
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override // Binder call
        public List<VirtualDevice> getVirtualDevices() {
            final List<VirtualDevice> virtualDevices = new ArrayList<>();
            final ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
            final int callingUid = Binder.getCallingUid();
            for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
                VirtualDeviceImpl device = virtualDevicesSnapshot.get(i);
                if (!isDeviceVisibleToUid(device, callingUid)) {
                    continue;
                }
                virtualDevices.add(device.getPublicVirtualDeviceObject());
            }
            return virtualDevices;
        }

        @Override // Binder call
        @Nullable
        public VirtualDevice getVirtualDevice(int deviceId) {
            final VirtualDeviceImpl device = getVirtualDeviceForId(deviceId);
            if (!isDeviceVisibleToUid(device, Binder.getCallingUid())) {
                return null;
            }
            return device == null ? null : device.getPublicVirtualDeviceObject();
        }

        @Override // Binder call
        public void registerVirtualDeviceListener(IVirtualDeviceListener listener) {
            mVirtualDeviceListeners.register(listener, Binder.getCallingUid());
        }

        @Override // Binder call
        public void unregisterVirtualDeviceListener(IVirtualDeviceListener listener) {
            mVirtualDeviceListeners.unregister(listener);
        }

        @Override // Binder call
        public void registerAutomatedPackageListener(IAutomatedPackageListener listener) {
            checkCallerIsRecentsOrHomeRoleHolder();
            mAutomatedPackagesRepository.registerAutomatedPackageListener(listener);
        }

        @Override // Binder call
        public void unregisterAutomatedPackageListener(IAutomatedPackageListener listener) {
            checkCallerIsRecentsOrHomeRoleHolder();
            mAutomatedPackagesRepository.unregisterAutomatedPackageListener(listener);
        }

        @Override // Binder call
        public boolean validateAutomatedAppLaunchWarningIntent(@NonNull Intent intent) {
            return mAutomatedPackagesRepository.validateAutomatedAppLaunchWarningIntent(intent);
        }

        @Override // Binder call
        public boolean isComputerControlAvailable(@NonNull AttributionSource attributionSource) {
            return mComputerControlSessionProcessor.isComputerControlAvailable(attributionSource);
        }

        @Override // Binder call
        @VirtualDeviceParams.DevicePolicy
        public int getDevicePolicy(int deviceId, @VirtualDeviceParams.PolicyType int policyType) {
            if (deviceId == Context.DEVICE_ID_DEFAULT) {
                return DEVICE_POLICY_DEFAULT;
            }
            VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            if (virtualDevice == null) {
                return DEVICE_POLICY_INVALID;
            }
            // TODO(b/514684555): Filter out the hidden devices from this API. Currently the
            // hidden devices use a custom audio policy.
            return virtualDevice.getDevicePolicy(policyType);
        }

        @Override // Binder call
        public int getDeviceIdForDisplayId(int displayId) {
            final VirtualDeviceImpl virtualDevice = getVirtualDeviceForDisplayId(displayId);
            if (!isDeviceVisibleToUid(virtualDevice, Binder.getCallingUid())) {
                return Context.DEVICE_ID_DEFAULT;
            }
            return virtualDevice == null ? Context.DEVICE_ID_DEFAULT : virtualDevice.getDeviceId();
        }

        @Override // Binder call
        public int getContextDeviceIdForDisplayId(int displayId) {
            if (Flags.computerControlDefaultDeviceId()
                    && mComputerControlSessionProcessor.isComputerControlDisplay(displayId)) {
                return Context.DEVICE_ID_DEFAULT;
            }
            return getDeviceIdForDisplayId(displayId);
        }

        @Override // Binder call
        public @Nullable CharSequence getDisplayNameForPersistentDeviceId(
                @NonNull String persistentDeviceId) {
            final AssociationInfo associationInfo;
            synchronized (mVirtualDeviceManagerLock) {
                associationInfo = mActiveAssociations.get(persistentDeviceId);
            }
            if (associationInfo == null) {
                return null;
            }
            if (associationInfo.getUserId() == UserHandle.getUserId(Binder.getCallingUid())
                    || callerHasCrossUserPermission()) {
                return associationInfo.getDisplayName();
            }
            return null;
        }

        @Override // Binder call
        public @NonNull List<String> getAllPersistentDeviceIds() {
            if (callerHasCrossUserPermission()) {
                synchronized (mVirtualDeviceManagerLock) {
                    return new ArrayList<>(mActiveAssociations.keySet());
                }
            }
            List<String> result = new ArrayList<>();
            int userId = UserHandle.getUserId(Binder.getCallingUid());
            synchronized (mVirtualDeviceManagerLock) {
                for (int i = 0; i < mActiveAssociations.size(); ++i) {
                    if (userId == mActiveAssociations.valueAt(i).getUserId()) {
                        result.add(mActiveAssociations.keyAt(i));
                    }
                }
            }
            return result;
        }

        @Override // Binder call
        public boolean isValidVirtualDeviceId(int deviceId) {
            return isDeviceVisibleToUid(getVirtualDeviceForId(deviceId), Binder.getCallingUid());
        }

        @Override // Binder call
        public int getAudioPlaybackSessionId(int deviceId) {
            final VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            // TODO(b/514684555): Filter out the hidden devices from the audio API
            return virtualDevice != null
                    ? virtualDevice.getAudioPlaybackSessionId() : AUDIO_SESSION_ID_GENERATE;
        }

        @Override // Binder call
        public int getAudioRecordingSessionId(int deviceId) {
            final VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            // TODO(b/514684555): Filter out the hidden devices from the audio API
            return virtualDevice != null
                    ? virtualDevice.getAudioRecordingSessionId() : AUDIO_SESSION_ID_GENERATE;
        }

        @Override // Binder call
        public void playSoundEffect(int deviceId, int effectType) {
            final VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            // TODO(b/514684555): Filter out the hidden devices from the audio API
            if (virtualDevice != null) {
                virtualDevice.playSoundEffect(effectType);
            }
        }

        @Override // Binder call
        @Nullable
        public IBinder getAudioFocusEnvironment(int deviceId) {
            final VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            // TODO(b/514684555): Filter out the hidden devices from the audio API
            return virtualDevice != null ? virtualDevice.getAudioFocusEnvironment() : null;
        }

        @Override // Binder call
        public boolean isVirtualDeviceOwnedMirrorDisplay(int displayId) {
            final VirtualDeviceImpl virtualDevice = getVirtualDeviceForDisplayId(displayId);
            if (!isDeviceVisibleToUid(virtualDevice, Binder.getCallingUid())) {
                return false;
            }
            DisplayManagerInternal displayManager = LocalServices.getService(
                    DisplayManagerInternal.class);
            return displayManager.getDisplayIdToMirror(displayId) != Display.INVALID_DISPLAY;
        }

        @Override // Binder call
        @EnforcePermission(Manifest.permission.MANAGE_COMPUTER_CONTROL_CONSENT)
        public boolean isPackageApprovedToRunComputerControlAutomation(@NonNull String packageName,
                int userId) {
            isPackageApprovedToRunComputerControlAutomation_enforcePermission();
            // TODO(b/483624078): Consider exposing this API without permission. Currently
            //  unblocking per-app consent UX by guarding with the signature permission
            Objects.requireNonNull(packageName);
            return mComputerControlSessionProcessor.isPackageApprovedToRunAutomation(
                    packageName, userId);
        }

        @Override // Binder call
        @PermissionManuallyEnforced
        public boolean isPackageTargetableForComputerControlAutomation(
                @NonNull String targetPackageName, int userId,
                @NonNull AttributionSource attributionSource) {
            Objects.requireNonNull(targetPackageName);
            attributionSource.enforceCallingUid();
            final String callingPackage = attributionSource.getPackageName();
            Objects.requireNonNull(callingPackage);
            PermissionUtils.validateCallingPackageName(getContext(), callingPackage);
            return mComputerControlSessionProcessor.isPackageTargetableForAutomation(
                    targetPackageName, userId, Binder.getCallingUid(), callingPackage);
        }

        @Override // Binder call
        @EnforcePermission(Manifest.permission.POST_NOTIFICATIONS)
        public void setComputerControlPeripheralNotification(@NonNull ParcelUuid token,
                @NonNull ComputerControlNotificationParams params,
                @NonNull AttributionSource attributionSource,
                @NonNull IBinder clientToken) {
            setComputerControlPeripheralNotification_enforcePermission();
            attributionSource.enforceCallingUid();
            PermissionUtils.validateCallingPackageName(getContext(),
                    attributionSource.getPackageName());
            mComputerControlSessionProcessor.setComputerControlPeripheralNotification(
                    token.getUuid(), params, attributionSource, clientToken);
        }

        @Nullable
        private AssociationInfo getAssociationInfo(String packageName, int associationId) {
            final UserHandle userHandle = getCallingUserHandle();
            final CompanionDeviceManager cdm =
                    getContext().createContextAsUser(userHandle, 0)
                            .getSystemService(CompanionDeviceManager.class);
            List<AssociationInfo> associations;
            final long identity = Binder.clearCallingIdentity();
            try {
                associations = cdm.getAllAssociations();
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
            final int callingUserId = userHandle.getIdentifier();
            if (associations != null) {
                final int associationSize = associations.size();
                for (int i = 0; i < associationSize; i++) {
                    AssociationInfo associationInfo = associations.get(i);
                    if (associationInfo.belongsToPackage(callingUserId, packageName)
                            && associationId == associationInfo.getId()) {
                        return associationInfo;
                    }
                }
            } else {
                Slog.w(TAG, "No associations for user " + callingUserId);
            }
            return null;
        }

        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            try {
                return super.onTransact(code, data, reply, flags);
            } catch (Throwable e) {
                Slog.e(TAG, "Error during IPC", e);
                throw ExceptionUtils.propagate(e, RemoteException.class);
            }
        }

        @Override
        public int handleShellCommand(@NonNull ParcelFileDescriptor in,
                @NonNull ParcelFileDescriptor out,
                @NonNull ParcelFileDescriptor err,
                @NonNull String[] args) {
            return new VirtualDeviceShellCommand(VirtualDeviceManagerService.this)
                    .exec(this, in.getFileDescriptor(), out.getFileDescriptor(),
                            err.getFileDescriptor(), args);
        }

        @Override
        public void dump(@NonNull FileDescriptor fd,
                @NonNull PrintWriter fout,
                @Nullable String[] args) {
            if (!DumpUtils.checkDumpAndUsageStatsPermission(getContext(), TAG, fout)) {
                return;
            }
            IndentingPrintWriter ipw = new IndentingPrintWriter(fout, "  ");
            ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
            ipw.println("Number of active virtual devices: " + virtualDevicesSnapshot.size());
            ipw.println("Created virtual devices: ");
            for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
                virtualDevicesSnapshot.get(i).dump(fd, ipw, args);
            }

            ipw.println();
            ipw.println("ComputerControlSessionProcessor: ");
            mComputerControlSessionProcessor.dump(fd, ipw, args);

            ipw.println();
            mVirtualDeviceLog.dump(ipw);
        }
    }

    private final class ComputerControlConsentManagerImpl extends
            IComputerControlConsentManager.Stub {

        @Override // Binder call
        @EnforcePermission(Manifest.permission.MANAGE_COMPUTER_CONTROL_CONSENT)
        public void setUserConsent(int agentUid, @NonNull String agentPackageName,
                @NonNull String targetPackageName, int consentState) {
            setUserConsent_enforcePermission();
            Objects.requireNonNull(targetPackageName);
            mComputerControlSessionProcessor.setUserConsent(agentUid, agentPackageName,
                    targetPackageName, consentState);
        }

        @Override // Binder call
        @PermissionManuallyEnforced
        public int getUserConsent(int agentUid, @NonNull String agentPackageName,
                @NonNull String targetPackageName) {
            // Allow agents to query its own consent state
            final int callingUid = Binder.getCallingUid();
            if (callingUid == agentUid) {
                PermissionUtils.validateCallingPackageName(getContext(), agentPackageName);
            } else {
                getContext().enforceCallingOrSelfPermission(
                        Manifest.permission.MANAGE_COMPUTER_CONTROL_CONSENT,
                        "getUserConsent");
            }
            return mComputerControlSessionProcessor.getUserConsent(agentUid, agentPackageName,
                    targetPackageName);
        }

        @Override // Binder call
        @EnforcePermission(Manifest.permission.MANAGE_COMPUTER_CONTROL_CONSENT)
        public void clearAllUserConsents(int agentUid,
                @NonNull String agentPackageName) {
            clearAllUserConsents_enforcePermission();
            mComputerControlSessionProcessor.clearAllUserConsents(agentUid,
                    agentPackageName);
        }

        @Override // Binder call
        @EnforcePermission(Manifest.permission.MANAGE_COMPUTER_CONTROL_CONSENT)
        public Map getUserConsents(int agentUid, @NonNull String agentPackageName) {
            getUserConsents_enforcePermission();
            return mComputerControlSessionProcessor.getUserConsents(agentUid, agentPackageName);
        }
    }

    @DeviceProfile
    private static int getDeviceProfile(@NonNull AssociationInfo associationInfo) {
        return switch (associationInfo.getDeviceProfile()) {
            case AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION ->
                    VirtualDevice.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION;
            case AssociationRequest.DEVICE_PROFILE_APP_STREAMING ->
                    VirtualDevice.DEVICE_PROFILE_APP_STREAMING;
            case AssociationRequest.DEVICE_PROFILE_NEARBY_DEVICE_STREAMING ->
                    VirtualDevice.DEVICE_PROFILE_NEARBY_DEVICE_STREAMING;
            case AssociationRequest.DEVICE_PROFILE_VIRTUAL_DEVICE ->
                    VirtualDevice.DEVICE_PROFILE_VIRTUAL_DEVICE;
            default -> VirtualDevice.DEVICE_PROFILE_UNKNOWN;
        };
    }

    final class VirtualDeviceManagerNativeImpl extends IVirtualDeviceManagerNative.Stub {
        @Override // Binder call
        public int[] getDeviceIdsForUid(int uid) {
            return mLocalService
                    .getDeviceIdsForUid(uid).stream().mapToInt(Integer::intValue).toArray();
        }

        @Override // Binder call
        public int getDevicePolicy(int deviceId, int policyType) {
            return mImpl.getDevicePolicy(deviceId, policyType);
        }

        @Override // Binder call
        public int getDeviceIdForDisplayId(int displayId) {
            return mImpl.getDeviceIdForDisplayId(displayId);
        }
    }

    private final class LocalService extends VirtualDeviceManagerInternal {

        @Override
        public int getDeviceOwnerUid(int deviceId) {
            VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            return virtualDevice != null ? virtualDevice.getOwnerUid() : Process.INVALID_UID;
        }

        @Override
        public @Nullable VirtualSensor getVirtualSensor(int deviceId, int handle) {
            VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            return virtualDevice != null ? virtualDevice.getVirtualSensorByHandle(handle) : null;
        }

        @Override
        public @NonNull ArraySet<Integer> getDeviceIdsForUid(int uid) {
            ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
            ArraySet<Integer> result = new ArraySet<>();
            for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
                VirtualDeviceImpl device = virtualDevicesSnapshot.get(i);
                if (device.isAppRunningOnVirtualDevice(uid)) {
                    result.add(device.getDeviceId());
                }
            }
            return result;
        }

        @Override
        public boolean isDeviceIdAssociationValid(int uid, int deviceId) {
            // deviceId associations are applicable only for virtual devices.
            if (deviceId == Context.DEVICE_ID_DEFAULT || deviceId == Context.DEVICE_ID_INVALID) {
                return false;
            }
            final VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            if (virtualDevice == null) {
                return false;
            }

            // Return true if the uid has a foreground non-toast window on the virtual device.
            if (mActivityTaskManagerInternal != null
                    && mActivityTaskManagerInternal.isUidForegroundForDevice(uid, deviceId)) {
                return true;
            }

            // Allow the device owners to be associated with their devices without having to run
            // activities there.
            if (uid == virtualDevice.getOwnerUid()) {
                return true;
            }

            return Flags.computerControlFromServiceBindings()
                    && mActivityManagerInternal != null
                    && mActivityManagerInternal.hasServiceBindingOrProviderUse(
                            uid, virtualDevice.getOwnerUid());
        }

        @Override
        public void onVirtualDisplayCreated(IVirtualDevice virtualDevice, int displayId,
                IVirtualDisplayCallback callback, DisplayWindowPolicyController dwpc) {
            VirtualDeviceImpl virtualDeviceImpl = getVirtualDeviceForId(
                    ((VirtualDeviceImpl) virtualDevice).getDeviceId());
            if (virtualDeviceImpl != null) {
                virtualDeviceImpl.onVirtualDisplayCreated(displayId, callback, dwpc);
            }
        }

        @Override
        public void onVirtualDisplayRemoved(IVirtualDevice virtualDevice, int displayId) {
            VirtualDeviceImpl virtualDeviceImpl = getVirtualDeviceForId(
                    ((VirtualDeviceImpl) virtualDevice).getDeviceId());
            if (virtualDeviceImpl != null) {
                virtualDeviceImpl.onVirtualDisplayRemoved(displayId);
            }
        }

        @Override
        public void onAuthenticationPrompt(int uid) {
            ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
            for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
                VirtualDeviceImpl device = virtualDevicesSnapshot.get(i);
                device.showToastWhereUidIsRunning(uid,
                        R.string.app_streaming_blocked_message_for_fingerprint_dialog,
                        Toast.LENGTH_LONG, Looper.getMainLooper());
            }
        }

        @Override
        public void onAuthenticationPrompt(int displayId, String packageName) {
            VirtualDeviceImpl device = getVirtualDeviceForDisplayId(displayId);
            if (device != null) {
                device.onAuthenticationPrompt(displayId, packageName);
            }
        }

        @Override
        public int getBaseVirtualDisplayFlags(IVirtualDevice virtualDevice) {
            return ((VirtualDeviceImpl) virtualDevice).getBaseVirtualDisplayFlags();
        }

        @Override
        @Nullable
        public LocaleList getPreferredLocaleListForUid(int uid) {
            // TODO: b/263188984 support the case where an app is running on multiple VDs
            ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
            for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
                VirtualDeviceImpl virtualDevice = virtualDevicesSnapshot.get(i);
                if (virtualDevice.isAppRunningOnVirtualDevice(uid)) {
                    return virtualDevice.getDeviceLocaleList();
                }
            }
            return null;
        }

        @Override
        public boolean isAppRunningOnAnyVirtualDevice(int uid) {
            ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
            for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
                if (virtualDevicesSnapshot.get(i).isAppRunningOnVirtualDevice(uid)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean isInputDeviceOwnedByVirtualDevice(int inputDeviceId) {
            ArrayList<VirtualDeviceImpl> virtualDevicesSnapshot = getVirtualDevicesSnapshot();
            for (int i = 0; i < virtualDevicesSnapshot.size(); i++) {
                if (virtualDevicesSnapshot.get(i)
                        .isInputDeviceOwnedByVirtualDevice(inputDeviceId)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public @NonNull ArraySet<Integer> getDisplayIdsForDevice(int deviceId) {
            VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            return virtualDevice == null ? new ArraySet<>()
                    : Arrays.stream(virtualDevice.getDisplayIds()).boxed()
                            .collect(Collectors.toCollection(ArraySet::new));
        }

        @Override
        public int getDeviceIdForDisplayId(int displayId) {
            final VirtualDeviceImpl virtualDevice = getVirtualDeviceForDisplayId(displayId);
            return virtualDevice == null ? Context.DEVICE_ID_DEFAULT : virtualDevice.getDeviceId();
        }

        @Override
        public int getContextDeviceIdForDisplayId(int displayId) {
            return mImpl.getContextDeviceIdForDisplayId(displayId);
        }

        @Override
        public boolean isComputerControlDisplay(int displayId) {
            return mComputerControlSessionProcessor.isComputerControlDisplay(displayId);
        }

        @Override
        public int getComputerControlSessionOwnerForDisplay(int displayId) {
            return mComputerControlSessionProcessor
                    .getComputerControlSessionOwnerForDisplay(displayId);
        }

        @Override
        public boolean isActiveComputerControlDisplay(int displayId) {
            return mComputerControlSessionProcessor.isActiveComputerControlDisplay(displayId);
        }

        @Nullable
        @Override
        public Intent createAutomatedAppLaunchWarningIntent(
                @NonNull String packageName, @UserIdInt int userId,
                @Nullable String callingPackageName, int displayId) {
            final int computerControlSessionOwnerUid =
                    getComputerControlSessionOwnerForDisplay(displayId);
            return mAutomatedPackagesRepository.createAutomatedAppLaunchWarningIntent(
                    packageName, userId, callingPackageName, computerControlSessionOwnerUid,
                    mComputerControlSessionProcessor::closeSessionByUserIntent);
        }

        @Override
        public boolean isComputerControlNotification(int notificationId,
                @Nullable String notificationTag, @NonNull String packageName) {
            return mComputerControlSessionProcessor.isComputerControlNotification(
                    notificationId, notificationTag, packageName);
        }

        @Override
        public boolean isNotificationChannelAssociatedWithAnyComputerControlSession(
                @NonNull String packageName, @UserIdInt int userId, @NonNull String channelId) {
            return mComputerControlSessionProcessor
                    .isNotificationChannelAssociatedWithAnyComputerControlSession(
                            packageName, userId, channelId);
        }

        @Override
        public long getDimDurationMillisForDeviceId(int deviceId) {
            VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            return virtualDevice == null ? -1 : virtualDevice.getDimDurationMillis();
        }

        @Override
        public long getScreenOffTimeoutMillisForDeviceId(int deviceId) {
            VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            return virtualDevice == null ? -1 : virtualDevice.getScreenOffTimeoutMillis();
        }

        @Override
        public boolean isValidVirtualDeviceId(int deviceId) {
            synchronized (mVirtualDeviceManagerLock) {
                return mVirtualDevices.contains(deviceId);
            }
        }

        @Override
        public @Nullable String getPersistentIdForDevice(int deviceId) {
            if (deviceId == Context.DEVICE_ID_DEFAULT) {
                return VirtualDeviceManager.PERSISTENT_DEVICE_ID_DEFAULT;
            }

            VirtualDeviceImpl virtualDevice = getVirtualDeviceForId(deviceId);
            return virtualDevice == null ? null : virtualDevice.getPersistentDeviceId();
        }

        @Override
        public @NonNull Set<String> getAllPersistentDeviceIds() {
            synchronized (mVirtualDeviceManagerLock) {
                return Set.copyOf(mActiveAssociations.keySet());
            }
        }

        @Override
        public void registerAppsOnVirtualDeviceListener(
                @NonNull AppsOnVirtualDeviceListener listener) {
            synchronized (mVirtualDeviceManagerLock) {
                mAppsOnVirtualDeviceListeners.add(listener);
            }
        }

        @Override
        public void unregisterAppsOnVirtualDeviceListener(
                @NonNull AppsOnVirtualDeviceListener listener) {
            synchronized (mVirtualDeviceManagerLock) {
                mAppsOnVirtualDeviceListeners.remove(listener);
            }
        }

        @Override
        public void registerPersistentDeviceIdRemovedListener(
                @NonNull Consumer<String> persistentDeviceIdRemovedListener) {
            synchronized (mVirtualDeviceManagerLock) {
                mPersistentDeviceIdRemovedListeners.add(persistentDeviceIdRemovedListener);
            }
        }

        @Override
        public void unregisterPersistentDeviceIdRemovedListener(
                @NonNull Consumer<String> persistentDeviceIdRemovedListener) {
            synchronized (mVirtualDeviceManagerLock) {
                mPersistentDeviceIdRemovedListeners.remove(persistentDeviceIdRemovedListener);
            }
        }

        @Override
        @NonNull
        public ComputerControlPackageManager getComputerControlPackageManager() {
            return mComputerControlSessionProcessor.getComputerControlPackageManager();
        }

        @Override
        public void onTopFocusedDisplayChanged(int displayId) {
            mComputerControlSessionProcessor.onTopFocusedDisplayChanged(displayId);
        }

        @Override
        public boolean isAppOpRestricted(int uid, int deviceId, int opCode) {
            if (Flags.vdmAppOps()) {
                synchronized (mVirtualDeviceManagerLock) {
                    IntArray restrictedOps = mRestrictedAppOpsByUid.get(uid);
                    return restrictedOps != null && restrictedOps.contains(opCode);
                }
            }
            return false;
        }

        @Override
        public void setAppOpsRestricted(int deviceId, int[] opCodes, boolean restricted) {
            VirtualDeviceImpl virtualDevice;
            synchronized (mVirtualDeviceManagerLock) {
                virtualDevice = mVirtualDevices.get(deviceId);
            }
            if (virtualDevice != null) {
                virtualDevice.setAppOpsRestricted(opCodes, restricted);
            } else {
                Slog.w(TAG, "setAppOpsRestricted: Virtual device " + deviceId + " not found");
            }
        }
    }

    private final class ComputerControlPeripheralLocalService
            extends ComputerControlPeripheralManagerInternal {
        @Override
        public boolean hasComputerControlPeripheralNotification(
                @NonNull String packageName, int userId, int associationId) {
            return mComputerControlSessionProcessor.hasComputerControlPeripheralNotification(
                    packageName, userId, associationId);
        }

        @Override
        public boolean hasComputerControlPeripheralNotificationChannel(
                @NonNull String packageName, int userId, @NonNull String channelId) {
            return mComputerControlSessionProcessor.hasComputerControlPeripheralNotificationChannel(
                    packageName, userId, channelId);
        }
    }

    private static final class PendingTrampolineMap {
        /**
         * The maximum duration, in milliseconds, to wait for a trampoline activity launch after
         * invoking a pending intent.
         */
        private static final int TRAMPOLINE_WAIT_MS = 5000;

        private final ConcurrentHashMap<String, PendingTrampoline> mMap = new ConcurrentHashMap<>();
        private final Handler mHandler;

        PendingTrampolineMap(Handler handler) {
            mHandler = handler;
        }

        PendingTrampoline put(
                @NonNull String packageName, @NonNull PendingTrampoline pendingTrampoline) {
            PendingTrampoline existing = mMap.put(packageName, pendingTrampoline);
            if (existing != null) {
                mHandler.removeCallbacksAndMessages(existing);
            }
            mHandler.postDelayed(
                    () -> {
                        final String creatorPackage =
                                pendingTrampoline.mPendingIntent.getCreatorPackage();
                        if (creatorPackage != null) {
                            remove(creatorPackage);
                        }
                    },
                    pendingTrampoline,
                    TRAMPOLINE_WAIT_MS);
            return existing;
        }

        PendingTrampoline remove(@NonNull String packageName) {
            PendingTrampoline pendingTrampoline = mMap.remove(packageName);
            if (pendingTrampoline != null) {
                mHandler.removeCallbacksAndMessages(pendingTrampoline);
            }
            return pendingTrampoline;
        }

        void remove(@NonNull String packageName, @NonNull PendingTrampoline expected) {
            if (mMap.remove(packageName, expected)) {
                mHandler.removeCallbacksAndMessages(expected);
            }
        }
    }
}
