/*
 * Copyright (C) 2012 The Android Open Source Project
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

package com.android.server.am;

import static android.Manifest.permission.REQUEST_COMPANION_RUN_IN_BACKGROUND;
import static android.Manifest.permission.REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND;
import static android.Manifest.permission.START_ACTIVITIES_FROM_BACKGROUND;
import static android.Manifest.permission.START_FOREGROUND_SERVICES_FROM_BACKGROUND;
import static android.app.ActivityManager.PROCESS_CAPABILITY_BFSL;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_FOREGROUND_SERVICE;
import static android.app.ActivityManager.PROCESS_STATE_BOUND_TOP;
import static android.app.ActivityManager.PROCESS_STATE_HEAVY_WEIGHT;
import static android.app.ActivityManager.PROCESS_STATE_RECEIVER;
import static android.app.ActivityManager.PROCESS_STATE_TOP;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_BATCH_UPDATE_REQUEST;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_BIND_SERVICE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_COMPONENT_DISABLED;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_EXECUTING_SERVICE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_NONE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_PROCESS_END;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_REMOVE_TASK;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_SHORT_FGS_TIMEOUT;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_START_SERVICE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_STOP_SERVICE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_UID_IDLE;
import static android.app.ActivityManagerInternal.OOM_ADJ_REASON_UNBIND_SERVICE;
import static android.app.ApplicationExitInfo.REASON_OTHER;
import static android.app.ApplicationExitInfo.SUBREASON_UNKNOWN;
import static android.app.ForegroundServiceTypePolicy.FGS_TYPE_POLICY_CHECK_DEPRECATED;
import static android.app.ForegroundServiceTypePolicy.FGS_TYPE_POLICY_CHECK_DISABLED;
import static android.app.ForegroundServiceTypePolicy.FGS_TYPE_POLICY_CHECK_OK;
import static android.app.ForegroundServiceTypePolicy.FGS_TYPE_POLICY_CHECK_PERMISSION_DENIED_ENFORCED;
import static android.app.ForegroundServiceTypePolicy.FGS_TYPE_POLICY_CHECK_PERMISSION_DENIED_PERMISSIVE;
import static android.app.ForegroundServiceTypePolicy.FGS_TYPE_POLICY_CHECK_UNKNOWN;
import static android.content.Context.BIND_ALLOW_WHITELIST_MANAGEMENT;
import static android.content.flags.Flags.enableBindPackageIsolatedProcess;
import static android.content.pm.PackageManager.GET_PERMISSIONS;
import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE;
import static android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE;
import static android.os.PerfettoCategories.SERVICE_STATE_CATEGORY;
import static android.os.PowerExemptionManager.REASON_ACTIVE_DEVICE_ADMIN;
import static android.os.PowerExemptionManager.REASON_ACTIVITY_STARTER;
import static android.os.PowerExemptionManager.REASON_ACTIVITY_VISIBILITY_GRACE_PERIOD;
import static android.os.PowerExemptionManager.REASON_ALARM_MANAGER_ALARM_CLOCK;
import static android.os.PowerExemptionManager.REASON_ALLOWLISTED_PACKAGE;
import static android.os.PowerExemptionManager.REASON_BACKGROUND_ACTIVITY_PERMISSION;
import static android.os.PowerExemptionManager.REASON_BACKGROUND_FGS_PERMISSION;
import static android.os.PowerExemptionManager.REASON_CARRIER_PRIVILEGED_APP;
import static android.os.PowerExemptionManager.REASON_COMPANION_DEVICE_MANAGER;
import static android.os.PowerExemptionManager.REASON_CURRENT_INPUT_METHOD;
import static android.os.PowerExemptionManager.REASON_DENIED;
import static android.os.PowerExemptionManager.REASON_DEVICE_DEMO_MODE;
import static android.os.PowerExemptionManager.REASON_DEVICE_DPC;
import static android.os.PowerExemptionManager.REASON_DISALLOW_APPS_CONTROL;
import static android.os.PowerExemptionManager.REASON_DPO_PROTECTED_APP;
import static android.os.PowerExemptionManager.REASON_FGS_BINDING;
import static android.os.PowerExemptionManager.REASON_INSTR_BACKGROUND_ACTIVITY_PERMISSION;
import static android.os.PowerExemptionManager.REASON_INSTR_BACKGROUND_FGS_PERMISSION;
import static android.os.PowerExemptionManager.REASON_OPT_OUT_REQUESTED;
import static android.os.PowerExemptionManager.REASON_OP_ACTIVATE_PLATFORM_VPN;
import static android.os.PowerExemptionManager.REASON_OP_ACTIVATE_VPN;
import static android.os.PowerExemptionManager.REASON_PACKAGE_INSTALLER;
import static android.os.PowerExemptionManager.REASON_PROC_STATE_PERSISTENT;
import static android.os.PowerExemptionManager.REASON_PROC_STATE_PERSISTENT_UI;
import static android.os.PowerExemptionManager.REASON_PROC_STATE_TOP;
import static android.os.PowerExemptionManager.REASON_ROLE_EMERGENCY;
import static android.os.PowerExemptionManager.REASON_SERVICE_LAUNCH;
import static android.os.PowerExemptionManager.REASON_START_ACTIVITY_FLAG;
import static android.os.PowerExemptionManager.REASON_SYSTEM_ALERT_WINDOW_PERMISSION;
import static android.os.PowerExemptionManager.REASON_SYSTEM_ALLOW_LISTED;
import static android.os.PowerExemptionManager.REASON_SYSTEM_EXEMPT_APP_OP;
import static android.os.PowerExemptionManager.REASON_SYSTEM_MODULE;
import static android.os.PowerExemptionManager.REASON_SYSTEM_UID;
import static android.os.PowerExemptionManager.REASON_TEMP_ALLOWED_WHILE_IN_USE;
import static android.os.PowerExemptionManager.REASON_TILE_ONCLICK;
import static android.os.PowerExemptionManager.REASON_UID_VISIBLE;
import static android.os.PowerExemptionManager.REASON_USER_DPC;
import static android.os.PowerExemptionManager.TEMPORARY_ALLOW_LIST_TYPE_FOREGROUND_SERVICE_ALLOWED;
import static android.os.PowerExemptionManager.getReasonCodeFromProcState;
import static android.os.PowerExemptionManager.reasonCodeToString;
import static android.os.Process.INVALID_UID;
import static android.os.Process.NFC_UID;
import static android.os.Process.ROOT_UID;
import static android.os.Process.SHELL_UID;
import static android.os.Process.SYSTEM_UID;
import static android.os.Process.ZYGOTE_POLICY_FLAG_EMPTY;
import static android.os.Process.ZYGOTE_POLICY_FLAG_NATIVE_PROCESS;

import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.BIND_FLAGS_32;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.BIND_FLAGS_32_TO_64;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.BIND_ID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.CALLER_PID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.CALLER_UID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.COMPONENT_NAME;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.FOREGROUND_SERVICE_TYPE;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.INTENT_ACTION;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.PID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.REASON_ENUM;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.AndroidServiceStateChangedEvent.UID;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.FrameworksBaseTrackEvent.FG_SERVICE_STATE_CHANGED_EVENT;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.FrameworksBaseTrackEvent.SERVICE_STATE_CHANGED_EVENT;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.SERVICE_RESTART_REASON_CONNECTION;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.SERVICE_RESTART_REASON_FORCED;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.SERVICE_RESTART_REASON_PERSISTENT;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.SERVICE_RESTART_REASON_START_REQUESTED;
import static com.android.internal.FrameworksBaseTrackEventOuterClass.SERVICE_RESTART_REASON_UNKNOWN;
import static com.android.internal.messages.nano.SystemMessageProto.SystemMessage.NOTE_FOREGROUND_SERVICE_BG_LAUNCH;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_AND_GRANTED;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_BUT_DENIED;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_NOT_DECLARED;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_UNKNOWN;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_DELEGATE;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_NA;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_NONE;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_START_FOREGROUND_SERVICE;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_START_SERVICE;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__STATE__DENIED;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__STATE__ENTER;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__STATE__EXIT;
import static com.android.internal.util.FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__STATE__TIMED_OUT;
import static com.android.internal.util.FrameworkStatsLog.SERVICE_REQUEST_EVENT_REPORTED;
import static com.android.internal.util.FrameworkStatsLog.SERVICE_REQUEST_EVENT_REPORTED__PACKAGE_STOPPED_STATE__PACKAGE_STATE_NORMAL;
import static com.android.internal.util.FrameworkStatsLog.SERVICE_REQUEST_EVENT_REPORTED__PACKAGE_STOPPED_STATE__PACKAGE_STATE_STOPPED;
import static com.android.internal.util.FrameworkStatsLog.SERVICE_REQUEST_EVENT_REPORTED__PROC_START_TYPE__PROCESS_START_TYPE_COLD;
import static com.android.internal.util.FrameworkStatsLog.SERVICE_REQUEST_EVENT_REPORTED__PROC_START_TYPE__PROCESS_START_TYPE_HOT;
import static com.android.internal.util.FrameworkStatsLog.SERVICE_REQUEST_EVENT_REPORTED__PROC_START_TYPE__PROCESS_START_TYPE_WARM;
import static com.android.internal.util.FrameworkStatsLog.SERVICE_REQUEST_EVENT_REPORTED__REQUEST_TYPE__BIND;
import static com.android.internal.util.FrameworkStatsLog.SERVICE_REQUEST_EVENT_REPORTED__REQUEST_TYPE__START;
import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_BACKGROUND_CHECK;
import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_FOREGROUND_SERVICE;
import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_MU;
import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_PERMISSIONS_REVIEW;
import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_PROCESSES;
import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_SERVICE;
import static com.android.server.am.ActivityManagerDebugConfig.DEBUG_SERVICE_EXECUTING;
import static com.android.server.am.ActivityManagerDebugConfig.POSTFIX_MU;
import static com.android.server.am.ActivityManagerDebugConfig.POSTFIX_SERVICE;
import static com.android.server.am.ActivityManagerDebugConfig.POSTFIX_SERVICE_EXECUTING;
import static com.android.server.am.ActivityManagerDebugConfig.TAG_AM;
import static com.android.server.am.ActivityManagerDebugConfig.TAG_WITH_CLASS_NAME;
import static com.android.server.am.psc.Constants.INVALID_ADJ;
import static com.android.server.am.psc.Constants.SCHED_GROUP_BACKGROUND;
import static com.android.server.am.psc.Constants.UNKNOWN_ADJ;

import android.Manifest;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SpecialUsers.CanBeCURRENT;
import android.annotation.UptimeMillisLong;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.ActivityManagerInternal.OomAdjReason;
import android.app.ActivityManagerInternal.ServiceNotificationPolicy;
import android.app.ActivityThread;
import android.app.AnrTypes;
import android.app.AppGlobals;
import android.app.AppOpsManager;
import android.app.BackgroundStartPrivileges;
import android.app.BindUpdateInfo;
import android.app.ForegroundServiceDelegationOptions;
import android.app.ForegroundServiceStartNotAllowedException;
import android.app.ForegroundServiceTypePolicy;
import android.app.ForegroundServiceTypePolicy.ForegroundServicePolicyCheckCode;
import android.app.ForegroundServiceTypePolicy.ForegroundServiceTypePermission;
import android.app.ForegroundServiceTypePolicy.ForegroundServiceTypePolicyInfo;
import android.app.IApplicationThread;
import android.app.IBinderSession;
import android.app.IForegroundServiceObserver;
import android.app.IServiceConnection;
import android.app.InvalidForegroundServiceTypeException;
import android.app.MissingForegroundServiceTypeException;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteServiceException.ForegroundServiceDidNotStartInTimeException;
import android.app.RemoteServiceException.ForegroundServiceDidNotStopInTimeException;
import android.app.Service;
import android.app.ServiceStartArgs;
import android.app.StartForegroundCalledOnStoppedServiceException;
import android.app.admin.DevicePolicyEventLogger;
import android.app.compat.CompatChanges;
import android.app.usage.UsageEvents;
import android.appwidget.AppWidgetManagerInternal;
import android.compat.annotation.ChangeId;
import android.compat.annotation.EnabledAfter;
import android.compat.annotation.EnabledSince;
import android.compat.annotation.Overridable;
import android.content.ComponentName;
import android.content.ComponentName.WithComponentName;
import android.content.Context;
import android.content.IIntentSender;
import android.content.Intent;
import android.content.IntentSender;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ParceledListSlice;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.ServiceInfo.ForegroundServiceType;
import android.os.Build;
import android.os.Build.VERSION_CODES;
import android.os.DeadObjectException;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.PowerExemptionManager;
import android.os.PowerExemptionManager.ReasonCode;
import android.os.Process;
import android.os.RemoteCallback;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.os.Trace;
import android.os.TransactionTooLargeException;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.service.ondeviceintelligence.OnDeviceSandboxedInferenceService;
import android.service.voice.HotwordDetectionService;
import android.service.voice.VisualQueryDetectionService;
import android.service.wearable.WearableSensingService;
import android.stats.devicepolicy.DevicePolicyEnums;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.EventLog;
import android.util.Pair;
import android.util.PrintWriterPrinter;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.util.SparseIntArray;
import android.util.SparseLongArray;
import android.util.TimeUtils;
import android.util.proto.ProtoOutputStream;
import android.webkit.WebViewZygote;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.app.procstats.ServiceState;
import com.android.internal.content.PackageMonitor;
import com.android.internal.dev.perfetto.sdk.PerfettoTrace;
import com.android.internal.notification.SystemNotificationChannels;
import com.android.internal.os.SomeArgs;
import com.android.internal.os.TimeoutRecord;
import com.android.internal.os.TimeoutRecordTracker;
import com.android.internal.os.TransferPipe;
import com.android.internal.util.ArrayUtils;
import com.android.internal.util.DumpUtils;
import com.android.internal.util.FastPrintWriter;
import com.android.internal.util.FrameworkStatsLog;
import com.android.server.AppStateTracker;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.am.ActivityManagerService.ItemMatcher;
import com.android.server.am.LowMemDetector.MemFactor;
import com.android.server.am.ServiceRecord.NeededReason;
import com.android.server.am.ServiceRecord.ShortFgsInfo;
import com.android.server.am.ServiceRecord.TimeLimitedFgsInfo;
import com.android.server.am.psc.Constants.OomAdjust;
import com.android.server.am.psc.SyncBatchSession;
import com.android.server.pm.KnownPackages;
import com.android.server.privatecompute.PccSandboxManagerInternal;
import com.android.server.uri.NeededUriGrants;
import com.android.server.utils.AnrTimer;
import com.android.server.wm.ActivityServiceConnectionsHolder;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

public final class ActiveServices {
    private static final String TAG = TAG_WITH_CLASS_NAME ? "ActiveServices" : TAG_AM;
    private static final String TAG_MU = TAG + POSTFIX_MU;
    static final String TAG_SERVICE = TAG + POSTFIX_SERVICE;
    private static final String TAG_SERVICE_EXECUTING = TAG + POSTFIX_SERVICE_EXECUTING;

    private static final String SERVICE_STATE_TRACK_NAME = "service_state_changed";
    private static final String FG_SERVICE_STATE_TRACK_NAME = "fgs_state_changed";

    private static final String SERVICE_RESTART_REASON_START_REQUESTED_STR = "start-requested";
    private static final String SERVICE_RESTART_REASON_CONNECTION_STR = "connection";
    private static final String SERVICE_RESTART_REASON_FORCED_STR = "forced";
    private static final String SERVICE_RESTART_REASON_PERSISTENT_STR = "persistent";

    private static final boolean DEBUG_DELAYED_SERVICE = DEBUG_SERVICE;
    private static final boolean DEBUG_DELAYED_STARTS = DEBUG_DELAYED_SERVICE;

    private static final boolean DEBUG_SHORT_SERVICE = DEBUG_SERVICE;

    private static final boolean LOG_SERVICE_START_STOP = DEBUG_SERVICE;

    private static final long EXTERNAL_SERVICE_FLAGS = Context.BIND_EXTERNAL_SERVICE_LONG
            | Integer.toUnsignedLong(Context.BIND_EXTERNAL_SERVICE);

    // Foreground service types that always get immediate notification display,
    // expressed in the same bitmask format that ServiceRecord.foregroundServiceType
    // uses.
    static final int FGS_IMMEDIATE_DISPLAY_MASK =
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                    | ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                    | ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    | ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;

    // Keep track of number of foreground services and number of apps that have foreground
    // services in the device. This field is made to be directly accessed without holding AMS lock.
    static final AtomicReference<Pair<Integer, Integer>> sNumForegroundServices =
            new AtomicReference(new Pair<>(0, 0));

    // Foreground service is stopped for unknown reason.
    static final int FGS_STOP_REASON_UNKNOWN = 0;
    // Foreground service is stopped by app calling Service.stopForeground().
    static final int FGS_STOP_REASON_STOP_FOREGROUND = 1;
    // Foreground service is stopped because service is brought down either by app calling
    // stopService() or unbindService(), or service process is killed by the system.
    static final int FGS_STOP_REASON_STOP_SERVICE = 2;
    /**
     * The list of FGS stop reasons.
     */
    @IntDef(flag = true, prefix = { "FGS_STOP_REASON_" }, value = {
            FGS_STOP_REASON_UNKNOWN,
            FGS_STOP_REASON_STOP_FOREGROUND,
            FGS_STOP_REASON_STOP_SERVICE,
    })
    @Retention(RetentionPolicy.SOURCE)
    @interface FgsStopReason {}

    /**
     * The policy to be applied to the service bindings; this one means it follows the legacy
     * behavior.
     */
    static final int SERVICE_BIND_OOMADJ_POLICY_LEGACY = 0;

    /**
     * The policy to be applied to the service bindings; this one means we'll skip
     * updating the target process's oom adj score / process state for its {@link Service#onCreate}.
     */
    static final int SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CREATE = 1;

    /**
     * The policy to be applied to the service bindings; this one means we'll skip
     * updating the target process's oom adj score / process state for its {@link Service#onBind}.
     */
    static final int SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_BIND = 1 << 1;

    /**
     * The policy to be applied to the service bindings; this one means we'll skip
     * updating the target process's oom adj score / process state on setting up the service
     * connection between the client and the service host process.
     */
    static final int SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CONNECT = 1 << 2;
    /**
     * The policy to be applied to the service bindings; this one means the caller
     * will be frozen upon calling the bindService APIs.
     */
    static final int SERVICE_BIND_OOMADJ_POLICY_FREEZE_CALLER = 1 << 3;

    @IntDef(flag = true, prefix = { "SERVICE_BIND_OOMADJ_POLICY_" }, value = {
            SERVICE_BIND_OOMADJ_POLICY_LEGACY,
            SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CREATE,
            SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_BIND,
            SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CONNECT,
            SERVICE_BIND_OOMADJ_POLICY_FREEZE_CALLER,
    })
    @Retention(RetentionPolicy.SOURCE)
    @interface ServiceBindingOomAdjPolicy {}

    @ServiceBindingOomAdjPolicy
    static final int DEFAULT_SERVICE_NO_BUMP_BIND_POLICY_FLAG =
            SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CREATE
            | SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_BIND
            | SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CONNECT;

    @ServiceBindingOomAdjPolicy
    static final int DEFAULT_SERVICE_CACHED_BIND_POLICY_FLAG =
            SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CREATE
            | SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_BIND;

    /**
     * Disables foreground service background starts from BOOT_COMPLETED broadcasts for all types
     * except:
     * <ul>
     *     <li>{@link android.content.pm.ServiceInfo#FOREGROUND_SERVICE_TYPE_LOCATION}</li>
     *     <li>{@link android.content.pm.ServiceInfo#FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE}</li>
     *     <li>{@link android.content.pm.ServiceInfo#FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING}</li>
     *     <li>{@link android.content.pm.ServiceInfo#FOREGROUND_SERVICE_TYPE_HEALTH}</li>
     *     <li>{@link android.content.pm.ServiceInfo#FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED}</li>
     *     <li>{@link android.content.pm.ServiceInfo#FOREGROUND_SERVICE_TYPE_SPECIAL_USE}</li>
     * </ul>
     */
    @ChangeId
    @EnabledSince(targetSdkVersion = VERSION_CODES.VANILLA_ICE_CREAM)
    @Overridable
    public static final long FGS_BOOT_COMPLETED_RESTRICTIONS = 296558535L;

    /**
     * Disables foreground service background starts in System Alert Window for all types
     * unless it already has a System Overlay Window.
     */
    @ChangeId
    @EnabledSince(targetSdkVersion = VERSION_CODES.VANILLA_ICE_CREAM)
    @Overridable
    public static final long FGS_SAW_RESTRICTIONS = 319471980L;

    /**
     * Allows system to manage foreground state of service with type
     * <li>{@link android.content.pm.ServiceInfo#FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK}</li>
     */
    @ChangeId
    @EnabledSince(targetSdkVersion = VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Overridable
    public static final long MEDIA_FGS_STATE_TRANSITION = 281762171L;

    @VisibleForTesting
    Random mRandom = new Random();

    final ActivityManagerService mAm;

    // Maximum number of services that we allow to start in the background
    // at the same time.
    final int mMaxStartingBackground;

    /**
     * Master service bookkeeping, keyed by user number.
     */
    final SparseArray<ServiceMap> mServiceMap = new SparseArray<>();

    /**
     * All currently bound service connections.  Keys are the IBinder of
     * the client's IServiceConnection.
     */
    final ArrayMap<IBinder, ArrayList<ConnectionRecord>> mServiceConnections = new ArrayMap<>();

    /**
     * List of services that we have been asked to start,
     * but haven't yet been able to.  It is used to hold start requests
     * while waiting for their corresponding application thread to get
     * going.
     */
    final ArrayList<ServiceRecord> mPendingServices = new ArrayList<>();

    /**
     * List of services that are scheduled to restart following a crash.
     */
    final ArrayList<ServiceRecord> mRestartingServices = new ArrayList<>();

    /**
     * List of services that are in the process of being destroyed.
     */
    final ArrayList<ServiceRecord> mDestroyingServices = new ArrayList<>();

    /**
     * List of services for which display of the FGS notification has been deferred.
     */
    final ArrayList<ServiceRecord> mPendingFgsNotifications = new ArrayList<>();

    /**
     * Map of ForegroundServiceDelegation to the delegation ServiceRecord. The delegation
     * ServiceRecord has flag isFgsDelegate set to true.
     */
    final ArrayMap<ForegroundServiceDelegation, ServiceRecord> mFgsDelegations = new ArrayMap<>();

    /**
     * A global counter for generating sequence numbers to uniquely identify bindService requests.
     * It is purely for logging purposes.
     */
    @GuardedBy("mAm")
    private long mBindServiceSeqCounter = 0;

    /**
     * Whether there is a rate limit that suppresses immediate re-deferral of new FGS
     * notifications from each app.  On by default, disabled only by shell command for
     * test-suite purposes.  To disable the behavior more generally, use the usual
     * DeviceConfig mechanism to set the rate limit interval to zero.
     */
    private boolean mFgsDeferralRateLimited = true;

    /**
     * Uptime at which a given uid becomes eliglible again for FGS notification deferral
     */
    final SparseLongArray mFgsDeferralEligible = new SparseLongArray();

    /**
     * Cache of whether an application has declared the POST_NOTIFICATIONS permission
     * in its manifest. This avoids repeated GET_PERMISSIONS lookups and is invalidated
     * on package updates.
     */
    @VisibleForTesting
    @GuardedBy("mNotificationPermCache")
    final SparseBooleanArray mNotificationPermCache = new SparseBooleanArray();

    /**
     * Foreground service observers: track what apps have FGSes
     */
    final RemoteCallbackList<IForegroundServiceObserver> mFgsObservers =
            new RemoteCallbackList<>();

    /**
     * Map of services that are asked to be brought up (start/binding) but not ready to.
     */
    private ArrayMap<ServiceRecord, ArrayList<Runnable>> mPendingBringups = new ArrayMap<>();

    /**
     * Temporary list used to collect services for teardown.
     * WARNING: This list should only be used by {@link #bringDownDisabledPackageServicesLocked}.
     */
    private final ArrayList<ServiceRecord> mTmpCollectionResults = new ArrayList<>();


    /** Mapping from uid to their foreground service AppOpCallbacks (if they have one). */
    @GuardedBy("mAm")
    private final SparseArray<AppOpCallback> mFgsAppOpCallbacks = new SparseArray<>();

    /**
     * The list of packages with the service restart backoff disabled.
     */
    @GuardedBy("mAm")
    private final ArraySet<String> mRestartBackoffDisabledPackages = new ArraySet<>();

    // Used for logging foreground service API starts and end
    private final ForegroundServiceTypeLoggerModule mFGSLogger;

    /**
     * For keeping ActiveForegroundApps retaining state while the screen is off.
     */
    boolean mScreenOn = true;

    /** Amount of time to allow a last ANR message to exist before freeing the memory. */
    static final int LAST_ANR_LIFETIME_DURATION_MSECS = 2 * 60 * 60 * 1000; // Two hours

    String mLastAnrDump;

    AppWidgetManagerInternal mAppWidgetManagerInternal;

    private PccSandboxManagerInternal mPccSandboxManagerInternal;

    /**
     * The available ANR timers.
     */
    // ActivityManagerConstants.SERVICE_TIMEOUT/ActivityManagerConstants.SERVICE_BACKGROUND_TIMEOUT
    private final ProcessAnrTimer mActiveServiceAnrTimer;
    // see ServiceRecord$ShortFgsInfo#getAnrTime()
    private final ServiceAnrTimer mShortFGSAnrTimer;
    // ActivityManagerConstants.DEFAULT_SERVICE_START_FOREGROUND_TIMEOUT_MS
    private final ServiceAnrTimer mServiceFGAnrTimer;

    /**
     * Mapping of uid to {fgs_type, fgs_info} for time limited fgs types such as dataSync and
     * mediaProcessing.
     */
    final SparseArray<SparseArray<TimeLimitedFgsInfo>> mTimeLimitedFgsInfo = new SparseArray<>();

    /**
     * Foreground services of certain types will now have a time limit. If the foreground service
     * of the offending type is not stopped within the allocated time limit, it will receive a
     * callback via {@link Service#onTimeout(int, int)} and it must then be stopped within a few
     * seconds. If an app fails to do so, it will be declared an ANR.
     *
     * @see Service#onTimeout(int, int) onTimeout callback for additional details
     */
    @ChangeId
    @EnabledSince(targetSdkVersion = VERSION_CODES.VANILLA_ICE_CREAM)
    static final long FGS_INTRODUCE_TIME_LIMITS = 317799821L;

    // allowlisted packageName.
    ArraySet<String> mAllowListWhileInUsePermissionInFgs = new ArraySet<>();

    String mCachedDeviceProvisioningPackage;

    // TODO: remove this after feature development is done
    private static final SimpleDateFormat DATE_FORMATTER =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    /**
     * The BG-launch FGS restriction feature is going to be allowed only for apps targetSdkVersion
     * is higher than R.
     */
    @ChangeId
    @EnabledSince(targetSdkVersion = android.os.Build.VERSION_CODES.S)
    @Overridable
    static final long FGS_BG_START_RESTRICTION_CHANGE_ID = 170668199L;

    /**
     * If a service can not become foreground service due to BG-FGS-launch restriction or other
     * reasons, throws an IllegalStateException.
     */
    @ChangeId
    @EnabledSince(targetSdkVersion = android.os.Build.VERSION_CODES.S)
    static final long FGS_START_EXCEPTION_CHANGE_ID = 174041399L;

    /**
     * If enabled, the FGS type check against the manifest FSG type will be enabled for
     * instant apps too. Before U, this check was only done for non-instant apps.
     */
    @ChangeId
    @EnabledAfter(targetSdkVersion = VERSION_CODES.TIRAMISU)
    static final long FGS_TYPE_CHECK_FOR_INSTANT_APPS = 261055255L;

    final Runnable mLastAnrDumpClearer = new Runnable() {
        @Override public void run() {
            synchronized (mAm) {
                mLastAnrDump = null;
            }
        }
    };

    /**
     * Reference to the AppStateTracker service. No lock is needed as we'll assign with the same
     * instance to it always.
     */
    AppStateTracker mAppStateTracker;

    /**
     * Watch for apps being put into background restricted, so we can step their fg
     * services down.
     */
    class BackgroundRestrictedListener implements AppStateTracker.BackgroundRestrictedAppListener {
        @Override
        public void updateBackgroundRestrictedForUidPackage(int uid, String packageName,
                boolean restricted) {
            synchronized (mAm) {
                mAm.mProcessList.updateBackgroundRestrictedForUidPackageLocked(
                        uid, packageName, restricted);
                if (!isForegroundServiceAllowedInBackgroundRestrictedLocked(uid, packageName)
                        && !isTempAllowedByAlarmClock(uid)) {
                    stopAllForegroundServicesLocked(uid, packageName);
                }
            }
        }
    }

    @GuardedBy("mAm")
    void stopAllForegroundServicesLocked(final int uid, final String packageName) {
        final ServiceMap smap = getServiceMapLocked(UserHandle.getUserId(uid));
        final int N = smap.mServicesByInstanceName.size();
        final ArrayList<ServiceRecord> toStop = new ArrayList<>(N);
        for (int i = 0; i < N; i++) {
            final ServiceRecord r = smap.mServicesByInstanceName.valueAt(i);
            if (uid == getServiceUid(r.serviceInfo)
                    || packageName.equals(r.serviceInfo.packageName)) {
                // If the FGS is started by temp allowlist of alarm-clock
                // (REASON_ALARM_MANAGER_ALARM_CLOCK), allow it to continue and do not stop it,
                // even the app is background-restricted.
                if (r.isForeground()
                        && r.mAllowStartForegroundAtEntering != REASON_ALARM_MANAGER_ALARM_CLOCK
                        && !isDeviceProvisioningPackageLocked(r.packageName)) {
                    toStop.add(r);
                }
            }
        }

        // Now stop them all
        final int numToStop = toStop.size();
        if (numToStop > 0 && DEBUG_FOREGROUND_SERVICE) {
            Slog.i(TAG, "Package " + packageName + "/" + uid
                    + " in FAS with foreground services");
        }
        for (int i = 0; i < numToStop; i++) {
            final ServiceRecord r = toStop.get(i);
            if (DEBUG_FOREGROUND_SERVICE) {
                Slog.i(TAG, "  Stopping fg for service " + r);
            }
            setServiceForegroundInnerLocked(r, 0, null, 0, 0,
                    0, 0, /* systemRequestedTransition= */ true);
        }
    }

    /**
     * Information about an app that is currently running one or more foreground services.
     * (This maps directly to the running apps we show in the notification.)
     */
    static final class ActiveForegroundApp {
        String mPackageName;
        int mUid;
        CharSequence mLabel;
        boolean mShownWhileScreenOn;
        boolean mAppOnTop;
        boolean mShownWhileTop;
        long mStartTime;
        long mStartVisibleTime;
        long mEndTime;
        int mNumActive;

        // Temp output of foregroundAppShownEnoughLocked
        long mHideTime;
    }

    /**
     * Information about services for a single user.
     */
    final class ServiceMap extends Handler {
        final int mUserId;
        final ArrayMap<ComponentName, ServiceRecord> mServicesByInstanceName = new ArrayMap<>();
        final ArrayMap<Intent.FilterComparison, ServiceRecord> mServicesByIntent = new ArrayMap<>();

        final ArrayList<ServiceRecord> mDelayedStartList = new ArrayList<>();
        /* XXX eventually I'd like to have this based on processes instead of services.
         * That is, if we try to start two services in a row both running in the same
         * process, this should be one entry in mStartingBackground for that one process
         * that remains until all services in it are done.
        final ArrayMap<ProcessRecord, DelayingProcess> mStartingBackgroundMap
                = new ArrayMap<ProcessRecord, DelayingProcess>();
        final ArrayList<DelayingProcess> mStartingProcessList
                = new ArrayList<DelayingProcess>();
        */

        final ArrayList<ServiceRecord> mStartingBackground = new ArrayList<>();

        final ArrayMap<String, ActiveForegroundApp> mActiveForegroundApps = new ArrayMap<>();
        final ArrayList<String> mPendingRemoveForegroundApps = new ArrayList<>();

        boolean mActiveForegroundAppsChanged;

        static final int MSG_BG_START_TIMEOUT = 1;
        static final int MSG_UPDATE_FOREGROUND_APPS = 2;
        static final int MSG_ENSURE_NOT_START_BG = 3;

        ServiceMap(Looper looper, int userId) {
            super(looper);
            mUserId = userId;
        }

        @Override
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case MSG_BG_START_TIMEOUT: {
                    synchronized (mAm) {
                        rescheduleDelayedStartsLocked();
                    }
                } break;
                case MSG_UPDATE_FOREGROUND_APPS: {
                    updateForegroundApps(this);
                } break;
                case MSG_ENSURE_NOT_START_BG: {
                    synchronized (mAm) {
                        rescheduleDelayedStartsLocked();
                    }
                } break;
            }
        }

        void ensureNotStartingBackgroundLocked(ServiceRecord r) {
            if (mStartingBackground.remove(r)) {
                if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE,
                        "No longer background starting: " + r);
                removeMessages(MSG_ENSURE_NOT_START_BG);
                Message msg = obtainMessage(MSG_ENSURE_NOT_START_BG);
                sendMessage(msg);
            }
            if (mDelayedStartList.remove(r)) {
                if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE, "No longer delaying start: " + r);
            }
        }

        void rescheduleDelayedStartsLocked() {
            removeMessages(MSG_BG_START_TIMEOUT);
            final long now = SystemClock.uptimeMillis();
            for (int i=0, N=mStartingBackground.size(); i<N; i++) {
                ServiceRecord r = mStartingBackground.get(i);
                if (r.startingBgTimeout <= now) {
                    Slog.i(TAG, "Waited long enough for: " + r);
                    mStartingBackground.remove(i);
                    N--;
                    i--;
                }
            }
            while (mDelayedStartList.size() > 0
                    && mStartingBackground.size() < mMaxStartingBackground) {
                ServiceRecord r = mDelayedStartList.remove(0);
                if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE,
                        "REM FR DELAY LIST (exec next): " + r);
                if (DEBUG_DELAYED_SERVICE) {
                    if (mDelayedStartList.size() > 0) {
                        Slog.v(TAG_SERVICE, "Remaining delayed list:");
                        for (int i=0; i<mDelayedStartList.size(); i++) {
                            Slog.v(TAG_SERVICE, "  #" + i + ": " + mDelayedStartList.get(i));
                        }
                    }
                }
                r.delayed = false;
                if (r.pendingStarts.size() <= 0) {
                    Slog.wtf(TAG, "**** NO PENDING STARTS! " + r + " startReq="
                            + r.isStartRequested() + " delayedStop=" + r.delayedStop);
                } else {
                    try {
                        final ServiceRecord.StartItem si = r.pendingStarts.get(0);
                        startServiceInnerLocked(this, si.intent, r, false, true, si.callingId,
                                si.callingPid, si.mCallingProcessName, si.mCallingProcessState,
                                r.isStartRequested(), si.mCallingPackageName);
                    } catch (TransactionTooLargeException e) {
                        // Ignore, nobody upstack cares.
                    }
                }
            }
            if (mStartingBackground.size() > 0) {
                ServiceRecord next = mStartingBackground.get(0);
                long when = next.startingBgTimeout > now ? next.startingBgTimeout : now;
                if (DEBUG_DELAYED_SERVICE) Slog.v(TAG_SERVICE, "Top bg start is " + next
                        + ", can delay others up to " + when);
                Message msg = obtainMessage(MSG_BG_START_TIMEOUT);
                sendMessageAtTime(msg, when);
            }
        }
    }

    public ActiveServices(ActivityManagerService service) {
        mAm = service;
        int maxBg = 0;
        try {
            maxBg = Integer.parseInt(SystemProperties.get("ro.config.max_starting_bg", "0"));
        } catch(RuntimeException e) {
        }
        mMaxStartingBackground = maxBg > 0
                ? maxBg : ActivityManager.isLowRamDeviceStatic() ? 1 : 8;

        final IBinder b = ServiceManager.getService(Context.PLATFORM_COMPAT_SERVICE);
        mFGSLogger = new ForegroundServiceTypeLoggerModule();
        mActiveServiceAnrTimer =
                new ProcessAnrTimer(
                        service,
                        ActivityManagerService.SERVICE_TIMEOUT_MSG,
                        "SERVICE_TIMEOUT",
                        new AnrTimer.Args()
                                .longMethodTracing(Flags.enableLongMethodTracingOnAnrTimer())
                                .anrWarning(android.app.Flags.enableAnrWarningCallback())
                                .anrWarningMessageId(
                                        ActivityManagerService.SERVICE_TIMEOUT_WARNING_MSG));
        mShortFGSAnrTimer =
                new ServiceAnrTimer(
                        service,
                        ActivityManagerService.SERVICE_SHORT_FGS_ANR_TIMEOUT_MSG,
                        "SHORT_FGS_TIMEOUT",
                        new AnrTimer.Args()
                                .longMethodTracing(Flags.enableLongMethodTracingOnAnrTimer())
                                .anrWarning(android.app.Flags.enableAnrWarningCallback())
                                .anrWarningMessageId(
                                        ActivityManagerService
                                                .SERVICE_SHORT_FGS_ANR_TIMEOUT_WARNING_MSG));
        mServiceFGAnrTimer =
                new ServiceAnrTimer(
                        service,
                        ActivityManagerService.SERVICE_FOREGROUND_TIMEOUT_MSG,
                        "SERVICE_FOREGROUND_TIMEOUT",
                        new AnrTimer.Args()
                                .extend(true)
                                .longMethodTracing(Flags.enableLongMethodTracingOnAnrTimer())
                                .anrWarning(android.app.Flags.enableAnrWarningCallback())
                                .anrWarningMessageId(
                                        ActivityManagerService
                                                .SERVICE_FOREGROUND_TIMEOUT_ANR_WARNING_MSG));
    }

    void systemServicesReady() {
        getAppStateTracker().addBackgroundRestrictedAppListener(new BackgroundRestrictedListener());
        mAppWidgetManagerInternal = LocalServices.getService(AppWidgetManagerInternal.class);
        setAllowListWhileInUsePermissionInFgs();
        initSystemExemptedFgsTypePermission();
        initMediaProjectFgsTypeCustomPermission();
        mPccSandboxManagerInternal = LocalServices.getService(PccSandboxManagerInternal.class);
        mPackageMonitor.register(mAm.mContext, mAm.mHandler.getLooper(), UserHandle.ALL, false);
    }

    private AppStateTracker getAppStateTracker() {
        if (mAppStateTracker == null) {
            mAppStateTracker = LocalServices.getService(AppStateTracker.class);
        }
        return mAppStateTracker;
    }

    private void setAllowListWhileInUsePermissionInFgs() {
        final String attentionServicePackageName =
                mAm.mContext.getPackageManager().getAttentionServicePackageName();
        if (!TextUtils.isEmpty(attentionServicePackageName)) {
            mAllowListWhileInUsePermissionInFgs.add(attentionServicePackageName);
        }
        final String systemCaptionsServicePackageName =
                mAm.mContext.getPackageManager().getSystemCaptionsServicePackageName();
        if (!TextUtils.isEmpty(systemCaptionsServicePackageName)) {
            mAllowListWhileInUsePermissionInFgs.add(systemCaptionsServicePackageName);
        }
    }

    @GuardedBy("mAm")
    ServiceRecord getServiceByNameLocked(ComponentName name, int callingUser) {
        // TODO: Deal with global services
        if (DEBUG_MU)
            Slog.v(TAG_MU, "getServiceByNameLocked(" + name + "), callingUser = " + callingUser);
        return getServiceMapLocked(callingUser).mServicesByInstanceName.get(name);
    }

    @GuardedBy("mAm")
    boolean hasBackgroundServicesLocked(int callingUser) {
        ServiceMap smap = mServiceMap.get(callingUser);
        return smap != null ? smap.mStartingBackground.size() >= mMaxStartingBackground : false;
    }

    @GuardedBy("mAm")
    boolean hasForegroundServiceNotificationLocked(String pkg, int userId, String channelId) {
        final ServiceMap smap = mServiceMap.get(userId);
        if (smap != null) {
            for (int i = 0; i < smap.mServicesByInstanceName.size(); i++) {
                final ServiceRecord sr = smap.mServicesByInstanceName.valueAt(i);
                if (sr.appInfo.packageName.equals(pkg) && sr.isForeground()) {
                    if (sr.foregroundNoti != null
                            && Objects.equals(sr.foregroundNoti.getChannelId(), channelId)) {
                        if (DEBUG_FOREGROUND_SERVICE) {
                            Slog.d(TAG_SERVICE, "Channel u" + userId + "/pkg=" + pkg
                                    + "/channelId=" + channelId
                                    + " has fg service notification");
                        }
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @GuardedBy("mAm")
    private ServiceMap getServiceMapLocked(int callingUser) {
        ServiceMap smap = mServiceMap.get(callingUser);
        if (smap == null) {
            smap = new ServiceMap(mAm.mHandler.getLooper(), callingUser);
            mServiceMap.put(callingUser, smap);
        }
        return smap;
    }

    @GuardedBy("mAm")
    ArrayMap<ComponentName, ServiceRecord> getServicesLocked(int callingUser) {
        return getServiceMapLocked(callingUser).mServicesByInstanceName;
    }

    private boolean appRestrictedAnyInBackground(final int uid, final String packageName) {
        final AppStateTracker appStateTracker = getAppStateTracker();
        if (appStateTracker != null) {
            return appStateTracker.isAppBackgroundRestricted(uid, packageName);
        }
        return false;
    }

    static String getProcessNameForService(ServiceInfo sInfo, ComponentName name,
            String callingPackage, String instanceName, boolean isSdkSandbox,
            boolean inSharedIsolatedProcess, boolean inPrivateSharedIsolatedProcess) {
        if (isSdkSandbox) {
            // For SDK sandbox, the process name is passed in as the instanceName
            return instanceName;
        }

        String processName = sInfo.processName;
        if ((sInfo.flags & ServiceInfo.FLAG_EXTERNAL_SERVICE) != 0
                && Flags.prependClientPackageToExternalServiceProcessName()) {
            // For external services, prepend the client package name
            processName = callingPackage + ":" + processName;
        }

        if ((sInfo.flags & ServiceInfo.FLAG_ISOLATED_PROCESS) == 0
                || (inPrivateSharedIsolatedProcess && !isDefaultProcessService(sInfo))) {
            // For regular processes, or private package-shared isolated processes, just the name
            // in sInfo
            return processName;
        }

        // Isolated processes remain.
        if (inSharedIsolatedProcess) {
            // Shared isolated processes are scoped to the calling package
            return callingPackage + ":ishared:" + instanceName;
        } else {
            return processName + ":" + name.getClassName();
        }
    }

    private static boolean isDefaultProcessService(ServiceInfo serviceInfo) {
        return serviceInfo.applicationInfo.processName.equals(serviceInfo.processName);
    }

    private static void traceInstant(@NonNull String message, @NonNull ServiceRecord service) {
        if (!Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
            return;
        }
        final String serviceName = (service.getComponentName() != null)
                ? service.getComponentName().toShortString() : "(?)";
        Trace.instant(Trace.TRACE_TAG_ACTIVITY_MANAGER, message + serviceName);
    }

    private static void traceInstantFgs(@NonNull String message, @NonNull ServiceRecord service) {
        if (!Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
            return;
        }
        final String serviceName = (service.getComponentName() != null)
                ? service.getComponentName().toShortString() : "(?)";
        Trace.instant(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                message + serviceName + "; fgsType: " + service.getForegroundServiceType());
    }

    @GuardedBy("mAm")
    ComponentName startServiceLocked(IApplicationThread caller, Intent service, String resolvedType,
            int callingPid, int callingUid, boolean fgRequired, String callingPackage,
            @Nullable String callingFeatureId, final int userId, boolean isSdkSandboxService,
            int sdkSandboxClientAppUid, String sdkSandboxClientAppPackage, String instanceName)
            throws TransactionTooLargeException {
        return startServiceLocked(caller, service, resolvedType, callingPid, callingUid, fgRequired,
                callingPackage, callingFeatureId, userId, BackgroundStartPrivileges.NONE,
                isSdkSandboxService, sdkSandboxClientAppUid, sdkSandboxClientAppPackage,
                instanceName);
    }

    @GuardedBy("mAm")
    ComponentName startServiceLocked(IApplicationThread caller, Intent service, String resolvedType,
            int callingPid, int callingUid, boolean fgRequired,
            String callingPackage, @Nullable String callingFeatureId, final int userId,
            BackgroundStartPrivileges backgroundStartPrivileges)
            throws TransactionTooLargeException {
        return startServiceLocked(caller, service, resolvedType, callingPid, callingUid, fgRequired,
                callingPackage, callingFeatureId, userId, backgroundStartPrivileges,
                false /* isSdkSandboxService */, INVALID_UID, null, null);
    }

    @GuardedBy("mAm")
    ComponentName startServiceLocked(IApplicationThread caller, Intent service, String resolvedType,
            int callingPid, int callingUid, boolean fgRequired,
            String callingPackage, @Nullable String callingFeatureId,
            @CanBeCURRENT @UserIdInt final int userId,
            BackgroundStartPrivileges backgroundStartPrivileges, boolean isSdkSandboxService,
            int sdkSandboxClientAppUid, String sdkSandboxClientAppPackage, String instanceName)
            throws TransactionTooLargeException {
        if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE, "startService: " + service
                + " type=" + resolvedType + " args=" + service.getExtras());

        final boolean callerFg;
        if (caller != null) {
            final ProcessRecord callerApp = mAm.getRecordForAppLOSP(caller);
            if (callerApp == null) {
                throw new SecurityException(
                        "Unable to find app for caller " + caller
                        + " (pid=" + callingPid
                        + ") when starting service " + service);
            }
            callerFg = callerApp.getSetSchedGroup() != SCHED_GROUP_BACKGROUND;
        } else {
            callerFg = true;
        }

        ServiceLookupResult res = retrieveServiceLocked(service, instanceName, isSdkSandboxService,
                sdkSandboxClientAppUid, sdkSandboxClientAppPackage, resolvedType, callingPackage,
                callingPid, callingUid, userId, true, callerFg, false, false, null, false, false);
        if (res == null) {
            return null;
        }
        if (res.record == null) {
            return new ComponentName("!", res.permission != null
                    ? res.permission : "private to package");
        }

        ServiceRecord r = res.record;

        traceInstant("startService(): ", r);

        // Note, when startService() or startForegroundService() is called on an already
        // running SHORT_SERVICE FGS, the call will succeed (i.e. we won't throw
        // ForegroundServiceStartNotAllowedException), even when the service is already timed
        // out. This is because these APIs will essentially only change the "started" state
        // of the service, and it won't affect "the foreground-ness" of the service, or the type
        // of the FGS.
        // However, this call will still _not_ extend the SHORT_SERVICE timeout either.
        // Also, if the app tries to change the type of the FGS later (using
        // Service.startForeground()), at that point we will consult the BFSL check and the timeout
        // and make the necessary decisions.
        setFgsRestrictionLocked(callingPackage, callingPid, callingUid, service, r,
                backgroundStartPrivileges, false /* isBindService */);

        if (!mAm.mUserController.exists(r.userId)) {
            Slog.w(TAG, "Trying to start service with non-existent user! " + r.userId);
            return null;
        }

        // For the SDK sandbox, we start the service on behalf of the client app.
        final int appUid = isSdkSandboxService ? sdkSandboxClientAppUid : getServiceUid(r);
        final String appPackageName =
                isSdkSandboxService ? sdkSandboxClientAppPackage : r.packageName;
        int appTargetSdkVersion = r.appInfo.targetSdkVersion;
        if (isSdkSandboxService) {
            try {
                appTargetSdkVersion = AppGlobals.getPackageManager().getApplicationInfo(
                        appPackageName, ActivityManagerService.STOCK_PM_FLAGS,
                        userId).targetSdkVersion;
            } catch (RemoteException ignored) {
            }
        }

        // If we're starting indirectly (e.g. from PendingIntent), figure out whether
        // we're launching into an app in a background state.  This keys off of the same
        // idleness state tracking as e.g. O+ background service start policy.
        final boolean bgLaunch = !mAm.isUidActiveLOSP(appUid);

        // If the app has strict background restrictions, we treat any bg service
        // start analogously to the legacy-app forced-restrictions case, regardless
        // of its target SDK version.
        boolean forcedStandby = false;
        if (bgLaunch
                && appRestrictedAnyInBackground(appUid, appPackageName)
                && !isTempAllowedByAlarmClock(appUid)
                && !isDeviceProvisioningPackageLocked(appPackageName)) {
            if (DEBUG_FOREGROUND_SERVICE) {
                Slog.d(TAG, "Forcing bg-only service start only for " + r.shortInstanceName
                        + " : bgLaunch=" + bgLaunch + " callerFg=" + callerFg);
            }
            forcedStandby = true;
        }

        if (fgRequired) {
            boolean isBgFgsRestrictionEnabledForService =  isBgFgsRestrictionEnabled(r, callingUid);
            logFgsBackgroundStart(r, isBgFgsRestrictionEnabledForService);
            if (!r.isFgsAllowedStart() && isBgFgsRestrictionEnabledForService) {
                final String msg = "startForegroundService() not allowed: "
                        + "service "
                        + r.shortInstanceName;
                Slog.w(TAG, msg + (r.mInfoAllowStartForeground != null
                        ? "; " + r.mInfoAllowStartForeground : ""));
                showFgsBgRestrictedNotificationLocked(r);
                logFGSStateChangeLocked(r,
                        FOREGROUND_SERVICE_STATE_CHANGED__STATE__DENIED,
                        0, FGS_STOP_REASON_UNKNOWN, FGS_TYPE_POLICY_CHECK_UNKNOWN,
                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_NA,
                        false /* fgsRestrictionRecalculated */
                );
                if (CompatChanges.isChangeEnabled(FGS_START_EXCEPTION_CHANGE_ID, callingUid)) {
                    throw new ForegroundServiceStartNotAllowedException(msg);
                }
                return null;
            }
        }

        // If this is a direct-to-foreground start, make sure it is allowed as per the app op.
        boolean forceSilentAbort = false;
        if (fgRequired) {
            final int mode = mAm.getAppOpsManager().checkOpNoThrow(
                    AppOpsManager.OP_START_FOREGROUND, appUid, appPackageName);
            switch (mode) {
                case AppOpsManager.MODE_ALLOWED:
                case AppOpsManager.MODE_DEFAULT:
                    // All okay.
                    break;
                case AppOpsManager.MODE_IGNORED:
                    // Not allowed, fall back to normal start service, failing siliently
                    // if background check restricts that.
                    Slog.w(TAG, "startForegroundService not allowed due to app op: service "
                            + service + " to " + r.shortInstanceName
                            + " from pid=" + callingPid + " uid=" + callingUid
                            + " pkg=" + callingPackage);
                    fgRequired = false;
                    forceSilentAbort = true;
                    break;
                default:
                    return new ComponentName("!!", "foreground not allowed as per app op");
            }
        }

        // If this isn't a direct-to-foreground start, check our ability to kick off an
        // arbitrary service.
        if (forcedStandby || (!r.isStartRequested() && !fgRequired)) {
            // Before going further -- if this app is not allowed to start services in the
            // background, then at this point we aren't going to let it period.
            final int allowed = mAm.getAppStartModeLOSP(appUid, appPackageName, appTargetSdkVersion,
                    callingPid, false, false, forcedStandby);
            if (allowed != ActivityManager.APP_START_MODE_NORMAL) {
                Slog.w(TAG, "Background start not allowed: service "
                        + service + " to " + r.shortInstanceName
                        + " from pid=" + callingPid + " uid=" + callingUid
                        + " pkg=" + callingPackage + " startFg?=" + fgRequired);
                if (allowed == ActivityManager.APP_START_MODE_DELAYED || forceSilentAbort) {
                    // In this case we are silently disabling the app, to disrupt as
                    // little as possible existing apps.
                    return null;
                }
                if (forcedStandby) {
                    // This is an O+ app, but we might be here because the user has placed
                    // it under strict background restrictions.  Don't punish the app if it's
                    // trying to do the right thing but we're denying it for that reason.
                    if (fgRequired) {
                        if (DEBUG_BACKGROUND_CHECK) {
                            Slog.v(TAG, "Silently dropping foreground service launch due to FAS");
                        }
                        return null;
                    }
                }
                // This app knows it is in the new model where this operation is not
                // allowed, so tell it what has happened.
                UidRecord uidRec = mAm.mProcessList.getUidRecordLOSP(appUid);
                return new ComponentName("?", "app is in background uid " + uidRec);
            }
        }

        // At this point we've applied allowed-to-start policy based on whether this was
        // an ordinary startService() or a startForegroundService().  Now, only require that
        // the app follow through on the startForegroundService() -> startForeground()
        // contract if it actually targets O+.
        if (appTargetSdkVersion < Build.VERSION_CODES.O && fgRequired) {
            if (DEBUG_BACKGROUND_CHECK || DEBUG_FOREGROUND_SERVICE) {
                Slog.i(TAG, "startForegroundService() but host targets "
                        + appTargetSdkVersion + " - not requiring startForeground()");
            }
            fgRequired = false;
        }

        final ProcessRecord callingApp;
        synchronized (mAm.mPidsSelfLocked) {
            callingApp = mAm.mPidsSelfLocked.get(callingPid);
        }
        final String callingProcessName = callingApp != null
                ? callingApp.processName : callingPackage;
        final int callingProcessState =
                callingApp != null && callingApp.getThread() != null && !callingApp.isKilled()
                ? callingApp.getProcState() : ActivityManager.PROCESS_STATE_UNKNOWN;
        r.updateProcessStateOnRequest();

        // The package could be frozen (meaning it's doing surgery), defer the actual
        // start until the package is unfrozen.
        if (deferServiceBringupIfFrozenLocked(r, service, callingPackage, callingFeatureId,
                callingUid, callingPid, callingProcessName,
                callingProcessState, fgRequired, callerFg, userId,
                backgroundStartPrivileges, false, null)) {
            return null;
        }

        // If permissions need a review before any of the app components can run,
        // we do not start the service and launch a review activity if the calling app
        // is in the foreground passing it a pending intent to start the service when
        // review is completed.

        // XXX This is not dealing with fgRequired!
        if (!requestStartTargetPermissionsReviewIfNeededLocked(r, callingPackage, callingFeatureId,
                callingUid, callingPid, service, callerFg, userId, false, null)) {
            return null;
        }

        // If what the client try to start/connect was an alias, then we need to return the
        // alias component name to the client, not the "target" component name, which is
        // what realResult contains.
        final ComponentName realResult =
                startServiceInnerLocked(r, service, callingUid, callingPid,
                        callingProcessName, callingProcessState,
                        fgRequired, callerFg,
                        backgroundStartPrivileges, callingPackage);
        if (res.aliasComponent != null
                && !realResult.getPackageName().startsWith("!")
                && !realResult.getPackageName().startsWith("?")) {
            return res.aliasComponent;
        } else {
            return realResult;
        }
    }

    private boolean shouldAllowBootCompletedStart(ServiceRecord r, int foregroundServiceType) {
        @PowerExemptionManager.ReasonCode final int fgsStartReasonCode = r.getFgsAllowStart();
        if (CompatChanges.isChangeEnabled(FGS_BOOT_COMPLETED_RESTRICTIONS, getServiceUid(r))
                && fgsStartReasonCode == PowerExemptionManager.REASON_BOOT_COMPLETED) {
            // Filter through types
            return ((foregroundServiceType & mAm.mConstants.FGS_BOOT_COMPLETED_ALLOWLIST) != 0);
        }
        // Not BOOT_COMPLETED
        return true;
    }

    @GuardedBy("mAm")
    private ComponentName startServiceInnerLocked(ServiceRecord r, Intent service,
            int callingUid, int callingPid, String callingProcessName,
            int callingProcessState, boolean fgRequired, boolean callerFg,
            BackgroundStartPrivileges backgroundStartPrivileges, String callingPackage)
            throws TransactionTooLargeException {
        NeededUriGrants neededGrants = mAm.mUgmInternal.checkGrantUriPermissionFromIntent(
                service, callingUid, r.packageName, r.userId);
        if (unscheduleServiceRestartLocked(r, callingUid, false)) {
            if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "START SERVICE WHILE RESTART PENDING: " + r);
        }
        final boolean wasStartRequested = r.isStartRequested();
        mAm.mProcessStateController.setServiceLastActivityTime(r, SystemClock.uptimeMillis());
        mAm.mProcessStateController.setStartRequested(r, true);
        r.delayedStop = false;
        r.fgRequired = fgRequired;

        r.pendingStarts.add(new ServiceRecord.StartItem(r, false, r.makeNextStartId(), service,
                neededGrants, callingUid, callingPid, callingProcessName, callingPackage,
                callingProcessState));

        // We want to allow scheduling user-initiated jobs when the app is running a
        // foreground service that was started in the same conditions that allows for scheduling
        // UI jobs. More explicitly, we want to allow scheduling UI jobs when the app is running
        // an FGS that started when the app was in the TOP or a BAL-approved state.
        final boolean isFgs = r.isForeground() || r.fgRequired;
        if (isFgs) {
            // As of Android UDC, the conditions required for the while-in-use permissions
            // are the same conditions that we want, so we piggyback on that logic.
            // Use that as a shortcut if possible to avoid having to recheck all the conditions.
            final boolean whileInUseAllowsUiJobScheduling =
                    ActivityManagerService.doesReasonCodeAllowSchedulingUserInitiatedJobs(
                            r.getFgsAllowWiu_forStart(), callingUid);
            r.updateAllowUiJobScheduling(whileInUseAllowsUiJobScheduling
                    || mAm.canScheduleUserInitiatedJobs(callingUid, callingPid, callingPackage));
        } else {
            r.updateAllowUiJobScheduling(false);
        }

        if (fgRequired) {
            // We are now effectively running a foreground service.
            synchronized (mAm.mProcessStats.mLock) {
                final ServiceState stracker = r.getTracker();
                if (stracker != null) {
                    stracker.setForeground(true, mAm.mProcessStats.getMemFactorLocked(),
                            SystemClock.uptimeMillis()); // Use current time, not lastActivity.
                }
            }
            mAm.mAppOpsService.startOperation(AppOpsManager.getToken(mAm.mAppOpsService),
                    AppOpsManager.OP_START_FOREGROUND, getServiceUid(r), r.packageName, null,
                    true, false, null, false, AppOpsManager.ATTRIBUTION_FLAGS_NONE,
                    AppOpsManager.ATTRIBUTION_CHAIN_ID_NONE);
        }

        final ServiceMap smap = getServiceMapLocked(r.userId);
        boolean addToStarting = false;
        if (!callerFg && !fgRequired && r.getHostProcess() == null
                && mAm.mUserController.hasStartedUserState(r.userId)) {
            ProcessRecord proc = mAm.getProcessRecordLocked(r.processName, getServiceUid(r));
            if (proc == null || proc.getProcState() > PROCESS_STATE_RECEIVER) {
                // If this is not coming from a foreground caller, then we may want
                // to delay the start if there are already other background services
                // that are starting.  This is to avoid process start spam when lots
                // of applications are all handling things like connectivity broadcasts.
                // We only do this for cached processes, because otherwise an application
                // can have assumptions about calling startService() for a service to run
                // in its own process, and for that process to not be killed before the
                // service is started.  This is especially the case for receivers, which
                // may start a service in onReceive() to do some additional work and have
                // initialized some global state as part of that.
                if (DEBUG_DELAYED_SERVICE) Slog.v(TAG_SERVICE, "Potential start delay of "
                        + r + " in " + proc);
                if (r.delayed) {
                    // This service is already scheduled for a delayed start; just leave
                    // it still waiting.
                    if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE, "Continuing to delay: " + r);
                    return r.name;
                }
                if (smap.mStartingBackground.size() >= mMaxStartingBackground) {
                    // Something else is starting, delay!
                    Slog.i(TAG_SERVICE, "Delaying start of: " + r);
                    smap.mDelayedStartList.add(r);
                    r.delayed = true;
                    return r.name;
                }
                if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE, "Not delaying: " + r);
                addToStarting = true;
            } else if (proc.getProcState() >= ActivityManager.PROCESS_STATE_SERVICE) {
                // We slightly loosen when we will enqueue this new service as a background
                // starting service we are waiting for, to also include processes that are
                // currently running other services or receivers.
                addToStarting = true;
                if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE,
                        "Not delaying, but counting as bg: " + r);
            } else if (DEBUG_DELAYED_STARTS) {
                StringBuilder sb = new StringBuilder(128);
                sb.append("Not potential delay (state=").append(proc.getProcState())
                        .append(' ').append(proc.getAdjType());
                String reason = proc.makeAdjReason();
                if (reason != null) {
                    sb.append(' ');
                    sb.append(reason);
                }
                sb.append("): ");
                sb.append(r.toString());
                Slog.v(TAG_SERVICE, sb.toString());
            }
        } else if (DEBUG_DELAYED_STARTS) {
            if (callerFg || fgRequired) {
                Slog.v(TAG_SERVICE, "Not potential delay (callerFg=" + callerFg + " uid="
                        + callingUid + " pid=" + callingPid + " fgRequired=" + fgRequired + "): " + r);
            } else if (r.getHostProcess() != null) {
                Slog.v(TAG_SERVICE, "Not potential delay (cur app=" + r.getHostProcess() + "): "
                        + r);
            } else {
                Slog.v(TAG_SERVICE,
                        "Not potential delay (user " + r.userId + " not started): " + r);
            }
        }
        if (backgroundStartPrivileges.allowsAny()) {
            r.allowBgActivityStartsOnServiceStart(backgroundStartPrivileges);
        }
        ComponentName cmp = startServiceInnerLocked(smap, service, r, callerFg, addToStarting,
                callingUid, callingPid, callingProcessName, callingProcessState, wasStartRequested,
                callingPackage);
        return cmp;
    }

    @GuardedBy("mAm")
    private boolean requestStartTargetPermissionsReviewIfNeededLocked(ServiceRecord r,
            String callingPackage, @Nullable String callingFeatureId, int callingUid,
            int callingPid, Intent service, boolean callerFg, final int userId,
            final boolean isBinding, final IServiceConnection connection) {
        if (!mAm.getPackageManagerInternal().isPermissionsReviewRequired(r.packageName, r.userId)) {
            // No need for review.
            return true;
        }

        // Show a permission review UI only for starting/binding from a foreground app
        if (!callerFg) {
            Slog.w(TAG, "u" + r.userId
                    + (isBinding ? " Binding" : " Starting") + " a service in package"
                    + r.packageName + " requires a permissions review");
            return false;
        }

        final Intent intent = new Intent(Intent.ACTION_REVIEW_PERMISSIONS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        intent.putExtra(Intent.EXTRA_PACKAGE_NAME, r.packageName);

        if (isBinding) {
            RemoteCallback callback = new RemoteCallback(
                    result -> completeBindServicePermissionReview(r, service, callerFg,
                            connection, callingUid, callingPid));
            intent.putExtra(Intent.EXTRA_REMOTE_CALLBACK, callback);
        } else { // Starting a service
            IIntentSender target = mAm.mPendingIntentController.getIntentSender(
                    ActivityManager.INTENT_SENDER_SERVICE, callingPackage, callingFeatureId,
                    callingUid, userId, null, null, 0, new Intent[]{service},
                    new String[]{service.resolveType(mAm.mContext.getContentResolver())},
                    PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_ONE_SHOT
                    | PendingIntent.FLAG_IMMUTABLE, null);
            intent.putExtra(Intent.EXTRA_INTENT, new IntentSender(target));
        }

        if (DEBUG_PERMISSIONS_REVIEW) {
            Slog.i(TAG, "u" + r.userId + " Launching permission review for package "
                    + r.packageName);
        }

        mAm.mHandler.post(() -> mAm.mContext.startActivityAsUser(intent, new UserHandle(userId)));

        return false;
    }

    /**
     * Complete the binding to service after the user prompted permission review.
     * If the permission review requirement has not been clear by user action, the binding will
     * fail.
     */
    private void completeBindServicePermissionReview(ServiceRecord r, Intent service,
            boolean callerFg, IServiceConnection connection, int callingUid, int callingPid) {
        synchronized (mAm) {
            final long identity = mAm.mInjector.clearCallingIdentity();
            try {
                if (!mPendingServices.contains(r)) {
                    // Pending service record does not exist, service bind request no longer valid.
                    return;
                }
                if (mAm.getPackageManagerInternal().isPermissionsReviewRequired(r.packageName,
                        r.userId)) {
                    // Review requirement not cleared, unbind because the user didn't approve.
                    unbindServiceLocked(connection, callingUid, callingPid);
                    return;
                }

                // Permission Review cleared, complete the service bind.
                try (var unused = mAm.mProcessStateController
                        .startServiceBatchSession(
                        OOM_ADJ_REASON_START_SERVICE)) {
                    bringUpServiceLocked(r,
                            service.getFlags(),
                            callerFg,
                            false /* whileRestarting */,
                            false /* permissionsReviewRequired */,
                            false /* packageFrozen */,
                            true /* enqueueOomAdj */,
                            SERVICE_BIND_OOMADJ_POLICY_LEGACY);
                } catch (RemoteException e) {
                    /* ignore - local call */
                } finally {
                    if (Flags.pscBatchServiceUpdates()) {
                        // Do nothing. The ProcessStateController
                        // BatchSession close would have triggered
                        // the update.
                    } else {
                        /* Will be a no-op if nothing pending */
                        mAm.updateOomAdjPendingTargetsLocked(
                                OOM_ADJ_REASON_START_SERVICE);
                    }
                }
            } finally {
                mAm.mInjector.restoreCallingIdentity(identity);
            }
        }
    }

    /**
     * Defer the service starting/binding until the package is unfrozen, if it's currently frozen.
     *
     * @return {@code true} if the binding is deferred because it's frozen.
     */
    @GuardedBy("mAm")
    private boolean deferServiceBringupIfFrozenLocked(ServiceRecord s, Intent serviceIntent,
            String callingPackage, @Nullable String callingFeatureId,
            int callingUid, int callingPid, String callingProcessName,
            int callingProcessState, boolean fgRequired, boolean callerFg, int userId,
            BackgroundStartPrivileges backgroundStartPrivileges,
            boolean isBinding, IServiceConnection connection) {
        final PackageManagerInternal pm = mAm.getPackageManagerInternal();
        final boolean frozen = pm.isPackageFrozen(s.packageName, callingUid, s.userId);
        if (!frozen) {
            // Not frozen, it's okay to go
            return false;
        }
        ArrayList<Runnable> curPendingBringups = mPendingBringups.get(s);
        if (curPendingBringups == null) {
            curPendingBringups = new ArrayList<>();
            mPendingBringups.put(s, curPendingBringups);
        }
        curPendingBringups.add(new Runnable() {
            @Override
            public void run() {
                synchronized (mAm) {
                    if (!mPendingBringups.containsKey(s)) {
                        return;
                    }
                    // binding request is still valid, so hook them up.
                    // Before doing so, check if it requires a permission review.
                    if (!requestStartTargetPermissionsReviewIfNeededLocked(s,
                                callingPackage, callingFeatureId, callingUid, callingPid,
                                serviceIntent, callerFg, userId, isBinding, connection)) {
                        // Let's wait for the user approval.
                        return;
                    }
                    if (isBinding) {
                        try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                                OOM_ADJ_REASON_START_SERVICE)) {
                            bringUpServiceLocked(s, serviceIntent.getFlags(), callerFg,
                                    false /* whileRestarting */,
                                    false /* permissionsReviewRequired */,
                                    false /* packageFrozen */,
                                    true /* enqueueOomAdj */,
                                    SERVICE_BIND_OOMADJ_POLICY_LEGACY);
                        } catch (TransactionTooLargeException e) {
                            /* ignore - local call */
                        } finally {
                            if (Flags.pscBatchServiceUpdates()) {
                                // Do nothing. The ProcessStateController BatchSession close
                                // would have triggered the update.
                            } else {
                                /* Will be a no-op if nothing pending */
                                mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_START_SERVICE);
                            }
                        }
                    } else { // Starting a service
                        try {
                            startServiceInnerLocked(s, serviceIntent, callingUid, callingPid,
                                    callingProcessName, callingProcessState, fgRequired, callerFg,
                                    backgroundStartPrivileges, callingPackage);
                        } catch (TransactionTooLargeException e) {
                            /* ignore - local call */
                        }
                    }
                }
            }
        });
        return true;
    }

    @GuardedBy("mAm")
    void schedulePendingServiceStartLocked(String packageName, int userId) {
        int totalPendings = mPendingBringups.size();
        for (int i = totalPendings - 1; i >= 0 && totalPendings > 0;) {
            final ServiceRecord r = mPendingBringups.keyAt(i);
            if (r.userId != userId || !TextUtils.equals(r.packageName, packageName)) {
                i--;
                continue;
            }
            final ArrayList<Runnable> curPendingBringups = mPendingBringups.valueAt(i);
            if (curPendingBringups != null) {
                for (int j = curPendingBringups.size() - 1; j >= 0; j--) {
                    curPendingBringups.get(j).run();
                }
                curPendingBringups.clear();
            }
            // Now, how many remaining ones we have after calling into above runnables
            final int curTotalPendings = mPendingBringups.size();
            // Don't call removeAt() here, as it could have been removed already by above runnables
            mPendingBringups.remove(r);
            if (totalPendings != curTotalPendings) {
                // Okay, within the above Runnable.run(), the mPendingBringups is altered.
                // Restart the loop, it won't call into those finished runnables
                // since we've cleared the curPendingBringups above.
                totalPendings = mPendingBringups.size();
                i = totalPendings - 1;
            } else {
                totalPendings = mPendingBringups.size();
                i--;
            }
        }
    }

    @GuardedBy("mAm")
    ComponentName startServiceInnerLocked(ServiceMap smap, Intent service, ServiceRecord r,
            boolean callerFg, boolean addToStarting, int callingUid, int callingPid,
            String callingProcessName, int callingProcessState, boolean wasStartRequested,
            String callingPackage) throws TransactionTooLargeException {
        synchronized (mAm.mProcessStats.mLock) {
            final ServiceState stracker = r.getTracker();
            if (stracker != null) {
                stracker.setStarted(true, mAm.mProcessStats.getMemFactorLocked(),
                        SystemClock.uptimeMillis()); // Use current time, not lastActivity.
            }
        }
        r.callStart = false;

        final int uid = getServiceUid(r);
        final String packageName = r.name.getPackageName();
        final String serviceName = r.name.getClassName();
        FrameworkStatsLog.write(FrameworkStatsLog.SERVICE_STATE_CHANGED, uid, packageName,
                serviceName, FrameworkStatsLog.SERVICE_STATE_CHANGED__STATE__START);
        mAm.mBatteryStatsService.noteServiceStartRunning(uid, packageName, serviceName);
        final ProcessRecord hostApp = r.getHostProcess();
        final boolean wasStopped = hostApp == null ? r.appInfo.isStopped() : false;
        final boolean firstLaunch = hostApp == null ? r.appInfo.isNotLaunched() : false;


        try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_START_SERVICE)) {
            String error = bringUpServiceLocked(r, service.getFlags(), callerFg,
                    false /* whileRestarting */,
                    false /* permissionsReviewRequired */,
                    false /* packageFrozen */,
                    true /* enqueueOomAdj */,
                    SERVICE_BIND_OOMADJ_POLICY_LEGACY);
            if (Flags.pscBatchServiceUpdates()) {
                // Do nothing. The ProcessStateController BatchSession close
                // would have triggered the update.
            } else {
                /* Will be a no-op if nothing pending */
                mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_START_SERVICE);
            }
            if (error != null) {
                return new ComponentName("!!", error);
            }
        }

        final int packageState = wasStopped
                ? SERVICE_REQUEST_EVENT_REPORTED__PACKAGE_STOPPED_STATE__PACKAGE_STATE_STOPPED
                : SERVICE_REQUEST_EVENT_REPORTED__PACKAGE_STOPPED_STATE__PACKAGE_STATE_NORMAL;
        if (DEBUG_PROCESSES) {
            Slog.d(TAG, "Logging startService for " + packageName + ", stopped="
                    + wasStopped + ", firstLaunch=" + firstLaunch + ", intent=" + service
                    + ", r.app=" + r.getHostProcess());
        }
        FrameworkStatsLog.write(SERVICE_REQUEST_EVENT_REPORTED, uid, callingUid,
                service.getAction(),
                SERVICE_REQUEST_EVENT_REPORTED__REQUEST_TYPE__START, false,
                r.getHostProcess() == null || r.getHostProcess().getThread() == null
                ? SERVICE_REQUEST_EVENT_REPORTED__PROC_START_TYPE__PROCESS_START_TYPE_COLD
                : (wasStartRequested || !r.getConnections().isEmpty()
                ? SERVICE_REQUEST_EVENT_REPORTED__PROC_START_TYPE__PROCESS_START_TYPE_HOT
                : SERVICE_REQUEST_EVENT_REPORTED__PROC_START_TYPE__PROCESS_START_TYPE_WARM),
                getShortProcessNameForStats(callingUid, callingProcessName),
                getShortServiceNameForStats(r),
                packageState,
                packageName,
                callingPackage,
                callingProcessState,
                r.mProcessStateOnRequest,
                firstLaunch,
                0L /* TODO: stoppedDuration */);

        final long combinedFlags = r.getCombinedServiceBindFlags();
        PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "service_start")
                .usingProcessNamedTrack(
                        SERVICE_STATE_TRACK_NAME.hashCode(), SERVICE_STATE_TRACK_NAME)
                .beginProto()
                .beginNested(SERVICE_STATE_CHANGED_EVENT)
                .addField(UID, getServiceUid(r))
                .addField(PID, r.getHostPid())
                .addField(COMPONENT_NAME, r.shortInstanceName)
                .addField(INTENT_ACTION, service.getAction())
                .addField(CALLER_UID, callingUid)
                .addField(CALLER_PID, callingPid)
                .addField(BIND_FLAGS_32, getBindFlags32(combinedFlags))
                .addField(BIND_FLAGS_32_TO_64, getBindFlags32To64(combinedFlags))
                .endNested()
                .endProto()
                .emit();

        if (r.isStartRequested() && addToStarting) {
            boolean first = smap.mStartingBackground.size() == 0;
            smap.mStartingBackground.add(r);
            r.startingBgTimeout = SystemClock.uptimeMillis() + mAm.mConstants.BG_START_TIMEOUT;
            if (DEBUG_DELAYED_SERVICE) {
                RuntimeException here = new RuntimeException("here");
                Slog.v(TAG_SERVICE, "Starting background (first=" + first + "): " + r, here);
            } else if (DEBUG_DELAYED_STARTS) {
                Slog.v(TAG_SERVICE, "Starting background (first=" + first + "): " + r);
            }
            if (first) {
                smap.rescheduleDelayedStartsLocked();
            }
        } else if (callerFg || r.fgRequired) {
            smap.ensureNotStartingBackgroundLocked(r);
        }

        return r.name;
    }

    private @Nullable String getShortProcessNameForStats(int uid, String processName) {
        final String[] packages = mAm.mContext.getPackageManager().getPackagesForUid(uid);
        if (packages != null && packages.length == 1) {
            // Not the shared UID case, let's see if the package name equals to the process name.
            if (TextUtils.equals(packages[0], processName)) {
                // same name, just return null here.
                return null;
            } else if (processName != null && processName.startsWith(packages[0])) {
                // return the suffix of the process name
                return processName.substring(packages[0].length());
            }
        }
        // return the full process name.
        return processName;
    }

    private @Nullable String getShortServiceNameForStats(@NonNull ServiceRecord r) {
        final ComponentName cn = r.getComponentName();
        return cn != null ? cn.getShortClassName() : null;
    }

    @GuardedBy("mAm")
    private void stopServiceLocked(ServiceRecord service, boolean enqueueOomAdj,
            @ServiceBindingOomAdjPolicy int serviceBindingOomAdjPolicy,
            int callingUid, int callingPid) {
        traceInstant("stopService(): ", service);
        try {
            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "stopServiceLocked()");
            if (service.delayed) {
                // If service isn't actually running, but is being held in the
                // delayed list, then we need to keep it started but note that it
                // should be stopped once no longer delayed.
                if (DEBUG_DELAYED_STARTS) {
                    Slog.v(TAG_SERVICE, "Delaying stop of pending: " + service);
                }
                service.delayedStop = true;
                return;
            }

            maybeStopShortFgsTimeoutLocked(service);
            maybeStopFgsTimeoutLocked(service);

            final int uid = getServiceUid(service);
            final String packageName = service.name.getPackageName();
            final String serviceName = service.name.getClassName();

            final long combinedFlags = service.getCombinedServiceBindFlags();
            PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "service_stop")
                    .usingProcessNamedTrack(
                            SERVICE_STATE_TRACK_NAME.hashCode(), SERVICE_STATE_TRACK_NAME)
                    .beginProto()
                    .beginNested(SERVICE_STATE_CHANGED_EVENT)
                    .addField(UID, uid)
                    .addField(PID, service.getHostPid())
                    .addField(CALLER_UID, callingUid)
                    .addField(CALLER_PID, callingPid)
                    .addField(COMPONENT_NAME, service.shortInstanceName)
                    .addField(BIND_FLAGS_32, getBindFlags32(combinedFlags))
                    .addField(BIND_FLAGS_32_TO_64, getBindFlags32To64(combinedFlags))
                    .endNested()
                    .endProto()
                    .emit();

            FrameworkStatsLog.write(FrameworkStatsLog.SERVICE_STATE_CHANGED, uid, packageName,
                    serviceName, FrameworkStatsLog.SERVICE_STATE_CHANGED__STATE__STOP);
            mAm.mBatteryStatsService.noteServiceStopRunning(uid, packageName, serviceName);
            mAm.mProcessStateController.setStartRequested(service, false);
            if (service.tracker != null) {
                synchronized (mAm.mProcessStats.mLock) {
                    service.tracker.setStarted(false, mAm.mProcessStats.getMemFactorLocked(),
                            SystemClock.uptimeMillis());
                }
            }
            service.callStart = false;

            bringDownServiceIfNeededLocked(service, false, false, enqueueOomAdj,
                    serviceBindingOomAdjPolicy, "stopService", callingUid, callingPid);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }

    }

    @GuardedBy("mAm")
    int stopServiceLocked(IApplicationThread caller, Intent service,
            String resolvedType, @CanBeCURRENT @UserIdInt int userId, boolean isSdkSandboxService,
            int sdkSandboxClientAppUid, String sdkSandboxClientAppPackage, String instanceName,
            int callingUid, int callingPid) {
        if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "stopService: " + service
                + " type=" + resolvedType);

        final ProcessRecord callerApp = mAm.getRecordForAppLOSP(caller);
        if (caller != null && callerApp == null) {
            throw new SecurityException(
                    "Unable to find app for caller " + caller
                    + " (pid=" + callingPid
                    + ") when stopping service " + service);
        }

        // If this service is active, make sure it is stopped.
        ServiceLookupResult r = retrieveServiceLocked(service, instanceName, isSdkSandboxService,
                sdkSandboxClientAppUid, sdkSandboxClientAppPackage, resolvedType, null,
                callingPid, callingUid,
                userId, false, false, false, false, null, false, false);
        if (r != null) {
            if (r.record != null) {
                final long origId = mAm.mInjector.clearCallingIdentity();
                try {
                    stopServiceLocked(r.record, false, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                            callingUid, callingPid);
                } finally {
                    mAm.mInjector.restoreCallingIdentity(origId);
                }
                return 1;
            }
            return -1;
        }

        return 0;
    }

    @GuardedBy("mAm")
    // Suppress GuardedBy as ServiceRecordInternal#isStartRequested is guarded by mServiceLock,
    // which is the ActivityManagerService instance (mAm) held here.
    @SuppressWarnings("GuardedBy")
    void stopInBackgroundLocked(int uid) {
        // Stop all services associated with this uid due to it going to the background
        // stopped state.
        ServiceMap services = mServiceMap.get(UserHandle.getUserId(uid));
        ArrayList<ServiceRecord> stopping = null;
        if (services != null) {
            for (int i = services.mServicesByInstanceName.size() - 1; i >= 0; i--) {
                ServiceRecord service = services.mServicesByInstanceName.valueAt(i);
                // When FLAG_SKIP_RESTARTING_SERVICES_ON_APP_IDLE is enabled, skip services
                // that are currently waiting on mRestartingServices so that the app idle check
                // is deferred to restart execution time.
                if (getServiceUid(service) == uid && service.isStartRequested()
                        && !(Flags.skipRestartingServicesOnAppIdle()
                                && mRestartingServices.contains(service))) {
                    if (mAm.getAppStartModeLOSP(getServiceUid(service), service.packageName,
                            service.appInfo.targetSdkVersion, -1, false, false, false)
                            != ActivityManager.APP_START_MODE_NORMAL) {
                        if (stopping == null) {
                            stopping = new ArrayList<>();
                        }
                        String compName = service.shortInstanceName;
                        EventLogTags.writeAmStopIdleService(getServiceUid(service), compName);
                        StringBuilder sb = new StringBuilder(64);
                        sb.append("Stopping service due to app idle: ");
                        UserHandle.formatUid(sb, getServiceUid(service));
                        sb.append(" ");
                        TimeUtils.formatDuration(service.createRealTime
                                - SystemClock.elapsedRealtime(), sb);
                        sb.append(" ");
                        sb.append(compName);
                        Slog.w(TAG, sb.toString());
                        stopping.add(service);

                        // If the app is under bg restrictions, also make sure that
                        // any notification is dismissed
                        if (appRestrictedAnyInBackground(
                                getServiceUid(service), service.packageName)) {
                            cancelForegroundNotificationLocked(service);
                        }
                    }
                }
            }
            if (stopping != null) {
                final int callingUid = mAm.mInjector.getCallingUid();
                final int callingPid = mAm.mInjector.getCallingPid();
                try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                        OOM_ADJ_REASON_UID_IDLE)) {
                    final int size = stopping.size();
                    for (int i = size - 1; i >= 0; i--) {
                        ServiceRecord service = stopping.get(i);
                        service.delayed = false;
                        services.ensureNotStartingBackgroundLocked(service);
                        stopServiceLocked(service, true, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                                callingUid, callingPid);
                    }
                    if (size > 0) {
                        if (Flags.pscBatchServiceUpdates()) {
                            // Do nothing. The ProcessStateController BatchSession close
                            // would have triggered the update.
                        } else {
                            mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_UID_IDLE);
                        }
                    }
                }
            }
        }
    }

    void killMisbehavingService(ServiceRecord r,
            int appUid, int appPid, String localPackageName, int exceptionTypeId) {
        synchronized (mAm) {
            final int callingUid = mAm.mInjector.getCallingUid();
            final int callingPid = mAm.mInjector.getCallingPid();
            if (!r.destroying) {
                // This service is still alive, stop it.
                stopServiceLocked(r, false, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                        callingUid, callingPid);
            } else {
                // Check if there is another instance of it being started in parallel,
                // if so, stop that too to avoid spamming the system.
                final ServiceMap smap = getServiceMapLocked(r.userId);
                final ServiceRecord found = smap.mServicesByInstanceName.remove(r.instanceName);
                if (found != null) {
                    stopServiceLocked(found, false, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                            callingUid, callingPid);
                }
            }
            mAm.crashApplicationWithType(appUid, appPid, localPackageName, -1,
                    "Bad notification for startForeground", true /*force*/, exceptionTypeId);
        }
    }

    @GuardedBy("mAm")
    IBinder peekServiceLocked(Intent service, String resolvedType, String callingPackage) {
        final int callingUid = mAm.mInjector.getCallingUid();
        final int callingPid = mAm.mInjector.getCallingPid();

        ServiceLookupResult r = retrieveServiceLocked(service, null, resolvedType, callingPackage,
                callingPid, callingUid,
                UserHandle.getCallingUserId(), false, false, false, false, false, false);

        IBinder ret = null;
        if (r != null) {
            // r.record is null if findServiceLocked() failed the caller permission check
            if (r.record == null) {
                throw new SecurityException(
                        "Permission Denial: Accessing service"
                        + " from pid=" + callingPid
                        + ", uid=" + callingUid
                        + " requires " + r.permission);
            }
            IntentBindRecord ib = r.record.bindings.get(r.record.intent);
            if (ib != null) {
                if (r.record.serviceInfo.shouldRunInPccSandbox()) {
                    boolean hasSysConfigExemption = false;
                    if (callingPackage != null) {
                        if (mAm.mAppOpsService.checkPackage(callingUid, callingPackage)
                                != AppOpsManager.MODE_ALLOWED) {
                            throw new SecurityException("Package " + callingPackage
                                    + " does not belong to UID " + callingUid);
                        }

                        String targetPackage = r.record.packageName;
                        hasSysConfigExemption = mAm.isPccAssociationAllowedBySysConfigLocked(
                                callingPackage, targetPackage);
                    }

                    ret = mPccSandboxManagerInternal.fetchPccProxyIfNeeded(ib.binder,
                            callingUid, hasSysConfigExemption);
                } else {
                    ret = ib.binder;
                }
            }
        }

        return ret;
    }

    @GuardedBy("mAm")
    boolean stopServiceTokenLocked(ComponentName className, IBinder token,
            int startId, int callingUid, int callingPid) {
        if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "stopServiceToken: " + className
                + " " + token + " startId=" + startId);
        ServiceRecord r = findServiceLocked(className, token, UserHandle.getCallingUserId());
        if (r != null) {
            if (startId >= 0) {
                // Asked to only stop if done with all work.  Note that
                // to avoid leaks, we will take this as dropping all
                // start items up to and including this one.
                ServiceRecord.StartItem si = r.findDeliveredStart(startId, false, false);
                if (si != null) {
                    while (r.deliveredStarts.size() > 0) {
                        ServiceRecord.StartItem cur = r.deliveredStarts.remove(0);
                        cur.removeUriPermissionsLocked();
                        if (cur == si) {
                            break;
                        }
                    }
                }

                if (r.getLastStartId() != startId) {
                    return false;
                }

                if (r.deliveredStarts.size() > 0) {
                    Slog.w(TAG, "stopServiceToken startId " + startId
                            + " is last, but have " + r.deliveredStarts.size()
                            + " remaining args");
                }
            }

            maybeStopShortFgsTimeoutLocked(r);
            maybeStopFgsTimeoutLocked(r);

            final int uid = getServiceUid(r);
            final String packageName = r.name.getPackageName();
            final String serviceName = r.name.getClassName();

            final long combinedFlags = r.getCombinedServiceBindFlags();
            PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "service_stop")
                    .usingProcessNamedTrack(
                            SERVICE_STATE_TRACK_NAME.hashCode(), SERVICE_STATE_TRACK_NAME)
                    .beginProto()
                    .beginNested(SERVICE_STATE_CHANGED_EVENT)
                    .addField(UID, uid)
                    .addField(PID, r.getHostPid())
                    .addField(CALLER_UID, callingUid)
                    .addField(CALLER_PID, callingPid)
                    .addField(COMPONENT_NAME, r.shortInstanceName)
                    .addField(BIND_FLAGS_32, getBindFlags32(combinedFlags))
                    .addField(BIND_FLAGS_32_TO_64, getBindFlags32To64(combinedFlags))
                    .endNested()
                    .endProto()
                    .emit();

            FrameworkStatsLog.write(FrameworkStatsLog.SERVICE_STATE_CHANGED, uid, packageName,
                    serviceName, FrameworkStatsLog.SERVICE_STATE_CHANGED__STATE__STOP);
            mAm.mBatteryStatsService.noteServiceStopRunning(uid, packageName, serviceName);
            mAm.mProcessStateController.setStartRequested(r, false);
            if (r.tracker != null) {
                synchronized (mAm.mProcessStats.mLock) {
                    r.tracker.setStarted(false, mAm.mProcessStats.getMemFactorLocked(),
                            SystemClock.uptimeMillis());
                }
            }
            r.callStart = false;
            final long origId = mAm.mInjector.clearCallingIdentity();
            bringDownServiceIfNeededLocked(r, false, false, false,
                    SERVICE_BIND_OOMADJ_POLICY_LEGACY, "stopServiceToken", callingUid, callingPid);
            mAm.mInjector.restoreCallingIdentity(origId);
            return true;
        }
        return false;
    }

    /**
     * Put the named service into the foreground mode
     */
    @GuardedBy("mAm")
    public void setServiceForegroundLocked(ComponentName className, IBinder token,
            int id, Notification notification, int flags, int foregroundServiceType,
            int callingUid, int callingPid) {
        final int userId = UserHandle.getUserId(callingUid);
        final long origId = mAm.mInjector.clearCallingIdentity();
        try {
            ServiceRecord r = findServiceLocked(className, token, userId);
            if (r != null) {
                setServiceForegroundInnerLocked(r, id, notification, flags, foregroundServiceType,
                        callingUid, callingPid, /* systemRequestedTransition= */ false);
            }
        } finally {
            mAm.mInjector.restoreCallingIdentity(origId);
        }
    }

    /**
     * Return the current foregroundServiceType of the ServiceRecord.
     * @param className ComponentName of the Service class.
     * @param token IBinder token.
     * @return current foreground service type.
     */
    @GuardedBy("mAm")
    public int getForegroundServiceTypeLocked(ComponentName className, IBinder token) {
        final int userId = UserHandle.getCallingUserId();
        final long origId = mAm.mInjector.clearCallingIdentity();
        int ret = ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE;
        try {
            ServiceRecord r = findServiceLocked(className, token, userId);
            if (r != null) {
                ret = r.getForegroundServiceType();
            }
        } finally {
            mAm.mInjector.restoreCallingIdentity(origId);
        }
        return ret;
    }

    @GuardedBy("mAm")
    boolean foregroundAppShownEnoughLocked(ActiveForegroundApp aa, long nowElapsed) {
        if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "Shown enough: pkg=" + aa.mPackageName + ", uid="
                + aa.mUid);
        boolean canRemove = false;
        aa.mHideTime = Long.MAX_VALUE;
        if (aa.mShownWhileTop) {
            // If the app was ever at the top of the screen while the foreground
            // service was running, then we can always just immediately remove it.
            canRemove = true;
            if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "YES - shown while on top");
        } else if (mScreenOn || aa.mShownWhileScreenOn) {
            final long minTime = aa.mStartVisibleTime
                    + (aa.mStartTime != aa.mStartVisibleTime
                            ? mAm.mConstants.FGSERVICE_SCREEN_ON_AFTER_TIME
                            : mAm.mConstants.FGSERVICE_MIN_SHOWN_TIME);
            if (nowElapsed >= minTime) {
                // If shown while the screen is on, and it has been shown for
                // at least the minimum show time, then we can now remove it.
                if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "YES - shown long enough with screen on");
                canRemove = true;
            } else {
                // This is when we will be okay to stop telling the user.
                long reportTime = nowElapsed + mAm.mConstants.FGSERVICE_MIN_REPORT_TIME;
                aa.mHideTime = reportTime > minTime ? reportTime : minTime;
                if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "NO -- wait " + (aa.mHideTime-nowElapsed)
                        + " with screen on");
            }
        } else {
            final long minTime = aa.mEndTime
                    + mAm.mConstants.FGSERVICE_SCREEN_ON_BEFORE_TIME;
            if (nowElapsed >= minTime) {
                // If the foreground service has only run while the screen is
                // off, but it has been gone now for long enough that we won't
                // care to tell the user about it when the screen comes back on,
                // then we can remove it now.
                if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "YES - gone long enough with screen off");
                canRemove = true;
            } else {
                // This is when we won't care about this old fg service.
                aa.mHideTime = minTime;
                if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "NO -- wait " + (aa.mHideTime-nowElapsed)
                        + " with screen off");
            }
        }
        return canRemove;
    }

    /**
     * Stop FGSs owned by non-top, BG-restricted apps.
     */
    void updateForegroundApps(ServiceMap smap) {
        // This is called from the handler without the lock held.
        synchronized (mAm) {
            final long now = SystemClock.elapsedRealtime();
            long nextUpdateTime = Long.MAX_VALUE;
            if (smap != null) {
                if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "Updating foreground apps for user "
                        + smap.mUserId);
                smap.mPendingRemoveForegroundApps.clear();
                for (int i = smap.mActiveForegroundApps.size()-1; i >= 0; i--) {
                    ActiveForegroundApp aa = smap.mActiveForegroundApps.valueAt(i);
                    if (aa.mEndTime != 0) {
                        boolean canRemove = foregroundAppShownEnoughLocked(aa, now);
                        if (canRemove) {
                            // This was up for longer than the timeout, so just remove immediately.
                            smap.mPendingRemoveForegroundApps.add(smap.mActiveForegroundApps.keyAt(i));
                            smap.mActiveForegroundAppsChanged = true;
                            continue;
                        }
                        if (aa.mHideTime < nextUpdateTime) {
                            nextUpdateTime = aa.mHideTime;
                        }
                    }
                    if (!aa.mAppOnTop) {
                        // Transitioning a fg-service host app out of top: if it's bg restricted,
                        // it loses the fg service state now.
                        if (isForegroundServiceAllowedInBackgroundRestrictedLocked(
                                aa.mUid, aa.mPackageName)) {
                            if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "Adding active: pkg="
                                    + aa.mPackageName + ", uid=" + aa.mUid);
                        } else {
                            if (DEBUG_FOREGROUND_SERVICE) {
                                Slog.d(TAG, "bg-restricted app "
                                        + aa.mPackageName + "/" + aa.mUid
                                        + " exiting top; demoting fg services ");
                            }
                            stopAllForegroundServicesLocked(aa.mUid, aa.mPackageName);
                        }
                    }
                }
                for(int i = smap.mPendingRemoveForegroundApps.size() - 1; i >= 0; i--) {
                    smap.mActiveForegroundApps.remove(smap.mPendingRemoveForegroundApps.get(i));
                }
                smap.removeMessages(ServiceMap.MSG_UPDATE_FOREGROUND_APPS);
                if (nextUpdateTime < Long.MAX_VALUE) {
                    if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "Next update time in: "
                            + (nextUpdateTime-now));
                    Message msg = smap.obtainMessage(ServiceMap.MSG_UPDATE_FOREGROUND_APPS);
                    smap.sendMessageAtTime(msg, nextUpdateTime
                            + SystemClock.uptimeMillis() - SystemClock.elapsedRealtime());
                }
            }
            smap.mActiveForegroundAppsChanged = false;
        }
    }

    @GuardedBy("mAm")
    private void requestUpdateActiveForegroundAppsLocked(ServiceMap smap, long timeElapsed) {
        Message msg = smap.obtainMessage(ServiceMap.MSG_UPDATE_FOREGROUND_APPS);
        if (timeElapsed != 0) {
            smap.sendMessageAtTime(msg,
                    timeElapsed + SystemClock.uptimeMillis() - SystemClock.elapsedRealtime());
        } else {
            smap.mActiveForegroundAppsChanged = true;
            smap.sendMessage(msg);
        }
    }

    @GuardedBy("mAm")
    private void decActiveForegroundAppLocked(ServiceMap smap, ServiceRecord r) {
        ActiveForegroundApp active = smap.mActiveForegroundApps.get(r.packageName);
        if (active != null) {
            active.mNumActive--;
            if (active.mNumActive <= 0) {
                active.mEndTime = SystemClock.elapsedRealtime();
                if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "Ended running of service");
                if (foregroundAppShownEnoughLocked(active, active.mEndTime)) {
                    // Have been active for long enough that we will remove it immediately.
                    smap.mActiveForegroundApps.remove(r.packageName);
                    smap.mActiveForegroundAppsChanged = true;
                    requestUpdateActiveForegroundAppsLocked(smap, 0);
                } else if (active.mHideTime < Long.MAX_VALUE){
                    requestUpdateActiveForegroundAppsLocked(smap, active.mHideTime);
                }
            }
        }
    }

    @GuardedBy("mAm")
    void updateScreenStateLocked(boolean screenOn) {
        if (mScreenOn != screenOn) {
            mScreenOn = screenOn;

            // If screen is turning on, then we now reset the start time of any foreground
            // services that were started while the screen was off.
            if (screenOn) {
                final long nowElapsed = SystemClock.elapsedRealtime();
                if (DEBUG_FOREGROUND_SERVICE) Slog.d(TAG, "Screen turned on");
                for (int i = mServiceMap.size()-1; i >= 0; i--) {
                    ServiceMap smap = mServiceMap.valueAt(i);
                    long nextUpdateTime = Long.MAX_VALUE;
                    boolean changed = false;
                    for (int j = smap.mActiveForegroundApps.size()-1; j >= 0; j--) {
                        ActiveForegroundApp active = smap.mActiveForegroundApps.valueAt(j);
                        if (active.mEndTime == 0) {
                            if (!active.mShownWhileScreenOn) {
                                active.mShownWhileScreenOn = true;
                                active.mStartVisibleTime = nowElapsed;
                            }
                        } else {
                            if (!active.mShownWhileScreenOn
                                    && active.mStartVisibleTime == active.mStartTime) {
                                // If this was never shown while the screen was on, then we will
                                // count the time it started being visible as now, to tell the user
                                // about it now that they have a screen to look at.
                                active.mEndTime = active.mStartVisibleTime = nowElapsed;
                            }
                            if (foregroundAppShownEnoughLocked(active, nowElapsed)) {
                                // Have been active for long enough that we will remove it
                                // immediately.
                                smap.mActiveForegroundApps.remove(active.mPackageName);
                                smap.mActiveForegroundAppsChanged = true;
                                changed = true;
                            } else {
                                if (active.mHideTime < nextUpdateTime) {
                                    nextUpdateTime = active.mHideTime;
                                }
                            }
                        }
                    }
                    if (changed) {
                        // Need to immediately update.
                        requestUpdateActiveForegroundAppsLocked(smap, 0);
                    } else if (nextUpdateTime < Long.MAX_VALUE) {
                        requestUpdateActiveForegroundAppsLocked(smap, nextUpdateTime);
                    }
                }
            }
        }
    }

    @GuardedBy("mAm")
    void foregroundServiceProcStateChangedLocked(UidRecord uidRec) {
        ServiceMap smap = mServiceMap.get(UserHandle.getUserId(uidRec.getUid()));
        if (smap != null) {
            boolean changed = false;
            for (int j = smap.mActiveForegroundApps.size()-1; j >= 0; j--) {
                ActiveForegroundApp active = smap.mActiveForegroundApps.valueAt(j);
                if (active.mUid == uidRec.getUid()) {
                    if (uidRec.getCurProcState() <= PROCESS_STATE_TOP) {
                        if (!active.mAppOnTop) {
                            active.mAppOnTop = true;
                            changed = true;
                        }
                        active.mShownWhileTop = true;
                    } else if (active.mAppOnTop) {
                        active.mAppOnTop = false;
                        changed = true;
                    }
                }
            }
            if (changed) {
                requestUpdateActiveForegroundAppsLocked(smap, 0);
            }
        }
    }

    /**
     * Check if the given app is allowed to have FGS running even if it's background restricted.
     *
     * <p>
     * Currently it needs to be in Top/Bound Top/FGS state. An uid could be in the FGS state if:
     * a) Bound by another process in the FGS state;
     * b) There is an active FGS running (ServiceRecord.isForeground is true);
     * c) The startForegroundService() has been called but the startForeground() hasn't - in this
     *    case, it must have passed the background FGS start check so we're safe here.
     * </p>
     */
    @GuardedBy("mAm")
    private boolean isForegroundServiceAllowedInBackgroundRestrictedLocked(ProcessRecord app) {
        if (isDeviceProvisioningPackageLocked(app.info.packageName)) {
            return true;
        }
        if (!app.isBackgroundRestricted()
                || app.getSetProcState() <= ActivityManager.PROCESS_STATE_BOUND_TOP) {
            return true;
        }
        if (app.getSetProcState() == ActivityManager.PROCESS_STATE_FOREGROUND_SERVICE
                && app.isSetBoundByNonBgRestrictedApp()) {
            return true;
        }
        return false;
    }

    /**
     * Check if the given uid/pkg is allowed to have FGS running even if it's background restricted.
     */
    @GuardedBy("mAm")
    private boolean isForegroundServiceAllowedInBackgroundRestrictedLocked(int uid,
            String packageName) {
        final UidRecord uidRec = mAm.mProcessList.getUidRecordLOSP(uid);
        ProcessRecord app = null;
        return uidRec != null && ((app = uidRec.getProcessInPackage(packageName)) != null)
                && isForegroundServiceAllowedInBackgroundRestrictedLocked(app);
    }

    /*
     * If the FGS start is temp allowlisted by alarm-clock(REASON_ALARM_MANAGER_ALARM_CLOCK), it is
     * allowed even the app is background-restricted.
     */
    private boolean isTempAllowedByAlarmClock(int uid) {
        final ActivityManagerService.FgsTempAllowListItem item =
                mAm.isAllowlistedForFgsStartLOSP(uid);
        if (item != null) {
            return item.mReasonCode == REASON_ALARM_MANAGER_ALARM_CLOCK;
        } else {
            return false;
        }
    }

    @GuardedBy("mAm")
    void logFgsApiBeginLocked(int uid, int pid, int apiType) {
        synchronized (mFGSLogger) {
            mFGSLogger.logForegroundServiceApiEventBegin(uid, pid, apiType, "");
        }
    }

    @GuardedBy("mAm")
    void logFgsApiEndLocked(int uid, int pid, int apiType) {
        synchronized (mFGSLogger) {
            mFGSLogger.logForegroundServiceApiEventEnd(uid, pid, apiType);
        }
    }

    @GuardedBy("mAm")
    void logFgsApiStateChangedLocked(int uid, int pid, int apiType, int state) {
        synchronized (mFGSLogger) {
            mFGSLogger.logForegroundServiceApiStateChanged(uid, pid, apiType, state);
        }
    }

    /**
     * @param id Notification ID.  Zero === exit foreground state for the given service.
     */
    @GuardedBy("mAm")
    private void setServiceForegroundInnerLocked(final ServiceRecord r, int id,
            Notification notification, int flags, int foregroundServiceType,
            int callingUidIfStart, int callingPidIfStart, boolean systemRequestedTransition) {
        if (id != 0) {
            if (notification == null) {
                throw new IllegalArgumentException("null notification");
            }
            traceInstantFgs("startForeground(): ", r);
            final int foregroundServiceStartType = foregroundServiceType;
            // Instant apps need permission to create foreground services.
            if (r.appInfo.isInstantApp()) {
                final int mode = mAm.getAppOpsManager().checkOpNoThrow(
                        AppOpsManager.OP_INSTANT_APP_START_FOREGROUND,
                        getServiceUid(r),
                        r.appInfo.packageName);
                switch (mode) {
                    case AppOpsManager.MODE_ALLOWED:
                        break;
                    case AppOpsManager.MODE_IGNORED:
                        Slog.w(TAG, "Instant app " + r.appInfo.packageName
                                + " does not have permission to create foreground services"
                                + ", ignoring.");
                        return;
                    case AppOpsManager.MODE_ERRORED:
                        throw new SecurityException("Instant app " + r.appInfo.packageName
                                + " does not have permission to create foreground services");
                    default:
                        mAm.enforcePermission(
                                android.Manifest.permission.INSTANT_APP_FOREGROUND_SERVICE,
                                r.getHostProcess().getPid(), getServiceUid(r),
                                "startForeground");
                }
            } else {
                if (r.appInfo.targetSdkVersion >= Build.VERSION_CODES.P) {
                    mAm.enforcePermission(
                            android.Manifest.permission.FOREGROUND_SERVICE,
                            r.getHostProcess().getPid(), getServiceUid(r), "startForeground");
                }
            }
            final int manifestType = r.serviceInfo.getForegroundServiceType();
            // If passed in foreground service type is FOREGROUND_SERVICE_TYPE_MANIFEST,
            // consider it is the same as manifest foreground service type.
            if (foregroundServiceType == FOREGROUND_SERVICE_TYPE_MANIFEST) {
                foregroundServiceType = manifestType;
            }

            // Check the passed in foreground service type flags is a subset of manifest
            // foreground service type flags.
            final String prop = "debug.skip_fgs_manifest_type_check";
            if (((foregroundServiceType & manifestType) != foregroundServiceType)
                    // When building a test app on Studio, the SDK may not have all the
                    // FGS types yet. This debug flag will allow using FGS types that are
                    // not set in the manifest.
                    && !SystemProperties.getBoolean(prop, false)) {
                final String message = "foregroundServiceType "
                        + String.format("0x%08X", foregroundServiceType)
                        + " is not a subset of foregroundServiceType attribute "
                        + String.format("0x%08X", manifestType)
                        + " in service element of manifest file";
                if (!r.appInfo.isInstantApp()
                        || CompatChanges.isChangeEnabled(FGS_TYPE_CHECK_FOR_INSTANT_APPS,
                        getServiceUid(r))) {
                    throw new IllegalArgumentException(message);
                } else {
                    Slog.w(TAG, message + "\n"
                            + "This will be an exception once the target SDK level is UDC");
                }
            }
            if ((foregroundServiceType & FOREGROUND_SERVICE_TYPE_SHORT_SERVICE) != 0
                    && foregroundServiceType != FOREGROUND_SERVICE_TYPE_SHORT_SERVICE) {
                Slog.w(TAG_SERVICE, "startForeground(): FOREGROUND_SERVICE_TYPE_SHORT_SERVICE"
                        + " is combined with other types. SHORT_SERVICE will be ignored.");
                // In this case, the service will be handled as a non-short, regular FGS
                // anyway, so we just remove the SHORT_SERVICE type.
                foregroundServiceType &= ~FOREGROUND_SERVICE_TYPE_SHORT_SERVICE;
            }

            boolean alreadyStartedOp = false;
            boolean stopProcStatsOp = false;
            final boolean origFgRequired = r.fgRequired;
            if (r.fgRequired) {
                if (DEBUG_SERVICE || DEBUG_BACKGROUND_CHECK) {
                    Slog.i(TAG, "Service called startForeground() as required: " + r);
                }
                r.fgRequired = false;
                r.fgWaiting = false;
                alreadyStartedOp = stopProcStatsOp = true;
                mServiceFGAnrTimer.cancel(r);
            }

            if (!shouldAllowBootCompletedStart(r, foregroundServiceType)) {
                throw new ForegroundServiceStartNotAllowedException("FGS type "
                        + ServiceInfo.foregroundServiceTypeToLabel(foregroundServiceType)
                        + " not allowed to start from BOOT_COMPLETED!");
            }

            final ProcessServiceRecord psr = r.getHostProcess().mServices;
            try {
                boolean ignoreForeground = false;
                final int mode = mAm.getAppOpsManager().checkOpNoThrow(
                        AppOpsManager.OP_START_FOREGROUND, getServiceUid(r), r.packageName);
                switch (mode) {
                    case AppOpsManager.MODE_ALLOWED:
                    case AppOpsManager.MODE_DEFAULT:
                        // All okay.
                        break;
                    case AppOpsManager.MODE_IGNORED:
                        // Whoops, silently ignore this.
                        Slog.w(TAG, "Service.startForeground() not allowed due to app op: service "
                                + r.shortInstanceName);
                        ignoreForeground = true;
                        break;
                    default:
                        throw new SecurityException("Foreground not allowed as per app op");
                }

                // Apps that are TOP or effectively similar may call startForeground() on
                // their services even if they are restricted from doing that while in bg.
                if (!ignoreForeground
                        && !isForegroundServiceAllowedInBackgroundRestrictedLocked(
                                r.getHostProcess())
                        && !isTempAllowedByAlarmClock(r.getHostProcess().uid)) {
                    Slog.w(TAG,
                            "Service.startForeground() not allowed due to bg restriction: service "
                                    + r.shortInstanceName);
                    // Back off of any foreground expectations around this service, since we've
                    // just turned down its fg request.
                    updateServiceForegroundLocked(psr, false);
                    ignoreForeground = true;
                }

                // Whether FGS-BG-start restriction is enabled for this service.
                // Valid only if not system initiated tranistion.
                final boolean isBgFgsRestrictionEnabledForService =
                        (!systemRequestedTransition && isBgFgsRestrictionEnabled(r,
                                callingUidIfStart));

                // Whether to extend the SHORT_SERVICE time out.
                boolean extendShortServiceTimeout = false;

                // Whether setFgsRestrictionLocked() is called in here. Only used for logging.
                boolean fgsRestrictionRecalculated = false;

                final int previousFgsType = r.getForegroundServiceType();

                int fgsTypeCheckCode = FGS_TYPE_POLICY_CHECK_UNKNOWN;
                if (!ignoreForeground) {
                    if (foregroundServiceType == FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
                            && !r.isStartRequested()) {
                        // There's a long standing bug that allows a bound service to become
                        // a foreground service *even when it's not started*.
                        // Unfortunately, there are apps relying on this behavior, so we can't just
                        // suddenly disallow it.
                        // However, this would be very problematic if used with a short-FGS, so we
                        // explicitly disallow this combination.
                        throw new StartForegroundCalledOnStoppedServiceException(
                                "startForeground(SHORT_SERVICE) called on a service that's not"
                                + " started.");
                    }

                    // Side note: If a valid short-service (which has to be "started"), happens to
                    // also be bound, then we still _will_ apply a timeout, because it still has
                    // to be stopped.

                    // Calling startForeground on a SHORT_SERVICE will require some additional
                    // checks.
                    // A) SHORT_SERVICE -> another type.
                    //    - This should be allowed only when the app could start another FGS.
                    //    - When succeed, the timeout should stop.
                    // B) SHORT_SERVICE -> SHORT_SERVICE
                    //    - If the app could start an FGS, then this would extend the timeout.
                    //    - Otherwise, it's basically a no-op.
                    //    - If it's already timed out, we also throw.
                    // Also,
                    // C) another type -> SHORT_SERVICE
                    //    - This will always be allowed.
                    //    - Timeout will start.

                    final boolean isOldTypeShortFgs = r.isShortFgs();
                    final boolean isNewTypeShortFgs =
                            foregroundServiceType == FOREGROUND_SERVICE_TYPE_SHORT_SERVICE;
                    final long nowUptime = SystemClock.uptimeMillis();
                    final boolean isOldTypeShortFgsAndTimedOut =
                            r.shouldTriggerShortFgsTimeout(nowUptime);

                    // If true, we skip the BFSL check.
                    boolean bypassBfslCheck = false;

                    if (r.isForeground() && (isOldTypeShortFgs || isNewTypeShortFgs)) {
                        if (DEBUG_SHORT_SERVICE) {
                            Slog.i(TAG_SERVICE, String.format(
                                    "FGS type changing from %x%s to %x: %s",
                                    r.getForegroundServiceType(),
                                    (isOldTypeShortFgsAndTimedOut ? "(timed out short FGS)" : ""),
                                    foregroundServiceStartType,
                                    r.toString()));
                        }
                    }

                    if (r.isForeground() && isOldTypeShortFgs) {

                        // If we get here, that means startForeground(SHORT_SERVICE) is called again
                        // on a SHORT_SERVICE FGS.

                        // See if the app could start an FGS or not.
                        r.clearFgsAllowStart();
                        setFgsRestrictionLocked(r.serviceInfo.packageName,
                                r.getHostProcess().getPid(),
                                getServiceUid(r), r.intent.getIntent(), r,
                                BackgroundStartPrivileges.NONE,
                                false /* isBindService */);
                        fgsRestrictionRecalculated = true;
                        if (!r.isFgsAllowedStart()) {
                            Slog.w(TAG_SERVICE, "FGS type change to/from SHORT_SERVICE: "
                                    + " BFSL DENIED.");
                        } else {
                            if (DEBUG_SHORT_SERVICE) {
                                Slog.w(TAG_SERVICE, "FGS type change to/from SHORT_SERVICE: "
                                        + " BFSL Allowed: "
                                        + PowerExemptionManager.reasonCodeToString(
                                                r.getFgsAllowStart()));
                            }
                        }

                        final boolean fgsStartAllowed =
                                !isBgFgsRestrictionEnabledForService
                                        || r.isFgsAllowedStart();

                        if (fgsStartAllowed) {
                            if (isNewTypeShortFgs) {
                                // Only in this case, we extend the SHORT_SERVICE time out.
                                extendShortServiceTimeout = true;
                            } else {
                                // FGS type is changing from SHORT_SERVICE to another type when
                                // an app is allowed to start FGS, so this will succeed.
                                // The timeout will stop later, in
                                // maybeUpdateShortFgsTrackingLocked().
                            }
                        } else {
                            if (isNewTypeShortFgs) {
                                // startForeground(SHORT_SERVICE) is called on an already running
                                // SHORT_SERVICE FGS, when BFSL is not allowed.
                                // In this case, the call should succeed
                                // (== ForegroundServiceStartNotAllowedException shouldn't be
                                // thrown), but the short service timeout shouldn't extend
                                // (== extendShortServiceTimeout should be false).
                                // We still do everything else -- e.g. we still need to update
                                // the notification.
                                bypassBfslCheck = true;
                            } else {
                                // We catch this case later, in the
                                // "if (r.mAllowStartForeground == REASON_DENIED...)" block below.
                            }
                        }
                    } else if (CompatChanges.isChangeEnabled(
                                    FGS_INTRODUCE_TIME_LIMITS, getServiceUid(r))
                                && getTimeLimitedFgsType(foregroundServiceType)
                                        != ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE) {
                        // Calling startForeground on a FGS type which has a time limit will only be
                        // allowed if the app is in a state where it can normally start another FGS
                        // and it hasn't hit its time limit in the past 24hrs, or it has been in the
                        // foreground after it hit its time limit, or it is currently in the
                        // TOP (or better) proc state.

                        // See if the app could start an FGS or not.
                        r.clearFgsAllowStart();
                        setFgsRestrictionLocked(r.serviceInfo.packageName,
                                r.getHostProcess().getPid(),
                                getServiceUid(r), r.intent.getIntent(), r,
                                BackgroundStartPrivileges.NONE, false /* isBindService */);
                        fgsRestrictionRecalculated = true;

                        final boolean fgsStartAllowed = !isBgFgsRestrictionEnabledForService
                                                            || r.isFgsAllowedStart();
                        if (fgsStartAllowed) {
                            SparseArray<TimeLimitedFgsInfo> fgsInfo =
                                    mTimeLimitedFgsInfo.get(getServiceUid(r));
                            if (fgsInfo == null) {
                                fgsInfo = new SparseArray<>();
                                mTimeLimitedFgsInfo.put(getServiceUid(r), fgsInfo);
                            }
                            final int timeLimitedFgsType =
                                    getTimeLimitedFgsType(foregroundServiceType);
                            final TimeLimitedFgsInfo fgsTypeInfo = fgsInfo.get(timeLimitedFgsType);
                            if (fgsTypeInfo != null) {
                                final long before24Hr = Math.max(0,
                                            SystemClock.elapsedRealtime() - (24 * 60 * 60 * 1000));
                                final long lastTimeOutAt = fgsTypeInfo.getTimeLimitExceededAt();
                                if (fgsTypeInfo.getFirstFgsStartRealtime() < before24Hr
                                        || r.getHostProcess().getProcState() <= PROCESS_STATE_TOP
                                        || (lastTimeOutAt != Long.MIN_VALUE
                                            && r.getHostProcess().getLastTopTime()
                                        > lastTimeOutAt)) {
                                    // Reset the time limit info for this fgs type if it has been
                                    // more than 24hrs since the first fgs start or if the app is
                                    // currently in the TOP state or was in the TOP state after
                                    // the time limit was exhausted previously.
                                    fgsTypeInfo.reset();
                                } else if (lastTimeOutAt > 0) {
                                    // Time limit was exhausted within the past 24 hours and the app
                                    // has not been in the TOP state since then, throw an exception.
                                    throw new ForegroundServiceStartNotAllowedException(
                                            "Time limit already exhausted for "
                                                    + "foreground service type "
                                                    + ServiceInfo.foregroundServiceTypeToLabel(
                                                            foregroundServiceType));
                                }
                            }
                        } else {
                            // This case will be handled in the BFSL check below.
                        }
                    } else if (r.mStartForegroundCount == 0) {
                        /*
                        If the service was started with startService(), not
                        startForegroundService(), and if startForeground() isn't called within
                        mFgsStartForegroundTimeoutMs, then we check the state of the app
                        (who owns the service, which is the app that called startForeground())
                        again. If the app is in the foreground, or in any other cases where
                        FGS-starts are allowed, then we still allow the FGS to be started.
                        Otherwise, startForeground() would fail.

                        If the service was started with startForegroundService(), then the service
                        must call startForeground() within a timeout anyway, so we don't need this
                        check.
                        */
                        if (!r.fgRequired) {
                            final long delayMs = SystemClock.elapsedRealtime() - r.createRealTime;
                            if (delayMs > mAm.mConstants.mFgsStartForegroundTimeoutMs) {
                                resetFgsRestrictionLocked(r);
                                setFgsRestrictionLocked(r.serviceInfo.packageName,
                                        r.getHostProcess().getPid(),
                                        getServiceUid(r), r.intent.getIntent(), r,
                                        BackgroundStartPrivileges.NONE,
                                        false /* isBindService */);
                                fgsRestrictionRecalculated = true;
                                final String temp = "startForegroundDelayMs:" + delayMs;
                                if (r.mInfoAllowStartForeground != null) {
                                    r.mInfoAllowStartForeground += "; " + temp;
                                } else {
                                    r.mInfoAllowStartForeground = temp;
                                }
                                r.mLoggedInfoAllowStartForeground = false;
                            }
                        }
                    } else if (r.mStartForegroundCount >= 1) {
                        // We get here if startForeground() is called multiple times
                        // on the same service after it's created, regardless of whether
                        // stopForeground() has been called or not.

                        // The second or later time startForeground() is called after service is
                        // started. Check for app state again.
                        setFgsRestrictionLocked(r.serviceInfo.packageName,
                                r.getHostProcess().getPid(),
                                getServiceUid(r), r.intent.getIntent(), r,
                                BackgroundStartPrivileges.NONE,
                                false /* isBindService */);
                        fgsRestrictionRecalculated = true;
                    }

                    // When startForeground() is called on a bound service, without having
                    // it started (i.e. no Context.startService() or startForegroundService() was
                    // called.)
                    // called on it, then we probably didn't call setFgsRestrictionLocked()
                    // in startService(). If fgsRestrictionRecalculated is false, then we
                    // didn't call setFgsRestrictionLocked() here either.
                    //
                    // In this situation, we call setFgsRestrictionLocked() with
                    // forBoundFgs = false, so we'd set the FGS allowed reason to the
                    // by-bindings fields, so we can put it in the log, without affecting the
                    // logic.
                    if (!fgsRestrictionRecalculated && !r.isStartRequested()) {
                        setFgsRestrictionLocked(r.serviceInfo.packageName,
                                r.getHostProcess().getPid(),
                                getServiceUid(r), r.intent.getIntent(), r,
                                BackgroundStartPrivileges.NONE,
                                false /* isBindService */, true /* forBoundFgs */);
                    }

                    // If the foreground service is not started from TOP process, do not allow it to
                    // have while-in-use location/camera/microphone access.
                    if (!r.isFgsAllowedWiu_forCapabilities()) {
                        Slog.w(TAG,
                                "Foreground service started from background can not have "
                                        + "location/camera/microphone access: service "
                                        + r.shortInstanceName);
                    }
                    r.maybeLogFgsLogicChange();
                    if (!bypassBfslCheck) {
                        logFgsBackgroundStart(r, isBgFgsRestrictionEnabledForService);
                        if (!r.isFgsAllowedStart()
                                && isBgFgsRestrictionEnabledForService) {
                            final String msg = "Service.startForeground() not allowed: "
                                    + "service "
                                    + r.shortInstanceName
                                    + (isOldTypeShortFgs ? " (Called on SHORT_SERVICE)" : "");
                            Slog.w(TAG, msg + (r.mInfoAllowStartForeground != null
                                    ? "; " + r.mInfoAllowStartForeground : ""));
                            showFgsBgRestrictedNotificationLocked(r);
                            updateServiceForegroundLocked(psr, true);
                            ignoreForeground = true;
                            logFGSStateChangeLocked(r,
                                    FOREGROUND_SERVICE_STATE_CHANGED__STATE__DENIED,
                                    0, FGS_STOP_REASON_UNKNOWN, FGS_TYPE_POLICY_CHECK_UNKNOWN,
                                    FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_NA,
                                    false /* fgsRestrictionRecalculated */
                            );
                            if (CompatChanges.isChangeEnabled(FGS_START_EXCEPTION_CHANGE_ID,
                                    getServiceUid(r))) {
                                throw new ForegroundServiceStartNotAllowedException(msg);
                            }
                        }
                    }

                    if (!ignoreForeground) {
                        Pair<Integer, RuntimeException> fgsTypeResult = null;
                        if (foregroundServiceType == ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE) {
                            fgsTypeResult = validateForegroundServiceType(r,
                                    foregroundServiceType,
                                    ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE,
                                    foregroundServiceStartType);
                        } else {
                            int fgsTypes = foregroundServiceType;
                            // If the service has declared some unknown types which might be coming
                            // from future releases, and if it also comes with the "specialUse",
                            // then it'll be deemed as the "specialUse" and we ignore this
                            // unknown type. Otherwise, it'll be treated as an invalid type.
                            int defaultFgsTypes = (foregroundServiceType
                                    & ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) != 0
                                    ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                                    : ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE;
                            for (int serviceType = Integer.highestOneBit(fgsTypes);
                                    serviceType != 0;
                                    serviceType = Integer.highestOneBit(fgsTypes)) {
                                fgsTypeResult = validateForegroundServiceType(r,
                                        serviceType, defaultFgsTypes, foregroundServiceStartType);
                                fgsTypes &= ~serviceType;
                                if (fgsTypeResult.first != FGS_TYPE_POLICY_CHECK_OK) {
                                    break;
                                }
                            }
                        }
                        fgsTypeCheckCode = fgsTypeResult.first;
                        if (fgsTypeResult.second != null) {
                            logFGSStateChangeLocked(r,
                                    FOREGROUND_SERVICE_STATE_CHANGED__STATE__DENIED,
                                    0, FGS_STOP_REASON_UNKNOWN, fgsTypeResult.first,
                                    FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_NA,
                                    false /* fgsRestrictionRecalculated */
                            );
                            throw fgsTypeResult.second;
                        }
                    }
                }

                // Apps under strict background restrictions simply don't get to have foreground
                // services, so now that we've enforced the startForegroundService() contract
                // we only do the machinery of making the service foreground when the app
                // is not restricted.
                if (!ignoreForeground) {
                    if (r.foregroundId != id) {
                        cancelForegroundNotificationLocked(r);
                        r.foregroundId = id;
                    }
                    notification.flags |= Notification.FLAG_FOREGROUND_SERVICE;
                    r.foregroundNoti = notification;
                    if (r.isForeground() && foregroundServiceType != previousFgsType) {
                        // An already foreground service is being started with a different fgs type
                        // which results in the type changing without typical startForeground
                        // logging.
                        Slog.w(TAG_SERVICE, "FGS type change for " + r.shortInstanceName
                                + " from " + previousFgsType + " to " + foregroundServiceType);
                    }
                    mAm.mProcessStateController.setForegroundServiceType(r, foregroundServiceType);
                    if (!r.isForeground()) {
                        final ServiceMap smap = getServiceMapLocked(r.userId);
                        if (smap != null) {
                            ActiveForegroundApp active = smap.mActiveForegroundApps
                                    .get(r.packageName);
                            if (active == null) {
                                active = new ActiveForegroundApp();
                                active.mPackageName = r.packageName;
                                active.mUid = getServiceUid(r);
                                active.mShownWhileScreenOn = mScreenOn;
                                if (r.getHostProcess() != null) {
                                    final UidRecord uidRec = r.getHostProcess().getUidRecord();
                                    if (uidRec != null) {
                                        active.mAppOnTop = active.mShownWhileTop =
                                                uidRec.getCurProcState() <= PROCESS_STATE_TOP;
                                    }
                                }
                                active.mStartTime = active.mStartVisibleTime
                                        = SystemClock.elapsedRealtime();
                                smap.mActiveForegroundApps.put(r.packageName, active);
                                requestUpdateActiveForegroundAppsLocked(smap, 0);
                            }
                            active.mNumActive++;
                        }
                        mAm.mProcessStateController.setIsForegroundService(r, true);

                        final long combinedFlags = r.getCombinedServiceBindFlags();
                        PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "fgs_start")
                                .usingProcessNamedTrack(FG_SERVICE_STATE_TRACK_NAME.hashCode(),
                                        FG_SERVICE_STATE_TRACK_NAME)
                                .beginProto()
                                .beginNested(FG_SERVICE_STATE_CHANGED_EVENT)
                                .addField(UID, getServiceUid(r))
                                .addField(PID, r.getHostPid())
                                .addField(CALLER_UID, callingUidIfStart)
                                .addField(CALLER_PID, callingPidIfStart)
                                .addField(COMPONENT_NAME, r.shortInstanceName)
                                .addField(FOREGROUND_SERVICE_TYPE, foregroundServiceType)
                                .addField(BIND_FLAGS_32, getBindFlags32(combinedFlags))
                                .addField(BIND_FLAGS_32_TO_64,
                                        getBindFlags32To64(combinedFlags))
                                .endNested()
                                .endProto()
                                .emit();

                        // The logging of FOREGROUND_SERVICE_STATE_CHANGED__STATE__ENTER event could
                        // be deferred, make a copy of mAllowStartForeground and
                        // mAllowWhileInUsePermissionInFgs.
                        r.mAllowStartForegroundAtEntering = r.getFgsAllowStart();
                        r.mAllowWhileInUsePermissionInFgsAtEntering =
                                r.isFgsAllowedWiu_forCapabilities();
                        r.mStartForegroundCount++;
                        r.mFgsEnterTime = SystemClock.uptimeMillis();
                        if (!stopProcStatsOp) {
                            synchronized (mAm.mProcessStats.mLock) {
                                final ServiceState stracker = r.getTracker();
                                if (stracker != null) {
                                    stracker.setForeground(true,
                                            mAm.mProcessStats.getMemFactorLocked(),
                                            SystemClock.uptimeMillis());
                                }
                            }
                        } else {
                            stopProcStatsOp = false;
                        }

                        mAm.mAppOpsService.startOperation(
                                AppOpsManager.getToken(mAm.mAppOpsService),
                                AppOpsManager.OP_START_FOREGROUND, getServiceUid(r),
                                r.packageName, null, true, false, "", false,
                                AppOpsManager.ATTRIBUTION_FLAGS_NONE,
                                AppOpsManager.ATTRIBUTION_CHAIN_ID_NONE);
                        registerAppOpCallbackLocked(r);
                        mAm.updateForegroundServiceUsageStats(r.name, r.userId, true);

                        int fgsStartApi = FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_NONE;
                        if (r.isStartRequested()) {
                            if (origFgRequired) {
                                fgsStartApi =
                                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_START_FOREGROUND_SERVICE;
                            } else {
                                fgsStartApi =
                                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_START_SERVICE;
                            }
                        }

                        logFGSStateChangeLocked(r,
                                FOREGROUND_SERVICE_STATE_CHANGED__STATE__ENTER,
                                0, FGS_STOP_REASON_UNKNOWN, fgsTypeCheckCode,
                                fgsStartApi,
                                fgsRestrictionRecalculated
                        );
                        synchronized (mFGSLogger) {
                            mFGSLogger.logForegroundServiceStart(getServiceUid(r), 0, r);
                        }
                        updateNumForegroundServicesLocked();
                    }

                    maybeUpdateShortFgsTrackingLocked(r,
                            extendShortServiceTimeout);
                    // Even if the service is already a FGS, we need to update the notification,
                    // so we need to call it again.
                    signalForegroundServiceObserversLocked(r);
                    r.postNotification(true);
                    if (r.getHostProcess() != null) {
                        updateServiceForegroundLocked(psr, true);
                    }
                    getServiceMapLocked(r.userId).ensureNotStartingBackgroundLocked(r);

                    if (CompatChanges.isChangeEnabled(FGS_INTRODUCE_TIME_LIMITS,
                            getServiceUid(r))) {
                        maybeUpdateFgsTrackingLocked(r, previousFgsType);
                    }
                } else {
                    if (DEBUG_FOREGROUND_SERVICE) {
                        Slog.d(TAG, "Suppressing startForeground() for FAS " + r);
                    }
                }
            } finally {
                if (stopProcStatsOp) {
                    // We got through to this point with it actively being started foreground,
                    // and never decided we wanted to keep it like that, so drop it.
                    synchronized (mAm.mProcessStats.mLock) {
                        final ServiceState stracker = r.getTracker();
                        if (stracker != null) {
                            stracker.setForeground(false, mAm.mProcessStats.getMemFactorLocked(),
                                    SystemClock.uptimeMillis());
                        }
                    }
                }
                if (alreadyStartedOp) {
                    // If we had previously done a start op for direct foreground start,
                    // we have cleared the flag so can now drop it.
                    mAm.mAppOpsService.finishOperation(
                            AppOpsManager.getToken(mAm.mAppOpsService),
                            AppOpsManager.OP_START_FOREGROUND, getServiceUid(r),
                            r.packageName, null);
                }
            }
        } else {
            if (r.isForeground()) {
                traceInstantFgs("stopForeground(): ", r);
                final ServiceMap smap = getServiceMapLocked(r.userId);
                if (smap != null) {
                    decActiveForegroundAppLocked(smap, r);
                }

                maybeStopShortFgsTimeoutLocked(r);
                maybeStopFgsTimeoutLocked(r);

                // Adjust notification handling before setting isForeground to false, because
                // that state is relevant to the notification policy side.
                // Leave the time-to-display as already set: re-entering foreground mode will
                // only resume the previous quiet timeout, or will display immediately if the
                // deferral period had already passed.
                if ((flags & Service.STOP_FOREGROUND_REMOVE) != 0) {
                    cancelForegroundNotificationLocked(r);
                    r.foregroundId = 0;
                    r.foregroundNoti = null;
                } else if (r.appInfo.targetSdkVersion >= Build.VERSION_CODES.LOLLIPOP) {
                    // if it's been deferred, force to visibility
                    if (!r.mFgsNotificationShown) {
                        r.postNotification(false);
                    }
                    dropFgsNotificationStateLocked(r);
                    if ((flags & Service.STOP_FOREGROUND_DETACH) != 0) {
                        r.foregroundId = 0;
                        r.foregroundNoti = null;
                    }
                }

                mAm.mProcessStateController.setIsForegroundService(r, false);

                final long combinedFlags = r.getCombinedServiceBindFlags();
                PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "fgs_stop")
                        .usingProcessNamedTrack(
                                FG_SERVICE_STATE_TRACK_NAME.hashCode(), FG_SERVICE_STATE_TRACK_NAME)
                        .beginProto()
                        .beginNested(FG_SERVICE_STATE_CHANGED_EVENT)
                        .addField(UID, getServiceUid(r))
                        .addField(PID, r.getHostPid())
                        .addField(CALLER_UID, callingUidIfStart)
                        .addField(CALLER_PID, callingPidIfStart)
                        .addField(COMPONENT_NAME, r.shortInstanceName)
                        .addField(BIND_FLAGS_32, getBindFlags32(combinedFlags))
                        .addField(BIND_FLAGS_32_TO_64, getBindFlags32To64(combinedFlags))
                        .endNested()
                        .endProto()
                        .emit();

                r.mFgsExitTime = SystemClock.uptimeMillis();
                synchronized (mAm.mProcessStats.mLock) {
                    final ServiceState stracker = r.getTracker();
                    if (stracker != null) {
                        stracker.setForeground(false, mAm.mProcessStats.getMemFactorLocked(),
                                SystemClock.uptimeMillis());
                    }
                }
                mAm.mAppOpsService.finishOperation(
                        AppOpsManager.getToken(mAm.mAppOpsService),
                        AppOpsManager.OP_START_FOREGROUND, getServiceUid(r),
                        r.packageName, null);
                unregisterAppOpCallbackLocked(r);
                logFGSStateChangeLocked(r,
                        FOREGROUND_SERVICE_STATE_CHANGED__STATE__EXIT,
                        r.mFgsExitTime > r.mFgsEnterTime
                                ? (int) (r.mFgsExitTime - r.mFgsEnterTime) : 0,
                        FGS_STOP_REASON_STOP_FOREGROUND,
                        FGS_TYPE_POLICY_CHECK_UNKNOWN,
                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_NA,
                        false /* fgsRestrictionRecalculated */
                );

                synchronized (mFGSLogger) {
                    mFGSLogger.logForegroundServiceStop(getServiceUid(r), r);
                }
                // foregroundServiceType is used in logFGSStateChangeLocked(), so we can't clear it
                // earlier.
                mAm.mProcessStateController.setForegroundServiceType(r, 0);
                r.mFgsNotificationWasDeferred = false;
                r.systemRequestedFgToBg = systemRequestedTransition;
                signalForegroundServiceObserversLocked(r);
                resetFgsRestrictionLocked(r);
                mAm.updateForegroundServiceUsageStats(r.name, r.userId, false);
                if (r.getHostProcess() != null) {
                    mAm.updateLruProcessLocked(r.getHostProcess(), false, null);
                    updateServiceForegroundLocked(r.getHostProcess().mServices, true);
                }
                updateNumForegroundServicesLocked();
            }
        }
    }

    @GuardedBy("mAm")
    private boolean withinFgsDeferRateLimitLocked(ServiceRecord sr, final long now) {
        // If we're still within the service's deferral period, then by definition
        // deferral is not rate limited.
        if (now < sr.fgDisplayTime) {
            if (DEBUG_FOREGROUND_SERVICE) {
                Slog.d(TAG_SERVICE, "FGS transition for " + sr
                        + " within deferral period, no rate limit applied");
            }
            return false;
        }

        final int uid = getServiceUid(sr);
        final long eligible = mFgsDeferralEligible.get(uid, 0L);
        if (DEBUG_FOREGROUND_SERVICE) {
            if (now < eligible) {
                Slog.d(TAG_SERVICE, "FGS transition for uid " + uid
                        + " within rate limit, showing immediately");
            }
        }
        return now < eligible;
    }

    /**
     * Validate if the given service can start a foreground service with given type.
     *
     * @return A pair, where the first parameter is the result code and second is the exception
     *         object if it fails to start a foreground service with given type.
     */
    @NonNull
    private Pair<Integer, RuntimeException> validateForegroundServiceType(ServiceRecord r,
            @ForegroundServiceType int type,
            @ForegroundServiceType int defaultToType,
            @ForegroundServiceType int startType) {
        final ForegroundServiceTypePolicy policy = ForegroundServiceTypePolicy.getDefaultPolicy();
        final ForegroundServiceTypePolicyInfo policyInfo =
                policy.getForegroundServiceTypePolicyInfo(type, defaultToType);
        final @ForegroundServicePolicyCheckCode int code = policy.checkForegroundServiceTypePolicy(
                mAm.mContext, r.packageName, r.getHostProcess().uid, r.getHostProcess().getPid(),
                r.isFgsAllowedWiu_forStart(), policyInfo);
        RuntimeException exception = null;
        switch (code) {
            case FGS_TYPE_POLICY_CHECK_DEPRECATED: {
                final String msg = "Starting FGS with type "
                        + ServiceInfo.foregroundServiceTypeToLabel(type)
                        + " code=" + code
                        + " callerApp=" + r.getHostProcess()
                        + " targetSDK=" + r.getHostProcess().info.targetSdkVersion;
                Slog.wtfQuiet(TAG, msg);
                Slog.w(TAG, msg);
            } break;
            case FGS_TYPE_POLICY_CHECK_DISABLED: {
                if (startType == FOREGROUND_SERVICE_TYPE_MANIFEST
                        && type == FOREGROUND_SERVICE_TYPE_NONE) {
                    exception = new MissingForegroundServiceTypeException(
                            "Starting FGS without a type "
                            + " callerApp=" + r.getHostProcess()
                            + " targetSDK=" + r.getHostProcess().info.targetSdkVersion);
                } else {
                    exception = new InvalidForegroundServiceTypeException(
                            "Starting FGS with type "
                            + ServiceInfo.foregroundServiceTypeToLabel(type)
                            + " callerApp=" + r.getHostProcess()
                            + " targetSDK=" + r.getHostProcess().info.targetSdkVersion
                            + " has been prohibited");
                }
            } break;
            case FGS_TYPE_POLICY_CHECK_PERMISSION_DENIED_PERMISSIVE: {
                final String msg = "Starting FGS with type "
                        + ServiceInfo.foregroundServiceTypeToLabel(type)
                        + " code=" + code
                        + " callerApp=" + r.getHostProcess()
                        + " targetSDK=" + r.getHostProcess().info.targetSdkVersion
                        + " requiredPermissions=" + policyInfo.toPermissionString()
                        + (policyInfo.hasForegroundOnlyPermission()
                        ? " and the app must be in the eligible state/exemptions"
                        + " to access the foreground only permission" : "");
                Slog.wtfQuiet(TAG, msg);
                Slog.w(TAG, msg);
            } break;
            case FGS_TYPE_POLICY_CHECK_PERMISSION_DENIED_ENFORCED: {
                exception = new SecurityException("Starting FGS with type "
                        + ServiceInfo.foregroundServiceTypeToLabel(type)
                        + " callerApp=" + r.getHostProcess()
                        + " targetSDK=" + r.getHostProcess().info.targetSdkVersion
                        + " requires permissions: "
                        + policyInfo.toPermissionString()
                        + (policyInfo.hasForegroundOnlyPermission()
                        ? " and the app must be in the eligible state/exemptions"
                        + " to access the foreground only permission" : ""));
            } break;
            case FGS_TYPE_POLICY_CHECK_OK:
            default:
                break;
        }
        return Pair.create(code, exception);
    }

    private class SystemExemptedFgsTypePermission extends ForegroundServiceTypePermission {
        SystemExemptedFgsTypePermission() {
            super("System exempted");
        }

        @Override
        public int checkPermission(@NonNull Context context, int callerUid, int callerPid,
                @NonNull String packageName, boolean allowWhileInUse) {
            final AppRestrictionController appRestrictionController = mAm.mAppRestrictionController;
            @ReasonCode int reason = appRestrictionController
                    .getPotentialSystemExemptionReason(callerUid);
            if (reason == REASON_DENIED) {
                reason = appRestrictionController
                        .getPotentialSystemExemptionReason(callerUid, packageName);
                if (reason == REASON_DENIED) {
                    reason = appRestrictionController
                            .getPotentialUserAllowedExemptionReason(callerUid, packageName);
                }
            }
            if (reason == REASON_DENIED) {
                if (ArrayUtils.contains(mAm.getPackageManagerInternal().getKnownPackageNames(
                        KnownPackages.PACKAGE_INSTALLER, UserHandle.USER_SYSTEM), packageName)) {
                    reason = REASON_PACKAGE_INSTALLER;
                }
            }

            switch (reason) {
                case REASON_SYSTEM_UID:
                case REASON_SYSTEM_ALLOW_LISTED:
                case REASON_DEVICE_DEMO_MODE:
                case REASON_DISALLOW_APPS_CONTROL:
                case REASON_DEVICE_DPC:
                case REASON_USER_DPC:
                case REASON_PROC_STATE_PERSISTENT:
                case REASON_PROC_STATE_PERSISTENT_UI:
                case REASON_SYSTEM_MODULE:
                case REASON_CARRIER_PRIVILEGED_APP:
                case REASON_DPO_PROTECTED_APP:
                case REASON_ACTIVE_DEVICE_ADMIN:
                case REASON_ROLE_EMERGENCY:
                case REASON_ALLOWLISTED_PACKAGE:
                case REASON_PACKAGE_INSTALLER:
                case REASON_SYSTEM_EXEMPT_APP_OP:
                    return PERMISSION_GRANTED;
                default:
                    return PERMISSION_DENIED;
            }
        }
    }

    private void initSystemExemptedFgsTypePermission() {
        final ForegroundServiceTypePolicy policy = ForegroundServiceTypePolicy.getDefaultPolicy();
        final ForegroundServiceTypePolicyInfo policyInfo =
                policy.getForegroundServiceTypePolicyInfo(
                       ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
                       ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE);
        if (policyInfo != null) {
            policyInfo.setCustomPermission(new SystemExemptedFgsTypePermission());
        }
    }

    /**
     * A custom permission checker for the "mediaProjection" FGS type:
     * if the app has been granted the permission to start a media projection via
     * the {@link android.media.project.MediaProjectionManager#createScreenCaptureIntent()},
     * it'll get the permission to start a foreground service with type "mediaProjection".
     */
    private class MediaProjectionFgsTypeCustomPermission extends ForegroundServiceTypePermission {
        MediaProjectionFgsTypeCustomPermission() {
            super("Media projection screen capture permission");
        }

        @Override
        public int checkPermission(@NonNull Context context, int callerUid, int callerPid,
                @NonNull String packageName, boolean allowWhileInUse) {
            return mAm.isAllowedMediaProjectionNoOpCheck(callerUid)
                    ? PERMISSION_GRANTED : PERMISSION_DENIED;
        }
    }

    /**
     * Set a custom permission checker for the "mediaProjection" FGS type.
     */
    private void initMediaProjectFgsTypeCustomPermission() {
        final ForegroundServiceTypePolicy policy = ForegroundServiceTypePolicy.getDefaultPolicy();
        final ForegroundServiceTypePolicyInfo policyInfo =
                policy.getForegroundServiceTypePolicyInfo(
                       ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
                       ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE);
        if (policyInfo != null) {
            policyInfo.setCustomPermission(new MediaProjectionFgsTypeCustomPermission());
        }
    }

    @GuardedBy("mAm")
    ServiceNotificationPolicy applyForegroundServiceNotificationLocked(Notification notification,
            final String tag, final int id, final String pkg, final int userId) {
        // By nature of the FGS API, all FGS notifications have a null tag
        if (tag != null) {
            return ServiceNotificationPolicy.NOT_FOREGROUND_SERVICE;
        }

        if (DEBUG_FOREGROUND_SERVICE) {
            Slog.d(TAG_SERVICE, "Evaluating FGS policy for id=" + id
                    + " pkg=" + pkg + " not=" + notification);
        }

        // Is there an FGS using this notification?
        final ServiceMap smap = mServiceMap.get(userId);
        if (smap == null) {
            // No services in this user at all
            return ServiceNotificationPolicy.NOT_FOREGROUND_SERVICE;
        }

        for (int i = 0; i < smap.mServicesByInstanceName.size(); i++) {
            final ServiceRecord sr = smap.mServicesByInstanceName.valueAt(i);
            if (!sr.isForeground()
                    || id != sr.foregroundId
                    || !pkg.equals(sr.appInfo.packageName)) {
                // Not this one; keep looking
                continue;
            }

            // Found; it is associated with an FGS.  Make sure that it's flagged:
            // it may have entered the bookkeeping outside of Service-related
            // APIs.  We also make sure to take this latest Notification as
            // the content to be shown (immediately or eventually).
            if (DEBUG_FOREGROUND_SERVICE) {
                Slog.d(TAG_SERVICE, "   FOUND: notification is for " + sr);
            }
            notification.flags |= Notification.FLAG_FOREGROUND_SERVICE;
            sr.foregroundNoti = notification;

            // ...and determine immediate vs deferred display policy for it
            final boolean showNow = shouldShowFgsNotificationLocked(sr);
            if (showNow) {
                if (DEBUG_FOREGROUND_SERVICE) {
                    Slog.d(TAG_SERVICE, "   Showing immediately due to policy");
                }
                sr.mFgsNotificationDeferred = false;
                return ServiceNotificationPolicy.SHOW_IMMEDIATELY;
            }

            // Deferring - kick off the timer if necessary, and tell the caller
            // that it's to be shown only if it's an update to already-
            // visible content (e.g. if it's an FGS adopting a
            // previously-posted Notification).
            if (DEBUG_FOREGROUND_SERVICE) {
                Slog.d(TAG_SERVICE, "   Deferring / update-only");
            }
            startFgsDeferralTimerLocked(sr);
            return ServiceNotificationPolicy.UPDATE_ONLY;
        }

        // None of the services in this user are FGSs
        return ServiceNotificationPolicy.NOT_FOREGROUND_SERVICE;
    }

    // No legacy-app behavior skew intended but there's a runtime E-stop if a need
    // arises, so note that
    @SuppressWarnings("AndroidFrameworkCompatChange")
    @GuardedBy("mAm")
    private boolean shouldShowFgsNotificationLocked(ServiceRecord r) {
        final long now = SystemClock.uptimeMillis();

        // Is the behavior enabled at all?
        if (!mAm.mConstants.mFlagFgsNotificationDeferralEnabled) {
            return true;
        }

        // Has this service's deferral timer expired?
        if (r.mFgsNotificationDeferred && now >= r.fgDisplayTime) {
            if (DEBUG_FOREGROUND_SERVICE) {
                Slog.d(TAG, "FGS reached end of deferral period: " + r);
            }
            return true;
        }

        // Did the app have another FGS notification deferred recently?
        if (withinFgsDeferRateLimitLocked(r, now)) {
            return true;
        }

        if (mAm.mConstants.mFlagFgsNotificationDeferralApiGated) {
            // Legacy apps' FGS notifications are also deferred unless the relevant
            // DeviceConfig element has been set
            final boolean isLegacyApp = (r.appInfo.targetSdkVersion < Build.VERSION_CODES.S);
            if (isLegacyApp) {
                return true;
            }
        }

        // did we already show it?
        if (r.mFgsNotificationShown) {
            return true;
        }

        // has the app forced deferral?
        if (!r.foregroundNoti.isForegroundDisplayForceDeferred()) {
            // is the notification such that it should show right away?
            if (r.foregroundNoti.shouldShowForegroundImmediately()) {
                if (DEBUG_FOREGROUND_SERVICE) {
                    Slog.d(TAG_SERVICE, "FGS " + r
                            + " notification policy says show immediately");
                }
                return true;
            }

            // or is this an type of FGS that always shows immediately?
            if ((r.getForegroundServiceType() & FGS_IMMEDIATE_DISPLAY_MASK) != 0) {
                if (DEBUG_FOREGROUND_SERVICE) {
                    Slog.d(TAG_SERVICE, "FGS " + r
                            + " type gets immediate display");
                }
                return true;
            }

            // fall through to return false: no policy dictates immediate display
        } else {
            if (DEBUG_FOREGROUND_SERVICE) {
                Slog.d(TAG_SERVICE, "FGS " + r + " notification is app deferred");
            }
            // fall through to return false
        }

        return false;
    }

    // Target SDK consultation here is strictly for logging purposes, not
    // behavioral variation.
    @SuppressWarnings("AndroidFrameworkCompatChange")
    @GuardedBy("mAm")
    private void startFgsDeferralTimerLocked(ServiceRecord r) {
        final long now = SystemClock.uptimeMillis();
        final int uid = getServiceUid(r);

        // schedule the actual notification post
        long when = now
                + (r.isShortFgs() ? mAm.mConstants.mFgsNotificationDeferralIntervalForShort
                : mAm.mConstants.mFgsNotificationDeferralInterval);
        // If there are already deferred FGS notifications for this app,
        // inherit that deferred-show timestamp
        for (int i = 0; i < mPendingFgsNotifications.size(); i++) {
            final ServiceRecord pending = mPendingFgsNotifications.get(i);
            if (pending == r) {
                // Already pending; no need to reschedule
                if (DEBUG_FOREGROUND_SERVICE) {
                    Slog.d(TAG_SERVICE, "FGS " + r
                            + " already pending notification display");
                }
                return;
            }
            if (uid == getServiceUid(pending)) {
                when = Math.min(when, pending.fgDisplayTime);
            }
        }

        if (mFgsDeferralRateLimited) {
            final long nextEligible = when
                    + (r.isShortFgs() ? mAm.mConstants.mFgsNotificationDeferralExclusionTimeForShort
                    : mAm.mConstants.mFgsNotificationDeferralExclusionTime);
            mFgsDeferralEligible.put(uid, nextEligible);
        }
        r.fgDisplayTime = when;
        r.mFgsNotificationDeferred = true;
        r.mFgsNotificationWasDeferred = true;
        r.mFgsNotificationShown = false;
        mPendingFgsNotifications.add(r);
        if (DEBUG_FOREGROUND_SERVICE) {
            Slog.d(TAG_SERVICE, "FGS " + r
                    + " notification in " + (when - now) + " ms");
        }
        final boolean isLegacyApp = (r.appInfo.targetSdkVersion < Build.VERSION_CODES.S);
        if (isLegacyApp) {
            Slog.i(TAG_SERVICE, "Deferring FGS notification in legacy app "
                    + r.appInfo.packageName + "/" + UserHandle.formatUid(getServiceUid(r))
                    + " : " + r.foregroundNoti);
        }
        mAm.mHandler.postAtTime(mPostDeferredFGSNotifications, when);
    }

    private final Runnable mPostDeferredFGSNotifications = new Runnable() {
        @Override
        public void run() {
            if (DEBUG_FOREGROUND_SERVICE) {
                Slog.d(TAG_SERVICE, "+++ evaluating deferred FGS notifications +++");
            }
            final long now = SystemClock.uptimeMillis();
            synchronized (mAm) {
                // post all notifications whose time has come
                for (int i = mPendingFgsNotifications.size() - 1; i >= 0; i--) {
                    final ServiceRecord r = mPendingFgsNotifications.get(i);
                    if (r.fgDisplayTime <= now) {
                        if (DEBUG_FOREGROUND_SERVICE) {
                            Slog.d(TAG_SERVICE, "FGS " + r
                                    + " handling deferred notification now");
                        }
                        mPendingFgsNotifications.remove(i);
                        // The service might have been stopped or exited foreground state
                        // in the interval, so we lazy check whether we still need to show
                        // the notification.
                        if (r.isForeground() && r.getHostProcess() != null) {
                            r.postNotification(true);
                            r.mFgsNotificationShown = true;
                        } else {
                            if (DEBUG_FOREGROUND_SERVICE) {
                                Slog.d(TAG_SERVICE, "  - service no longer running/fg, ignoring");
                            }
                        }
                    }
                }
                if (DEBUG_FOREGROUND_SERVICE) {
                    Slog.d(TAG_SERVICE, "Done evaluating deferred FGS notifications; "
                            + mPendingFgsNotifications.size() + " remaining");
                }
            }
        }
    };

    /**
     * Suppress or reenable the rate limit on foreground service notification deferral.
     * Invoked from the activity manager shell command.
     *
     * @param enable false to suppress rate-limit policy; true to reenable it.
     */
    @GuardedBy("mAm")
    boolean enableFgsNotificationRateLimitLocked(final boolean enable) {
        if (enable != mFgsDeferralRateLimited) {
            mFgsDeferralRateLimited = enable;
            if (!enable) {
                // make sure to reset any active rate limiting
                mFgsDeferralEligible.clear();
            }
        }
        return enable;
    }

    @GuardedBy("mAm")
    private void removeServiceNotificationDeferralsLocked(String packageName,
            final @UserIdInt int userId) {
        for (int i = mPendingFgsNotifications.size() - 1; i >= 0; i--) {
            final ServiceRecord r = mPendingFgsNotifications.get(i);
            if (userId == r.userId
                    && r.appInfo.packageName.equals(packageName)) {
                mPendingFgsNotifications.remove(i);
                if (DEBUG_FOREGROUND_SERVICE) {
                    Slog.d(TAG_SERVICE, "Removing notification deferral for "
                            + r);
                }
            }
        }
    }

    /**
     * Callback from NotificationManagerService whenever it posts a notification
     * associated with a foreground service.  This is the unified handling point
     * for the disjoint code flows that affect an FGS's notifiation content and
     * visibility, starting with both Service.startForeground() and
     * NotificationManager.notify().
     */
    @GuardedBy("mAm")
    public void onForegroundServiceNotificationUpdateLocked(boolean shown,
            Notification notification, final int id, final String pkg,
            @UserIdInt final int userId) {
        // If this happens to be a Notification for an FGS still in its deferral period,
        // drop the deferral and make sure our content bookkeeping is up to date.
        for (int i = mPendingFgsNotifications.size() - 1; i >= 0; i--) {
            final ServiceRecord sr = mPendingFgsNotifications.get(i);
            if (userId == sr.userId
                    && id == sr.foregroundId
                    && sr.appInfo.packageName.equals(pkg)) {
                // Found it.  If 'shown' is false, it means that the notification
                // subsystem will not be displaying it yet.
                if (shown) {
                    if (DEBUG_FOREGROUND_SERVICE) {
                        Slog.d(TAG_SERVICE, "Notification shown; canceling deferral of "
                                + sr);
                    }
                    sr.mFgsNotificationShown = true;
                    sr.mFgsNotificationDeferred = false;
                    mPendingFgsNotifications.remove(i);
                } else {
                    if (DEBUG_FOREGROUND_SERVICE) {
                        Slog.d(TAG_SERVICE, "FGS notification deferred for " + sr);
                    }
                }
            }
        }
        // In all cases, make sure to retain the latest notification content for the FGS
        ServiceMap smap = mServiceMap.get(userId);
        if (smap != null) {
            for (int i = 0; i < smap.mServicesByInstanceName.size(); i++) {
                final ServiceRecord sr = smap.mServicesByInstanceName.valueAt(i);
                if (sr.isForeground()
                        && id == sr.foregroundId
                        && sr.appInfo.packageName.equals(pkg)) {
                    if (DEBUG_FOREGROUND_SERVICE) {
                        Slog.d(TAG_SERVICE, "Recording shown notification for "
                                + sr);
                    }
                    sr.foregroundNoti = notification;
                }
            }
        }
    }

    /** Registers an AppOpCallback for monitoring special AppOps for this foreground service. */
    @GuardedBy("mAm")
    private void registerAppOpCallbackLocked(@NonNull ServiceRecord r) {
        if (r.getHostProcess() == null) {
            return;
        }
        final int uid = getServiceUid(r);
        AppOpCallback callback = mFgsAppOpCallbacks.get(uid);
        if (callback == null) {
            callback = new AppOpCallback(r.getHostProcess(), mAm.getAppOpsManager());
            mFgsAppOpCallbacks.put(uid, callback);
        }
        callback.registerLocked();
    }

    /** Unregisters a foreground service's AppOpCallback. */
    @GuardedBy("mAm")
    private void unregisterAppOpCallbackLocked(@NonNull ServiceRecord r) {
        final int uid = getServiceUid(r);
        final AppOpCallback callback = mFgsAppOpCallbacks.get(uid);
        if (callback != null) {
            callback.unregisterLocked();
            if (callback.isObsoleteLocked()) {
                mFgsAppOpCallbacks.remove(uid);
            }
        }
    }

    /**
     * For monitoring when {@link #LOGGED_AP_OPS} AppOps occur by an app while it is holding
     * at least one foreground service and is not also in the TOP state.
     * Once the uid no longer holds any foreground services, this callback becomes stale
     * (marked by {@link #isObsoleteLocked()}) and must no longer be used.
     *
     * Methods that end in Locked should only be called while the mAm lock is held.
     */
    private static final class AppOpCallback {
        /** AppOps that should be logged if they occur during a foreground service. */
        private static final int[] LOGGED_AP_OPS = new int[] {
                AppOpsManager.OP_COARSE_LOCATION,
                AppOpsManager.OP_FINE_LOCATION,
                AppOpsManager.OP_RECORD_AUDIO,
                AppOpsManager.OP_CAMERA
        };

        private final ProcessRecord mProcessRecord;

        /** Count of acceptances per appop (for LOGGED_AP_OPS) during this fgs session. */
        @GuardedBy("mCounterLock")
        private final SparseIntArray mAcceptedOps = new SparseIntArray();
        /** Count of rejections per appop (for LOGGED_AP_OPS) during this fgs session. */
        @GuardedBy("mCounterLock")
        private final SparseIntArray mRejectedOps = new SparseIntArray();

        /** Lock for the purposes of mAcceptedOps and mRejectedOps. */
        private final Object mCounterLock = new Object();

        /**
         * AppOp Mode (e.g. {@link AppOpsManager#MODE_ALLOWED} per op.
         * This currently cannot change without the process being killed, so they are constants.
         */
        private final SparseIntArray mAppOpModes = new SparseIntArray();

        /**
         * Number of foreground services currently associated with this AppOpCallback (i.e.
         * currently held for this uid).
         */
        @GuardedBy("mAm")
        private int mNumFgs = 0;

        /**
         * Indicates that this Object is stale and must not be used.
         * Specifically, when mNumFgs decreases down to 0, the callbacks will be unregistered and
         * this AppOpCallback is unusable.
         */
        @GuardedBy("mAm")
        private boolean mDestroyed = false;

        private final AppOpsManager mAppOpsManager;

        AppOpCallback(@NonNull ProcessRecord r, @NonNull AppOpsManager appOpsManager) {
            mProcessRecord = r;
            mAppOpsManager = appOpsManager;
            for (int op : LOGGED_AP_OPS) {
                int mode = appOpsManager.unsafeCheckOpRawNoThrow(op, r.uid, r.info.packageName);
                mAppOpModes.put(op, mode);
            }
        }

        private final AppOpsManager.OnOpNotedInternalListener mOpNotedCallback =
                new AppOpsManager.OnOpNotedInternalListener() {
                    @Override
                    public void onOpNoted(int op, int uid, String pkgName,
                            String attributionTag, int flags, int result) {
                        incrementOpCountIfNeeded(op, uid, result);
                    }
        };

        private final AppOpsManager.OnOpStartedListener mOpStartedCallback =
                new AppOpsManager.OnOpStartedListener() {
                    @Override
                    public void onOpStarted(int op, int uid, String pkgName,
                            String attributionTag, int flags,
                            int result) {
                        incrementOpCountIfNeeded(op, uid, result);
                    }
        };

        private void incrementOpCountIfNeeded(int op, int uid, @AppOpsManager.Mode int result) {
            if (uid == mProcessRecord.uid && isNotTop()) {
                incrementOpCount(op, result == AppOpsManager.MODE_ALLOWED);
            }
        }

        private boolean isNotTop() {
            return mProcessRecord.getProcState() != PROCESS_STATE_TOP;
        }

        private void incrementOpCount(int op, boolean allowed) {
            synchronized (mCounterLock) {
                final SparseIntArray counter = allowed ? mAcceptedOps : mRejectedOps;
                final int index = counter.indexOfKey(op);
                if (index < 0) {
                    counter.put(op, 1);
                } else {
                    counter.setValueAt(index, counter.valueAt(index) + 1);
                }
            }
        }

        void registerLocked() {
            if (isObsoleteLocked()) {
                Slog.wtf(TAG, "Trying to register on a stale AppOpCallback.");
                return;
            }
            mNumFgs++;
            if (mNumFgs == 1) {
                mAppOpsManager.startWatchingNoted(LOGGED_AP_OPS, mOpNotedCallback);
                mAppOpsManager.startWatchingStarted(LOGGED_AP_OPS, mOpStartedCallback);
            }
        }

        void unregisterLocked() {
            mNumFgs--;
            if (mNumFgs <= 0) {
                mDestroyed = true;
                logFinalValues();
                mAppOpsManager.stopWatchingNoted(mOpNotedCallback);
                mAppOpsManager.stopWatchingStarted(mOpStartedCallback);
            }
        }

        /**
         * Indicates that all foreground services for this uid are now over and the callback is
         * stale and must never be used again.
         */
        boolean isObsoleteLocked() {
            return mDestroyed;
        }

        private void logFinalValues() {
            synchronized (mCounterLock) {
                for (int op : LOGGED_AP_OPS) {
                    final int acceptances = mAcceptedOps.get(op);
                    final int rejections = mRejectedOps.get(op);
                    if (acceptances > 0 ||  rejections > 0) {
                        FrameworkStatsLog.write(
                                FrameworkStatsLog.FOREGROUND_SERVICE_APP_OP_SESSION_ENDED,
                                mProcessRecord.uid, op,
                                modeToEnum(mAppOpModes.get(op)),
                                acceptances, rejections
                        );
                    }
                }
            }
        }

        /** Maps AppOp mode to atoms.proto enum. */
        private static int modeToEnum(int mode) {
            switch (mode) {
                case AppOpsManager.MODE_ALLOWED: return FrameworkStatsLog
                        .FOREGROUND_SERVICE_APP_OP_SESSION_ENDED__APP_OP_MODE__MODE_ALLOWED;
                case AppOpsManager.MODE_IGNORED: return FrameworkStatsLog
                        .FOREGROUND_SERVICE_APP_OP_SESSION_ENDED__APP_OP_MODE__MODE_IGNORED;
                case AppOpsManager.MODE_FOREGROUND: return FrameworkStatsLog
                        .FOREGROUND_SERVICE_APP_OP_SESSION_ENDED__APP_OP_MODE__MODE_FOREGROUND;
                default: return FrameworkStatsLog
                        .FOREGROUND_SERVICE_APP_OP_SESSION_ENDED__APP_OP_MODE__MODE_UNKNOWN;
            }
        }
    }

    @GuardedBy("mAm")
    private void cancelForegroundNotificationLocked(ServiceRecord r) {
        if (r.foregroundNoti != null) {
            // First check to see if this app has any other active foreground services
            // with the same notification ID.  If so, we shouldn't actually cancel it,
            // because that would wipe away the notification that still needs to be shown
            // due the other service.
            ServiceMap sm = getServiceMapLocked(r.userId);
            if (sm != null) {
                for (int i = sm.mServicesByInstanceName.size() - 1; i >= 0; i--) {
                    ServiceRecord other = sm.mServicesByInstanceName.valueAt(i);
                    if (other != r
                            && other.isForeground()
                            && other.foregroundId == r.foregroundId
                            && other.packageName.equals(r.packageName)) {
                        if (DEBUG_FOREGROUND_SERVICE) {
                            Slog.i(TAG_SERVICE, "FGS notification for " + r
                                    + " shared by " + other
                                    + " (isForeground=" + other.isForeground() + ")"
                                    + " - NOT cancelling");
                        }
                        return;
                    }
                }
            }
            r.cancelNotification();
        }
    }

    @GuardedBy("mAm")
    private void updateServiceForegroundLocked(ProcessServiceRecord psr, boolean oomAdj) {
        boolean anyForeground = false;
        int fgServiceTypes = 0;
        boolean hasTypeNone = false;
        for (int i = psr.numberOfRunningServices() - 1; i >= 0; i--) {
            ServiceRecord sr = psr.getRunningServiceAt(i);
            if (sr.isForeground() || sr.fgRequired) {
                anyForeground = true;
                fgServiceTypes |= sr.getForegroundServiceType();
                if (sr.getForegroundServiceType() == ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE) {
                    hasTypeNone = true;
                }
            }
        }
        mAm.updateProcessForegroundLocked(psr.mApp, anyForeground,
                fgServiceTypes, hasTypeNone, oomAdj);
        psr.setHasReportedForegroundServices(anyForeground);
    }

    @GuardedBy("mAm")
    void unscheduleShortFgsTimeoutLocked(ServiceRecord sr) {
        mShortFGSAnrTimer.cancel(sr);
        mAm.mHandler.removeMessages(ActivityManagerService.SERVICE_SHORT_FGS_PROCSTATE_TIMEOUT_MSG,
                sr);
        mAm.mHandler.removeMessages(ActivityManagerService.SERVICE_SHORT_FGS_TIMEOUT_MSG, sr);
    }

    /**
     * Update a {@link ServiceRecord}'s {@link ShortFgsInfo} as needed, and also start
     * a timeout as needed.
     *
     * If the {@link ServiceRecord} is not a short-FGS, then we'll stop the timeout and clear
     * the {@link ShortFgsInfo}.
     */
    @GuardedBy("mAm")
    private void maybeUpdateShortFgsTrackingLocked(ServiceRecord sr,
            boolean extendTimeout) {
        if (!sr.isShortFgs()) {
            sr.clearShortFgsInfo(); // Just in case we have it.
            unscheduleShortFgsTimeoutLocked(sr);
            return;
        }

        final boolean isAlreadyShortFgs = sr.hasShortFgsInfo();

        if (extendTimeout || !isAlreadyShortFgs) {
            if (DEBUG_SHORT_SERVICE) {
                if (isAlreadyShortFgs) {
                    Slog.i(TAG_SERVICE, "Extending SHORT_SERVICE time out: " + sr);
                } else {
                    Slog.i(TAG_SERVICE, "Short FGS started: " + sr);
                }
            }
            traceInstantFgs("short FGS start/extend: ", sr);
            sr.setShortFgsInfo(SystemClock.uptimeMillis());

            // We'll restart the timeout.
            unscheduleShortFgsTimeoutLocked(sr);

            final Message msg = mAm.mHandler.obtainMessage(
                    ActivityManagerService.SERVICE_SHORT_FGS_TIMEOUT_MSG, sr);
            mAm.mHandler.sendMessageAtTime(msg, sr.getShortFgsInfo().getTimeoutTime());
        } else {
            if (DEBUG_SHORT_SERVICE) {
                Slog.w(TAG_SERVICE, "NOT extending SHORT_SERVICE time out: " + sr);
            }

            // We only (potentially) update the start command, start count, but not the timeout
            // time.
            // In this case, we keep the existing timeout running.
            sr.getShortFgsInfo().update();
        }
    }

    /**
     * Stop the timeout for a ServiceRecord, if it's of a short-FGS.
     */
    @GuardedBy("mAm")
    private void maybeStopShortFgsTimeoutLocked(ServiceRecord sr) {
        sr.clearShortFgsInfo(); // Always clear, just in case.
        if (!sr.isShortFgs()) {
            return;
        }
        if (DEBUG_SHORT_SERVICE) {
            Slog.i(TAG_SERVICE, "Stop short FGS timeout: " + sr);
        }
        unscheduleShortFgsTimeoutLocked(sr);
    }

    void onShortFgsTimeout(ServiceRecord sr) {
        synchronized (mAm) {
            final long nowUptime = SystemClock.uptimeMillis();
            if (!sr.shouldTriggerShortFgsTimeout(nowUptime)) {
                if (DEBUG_SHORT_SERVICE) {
                    Slog.d(TAG_SERVICE, "[STALE] Short FGS timed out: " + sr
                            + " " + sr.getShortFgsTimedEventDescription(nowUptime));
                }
                return;
            }
            Slog.e(TAG_SERVICE, "Short FGS timed out: " + sr);
            traceInstantFgs("short FGS timeout: ", sr);

            logFGSStateChangeLocked(sr,
                    FOREGROUND_SERVICE_STATE_CHANGED__STATE__TIMED_OUT,
                    nowUptime > sr.mFgsEnterTime ? (int) (nowUptime - sr.mFgsEnterTime) : 0,
                    FGS_STOP_REASON_UNKNOWN,
                    FGS_TYPE_POLICY_CHECK_UNKNOWN,
                    FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_NA,
                    false /* fgsRestrictionRecalculated */
            );
            try {
                sr.getHostProcess().getThread().scheduleTimeoutService(sr,
                        sr.getShortFgsInfo().getStartId());
            } catch (RemoteException e) {
                Slog.w(TAG_SERVICE, "Exception from scheduleTimeoutService: " + e.toString());
            }
            // Schedule the procstate demotion timeout and ANR timeout.
            {
                final Message msg = mAm.mHandler.obtainMessage(
                        ActivityManagerService.SERVICE_SHORT_FGS_PROCSTATE_TIMEOUT_MSG, sr);
                mAm.mHandler.sendMessageAtTime(
                        msg, sr.getShortFgsInfo().getProcStateDemoteTime());
            }

            // ServiceRecord.getAnrTime() is an absolute time with a reference that is not "now".
            // Compute the time from "now" when starting the anr timer.
            mShortFGSAnrTimer.start(sr,
                    sr.getShortFgsInfo().getAnrTime() - SystemClock.uptimeMillis());
        }
    }

    @GuardedBy("mAm")
    boolean shouldServiceTimeOutLocked(ComponentName className, IBinder token) {
        final int userId = UserHandle.getCallingUserId();
        final long ident = mAm.mInjector.clearCallingIdentity();
        try {
            ServiceRecord sr = findServiceLocked(className, token, userId);
            if (sr == null) {
                return false;
            }
            final long nowUptime = SystemClock.uptimeMillis();
            return sr.shouldTriggerShortFgsTimeout(nowUptime);
        } finally {
            mAm.mInjector.restoreCallingIdentity(ident);
        }
    }

    void onShortFgsProcstateTimeout(ServiceRecord sr) {
        synchronized (mAm) {
            final long nowUptime = SystemClock.uptimeMillis();
            if (!sr.shouldDemoteShortFgsProcState(nowUptime)) {
                if (DEBUG_SHORT_SERVICE) {
                    Slog.d(TAG_SERVICE, "[STALE] Short FGS procstate demotion: " + sr
                            + " " + sr.getShortFgsTimedEventDescription(nowUptime));
                }
                return;
            }

            Slog.e(TAG_SERVICE, "Short FGS procstate demoted: " + sr);
            traceInstantFgs("short FGS demote: ", sr);

            mAm.updateOomAdjLocked(sr.getHostProcess(), OOM_ADJ_REASON_SHORT_FGS_TIMEOUT);
        }
    }

    void onShortFgsAnrTimeout(ServiceRecord sr) {
        final String reason = "A foreground service of FOREGROUND_SERVICE_TYPE_SHORT_SERVICE"
                + " did not stop within a timeout: " + sr.getComponentName();

        final TimeoutRecord tr = mAm.getTimeoutRecordTracker()
                .getOrCreateTimeoutRecord(sr.mOriginationAnrId,
                        AnrTypes.ANR_TYPE_FOREGROUND_SHORT_SERVICE_TIMEOUT,
                        SystemClock.uptimeMillis());
        tr.setReason(reason);

        tr.mLatencyTracker.waitingOnAMSLockStarted();
        synchronized (mAm) {
            tr.mLatencyTracker.waitingOnAMSLockEnded();

            final long nowUptime = SystemClock.uptimeMillis();
            if (!sr.shouldTriggerShortFgsAnr(nowUptime)) {
                if (DEBUG_SHORT_SERVICE) {
                    Slog.d(TAG_SERVICE, "[STALE] Short FGS ANR'ed: " + sr
                            + " " + sr.getShortFgsTimedEventDescription(nowUptime));
                }
                mShortFGSAnrTimer.discard(sr);
                return;
            }
            mShortFGSAnrTimer.accept(sr, tr);

            final String message = "Short FGS ANR'ed: " + sr;
            if (DEBUG_SHORT_SERVICE) {
                Slog.wtf(TAG_SERVICE, message);
            } else {
                Slog.e(TAG_SERVICE, message);
            }

            traceInstantFgs("short FGS ANR: ", sr);

            mAm.appNotResponding(sr.getHostProcess(), tr);

            // Clear the service record ANR Id now that the ANR is fully processed.
            sr.mOriginationAnrId = TimeoutRecord.NO_ORIGINATION_ID;

            // TODO: Can we close the ANR dialog here, if it's still shown? Currently, the ANR
            // dialog really doesn't remember the "cause" (especially if there have been multiple
            // ANRs), so it's not doable.
        }
    }

    /**
     * @return the fgs type for this service which has the most lenient time limit; if none of the
     * types are time-restricted, return {@link ServiceInfo#FOREGROUND_SERVICE_TYPE_NONE}.
     */
    @ServiceInfo.ForegroundServiceType int getTimeLimitedFgsType(int foregroundServiceType) {
        int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE;
        long timeout = 0;
        if ((foregroundServiceType & ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
                == ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING) {
            fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING;
            timeout = mAm.mConstants.mMediaProcessingFgsTimeoutDuration;
        }
        if ((foregroundServiceType & ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                == ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) {
            // update the timeout and type if this type has a more lenient time limit
            if (timeout == 0 || mAm.mConstants.mDataSyncFgsTimeoutDuration > timeout) {
                fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
                timeout = mAm.mConstants.mDataSyncFgsTimeoutDuration;
            }
        }
        // Add logic for time limits introduced in the future for other fgs types above.
        return fgsType;
    }

    /**
     * @return the constant time limit defined for the given foreground service type.
     */
    private long getTimeLimitForFgsType(int foregroundServiceType) {
        return switch (foregroundServiceType) {
            case ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING ->
                    mAm.mConstants.mMediaProcessingFgsTimeoutDuration;
            case ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC ->
                    mAm.mConstants.mDataSyncFgsTimeoutDuration;
            // Add logic for time limits introduced in the future for other fgs types above.
            default -> Long.MAX_VALUE;
        };
    }

    /**
     * @return the next stop time for the given type, based on how long it has already ran for.
     * The total runtime is automatically reset 24hrs after the first fgs start of this type
     * or if the app has recently been in the TOP state when the app calls startForeground().
     */
    private long getNextFgsStopTime(int fgsType, TimeLimitedFgsInfo fgsInfo) {
        final long timeLimit = getTimeLimitForFgsType(fgsType);
        if (timeLimit == Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        return fgsInfo.getLastFgsStartTime() + Math.max(0, timeLimit - fgsInfo.getTotalRuntime());
    }

    @GuardedBy("mAm")
    private TimeLimitedFgsInfo getFgsTimeLimitedInfoLocked(int uid, int fgsType) {
        final SparseArray<TimeLimitedFgsInfo> fgsInfo = mTimeLimitedFgsInfo.get(uid);
        if (fgsInfo != null) {
            return fgsInfo.get(fgsType);
        }
        return null;
    }

    @GuardedBy("mAm")
    private void maybeUpdateFgsTrackingLocked(ServiceRecord sr, int previousFgsType) {
        final int previouslyTimeLimitedType = getTimeLimitedFgsType(previousFgsType);
        if (previouslyTimeLimitedType == ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE
                && !sr.isFgsTimeLimited()) {
            // FGS was not previously time-limited and new type isn't either.
            return;
        }

        if (previouslyTimeLimitedType != ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE) {
            // FGS is switching types and the previous type was time-limited so update the runtime.
            final TimeLimitedFgsInfo fgsTypeInfo = getFgsTimeLimitedInfoLocked(
                    getServiceUid(sr), previouslyTimeLimitedType);
            if (fgsTypeInfo != null) {
                // Update the total runtime for the previous time-limited fgs type.
                fgsTypeInfo.updateTotalRuntime(SystemClock.uptimeMillis());
                fgsTypeInfo.decNumParallelServices();
            }

            if (!sr.isFgsTimeLimited()) {
                // Reset timers since new type does not have a timeout.
                mAm.mHandler.removeMessages(ActivityManagerService.SERVICE_FGS_TIMEOUT_MSG, sr);
                mAm.mHandler.removeMessages(
                                ActivityManagerService.SERVICE_FGS_CRASH_TIMEOUT_MSG, sr);
                return;
            }
        }

        traceInstantFgs("FGS (time-limited) start: ", sr);
        final long nowUptime = SystemClock.uptimeMillis();

        // Fetch/create/update the fgs info for the time-limited type.
        SparseArray<TimeLimitedFgsInfo> fgsInfo = mTimeLimitedFgsInfo.get(getServiceUid(sr));
        if (fgsInfo == null) {
            fgsInfo = new SparseArray<>();
            mTimeLimitedFgsInfo.put(getServiceUid(sr), fgsInfo);
        }
        final int timeLimitedFgsType = getTimeLimitedFgsType(sr.getForegroundServiceType());
        TimeLimitedFgsInfo fgsTypeInfo = fgsInfo.get(timeLimitedFgsType);
        if (fgsTypeInfo == null) {
            fgsTypeInfo = sr.createTimeLimitedFgsInfo();
            fgsInfo.put(timeLimitedFgsType, fgsTypeInfo);
        }
        fgsTypeInfo.noteFgsFgsStart(nowUptime);

        // We'll cancel the timeout and crash messages and post a fresh one below.
        mAm.mHandler.removeMessages(ActivityManagerService.SERVICE_FGS_TIMEOUT_MSG, sr);
        mAm.mHandler.removeMessages(ActivityManagerService.SERVICE_FGS_CRASH_TIMEOUT_MSG, sr);

        final Message msg = mAm.mHandler.obtainMessage(
                ActivityManagerService.SERVICE_FGS_TIMEOUT_MSG, sr);
        final long timeoutCallbackTime = getNextFgsStopTime(timeLimitedFgsType, fgsTypeInfo);
        if (timeoutCallbackTime == Long.MAX_VALUE) {
            // This should never happen since we only get to this point if the service record's
            // foregroundServiceType attribute contains a type that can be timed-out.
            Slog.wtf(TAG, "Couldn't calculate timeout for time-limited fgs: " + sr);
            return;
        }
        mAm.mHandler.sendMessageAtTime(msg, timeoutCallbackTime);
    }

    @GuardedBy("mAm")
    private void maybeStopFgsTimeoutLocked(ServiceRecord sr) {
        final int timeLimitedType = getTimeLimitedFgsType(sr.getForegroundServiceType());
        if (timeLimitedType == ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE) {
            return; // if the current fgs type is not time-limited, return.
        }

        final TimeLimitedFgsInfo fgsTypeInfo = getFgsTimeLimitedInfoLocked(
                getServiceUid(sr), timeLimitedType);
        if (fgsTypeInfo != null) {
            // Update the total runtime for the previous time-limited fgs type.
            fgsTypeInfo.updateTotalRuntime(SystemClock.uptimeMillis());
            fgsTypeInfo.decNumParallelServices();
        }
        Slog.d(TAG_SERVICE, "Stop FGS timeout: " + sr);
        mAm.mHandler.removeMessages(ActivityManagerService.SERVICE_FGS_TIMEOUT_MSG, sr);
        mAm.mHandler.removeMessages(ActivityManagerService.SERVICE_FGS_CRASH_TIMEOUT_MSG, sr);
    }

    @GuardedBy("mAm")
    void onUidRemovedLocked(int uid) {
        // Remove all time-limited fgs tracking info stored for this uid.
        mTimeLimitedFgsInfo.delete(uid);
    }

    @GuardedBy("mAm")
    boolean hasServiceTimedOutLocked(ComponentName className, IBinder token) {
        final int userId = UserHandle.getCallingUserId();
        final long ident = mAm.mInjector.clearCallingIdentity();
        try {
            ServiceRecord sr = findServiceLocked(className, token, userId);
            if (sr == null) {
                return false;
            }
            return getTimeLimitedFgsType(sr.getForegroundServiceType())
                    != ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE;
        } finally {
            mAm.mInjector.restoreCallingIdentity(ident);
        }
    }

    void onFgsTimeout(ServiceRecord sr) {
        synchronized (mAm) {
            final int fgsType = getTimeLimitedFgsType(sr.getForegroundServiceType());
            if (fgsType == ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE
                    || sr.getHostProcess() == null) {
                mAm.mHandler.removeMessages(
                                ActivityManagerService.SERVICE_FGS_CRASH_TIMEOUT_MSG, sr);
                return;
            }

            final boolean currentlyTop = sr.getHostProcess().getProcState() <= PROCESS_STATE_TOP;
            final long nowUptime = SystemClock.uptimeMillis();
            final long lastTopTime = currentlyTop
                    ? nowUptime : sr.getHostProcess().getLastTopTime();
            final long constantTimeLimit = getTimeLimitForFgsType(fgsType);
            if (lastTopTime != Long.MIN_VALUE && constantTimeLimit > (nowUptime - lastTopTime)) {
                // Discard any other messages for this service
                mAm.mHandler.removeMessages(ActivityManagerService.SERVICE_FGS_TIMEOUT_MSG, sr);
                mAm.mHandler.removeMessages(
                                ActivityManagerService.SERVICE_FGS_CRASH_TIMEOUT_MSG, sr);
                // The app was in the TOP state after the FGS was started so its time allowance
                // should be counted from that time since this is considered a user interaction
                final Message msg = mAm.mHandler.obtainMessage(
                                        ActivityManagerService.SERVICE_FGS_TIMEOUT_MSG, sr);
                mAm.mHandler.sendMessageAtTime(msg, lastTopTime + constantTimeLimit);
                return;
            }

            Slog.e(TAG_SERVICE, "FGS (" + ServiceInfo.foregroundServiceTypeToLabel(fgsType)
                    + ") timed out: " + sr);
            traceInstantFgs("FGS (time-limited) timed out: ", sr);

            final TimeLimitedFgsInfo fgsTypeInfo = getFgsTimeLimitedInfoLocked(getServiceUid(sr),
                    fgsType);
            if (fgsTypeInfo != null) {
                // Update total runtime for the time-limited fgs type and mark it as timed out.
                fgsTypeInfo.updateTotalRuntime(nowUptime);
                fgsTypeInfo.setTimeLimitExceededAt(nowUptime);

                logFGSStateChangeLocked(sr,
                        FOREGROUND_SERVICE_STATE_CHANGED__STATE__TIMED_OUT,
                        nowUptime > fgsTypeInfo.getFirstFgsStartUptime()
                                ? (int) (nowUptime - fgsTypeInfo.getFirstFgsStartUptime()) : 0,
                        FGS_STOP_REASON_UNKNOWN,
                        FGS_TYPE_POLICY_CHECK_UNKNOWN,
                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_NA,
                        false /* fgsRestrictionRecalculated */
                );
            }

            try {
                // The host process might be dying, in which case getThread() will be null.
                final IApplicationThread thread = sr.getHostProcess().getThread();
                if (thread != null) {
                    thread.scheduleTimeoutServiceForType(sr, sr.getLastStartId(), fgsType);
                } else {
                    Slog.w(TAG_SERVICE, "Failed to scheduleTimeoutServiceForType for "
                            + sr.shortInstanceName + ": process thread is null.");
                }
            } catch (RemoteException e) {
                Slog.w(TAG_SERVICE, "Exception from scheduleTimeoutServiceForType: " + e);
            }

            // Crash the service after giving the service some time to clean up.
            final Message msg = mAm.mHandler.obtainMessage(
                                    ActivityManagerService.SERVICE_FGS_CRASH_TIMEOUT_MSG, sr);
            mAm.mHandler.sendMessageDelayed(msg, mAm.mConstants.mFgsCrashExtraWaitDuration);
        }
    }

    void onFgsCrashTimeout(ServiceRecord sr) {
        final int fgsType = getTimeLimitedFgsType(sr.getForegroundServiceType());
        if (fgsType == ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE) {
            return; // no timed out FGS type was found (either it was stopped or it switched types)
        }

        synchronized (mAm) {
            final TimeLimitedFgsInfo fgsTypeInfo = getFgsTimeLimitedInfoLocked(getServiceUid(sr),
                    fgsType);
            if (fgsTypeInfo != null) {
                // Runtime is already updated when the service times out - if the app didn't
                // stop the service, decrement the number of parallel running services here.
                fgsTypeInfo.decNumParallelServices();
            }

            final String reason = "A foreground service of type "
                    + ServiceInfo.foregroundServiceTypeToLabel(fgsType)
                    + " did not stop within its timeout: " + sr.getComponentName();
            // Crash the app
            Slog.e(TAG_SERVICE, "FGS Crashed: " + sr);
            traceInstantFgs("FGS (time-limited) Crash: ", sr);
            if (sr.getHostProcess() != null) {
                mAm.crashApplicationWithTypeWithExtras(sr.getHostProcess().uid,
                        sr.getHostProcess().getPid(), sr.getHostProcess().info.packageName,
                        sr.getHostProcess().userId, reason, false /*force*/,
                        ForegroundServiceDidNotStopInTimeException.TYPE_ID,
                        ForegroundServiceDidNotStopInTimeException
                                .createExtrasForService(sr.getComponentName()));
            }
        }
    }

    @GuardedBy("mAm")
    private void updateAllowlistManagerLocked(ProcessServiceRecord psr) {
        psr.mAllowlistManager = false;
        for (int i = psr.numberOfRunningServices() - 1; i >= 0; i--) {
            ServiceRecord sr = psr.getRunningServiceAt(i);
            if (sr.allowlistManager) {
                psr.mAllowlistManager = true;
                break;
            }
        }
    }

    @GuardedBy("mAm")
    private void stopServiceAndUpdateAllowlistManagerLocked(ServiceRecord service) {
        maybeStopShortFgsTimeoutLocked(service);
        final ProcessServiceRecord psr = service.getHostProcess().mServices;
        psr.stopService(service);
        psr.updateBoundClientUids();
        if (service.allowlistManager) {
            updateAllowlistManagerLocked(psr);
        }
    }

    @GuardedBy("mAm")
    void updateServiceConnectionActivitiesLocked(ProcessServiceRecord clientPsr) {
        ArraySet<ProcessRecord> updatedProcesses = null;
        for (int i = 0; i < clientPsr.numberOfConnections(); i++) {
            final ConnectionRecord conn = clientPsr.getConnectionAt(i);
            final ProcessRecord proc = conn.binding.service.getHostProcess();
            if (proc == null || proc == clientPsr.mApp) {
                continue;
            } else if (updatedProcesses == null) {
                updatedProcesses = new ArraySet<>();
            } else if (updatedProcesses.contains(proc)) {
                continue;
            }
            updatedProcesses.add(proc);
            updateServiceClientActivitiesLocked(proc.mServices, null, false);
        }
    }

    @GuardedBy("mAm")
    private boolean updateServiceClientActivitiesLocked(ProcessServiceRecord psr,
            ConnectionRecord modCr, boolean updateLru) {
        if (modCr != null && modCr.binding.client != null) {
            if (!modCr.binding.client.hasActivities()) {
                // This connection is from a client without activities, so adding
                // and removing is not interesting.
                return false;
            }
        }

        boolean anyClientActivities = false;
        for (int i = psr.numberOfRunningServices() - 1; i >= 0 && !anyClientActivities; i--) {
            ServiceRecord sr = psr.getRunningServiceAt(i);
            ArrayMap<IBinder, ArrayList<ConnectionRecord>> connections = sr.getConnections();
            for (int conni = connections.size() - 1; conni >= 0 && !anyClientActivities; conni--) {
                ArrayList<ConnectionRecord> clist = connections.valueAt(conni);
                for (int cri=clist.size()-1; cri>=0; cri--) {
                    ConnectionRecord cr = clist.get(cri);
                    if (cr.binding.client == null || cr.binding.client == psr.mApp) {
                        // Binding to ourself is not interesting.
                        continue;
                    }
                    if (cr.binding.client.hasActivities()) {
                        anyClientActivities = true;
                        break;
                    }
                }
            }
        }
        if (anyClientActivities != psr.hasClientActivities()) {
            mAm.mProcessStateController.setHasClientActivities(psr, anyClientActivities);
            if (updateLru) {
                mAm.updateLruProcessLocked(psr.mApp, anyClientActivities, null);
            }
            return true;
        }
        return false;
    }

    @GuardedBy("mAm")
    int bindServiceLocked(IApplicationThread caller, IBinder token, Intent service,
            String resolvedType, final IServiceConnection connection, long flags,
            String instanceName, boolean isSdkSandboxService, int sdkSandboxClientAppUid,
            String sdkSandboxClientAppPackage, IApplicationThread sdkSandboxClientApplicationThread,
            String callingPackage, @CanBeCURRENT @UserIdInt final int userId,
            int callingUid, int callingPid)
            throws TransactionTooLargeException {
        if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "bindService: " + service
                + " type=" + resolvedType + " conn=" + connection.asBinder()
                + " flags=0x" + Long.toHexString(flags));
        final ProcessRecord callerApp = mAm.getRecordForAppLOSP(caller);
        if (callerApp == null) {
            throw new SecurityException(
                    "Unable to find app for caller " + caller
                    + " (pid=" + callingPid
                    + ") when binding service " + service);
        }

        ActivityServiceConnectionsHolder<ConnectionRecord> activity = null;
        if (token != null) {
            activity = mAm.mAtmInternal.getServiceConnectionsHolder(token);
            if (activity == null) {
                Slog.w(TAG, "Binding with unknown activity: " + token);
                return 0;
            }
        }

        int clientLabel = 0;
        PendingIntent clientIntent = null;
        final boolean isCallerSystem = callerApp.info.uid == Process.SYSTEM_UID;

        if (isCallerSystem) {
            // Hacky kind of thing -- allow system stuff to tell us
            // what they are, so we can report this elsewhere for
            // others to know why certain services are running.
            service.setDefusable(true);
            clientIntent = service.getParcelableExtra(Intent.EXTRA_CLIENT_INTENT,
                    PendingIntent.class);
            if (clientIntent != null) {
                clientLabel = service.getIntExtra(Intent.EXTRA_CLIENT_LABEL, 0);
                if (clientLabel != 0) {
                    // There are no useful extras in the intent, trash them.
                    // System code calling with this stuff just needs to know
                    // this will happen.
                    service = service.cloneFilter();
                }
            }
        }

        if ((flags&Context.BIND_TREAT_LIKE_ACTIVITY) != 0) {
            mAm.enforceCallingPermission(android.Manifest.permission.MANAGE_ACTIVITY_TASKS,
                    "BIND_TREAT_LIKE_ACTIVITY");
        }

        if (Flags.enableProcstateControllerComputation()
                && (flags & Context.BIND_WAIVE_PRIORITY) != 0
                && (flags & Context.BIND_TREAT_LIKE_ACTIVITY) != 0) {
            Slog.wtf(TAG, "BIND_WAIVE_PRIORITY and BIND_TREAT_LIKE_ACTIVITY flags "
                    + "should not be set at the same time when binding service " + service
                    + " from pid=" + callingPid + ", uid=" + callingUid
                    + ", pkg=" + callingPackage + ", flags=0x" + Long.toHexString(flags));
        }

        if ((flags & Context.BIND_SCHEDULE_LIKE_TOP_APP) != 0 && !isCallerSystem) {
            throw new SecurityException("Non-system caller (pid=" + callingPid
                    + ") set BIND_SCHEDULE_LIKE_TOP_APP when binding service " + service);
        }

        if ((flags & BIND_ALLOW_WHITELIST_MANAGEMENT) != 0 && !isCallerSystem) {
            throw new SecurityException(
                    "Non-system caller " + caller + " (pid=" + callingPid
                    + ") set BIND_ALLOW_WHITELIST_MANAGEMENT when binding service " + service);
        }

        if ((flags & Context.BIND_ALLOW_INSTANT) != 0 && !isCallerSystem) {
            throw new SecurityException(
                    "Non-system caller " + caller + " (pid=" + callingPid
                            + ") set BIND_ALLOW_INSTANT when binding service " + service);
        }

        if ((flags & Context.BIND_ALMOST_PERCEPTIBLE) != 0 && !isCallerSystem) {
            throw new SecurityException("Non-system caller (pid=" + callingPid
                    + ") set BIND_ALMOST_PERCEPTIBLE when binding service " + service);
        }

        if ((flags & Context.BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS) != 0) {
            mAm.enforceCallingPermission(
                    android.Manifest.permission.START_ACTIVITIES_FROM_BACKGROUND,
                    "BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS");
        }

        if ((flags & Context.BIND_ALLOW_FOREGROUND_SERVICE_STARTS_FROM_BACKGROUND) != 0) {
            mAm.enforceCallingPermission(
                    android.Manifest.permission.START_FOREGROUND_SERVICES_FROM_BACKGROUND,
                    "BIND_ALLOW_FOREGROUND_SERVICE_STARTS_FROM_BACKGROUND");
        }

        if ((flags & Context.BIND_ALLOW_FREEZE) != 0 && !isCallerSystem
                && !callerApp.hasActiveInstrumentation()) {
            throw new SecurityException("Non-system caller (pid=" + callingPid
                    + ") set BIND_ALLOW_FREEZE when binding service " + service);
        }
        if ((flags & Context.BIND_SIMULATE_ALLOW_FREEZE) != 0 && !isCallerSystem) {
            throw new SecurityException("Non-system caller (pid=" + callingPid
                    + ") set BIND_SIMULATE_ALLOW_FREEZE when binding service " + service);
        }

        final boolean callerFg = callerApp.getSetSchedGroup() != SCHED_GROUP_BACKGROUND;
        final boolean isBindExternal =
                (flags & Integer.toUnsignedLong(Context.BIND_EXTERNAL_SERVICE)) != 0
                || (flags & Context.BIND_EXTERNAL_SERVICE_LONG) != 0;
        final boolean allowInstant = (flags & Context.BIND_ALLOW_INSTANT) != 0;
        final boolean inSharedIsolatedProcess = (flags & Context.BIND_SHARED_ISOLATED_PROCESS) != 0;
        final boolean inPrivateSharedIsolatedProcess =
                ((flags & Context.BIND_PACKAGE_ISOLATED_PROCESS) != 0)
                        && enableBindPackageIsolatedProcess();
        final boolean matchQuarantined =
                (flags & Context.BIND_MATCH_QUARANTINED_COMPONENTS) != 0;

        ProcessRecord attributedApp = null;
        if (sdkSandboxClientAppUid > 0) {
            attributedApp = mAm.getRecordForAppLOSP(sdkSandboxClientApplicationThread);
        }
        ServiceLookupResult res = retrieveServiceLocked(service, instanceName,
                isSdkSandboxService, sdkSandboxClientAppUid, sdkSandboxClientAppPackage,
                resolvedType, callingPackage, callingPid, callingUid, userId, true, callerFg,
                isBindExternal, allowInstant, null /* fgsDelegateOptions */,
                inSharedIsolatedProcess, inPrivateSharedIsolatedProcess, matchQuarantined);
        if (res == null) {
            return 0;
        }
        if (res.record == null) {
            return -1;
        }
        ServiceRecord s = res.record;
        final AppBindRecord b = s.retrieveAppBindingLocked(service, callerApp, attributedApp);
        final ProcessServiceRecord clientPsr = b.client.mServices;
        if (clientPsr.numberOfConnections() >= mAm.mConstants.mMaxServiceConnectionsPerProcess) {
            Slog.w(TAG, "bindService exceeded max service connection number per process, "
                    + "callerApp:" + callerApp.processName
                    + " intent:" + service);
            return 0;
        }

        final ProcessRecord callingApp;
        synchronized (mAm.mPidsSelfLocked) {
            callingApp = mAm.mPidsSelfLocked.get(callingPid);
        }
        final String callingProcessName = callingApp != null
                ? callingApp.processName : callingPackage;
        final int callingProcessState =
                callingApp != null && callingApp.getThread() != null && !callingApp.isKilled()
                ? callingApp.getProcState() : ActivityManager.PROCESS_STATE_UNKNOWN;
        s.updateProcessStateOnRequest();

        // The package could be frozen (meaning it's doing surgery), defer the actual
        // binding until the package is unfrozen.
        boolean packageFrozen = deferServiceBringupIfFrozenLocked(s, service, callingPackage, null,
                callingUid, callingPid, callingProcessName, callingProcessState,
                false, callerFg, userId, BackgroundStartPrivileges.NONE, true, connection);

        // If permissions need a review before any of the app components can run,
        // we schedule binding to the service but do not start its process, then
        // we launch a review activity to which is passed a callback to invoke
        // when done to start the bound service's process to completing the binding.
        boolean permissionsReviewRequired = !packageFrozen
                && !requestStartTargetPermissionsReviewIfNeededLocked(s, callingPackage, null,
                        callingUid, callingPid, service, callerFg, userId, true, connection);

        final long origId = mAm.mInjector.clearCallingIdentity();

        try (SyncBatchSession batch = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_BIND_SERVICE)) {
            if (unscheduleServiceRestartLocked(s, callerApp.uid, false)) {
                if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "BIND SERVICE WHILE RESTART PENDING: "
                        + s);
            }

            if ((flags&Context.BIND_AUTO_CREATE) != 0) {
                mAm.mProcessStateController.setServiceLastActivityTime(s,
                        SystemClock.uptimeMillis());
                if (!s.hasAutoCreateConnections()) {
                    // This is the first binding, let the tracker know.
                    synchronized (mAm.mProcessStats.mLock) {
                        final ServiceState stracker = s.getTracker();
                        if (stracker != null) {
                            stracker.setBound(true, mAm.mProcessStats.getMemFactorLocked(),
                                    SystemClock.uptimeMillis());
                        }
                    }
                }
            }

            if ((flags & Context.BIND_RESTRICT_ASSOCIATIONS) != 0) {
                mAm.requireAllowedAssociationsLocked(s.appInfo.packageName);
            }

            final boolean wasStartRequested = s.isStartRequested();
            final boolean hadConnections = !s.getConnections().isEmpty();
            mAm.startAssociationLocked(callerApp.uid, callerApp.processName,
                    callerApp.getProcState(), getServiceUid(s), s.appInfo.longVersionCode,
                    s.instanceName, s.processName);
            // Once the apps have become associated, if one of them is caller is ephemeral
            // the target app should now be able to see the calling app
            mAm.grantImplicitAccess(callerApp.userId, service,
                    callerApp.uid, UserHandle.getAppId(getServiceUid(s)));

            ConnectionRecord c = new ConnectionRecord(b, activity,
                    connection, flags, clientLabel, clientIntent,
                    callerApp.uid, callerApp.processName, callingPackage, res.aliasComponent);

            IBinder binder = connection.asBinder();
            s.addConnection(binder, c);
            if (b.connections.add(c)) {
                if (c.hasFlag(Context.BIND_AUTO_CREATE)) {
                    b.intent.mAutoCreateCount.incrementAndGet();
                }
            }
            if (activity != null) {
                activity.addConnection(c);
            }
            mAm.mProcessStateController.addConnection(clientPsr, c);
            c.startAssociationIfNeeded();
            if (c.hasFlag(BIND_ALLOW_WHITELIST_MANAGEMENT)) {
                s.allowlistManager = true;
            }
            if (c.hasFlag(Context.BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS)) {
                s.setAllowedBgActivityStartsByBinding(true);
            }

            if (c.hasFlag(Context.BIND_NOT_APP_COMPONENT_USAGE)) {
                s.isNotAppComponentUsage = true;
            }

            if (s.getHostProcess() != null
                    && s.getHostProcess().getProcState() <= PROCESS_STATE_TOP
                    && c.hasFlag(Context.BIND_ALMOST_PERCEPTIBLE)) {
                mAm.mProcessStateController.setLastTopAlmostPerceptibleBindRequest(s,
                        SystemClock.uptimeMillis());
            }

            if (s.getHostProcess() != null) {
                updateServiceClientActivitiesLocked(s.getHostProcess().mServices, c, true);
            }
            ArrayList<ConnectionRecord> clist = mServiceConnections.get(binder);
            if (clist == null) {
                clist = new ArrayList<>();
                mServiceConnections.put(binder, clist);
            }
            clist.add(c);

            final boolean isolated = (s.serviceInfo.flags & ServiceInfo.FLAG_ISOLATED_PROCESS) != 0;
            final ProcessRecord hostApp = isolated
                    ? null
                    : mAm.getProcessRecordLocked(s.processName, getServiceUid(s));
            final int serviceBindingOomAdjPolicy = hostApp != null
                    ? getServiceBindingOomAdjPolicyForAddLocked(b.client, hostApp, c)
                    : SERVICE_BIND_OOMADJ_POLICY_LEGACY;
            if (batch != null && (serviceBindingOomAdjPolicy
                    & SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CONNECT) != 0) {
                // Batch session is active and this binding won't affect the service host process's
                // importance. Mark the service host process as skippable for the session.
                batch.skipProcDueToServiceBindPolicy(hostApp);
            }

            final boolean shouldFreezeCaller = !packageFrozen && !permissionsReviewRequired
                    && (serviceBindingOomAdjPolicy & SERVICE_BIND_OOMADJ_POLICY_FREEZE_CALLER) != 0
                    && callerApp.isFreezable();

            if (shouldFreezeCaller) {
                // Freeze the caller immediately, so the following #onBind/#onConnected will be
                // queued up in the app side as they're one way calls. And we'll also hold off
                // the service timeout timer until the process is unfrozen.
                mAm.mOomAdjuster.updateAppFreezeStateLSP(callerApp, OOM_ADJ_REASON_BIND_SERVICE,
                        true, UNKNOWN_ADJ, callerApp.getOomAdj());
            }

            final boolean wasStopped = hostApp == null ? s.appInfo.isStopped() : false;
            final boolean firstLaunch = hostApp == null ? s.appInfo.isNotLaunched() : false;

            boolean needOomAdj = false;
            if (c.hasFlag(Context.BIND_AUTO_CREATE)) {
                mAm.mProcessStateController.setServiceLastActivityTime(s,
                        SystemClock.uptimeMillis());
                needOomAdj = (serviceBindingOomAdjPolicy
                        & SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CREATE) == 0;
                if (bringUpServiceLocked(s, service.getFlags(), callerFg, false,
                        permissionsReviewRequired, packageFrozen, true, serviceBindingOomAdjPolicy)
                        != null) {
                    if (Flags.pscBatchServiceUpdates()) {
                        // Do nothing. The ProcessStateController BatchSession close
                        // would have triggered the update.
                    } else {
                        mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_BIND_SERVICE);
                    }
                    return 0;
                }
            }
            setFgsRestrictionLocked(callingPackage, callingPid, callingUid, service, s,
                    BackgroundStartPrivileges.NONE, true /* isBindService */);

            if (s.getHostProcess() != null) {
                ProcessServiceRecord servicePsr = s.getHostProcess().mServices;
                if (c.hasFlag(Context.BIND_TREAT_LIKE_ACTIVITY)) {
                    mAm.mProcessStateController.setTreatLikeActivity(servicePsr, true);
                }
                if (s.allowlistManager) {
                    servicePsr.mAllowlistManager = true;
                }
                // This could have made the service more important.
                mAm.updateLruProcessLocked(s.getHostProcess(),
                        (callerApp.hasActivitiesOrRecentTasks()
                            && servicePsr.hasClientActivities())
                        || (callerApp.getProcState() <= PROCESS_STATE_TOP
                            && c.hasFlag(Context.BIND_TREAT_LIKE_ACTIVITY)),
                        b.client);
                if (!s.wasOomAdjUpdated() && (serviceBindingOomAdjPolicy
                        & SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CONNECT) == 0) {
                    needOomAdj = true;
                    mAm.enqueueOomAdjTargetLocked(s.getHostProcess());
                }
            }
            if (needOomAdj) {
                if (Flags.pscBatchServiceUpdates()) {
                    // Do nothing. The ProcessStateController BatchSession close
                    // would have triggered the update.
                } else {
                    mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_BIND_SERVICE);
                }
            }

            final int packageState = wasStopped
                    ? SERVICE_REQUEST_EVENT_REPORTED__PACKAGE_STOPPED_STATE__PACKAGE_STATE_STOPPED
                    : SERVICE_REQUEST_EVENT_REPORTED__PACKAGE_STOPPED_STATE__PACKAGE_STATE_NORMAL;
            if (DEBUG_PROCESSES) {
                Slog.d(TAG, "Logging bindService for " + s.packageName
                        + ", stopped=" + wasStopped + ", firstLaunch=" + firstLaunch);
            }
            FrameworkStatsLog.write(SERVICE_REQUEST_EVENT_REPORTED, getServiceUid(s),
                    callingUid,
                    ActivityManagerService.getShortAction(service.getAction()),
                    SERVICE_REQUEST_EVENT_REPORTED__REQUEST_TYPE__BIND, false,
                    s.getHostProcess() == null || s.getHostProcess().getThread() == null
                    ? SERVICE_REQUEST_EVENT_REPORTED__PROC_START_TYPE__PROCESS_START_TYPE_COLD
                    : (wasStartRequested || hadConnections
                    ? SERVICE_REQUEST_EVENT_REPORTED__PROC_START_TYPE__PROCESS_START_TYPE_HOT
                    : SERVICE_REQUEST_EVENT_REPORTED__PROC_START_TYPE__PROCESS_START_TYPE_WARM),
                    getShortProcessNameForStats(callingUid, callerApp.processName),
                    getShortServiceNameForStats(s),
                    packageState,
                    s.packageName,
                    callerApp.info.packageName,
                    callerApp.getProcState(),
                    s.mProcessStateOnRequest,
                    firstLaunch,
                    0L /* TODO */);

            PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "service_binding")
                    .usingProcessNamedTrack(
                            SERVICE_STATE_TRACK_NAME.hashCode(), SERVICE_STATE_TRACK_NAME)
                    .beginProto()
                    .beginNested(SERVICE_STATE_CHANGED_EVENT)
                    .addField(UID, getServiceUid(s))
                    .addField(PID, s.getHostPid())
                    .addField(COMPONENT_NAME, s.shortInstanceName)
                    .addField(INTENT_ACTION, service.getAction())
                    .addField(CALLER_UID, callingUid)
                    .addField(CALLER_PID, callingPid)
                    .addField(BIND_FLAGS_32, getBindFlags32(flags))
                    .addField(BIND_FLAGS_32_TO_64, getBindFlags32To64(flags))
                    .addField(BIND_ID, c.getBindId())
                    .endNested()
                    .endProto()
                    .emit();

            if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Bind " + s + " with " + b
                    + ": received=" + b.intent.received
                    + " apps=" + b.intent.apps.size()
                    + " doRebind=" + b.intent.doRebind);

            if (s.getHostProcess() != null && b.intent.received) {
                // Service is already running, so we can immediately
                // publish the connection.

                // If what the client try to start/connect was an alias, then we need to
                // pass the alias component name instead to the client.
                final ComponentName clientSideComponentName =
                        res.aliasComponent != null ? res.aliasComponent : s.name;
                final IBinderSession session =
                        mAm.mProcessStateController.getBoundServiceSessionFor(c);

                Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                        "bindServiceLocked#createPccProxyIfNeededAndNotifyClient");
                try {
                    IBinder serviceBinder = createPccProxyIfNeededLocked(c, b.intent.binder);

                    traceServiceConnectionAdded(c);
                    c.conn.connected(clientSideComponentName, serviceBinder, session, false);
                } catch (Exception e) {
                    Slog.w(TAG, "Failure sending service " + s.shortInstanceName
                            + " to connection " + c.conn.asBinder()
                            + " (in " + c.binding.client.processName + ")", e);
                } finally {
                    Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
                }

                // If this is the first app connected back to this binding,
                // and the service had previously asked to be told when
                // rebound, then do so.
                if (b.intent.apps.size() == 1 && b.intent.doRebind) {
                    requestServiceBindingLocked(s, b.intent, callerFg, true,
                            serviceBindingOomAdjPolicy);
                }
            } else if (!b.intent.requested) {
                requestServiceBindingLocked(s, b.intent, callerFg, false,
                        serviceBindingOomAdjPolicy);
            }

            maybeLogBindCrossProfileService(userId, callingPackage, callerApp.info.uid);

            getServiceMapLocked(s.userId).ensureNotStartingBackgroundLocked(s);

        } finally {
            mAm.mInjector.restoreCallingIdentity(origId);
        }

        notifyBindingServiceEventLocked(callerApp, callingPackage);

        return 1;
    }

    @GuardedBy("mAm")
    private void notifyBindingServiceEventLocked(ProcessRecord callerApp, String callingPackage) {
        final ApplicationInfo ai = callerApp.info;
        final String callerPackage = ai != null ? ai.packageName : callingPackage;
        if (callerPackage != null) {
            mAm.mHandler.obtainMessage(ActivityManagerService.DISPATCH_BINDING_SERVICE_EVENT,
                    callerApp.uid, 0, callerPackage).sendToTarget();
        }
    }

    private void maybeLogBindCrossProfileService(
            int userId, String callingPackage, int callingUid) {
        if (UserHandle.isCore(callingUid)) {
            return;
        }
        final int callingUserId = UserHandle.getUserId(callingUid);
        if (callingUserId == userId
                || !mAm.mUserController.isSameProfileGroup(callingUserId, userId)) {
            return;
        }
        DevicePolicyEventLogger.createEvent(DevicePolicyEnums.BIND_CROSS_PROFILE_SERVICE)
                .setStrings(callingPackage)
                .write();
    }

    @GuardedBy("mAm")
    void publishServiceLocked(ServiceRecord r, IntentBindRecord b, IBinder service,
            int callingUid, int callingPid) {
        final long origId = mAm.mInjector.clearCallingIdentity();
        try {
            if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "PUBLISHING " + r
                    + " " + b.intent.getIntent() + ": " + service);

            if (r != null) {
                final long combinedFlags = r.getCombinedServiceBindFlags();
                PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "service_published")
                        .usingProcessNamedTrack(
                                SERVICE_STATE_TRACK_NAME.hashCode(), SERVICE_STATE_TRACK_NAME)
                        .beginProto()
                        .beginNested(SERVICE_STATE_CHANGED_EVENT)
                        .addField(UID, getServiceUid(r))
                        .addField(PID, r.getHostPid())
                        .addField(CALLER_UID, callingUid)
                        .addField(CALLER_PID, callingPid)
                        .addField(COMPONENT_NAME, r.shortInstanceName)
                        .addField(BIND_FLAGS_32, getBindFlags32(combinedFlags))
                        .addField(BIND_FLAGS_32_TO_64, getBindFlags32To64(combinedFlags))
                        .endNested()
                        .endProto()
                        .emit();

                if (b != null && !b.received) {
                    // TODO(b/543123484): Investigate skipping publish from a destroying service.
                    if (Flags.trackOnBindForServiceAnr()) {
                        if (b.hasPendingBind()) {
                            r.decrementPendingBindCount();
                        } else if (!r.destroying) {
                            Slog.wtf(TAG, "Service attempted to publish service binder without it"
                                    + " being requested: " + r + ", intentBindRecord: " + b
                                    + ", requested=" + b.requested + ", received=" + b.received
                                    + ", hasBound=" + b.hasBound + ", doRebind=" + b.doRebind);
                        }
                    } else {
                        b.requested = true;
                    }
                    b.binder = service;
                    b.received = true;
                    ArrayMap<IBinder, ArrayList<ConnectionRecord>> connections = r.getConnections();
                    for (int conni = connections.size() - 1; conni >= 0; conni--) {
                        ArrayList<ConnectionRecord> clist = connections.valueAt(conni);
                        for (int i=0; i<clist.size(); i++) {
                            ConnectionRecord c = clist.get(i);
                            if (!b.intent.equals(c.binding.intent.intent)) {
                                if (DEBUG_SERVICE) Slog.v(
                                        TAG_SERVICE, "Not publishing to: " + c);
                                if (DEBUG_SERVICE) Slog.v(
                                        TAG_SERVICE, "Bound intent: " + c.binding.intent.intent);
                                if (DEBUG_SERVICE) Slog.v(
                                        TAG_SERVICE, "Published intent: " + b.intent.getIntent());
                                continue;
                            }
                            if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Publishing to: " + c);
                            // If what the client try to start/connect was an alias, then we need to
                            // pass the alias component name instead to the client.
                            final ComponentName clientSideComponentName =
                                    c.aliasComponent != null ? c.aliasComponent : r.name;
                            final IBinderSession session =
                                    mAm.mProcessStateController.getBoundServiceSessionFor(c);

                            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                                    "publishServiceLocked"
                                            + "#createPccProxyIfNeededAndNotifyClient");
                            try {
                                IBinder serviceBinder = createPccProxyIfNeededLocked(c, service);

                                traceServiceConnectionAdded(c);
                                c.conn.connected(clientSideComponentName, serviceBinder, session,
                                        false);
                            } catch (Exception e) {
                                Slog.w(TAG, "Failure sending service " + r.shortInstanceName
                                      + " to connection " + c.conn.asBinder()
                                      + " (in " + c.binding.client.processName + ")", e);
                            } finally {
                                Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
                            }
                        }
                    }
                }

                serviceDoneExecutingLocked(r, mDestroyingServices.contains(r), false, false,
                        r.wasOomAdjUpdated() ? OOM_ADJ_REASON_EXECUTING_SERVICE
                                : OOM_ADJ_REASON_NONE);
            }
        } finally {
            mAm.mInjector.restoreCallingIdentity(origId);
        }
    }

    @GuardedBy("mAm")
    void updateServiceGroupLocked(IServiceConnection connection, int group, int importance) {
        final IBinder binder = connection.asBinder();
        if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "updateServiceGroup: conn=" + binder);
        final ArrayList<ConnectionRecord> clist = mServiceConnections.get(binder);
        if (clist == null) {
            throw new IllegalArgumentException("Could not find connection for "
                    + connection.asBinder());
        }
        for (int i = clist.size() - 1; i >= 0; i--) {
            final ConnectionRecord crec = clist.get(i);
            final ServiceRecord srec = crec.binding.service;
            if (srec != null && (srec.serviceInfo.flags & ServiceInfo.FLAG_ISOLATED_PROCESS) != 0) {
                if (srec.getHostProcess() != null) {
                    final ProcessServiceRecord psr = srec.getHostProcess().mServices;
                    if (group > 0) {
                        mAm.mProcessStateController.setConnectionGroup(psr, group);
                        mAm.mProcessStateController.setConnectionImportance(psr, importance);
                    } else {
                        mAm.mProcessStateController.setConnectionGroup(psr, 0);
                        mAm.mProcessStateController.setConnectionImportance(psr, 0);
                    }
                } else {
                    if (group > 0) {
                        srec.pendingConnectionGroup = group;
                        srec.pendingConnectionImportance = importance;
                    } else {
                        srec.pendingConnectionGroup = 0;
                        srec.pendingConnectionImportance = 0;
                    }
                }
            }
        }
    }

    @GuardedBy("mAm")
    boolean unbindServiceConnectionsLocked(IBinder binder,
                                           ArrayList<ConnectionRecord> clist, int callingUid,
                                           int callingPid) {
        boolean needOomAdj = false;
        while (clist.size() > 0) {
            final ConnectionRecord r = clist.get(0);
            final int serviceBindingOomAdjPolicy = removeConnectionLocked(r, null, null, true,
                    callingUid, callingPid);
            if (clist.size() > 0 && clist.get(0) == r) {
                // In case it didn't get removed above, do it now.
                Slog.wtf(TAG, "Connection " + r + " not removed for binder " + binder);
                clist.remove(0);
            }

            final ProcessRecord app = r.binding.service.getHostProcess();
            if (app != null) {
                final ProcessServiceRecord psr = app.mServices;
                if (psr.mAllowlistManager) {
                    updateAllowlistManagerLocked(psr);
                }
                // This could have made the service less important.
                if (r.hasFlag(Context.BIND_TREAT_LIKE_ACTIVITY)) {
                    // TODO(b/367545398): the following line is a bug. A service unbind
                    //  should potentially lower a process's importance, not elevate it.
                    mAm.mProcessStateController.setTreatLikeActivity(psr, true);
                    mAm.updateLruProcessLocked(app, true, null);
                }
                // If the bindee is more important than the binder, we may skip the OomAdjuster.
                if (serviceBindingOomAdjPolicy == SERVICE_BIND_OOMADJ_POLICY_LEGACY) {
                    mAm.enqueueOomAdjTargetLocked(app);
                    needOomAdj = true;
                }
            }
        }

        return needOomAdj;
    }

    @GuardedBy("mAm")
    boolean unbindServiceLocked(IServiceConnection connection, int callingUid, int callingPid) {
        IBinder binder = connection.asBinder();
        if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "unbindService: conn=" + binder);
        ArrayList<ConnectionRecord> clist = mServiceConnections.get(binder);
        if (clist == null) {
            Slog.w(TAG, "Unbind failed: could not find connection for "
                  + connection.asBinder());
            return false;
        }

        if (clist.size() > 0) {
            final ConnectionRecord r = clist.get(0);
            PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "service_unbinding")
                    .usingProcessNamedTrack(
                            SERVICE_STATE_TRACK_NAME.hashCode(), SERVICE_STATE_TRACK_NAME)
                    .beginProto()
                    .beginNested(SERVICE_STATE_CHANGED_EVENT)
                    .addField(UID, getServiceUid(r.binding.service))
                    .addField(PID, r.binding.service.getHostPid())
                    .addField(COMPONENT_NAME, r.binding.service.shortInstanceName)
                    .addField(CALLER_UID, callingUid)
                    .addField(CALLER_PID, callingPid)
                    .endNested()
                    .endProto()
                    .emit();
        }

        final long origId = mAm.mInjector.clearCallingIdentity();
        try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_UNBIND_SERVICE)) {
            if (Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
                String info;
                if (clist.size() > 0) {
                    final ConnectionRecord r = clist.get(0);
                    info = r.binding.service.shortInstanceName + " from " + r.clientProcessName;
                } else {
                    info = Integer.toString(callingPid);
                }
                Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "unbindServiceLocked: " + info);
            }

            boolean needOomAdj = unbindServiceConnectionsLocked(binder, clist, callingUid,
                    callingPid);

            if (needOomAdj) {
                if (Flags.pscBatchServiceUpdates()) {
                    // Do nothing. The ProcessStateController BatchSession close
                    // would have triggered the update.
                } else {
                    mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_BIND_SERVICE);
                }
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
            mAm.mInjector.restoreCallingIdentity(origId);
        }

        return true;
    }

    /**
     * Normalizes the BIND_EXTERNAL_SERVICE and BIND_EXTERNAL_SERVICE_LONG flags in {@code flags}
     * to match the versions found in {@code baseFlags}.
     *
     * <p>Due to historical reasons, clients may use BIND_EXTERNAL_SERVICE with integer flag API or
     * BIND_EXTERNAL_SERVICE_LONG with Context.BindServiceFlags API. AMS does not normalize those
     * flags internally, but just stores the raw flags passed in.
     *
     * <p>This method normalizes those flags for rebindServiceConnectionsLocked(), ensuring that
     * if both sets of flags have some version of BIND_EXTERNAL_SERVICE, the new flags will be
     * updated to use the base's version of the flag.
     */
    private static long normalizeExternalServiceBindFlags(long flags, long baseFlags) {
        final long baseExternalFlags = baseFlags & EXTERNAL_SERVICE_FLAGS;
        if (baseExternalFlags == 0) {
            return flags;
        }
        final long newExternalFlags = flags & EXTERNAL_SERVICE_FLAGS;
        if (newExternalFlags == 0) {
            return flags;
        }
        return (flags & ~EXTERNAL_SERVICE_FLAGS) | baseExternalFlags;
    }

    @GuardedBy("mAm")
    boolean rebindServiceConnectionsLocked(IBinder binder,
                                           ArrayList<ConnectionRecord> clist,
                                           long flags) {
        boolean needOomAdj = false;
        for (int i = 0, size = clist.size(); i < size; i++) {
            final ConnectionRecord r = clist.get(i);
            final long normalizedFlags = normalizeExternalServiceBindFlags(flags, r.getFlags());
            final long updatedFlags = r.getFlags() ^ normalizedFlags;
            if (updatedFlags != (updatedFlags & Context.BIND_UPDATEABLE_FLAGS)) {
                throw new IllegalArgumentException(
                        "Attempting to update non-updatable flags: 0x" + Long.toHexString(flags));
            }
            if (mAm.mProcessStateController.updateConnectionFlags(r, normalizedFlags)) {
                final ProcessRecord app = r.binding.service.getHostProcess();
                if (app != null) {
                    mAm.updateLruProcessLocked(app, true, null);
                    mAm.enqueueOomAdjTargetLocked(app);
                    needOomAdj = true;
                }
            }
        }
        return needOomAdj;
    }

    @GuardedBy("mAm")
    private IBinder createPccProxyIfNeededLocked(ConnectionRecord cr, IBinder binder) {
        if (cr.binding.service.serviceInfo.shouldRunInPccSandbox()) {
            boolean hasSysConfigExemption = mAm.isPccAssociationAllowedBySysConfigLocked(
                    cr.clientPackageName,
                    cr.binding.service.name.getPackageName());
            return mPccSandboxManagerInternal
                    .createPccProxyIfNeeded(
                            cr.binding.service.name,
                            cr.binding.client.userId,
                            cr.binding.intent.intent.getIntent(),
                            binder,
                            cr.binding.client.uid,
                            hasSysConfigExemption
                    );
        } else {
            return binder;
        }
    }

    @GuardedBy("mAm")
    private boolean updateServiceBindingsSingleUnbindLocked(IBinder binder,
                                          ArrayList<ConnectionRecord> clist, int callingUid,
                                          int callingPid) {
        if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "updateServiceBindingsSingleUnbind: conn=" + binder);

        if (Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                            "updateServiceBindingsSingleUnbindLocked()");
        }
        boolean needOomAdj = false;
        try {
            needOomAdj = unbindServiceConnectionsLocked(binder, clist, callingUid, callingPid);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }
        return needOomAdj;
    }

    @GuardedBy("mAm")
    private boolean updateServiceBindingsSingleRebindLocked(IBinder binder,
                                          ArrayList<ConnectionRecord> clist,
                                          long flags) {
        if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "updateServiceBindingsSingleRebind: conn=" + binder);

        if (Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                            "updateServiceBindingsSingleRebindLocked()");
        }
        boolean needOomAdj = false;
        try {
            needOomAdj = rebindServiceConnectionsLocked(binder, clist, flags);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }
        return needOomAdj;
    }

    @GuardedBy("mAm")
    private boolean updateServiceBindingsSingleLocked(BindUpdateInfo update, int callingUid,
            int callingPid) {
        final IBinder binder = update.connection;
        final ArrayList<ConnectionRecord> clist = mServiceConnections.get(binder);
        if (clist == null) {
            throw new IllegalArgumentException("Could not find connection for " + binder);
        }

        boolean needOomAdj = false;
        if (update.unbind) {
            needOomAdj = updateServiceBindingsSingleUnbindLocked(binder, clist, callingUid,
                    callingPid);
        } else {
            needOomAdj = updateServiceBindingsSingleRebindLocked(binder, clist, update.flags);
        }

        return needOomAdj;
    }

    @GuardedBy("mAm")
    void updateServiceBindingsLocked(List<BindUpdateInfo> updates, int callingUid,
            int callingPid) {
        final long origId = mAm.mInjector.clearCallingIdentity();
        if (Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "updateServiceBindingsLocked()");
        }
        try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_BATCH_UPDATE_REQUEST)) {
            boolean needOomAdj = false;
            for (int i = 0, size = updates.size(); i < size; i++) {
                if (updateServiceBindingsSingleLocked(updates.get(i), callingUid, callingPid)) {
                    needOomAdj = true;
                }
            }

            if (needOomAdj) {
                if (Flags.pscBatchServiceUpdates()) {
                    // Do nothing. The ProcessStateController BatchSession close
                    // would have triggered the update.
                } else {
                    mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_BATCH_UPDATE_REQUEST);
                }
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
            mAm.mInjector.restoreCallingIdentity(origId);
        }
    }

    @GuardedBy("mAm")
    void unbindFinishedLocked(ServiceRecord r, IntentBindRecord b) {
        final long origId = mAm.mInjector.clearCallingIdentity();
        try {
            if (r != null) {
                if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "unbindFinished in " + r
                        + " at " + b + ": apps="
                        + (b != null ? b.apps.size() : 0));

                boolean inDestroying = mDestroyingServices.contains(r);
                if (b != null) {
                    if (b.apps.size() > 0 && !inDestroying) {
                        // Applications have already bound since the last
                        // unbind, so just rebind right here.
                        boolean inFg = false;
                        for (int i=b.apps.size()-1; i>=0; i--) {
                            ProcessRecord client = b.apps.valueAt(i).client;
                            if (client != null && client.getSetSchedGroup()
                                    != SCHED_GROUP_BACKGROUND) {
                                inFg = true;
                                break;
                            }
                        }
                        try {
                            requestServiceBindingLocked(r, b, inFg, true,
                                    SERVICE_BIND_OOMADJ_POLICY_LEGACY);
                        } catch (TransactionTooLargeException e) {
                            // Don't pass this back to ActivityThread, it's unrelated.
                        }
                    } else {
                        // Note to tell the service the next time there is
                        // a new client.
                        b.doRebind = true;
                    }
                }

                serviceDoneExecutingLocked(r, inDestroying, false, false,
                        r.wasOomAdjUpdated() ? OOM_ADJ_REASON_UNBIND_SERVICE : OOM_ADJ_REASON_NONE);
            }
        } finally {
            mAm.mInjector.restoreCallingIdentity(origId);
        }
    }

    @GuardedBy("mAm")
    private final ServiceRecord findServiceLocked(ComponentName name,
            IBinder token, int userId) {
        ServiceRecord r = getServiceByNameLocked(name, userId);
        return r == token ? r : null;
    }

    private final class ServiceLookupResult {
        final ServiceRecord record;
        final String permission;

        /**
         * Set only when we looked up to this service via an alias. Otherwise, it's null.
         */
        @Nullable
        final ComponentName aliasComponent;

        ServiceLookupResult(ServiceRecord _record, ComponentName _aliasComponent) {
            record = _record;
            permission = null;
            aliasComponent = _aliasComponent;
        }

        ServiceLookupResult(String _permission) {
            record = null;
            permission = _permission;
            aliasComponent = null;
        }
    }

    private class ServiceRestarter implements Runnable {
        private ServiceRecord mService;

        void setService(ServiceRecord service) {
            mService = service;
        }

        public void run() {
            synchronized (mAm) {
                performServiceRestartLocked(mService);
            }
        }
    }

    @GuardedBy("mAm")
    private ServiceLookupResult retrieveServiceLocked(Intent service,
            String instanceName, String resolvedType, String callingPackage, int callingPid,
            int callingUid, int userId, boolean createIfNeeded, boolean callingFromFg,
            boolean isBindExternal, boolean allowInstant, boolean inSharedIsolatedProcess,
            boolean inPrivateSharedIsolatedProcess) {
        return retrieveServiceLocked(service, instanceName, false, INVALID_UID, null, resolvedType,
                callingPackage, callingPid, callingUid, userId, createIfNeeded, callingFromFg,
                isBindExternal, allowInstant, null /* fgsDelegateOptions */,
                inSharedIsolatedProcess, inPrivateSharedIsolatedProcess);
    }

    // TODO(b/265746493): Special case for HotwordDetectionService,
    // VisualQueryDetectionService, WearableSensingService and OnDeviceSandboxedInferenceService
    private boolean isPccService(@NonNull ServiceInfo serviceInfo) {
        return (serviceInfo.flags & ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX) != 0
                && (serviceInfo.flags & ServiceInfo.FLAG_EXTERNAL_SERVICE) == 0;
    }

    // TODO(b/265746493): Special case for HotwordDetectionService,
    // VisualQueryDetectionService, WearableSensingService and OnDeviceSandboxedInferenceService
    // Need a cleaner way to append this seInfo.
    String generateAdditionalSeInfoFromService(Intent service, @NonNull ServiceRecord r) {
        if (isPccService(r.serviceInfo)) {
            // The system will run the PCC service in a process with pcc_components sepolicy
            // assigned to it.
            return "";
        }
        if ((r.serviceInfo.flags & ServiceInfo.FLAG_ISOLATED_PROCESS) == 0) {
            // This special casing applies only to isolated services.
            return "";
        }
        if (service == null || service.getAction() == null) {
            return "";
        }

        final String action = service.getAction();
        if (action.equals(HotwordDetectionService.SERVICE_INTERFACE)
                || action.equals(VisualQueryDetectionService.SERVICE_INTERFACE)
                || action.equals(OnDeviceSandboxedInferenceService.SERVICE_INTERFACE)) {
            return ":isolatedComputeApp";
        }

        // WearableSensingService needs additional SeInfo unless it is restricted at the package
        // level via allow-association restrictions.
        if (action.equals(WearableSensingService.SERVICE_INTERFACE)
                && !mAm.hasRestrictedAssociations(r.packageName)) {
            return ":isolatedComputeApp";
        }
        return "";
    }

    /**
     * Updates the SELinux info ({@code seInfo}) for the given {@link ServiceRecord} if the
     * service requires additional SELinux context (e.g. isolated compute services).
     *
     * <p>Note: Defensively copies {@link ServiceRecord#appInfo} (and synchronizes
     * {@link ServiceInfo#applicationInfo}) before mutating {@code seInfo}. Because
     * {@link #updateServiceApplicationInfoLocked(ApplicationInfo)} assigns a single shared
     * {@link ApplicationInfo} reference to all {@link ServiceRecord}s in a package, modifying
     * {@code r.appInfo.seInfo} in place would leak isolated service contexts (such as
     * {@code :isolatedComputeApp}) into non-isolated processes, causing Zygote specialization
     * aborts during process start.
     *
     * @param service The intent used to bind or start the service.
     * @param r The service record to update.
     */
    @VisibleForTesting
    void updateServiceAdditionalSeInfo(Intent service, @NonNull ServiceRecord r) {
        final String seInfo = generateAdditionalSeInfoFromService(service, r);
        if (TextUtils.isEmpty(seInfo) || r.appInfo == null) {
            return;
        }
        final String currentSeInfo = r.appInfo.seInfo;
        final boolean isEmpty = TextUtils.isEmpty(currentSeInfo);
        if (isEmpty || currentSeInfo.indexOf(seInfo) < 0) {
            // Defensively clone ApplicationInfo before updating seInfo to avoid mutating
            // the shared ApplicationInfo instance across all ServiceRecords in the package
            // (e.g. after updateServiceApplicationInfoLocked). This prevents leaking isolated
            // service seInfo (such as ":isolatedComputeApp") into non-isolated processes.
            r.appInfo = new ApplicationInfo(r.appInfo);
            r.serviceInfo.applicationInfo = r.appInfo;
            r.appInfo.seInfo = isEmpty ? seInfo : (currentSeInfo + seInfo);
        }
    }

    @GuardedBy("mAm")
    private ServiceLookupResult retrieveServiceLocked(Intent service,
            String instanceName, boolean isSdkSandboxService, int sdkSandboxClientAppUid,
            String sdkSandboxClientAppPackage, String resolvedType,
            String callingPackage, int callingPid, int callingUid, int userId,
            boolean createIfNeeded, boolean callingFromFg, boolean isBindExternal,
            boolean allowInstant, ForegroundServiceDelegationOptions fgsDelegateOptions,
            boolean inSharedIsolatedProcess, boolean inPrivateSharedIsolatedProcess) {
        return retrieveServiceLocked(service, instanceName, isSdkSandboxService,
                sdkSandboxClientAppUid, sdkSandboxClientAppPackage, resolvedType, callingPackage,
                callingPid, callingUid, userId, createIfNeeded, callingFromFg, isBindExternal,
                allowInstant, fgsDelegateOptions, inSharedIsolatedProcess,
                inPrivateSharedIsolatedProcess, false /* matchQuarantined */);
    }

    @GuardedBy("mAm")
    private ServiceLookupResult retrieveServiceLocked(
            Intent service, String instanceName, boolean isSdkSandboxService,
            int sdkSandboxClientAppUid, String sdkSandboxClientAppPackage, String resolvedType,
            String callingPackage, int callingPid, int callingUid,
            @CanBeCURRENT @UserIdInt int userId,
            boolean createIfNeeded, boolean callingFromFg, boolean isBindExternal,
            boolean allowInstant, ForegroundServiceDelegationOptions fgsDelegateOptions,
            boolean inSharedIsolatedProcess, boolean inPrivateSharedIsolatedProcess,
            boolean matchQuarantined) {
        if (isSdkSandboxService && instanceName == null) {
            throw new IllegalArgumentException("No instanceName provided for sdk sandbox process");
        }

        ServiceRecord r = null;
        if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "retrieveServiceLocked: " + service
                + " type=" + resolvedType + " callingUid=" + callingUid);

        userId = mAm.mUserController.handleIncomingUser(callingPid, callingUid, userId,
                /* allowAll= */false, getAllowMode(service, callingPackage),
                /* name= */ "service", callingPackage);

        ServiceMap smap = getServiceMapLocked(userId);

        // See if the intent refers to an alias. If so, update the intent with the target component
        // name. `resolution` will contain the alias component name, which we need to return
        // to the client.
        final ComponentAliasResolver.Resolution<ComponentName> resolution =
                mAm.mComponentAliasResolver.resolveService(service, resolvedType,
                        /* match flags */ 0, userId, callingUid);

        final ComponentName comp;
        if (instanceName == null) {
            comp = service.getComponent();
        } else {
            final ComponentName realComp = service.getComponent();
            if (realComp == null) {
                throw new IllegalArgumentException("Can't use custom instance name '" + instanceName
                        + "' without expicit component in Intent");
            }
            comp = new ComponentName(realComp.getPackageName(),
                    realComp.getClassName() + ":" + instanceName);
        }

        if (comp != null) {
            r = smap.mServicesByInstanceName.get(comp);
            if (DEBUG_SERVICE && r != null) Slog.v(TAG_SERVICE, "Retrieved by component: " + r);
        }
        if (r == null && !isBindExternal && instanceName == null) {
            Intent.FilterComparison filter = new Intent.FilterComparison(service);
            r = smap.mServicesByIntent.get(filter);
            if (DEBUG_SERVICE && r != null) Slog.v(TAG_SERVICE, "Retrieved by intent: " + r);
        }
        if (r != null) {
            // Compared to resolveService below, the ServiceRecord here is retrieved from
            // ServiceMap so the package visibility doesn't apply to it. We need to filter it.
            if (mAm.getPackageManagerInternal().filterAppAccess(r.packageName, callingUid,
                    userId)) {
                Slog.w(TAG_SERVICE, "Unable to start service " + service + " U=" + userId
                        + ": not found");
                return null;
            }
            if ((r.serviceInfo.flags & ServiceInfo.FLAG_EXTERNAL_SERVICE) != 0
                    && !callingPackage.equals(r.packageName)) {
                // If an external service is running within its own package, other packages
                // should not bind to that instance.
                r = null;
                if (DEBUG_SERVICE) {
                    Slog.v(TAG_SERVICE, "Whoops, can't use existing external service");
                }
            }
        }

        if (r == null && fgsDelegateOptions != null) {
            // Create a ServiceRecord for FGS delegate.
            final ServiceInfo sInfo = new ServiceInfo();
            ApplicationInfo aInfo = null;
            try {
                aInfo = AppGlobals.getPackageManager().getApplicationInfo(
                        fgsDelegateOptions.mClientPackageName,
                        ActivityManagerService.STOCK_PM_FLAGS,
                        userId);
            } catch (RemoteException ex) {
            // pm is in same process, this will never happen.
            }
            if (aInfo == null) {
                throw new SecurityException("startForegroundServiceDelegate failed, "
                        + "could not resolve client package " + callingPackage);
            }
            if (aInfo.uid != fgsDelegateOptions.mClientUid) {
                throw new SecurityException("startForegroundServiceDelegate failed, "
                        + "uid:" + aInfo.uid
                        + " does not match clientUid:" + fgsDelegateOptions.mClientUid);
            }
            sInfo.applicationInfo = aInfo;
            sInfo.packageName = aInfo.packageName;
            sInfo.mForegroundServiceType = fgsDelegateOptions.mForegroundServiceTypes;
            sInfo.processName = aInfo.processName;
            final ComponentName cn = service.getComponent();
            sInfo.name = cn.getClassName();
            if (createIfNeeded) {
                final Intent.FilterComparison filter =
                        new Intent.FilterComparison(service.cloneFilter());
                final ServiceRestarter res = new ServiceRestarter();
                final String processName = getProcessNameForService(sInfo, cn, callingPackage,
                        null /* instanceName */, false /* isSdkSandbox */,
                        false /* inSharedIsolatedProcess */,
                        false /*inPrivateSharedIsolatedProcess*/);
                r = new ServiceRecord(mAm, cn /* name */, cn /* instanceName */,
                        sInfo.applicationInfo.packageName, getServiceUid(sInfo), filter, sInfo,
                        callingFromFg, res, processName,
                        INVALID_UID /* sdkSandboxClientAppUid */,
                        null /* sdkSandboxClientAppPackage */,
                        false /* inSharedIsolatedProcess */);
                r.foregroundId = fgsDelegateOptions.mClientNotificationId;
                r.foregroundNoti = fgsDelegateOptions.mClientNotification;
                res.setService(r);
                smap.mServicesByInstanceName.put(cn, r);
                smap.mServicesByIntent.put(filter, r);
                if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Retrieve created new service: " + r);
                r.updateRecentCallingAppInfo(callingPackage, callingUid);
            }
            updateServiceAdditionalSeInfo(service, r);
            return new ServiceLookupResult(r, resolution.getAlias());
        }

        if (r == null) {
            try {
                long flags = ActivityManagerService.STOCK_PM_FLAGS
                        | PackageManager.MATCH_DEBUG_TRIAGED_MISSING;
                if (allowInstant) {
                    flags |= PackageManager.MATCH_INSTANT;
                }
                if (matchQuarantined) {
                    flags |= PackageManager.MATCH_QUARANTINED_COMPONENTS;
                }
                // TODO: come back and remove this assumption to triage all services
                ResolveInfo rInfo = mAm.getPackageManagerInternal().resolveService(service,
                        resolvedType, flags, userId, callingUid, callingPid);
                ServiceInfo sInfo = rInfo != null ? rInfo.serviceInfo : null;
                if (sInfo == null) {
                    Slog.w(TAG_SERVICE, "Unable to start service " + service + " U=" + userId +
                          ": not found");
                    return null;
                }
                if (instanceName != null
                        && (sInfo.flags & ServiceInfo.FLAG_ISOLATED_PROCESS) == 0
                        && !isSdkSandboxService) {
                    throw new IllegalArgumentException("Can't use instance name '" + instanceName
                            + "' with non-isolated non-sdk sandbox service '" + sInfo.name + "'");
                }
                if (isSdkSandboxService
                        && (sInfo.flags & ServiceInfo.FLAG_ISOLATED_PROCESS) != 0) {
                    throw new IllegalArgumentException("Service cannot be both sdk sandbox and "
                            + "isolated");
                }

                ComponentName className = new ComponentName(sInfo.applicationInfo.packageName,
                                                            sInfo.name);
                ComponentName name = comp != null ? comp : className;
                if (!mAm.validateAssociationAllowedLocked(callingPackage, callingUid,
                        name.getPackageName(), getServiceUid(sInfo),
                        ActivityManagerService.ASSOCIATION_TYPE_SERVICE,
                        service.getExtras())) {
                    String msg = "association not allowed between packages "
                            + callingPackage + " (uid=" + callingUid + ") and "
                            + name.getPackageName() + " (uid=" + getServiceUid(sInfo) + ")";
                    Slog.w(TAG, "Service lookup failed: " + msg);
                    return new ServiceLookupResult(msg);
                }

                // Store the defining packageName and uid, as they might be changed in
                // the ApplicationInfo for external services (which run with the package name
                // and uid of the caller).
                String definingPackageName = sInfo.applicationInfo.packageName;
                int definingUid = getServiceUid(sInfo);
                if ((sInfo.flags & ServiceInfo.FLAG_EXTERNAL_SERVICE) != 0) {
                    if (isBindExternal) {
                        if (!sInfo.exported) {
                            throw new SecurityException("BIND_EXTERNAL_SERVICE failed, "
                                    + className + " is not exported");
                        }
                        if (inPrivateSharedIsolatedProcess) {
                            throw new SecurityException("BIND_PACKAGE_ISOLATED_PROCESS cannot be "
                                    + "applied to an external service.");
                        }
                        if ((sInfo.flags & ServiceInfo.FLAG_ISOLATED_PROCESS) == 0) {
                            throw new SecurityException("BIND_EXTERNAL_SERVICE failed, "
                                    + className + " is not an isolatedProcess");
                        }

                        // Run the service under the calling package's application.
                        ApplicationInfo aInfo = AppGlobals.getPackageManager().getApplicationInfo(
                                callingPackage, ActivityManagerService.STOCK_PM_FLAGS, userId);
                        if (aInfo == null) {
                            throw new SecurityException("BIND_EXTERNAL_SERVICE failed, " +
                                    "could not resolve client package " + callingPackage);
                        }
                        sInfo = new ServiceInfo(sInfo);
                        sInfo.applicationInfo = new ApplicationInfo(sInfo.applicationInfo);
                        sInfo.applicationInfo.packageName = aInfo.packageName;
                        sInfo.applicationInfo.uid = aInfo.uid;
                        name = new ComponentName(aInfo.packageName, name.getClassName());
                        className = new ComponentName(aInfo.packageName,
                                instanceName == null ? className.getClassName()
                                        : (className.getClassName() + ":" + instanceName));
                        service.setComponent(name);
                    } else {
                        throw new SecurityException("BIND_EXTERNAL_SERVICE required for " +
                                name);
                    }
                } else if (isBindExternal) {
                    throw new SecurityException("BIND_EXTERNAL_SERVICE failed, " + name +
                            " is not an externalService");
                }
                if (inSharedIsolatedProcess && inPrivateSharedIsolatedProcess) {
                    throw new SecurityException("Either BIND_SHARED_ISOLATED_PROCESS or "
                            + "BIND_PACKAGE_ISOLATED_PROCESS should be set. Not both.");
                }
                if (inSharedIsolatedProcess || inPrivateSharedIsolatedProcess) {
                    if ((sInfo.flags & ServiceInfo.FLAG_ISOLATED_PROCESS) == 0) {
                        throw new SecurityException("BIND_SHARED_ISOLATED_PROCESS failed, "
                                + className + " is not an isolatedProcess");
                    }
                }
                if (inPrivateSharedIsolatedProcess && isDefaultProcessService(sInfo)) {
                    throw new SecurityException("BIND_PACKAGE_ISOLATED_PROCESS cannot be used for "
                            + "services running in the main app process.");
                }
                if (inSharedIsolatedProcess) {
                    if (instanceName == null) {
                        throw new IllegalArgumentException("instanceName must be provided for "
                                + "binding a service into a shared isolated process.");
                    }
                    if ((sInfo.flags & ServiceInfo.FLAG_ALLOW_SHARED_ISOLATED_PROCESS) == 0) {
                        throw new SecurityException("BIND_SHARED_ISOLATED_PROCESS failed, "
                                + className + " has not set the allowSharedIsolatedProcess "
                                + " attribute.");
                    }
                }
                if (userId > 0) {
                    if (mAm.isSystemUserOnly(sInfo.flags)) {
                        Slog.w(TAG_SERVICE, service + " is only available for the SYSTEM user,"
                                + " calling userId is: " + userId);
                        return null;
                    }

                    if (mAm.isSingleton(sInfo.processName, sInfo.applicationInfo,
                            sInfo.name, sInfo.flags)
                            && mAm.isValidSingletonCall(sInfo.processName, callingUid,
                                    getServiceUid(sInfo))) {
                        userId = 0;
                        smap = getServiceMapLocked(0);
                        // Bypass INTERACT_ACROSS_USERS permission check
                        final long token = mAm.mInjector.clearCallingIdentity();
                        try {
                            ResolveInfo rInfoForUserId0 =
                                    mAm.getPackageManagerInternal().resolveService(service,
                                            resolvedType, flags, userId, callingUid, callingPid);
                            if (rInfoForUserId0 == null) {
                                Slog.w(TAG_SERVICE,
                                        "Unable to resolve service " + service + " U=" + userId
                                                + ": not found");
                                return null;
                            }
                            sInfo = rInfoForUserId0.serviceInfo;
                        } finally {
                            mAm.mInjector.restoreCallingIdentity(token);
                        }
                    }
                    sInfo = new ServiceInfo(sInfo);
                    sInfo.applicationInfo = mAm.getAppInfoForUser(sInfo.applicationInfo, userId);
                }
                r = smap.mServicesByInstanceName.get(name);
                if (DEBUG_SERVICE && r != null) Slog.v(TAG_SERVICE,
                        "Retrieved via pm by intent: " + r);
                if (r == null && createIfNeeded) {
                    final Intent.FilterComparison filter
                            = new Intent.FilterComparison(service.cloneFilter());
                    final ServiceRestarter res = new ServiceRestarter();
                    String processName = getProcessNameForService(sInfo, name, callingPackage,
                            instanceName, isSdkSandboxService, inSharedIsolatedProcess,
                            inPrivateSharedIsolatedProcess);
                    r = new ServiceRecord(mAm, className, name, definingPackageName,
                            definingUid, filter, sInfo, callingFromFg, res,
                            processName, sdkSandboxClientAppUid,
                            sdkSandboxClientAppPackage,
                            (inSharedIsolatedProcess || inPrivateSharedIsolatedProcess));
                    res.setService(r);
                    smap.mServicesByInstanceName.put(name, r);
                    smap.mServicesByIntent.put(filter, r);

                    // Make sure this component isn't in the pending list.
                    for (int i=mPendingServices.size()-1; i>=0; i--) {
                        final ServiceRecord pr = mPendingServices.get(i);
                        if (getServiceUid(pr.serviceInfo) == getServiceUid(sInfo)
                                && pr.instanceName.equals(name)) {
                            if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Remove pending: " + pr);
                            mPendingServices.remove(i);
                        }
                    }
                    for (int i = mPendingBringups.size() - 1; i >= 0; i--) {
                        final ServiceRecord pr = mPendingBringups.keyAt(i);
                        if (getServiceUid(pr.serviceInfo) == getServiceUid(sInfo)
                                && pr.instanceName.equals(name)) {
                            if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Remove pending bringup: " + pr);
                            mPendingBringups.removeAt(i);
                        }
                    }
                    if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Retrieve created new service: " + r);
                }
            } catch (RemoteException ex) {
                // pm is in same process, this will never happen.
            }
        }
        if (r != null) {
            r.updateRecentCallingAppInfo(callingPackage, callingUid);
            if (!mAm.validateAssociationAllowedLocked(callingPackage, callingUid,
                    r.packageName, getServiceUid(r),
                    ActivityManagerService.ASSOCIATION_TYPE_SERVICE,
                    service.getExtras())) {
                String msg = "association not allowed between packages "
                        + callingPackage + " (uid=" + callingUid + ") and "
                        + r.packageName + " (uid=" + getServiceUid(r) + ")";
                Slog.w(TAG, "Service lookup failed: " + msg);
                return new ServiceLookupResult(msg);
            }
            if (!mAm.mIntentFirewall.checkService(r.name, service, callingUid,
                    callingPid, resolvedType, r.appInfo)) {
                return new ServiceLookupResult("blocked by firewall");
            }
            if (mAm.checkComponentPermission(r.permission, callingPid, callingUid,
                    getServiceUid(r), r.exported) != PERMISSION_GRANTED) {
                if (!r.exported) {
                    Slog.w(TAG, "Permission Denial: Accessing service " + r.shortInstanceName
                            + " from pid=" + callingPid
                            + ", uid=" + callingUid
                            + " that is not exported from uid " + getServiceUid(r));
                    return new ServiceLookupResult("not exported from uid "
                            + getServiceUid(r));
                }
                Slog.w(TAG, "Permission Denial: Accessing service " + r.shortInstanceName
                        + " from pid=" + callingPid
                        + ", uid=" + callingUid
                        + " requires " + r.permission);
                return new ServiceLookupResult(r.permission);
            } else if ((Manifest.permission.BIND_HOTWORD_DETECTION_SERVICE.equals(r.permission)
                    || Manifest.permission.BIND_VISUAL_QUERY_DETECTION_SERVICE.equals(r.permission)
                    || Manifest.permission.BIND_WEARABLE_SENSING_SERVICE.equals(r.permission)
                    || Manifest.permission.BIND_ON_DEVICE_SANDBOXED_INFERENCE_SERVICE.equals(
                    r.permission))
                    && callingUid != Process.SYSTEM_UID) {
                // Hotword detection and visual query detection must run in its own sandbox, and we
                // don't even trust its enclosing application to bind to it - only the system.
                // TODO(b/185746653) remove this special case and generalize
                Slog.w(TAG, "Permission Denial: Accessing service " + r.shortInstanceName
                        + " from pid=" + callingPid
                        + ", uid=" + callingUid
                        + " requiring permission " + r.permission
                        + " can only be bound to from the system.");
                return new ServiceLookupResult("can only be bound to "
                        + "by the system.");
            } else if (r.permission != null && callingPackage != null) {
                final int opCode = AppOpsManager.permissionToOpCode(r.permission);
                if (opCode != AppOpsManager.OP_NONE && mAm.getAppOpsManager().checkOpNoThrow(
                        opCode, callingUid, callingPackage) != AppOpsManager.MODE_ALLOWED) {
                    Slog.w(TAG, "Appop Denial: Accessing service " + r.shortInstanceName
                            + " from pid=" + callingPid
                            + ", uid=" + callingUid
                            + " requires appop " + AppOpsManager.opToName(opCode));
                    return null;
                }
            }

            updateServiceAdditionalSeInfo(service, r);
            return new ServiceLookupResult(r, resolution.getAlias());
        }
        return null;
    }

    private int getAllowMode(Intent service, @Nullable String callingPackage) {
        if (callingPackage != null && service.getComponent() != null
                && callingPackage.equals(service.getComponent().getPackageName())) {
            return ActivityManagerInternal.ALLOW_PROFILES_OR_NON_FULL;
        } else {
            return ActivityManagerInternal.ALLOW_NON_FULL_IN_PROFILE;
        }
    }

    /**
     * Bump the given service record into executing state.
     *
     * @param oomAdjReason The caller requests it to perform the oomAdjUpdate not {@link
     *                     ActivityManagerInternal#OOM_ADJ_REASON_NONE}.
     */
    @GuardedBy("mAm")
    private void bumpServiceExecutingLocked(
            ServiceRecord r, boolean fg, String why, @OomAdjReason int oomAdjReason,
            boolean skipTimeoutIfPossible,
            @ServiceBindingOomAdjPolicy int serviceBindingOomAdjPolicy) {
        if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, ">>> EXECUTING "
                + why + " of " + r + " in app " + r.getHostProcess());
        else if (DEBUG_SERVICE_EXECUTING) Slog.v(TAG_SERVICE_EXECUTING, ">>> EXECUTING "
                + why + " of " + r.shortInstanceName);

        // For b/34123235: Services within the system server won't start until SystemServer
        // does Looper.loop(), so we shouldn't try to start/bind to them too early in the boot
        // process. However, since there's a little point of showing the ANR dialog in that case,
        // let's suppress the timeout until PHASE_THIRD_PARTY_APPS_CAN_START.
        //
        // (Note there are multiple services start at PHASE_THIRD_PARTY_APPS_CAN_START too,
        // which technically could also trigger this timeout if there's a system server
        // that takes a long time to handle PHASE_THIRD_PARTY_APPS_CAN_START, but that shouldn't
        // happen.)
        boolean timeoutNeeded = true;
        if ((mAm.mBootPhase < SystemService.PHASE_THIRD_PARTY_APPS_CAN_START)
                && (r.getHostProcess() != null)
                && (r.getHostProcess().getPid() == ActivityManagerService.MY_PID)) {

            Slog.w(TAG, "Too early to start/bind service in system_server: Phase=" + mAm.mBootPhase
                    + " " + r.getComponentName());
            timeoutNeeded = false;
        }

        // If the process is frozen or to be frozen, and we want to skip the timeout, skip it.
        final boolean shouldSkipTimeout = skipTimeoutIfPossible && r.getHostProcess() != null
                && (r.getHostProcess().mOptRecord.isPendingFreeze()
                || r.getHostProcess().mOptRecord.isFrozen());

        try (SyncBatchSession batch = mAm.mProcessStateController.startServiceBatchSession(
                oomAdjReason)) {
            if (batch != null && (serviceBindingOomAdjPolicy
                    & SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CONNECT) != 0) {
                // Batch session is active and this binding won't affect the service host process's
                // importance. Mark the service host process as skippable for the session.
                batch.skipProcDueToServiceBindPolicy(r.getHostProcess());
            }
            ProcessServiceRecord psr;
            if (r.executeNesting == 0) {
                r.executeFg = fg;
                synchronized (mAm.mProcessStats.mLock) {
                    final ServiceState stracker = r.getTracker();
                    if (stracker != null) {
                        stracker.setExecuting(true, mAm.mProcessStats.getMemFactorLocked(),
                                SystemClock.uptimeMillis());
                    }
                }
                if (r.getHostProcess() != null) {
                    psr = r.getHostProcess().mServices;
                    mAm.mProcessStateController.startExecutingService(psr, r);
                    mAm.mProcessStateController.setExecServicesFg(psr,
                            psr.isExecServicesFg() || fg);
                    if (timeoutNeeded && psr.numberOfExecutingServices() == 1) {
                        if (!shouldSkipTimeout) {
                            scheduleServiceTimeoutLocked(r.getHostProcess());
                        } else {
                            r.getHostProcess().mServices.noteScheduleServiceTimeoutPending(true);
                        }
                    }
                }
            } else if (r.getHostProcess() != null && fg) {
                psr = r.getHostProcess().mServices;
                if (!psr.isExecServicesFg()) {
                    mAm.mProcessStateController.setExecServicesFg(psr, true);
                    if (timeoutNeeded) {
                        if (!shouldSkipTimeout) {
                            scheduleServiceTimeoutLocked(r.getHostProcess());
                        } else {
                            r.getHostProcess().mServices.noteScheduleServiceTimeoutPending(true);
                        }
                    }
                }
            }
            final boolean isEligibleForUpdate = r.getHostProcess() != null
                    && (Flags.fixBoundServiceStateOnClientDeath()
                    || r.getHostProcess().getProcState() > ActivityManager.PROCESS_STATE_SERVICE);
            if (isEligibleForUpdate) {
                // Enqueue the oom adj target anyway for opportunistic oom adj updates.
                mAm.enqueueOomAdjTargetLocked(r.getHostProcess());
                r.updateOomAdjSeq();
                if (oomAdjReason != OOM_ADJ_REASON_NONE) {
                    // Force an immediate oomAdjUpdate, so the client app could be in the correct
                    // process state before doing any service related transactions
                    if (Flags.pscBatchServiceUpdates()) {
                        // Do nothing. The ProcessStateController BatchSession close
                        // would have triggered the update.
                    } else {
                        mAm.updateOomAdjPendingTargetsLocked(oomAdjReason);
                    }
                }
            }
        }
        r.executeFg |= fg;
        r.executeNesting++;
        r.executingStart = SystemClock.uptimeMillis();
    }

    @GuardedBy("mAm")
    private final boolean requestServiceBindingLocked(ServiceRecord r, IntentBindRecord b,
            boolean execInFg, boolean rebind,
            @ServiceBindingOomAdjPolicy int serviceBindingOomAdjPolicy)
            throws TransactionTooLargeException {
        if (r.getHostProcess() == null || r.getHostProcess().getThread() == null) {
            // If service is not currently running, can't yet bind.
            return false;
        }
        if (DEBUG_SERVICE) Slog.d(TAG_SERVICE, "requestBind " + b + ": requested=" + b.requested
                + " rebind=" + rebind);
        final boolean skipOomAdj = (serviceBindingOomAdjPolicy
                & SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_BIND) != 0;
        if ((!b.requested || rebind) && b.apps.size() > 0) {
            try (SyncBatchSession batch = mAm.mProcessStateController.startServiceBatchSession(
                    OOM_ADJ_REASON_BIND_SERVICE)) {
                final boolean skipTimeout = skipOomAdj;
                bumpServiceExecutingLocked(r, execInFg, "bind",
                        skipOomAdj ? OOM_ADJ_REASON_NONE : OOM_ADJ_REASON_BIND_SERVICE,
                        skipTimeout, serviceBindingOomAdjPolicy);
                if (Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
                    Trace.instant(Trace.TRACE_TAG_ACTIVITY_MANAGER, "requestServiceBinding="
                            + b.intent.getIntent() + ". bindSeq=" + mBindServiceSeqCounter);
                }
                if (batch != null && !skipOomAdj) {
                    // Must trigger the update before the scheduleBindService IPC is sent out, so
                    // that the process is in correct state before it tries to do anything.
                    batch.triggerUpdate(OOM_ADJ_REASON_BIND_SERVICE);
                }
                r.getHostProcess().getThread().scheduleBindService(r, b, b.intent.getIntent(),
                        rebind, r.getHostProcess().getReportedProcState(),
                        mBindServiceSeqCounter++);
                if (!rebind) {
                    if (Flags.trackOnBindForServiceAnr()) {
                        if (!b.requested) {
                            b.requested = true;
                            r.incrementPendingBindCount();
                        }
                    } else {
                        b.requested = true;
                    }
                }
                b.hasBound = true;
                b.doRebind = false;
            } catch (TransactionTooLargeException e) {
                // Keep the executeNesting count accurate.
                if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Crashed while binding " + r, e);
                final boolean inDestroying = mDestroyingServices.contains(r);
                serviceDoneExecutingLocked(r, inDestroying, inDestroying, false,
                        r.wasOomAdjUpdated() ? OOM_ADJ_REASON_UNBIND_SERVICE : OOM_ADJ_REASON_NONE);
                throw e;
            } catch (RemoteException e) {
                if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Crashed while binding " + r);
                // Keep the executeNesting count accurate.
                final boolean inDestroying = mDestroyingServices.contains(r);
                serviceDoneExecutingLocked(r, inDestroying, inDestroying, false,
                        r.wasOomAdjUpdated() ? OOM_ADJ_REASON_UNBIND_SERVICE : OOM_ADJ_REASON_NONE);
                return false;
            }
        }
        return true;
    }

    /** @return {@code true} if the restart is scheduled. */
    @VisibleForTesting
    @GuardedBy("mAm")
    boolean scheduleServiceRestartLocked(ServiceRecord r, boolean allowCancel) {
        if (mAm.mAtmInternal.isShuttingDown()) {
            Slog.w(TAG, "Not scheduling restart of crashed service " + r.shortInstanceName
                    + " - system is shutting down");
            return false;
        }

        ServiceMap smap = getServiceMapLocked(r.userId);
        if (smap.mServicesByInstanceName.get(r.instanceName) != r) {
            ServiceRecord cur = smap.mServicesByInstanceName.get(r.instanceName);
            Slog.wtf(TAG, "Attempting to schedule restart of " + r
                    + " when found in map: " + cur);
            return false;
        }

        final long now = SystemClock.uptimeMillis();

        final String reason;
        final int oldPosInRestarting = mRestartingServices.indexOf(r);
        boolean inRestarting = oldPosInRestarting != -1;
        if ((r.serviceInfo.applicationInfo.flags
                &ApplicationInfo.FLAG_PERSISTENT) == 0) {
            long minDuration = mAm.mConstants.SERVICE_RESTART_DURATION;
            long resetTime = mAm.mConstants.SERVICE_RESET_RUN_DURATION;
            boolean canceled = false;

            // Any delivered but not yet finished starts should be put back
            // on the pending list.
            final int N = r.deliveredStarts.size();
            if (N > 0) {
                for (int i=N-1; i>=0; i--) {
                    ServiceRecord.StartItem si = r.deliveredStarts.get(i);
                    si.removeUriPermissionsLocked();
                    if (si.intent == null) {
                        // We'll generate this again if needed.
                    } else if (!allowCancel
                            || (si.deliveryCount < ServiceRecord.MAX_DELIVERY_COUNT
                                    && si.doneExecutingCount
                                            < ServiceRecord.MAX_DONE_EXECUTING_COUNT)) {
                        r.pendingStarts.add(0, si);
                        long dur = SystemClock.uptimeMillis() - si.deliveredTime;
                        dur *= 2;
                        if (minDuration < dur) minDuration = dur;
                        if (resetTime < dur) resetTime = dur;
                    } else {
                        Slog.w(TAG,
                                "Canceling start item " + si.intent + " in service "
                                        + r.shortInstanceName);
                        canceled = true;
                    }
                }
                r.deliveredStarts.clear();
            }

            if (allowCancel) {
                final boolean shouldStop = r.canStopIfKilled(canceled);
                if (shouldStop && !r.hasAutoCreateConnections()) {
                    // Nothing to restart.
                    return false;
                }
                reason = (r.isStartRequested() && !shouldStop)
                        ? SERVICE_RESTART_REASON_START_REQUESTED_STR
                        : SERVICE_RESTART_REASON_CONNECTION_STR;
            } else {
                reason = SERVICE_RESTART_REASON_FORCED_STR;
            }

            r.totalRestartCount++;
            if (r.restartDelay == 0) {
                r.restartCount++;
                r.restartDelay = minDuration;
            } else if (r.crashCount > 1) {
                r.restartDelay = mAm.mConstants.BOUND_SERVICE_CRASH_RESTART_DURATION
                        * (r.crashCount - 1);
            } else {
                // If it has been a "reasonably long time" since the service
                // was started, then reset our restart duration back to
                // the beginning, so we don't infinitely increase the duration
                // on a service that just occasionally gets killed (which is
                // a normal case, due to process being killed to reclaim memory).
                if (now > (r.restartTime+resetTime)) {
                    r.restartCount = 1;
                    r.restartDelay = minDuration;
                } else {
                    r.restartDelay *= mAm.mConstants.SERVICE_RESTART_DURATION_FACTOR;
                    if (r.restartDelay < minDuration) {
                        r.restartDelay = minDuration;
                    }
                }
            }

            final int jitterMs = calculateRestartDurationJitterMs();
            if (isServiceRestartBackoffEnabledLocked(r.packageName)) {
                r.restartDelay += jitterMs;
                r.nextRestartTime = r.mEarliestRestartTime = now + r.restartDelay;

                if (inRestarting) {
                    // Take it out of the list temporarily for easier maintenance of the list.
                    mRestartingServices.remove(oldPosInRestarting);
                    inRestarting = false;
                }
                adjustServiceRestartTimeForSpacingLocked(r, now);
            } else {
                // It's been forced to ignore the restart backoff, fix the delay here.
                r.restartDelay = mAm.mConstants.SERVICE_RESTART_DURATION + jitterMs;
                r.nextRestartTime = now + r.restartDelay;
            }
        } else {
            // Persistent processes are immediately restarted, so there is no
            // reason to hold of on restarting their services.
            r.totalRestartCount++;
            r.restartCount = 0;
            r.restartDelay = 0;
            r.mEarliestRestartTime = 0;
            r.nextRestartTime = now;
            reason = SERVICE_RESTART_REASON_PERSISTENT_STR;
        }

        r.mRestartSchedulingTime = now;
        if (!inRestarting) {
            if (oldPosInRestarting == -1) {
                r.createdFromFg = false;
                synchronized (mAm.mProcessStats.mLock) {
                    r.makeRestarting(mAm.mProcessStats.getMemFactorLocked(),
                            SystemClock.uptimeMillis());
                }
            }
            boolean added = false;
            for (int i = 0, size = mRestartingServices.size(); i < size; i++) {
                final ServiceRecord r2 = mRestartingServices.get(i);
                if (r2.nextRestartTime > r.nextRestartTime) {
                    mRestartingServices.add(i, r);
                    added = true;
                    break;
                }
            }
            if (!added) {
                mRestartingServices.add(r);
            }
        }

        cancelForegroundNotificationLocked(r);

        performScheduleRestartLocked(r, "Scheduling", reason, now);

        final int callingUid = mAm.mInjector.getCallingUid();
        final int callingPid = mAm.mInjector.getCallingPid();
        final long combinedFlags = r.getCombinedServiceBindFlags();
        PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "service_restart_scheduled")
                .usingProcessNamedTrack(
                        SERVICE_STATE_TRACK_NAME.hashCode(), SERVICE_STATE_TRACK_NAME)
                .beginProto()
                .beginNested(SERVICE_STATE_CHANGED_EVENT)
                .addField(UID, getServiceUid(r))
                .addField(PID, r.getHostPid())
                .addField(CALLER_UID, callingUid)
                .addField(CALLER_PID, callingPid)
                .addField(COMPONENT_NAME, r.shortInstanceName)
                .addField(REASON_ENUM, serviceRestartReasonToProtoEnum(reason))
                .addField(BIND_FLAGS_32, getBindFlags32(combinedFlags))
                .addField(BIND_FLAGS_32_TO_64, getBindFlags32To64(combinedFlags))
                .endNested()
                .endProto()
                .emit();

        return true;
    }

    private static int serviceRestartReasonToProtoEnum(String reason) {
        if (reason == null) {
            return SERVICE_RESTART_REASON_UNKNOWN;
        }
        return switch (reason) {
            case SERVICE_RESTART_REASON_START_REQUESTED_STR ->
                SERVICE_RESTART_REASON_START_REQUESTED;
            case SERVICE_RESTART_REASON_CONNECTION_STR -> SERVICE_RESTART_REASON_CONNECTION;
            case SERVICE_RESTART_REASON_FORCED_STR -> SERVICE_RESTART_REASON_FORCED;
            case SERVICE_RESTART_REASON_PERSISTENT_STR -> SERVICE_RESTART_REASON_PERSISTENT;
            default -> SERVICE_RESTART_REASON_UNKNOWN;
        };
    }

    private int calculateRestartDurationJitterMs() {
        int jitterMs = mAm.mConstants.SERVICE_RESTART_DURATION_JITTER;
        if (jitterMs > 0 && Flags.randomizeAmRestartDelay()) {
            // Clamp to prevent overflow. A bound <= 0 throws an IllegalArgumentException in
            // nextInt(), which would crash system_server if jitterMs == Integer.MAX_VALUE.
            jitterMs = Math.min(jitterMs, Integer.MAX_VALUE - 1);
            return mRandom.nextInt(jitterMs + 1);
        }
        return 0;
    }

    @GuardedBy("mAm")
    private void adjustServiceRestartTimeForSpacingLocked(@NonNull ServiceRecord r,
            @UptimeMillisLong long now) {
        if (mRestartingServices.isEmpty()) {
            // Apply the extra delay even if it's the only one in the list.
            final long extraDelay = getExtraRestartTimeInBetweenLocked();
            r.nextRestartTime = Math.max(now + extraDelay, r.nextRestartTime);
            r.restartDelay = r.nextRestartTime - now;
        } else {
            // Make sure that we don't end up restarting a bunch of services
            // all at the same time.
            boolean repeat;
            final long restartTimeBetween = getExtraRestartTimeInBetweenLocked()
                    + mAm.mConstants.SERVICE_MIN_RESTART_TIME_BETWEEN;
            do {
                repeat = false;
                final long nextRestartTime = r.nextRestartTime;
                // mRestartingServices is sorted by nextRestartTime.
                for (int i = mRestartingServices.size() - 1; i >= 0; i--) {
                    final ServiceRecord r2 = mRestartingServices.get(i);
                    final long nextRestartTime2 = r2.nextRestartTime;
                    if (nextRestartTime >= (nextRestartTime2 - restartTimeBetween)
                            && nextRestartTime < (nextRestartTime2 + restartTimeBetween)) {
                        r.nextRestartTime = nextRestartTime2 + restartTimeBetween;
                        r.restartDelay = r.nextRestartTime - now;
                        repeat = true;
                        break;
                    } else if (nextRestartTime >= nextRestartTime2 + restartTimeBetween) {
                        // This spot fulfills our needs, bail out.
                        break;
                    }
                }
            } while (repeat);
        }
    }

    @GuardedBy("mAm")
    void performScheduleRestartLocked(ServiceRecord r, @NonNull String scheduling,
            @NonNull String reason, @UptimeMillisLong long now) {

        // If the service is waiting to become a foreground service, remove the pending
        // SERVICE_FOREGROUND_TIMEOUT_MSG msg, and set fgWaiting to false, so next time the service
        // is brought up, scheduleServiceForegroundTransitionTimeoutLocked() can be called again and
        // a new SERVICE_FOREGROUND_TIMEOUT_MSG is scheduled in SERVICE_START_FOREGROUND_TIMEOUT
        // again.
        if (r.fgRequired && r.fgWaiting) {
            mServiceFGAnrTimer.cancel(r);
            r.fgWaiting = false;
        }

        mAm.mHandler.removeCallbacks(r.restarter);
        mAm.mHandler.postAtTime(r.restarter, r.nextRestartTime);
        r.nextRestartTime = now + r.restartDelay;
        Slog.w(TAG, scheduling + " restart of crashed service "
                + r.shortInstanceName + " in " + r.restartDelay + "ms for " + reason);
        EventLog.writeEvent(EventLogTags.AM_SCHEDULE_SERVICE_RESTART,
                r.userId, r.shortInstanceName, r.restartDelay);
    }

    /**
     * Reschedule service restarts based on the given memory pressure.
     *
     * @param prevMemFactor The previous memory factor.
     * @param curMemFactor The current memory factor.
     * @param reason The human-readable text about why we're doing rescheduling.
     * @param now The uptimeMillis
     */
    @GuardedBy("mAm")
    void rescheduleServiceRestartOnMemoryPressureIfNeededLocked(@MemFactor int prevMemFactor,
            @MemFactor int curMemFactor, @NonNull String reason, @UptimeMillisLong long now) {
        final boolean enabled = mAm.mConstants.mEnableExtraServiceRestartDelayOnMemPressure;
        if (!enabled) {
            return;
        }
        performRescheduleServiceRestartOnMemoryPressureLocked(
                mAm.mConstants.mExtraServiceRestartDelayOnMemPressure[prevMemFactor],
                mAm.mConstants.mExtraServiceRestartDelayOnMemPressure[curMemFactor], reason, now);
    }

    /**
     * Reschedule service restarts based on if the extra delays are enabled or not.
     *
     * @param prevEnabled The previous state of whether or not it's enabled.
     * @param curEnabled The current state of whether or not it's enabled.
     * @param now The uptimeMillis
     */
    @GuardedBy("mAm")
    void rescheduleServiceRestartOnMemoryPressureIfNeededLocked(boolean prevEnabled,
            boolean curEnabled, @UptimeMillisLong long now) {
        if (prevEnabled == curEnabled) {
            return;
        }
        final @MemFactor int memFactor = mAm.mAppProfiler.getLastMemoryLevelLocked();
        final long delay = mAm.mConstants.mExtraServiceRestartDelayOnMemPressure[memFactor];
        performRescheduleServiceRestartOnMemoryPressureLocked(prevEnabled ? delay : 0,
                curEnabled ? delay : 0, "config", now);
    }

    /**
     * Rescan the list of pending restarts, reschedule them if needed.
     *
     * @param extraRestartTimeBetween The extra interval between restarts.
     * @param minRestartTimeBetween The minimal interval between restarts.
     * @param reason The human-readable text about why we're doing rescheduling.
     * @param now The uptimeMillis
     */
    @GuardedBy("mAm")
    void rescheduleServiceRestartIfPossibleLocked(long extraRestartTimeBetween,
            long minRestartTimeBetween, @NonNull String reason, @UptimeMillisLong long now) {
        final long restartTimeBetween = extraRestartTimeBetween + minRestartTimeBetween;
        final long spanForInsertOne = restartTimeBetween * 2; // Min space to insert a restart.

        long lastRestartTime = now;
        int lastRestartTimePos = -1; // The list index where the "lastRestartTime" comes from.
        for (int i = 0, size = mRestartingServices.size(); i < size; i++) {
            final ServiceRecord r = mRestartingServices.get(i);
            if ((r.serviceInfo.applicationInfo.flags & ApplicationInfo.FLAG_PERSISTENT) != 0
                    || !isServiceRestartBackoffEnabledLocked(r.packageName)) {
                lastRestartTime = r.nextRestartTime;
                lastRestartTimePos = i;
                continue;
            }
            if (lastRestartTime + restartTimeBetween <= r.mEarliestRestartTime) {
                // Bounded by the earliest restart time, honor it; but we also need to
                // check if the interval between the earlist and its prior one is enough or not.
                r.nextRestartTime = Math.max(now, Math.max(r.mEarliestRestartTime, i > 0
                        ? mRestartingServices.get(i - 1).nextRestartTime + restartTimeBetween
                        : 0));
            } else {
                if (lastRestartTime <= now) {
                    // It hasn't moved, this is the first one (besides persistent process),
                    // we don't need to insert the minRestartTimeBetween for it, but need
                    // the extraRestartTimeBetween still.
                    r.nextRestartTime = Math.max(now, Math.max(r.mEarliestRestartTime,
                            r.mRestartSchedulingTime + extraRestartTimeBetween));
                } else {
                    r.nextRestartTime = Math.max(now, lastRestartTime + restartTimeBetween);
                }
                if (i > lastRestartTimePos + 1) {
                    // Move the current service record ahead in the list.
                    mRestartingServices.remove(i);
                    mRestartingServices.add(lastRestartTimePos + 1, r);
                }
            }
            // Find the next available slot to insert one if there is any
            for (int j = lastRestartTimePos + 1; j <= i; j++) {
                final ServiceRecord r2 = mRestartingServices.get(j);
                final long timeInBetween = r2.nextRestartTime - (j == 0 ? lastRestartTime
                        : mRestartingServices.get(j - 1).nextRestartTime);
                if (timeInBetween >= spanForInsertOne) {
                    break;
                }
                lastRestartTime = r2.nextRestartTime;
                lastRestartTimePos = j;
            }
            r.restartDelay = r.nextRestartTime - now;
            performScheduleRestartLocked(r, "Rescheduling", reason, now);
        }
    }

    @GuardedBy("mAm")
    void performRescheduleServiceRestartOnMemoryPressureLocked(long oldExtraDelay,
            long newExtraDelay, @NonNull String reason, @UptimeMillisLong long now) {
        final long delta = newExtraDelay - oldExtraDelay;
        if (delta == 0) {
            return;
        }
        if (delta > 0) {
            final long restartTimeBetween = mAm.mConstants.SERVICE_MIN_RESTART_TIME_BETWEEN
                    + newExtraDelay;
            long lastRestartTime = now;
            // Make the delay in between longer.
            for (int i = 0, size = mRestartingServices.size(); i < size; i++) {
                final ServiceRecord r = mRestartingServices.get(i);
                if ((r.serviceInfo.applicationInfo.flags & ApplicationInfo.FLAG_PERSISTENT) != 0
                        || !isServiceRestartBackoffEnabledLocked(r.packageName)) {
                    lastRestartTime = r.nextRestartTime;
                    continue;
                }
                boolean reschedule = false;
                if (lastRestartTime <= now) {
                    // It hasn't moved, this is the first one (besides persistent process),
                    // we don't need to insert the minRestartTimeBetween for it, but need
                    // the newExtraDelay still.
                    final long oldVal = r.nextRestartTime;
                    r.nextRestartTime = Math.max(now, Math.max(r.mEarliestRestartTime,
                            r.mRestartSchedulingTime + newExtraDelay));
                    reschedule = r.nextRestartTime != oldVal;
                } else if (r.nextRestartTime - lastRestartTime < restartTimeBetween) {
                    r.nextRestartTime = Math.max(lastRestartTime + restartTimeBetween, now);
                    reschedule = true;
                }
                r.restartDelay = r.nextRestartTime - now;
                lastRestartTime = r.nextRestartTime;
                if (reschedule) {
                    performScheduleRestartLocked(r, "Rescheduling", reason, now);
                }
            }
        } else if (delta < 0) {
            // Make the delay in between shorter, we'd do a rescan and reschedule.
            rescheduleServiceRestartIfPossibleLocked(newExtraDelay,
                    mAm.mConstants.SERVICE_MIN_RESTART_TIME_BETWEEN, reason, now);
        }
    }

    @GuardedBy("mAm")
    long getExtraRestartTimeInBetweenLocked() {
        if (!mAm.mConstants.mEnableExtraServiceRestartDelayOnMemPressure) {
            return 0;
        }
        final @MemFactor int memFactor = mAm.mAppProfiler.getLastMemoryLevelLocked();
        return mAm.mConstants.mExtraServiceRestartDelayOnMemPressure[memFactor];
    }

    @GuardedBy("mAm")
    // Suppress GuardedBy as ServiceRecordInternal#isStartRequested is guarded by mServiceLock,
    // which is the ActivityManagerService instance (mAm) held here.
    @SuppressWarnings("GuardedBy")
    final void performServiceRestartLocked(ServiceRecord r) {
        if (!mRestartingServices.contains(r)) {
            return;
        }
        // When FLAG_SKIP_RESTARTING_SERVICES_ON_APP_IDLE is enabled, check app start mode
        // restrictions at restart execution time. If the app's start mode is restricted
        // (e.g. app idle), unschedule the restart and skip bringing up the service.
        if (Flags.skipRestartingServicesOnAppIdle()
                && r.isStartRequested()
                && mAm.getAppStartModeLOSP(getServiceUid(r), r.packageName,
                        r.appInfo.targetSdkVersion, -1, false, false, false)
                        != ActivityManager.APP_START_MODE_NORMAL) {
            Slog.i(TAG, "Not restarting service " + r.shortInstanceName
                    + " due to app start mode restriction");
            mAm.mProcessStateController.setStartRequested(r, false);
            bringDownServiceIfNeededLocked(r, false, false, false,
                    SERVICE_BIND_OOMADJ_POLICY_LEGACY, "app start mode restriction", -1, -1);

            // Only explicitly exit if bringDownServiceIfNeededLocked truly tore down the service
            if (!mRestartingServices.contains(r)) {
                return;
            }
        }
        final @NeededReason int needed = r.getNeededReasonsLocked(false, false);
        if (needed == ServiceRecord.NEEDED_NONE) {
            // Paranoia: is this service actually needed?  In theory a service that is not
            // needed should never remain on the restart list.  In practice...  well, there
            // have been bugs where this happens, and bad things happen because the process
            // ends up just being cached, so quickly killed, then restarted again and again.
            // Let's not let that happen.
            Slog.wtf(TAG, "Restarting service that is not needed: " + r);
            return;
        }
        // Don't restart yet if all auto-create clients are frozen and no
        // explicit start request exists.
        if (needed == ServiceRecord.NEEDED_BY_AUTO_CREATE
                && (!Flags.fixServiceRestartDeferral() || !r.isPersistent())
                && !r.hasNonFrozenAutoCreateConnections()) {
            Slog.d(TAG_SERVICE, "Delaying restart of " + r + " because all clients are frozen");
            return;
        }
        try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_START_SERVICE)) {
            bringUpServiceLocked(r, r.intent.getIntent().getFlags(), r.createdFromFg, true, false,
                    false, true, SERVICE_BIND_OOMADJ_POLICY_LEGACY);
        } catch (TransactionTooLargeException e) {
            // Ignore, it's been logged and nothing upstack cares.
        } finally {
            if (Flags.pscBatchServiceUpdates()) {
                // Do nothing. The ProcessStateController BatchSession close would have triggered
                // the update.
            } else {
                /* Will be a no-op if nothing pending */
                mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_START_SERVICE);
            }
        }
    }

    /**
     * Called when a process is unfrozen. Triggers restarts of any services it binds to
     * that were deferred due to the client being frozen.
     */
    @GuardedBy("mAm")
    void onProcessUnfrozenLocked(@NonNull ProcessServiceRecord psr) {
        final long now = SystemClock.uptimeMillis();
        for (int i = 0; i < psr.numberOfConnections(); i++) {
            final ConnectionRecord cr = psr.getConnectionAt(i);
            if (cr.hasFlag(Context.BIND_AUTO_CREATE)) {
                final ServiceRecord sr = cr.getService();
                // If the service is scheduled for restart, only do it now if the
                // scheduled time has already passed. Otherwise, let the existing
                // restart timer handle it to respect the backoff policy.
                if (now >= sr.nextRestartTime && mRestartingServices.contains(sr)) {
                    performServiceRestartLocked(sr);
                }
            }
        }
    }

    @VisibleForTesting
    @GuardedBy("mAm")
    boolean unscheduleServiceRestartLocked(ServiceRecord r, int callingUid,
            boolean force) {
        if (!force && r.restartDelay == 0) {
            if (Flags.fixServiceRestartDeferral()) {
                // With restart deferral, restartDelay == 0 alone is no longer sufficient
                // to tell if a service is not restarting vs. pending restart (e.g. deferred
                // or updated by memory pressure). We check if it is absent from the restarting
                // list to safely fast-exit, while keeping the persistent process check to
                // preserve legacy behavior for persistent services.
                if (r.isPersistent() || !mRestartingServices.contains(r)) {
                    return false;
                }
            } else {
                return false;
            }
        }
        // Remove from the restarting list; if the service is currently on the
        // restarting list, or the call is coming from another app, then this
        // service has become of much more interest so we reset the restart interval.
        boolean removed = mRestartingServices.remove(r);
        if (removed || callingUid != getServiceUid(r)) {
            r.resetRestartCounter();
        }
        if (removed) {
            clearRestartingIfNeededLocked(r);
        }
        mAm.mHandler.removeCallbacks(r.restarter);
        return true;
    }

    @GuardedBy("mAm")
    private void clearRestartingIfNeededLocked(ServiceRecord r) {
        if (r.restartTracker != null) {
            // If this is the last restarting record with this tracker, then clear
            // the tracker's restarting state.
            boolean stillTracking = false;
            for (int i=mRestartingServices.size()-1; i>=0; i--) {
                if (mRestartingServices.get(i).restartTracker == r.restartTracker) {
                    stillTracking = true;
                    break;
                }
            }
            if (!stillTracking) {
                synchronized (mAm.mProcessStats.mLock) {
                    r.restartTracker.setRestarting(false, mAm.mProcessStats.getMemFactorLocked(),
                            SystemClock.uptimeMillis());
                }
                r.restartTracker = null;
            }
        }
    }

    /**
     * Toggle service restart backoff policy, used by {@link ActivityManagerShellCommand}.
     */
    @GuardedBy("mAm")
    void setServiceRestartBackoffEnabledLocked(@NonNull String packageName, boolean enable,
            @NonNull String reason) {
        if (!enable) {
            if (mRestartBackoffDisabledPackages.contains(packageName)) {
                // Already disabled, do nothing.
                return;
            }
            mRestartBackoffDisabledPackages.add(packageName);

            final long now = SystemClock.uptimeMillis();
            for (int i = 0, size = mRestartingServices.size(); i < size; i++) {
                final ServiceRecord r = mRestartingServices.get(i);
                if (TextUtils.equals(r.packageName, packageName)) {
                    final long remaining = r.nextRestartTime - now;
                    if (remaining > mAm.mConstants.SERVICE_RESTART_DURATION) {
                        r.restartDelay = mAm.mConstants.SERVICE_RESTART_DURATION;
                        r.nextRestartTime = now + r.restartDelay;
                        performScheduleRestartLocked(r, "Rescheduling", reason, now);
                    }
                }
                // mRestartingServices is sorted by nextRestartTime.
                Collections.sort(mRestartingServices,
                        (a, b) -> (int) (a.nextRestartTime - b.nextRestartTime));
            }
        } else {
            removeServiceRestartBackoffEnabledLocked(packageName);
            // For the simplicity, we are not going to reschedule its pending restarts
            // when we turn the backoff policy back on.
        }
    }

    @GuardedBy("mAm")
    private void removeServiceRestartBackoffEnabledLocked(@NonNull String packageName) {
        mRestartBackoffDisabledPackages.remove(packageName);
    }

    /**
     * @return {@code false} if the given package has been disable from enforcing the service
     * restart backoff policy, used by {@link ActivityManagerShellCommand}.
     */
    @GuardedBy("mAm")
    boolean isServiceRestartBackoffEnabledLocked(@NonNull String packageName) {
        return !mRestartBackoffDisabledPackages.contains(packageName);
    }

    @GuardedBy("mAm")
    String bringUpServiceLocked(ServiceRecord r, int intentFlags, boolean execInFg,
            boolean whileRestarting, boolean permissionsReviewRequired, boolean packageFrozen,
            boolean enqueueOomAdj, @ServiceBindingOomAdjPolicy int serviceBindingOomAdjPolicy)
            throws TransactionTooLargeException {
        try {
            if (Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
                Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                        "bringUpServiceLocked: " + r.shortInstanceName);
            }
            return bringUpServiceInnerLocked(r, intentFlags, execInFg, whileRestarting,
                    permissionsReviewRequired, packageFrozen, enqueueOomAdj,
                    serviceBindingOomAdjPolicy);
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }
    }

    @GuardedBy("mAm")
    private String bringUpServiceInnerLocked(ServiceRecord r, int intentFlags, boolean execInFg,
            boolean whileRestarting, boolean permissionsReviewRequired, boolean packageFrozen,
            boolean enqueueOomAdj, @ServiceBindingOomAdjPolicy int serviceBindingOomAdjPolicy)
            throws TransactionTooLargeException {
        final int callingUid = mAm.mInjector.getCallingUid();
        final int callingPid = mAm.mInjector.getCallingPid();
        if (r.getHostProcess() != null && r.getHostProcess().isThreadReady()) {
            r.updateOomAdjSeq();
            sendServiceArgsLocked(r, execInFg, false);
            return null;
        }

        if (!whileRestarting && mRestartingServices.contains(r)) {
            // If waiting for a restart, then do nothing.
            return null;
        }

        final long startTimeNs = SystemClock.uptimeNanos();

        if (DEBUG_SERVICE) {
            Slog.v(TAG_SERVICE, "Bringing up " + r + " " + r.intent + " fg=" + r.fgRequired);
        }

        // We are now bringing the service up, so no longer in the
        // restarting state.
        if (mRestartingServices.remove(r)) {
            clearRestartingIfNeededLocked(r);
        }

        // Make sure this service is no longer considered delayed, we are starting it now.
        if (r.delayed) {
            if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE, "REM FR DELAY LIST (bring up): " + r);
            getServiceMapLocked(r.userId).mDelayedStartList.remove(r);
            r.delayed = false;
        }

        // Make sure that the user who owns this service is started.  If not,
        // we don't want to allow it to run.
        if (!mAm.mUserController.hasStartedUserState(r.userId)) {
            String msg = "Unable to launch app "
                    + r.appInfo.packageName + "/"
                    + getServiceUid(r) + " for service "
                    + r.intent.getIntent() + ": user " + r.userId + " is stopped";
            Slog.w(TAG, msg);
            bringDownServiceLocked(r, enqueueOomAdj, serviceBindingOomAdjPolicy,
                    callingUid, callingPid);
            return msg;
        }

        // Report usage if binding is from a different package except for explicitly exempted
        // bindings
        if (!r.appInfo.packageName.equals(r.mRecentCallingPackage)
                && !r.isNotAppComponentUsage) {
            mAm.mUsageStatsService.reportEvent(
                    r.packageName, r.userId, UsageEvents.Event.APP_COMPONENT_USED);
        }

        try {
            mAm.mPackageManagerInt.notifyComponentUsed(
                    r.packageName, r.userId, r.mRecentCallingPackage, r.toString());
        } catch (IllegalArgumentException e) {
            Slog.w(TAG, "Failed trying to unstop package "
                    + r.packageName + ": " + e);
        }

        final boolean isolated = (r.serviceInfo.flags&ServiceInfo.FLAG_ISOLATED_PROCESS) != 0;
        final String procName = r.processName;
        final boolean isPcc = (r.serviceInfo.flags & ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX) != 0;
        final String hostingType;
        if (r.isStartRequested() && (whileRestarting || !r.pendingStarts.isEmpty())) {
            hostingType = HostingRecord.HOSTING_TYPE_STARTED_SERVICE;
        } else {
            hostingType = HostingRecord.HOSTING_TYPE_BOUND_SERVICE;
        }
        HostingRecord hostingRecord = new HostingRecord(
                hostingType, r.instanceName,
                r.definingPackageName, r.definingUid, r.serviceInfo.processName,
                getHostingRecordTriggerType(r), r.mIsNativeIsolated, isPcc, r.mRecentCallingUid,
                r.getRecentCallerProcessName());
        ProcessRecord app;

        if (!isolated) {
            final int uid = getServiceUid(r);
            app = mAm.getProcessRecordLocked(procName, uid);
            if (DEBUG_MU) Slog.v(TAG_MU, "bringUpServiceLocked: uid=" + uid
                        + " app=" + app);
            if (app != null) {
                final IApplicationThread thread = app.getThread();
                final int pid = app.getPid();
                final UidRecord uidRecord = app.getUidRecord();
                if (app.isThreadReady()) {
                    try {
                        if (Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
                            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                                    "realStartServiceLocked: " + r.shortInstanceName);
                        }
                        app.addPackage(r.appInfo.packageName, r.appInfo.longVersionCode,
                                mAm.mProcessStats);
                        realStartServiceLocked(r, app, thread, pid, uidRecord, execInFg,
                                enqueueOomAdj, serviceBindingOomAdjPolicy);
                        return null;
                    } catch (TransactionTooLargeException e) {
                        throw e;
                    } catch (RemoteException e) {
                        Slog.w(TAG, "Exception when starting service " + r.shortInstanceName, e);
                    } finally {
                        Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
                    }

                    // If a dead object exception was thrown -- fall through to
                    // restart the application.
                }
            }
        } else {
            if (r.inSharedIsolatedProcess) {
                app = mAm.mProcessList.getSharedIsolatedProcess(procName, getServiceUid(r),
                        r.appInfo.packageName);
                if (app != null) {
                    final IApplicationThread thread = app.getThread();
                    final int pid = app.getPid();
                    final UidRecord uidRecord = app.getUidRecord();
                    r.isolationHostProc = app;
                    if (app.isThreadReady()) {
                        try {
                            if (Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
                                Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                                        "realStartServiceLocked: " + r.shortInstanceName);
                            }
                            realStartServiceLocked(r, app, thread, pid, uidRecord, execInFg,
                                    enqueueOomAdj, SERVICE_BIND_OOMADJ_POLICY_LEGACY);
                            return null;
                        } catch (TransactionTooLargeException e) {
                            throw e;
                        } catch (RemoteException e) {
                            Slog.w(TAG, "Exception when starting service " + r.shortInstanceName,
                                    e);
                        } finally {
                            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
                        }
                        // If a dead object exception was thrown -- fall through to
                        // restart the application.
                    }
                } else {
                    app = null;
                }
            } else {
                // If this service runs in an isolated process, then each time
                // we call startProcessLocked() we will get a new isolated
                // process, starting another process if we are currently waiting
                // for a previous process to come up.  To deal with this, we store
                // in the service any current isolated process it is running in or
                // waiting to have come up.
                app = r.isolationHostProc;
                if (WebViewZygote.isMultiprocessEnabled()
                        && r.serviceInfo.packageName.equals(WebViewZygote.getPackageName())) {
                    // The WebView Zygote variant must match the service type: Native WebView Zygote
                    // cannot host Java services (e.g., JS Sandbox), and Java WebView Zygote cannot
                    // host native-only services (e.g., native-only WebView renderer).
                    if (WebViewZygote.isNativeWebViewZygoteEnabled() == r.mIsNativeIsolated) {
                        hostingRecord = HostingRecord.byWebviewZygote(hostingType, r.instanceName,
                                r.definingPackageName,
                                r.definingUid, r.serviceInfo.processName, r.mIsNativeIsolated,
                                r.mRecentCallingUid, r.getRecentCallerProcessName());
                    }
                }
                if ((r.serviceInfo.flags & ServiceInfo.FLAG_USE_APP_ZYGOTE) != 0) {
                    hostingRecord = HostingRecord.byAppZygote(hostingType, r.instanceName,
                            r.definingPackageName,
                            r.definingUid, r.serviceInfo.processName, r.mIsNativeIsolated,
                            r.mRecentCallingUid, r.getRecentCallerProcessName());
                }
            }
        }

        // Not running -- get it started, and enqueue this service record
        // to be executed when the app comes up.
        if (app == null && !permissionsReviewRequired && !packageFrozen) {
            // Fixup the seInfo as the service's app info might have been updated during restart.
            updateServiceAdditionalSeInfo(r.intent.getIntent(), r);
            // TODO (chriswailes): Change the Zygote policy flags based on if the launch-for-service
            //  was initiated from a notification tap or not.
            if (r.isSdkSandbox) {
                final int uid = Process.toSdkSandboxUid(r.sdkSandboxClientAppUid);
                app = mAm.startSdkSandboxProcessLocked(procName, r.appInfo, true, intentFlags,
                        hostingRecord, ZYGOTE_POLICY_FLAG_EMPTY, uid, r.sdkSandboxClientAppPackage);
                r.isolationHostProc = app;
            } else {
                int policy = ZYGOTE_POLICY_FLAG_EMPTY;
                if (r.mIsNativeIsolated) {
                    policy |= ZYGOTE_POLICY_FLAG_NATIVE_PROCESS;
                }
                app = mAm.startProcessLocked(procName, r.appInfo, true, intentFlags, hostingRecord,
                        policy, false, isolated);
            }
            if (app == null) {
                String msg = "Unable to launch app "
                        + r.appInfo.packageName + "/"
                        + getServiceUid(r) + " for service "
                        + r.intent.getIntent() + ": process is bad";
                Slog.w(TAG, msg);
                bringDownServiceLocked(r, enqueueOomAdj, serviceBindingOomAdjPolicy,
                        callingUid, callingPid);
                return msg;
            }
            mAm.mProcessList.getAppStartInfoTracker().handleProcessServiceStart(startTimeNs, app,
                    r);
            if (isolated) {
                r.isolationHostProc = app;
            }
        }

        if (r.fgRequired) {
            if (DEBUG_FOREGROUND_SERVICE) {
                Slog.v(TAG, "Allowlisting " + UserHandle.formatUid(getServiceUid(r))
                        + " for fg-service launch");
            }
            mAm.tempAllowlistUidLocked(getServiceUid(r),
                    mAm.mConstants.mServiceStartForegroundTimeoutMs, REASON_SERVICE_LAUNCH,
                    "fg-service-launch",
                    TEMPORARY_ALLOW_LIST_TYPE_FOREGROUND_SERVICE_ALLOWED,
                    r.mRecentCallingUid);
        }

        if (!mPendingServices.contains(r)) {
            mPendingServices.add(r);
        }

        if (r.delayedStop) {
            // Oh and hey we've already been asked to stop!
            r.delayedStop = false;
            if (r.isStartRequested()) {
                if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE,
                        "Applying delayed stop (in bring up): " + r);
                stopServiceLocked(r, enqueueOomAdj, serviceBindingOomAdjPolicy,
                        callingUid, callingPid);
            }
        }

        return null;
    }

    private String getHostingRecordTriggerType(ServiceRecord r) {
        if (Manifest.permission.BIND_JOB_SERVICE.equals(r.permission)
                && r.mRecentCallingUid == SYSTEM_UID) {
            return HostingRecord.TRIGGER_TYPE_JOB;
        }
        return HostingRecord.TRIGGER_TYPE_UNKNOWN;
    }

    @GuardedBy("mAm")
    private void requestServiceBindingsLocked(ServiceRecord r, boolean execInFg,
            @ServiceBindingOomAdjPolicy int serviceBindingOomAdjPolicy)
            throws TransactionTooLargeException {
        for (int i=r.bindings.size()-1; i>=0; i--) {
            IntentBindRecord ibr = r.bindings.valueAt(i);
            if (!requestServiceBindingLocked(r, ibr, execInFg, false, serviceBindingOomAdjPolicy)) {
                break;
            }
        }
    }

    @ServiceBindingOomAdjPolicy
    @GuardedBy("mAm")
    private int getServiceBindingOomAdjPolicyForAddLocked(ProcessRecord clientApp,
            ProcessRecord hostApp, ConnectionRecord cr) {
        @ServiceBindingOomAdjPolicy int policy = SERVICE_BIND_OOMADJ_POLICY_LEGACY;
        if (clientApp != null && hostApp != null) {
            if (clientApp == hostApp) {
                policy = DEFAULT_SERVICE_NO_BUMP_BIND_POLICY_FLAG;
            }
            if ((policy & SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CONNECT) == 0) {
                // Binding between two different processes.
                // Check if the caller has a better process state, oom adj score,
                // or if the caller has more capabilities.
                if (!mAm.mOomAdjuster.evaluateServiceConnectionAdd(clientApp, hostApp, cr)) {
                    // Running an oom adjuster won't be give the host app a better score, skip it.
                    policy = DEFAULT_SERVICE_NO_BUMP_BIND_POLICY_FLAG;
                }
            }
            // Non cached processes can possibly be frozen, always check their freezability.
            if (clientApp.isFreezable()) {
                policy |= SERVICE_BIND_OOMADJ_POLICY_FREEZE_CALLER;
            }
        }
        return policy;
    }

    @ServiceBindingOomAdjPolicy
    @GuardedBy("mAm")
    private int getServiceBindingOomAdjPolicyForRemovalLocked(ProcessRecord clientApp,
            ProcessRecord hostApp, ConnectionRecord cr) {
        @ServiceBindingOomAdjPolicy int policy = SERVICE_BIND_OOMADJ_POLICY_LEGACY;
        if (clientApp != null && hostApp != null
                && cr != null) {
            if (clientApp == hostApp) {
                policy = DEFAULT_SERVICE_NO_BUMP_BIND_POLICY_FLAG;
            } else {
                if (!mAm.mOomAdjuster.evaluateServiceConnectionRemoval(clientApp, hostApp, cr)) {
                    // Running an oom adjuster won't be give the host app a better score, skip it.
                    policy = DEFAULT_SERVICE_NO_BUMP_BIND_POLICY_FLAG;
                }
            }
        }
        return policy;
    }

    /**
     * Note the name of this method should not be confused with the started services concept.
     * The "start" here means bring up the instance in the client, and this method is called
     * from bindService() as well.
     */
    @GuardedBy("mAm")
    void realStartServiceLocked(ServiceRecord r, ProcessRecord app,
            IApplicationThread thread, int pid, UidRecord uidRecord, boolean execInFg,
            boolean enqueueOomAdj, @ServiceBindingOomAdjPolicy int serviceBindingOomAdjPolicy)
            throws RemoteException {
        final int callingUid = mAm.mInjector.getCallingUid();
        final int callingPid = mAm.mInjector.getCallingPid();
        if (thread == null) {
            throw new RemoteException();
        }
        if (DEBUG_MU)
            Slog.v(TAG_MU, "realStartServiceLocked, ServiceRecord.uid = " + getServiceUid(r)
                    + ", ProcessRecord.uid = " + app.uid);
        try (SyncBatchSession batch = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_START_SERVICE)) {
            if (batch != null && (serviceBindingOomAdjPolicy
                    & SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CREATE) != 0) {
                // Batch session is active and this binding won't affect the service host process's
                // importance. Mark the service host process as skippable for the session.
                batch.skipProcDueToServiceBindPolicy(app);
            }

            r.setProcess(app, thread, pid, uidRecord);
            final long now = SystemClock.uptimeMillis();
            r.restartTime = now;
            mAm.mProcessStateController.setServiceLastActivityTime(r, now);
            final boolean skipOomAdj = (serviceBindingOomAdjPolicy
                    & SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CREATE) != 0;
            final ProcessServiceRecord psr = app.mServices;
            final boolean newService = psr.startService(r);
            final boolean skipTimeout = skipOomAdj;
            bumpServiceExecutingLocked(r, execInFg, "create",
                    OOM_ADJ_REASON_NONE /* use "none" to avoid extra oom adj */,
                    skipTimeout, serviceBindingOomAdjPolicy);
            mAm.updateLruProcessLocked(app, false, null);
            updateServiceForegroundLocked(psr, /* oomAdj= */ false);
            // Skip the oom adj update if it's a self-binding, the Service#onCreate() will be
            // running at its current adj score.
            if (!skipOomAdj) {
                // Force an immediate oomAdjUpdate, so the host app could be in the correct
                // process state before doing any service related transactions
                mAm.enqueueOomAdjTargetLocked(app);
                r.updateOomAdjSeq();
                if (Flags.pscBatchServiceUpdates()) {
                    // Do nothing. The ProcessStateController BatchSession close
                    // would have triggered the update.
                } else {
                    mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_START_SERVICE);
                }
            } else {
                // Since we skipped the oom adj update, the Service#onCreate() might be running
                // in the cached state, if the service process drops into the cached state after
                // the call. But there is still a grace period before freezing it, so we should
                // be fine in terms of not getting an ANR.
            }

            boolean created = false;
            try {
                if (LOG_SERVICE_START_STOP) {
                    String nameTerm;
                    int lastPeriod = r.shortInstanceName.lastIndexOf('.');
                    nameTerm = lastPeriod >= 0 ? r.shortInstanceName.substring(lastPeriod)
                            : r.shortInstanceName;
                    EventLogTags.writeAmCreateService(
                            r.userId, System.identityHashCode(r), nameTerm, r.getHostProcess().uid,
                            pid);
                }

                final int uid = getServiceUid(r);
                final String packageName = r.name.getPackageName();
                final String serviceName = r.name.getClassName();
                FrameworkStatsLog.write(FrameworkStatsLog.SERVICE_LAUNCH_REPORTED, uid, packageName,
                        serviceName);
                mAm.mBatteryStatsService.noteServiceStartLaunch(uid, packageName, serviceName);
                if (batch != null) {
                    // Must trigger the update before the scheduleCreateService IPC is sent out, so
                    // that the process is in correct state before it tries to do anything.
                    batch.triggerUpdate(OOM_ADJ_REASON_BIND_SERVICE);
                }
                thread.scheduleCreateService(r, r.serviceInfo,
                        null /* compatInfo (unused but need to keep method signature) */,
                        app.getReportedProcState());
                r.postNotification(false);
                created = true;
            } catch (DeadObjectException e) {
                Slog.w(TAG, "Application dead when creating service " + r);
                mAm.appDiedLocked(app, "Died when creating service",
                        REASON_OTHER, SUBREASON_UNKNOWN);
                throw e;
            } finally {
                if (!created) {
                    // Keep the executeNesting count accurate.
                    final boolean inDestroying = mDestroyingServices.contains(r);
                    serviceDoneExecutingLocked(r, inDestroying, inDestroying, false,
                            r.wasOomAdjUpdated() ? OOM_ADJ_REASON_STOP_SERVICE
                                    : OOM_ADJ_REASON_NONE);

                    // Cleanup.
                    if (newService) {
                        psr.stopService(r);
                        r.setProcess(null, null, 0, null);
                    }

                    // Retry.
                    if (!inDestroying) {
                        scheduleServiceRestartLocked(r, false);
                    }
                }
            }

            if (r.allowlistManager) {
                psr.mAllowlistManager = true;
            }

            requestServiceBindingsLocked(r, execInFg, serviceBindingOomAdjPolicy);

            updateServiceClientActivitiesLocked(psr, null, true);

            if (newService && created) {
                psr.addBoundClientUidsOfNewService(r);
            }
        }

        // If the service is in the started state, and there are no
        // pending arguments, then fake up one so its onStartCommand() will
        // be called.
        if (r.isStartRequested() && r.callStart && r.pendingStarts.size() == 0) {
            r.pendingStarts.add(new ServiceRecord.StartItem(r, false, r.makeNextStartId(), null,
                    null, 0, 0, null, null, ActivityManager.PROCESS_STATE_UNKNOWN));
        }

        sendServiceArgsLocked(r, execInFg, r.wasOomAdjUpdated());

        if (r.delayed) {
            if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE, "REM FR DELAY LIST (new proc): " + r);
            getServiceMapLocked(r.userId).mDelayedStartList.remove(r);
            r.delayed = false;
        }

        if (r.delayedStop) {
            // Oh and hey we've already been asked to stop!
            r.delayedStop = false;
            if (r.isStartRequested()) {
                if (DEBUG_DELAYED_STARTS) Slog.v(TAG_SERVICE,
                        "Applying delayed stop (from start): " + r);
                stopServiceLocked(r, enqueueOomAdj, serviceBindingOomAdjPolicy,
                        callingUid, callingPid);
            }
        }
    }

    @GuardedBy("mAm")
    private final void sendServiceArgsLocked(ServiceRecord r, boolean execInFg,
            boolean oomAdjusted) throws TransactionTooLargeException {
        final int N = r.pendingStarts.size();
        if (N == 0) {
            return;
        }
        try (SyncBatchSession batch = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_START_SERVICE)) {
            ArrayList<ServiceStartArgs> args = new ArrayList<>();

            while (r.pendingStarts.size() > 0) {
                ServiceRecord.StartItem si = r.pendingStarts.remove(0);
                if (DEBUG_SERVICE) {
                    Slog.v(TAG_SERVICE,
                            "Sending arguments to: " + r + " " + r.intent + " args=" + si.intent);
                }
                if (si.intent == null && N > 1) {
                    // If somehow we got a dummy null intent in the middle,
                    // then skip it.  DO NOT skip a null intent when it is
                    // the only one in the list -- this is to support the
                    // onStartCommand(null) case.
                    continue;
                }
                si.deliveredTime = SystemClock.uptimeMillis();
                r.deliveredStarts.add(si);
                si.deliveryCount++;
                if (si.neededGrants != null) {
                    mAm.mUgmInternal.grantUriPermissionUncheckedFromIntent(
                            si.neededGrants, si.getUriPermissionsLocked());
                }
                mAm.grantImplicitAccess(
                        r.userId, si.intent, si.callingId, UserHandle.getAppId(getServiceUid(r)));
                bumpServiceExecutingLocked(r, execInFg, "start",
                        OOM_ADJ_REASON_NONE /* use "none" to avoid extra oom adj */,
                        false, SERVICE_BIND_OOMADJ_POLICY_LEGACY);
                if (r.fgRequired && !r.fgWaiting) {
                    if (!r.isForeground()) {
                        if (DEBUG_BACKGROUND_CHECK) {
                            Slog.i(TAG,
                                    "Launched service must call startForeground() within timeout: "
                                            + r);
                        }
                        scheduleServiceForegroundTransitionTimeoutLocked(r);
                    } else {
                        if (DEBUG_BACKGROUND_CHECK) {
                            Slog.i(TAG, "Service already foreground; no new timeout: " + r);
                        }
                        r.fgRequired = false;
                    }
                }
                int flags = 0;
                if (si.deliveryCount > 1) {
                    flags |= Service.START_FLAG_RETRY;
                }
                if (si.doneExecutingCount > 0) {
                    flags |= Service.START_FLAG_REDELIVERY;
                }
                args.add(new ServiceStartArgs(si.taskRemoved, si.id, flags, si.intent));
            }

            if (!oomAdjusted) {
                mAm.enqueueOomAdjTargetLocked(r.getHostProcess());
                if (Flags.pscBatchServiceUpdates()) {
                    // Do nothing. The ProcessStateController BatchSession close
                    // would have triggered the update.
                } else {
                    mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_START_SERVICE);
                }
            }
            if (batch != null) {
                // Must trigger the update before the scheduleServiceArgs IPC is sent out, so
                // that the process is in correct state before it tries to do anything.
                batch.triggerUpdate(OOM_ADJ_REASON_START_SERVICE);
            }

            ParceledListSlice<ServiceStartArgs> slice = new ParceledListSlice<>(args);
            slice.setInlineCountLimit(4);
            Exception caughtException = null;
            try {
                r.getHostProcess().getThread().scheduleServiceArgs(r, slice);
            } catch (TransactionTooLargeException e) {
                if (DEBUG_SERVICE) {
                    Slog.v(TAG_SERVICE, "Transaction too large for " + args.size()
                            + " args, first: " + args.get(0).args);
                }
                Slog.w(TAG, "Failed delivering service starts", e);
                caughtException = e;
            } catch (RemoteException e) {
                // Remote process gone...  we'll let the normal cleanup take care of this.
                if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Crashed while sending args: " + r);
                Slog.w(TAG, "Failed delivering service starts", e);
                caughtException = e;
            } catch (Exception e) {
                Slog.w(TAG, "Unexpected exception", e);
                caughtException = e;
            }

            if (caughtException != null) {
                // Keep nesting count correct
                final boolean inDestroying = mDestroyingServices.contains(r);
                for (int i = 0, size = args.size(); i < size; i++) {
                    serviceDoneExecutingLocked(r, inDestroying, inDestroying, true,
                            OOM_ADJ_REASON_STOP_SERVICE);
                }
                if (Flags.pscBatchServiceUpdates()) {
                    // Do nothing. The ProcessStateController BatchSession close
                    // would have triggered the update.
                } else {
                    /* Will be a no-op if nothing pending */
                    mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_STOP_SERVICE);
                }
                if (caughtException instanceof TransactionTooLargeException) {
                    throw (TransactionTooLargeException) caughtException;
                }
            }
        }
    }

    @GuardedBy("mAm")
    private void bringDownServiceIfNeededLocked(ServiceRecord r, boolean knowConn,
            boolean hasConn, boolean enqueueOomAdj,
            @ServiceBindingOomAdjPolicy int serviceBindingOomAdjPolicy, String debugReason,
            int callingUid, int callingPid) {
        if (DEBUG_SERVICE) {
            Slog.i(TAG, "Bring down service for " + debugReason + " :" + r.toString());
        }

        if (r.isNeededLocked(knowConn, hasConn)) {
            return;
        }

        // Are we in the process of launching?
        if (mPendingServices.contains(r)) {
            return;
        }

        bringDownServiceLocked(r, enqueueOomAdj, serviceBindingOomAdjPolicy, callingUid,
                callingPid);
    }

    @GuardedBy("mAm")
    private void bringDownServiceLocked(ServiceRecord r, boolean enqueueOomAdj,
            @ServiceBindingOomAdjPolicy int serviceBindingOomAdjPolicy, int callingUid,
            int callingPid) {
        try (SyncBatchSession batch = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_STOP_SERVICE)) {
            if (batch != null && (serviceBindingOomAdjPolicy
                    & SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CONNECT) != 0) {
                // Batch session is active and this binding won't affect the service host process's
                // importance. Mark the service host process as skippable for the session.
                batch.skipProcDueToServiceBindPolicy(r.getHostProcess());
            }

            if (r.isShortFgs()) {
                // FGS can be stopped without the app calling stopService() or stopSelf(),
                // due to force-app-standby, or from Task Manager.
                Slog.w(TAG_SERVICE, "Short FGS brought down without stopping: " + r);
                maybeStopShortFgsTimeoutLocked(r);
            }

            // Report to all of the connections that the service is no longer
            // available.
            ArrayMap<IBinder, ArrayList<ConnectionRecord>> connections = r.getConnections();
            for (int conni = connections.size() - 1; conni >= 0; conni--) {
                ArrayList<ConnectionRecord> c = connections.valueAt(conni);
                for (int i = 0; i < c.size(); i++) {
                    ConnectionRecord cr = c.get(i);

                    removePccProxyIfNeededLocked(cr);

                    // There is still a connection to the service that is
                    // being brought down.  Mark it as dead.
                    cr.serviceDead = true;
                    cr.stopAssociation();
                    final ComponentName clientSideComponentName =
                            cr.aliasComponent != null ? cr.aliasComponent : r.name;
                    try {
                        cr.conn.connected(clientSideComponentName, null, null, true);
                    } catch (Exception e) {
                        Slog.w(TAG, "Failure disconnecting service " + r.shortInstanceName
                                + " to connection " + c.get(i).conn.asBinder()
                                + " (in " + c.get(i).binding.client.processName + ")", e);
                    }
                }
            }

            boolean oomAdjusted = r.wasOomAdjUpdated();

            // Tell the service that it has been unbound.
            if (r.getHostProcess() != null && r.getHostProcess().isThreadReady()) {
                for (int i = r.bindings.size() - 1; i >= 0; i--) {
                    IntentBindRecord ibr = r.bindings.valueAt(i);
                    if (DEBUG_SERVICE) {
                        Slog.v(TAG_SERVICE,
                                "Bringing down binding " + ibr + ": hasBound=" + ibr.hasBound);
                    }
                    if (ibr.hasBound) {
                        try {
                            final boolean skipTimeout = oomAdjusted;
                            bumpServiceExecutingLocked(r, false, "bring down unbind",
                                    oomAdjusted ? OOM_ADJ_REASON_NONE
                                            : OOM_ADJ_REASON_UNBIND_SERVICE,
                                    skipTimeout,
                                    serviceBindingOomAdjPolicy);
                            oomAdjusted |= r.wasOomAdjUpdated();
                            ibr.hasBound = false;
                            ibr.requested = false;
                            r.getHostProcess().getThread().scheduleUnbindService(r, ibr,
                                    ibr.intent.getIntent());
                        } catch (Exception e) {
                            Slog.w(TAG, "Exception when unbinding service "
                                    + r.shortInstanceName, e);
                            serviceProcessGoneLocked(r, enqueueOomAdj);
                            break;
                        }
                    }
                }
            }

            // Check to see if the service had been started as foreground, but being
            // brought down before actually showing a notification.  That is not allowed.
            if (r.fgRequired) {
                Slog.w(TAG_SERVICE,
                        "Bringing down service while still waiting for start foreground: "
                                + r);
                r.fgRequired = false;
                r.fgWaiting = false;
                synchronized (mAm.mProcessStats.mLock) {
                    ServiceState stracker = r.getTracker();
                    if (stracker != null) {
                        stracker.setForeground(false, mAm.mProcessStats.getMemFactorLocked(),
                                SystemClock.uptimeMillis());
                    }
                }
                mAm.mAppOpsService.finishOperation(AppOpsManager.getToken(mAm.mAppOpsService),
                        AppOpsManager.OP_START_FOREGROUND, getServiceUid(r),
                        r.packageName, null);
                mServiceFGAnrTimer.cancel(r);
                if (r.getHostProcess() != null) {
                    Message msg = mAm.mHandler.obtainMessage(
                            ActivityManagerService.SERVICE_FOREGROUND_CRASH_MSG);
                    SomeArgs args = SomeArgs.obtain();
                    args.arg1 = r.getHostProcess();
                    args.arg2 = r.toString();
                    args.arg3 = r.getComponentName();

                    msg.obj = args;
                    mAm.mHandler.sendMessage(msg);
                }
            }

            final long combinedFlags = r.getCombinedServiceBindFlags();
            PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "service_destroy")
                    .usingProcessNamedTrack(
                            SERVICE_STATE_TRACK_NAME.hashCode(), SERVICE_STATE_TRACK_NAME)
                    .beginProto()
                    .beginNested(SERVICE_STATE_CHANGED_EVENT)
                    .addField(UID, getServiceUid(r))
                    .addField(PID, r.getHostPid())
                    .addField(CALLER_UID, callingUid)
                    .addField(CALLER_PID, callingPid)
                    .addField(COMPONENT_NAME, r.shortInstanceName)
                    .addField(BIND_FLAGS_32, getBindFlags32(combinedFlags))
                    .addField(BIND_FLAGS_32_TO_64, getBindFlags32To64(combinedFlags))
                    .endNested()
                    .endProto()
                    .emit();

            if (DEBUG_SERVICE) {
                RuntimeException here = new RuntimeException();
                Slog.v(TAG_SERVICE, "Bringing down " + r + " " + r.intent, here);
            }
            r.destroyTime = SystemClock.uptimeMillis();
            if (LOG_SERVICE_START_STOP) {
                EventLogTags.writeAmDestroyService(
                        r.userId, System.identityHashCode(r),
                        (r.getHostProcess() != null) ? r.getHostProcess().getPid() : -1);
            }

            final ServiceMap smap = getServiceMapLocked(r.userId);
            ServiceRecord found = smap.mServicesByInstanceName.remove(r.instanceName);

            // Note when this method is called by bringUpServiceLocked(), the service is not found
            // in mServicesByInstanceName and found will be null.
            if (found != null && found != r) {
                // This is not actually the service we think is running...  this should not happen,
                // but if it does, fail hard.
                smap.mServicesByInstanceName.put(r.instanceName, found);
                throw new IllegalStateException("Bringing down " + r + " but actually running "
                        + found);
            }
            smap.mServicesByIntent.remove(r.intent);
            r.totalRestartCount = 0;
            unscheduleServiceRestartLocked(r, 0, true);

            // Also make sure it is not on the pending list.
            for (int i = mPendingServices.size() - 1; i >= 0; i--) {
                if (mPendingServices.get(i) == r) {
                    mPendingServices.remove(i);
                    if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Removed pending: " + r);
                }
            }
            if (mPendingBringups.remove(r) != null) {
                if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Removed pending bringup: " + r);
            }

            cancelForegroundNotificationLocked(r);
            final boolean exitingFg = r.isForeground();
            if (exitingFg) {
                maybeStopShortFgsTimeoutLocked(r);
                decActiveForegroundAppLocked(smap, r);
                synchronized (mAm.mProcessStats.mLock) {
                    ServiceState stracker = r.getTracker();
                    if (stracker != null) {
                        stracker.setForeground(false, mAm.mProcessStats.getMemFactorLocked(),
                                SystemClock.uptimeMillis());
                    }
                }
                mAm.mAppOpsService.finishOperation(
                        AppOpsManager.getToken(mAm.mAppOpsService),
                        AppOpsManager.OP_START_FOREGROUND, getServiceUid(r),
                        r.packageName, null);
                unregisterAppOpCallbackLocked(r);
                r.mFgsExitTime = SystemClock.uptimeMillis();
                logFGSStateChangeLocked(r,
                        FOREGROUND_SERVICE_STATE_CHANGED__STATE__EXIT,
                        r.mFgsExitTime > r.mFgsEnterTime
                                ? (int) (r.mFgsExitTime - r.mFgsEnterTime) : 0,
                        FGS_STOP_REASON_STOP_SERVICE,
                        FGS_TYPE_POLICY_CHECK_UNKNOWN,
                        FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_NA,
                        false /* fgsRestrictionRecalculated */
                );
                synchronized (mFGSLogger) {
                    mFGSLogger.logForegroundServiceStop(getServiceUid(r), r);
                }
                mAm.updateForegroundServiceUsageStats(r.name, r.userId, false);
            }

            mAm.mProcessStateController.setIsForegroundService(r, false);
            r.mFgsNotificationWasDeferred = false;
            dropFgsNotificationStateLocked(r);
            r.foregroundId = 0;
            r.foregroundNoti = null;
            resetFgsRestrictionLocked(r);
            // Signal FGS observers *after* changing the isForeground state, and
            // only if this was an actual state change.
            if (exitingFg) {
                signalForegroundServiceObserversLocked(r);
            }

            // Clear start entries.
            r.clearDeliveredStartsLocked();
            r.pendingStarts.clear();
            smap.mDelayedStartList.remove(r);

            if (r.getHostProcess() != null) {
                mAm.mBatteryStatsService.noteServiceStopLaunch(getServiceUid(r),
                        r.name.getPackageName(),
                        r.name.getClassName());
                stopServiceAndUpdateAllowlistManagerLocked(r);
                if (r.getHostProcess().isThreadReady()) {
                    // Bump the process to the top of LRU list
                    mAm.updateLruProcessLocked(r.getHostProcess(), false, null);
                    updateServiceForegroundLocked(r.getHostProcess().mServices, false);
                    if (r.mIsFgsDelegate) {
                        if (r.mFgsDelegation.mConnection != null) {
                            mAm.mHandler.post(() -> {
                                r.mFgsDelegation.mConnection.onServiceDisconnected(
                                        r.mFgsDelegation.mOptions.getComponentName());
                            });
                        }
                        for (int i = mFgsDelegations.size() - 1; i >= 0; i--) {
                            if (mFgsDelegations.valueAt(i) == r) {
                                mFgsDelegations.removeAt(i);
                                break;
                            }
                        }
                    } else {
                        try {
                            final boolean skipTimeout = oomAdjusted;
                            bumpServiceExecutingLocked(r, false, "destroy",
                                    oomAdjusted ? OOM_ADJ_REASON_NONE
                                            : OOM_ADJ_REASON_UNBIND_SERVICE,
                                    skipTimeout,
                                    serviceBindingOomAdjPolicy);
                            mDestroyingServices.add(r);
                            oomAdjusted |= r.wasOomAdjUpdated();
                            r.destroying = true;
                            r.getHostProcess().getThread().scheduleStopService(r);
                        } catch (Exception e) {
                            Slog.w(TAG, "Exception when destroying service "
                                    + r.shortInstanceName, e);
                            serviceProcessGoneLocked(r, enqueueOomAdj);
                        }
                    }
                } else {
                    if (DEBUG_SERVICE) {
                        Slog.v(TAG_SERVICE, "Removed service that has no process: " + r);
                    }
                }
            } else {
                if (DEBUG_SERVICE) {
                    Slog.v(TAG_SERVICE, "Removed service that is not running: " + r);
                }
            }

            if (!oomAdjusted) {
                mAm.enqueueOomAdjTargetLocked(r.getHostProcess());
                if (!enqueueOomAdj) {
                    if (Flags.pscBatchServiceUpdates()) {
                        // Do nothing. The ProcessStateController BatchSession close
                        // would have triggered the update.
                    } else {
                        mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_STOP_SERVICE);
                    }
                }
            }
            if (r.bindings.size() > 0) {
                r.bindings.clear();
            }

            if (r.restarter instanceof ServiceRestarter) {
                ((ServiceRestarter) r.restarter).setService(null);
            }

            synchronized (mAm.mProcessStats.mLock) {
                final int memFactor = mAm.mProcessStats.getMemFactorLocked();
                if (r.tracker != null) {
                    final long now = SystemClock.uptimeMillis();
                    r.tracker.setStarted(false, memFactor, now);
                    r.tracker.setBound(false, memFactor, now);
                    if (r.executeNesting == 0) {
                        r.tracker.clearCurrentOwner(r, false);
                        r.tracker = null;
                    }
                }
            }

            smap.ensureNotStartingBackgroundLocked(r);
            updateNumForegroundServicesLocked();
        }
    }

    @GuardedBy("mAm")
    private void dropFgsNotificationStateLocked(ServiceRecord r) {
        if (r.foregroundNoti == null) {
            return;
        }

        // If this is the only FGS using this notification, clear its FGS flag
        boolean shared = false;
        final ServiceMap smap = mServiceMap.get(r.userId);
        if (smap != null) {
            // Is any other FGS using this notification?
            final int numServices = smap.mServicesByInstanceName.size();
            for (int i = 0; i < numServices; i++) {
                final ServiceRecord sr = smap.mServicesByInstanceName.valueAt(i);
                if (sr == r) {
                    continue;
                }
                if (sr.isForeground()
                        && r.foregroundId == sr.foregroundId
                        && r.appInfo.packageName.equals(sr.appInfo.packageName)) {
                    shared = true;
                    break;
                }
            }
        } else {
            Slog.wtf(TAG, "FGS " + r + " not found!");
        }

        // No other FGS is sharing this notification, so we're done with it
        if (!shared) {
            r.stripForegroundServiceFlagFromNotification();
        }
    }

    /**
     * @return The ServiceBindingOomAdjPolicy used in this removal.
     */
    @ServiceBindingOomAdjPolicy
    @GuardedBy("mAm")
    int removeConnectionLocked(ConnectionRecord c, ProcessRecord skipApp,
            ActivityServiceConnectionsHolder skipAct, boolean enqueueOomAdj, int callingUid,
            int callingPid) {
        removePccProxyIfNeededLocked(c);

        IBinder binder = c.conn.asBinder();
        AppBindRecord b = c.binding;
        ServiceRecord s = b.service;

        PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "service_connection_removed")
                .usingProcessNamedTrack(
                        SERVICE_STATE_TRACK_NAME.hashCode(), SERVICE_STATE_TRACK_NAME)
                .beginProto()
                .beginNested(SERVICE_STATE_CHANGED_EVENT)
                .addField(UID, getServiceUid(s))
                .addField(PID, s.getHostPid())
                .addField(COMPONENT_NAME, s.shortInstanceName)
                .addField(CALLER_UID, b.client.uid)
                .addField(CALLER_PID, b.client.getPid())
                .addField(BIND_FLAGS_32, getBindFlags32(c.getFlags()))
                .addField(BIND_FLAGS_32_TO_64, getBindFlags32To64(c.getFlags()))
                .addField(BIND_ID, c.getBindId())
                .endNested()
                .endProto()
                .emit();

        @ServiceBindingOomAdjPolicy int serviceBindingOomAdjPolicy =
                SERVICE_BIND_OOMADJ_POLICY_LEGACY;
        ArrayList<ConnectionRecord> clist = s.getConnections().get(binder);
        if (clist != null) {
            clist.remove(c);
            if (clist.size() == 0) {
                s.removeConnection(binder);
            }
        }
        if (b.connections.remove(c)) {
            if (c.hasFlag(Context.BIND_AUTO_CREATE)) {
                b.intent.mAutoCreateCount.decrementAndGet();
            }
        }
        c.stopAssociation();
        if (c.activity != null && c.activity != skipAct) {
            c.activity.removeConnection(c);
        }
        if (b.client != skipApp) {
            final ProcessServiceRecord psr = b.client.mServices;
            mAm.mProcessStateController.removeConnection(psr, c);
            // If this connection requested allowlist management, see if we should
            // now clear that state.
            if (c.hasFlag(BIND_ALLOW_WHITELIST_MANAGEMENT)) {
                s.updateAllowlistManager();
                if (!s.allowlistManager && s.getHostProcess() != null) {
                    updateAllowlistManagerLocked(s.getHostProcess().mServices);
                }
            }
            // And do the same for bg activity starts ability.
            if (c.hasFlag(Context.BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS)) {
                s.updateIsAllowedBgActivityStartsByBinding();
            }
            // And for almost perceptible exceptions.
            if (c.hasFlag(Context.BIND_ALMOST_PERCEPTIBLE)) {
                mAm.mProcessStateController.updateHasTopStartedAlmostPerceptibleServices(psr);
            }
            if (s.getHostProcess() != null) {
                updateServiceClientActivitiesLocked(s.getHostProcess().mServices, c, true);
            }
        }
        clist = mServiceConnections.get(binder);
        if (clist != null) {
            clist.remove(c);
            if (clist.size() == 0) {
                mServiceConnections.remove(binder);
            }
        }

        mAm.stopAssociationLocked(b.client.uid, b.client.processName, getServiceUid(s),
                s.appInfo.longVersionCode, s.instanceName, s.processName);

        if (b.connections.size() == 0) {
            b.intent.apps.remove(b.client);
        }

        try (SyncBatchSession batch = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_UNBIND_SERVICE)) {
            if (!c.serviceDead) {
                if (DEBUG_SERVICE) {
                    Slog.v(TAG_SERVICE, "Disconnecting binding " + b.intent
                            + ": shouldUnbind=" + b.intent.hasBound);
                }
                if (s.getHostProcess() != null && s.getHostProcess().isThreadReady()
                        && b.intent.apps.size() == 0 && b.intent.hasBound) {
                    serviceBindingOomAdjPolicy = getServiceBindingOomAdjPolicyForRemovalLocked(
                            b.client,
                            s.getHostProcess(), c);
                    final boolean skipOomAdj = (serviceBindingOomAdjPolicy
                            & SERVICE_BIND_OOMADJ_POLICY_SKIP_OOM_UPDATE_ON_CONNECT) != 0;
                    if (batch != null && skipOomAdj) {
                        // Batch session is active and this unbind won't affect the service host
                        // process's importance. Mark the service host process as skippable for the
                        // session.
                        batch.skipProcDueToServiceBindPolicy(s.getHostProcess());
                    }
                    try {
                        final boolean skipTimeout = skipOomAdj;
                        bumpServiceExecutingLocked(s, false, "unbind",
                                skipOomAdj ? OOM_ADJ_REASON_NONE : OOM_ADJ_REASON_UNBIND_SERVICE,
                                skipTimeout,
                                serviceBindingOomAdjPolicy);
                        if (b.client != s.getHostProcess()
                                && c.notHasFlag(Context.BIND_WAIVE_PRIORITY)
                                && s.getHostProcess().getSetProcState()
                                <= PROCESS_STATE_HEAVY_WEIGHT) {
                            // If this service's process is not already in the cached list,
                            // then update it in the LRU list here because this may be causing
                            // it to go down there and we want it to start out near the top.
                            mAm.updateLruProcessLocked(s.getHostProcess(), false, null);
                        }
                        b.intent.hasBound = false;
                        // Assume the client doesn't want to know about a rebind;
                        // we will deal with that later if it asks for one.
                        b.intent.doRebind = false;
                        s.getHostProcess().getThread().scheduleUnbindService(s, b.intent,
                                b.intent.intent.getIntent());
                    } catch (Exception e) {
                        Slog.w(TAG, "Exception when unbinding service " + s.shortInstanceName, e);
                        serviceProcessGoneLocked(s, enqueueOomAdj);
                    }
                }

                // If unbound while waiting to start and there is no connection left in this
                // service, remove the pending service
                if (s.getConnections().isEmpty() && !s.isStartRequested()) {
                    mPendingServices.remove(s);
                    mPendingBringups.remove(s);
                    if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "Removed pending service: " + s);
                }

                if (c.hasFlag(Context.BIND_AUTO_CREATE)) {
                    boolean hasAutoCreate = s.hasAutoCreateConnections();
                    if (!hasAutoCreate) {
                        if (s.tracker != null) {
                            synchronized (mAm.mProcessStats.mLock) {
                                s.tracker.setBound(false, mAm.mProcessStats.getMemFactorLocked(),
                                        SystemClock.uptimeMillis());
                            }
                        }
                    }
                    bringDownServiceIfNeededLocked(s, true, hasAutoCreate, enqueueOomAdj,
                            serviceBindingOomAdjPolicy, "removeConnection", callingUid,
                            callingPid);
                }
            }
        }
        return serviceBindingOomAdjPolicy;
    }

    private void traceServiceConnectionAdded(ConnectionRecord c) {
        final ServiceRecord s = c.binding.service;
        PerfettoTrace.instant(SERVICE_STATE_CATEGORY, "service_connection_added")
                .usingProcessNamedTrack(
                        SERVICE_STATE_TRACK_NAME.hashCode(), SERVICE_STATE_TRACK_NAME)
                .beginProto()
                .beginNested(SERVICE_STATE_CHANGED_EVENT)
                .addField(UID, getServiceUid(s))
                .addField(PID, s.getHostPid())
                .addField(COMPONENT_NAME, s.shortInstanceName)
                .addField(BIND_FLAGS_32, getBindFlags32(c.getFlags()))
                .addField(BIND_FLAGS_32_TO_64, getBindFlags32To64(c.getFlags()))
                .addField(BIND_ID, c.getBindId())
                .endNested()
                .endProto()
                .emit();
    }

    @GuardedBy("mAm")
    void serviceDoneExecutingLocked(ServiceRecord r, int type, int startId, int res,
            boolean enqueueOomAdj) {
        boolean inDestroying = mDestroyingServices.contains(r);
        if (r != null) {
            boolean skipOomAdj = false;
            boolean needOomAdj = false;
            if (type == ActivityThread.SERVICE_DONE_EXECUTING_START) {
                // This is a call from a service start...  take care of
                // book-keeping.
                r.callStart = true;

                // Set the result to startCommandResult.
                // START_TASK_REMOVED_COMPLETE is _not_ a result from onStartCommand(), so
                // let's ignore.
                if (res != Service.START_TASK_REMOVED_COMPLETE) {
                    r.startCommandResult = res;
                }
                switch (res) {
                    case Service.START_STICKY_COMPATIBILITY:
                    case Service.START_STICKY: {
                        // We are done with the associated start arguments.
                        r.findDeliveredStart(startId, false, true);
                        // Don't stop if killed.
                        r.stopIfKilled = false;
                        break;
                    }
                    case Service.START_NOT_STICKY: {
                        // We are done with the associated start arguments.
                        r.findDeliveredStart(startId, false, true);
                        if (r.getLastStartId() == startId) {
                            // There is no more work, and this service
                            // doesn't want to hang around if killed.
                            r.stopIfKilled = true;
                        }
                        break;
                    }
                    case Service.START_REDELIVER_INTENT: {
                        // We'll keep this item until they explicitly
                        // call stop for it, but keep track of the fact
                        // that it was delivered.
                        ServiceRecord.StartItem si = r.findDeliveredStart(startId, false, false);
                        if (si != null) {
                            si.deliveryCount = 0;
                            si.doneExecutingCount++;
                            // Don't stop if killed.
                            r.stopIfKilled = true;
                        }
                        break;
                    }
                    case Service.START_TASK_REMOVED_COMPLETE: {
                        // Special processing for onTaskRemoved().  Don't
                        // impact normal onStartCommand() processing.
                        r.findDeliveredStart(startId, true, true);
                        break;
                    }
                    default:
                        throw new IllegalArgumentException(
                                "Unknown service start result: " + res);
                }
                if (res == Service.START_STICKY_COMPATIBILITY) {
                    r.callStart = false;
                }
            } else if (type == ActivityThread.SERVICE_DONE_EXECUTING_STOP) {
                // This is the final call from destroying the service...  we should
                // actually be getting rid of the service at this point.  Do some
                // validation of its state, and ensure it will be fully removed.
                if (!inDestroying) {
                    // Not sure what else to do with this...  if it is not actually in the
                    // destroying list, we don't need to make sure to remove it from it.
                    // If the app is null, then it was probably removed because the process died,
                    // otherwise wtf
                    if (r.getHostProcess() != null) {
                        Slog.w(TAG, "Service done with onDestroy, but not inDestroying: "
                                + r + ", app=" + r.getHostProcess());
                    }
                } else if (r.executeNesting != 1) {
                    Slog.w(TAG, "Service done with onDestroy, but executeNesting="
                            + r.executeNesting + ": " + r);
                    // Fake it to keep from ANR due to orphaned entry.
                    r.executeNesting = 1;
                }
                // The service is done, force an oom adj update.
                needOomAdj = true;
            }
            final long origId = mAm.mInjector.clearCallingIdentity();
            serviceDoneExecutingLocked(r, inDestroying, inDestroying, enqueueOomAdj,
                    r.wasOomAdjUpdated() || needOomAdj ? OOM_ADJ_REASON_EXECUTING_SERVICE
                            : OOM_ADJ_REASON_NONE);
            mAm.mInjector.restoreCallingIdentity(origId);
        } else {
            Slog.w(TAG, "Done executing unknown service from pid "
                    + mAm.mInjector.getCallingPid());
        }
    }

    @GuardedBy("mAm")
    private void removePccProxyIfNeededLocked(ConnectionRecord cr) {
        Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "removePccProxyIfNeeded");
        try {
            if (cr.binding.service.serviceInfo.shouldRunInPccSandbox()) {
                mPccSandboxManagerInternal.removePccProxyIfNeeded(
                        cr.binding.service.name,
                        cr.binding.client.userId,
                        cr.binding.intent.intent.getIntent(),
                        cr.binding.intent.binder,
                        cr.binding.client.uid
                );
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }
    }

    @GuardedBy("mAm")
    private void serviceProcessGoneLocked(ServiceRecord r, boolean enqueueOomAdj) {
        if (r.tracker != null) {
            synchronized (mAm.mProcessStats.mLock) {
                final int memFactor = mAm.mProcessStats.getMemFactorLocked();
                final long now = SystemClock.uptimeMillis();
                r.tracker.setExecuting(false, memFactor, now);
                r.tracker.setForeground(false, memFactor, now);
                r.tracker.setBound(false, memFactor, now);
                r.tracker.setStarted(false, memFactor, now);
            }
        }
        serviceDoneExecutingLocked(r, true, true, enqueueOomAdj, OOM_ADJ_REASON_PROCESS_END);
    }

    @GuardedBy("mAm")
    private void serviceDoneExecutingLocked(ServiceRecord r, boolean inDestroying,
            boolean finishing, boolean enqueueOomAdj, @OomAdjReason int oomAdjReason) {
        if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "<<< DONE EXECUTING " + r
                + ": nesting=" + r.executeNesting
                + ", inDestroying=" + inDestroying + ", app=" + r.getHostProcess());
        else if (DEBUG_SERVICE_EXECUTING) Slog.v(TAG_SERVICE_EXECUTING,
                "<<< DONE EXECUTING " + r.shortInstanceName);
        if (Flags.trackOnBindForServiceAnr()
                && r.executeNesting <= 1 && r.getPendingBindCount() > 0) {
            Slog.wtf(TAG, "Service done executing but has pending binds: " + r.shortInstanceName);
        }
        r.executeNesting--;
        if (r.executeNesting <= 0
                && (!Flags.trackOnBindForServiceAnr() || r.getPendingBindCount() <= 0)) {
            if (r.getHostProcess() != null) {
                final ProcessServiceRecord psr = r.getHostProcess().mServices;
                if (DEBUG_SERVICE) Slog.v(TAG_SERVICE,
                        "Nesting at 0 of " + r.shortInstanceName);
                mAm.mProcessStateController.setExecServicesFg(psr, false);
                mAm.mProcessStateController.stopExecutingService(psr, r);
                if (psr.numberOfExecutingServices() == 0) {
                    if (DEBUG_SERVICE || DEBUG_SERVICE_EXECUTING) Slog.v(TAG_SERVICE_EXECUTING,
                            "No more executingServices of " + r.shortInstanceName);
                    if (r.getHostProcess().mPid != 0) {
                        mActiveServiceAnrTimer.cancel(r.getHostProcess());
                    }
                } else if (r.executeFg) {
                    // Need to re-evaluate whether the app still needs to be in the foreground.
                    for (int i = psr.numberOfExecutingServices() - 1; i >= 0; i--) {
                        if (psr.getExecutingServiceAt(i).executeFg) {
                            mAm.mProcessStateController.setExecServicesFg(psr, true);
                            break;
                        }
                    }
                }
                if (inDestroying) {
                    if (DEBUG_SERVICE) Slog.v(TAG_SERVICE,
                            "doneExecuting remove destroying " + r);
                    mDestroyingServices.remove(r);
                    r.bindings.clear();
                }
                if (oomAdjReason != OOM_ADJ_REASON_NONE) {
                    if (enqueueOomAdj) {
                        mAm.mProcessStateController.enqueueUpdateTarget(r.getHostProcess());
                    } else {
                        mAm.mProcessStateController.runUpdate(r.getHostProcess(), oomAdjReason);
                    }
                } else {
                    // Skip oom adj if it wasn't bumped during the bumpServiceExecutingLocked()
                }
                r.updateOomAdjSeq();
            }
            r.executeFg = false;
            if (r.tracker != null) {
                synchronized (mAm.mProcessStats.mLock) {
                    final int memFactor = mAm.mProcessStats.getMemFactorLocked();
                    final long now = SystemClock.uptimeMillis();
                    r.tracker.setExecuting(false, memFactor, now);
                    r.tracker.setForeground(false, memFactor, now);
                    if (finishing) {
                        r.tracker.clearCurrentOwner(r, false);
                        r.tracker = null;
                    }
                }
            }
            if (finishing) {
                if (r.getHostProcess() != null && !r.getHostProcess().isPersistent()) {
                    stopServiceAndUpdateAllowlistManagerLocked(r);
                }
                r.setProcess(null, null, 0, null);
            }
        }
    }

    // Returns whether the process should be used for hosting the passed in ServiceRecord
    private boolean processMatchesServiceRecord(ProcessRecord proc, String processName,
            ServiceRecord sr) {
        if (proc == sr.isolationHostProc || (proc.uid == getServiceUid(sr)
                && processName.equals(sr.processName))) {
            return true;
        }

        return false;
    }

    /*
     * Returns the uid of the service based on enablePccFrameworkSupport flag
     * This is mainly to accommodate returning pccuid instead of app uid in case of pcc services
     */
    private static int getServiceUid(ServiceInfo serviceInfo) {
        return serviceInfo.getUid();
    }

    /*
     * Returns the uid of the service based on enablePccFrameworkSupport flag
     * This is mainly to accommodate returning pccuid instead of app uid in case of pcc services
     */
    private static int getServiceUid(ServiceRecord serviceRecord) {
        return serviceRecord.serviceInfo.getUid();
    }

    @GuardedBy("mAm")
    boolean attachApplicationLocked(ProcessRecord proc, String processName)
            throws RemoteException {
        boolean didSomething = false;
        final int callingUid = mAm.mInjector.getCallingUid();
        final int callingPid = mAm.mInjector.getCallingPid();

        // Update the app background restriction of the caller
        mAm.mProcessStateController.setBackgroundRestricted(proc,
                appRestrictedAnyInBackground(proc.uid, proc.info.packageName));

        // Collect any services that are waiting for this process to come up.
        if (mPendingServices.size() > 0) {
            ServiceRecord sr = null;
            try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                    OOM_ADJ_REASON_START_SERVICE)) {
                for (int i=0; i<mPendingServices.size(); i++) {
                    sr = mPendingServices.get(i);
                    if (!processMatchesServiceRecord(proc, processName, sr)) {
                        continue;
                    }
                    final IApplicationThread thread = proc.getThread();
                    final int pid = proc.getPid();
                    final UidRecord uidRecord = proc.getUidRecord();
                    mPendingServices.remove(i);
                    i--;
                    proc.addPackage(sr.appInfo.packageName, sr.appInfo.longVersionCode,
                            mAm.mProcessStats);
                    try {
                        if (Trace.isTagEnabled(Trace.TRACE_TAG_ACTIVITY_MANAGER)) {
                            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER,
                                    "realStartServiceLocked: " + sr.shortInstanceName);
                        }
                        realStartServiceLocked(sr, proc, thread, pid, uidRecord, sr.createdFromFg,
                                true, SERVICE_BIND_OOMADJ_POLICY_LEGACY);
                    } finally {
                        Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
                    }
                    didSomething = true;
                    if (!sr.isNeededLocked(false, false)) {
                        // We were waiting for this service to start, but it is actually no
                        // longer needed.  This could happen because bringDownServiceIfNeeded
                        // won't bring down a service that is pending...  so now the pending
                        // is done, so let's drop it.
                        bringDownServiceLocked(sr, true, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                                callingUid, callingPid);
                    }
                    if (Flags.pscBatchServiceUpdates()) {
                        // Do nothing. The ProcessStateController BatchSession close
                        // would have triggered the update.
                    } else {
                        /* Will be a no-op if nothing pending */
                        mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_START_SERVICE);
                    }
                }
            } catch (RemoteException e) {
                Slog.w(TAG, "Exception in new application when starting service "
                        + sr.shortInstanceName, e);
                throw e;
            }
        }
        // Also, if there are any services that are waiting to restart and
        // would run in this process, now is a good time to start them.  It would
        // be weird to bring up the process but arbitrarily not let the services
        // run at this point just because their restart time hasn't come up.
        if (mRestartingServices.size() > 0) {
            ServiceRecord sr;
            boolean didImmediateRestart = false;
            for (int i=0; i<mRestartingServices.size(); i++) {
                sr = mRestartingServices.get(i);
                if (!processMatchesServiceRecord(proc, processName, sr)) {
                    continue;
                }
                mAm.mHandler.removeCallbacks(sr.restarter);
                mAm.mHandler.post(sr.restarter);
                didImmediateRestart = true;
            }
            if (didImmediateRestart) {
                // Since we kicked off all its pending restarts, there could be some open slots
                // in the pending restarts list, schedule a check on it. We are posting to the same
                // handler, so by the time of the check, those immediate restarts should be done.
                mAm.mHandler.post(() -> {
                    final long now = SystemClock.uptimeMillis();
                    synchronized (mAm) {
                        rescheduleServiceRestartIfPossibleLocked(
                                getExtraRestartTimeInBetweenLocked(),
                                mAm.mConstants.SERVICE_MIN_RESTART_TIME_BETWEEN,
                                "other", now);
                    }
                });
            }
        }
        return didSomething;
    }

    @GuardedBy("mAm")
    void processStartTimedOutLocked(ProcessRecord proc) {
        final int callingUid = mAm.mInjector.getCallingUid();
        final int callingPid = mAm.mInjector.getCallingPid();
        try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_PROCESS_END)) {
            boolean needOomAdj = false;
            for (int i = 0, size = mPendingServices.size(); i < size; i++) {
                ServiceRecord sr = mPendingServices.get(i);
                if ((proc.uid == getServiceUid(sr)
                        && proc.processName.equals(sr.processName))
                        || sr.isolationHostProc == proc) {
                    Slog.w(TAG, "Forcing bringing down service: " + sr);
                    sr.isolationHostProc = null;
                    mPendingServices.remove(i);
                    size = mPendingServices.size();
                    i--;
                    needOomAdj = true;
                    bringDownServiceLocked(sr, true, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                            callingUid, callingPid);
                }
            }
            if (needOomAdj) {
                if (Flags.pscBatchServiceUpdates()) {
                    // Do nothing. The ProcessStateController BatchSession close
                    // would have triggered the update.
                } else {
                    mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_PROCESS_END);
                }
            }
        }
    }

    @GuardedBy("mAm")
    private boolean collectPackageServicesLocked(String packageName, Set<String> filterByClasses,
            boolean evenPersistent, boolean doit, @OomAdjust int minOomAdj,
            ArrayMap<ComponentName, ServiceRecord> services,
            ArrayList<ServiceRecord> collectionResult) {
        boolean didSomething = false;
        for (int i = services.size() - 1; i >= 0; i--) {
            ServiceRecord service = services.valueAt(i);
            final boolean sameComponent = packageName == null
                    || (service.packageName.equals(packageName)
                        && (filterByClasses == null
                            || filterByClasses.contains(service.name.getClassName())));
            if (service.getHostProcess() != null
                    && service.getHostProcess().getOomAdj() < minOomAdj) {
                Slog.i(TAG, "Skip force stopping service " + service
                            + ": below minimum oom adj level");
                continue;
            }
            if (sameComponent
                    && (service.getHostProcess() == null || evenPersistent
                    || !service.getHostProcess().isPersistent())) {
                if (!doit) {
                    return true;
                }
                didSomething = true;
                Slog.i(TAG, "  Force stopping service " + service);
                if (service.getHostProcess() != null && !service.getHostProcess().isPersistent()) {
                    stopServiceAndUpdateAllowlistManagerLocked(service);
                }
                service.setProcess(null, null, 0, null);
                service.isolationHostProc = null;
                collectionResult.add(service);
            }
        }
        return didSomething;
    }

    @GuardedBy("mAm")
    boolean bringDownDisabledPackageServicesLocked(String packageName, Set<String> filterByClasses,
            int userId, boolean evenPersistent, boolean fullStop, boolean doit,
            int callingUid, int callingPid) {
        return bringDownDisabledPackageServicesLocked(packageName, filterByClasses, userId,
                evenPersistent, fullStop, doit, INVALID_ADJ, callingUid, callingPid);
    }

    @GuardedBy("mAm")
    boolean bringDownDisabledPackageServicesLocked(String packageName, Set<String> filterByClasses,
            int userId, boolean evenPersistent, boolean fullStop, boolean doit,
            @OomAdjust int minOomAdj, int callingUid, int callingPid) {
        boolean didSomething = false;

        final ArrayList<ServiceRecord> tmpCollectionResults;
        if (mTmpCollectionResults.isEmpty()) {
            tmpCollectionResults = mTmpCollectionResults;
        } else {
            // This is a rare case where bringDownDisabledPackageServicesLocked has been reentered,
            // create a separate list for the nested call.
            Slog.wtfStack(TAG,
                    "bringDownDisabledPackageServicesLocked reentered for " + packageName);
            tmpCollectionResults = new ArrayList<>();
        }

        try {
            if (userId == UserHandle.USER_ALL) {
                for (int i = mServiceMap.size() - 1; i >= 0; i--) {
                    didSomething |= collectPackageServicesLocked(packageName, filterByClasses,
                            evenPersistent, doit, minOomAdj,
                            mServiceMap.valueAt(i).mServicesByInstanceName,
                            tmpCollectionResults);
                    if (!doit && didSomething) {
                        return true;
                    }
                    if (doit && filterByClasses == null) {
                        forceStopPackageLocked(packageName, mServiceMap.valueAt(i).mUserId);
                    }
                }
            } else {
                ServiceMap smap = mServiceMap.get(userId);
                if (smap != null) {
                    ArrayMap<ComponentName, ServiceRecord> items = smap.mServicesByInstanceName;
                    didSomething = collectPackageServicesLocked(packageName, filterByClasses,
                            evenPersistent, doit, minOomAdj, items, tmpCollectionResults);
                }
                if (doit && filterByClasses == null) {
                    forceStopPackageLocked(packageName, userId);
                }
            }

            if (!tmpCollectionResults.isEmpty()) {
                try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                        OOM_ADJ_REASON_COMPONENT_DISABLED)) {
                    final int size = tmpCollectionResults.size();
                    for (int i = size - 1; i >= 0; i--) {
                        bringDownServiceLocked(tmpCollectionResults.get(i), true,
                                SERVICE_BIND_OOMADJ_POLICY_LEGACY, callingUid, callingPid);
                    }
                    if (Flags.pscBatchServiceUpdates()) {
                        // Do nothing. The ProcessStateController BatchSession close
                        // would have triggered the update.
                    } else {
                        mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_COMPONENT_DISABLED);
                    }
                }
                if (fullStop) {
                    // if we're tearing down the app's entire service state, account for possible
                    // races around FGS notifications by explicitly tidying up in a separate
                    // pass post-shutdown
                    final ArrayList<ServiceRecord> allServices =
                            (ArrayList<ServiceRecord>) tmpCollectionResults.clone();
                    mAm.mHandler.postDelayed(() -> {
                        for (int i = 0; i < allServices.size(); i++) {
                            allServices.get(i).cancelNotification();
                        }
                    }, 250L);
                }
            }
        } finally {
            tmpCollectionResults.clear();
        }
        return didSomething;
    }

    @GuardedBy("mAm")
    private void signalForegroundServiceObserversLocked(ServiceRecord r) {
        final int num = mFgsObservers.beginBroadcast();
        for (int i = 0; i < num; i++) {
            try {
                mFgsObservers.getBroadcastItem(i).onForegroundStateChanged(r,
                        r.appInfo.packageName, r.userId, r.isForeground());
            } catch (RemoteException e) {
                // Will be unregistered automatically by RemoteCallbackList's dead-object
                // tracking, so nothing we need to do here.
            }
        }
        mFgsObservers.finishBroadcast();
    }

    @GuardedBy("mAm")
    boolean registerForegroundServiceObserverLocked(final int callingUid,
            IForegroundServiceObserver callback) {
        // We always tell the newly-registered observer about any current FGSes.  The
        // most common case for this is a SysUI crash & relaunch; it needs to
        // reconstruct its tracking of stoppable-FGS-hosting apps.
        try {
            final int mapSize = mServiceMap.size();
            for (int mapIndex = 0; mapIndex < mapSize; mapIndex++) {
                final ServiceMap smap = mServiceMap.valueAt(mapIndex);
                if (smap != null) {
                    final int numServices = smap.mServicesByInstanceName.size();
                    for (int i = 0; i < numServices; i++) {
                        final ServiceRecord sr = smap.mServicesByInstanceName.valueAt(i);
                        if (sr.isForeground() && callingUid == getServiceUid(sr)) {
                            callback.onForegroundStateChanged(sr, sr.appInfo.packageName,
                                    sr.userId, true);
                        }
                    }
                }
            }
            // Callback is fine, go ahead and record it
            mFgsObservers.register(callback);
        } catch (RemoteException e) {
            // Whoops, something wrong with the callback.  Don't register it, and
            // report error back to the caller.
            Slog.e(TAG_SERVICE, "Bad FGS observer from uid " + callingUid);
            return false;
        }

        return true;
    }

    @GuardedBy("mAm")
    void forceStopPackageLocked(String packageName, int userId) {
        ServiceMap smap = mServiceMap.get(userId);
        if (smap != null && smap.mActiveForegroundApps.size() > 0) {
            for (int i = smap.mActiveForegroundApps.size()-1; i >= 0; i--) {
                ActiveForegroundApp aa = smap.mActiveForegroundApps.valueAt(i);
                if (aa.mPackageName.equals(packageName)) {
                    smap.mActiveForegroundApps.removeAt(i);
                    smap.mActiveForegroundAppsChanged = true;
                }
            }
            if (smap.mActiveForegroundAppsChanged) {
                requestUpdateActiveForegroundAppsLocked(smap, 0);
            }
        }
        for (int i = mPendingBringups.size() - 1; i >= 0; i--) {
            ServiceRecord r = mPendingBringups.keyAt(i);
            if (TextUtils.equals(r.packageName, packageName) && r.userId == userId) {
                mPendingBringups.removeAt(i);
            }
        }
        removeServiceRestartBackoffEnabledLocked(packageName);
        removeServiceNotificationDeferralsLocked(packageName, userId);
    }

    @GuardedBy("mAm")
    void cleanUpServicesLocked(int userId, ComponentName component, Intent baseIntent) {
        final int callingUid = mAm.mInjector.getCallingUid();
        final int callingPid = mAm.mInjector.getCallingPid();
        ArrayList<ServiceRecord> services = new ArrayList<>();
        ArrayMap<ComponentName, ServiceRecord> alls = getServicesLocked(userId);
        for (int i = alls.size() - 1; i >= 0; i--) {
            ServiceRecord sr = alls.valueAt(i);
            if (sr.packageName.equals(component.getPackageName())) {
                services.add(sr);
            }
        }

        try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_REMOVE_TASK)) {
            // Take care of any running services associated with the app.
            boolean needOomAdj = false;
            for (int i = services.size() - 1; i >= 0; i--) {
                ServiceRecord sr = services.get(i);
                if (sr.isStartRequested()) {
                    if ((sr.serviceInfo.flags & ServiceInfo.FLAG_STOP_WITH_TASK) != 0) {
                        Slog.i(TAG, "Stopping service " + sr.shortInstanceName + ": remove task");
                        needOomAdj = true;
                        stopServiceLocked(sr, true, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                                callingUid, callingPid);
                    } else {
                        sr.pendingStarts.add(new ServiceRecord.StartItem(sr, true,
                                sr.getLastStartId(), baseIntent, null, 0, 0, null, null,
                                ActivityManager.PROCESS_STATE_UNKNOWN));
                        if (sr.getHostProcess() != null && sr.getHostProcess().isThreadReady()) {
                            // We always run in the foreground, since this is called as
                            // part of the "remove task" UI operation.
                            try {
                                sendServiceArgsLocked(sr, true, false);
                            } catch (TransactionTooLargeException e) {
                                // Ignore, keep going.
                            }
                        }
                    }
                }
            }
            if (needOomAdj) {
                if (Flags.pscBatchServiceUpdates()) {
                    // Do nothing. The ProcessStateController BatchSession close
                    // would have triggered the update.
                } else {
                    mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_REMOVE_TASK);
                }
            }
        }
    }

    @GuardedBy("mAm")
    final void killServicesLocked(ProcessRecord app, boolean allowRestart) {
        final ProcessServiceRecord psr = app.mServices;
        final int callingUid = mAm.mInjector.getCallingUid();
        final int callingPid = mAm.mInjector.getCallingPid();
        // Report disconnected services.
        if (false) {
            // XXX we are letting the client link to the service for
            // death notifications.
            int numberOfRunningServices = psr.numberOfRunningServices();
            for (int sIndex = 0; sIndex < numberOfRunningServices; sIndex++) {
                ServiceRecord r = psr.getRunningServiceAt(sIndex);
                ArrayMap<IBinder, ArrayList<ConnectionRecord>> connections = r.getConnections();
                for (int conni = connections.size() - 1; conni >= 0; conni--) {
                    ArrayList<ConnectionRecord> cl = connections.valueAt(conni);
                    for (int i = 0; i < cl.size(); i++) {
                        ConnectionRecord c = cl.get(i);
                        if (c.binding.client != app) {
                            try {
                                //c.conn.connected(r.className, null);
                            } catch (Exception e) {
                                // todo: this should be asynchronous!
                                Slog.w(TAG, "Exception thrown disconnected servce "
                                        + r.shortInstanceName
                                        + " from app " + app.processName, e);
                            }
                        }
                    }
                }
            }
        }

        try (var unused = mAm.mProcessStateController.startServiceBatchSession(
                OOM_ADJ_REASON_STOP_SERVICE)) {
            // Clean up any connections this application has to other services.
            for (int i = psr.numberOfConnections() - 1; i >= 0; i--) {
                ConnectionRecord r = psr.getConnectionAt(i);
                removeConnectionLocked(r, app, null, true,
                        callingUid, callingPid);
            }
            updateServiceConnectionActivitiesLocked(psr);
            mAm.mProcessStateController.removeAllConnections(psr);

            psr.mAllowlistManager = false;

            // Clear app state from services.
            for (int i = psr.numberOfRunningServices() - 1; i >= 0; i--) {
                ServiceRecord sr = psr.getRunningServiceAt(i);
                mAm.mBatteryStatsService.noteServiceStopLaunch(getServiceUid(sr),
                        sr.name.getPackageName(),
                        sr.name.getClassName());
                if (sr.getHostProcess() != app && sr.getHostProcess() != null
                        && !sr.getHostProcess().isPersistent()) {
                    sr.getHostProcess().mServices.stopService(sr);
                    sr.getHostProcess().mServices.updateBoundClientUids();
                }
                sr.setProcess(null, null, 0, null);
                sr.isolationHostProc = null;
                sr.executeNesting = 0;
                if (Flags.trackOnBindForServiceAnr()) {
                    sr.resetPendingBindCount();
                }
                synchronized (mAm.mProcessStats.mLock) {
                    sr.forceClearTracker();
                }
                if (mDestroyingServices.remove(sr)) {
                    if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "killServices remove destroying " + sr);
                }

                final int numClients = sr.bindings.size();
                for (int bindingi = numClients - 1; bindingi >= 0; bindingi--) {
                    IntentBindRecord b = sr.bindings.valueAt(bindingi);
                    if (DEBUG_SERVICE) {
                        Slog.v(TAG_SERVICE,
                                "Killing binding " + b + ": shouldUnbind=" + b.hasBound);
                    }
                    b.binder = null;
                    b.requested = b.received = b.hasBound = false;
                    // If this binding is coming from a cached process and is asking to keep
                    // the service created, then we'll kill the cached process as well -- we
                    // don't want to be thrashing around restarting processes that are only
                    // there to be cached.
                    for (int appi = b.apps.size() - 1; appi >= 0; appi--) {
                        final ProcessRecord proc = b.apps.keyAt(appi);
                        // If the process is already gone, skip it.
                        if (proc.isKilledByAm() || proc.getThread() == null) {
                            continue;
                        }
                        // Only do this for processes that have an auto-create binding;
                        // otherwise the binding can be left, because it won't cause the
                        // service to restart.
                        final AppBindRecord abind = b.apps.valueAt(appi);
                        boolean hasCreate = false;
                        for (int conni = abind.connections.size() - 1; conni >= 0; conni--) {
                            ConnectionRecord conn = abind.connections.valueAt(conni);
                            if (conn.hasFlag(Context.BIND_AUTO_CREATE)
                                    && conn.notHasFlag(Context.BIND_ALLOW_OOM_MANAGEMENT
                                    | Context.BIND_WAIVE_PRIORITY)) {
                                hasCreate = true;
                                break;
                            }
                        }
                        if (!hasCreate) {
                            continue;
                        }
                        // XXX turned off for now until we have more time to get a better policy.
                    /*
                    if (false && proc != null && !proc.isPersistent() && proc.getThread() != null
                            && proc.getPid() != 0 && proc.getPid() != ActivityManagerService.MY_PID
                            && proc.getSetProcState() >= PROCESS_STATE_LAST_ACTIVITY) {
                        proc.killLocked("bound to service " + sr.shortInstanceName
                                + " in dying proc " + (app != null ? app.processName : "??"),
                                ApplicationExitInfo.REASON_OTHER, true);
                    }
                    */
                    }
                }
            }

            ServiceMap smap = getServiceMapLocked(app.userId);

            // Now do remaining service cleanup.
            for (int i = psr.numberOfRunningServices() - 1; i >= 0; i--) {
                ServiceRecord sr = psr.getRunningServiceAt(i);

                // Unless the process is persistent, this process record is going away,
                // so make sure the service is cleaned out of it.
                if (!app.isPersistent()) {
                    psr.stopService(sr);
                    psr.updateBoundClientUids();
                }

                // Check: if the service listed for the app is not one
                // we actually are maintaining, just let it drop.
                final ServiceRecord curRec = smap.mServicesByInstanceName.get(sr.instanceName);
                if (curRec != sr) {
                    if (curRec != null) {
                        Slog.wtf(TAG, "Service " + sr + " in process " + app
                                + " not same as in map: " + curRec);
                    }
                    continue;
                }

                // Any services running in the application may need to be placed
                // back in the pending list.
                if (allowRestart && sr.crashCount >= mAm.mConstants.BOUND_SERVICE_MAX_CRASH_RETRY
                        && (sr.serviceInfo.applicationInfo.flags
                        & ApplicationInfo.FLAG_PERSISTENT) == 0) {
                    Slog.w(TAG, "Service crashed " + sr.crashCount
                            + " times, stopping: " + sr);
                    EventLog.writeEvent(EventLogTags.AM_SERVICE_CRASHED_TOO_MUCH,
                            sr.userId, sr.crashCount, sr.shortInstanceName,
                            sr.getHostProcess() != null ? sr.getHostProcess().getPid() : -1);
                    bringDownServiceLocked(sr, true, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                            callingUid, callingPid);
                } else if (!allowRestart
                        || !mAm.mUserController.isUserRunning(sr.userId, 0)) {
                    bringDownServiceLocked(sr, true, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                            callingUid, callingPid);
                } else {
                    final boolean scheduled = scheduleServiceRestartLocked(sr,
                            true /* allowCancel */);

                    // Should the service remain running?  Note that in the
                    // extreme case of so many attempts to deliver a command
                    // that it failed we also will stop it here.
                    if (!scheduled) {
                        bringDownServiceLocked(sr, true, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                                callingUid, callingPid);
                    } else if (sr.canStopIfKilled(false /* isStartCanceled */)) {
                        // Update to stopped state because the explicit start is gone. The
                        // service is scheduled to restart for other reason (e.g. connections) so
                        // we don't bring down it.
                        mAm.mProcessStateController.setStartRequested(sr, false);
                        if (sr.tracker != null) {
                            synchronized (mAm.mProcessStats.mLock) {
                                sr.tracker.setStarted(false, mAm.mProcessStats.getMemFactorLocked(),
                                        SystemClock.uptimeMillis());
                            }
                        }
                    }
                }
            }

            if (Flags.pscBatchServiceUpdates()) {
                // Do nothing. The ProcessStateController BatchSession close
                // would have triggered the update.
            } else {
                mAm.updateOomAdjPendingTargetsLocked(OOM_ADJ_REASON_STOP_SERVICE);
            }

            if (!allowRestart) {
                mAm.mProcessStateController.stopAllServices(psr);
                psr.clearBoundClientUids();

                // Make sure there are no more restarting services for this process.
                for (int i = mRestartingServices.size() - 1; i >= 0; i--) {
                    ServiceRecord r = mRestartingServices.get(i);
                    if (r.processName.equals(app.processName)
                            && getServiceUid(r.serviceInfo) == app.uid) {
                        mRestartingServices.remove(i);
                        clearRestartingIfNeededLocked(r);
                    }
                }
                for (int i = mPendingServices.size() - 1; i >= 0; i--) {
                    ServiceRecord r = mPendingServices.get(i);
                    if (r.processName.equals(app.processName)
                            && getServiceUid(r.serviceInfo) == app.uid) {
                        mPendingServices.remove(i);
                    }
                }
                for (int i = mPendingBringups.size() - 1; i >= 0; i--) {
                    ServiceRecord r = mPendingBringups.keyAt(i);
                    if (r.processName.equals(app.processName)
                            && getServiceUid(r.serviceInfo) == app.uid) {
                        mPendingBringups.removeAt(i);
                    }
                }
            }

            // Make sure we have no more records on the stopping list.
            int i = mDestroyingServices.size();
            while (i > 0) {
                i--;
                ServiceRecord sr = mDestroyingServices.get(i);
                if (sr.getHostProcess() == app) {
                    synchronized (mAm.mProcessStats.mLock) {
                        sr.forceClearTracker();
                    }
                    mDestroyingServices.remove(i);
                    if (DEBUG_SERVICE) Slog.v(TAG_SERVICE, "killServices remove destroying " + sr);
                }
            }

            mAm.mProcessStateController.stopAllExecutingServices(psr);
            psr.noteScheduleServiceTimeoutPending(false);
        }
    }

    @GuardedBy("mAm")
    ActivityManager.RunningServiceInfo makeRunningServiceInfoLocked(ServiceRecord r) {
        ActivityManager.RunningServiceInfo info =
            new ActivityManager.RunningServiceInfo();
        info.service = r.name;
        if (r.getHostProcess() != null) {
            info.pid = r.getHostProcess().getPid();
        }
        info.uid = getServiceUid(r);
        info.process = r.processName;
        info.foreground = r.isForeground();
        info.activeSince = r.createRealTime;
        info.started = r.isStartRequested();
        info.clientCount = r.getConnections().size();
        info.crashCount = r.crashCount;
        info.lastActivityTime = r.getLastActivity();
        if (r.isForeground()) {
            info.flags |= ActivityManager.RunningServiceInfo.FLAG_FOREGROUND;
        }
        if (r.isStartRequested()) {
            info.flags |= ActivityManager.RunningServiceInfo.FLAG_STARTED;
        }
        if (r.getHostProcess() != null
                && r.getHostProcess().getPid() == ActivityManagerService.MY_PID) {
            info.flags |= ActivityManager.RunningServiceInfo.FLAG_SYSTEM_PROCESS;
        }
        if (r.getHostProcess() != null && r.getHostProcess().isPersistent()) {
            info.flags |= ActivityManager.RunningServiceInfo.FLAG_PERSISTENT_PROCESS;
        }

        ArrayMap<IBinder, ArrayList<ConnectionRecord>> connections = r.getConnections();
        for (int conni = connections.size() - 1; conni >= 0; conni--) {
            ArrayList<ConnectionRecord> connl = connections.valueAt(conni);
            for (int i=0; i<connl.size(); i++) {
                ConnectionRecord conn = connl.get(i);
                if (conn.clientLabel != 0) {
                    info.clientPackage = conn.binding.client.info.packageName;
                    info.clientLabel = conn.clientLabel;
                    return info;
                }
            }
        }
        return info;
    }

    @GuardedBy("mAm")
    List<ActivityManager.RunningServiceInfo> getRunningServiceInfoLocked(int maxNum, int flags,
        int callingUid, boolean allowed, boolean canInteractAcrossUsers) {
        ArrayList<ActivityManager.RunningServiceInfo> res
                = new ArrayList<ActivityManager.RunningServiceInfo>();

        final long ident = mAm.mInjector.clearCallingIdentity();
        try {
            if (canInteractAcrossUsers) {
                int[] users = mAm.mUserController.getUsers();
                for (int ui=0; ui<users.length && res.size() < maxNum; ui++) {
                    ArrayMap<ComponentName, ServiceRecord> alls = getServicesLocked(users[ui]);
                    for (int i=0; i<alls.size() && res.size() < maxNum; i++) {
                        ServiceRecord sr = alls.valueAt(i);
                        res.add(makeRunningServiceInfoLocked(sr));
                    }
                }

                for (int i=0; i<mRestartingServices.size() && res.size() < maxNum; i++) {
                    ServiceRecord r = mRestartingServices.get(i);
                    ActivityManager.RunningServiceInfo info =
                            makeRunningServiceInfoLocked(r);
                    info.restarting = r.nextRestartTime;
                    res.add(info);
                }
            } else {
                int userId = UserHandle.getUserId(callingUid);
                ArrayMap<ComponentName, ServiceRecord> alls = getServicesLocked(userId);
                for (int i=0; i<alls.size() && res.size() < maxNum; i++) {
                    ServiceRecord sr = alls.valueAt(i);

                    if (allowed || (sr.getHostProcess() != null
                            && sr.getHostProcess().uid == callingUid)) {
                        res.add(makeRunningServiceInfoLocked(sr));
                    }
                }

                for (int i=0; i<mRestartingServices.size() && res.size() < maxNum; i++) {
                    ServiceRecord r = mRestartingServices.get(i);
                    if (r.userId == userId && (allowed || (r.getHostProcess() != null
                            && r.getHostProcess().uid == callingUid))) {
                        ActivityManager.RunningServiceInfo info =
                                makeRunningServiceInfoLocked(r);
                        info.restarting = r.nextRestartTime;
                        res.add(info);
                    }
                }
            }
        } finally {
            mAm.mInjector.restoreCallingIdentity(ident);
        }

        return res;
    }

    /**
     * Returns the control panel pending intent for the specified service.
     */
    @GuardedBy("mAm")
    public PendingIntent getRunningServiceControlPanelLocked(ComponentName name) {
        int userId = UserHandle.getUserId(mAm.mInjector.getCallingUid());
        ServiceRecord r = getServiceByNameLocked(name, userId);
        if (r != null) {
            ArrayMap<IBinder, ArrayList<ConnectionRecord>> connections = r.getConnections();
            for (int conni = connections.size() - 1; conni >= 0; conni--) {
                ArrayList<ConnectionRecord> conn = connections.valueAt(conni);
                for (int i=0; i<conn.size(); i++) {
                    if (conn.get(i).clientIntent != null) {
                        return conn.get(i).clientIntent;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Create a ConnectionInfo for test verification from a ConnectionRecord
     */
    @GuardedBy("mAm")
    ActivityManager.ConnectionInfo makeConnectionInfoLocked(ConnectionRecord r) {
        final ActivityManager.ConnectionInfo info =
                new ActivityManager.ConnectionInfo(r.getFlags(),
                                r.getClientProcessName(),
                                r.getClientPackageName());
        return info;
    }

    /**
     * Get a list of connections to a given service for test verification.
     */
    @GuardedBy("mAm")
    public List<ActivityManager.ConnectionInfo> getRunningServiceConnectionsLocked(
                    ComponentName name) {

        final int userId = UserHandle.getUserId(mAm.mInjector.getCallingUid());
        final ServiceRecord r = getServiceByNameLocked(name, userId);
        if (r == null) {
            return new ArrayList<ActivityManager.ConnectionInfo>();
        }

        final ArrayMap<IBinder, ArrayList<ConnectionRecord>> connections = r.getConnections();
        final ArrayList<ActivityManager.ConnectionInfo> res =
                new ArrayList<ActivityManager.ConnectionInfo>(connections.size());
        for (int conni = 0; conni < connections.size(); conni++) {
            final ArrayList<ConnectionRecord> conn = connections.valueAt(conni);
            for (int i = 0; i < conn.size(); i++) {
                final ConnectionRecord cr = conn.get(i);
                res.add(makeConnectionInfoLocked(conn.get(i)));
            }
        }

        return res;
    }

    /**
     * Notifies the app about a potential ANR due to a short foreground service timeout.
     *
     * @param serviceRecord The service record that is timing out.
     * @param anrId An identifier for this ANR.
     * @param elapsedTimeMs The time in milliseconds that has elapsed since the timeout started.
     */
    void onShortFgsAnrTimeoutWarning(ServiceRecord serviceRecord, int anrId, long elapsedTimeMs) {
        final String description = "Short Foreground Service: " + serviceRecord.getComponentName();
        final long timeoutMs;

        synchronized (mAm) {
            if (serviceRecord.getShortFgsInfo() == null) {
                return;
            }
            timeoutMs =
                    serviceRecord.getShortFgsInfo().getAnrTime()
                            - serviceRecord.getShortFgsInfo().getStartTime();
        }

        TimeoutRecord timeoutRecord = mAm.notifyAnrWarning(
                serviceRecord.appInfo.uid,
                anrId,
                AnrTypes.ANR_TYPE_FOREGROUND_SHORT_SERVICE_TIMEOUT,
                elapsedTimeMs,
                timeoutMs,
                description);

        // New anrId could be generated if empty or collisions with other Anr IDs occurred.
        if (timeoutRecord != null) {
            serviceRecord.mOriginationAnrId = timeoutRecord.getOriginationId();
        }
    }

    /**
     * Notifies the app about a potential ANR due to a foreground service took too long to start.
     *
     * @param serviceRecord The service record that is timing out.
     * @param anrId An identifier for this ANR.
     * @param elapsedTimeMs The time in milliseconds that has elapsed since the timeout started.
     */
    void serviceForegroundAnrWarning(ServiceRecord serviceRecord, int anrId, long elapsedTimeMs) {
        String description = "Foreground Service: " + serviceRecord.getComponentName();
        TimeoutRecord timeoutRecord = mAm.notifyAnrWarning(
                serviceRecord.appInfo.uid,
                anrId,
                AnrTypes.ANR_TYPE_START_FOREGROUND_SERVICE,
                elapsedTimeMs,
                mAm.mConstants.mServiceStartForegroundTimeoutMs,
                description);
        if (timeoutRecord != null) {
            serviceRecord.mOriginationAnrId = timeoutRecord.getOriginationId();
        }
    }

    /**
     * Notifies the app about a potential ANR due to service took too long to finish.
     *
     * @param proc The process record of the process hosting the service.
     * @param anrId A unique integer ID for this ANR.
     * @param elapsedTimeMs The elapsed time in milliseconds since the service execution started.
     */
    void serviceTimeoutAnrWarning(ProcessRecord proc, int anrId, long elapsedTimeMs) {
        final long timeoutMs;
        String description;
        ServiceRecord serviceRecord = null;
        synchronized (mAm) {
            final ProcessServiceRecord psr = proc.mServices;
            if (psr.numberOfExecutingServices() == 0
                    || proc.getThread() == null
                    || proc.isKilled()) {
                return;
            }

            timeoutMs = psr.getServiceTimeoutMs();

            final long now = SystemClock.uptimeMillis();
            final long maxTime = now - elapsedTimeMs;

            // Find the service with the oldest start time among those that have timed out.
            for (int i = psr.numberOfExecutingServices() - 1; i >= 0; i--) {
                ServiceRecord temp = psr.getExecutingServiceAt(i);
                if (temp.executingStart < maxTime) {
                    if (serviceRecord == null
                            || (temp.executingStart < serviceRecord.executingStart)) {
                        serviceRecord = temp;
                    }
                }
            }
            if (serviceRecord != null && mAm.mProcessList.isInLruListLOSP(proc)) {
                description = "Executing Service: " + serviceRecord.shortInstanceName;
            } else {
                return;
            }
        }

        TimeoutRecord timeoutRecord = mAm.notifyAnrWarning(
                proc.uid,
                anrId,
                AnrTypes.ANR_TYPE_EXECUTE_SERVICE,
                elapsedTimeMs,
                timeoutMs,
                description);
        if (serviceRecord != null && timeoutRecord != null) {
            serviceRecord.mOriginationAnrId = timeoutRecord.getOriginationId();
        }
    }

    void serviceTimeout(ProcessRecord proc) {
        try {
            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "serviceTimeout()");
            TimeoutRecord timeoutRecord = null;
            synchronized (mAm) {
                if (proc.isDebugging()) {
                    // The app's being debugged, ignore timeout.
                    mActiveServiceAnrTimer.discard(proc);
                    return;
                }
                final ProcessServiceRecord psr = proc.mServices;
                if (psr.numberOfExecutingServices() == 0 || proc.getThread() == null
                        || proc.isKilled()) {
                    mActiveServiceAnrTimer.discard(proc);
                    return;
                }
                final long now = SystemClock.uptimeMillis();
                final long maxTime =  now - psr.getServiceTimeoutMs();
                ServiceRecord timeout = null;
                long nextTime = 0;
                for (int i = psr.numberOfExecutingServices() - 1; i >= 0; i--) {
                    ServiceRecord sr = psr.getExecutingServiceAt(i);
                    if (sr.executingStart < maxTime) {
                        timeout = sr;
                        break;
                    }
                    if (sr.executingStart > nextTime) {
                        nextTime = sr.executingStart;
                    }
                }
                if (timeout != null && mAm.mProcessList.isInLruListLOSP(proc)) {
                    Slog.w(TAG, "Timeout executing service: " + timeout);
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new FastPrintWriter(sw, false, 1024);
                    pw.println(timeout);
                    timeout.dump(pw, "    ");
                    pw.close();
                    mLastAnrDump = sw.toString();
                    mAm.mHandler.removeCallbacks(mLastAnrDumpClearer);
                    mAm.mHandler.postDelayed(mLastAnrDumpClearer,
                            LAST_ANR_LIFETIME_DURATION_MSECS);
                    long waitedMillis = now - timeout.executingStart;
                    String reason =
                            "executing service " + timeout.shortInstanceName + ", waited "
                                    + waitedMillis + "ms";
                    TimeoutRecordTracker recordTracker = mAm.getTimeoutRecordTracker();
                    timeoutRecord = recordTracker.getOrCreateTimeoutRecord(
                            timeout.mOriginationAnrId,
                            AnrTypes.ANR_TYPE_EXECUTE_SERVICE, SystemClock.uptimeMillis());

                    // We don't need the ServiceRecord origination ID anymore as timeout did occur
                    // and is now tracked by TimeoutRecord. Clear it so it can be reused.
                    timeout.mOriginationAnrId = TimeoutRecord.NO_ORIGINATION_ID;

                    timeoutRecord.setReason(reason);
                    mActiveServiceAnrTimer.accept(proc, timeoutRecord);
                } else {
                    mActiveServiceAnrTimer.discard(proc);
                    final long delay = nextTime + psr.getServiceTimeoutMs()
                                       - SystemClock.uptimeMillis();
                    mActiveServiceAnrTimer.start(proc, delay);
                }
            }

            if (timeoutRecord != null) {
                mAm.mAnrHelper.appNotResponding(proc, timeoutRecord);
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }
    }

    void serviceForegroundTimeout(ServiceRecord r) {
        try {
            Trace.traceBegin(Trace.TRACE_TAG_ACTIVITY_MANAGER, "serviceForegroundTimeout()");
            ProcessRecord app;
            // Create a TimeoutRecord .
            final String annotation = "Context.startForegroundService() did not then call "
                    + "Service.startForeground(): " + r;
            TimeoutRecordTracker recordTracker = mAm.getTimeoutRecordTracker();
            final TimeoutRecord timeoutRecord = recordTracker.getOrCreateTimeoutRecord(
                    r.mOriginationAnrId,
                    AnrTypes.ANR_TYPE_START_FOREGROUND_SERVICE, SystemClock.uptimeMillis());
            timeoutRecord.setReason(annotation);

            timeoutRecord.mLatencyTracker.waitingOnAMSLockStarted();
            synchronized (mAm) {
                timeoutRecord.mLatencyTracker.waitingOnAMSLockEnded();
                final int callingUid = mAm.mInjector.getCallingUid();
                final int callingPid = mAm.mInjector.getCallingPid();
                if (!r.fgRequired || !r.fgWaiting || r.destroying) {
                    mServiceFGAnrTimer.discard(r);
                    return;
                }

                app = r.getHostProcess();
                if (app != null && app.isDebugging()) {
                    // The app's being debugged; let it ride
                    mServiceFGAnrTimer.discard(r);
                    return;
                }

                mServiceFGAnrTimer.accept(r, timeoutRecord);

                if (DEBUG_BACKGROUND_CHECK) {
                    Slog.i(TAG, "Service foreground-required timeout for " + r);
                }
                r.fgWaiting = false;
                stopServiceLocked(r, false, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                        callingUid, callingPid);
            }

            if (app != null) {

                Message msg = mAm.mHandler.obtainMessage(
                        ActivityManagerService.SERVICE_FOREGROUND_TIMEOUT_ANR_MSG);
                SomeArgs args = SomeArgs.obtain();
                args.arg1 = app;
                args.arg2 = timeoutRecord;
                msg.obj = args;
                mAm.mHandler.sendMessageDelayed(msg,
                        mAm.mConstants.mServiceStartForegroundAnrDelayMs);
                r.mOriginationAnrId = TimeoutRecord.NO_ORIGINATION_ID;
            }
        } finally {
            Trace.traceEnd(Trace.TRACE_TAG_ACTIVITY_MANAGER);
        }
    }

    void serviceForegroundTimeoutANR(ProcessRecord app, TimeoutRecord timeoutRecord) {
        mAm.mAnrHelper.appNotResponding(app, timeoutRecord);
    }

    /**
     * Updates the ApplicationInfo for all services in the specified application.
     */
    @GuardedBy("mAm")
    public void updateServiceApplicationInfoLocked(ApplicationInfo applicationInfo) {
        final int userId = UserHandle.getUserId(applicationInfo.uid);
        ServiceMap serviceMap = mServiceMap.get(userId);
        if (serviceMap != null) {
            ArrayMap<ComponentName, ServiceRecord> servicesByName
                    = serviceMap.mServicesByInstanceName;
            for (int j = servicesByName.size() - 1; j >= 0; j--) {
                ServiceRecord serviceRecord = servicesByName.valueAt(j);
                if (applicationInfo.packageName.equals(serviceRecord.appInfo.packageName)) {
                    serviceRecord.appInfo = applicationInfo;
                    serviceRecord.serviceInfo.applicationInfo = applicationInfo;
                }
            }
        }
    }

    void serviceForegroundCrash(ProcessRecord app, String serviceRecord,
            ComponentName service) {
        mAm.crashApplicationWithTypeWithExtras(
                app.uid, app.getPid(), app.info.packageName, app.userId,
                "Context.startForegroundService() did not then call " + "Service.startForeground(): "
                    + serviceRecord, false /*force*/,
                ForegroundServiceDidNotStartInTimeException.TYPE_ID,
                ForegroundServiceDidNotStartInTimeException.createExtrasForService(service));
    }

    private static class ProcessAnrTimer extends AnrTimer<ProcessRecord> {

        ProcessAnrTimer(ActivityManagerService am, int msg, String label) {
            super(Objects.requireNonNull(am).mHandler, msg, label);
        }

        ProcessAnrTimer(ActivityManagerService am, int msg, String label,
                @NonNull AnrTimer.Args args) {
            super(Objects.requireNonNull(am).mHandler, msg, label, args);
        }

        @Override
        public int getPid(@NonNull ProcessRecord proc) {
            return proc.getPid();
        }

        @Override
        public int getUid(@NonNull ProcessRecord proc) {
            return proc.uid;
        }
    }

    private static class ServiceAnrTimer extends AnrTimer<ServiceRecord> {

        ServiceAnrTimer(ActivityManagerService am, int msg, String label) {
            super(Objects.requireNonNull(am).mHandler, msg, label);
        }

        ServiceAnrTimer(ActivityManagerService am, int msg, String label,
                @NonNull AnrTimer.Args args) {
            super(Objects.requireNonNull(am).mHandler, msg, label, args);
        }

        @Override
        public int getPid(@NonNull ServiceRecord service) {
            return (service.getHostProcess() != null) ? service.getHostProcess().getPid() : 0;
        }

        @Override
        public int getUid(@NonNull ServiceRecord service) {
            return (service.appInfo != null) ? getServiceUid(service) : 0;
        }
    }

    @GuardedBy("mAm")
    void scheduleServiceTimeoutLocked(ProcessRecord proc) {
        if (proc.mServices.numberOfExecutingServices() == 0 || proc.getThread() == null) {
            return;
        }
        final long delay = proc.mServices.getServiceTimeoutMs();
        mActiveServiceAnrTimer.start(proc, delay);
        proc.mServices.noteScheduleServiceTimeoutPending(false);
    }

    @GuardedBy("mAm")
    void scheduleServiceForegroundTransitionTimeoutLocked(ServiceRecord r) {
        if (r.getHostProcess().mServices.numberOfExecutingServices() == 0
                || r.getHostProcess().getThread() == null) {
            return;
        }
        r.fgWaiting = true;
        mServiceFGAnrTimer.start(r, mAm.mConstants.mServiceStartForegroundTimeoutMs);
    }

    final class ServiceDumper {
        private final FileDescriptor fd;
        private final PrintWriter pw;
        private final String[] args;
        private final boolean dumpAll;
        private final String dumpPackage;
        private final ItemMatcher matcher;
        private final ArrayList<ServiceRecord> services = new ArrayList<>();

        private final long nowReal = SystemClock.elapsedRealtime();

        private boolean needSep = false;
        private boolean printedAnything = false;
        private boolean printed = false;

        /**
         * Note: do not call directly, use {@link #newServiceDumperLocked} instead (this
         * must be called with the lock held).
         */
        ServiceDumper(FileDescriptor fd, PrintWriter pw, String[] args,
                int opti, boolean dumpAll, String dumpPackage) {
            this.fd = fd;
            this.pw = pw;
            this.args = args;
            this.dumpAll = dumpAll;
            this.dumpPackage = dumpPackage;
            matcher = new ItemMatcher();
            matcher.build(args, opti);

            final int[] users = mAm.mUserController.getUsers();
            for (int user : users) {
                ServiceMap smap = getServiceMapLocked(user);
                if (smap.mServicesByInstanceName.size() > 0) {
                    for (int si=0; si<smap.mServicesByInstanceName.size(); si++) {
                        ServiceRecord r = smap.mServicesByInstanceName.valueAt(si);
                        if (!matcher.match(r, r.name)) {
                            continue;
                        }
                        if (dumpPackage != null && !dumpPackage.equals(r.appInfo.packageName)) {
                            continue;
                        }
                        services.add(r);
                    }
                }
            }
        }

        private void dumpHeaderLocked() {
            pw.println("ACTIVITY MANAGER SERVICES (dumpsys activity services)");
            if (mLastAnrDump != null) {
                pw.println("  Last ANR service:");
                pw.print(mLastAnrDump);
                pw.println();
            }
        }

        void dumpLocked() {
            dumpHeaderLocked();

            try {
                int[] users = mAm.mUserController.getUsers();
                for (int user : users) {
                    // Find the first service for this user.
                    int serviceIdx = 0;
                    while (serviceIdx < services.size() && services.get(serviceIdx).userId != user) {
                        serviceIdx++;
                    }
                    printed = false;
                    if (serviceIdx < services.size()) {
                        needSep = false;
                        while (serviceIdx < services.size()) {
                            ServiceRecord r = services.get(serviceIdx);
                            serviceIdx++;
                            if (r.userId != user) {
                                break;
                            }
                            dumpServiceLocalLocked(r);
                        }
                        needSep |= printed;
                    }

                    dumpUserRemainsLocked(user);
                }
            } catch (Exception e) {
                Slog.w(TAG, "Exception in dumpServicesLocked", e);
            }

            dumpRemainsLocked();
        }

        void dumpWithClient() {
            synchronized(mAm) {
                dumpHeaderLocked();
            }

            try {
                int[] users = mAm.mUserController.getUsers();
                for (int user : users) {
                    // Find the first service for this user.
                    int serviceIdx = 0;
                    while (serviceIdx < services.size() && services.get(serviceIdx).userId != user) {
                        serviceIdx++;
                    }
                    printed = false;
                    if (serviceIdx < services.size()) {
                        needSep = false;
                        while (serviceIdx < services.size()) {
                            ServiceRecord r = services.get(serviceIdx);
                            serviceIdx++;
                            if (r.userId != user) {
                                break;
                            }
                            synchronized(mAm) {
                                dumpServiceLocalLocked(r);
                            }
                            dumpServiceClient(r);
                        }
                        needSep |= printed;
                    }

                    synchronized(mAm) {
                        dumpUserRemainsLocked(user);
                    }
                }
            } catch (Exception e) {
                Slog.w(TAG, "Exception in dumpServicesLocked", e);
            }

            synchronized(mAm) {
                dumpRemainsLocked();
            }
        }

        private void dumpUserHeaderLocked(int user) {
            if (!printed) {
                if (printedAnything) {
                    pw.println();
                }
                pw.println("  User " + user + " active services:");
                printed = true;
            }
            printedAnything = true;
            if (needSep) {
                pw.println();
            }
        }

        private void dumpServiceLocalLocked(ServiceRecord r) {
            dumpUserHeaderLocked(r.userId);
            pw.print("  * ");
            pw.println(r);
            if (dumpAll) {
                r.dump(pw, "    ");
                needSep = true;
            } else {
                pw.print("    app=");
                pw.println(r.getHostProcess());
                pw.print("    created=");
                TimeUtils.formatDuration(r.createRealTime, nowReal, pw);
                pw.print(" started=");
                pw.print(r.isStartRequested());
                pw.print(" connections=");
                ArrayMap<IBinder, ArrayList<ConnectionRecord>> connections = r.getConnections();
                pw.println(connections.size());
                if (connections.size() > 0) {
                    pw.println("    Connections:");
                    for (int conni = 0; conni < connections.size(); conni++) {
                        ArrayList<ConnectionRecord> clist = connections.valueAt(conni);
                        for (int i = 0; i < clist.size(); i++) {
                            ConnectionRecord conn = clist.get(i);
                            pw.print("      ");
                            pw.print(conn.binding.intent.intent.getIntent()
                                    .toShortString(false, false, false, false));
                            pw.print(" -> ");
                            ProcessRecord proc = conn.binding.client;
                            pw.println(proc != null ? proc.toShortString() : "null");
                        }
                    }
                }
            }
        }

        private void dumpServiceClient(ServiceRecord r) {
            final ProcessRecord proc = r.getHostProcess();
            if (proc == null) {
                return;
            }
            final IApplicationThread thread = proc.getThread();
            if (thread == null) {
                return;
            }
            pw.println("    Client:");
            pw.flush();
            try {
                TransferPipe tp = new TransferPipe();
                try {
                    thread.dumpService(tp.getWriteFd(), r, args);
                    tp.setBufferPrefix("      ");
                    // Short timeout, since blocking here can
                    // deadlock with the application.
                    tp.go(fd, 2000);
                } finally {
                    tp.kill();
                }
            } catch (IOException e) {
                pw.println("      Failure while dumping the service: " + e);
            } catch (RemoteException e) {
                pw.println("      Got a RemoteException while dumping the service");
            }
            needSep = true;
        }

        private void dumpUserRemainsLocked(int user) {
            ServiceMap smap = getServiceMapLocked(user);
            printed = false;
            for (int si=0, SN=smap.mDelayedStartList.size(); si<SN; si++) {
                ServiceRecord r = smap.mDelayedStartList.get(si);
                if (!matcher.match(r, r.name)) {
                    continue;
                }
                if (dumpPackage != null && !dumpPackage.equals(r.appInfo.packageName)) {
                    continue;
                }
                if (!printed) {
                    if (printedAnything) {
                        pw.println();
                    }
                    pw.println("  User " + user + " delayed start services:");
                    printed = true;
                }
                printedAnything = true;
                pw.print("  * Delayed start "); pw.println(r);
            }
            printed = false;
            for (int si=0, SN=smap.mStartingBackground.size(); si<SN; si++) {
                ServiceRecord r = smap.mStartingBackground.get(si);
                if (!matcher.match(r, r.name)) {
                    continue;
                }
                if (dumpPackage != null && !dumpPackage.equals(r.appInfo.packageName)) {
                    continue;
                }
                if (!printed) {
                    if (printedAnything) {
                        pw.println();
                    }
                    pw.println("  User " + user + " starting in background:");
                    printed = true;
                }
                printedAnything = true;
                pw.print("  * Starting bg "); pw.println(r);
            }
        }

        private void dumpRemainsLocked() {
            if (mPendingServices.size() > 0) {
                printed = false;
                for (int i=0; i<mPendingServices.size(); i++) {
                    ServiceRecord r = mPendingServices.get(i);
                    if (!matcher.match(r, r.name)) {
                        continue;
                    }
                    if (dumpPackage != null && !dumpPackage.equals(r.appInfo.packageName)) {
                        continue;
                    }
                    printedAnything = true;
                    if (!printed) {
                        if (needSep) pw.println();
                        needSep = true;
                        pw.println("  Pending services:");
                        printed = true;
                    }
                    pw.print("  * Pending "); pw.println(r);
                    r.dump(pw, "    ");
                }
                needSep = true;
            }

            if (mRestartingServices.size() > 0) {
                printed = false;
                for (int i=0; i<mRestartingServices.size(); i++) {
                    ServiceRecord r = mRestartingServices.get(i);
                    if (!matcher.match(r, r.name)) {
                        continue;
                    }
                    if (dumpPackage != null && !dumpPackage.equals(r.appInfo.packageName)) {
                        continue;
                    }
                    printedAnything = true;
                    if (!printed) {
                        if (needSep) pw.println();
                        needSep = true;
                        pw.println("  Restarting services:");
                        printed = true;
                    }
                    pw.print("  * Restarting "); pw.println(r);
                    r.dump(pw, "    ");
                }
                needSep = true;
            }

            if (mDestroyingServices.size() > 0) {
                printed = false;
                for (int i=0; i< mDestroyingServices.size(); i++) {
                    ServiceRecord r = mDestroyingServices.get(i);
                    if (!matcher.match(r, r.name)) {
                        continue;
                    }
                    if (dumpPackage != null && !dumpPackage.equals(r.appInfo.packageName)) {
                        continue;
                    }
                    printedAnything = true;
                    if (!printed) {
                        if (needSep) pw.println();
                        needSep = true;
                        pw.println("  Destroying services:");
                        printed = true;
                    }
                    pw.print("  * Destroy "); pw.println(r);
                    r.dump(pw, "    ");
                }
                needSep = true;
            }

            if (dumpAll) {
                printed = false;
                for (int ic=0; ic<mServiceConnections.size(); ic++) {
                    ArrayList<ConnectionRecord> r = mServiceConnections.valueAt(ic);
                    for (int i=0; i<r.size(); i++) {
                        ConnectionRecord cr = r.get(i);
                        if (!matcher.match(cr.binding.service, cr.binding.service.name)) {
                            continue;
                        }
                        if (dumpPackage != null && (cr.binding.client == null
                                || !dumpPackage.equals(cr.binding.client.info.packageName))) {
                            continue;
                        }
                        printedAnything = true;
                        if (!printed) {
                            if (needSep) pw.println();
                            needSep = true;
                            pw.println("  Connection bindings to services:");
                            printed = true;
                        }
                        pw.print("  * "); pw.println(cr);
                        cr.dump(pw, "    ");
                    }
                }
            }

            if (matcher.all) {
                final long nowElapsed = SystemClock.elapsedRealtime();
                final int[] users = mAm.mUserController.getUsers();
                for (int user : users) {
                    boolean printedUser = false;
                    ServiceMap smap = mServiceMap.get(user);
                    if (smap == null) {
                        continue;
                    }
                    for (int i = smap.mActiveForegroundApps.size() - 1; i >= 0; i--) {
                        ActiveForegroundApp aa = smap.mActiveForegroundApps.valueAt(i);
                        if (dumpPackage != null && !dumpPackage.equals(aa.mPackageName)) {
                            continue;
                        }
                        if (!printedUser) {
                            printedUser = true;
                            printedAnything = true;
                            if (needSep) pw.println();
                            needSep = true;
                            pw.print("Active foreground apps - user ");
                            pw.print(user);
                            pw.println(":");
                        }
                        pw.print("  #");
                        pw.print(i);
                        pw.print(": ");
                        pw.println(aa.mPackageName);
                        if (aa.mLabel != null) {
                            pw.print("    mLabel=");
                            pw.println(aa.mLabel);
                        }
                        pw.print("    mNumActive=");
                        pw.print(aa.mNumActive);
                        pw.print(" mAppOnTop=");
                        pw.print(aa.mAppOnTop);
                        pw.print(" mShownWhileTop=");
                        pw.print(aa.mShownWhileTop);
                        pw.print(" mShownWhileScreenOn=");
                        pw.println(aa.mShownWhileScreenOn);
                        pw.print("    mStartTime=");
                        TimeUtils.formatDuration(aa.mStartTime - nowElapsed, pw);
                        pw.print(" mStartVisibleTime=");
                        TimeUtils.formatDuration(aa.mStartVisibleTime - nowElapsed, pw);
                        pw.println();
                        if (aa.mEndTime != 0) {
                            pw.print("    mEndTime=");
                            TimeUtils.formatDuration(aa.mEndTime - nowElapsed, pw);
                            pw.println();
                        }
                    }
                    if (smap.hasMessagesOrCallbacks()) {
                        if (needSep) {
                            pw.println();
                        }
                        printedAnything = true;
                        needSep = true;
                        pw.print("  Handler - user ");
                        pw.print(user);
                        pw.println(":");
                        smap.dumpMine(new PrintWriterPrinter(pw), "    ");
                    }
                }
            }

            if (!printedAnything) {
                pw.println("  (nothing)");
            }
        }
    }

    @GuardedBy("mAm")
    ServiceDumper newServiceDumperLocked(FileDescriptor fd, PrintWriter pw, String[] args,
            int opti, boolean dumpAll, String dumpPackage) {
        return new ServiceDumper(fd, pw, args, opti, dumpAll, dumpPackage);
    }

    protected void dumpDebug(ProtoOutputStream proto, long fieldId) {
        synchronized (mAm) {
            final long outterToken = proto.start(fieldId);
            int[] users = mAm.mUserController.getUsers();
            for (int user : users) {
                ServiceMap smap = mServiceMap.get(user);
                if (smap == null) {
                    continue;
                }
                long token = proto.start(ActiveServicesProto.SERVICES_BY_USERS);
                proto.write(ActiveServicesProto.ServicesByUser.USER_ID, user);
                ArrayMap<ComponentName, ServiceRecord> alls = smap.mServicesByInstanceName;
                for (int i=0; i<alls.size(); i++) {
                    alls.valueAt(i).dumpDebug(proto,
                            ActiveServicesProto.ServicesByUser.SERVICE_RECORDS);
                }
                proto.end(token);
            }
            proto.end(outterToken);
        }
    }

    /**
     * There are three ways to call this:
     *  - no service specified: dump all the services
     *  - a flattened component name that matched an existing service was specified as the
     *    first arg: dump that one service
     *  - the first arg isn't the flattened component name of an existing service:
     *    dump all services whose component contains the first arg as a substring
     */
    protected boolean dumpService(FileDescriptor fd, PrintWriter pw, String name, int[] users,
            String[] args, int opti, boolean dumpAll) {
        try {
            mAm.getCachedAppOptimizer().enableFreezer(false);
            final ArrayList<ServiceRecord> services = new ArrayList<>();

            final Predicate<ServiceRecord> filter = DumpUtils.filterRecord(name);

            synchronized (mAm) {
                if (users == null) {
                    users = mAm.mUserController.getUsers();
                }

                for (int user : users) {
                    ServiceMap smap = mServiceMap.get(user);
                    if (smap == null) {
                        continue;
                    }
                    ArrayMap<ComponentName, ServiceRecord> alls = smap.mServicesByInstanceName;
                    for (int i=0; i<alls.size(); i++) {
                        ServiceRecord r1 = alls.valueAt(i);

                        if (filter.test(r1)) {
                            services.add(r1);
                        }
                    }
                }
            }

            if (services.size() <= 0) {
                return false;
            }

            // Sort by component name.
            services.sort(Comparator.comparing(WithComponentName::getComponentName));

            boolean needSep = false;
            for (int i=0; i<services.size(); i++) {
                if (needSep) {
                    pw.println();
                }
                needSep = true;
                dumpService("", fd, pw, services.get(i), args, dumpAll);
            }
            return true;
        } finally {
            mAm.getCachedAppOptimizer().enableFreezer(true);
        }
    }

    /**
     * Invokes IApplicationThread.dumpService() on the thread of the specified service if
     * there is a thread associated with the service.
     */
    private void dumpService(String prefix, FileDescriptor fd, PrintWriter pw,
            final ServiceRecord r, String[] args, boolean dumpAll) {
        String innerPrefix = prefix + "  ";
        synchronized (mAm) {
            pw.print(prefix); pw.print("SERVICE ");
            pw.print(r.shortInstanceName); pw.print(" ");
            pw.print(Integer.toHexString(System.identityHashCode(r)));
            pw.print(" pid=");
            if (r.getHostProcess() != null) {
                pw.print(r.getHostProcess().getPid());
                pw.print(" user="); pw.println(r.userId);
            } else pw.println("(not running)");
            if (dumpAll) {
                r.dump(pw, innerPrefix);
            }
        }
        IApplicationThread thread;
        if (r.getHostProcess() != null && (thread = r.getHostProcess().getThread()) != null) {
            pw.print(prefix); pw.println("  Client:");
            pw.flush();
            try {
                TransferPipe tp = new TransferPipe();
                try {
                    thread.dumpService(tp.getWriteFd(), r, args);
                    tp.setBufferPrefix(prefix + "    ");
                    tp.go(fd);
                } finally {
                    tp.kill();
                }
            } catch (IOException e) {
                pw.println(prefix + "    Failure while dumping the service: " + e);
            } catch (RemoteException e) {
                pw.println(prefix + "    Got a RemoteException while dumping the service");
            }
        }
    }

    @GuardedBy("mAm")
    private void setFgsRestrictionLocked(String callingPackage,
            int callingPid, int callingUid, Intent intent, ServiceRecord r,
            BackgroundStartPrivileges backgroundStartPrivileges, boolean isBindService) {
        setFgsRestrictionLocked(callingPackage, callingPid, callingUid, intent, r,
                backgroundStartPrivileges, isBindService, /*forBoundFgs*/ false);
    }

    /**
     * There are two FGS restrictions:
     * In R, mAllowWhileInUsePermissionInFgs is to allow while-in-use permissions in foreground
     *  service or not. while-in-use permissions in FGS started from background might be restricted.
     * In S, mAllowStartForeground is to allow FGS to startForeground or not. Service started
     * from background may not become a FGS.
     * @param callingPackage caller app's package name.
     * @param callingUid caller app's uid.
     * @param intent intent to start/bind service.
     * @param r the service to start.
     * @param inBindService True if it's called from bindService().
     * @param forBoundFgs set to true if it's called from Service.startForeground() for a
     *                    service that's not started but bound.
     */
    @GuardedBy("mAm")
    private void setFgsRestrictionLocked(String callingPackage,
            int callingPid, int callingUid, Intent intent, ServiceRecord r,
            BackgroundStartPrivileges backgroundStartPrivileges, boolean inBindService,
            boolean forBoundFgs) {

        @ReasonCode int allowWiu;
        @ReasonCode int allowStart;

        // If called from bindService(), do not update the actual fields, but instead
        // keep it in a separate set of fields.
        if (inBindService) {
            allowWiu = r.mAllowWiu_inBindService;
            allowStart = r.mAllowStart_inBindService;
        } else {
            allowWiu = r.mAllowWiu_noBinding;
            allowStart = r.mAllowStart_noBinding;
        }

        if ((allowWiu == REASON_DENIED) || (allowStart == REASON_DENIED)) {
            @ReasonCode final int allowWhileInUse = shouldAllowFgsWhileInUsePermissionLocked(
                    callingPackage, callingPid, callingUid, r.getHostProcess(),
                    backgroundStartPrivileges);
            if (allowWiu == REASON_DENIED) {
                allowWiu = allowWhileInUse;
            }
            if (allowStart == REASON_DENIED) {
                allowStart = shouldAllowFgsStartForegroundWithBindingCheckLocked(
                        allowWhileInUse, callingPackage, callingPid, callingUid, intent, r,
                        backgroundStartPrivileges, inBindService);
            }
        }

        if (inBindService) {
            r.mAllowWiu_inBindService = allowWiu;
            r.mAllowStart_inBindService = allowStart;
        } else {
            if (!forBoundFgs) {
                // This is for "normal" situation -- either:
                // - in Context.start[Foreground]Service()
                // - or, in Service.startForeground() on a started service.
                r.mAllowWiu_noBinding = allowWiu;
                r.mAllowStart_noBinding = allowStart;
            } else {
                // Service.startForeground() is called on a service that's not started, but bound.
                // In this case, we set them to "byBindings", not "noBinding", because
                // we don't want to use them when we calculate the "legacy" code.
                //
                // We don't want to set them to "no binding" codes, because on U-QPR1 and below,
                // we didn't call setFgsRestrictionLocked() in the code path which sets
                // forBoundFgs to true, and we wanted to preserve the original behavior in other
                // places to compare the legacy and new logic.
                if (r.mAllowWiu_byBindings == REASON_DENIED) {
                    r.mAllowWiu_byBindings = allowWiu;
                }
                if (r.mAllowStart_byBindings == REASON_DENIED) {
                    r.mAllowStart_byBindings = allowStart;
                }
            }
            // Also do a binding client check, unless called from bindService().
            if (r.mAllowWiu_byBindings == REASON_DENIED) {
                r.mAllowWiu_byBindings =
                        shouldAllowFgsWhileInUsePermissionByBindingsLocked(callingUid);
            }
            if (r.mAllowStart_byBindings == REASON_DENIED) {
                r.mAllowStart_byBindings = r.mAllowWiu_byBindings;
            }
        }
    }

    /**
     * Reset various while-in-use and BFSL related information.
     */
    @GuardedBy("mAm")
    void resetFgsRestrictionLocked(ServiceRecord r) {
        r.clearFgsAllowWiu();
        r.clearFgsAllowStart();

        r.mInfoAllowStartForeground = null;
        r.mInfoTempFgsAllowListReason = null;
        r.mLoggedInfoAllowStartForeground = false;
        r.updateAllowUiJobScheduling(r.isFgsAllowedWiu_forStart());
    }

    @GuardedBy("mAm")
    boolean canStartForegroundServiceLocked(int callingPid, int callingUid, String callingPackage) {
        if (!mAm.mConstants.mFlagBackgroundFgsStartRestrictionEnabled) {
            return true;
        }
        final @ReasonCode int allowWhileInUse = shouldAllowFgsWhileInUsePermissionLocked(
                callingPackage, callingPid, callingUid, null /* targetProcess */,
                BackgroundStartPrivileges.NONE);
        @ReasonCode int allowStartFgs = shouldAllowFgsStartForegroundNoBindingCheckLocked(
                allowWhileInUse, callingPid, callingUid, callingPackage, null /* targetService */,
                BackgroundStartPrivileges.NONE);

        if (allowStartFgs == REASON_DENIED) {
            if (canBindingClientStartFgsLocked(callingUid) != null) {
                allowStartFgs = REASON_FGS_BINDING;
            }
        }
        return allowStartFgs != REASON_DENIED;
    }

    /**
     * Should allow while-in-use permissions in FGS or not.
     * A typical BG started FGS is not allowed to have while-in-use permissions.
     *
     * @param callingPackage caller app's package name.
     * @param callingUid     caller app's uid.
     * @param targetProcess  the process of the service to start.
     * @return {@link ReasonCode}
     */
    @ReasonCode int shouldAllowFgsWhileInUsePermissionLocked(String callingPackage,
            int callingPid, int callingUid, @Nullable ProcessRecord targetProcess,
            BackgroundStartPrivileges backgroundStartPrivileges) {
        int ret = REASON_DENIED;

        // Allow FGS while-in-use if the FGS start is allowed by the tile onclick logic.
        final ActivityManagerService.FgsTempAllowListItem item =
                mAm.isAllowlistedForFgsStartLOSP(callingUid);
        if (item != null && item.mReasonCode == REASON_TILE_ONCLICK) {
            return REASON_TILE_ONCLICK;
        }

        final int uidState = mAm.getUidStateLocked(callingUid);
        if (ret == REASON_DENIED) {
            // Allow FGS while-in-use if the caller's process state is PROCESS_STATE_PERSISTENT,
            // PROCESS_STATE_PERSISTENT_UI or PROCESS_STATE_TOP.
            if (uidState <= PROCESS_STATE_TOP) {
                ret = getReasonCodeFromProcState(uidState);
            }
        }

        if (ret == REASON_DENIED) {
            // Allow FGS while-in-use if the caller has visible activity.
            // Here we directly check ActivityTaskManagerService, instead of checking
            // PendingStartActivityUids in ActivityManagerService, which gives the same result.
            final boolean isCallingUidVisible = mAm.mAtmInternal.isUidForeground(callingUid);
            if (isCallingUidVisible) {
                ret = REASON_UID_VISIBLE;
            }
        }

        if (ret == REASON_DENIED) {
            // Allow FGS while-in-use if the background activity start flag is on. Because
            // activity start can lead to FGS start in TOP state and obtain while-in-use.
            if (backgroundStartPrivileges.allowsBackgroundActivityStarts()) {
                ret = REASON_START_ACTIVITY_FLAG;
            }
        }

        if (ret == REASON_DENIED) {
            boolean isCallerSystem = false;
            final int callingAppId = UserHandle.getAppId(callingUid);
            // Allow FGS while-in-use for a list of special UIDs.
            switch (callingAppId) {
                case ROOT_UID:
                case SYSTEM_UID:
                case NFC_UID:
                case SHELL_UID:
                    isCallerSystem = true;
                    break;
                default:
                    isCallerSystem = false;
                    break;
            }

            if (isCallerSystem) {
                ret = REASON_SYSTEM_UID;
            }
        }

        if (ret == REASON_DENIED) {
            // Allow FGS while-in-use if the WindowManager allows background activity start.
            // This is mainly to get the 10 seconds grace period if any activity in the caller has
            // either started or finished very recently. The binding flag
            // BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS is also allowed by the check here.
            final Integer allowedType = mAm.mProcessList.searchEachLruProcessesLOSP(false, pr -> {
                if (pr.uid == callingUid) {
                    if (pr.getWindowProcessController().areBackgroundFgsStartsAllowed()) {
                        return REASON_ACTIVITY_STARTER;
                    }
                }
                return null;
            });
            if (allowedType != null) {
                ret = allowedType;
            }
        }

        if (ret == REASON_DENIED) {
            // Allow FGS while-in-use if the caller UID is in ActivityManagerService's
            // mFgsWhileInUseTempAllowList. This is a temp allowlist to allow FGS while-in-use. It
            // is used when MediaSessionService's bluetooth button or play/resume/stop commands are
            // issued. The typical temp allowlist duration is 10 seconds.
            // This temp allowlist mechanism can also be called by other system_server internal
            // components such as Telephone/VOIP if they want to start a FGS and get while-in-use.
            if (mAm.mInternal.isTempAllowlistedForFgsWhileInUse(callingUid)) {
                return REASON_TEMP_ALLOWED_WHILE_IN_USE;
            }
        }

        if (ret == REASON_DENIED) {
            if (targetProcess != null) {
                // Allow FGS while-in-use if the caller of the instrumentation has
                // START_ACTIVITIES_FROM_BACKGROUND permission.
                ActiveInstrumentation instr = targetProcess.getActiveInstrumentation();
                if (instr != null && instr.mHasBackgroundActivityStartsPermission) {
                    ret = REASON_INSTR_BACKGROUND_ACTIVITY_PERMISSION;
                }
            }
        }

        if (ret == REASON_DENIED) {
            // Allow FGS while-in-use if the caller has START_ACTIVITIES_FROM_BACKGROUND
            // permission, because starting an activity can lead to starting FGS from the TOP state
            // and obtain while-in-use.
            if (mAm.checkPermission(START_ACTIVITIES_FROM_BACKGROUND, callingPid, callingUid)
                    == PERMISSION_GRANTED) {
                ret = REASON_BACKGROUND_ACTIVITY_PERMISSION;
            }
        }

        if (ret == REASON_DENIED) {
            // The calling package check has already been made by this point.
            // Allow FGS while-in-use if the caller is in the while-in-use allowlist. Right now
            // AttentionService and SystemCaptionsService packageName are in this allowlist.
            if (mAllowListWhileInUsePermissionInFgs.contains(callingPackage)) {
                ret = REASON_ALLOWLISTED_PACKAGE;
            }
        }

        if (ret == REASON_DENIED) {
            // Allow FGS while-in-use if the caller is a device Dpc.
            final boolean isDeviceDpc = mAm.mInternal.isDeviceDpc(callingUid);
            if (isDeviceDpc) {
                ret = REASON_DEVICE_DPC;
            }
        }
        return ret;
    }

    /**
     * Check all bindings into the calling UID, and see if:
     * - It's bound by a TOP app
     * - or, bound by a persistent process with BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS.
     */
    @GuardedBy("mAm")
    private @ReasonCode int shouldAllowFgsWhileInUsePermissionByBindingsLocked(int callingUid) {
        final ArraySet<Integer> checkedClientUids = new ArraySet<>();
        final Integer result = mAm.mProcessList.searchEachLruProcessesLOSP(
                false, pr -> {
                    if (pr.uid != callingUid) {
                        return null;
                    }
                    final ProcessServiceRecord psr = pr.mServices;
                    final int serviceCount = psr.numberOfRunningServices();
                    for (int svc = 0; svc < serviceCount; svc++) {
                        final ArrayMap<IBinder, ArrayList<ConnectionRecord>> conns =
                                psr.getRunningServiceAt(svc).getConnections();
                        final int size = conns.size();
                        for (int conni = 0; conni < size; conni++) {
                            final ArrayList<ConnectionRecord> crs = conns.valueAt(conni);
                            for (int con = 0; con < crs.size(); con++) {
                                final ConnectionRecord cr = crs.get(con);
                                final ProcessRecord clientPr = cr.binding.client;
                                final int clientUid = clientPr.uid;

                                // An UID can bind to itself, do not check on itself again.
                                // Also skip already checked clientUid.
                                if (clientUid == callingUid
                                        || checkedClientUids.contains(clientUid)) {
                                    continue;
                                }

                                // Binding found, check the client procstate and the flag.
                                final int clientUidState = mAm.getUidStateLocked(callingUid);
                                final boolean boundByTop = clientUidState == PROCESS_STATE_TOP;
                                final boolean boundByPersistentWithBal =
                                        clientUidState < PROCESS_STATE_TOP
                                        && cr.hasFlag(
                                                Context.BIND_ALLOW_BACKGROUND_ACTIVITY_STARTS);
                                if (boundByTop || boundByPersistentWithBal) {
                                    return getReasonCodeFromProcState(clientUidState);
                                }

                                // Don't check the same UID.
                                checkedClientUids.add(clientUid);
                            }
                        }
                    }
                    return null;
                });
        return result == null ? REASON_DENIED : result;
    }

    /**
     * The uid is not allowed to start FGS, but the uid has a service that is bound
     * by a clientUid, if the clientUid can start FGS, then the clientUid can propagate its
     * BG-FGS-start capability down to the callingUid.
     * @param uid
     * @return The first binding client's packageName that can start FGS. Return null if no client
     *         can start FGS.
     */
    @GuardedBy("mAm")
    private String canBindingClientStartFgsLocked(int uid) {
        String bindFromPackage = null;
        final ArraySet<Integer> checkedClientUids = new ArraySet<>();
        final Pair<Integer, String> isAllowed = mAm.mProcessList.searchEachLruProcessesLOSP(
                false, pr -> {
                if (pr.uid == uid) {
                    final ProcessServiceRecord psr = pr.mServices;
                    final int serviceCount = psr.numberOfRunningServices();
                    for (int svc = 0; svc < serviceCount; svc++) {
                        final ArrayMap<IBinder, ArrayList<ConnectionRecord>> conns =
                                psr.getRunningServiceAt(svc).getConnections();
                        final int size = conns.size();
                        for (int conni = 0; conni < size; conni++) {
                            final ArrayList<ConnectionRecord> crs = conns.valueAt(conni);
                            for (int con = 0; con < crs.size(); con++) {
                                final ConnectionRecord cr = crs.get(con);
                                final ProcessRecord clientPr = cr.binding.client;
                                // If a binding is from a persistent process, we don't automatically
                                // always allow the bindee to allow FGS BG starts. In this case,
                                // the binder will have to explicitly make sure the bindee's
                                // procstate will be BFGS or above. Otherwise, for example, even if
                                // the system server binds to an app with BIND_NOT_FOREGROUND,
                                // the binder would have to be able to start FGS, which is not what
                                // we want. (e.g. job services shouldn't be allowed BG-FGS.)
                                if (clientPr.isPersistent()) {
                                    continue;
                                }
                                final int clientPid = clientPr.mPid;
                                final int clientUid = clientPr.uid;
                                // An UID can bind to itself, do not check on itself again.
                                // Also skip already checked clientUid.
                                if (clientUid == uid
                                        || checkedClientUids.contains(clientUid)) {
                                    continue;
                                }
                                final String clientPackageName = cr.clientPackageName;
                                final @ReasonCode int allowWhileInUse2 =
                                        shouldAllowFgsWhileInUsePermissionLocked(
                                                clientPackageName,
                                                clientPid, clientUid, null /* targetProcess */,
                                                BackgroundStartPrivileges.NONE);
                                final @ReasonCode int allowStartFgs =
                                        shouldAllowFgsStartForegroundNoBindingCheckLocked(
                                                allowWhileInUse2,
                                                clientPid, clientUid, clientPackageName,
                                                null /* targetService */,
                                                BackgroundStartPrivileges.NONE);
                                if (allowStartFgs != REASON_DENIED) {
                                    return new Pair<>(allowStartFgs, clientPackageName);
                                } else {
                                    checkedClientUids.add(clientUid);
                                }

                            }
                        }
                    }
                }
                return null;
            });
        if (isAllowed != null) {
            bindFromPackage = isAllowed.second;
        }
        return bindFromPackage;
    }

    /**
     * Should allow the FGS to start (AKA startForeground()) or not.
     * The check in this method is in addition to check in
     * {@link #shouldAllowFgsWhileInUsePermissionLocked}
     * @param allowWhileInUse the return code from {@link #shouldAllowFgsWhileInUsePermissionLocked}
     * @param callingPackage caller app's package name.
     * @param callingUid caller app's uid.
     * @param intent intent to start/bind service.
     * @param r the service to start.
     * @return {@link ReasonCode}
     */
    @GuardedBy("mAm")
    private @ReasonCode int shouldAllowFgsStartForegroundWithBindingCheckLocked(
            @ReasonCode int allowWhileInUse, String callingPackage, int callingPid,
            int callingUid, Intent intent, ServiceRecord r,
            BackgroundStartPrivileges backgroundStartPrivileges, boolean isBindService) {
        ActivityManagerService.FgsTempAllowListItem tempAllowListReason =
                r.mInfoTempFgsAllowListReason = mAm.isAllowlistedForFgsStartLOSP(callingUid);
        int ret = shouldAllowFgsStartForegroundNoBindingCheckLocked(allowWhileInUse, callingPid,
                callingUid, callingPackage, r, backgroundStartPrivileges);

        // If an app (App 1) is bound by another app (App 2) that could start an FGS, then App 1
        // is also allowed to start an FGS. We check all the binding
        // in canBindingClientStartFgsLocked() to do this check.
        // (Note we won't check more than 1 level of binding.)
        // [bookmark: 61867f60-007c-408c-a2c4-e19e96056135] -- this code is referred to from
        // OomAdjuster.
        String bindFromPackage = null;
        if (ret == REASON_DENIED) {
            bindFromPackage = canBindingClientStartFgsLocked(callingUid);
            if (bindFromPackage != null) {
                ret = REASON_FGS_BINDING;
            }
        }

        final int uidState = mAm.getUidStateLocked(callingUid);
        int callerTargetSdkVersion = -1;
        try {
            callerTargetSdkVersion = mAm.mContext.getPackageManager()
                    .getTargetSdkVersion(callingPackage);
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        final boolean uidBfsl = (mAm.getUidProcessCapabilityLocked(callingUid)
                & PROCESS_CAPABILITY_BFSL) != 0;
        final String debugInfo =
                "[callingPackage: " + callingPackage
                        + "; callingUid: " + callingUid
                        + "; uidState: " + ActivityManager.procStateToString(uidState)
                        + "; uidBFSL: " + (uidBfsl ? "[BFSL]" : "n/a")
                        + "; BFGS denied: " + (ret == REASON_DENIED)
                        + "; intent: " + intent
                        + "; code:" + reasonCodeToString(ret)
                        + "; tempAllowListReason:<"
                        + (tempAllowListReason == null ? null :
                                (tempAllowListReason.mReason
                                        + ",reasonCode:"
                                        + reasonCodeToString(tempAllowListReason.mReasonCode)
                                        + ",duration:" + tempAllowListReason.mDuration
                                        + ",callingUid:" + tempAllowListReason.mCallingUid))
                        + ">"
                        + "; allowWiu:" + allowWhileInUse
                        + "; targetSdkVersion:" + r.appInfo.targetSdkVersion
                        + "; callerTargetSdkVersion:" + callerTargetSdkVersion
                        + "; startForegroundCount:" + r.mStartForegroundCount
                        + "; bindFromPackage:" + bindFromPackage
                        + "; isBindService:" + isBindService
                        + "]";
        if (!debugInfo.equals(r.mInfoAllowStartForeground)) {
            r.mLoggedInfoAllowStartForeground = false;
            r.mInfoAllowStartForeground = debugInfo;
        }
        return ret;
    }

    @GuardedBy("mAm")
    private @ReasonCode int shouldAllowFgsStartForegroundNoBindingCheckLocked(
            @ReasonCode int allowWhileInUse, int callingPid, int callingUid, String callingPackage,
            @Nullable ServiceRecord targetService,
            BackgroundStartPrivileges backgroundStartPrivileges) {
        int ret = allowWhileInUse;

        if (ret == REASON_DENIED) {
            final int uidState = mAm.getUidStateLocked(callingUid);
            // Is the calling UID at PROCESS_STATE_TOP or above?
            if (uidState <= PROCESS_STATE_TOP) {
                ret = getReasonCodeFromProcState(uidState);
            }
        }

        if (ret == REASON_DENIED) {
            final boolean uidBfsl =
                    (mAm.getUidProcessCapabilityLocked(callingUid) & PROCESS_CAPABILITY_BFSL) != 0;
            final Integer allowedType = mAm.mProcessList.searchEachLruProcessesLOSP(false, app -> {
                if (app.uid == callingUid) {
                    final int procstate = app.getProcState();
                    if ((procstate <= PROCESS_STATE_BOUND_TOP)
                            || (uidBfsl && (procstate <= PROCESS_STATE_BOUND_FOREGROUND_SERVICE))) {
                        return getReasonCodeFromProcState(procstate);
                    } else {
                        final ActiveInstrumentation instr = app.getActiveInstrumentation();
                        if (instr != null
                                && instr.mHasBackgroundForegroundServiceStartsPermission) {
                            return REASON_INSTR_BACKGROUND_FGS_PERMISSION;
                        }
                        final long lastInvisibleTime = app.getLastInvisibleTime();
                        if (lastInvisibleTime > 0 && lastInvisibleTime < Long.MAX_VALUE) {
                            final long sinceLastInvisible = SystemClock.elapsedRealtime()
                                    - lastInvisibleTime;
                            if (sinceLastInvisible < mAm.mConstants.mFgToBgFgsGraceDuration) {
                                return REASON_ACTIVITY_VISIBILITY_GRACE_PERIOD;
                            }
                        }
                    }
                }
                return null;
            });
            if (allowedType != null) {
                ret = allowedType;
            }
        }

        if (ret == REASON_DENIED) {
            if (mAm.checkPermission(START_FOREGROUND_SERVICES_FROM_BACKGROUND, callingPid,
                    callingUid) == PERMISSION_GRANTED) {
                ret = REASON_BACKGROUND_FGS_PERMISSION;
            }
        }

        if (ret == REASON_DENIED) {
            if (backgroundStartPrivileges.allowsBackgroundFgsStarts()) {
                ret = REASON_START_ACTIVITY_FLAG;
            }
        }

        if (ret == REASON_DENIED) {
            if (mAm.mAtmInternal.hasSystemAlertWindowPermission(
                                    callingUid, callingPid, callingPackage)) {
                // Starting from Android V, it is not enough to only have the SYSTEM_ALERT_WINDOW
                // permission granted - apps must also be showing an overlay window.
                if (CompatChanges.isChangeEnabled(FGS_SAW_RESTRICTIONS, callingUid)) {
                    final UidRecord uidRecord = mAm.mProcessList.getUidRecordLOSP(callingUid);
                    if (uidRecord != null) {
                        for (int i = uidRecord.getNumOfProcs() - 1; i >= 0; i--) {
                            final ProcessRecord pr = uidRecord.getProcessRecordByIndex(i);
                            if (pr != null && pr.getHasOverlayUi()) {
                                ret = REASON_SYSTEM_ALERT_WINDOW_PERMISSION;
                                break;
                            }
                        }
                    }
                } else { // pre-V logic
                    ret = REASON_SYSTEM_ALERT_WINDOW_PERMISSION;
                }
            }
        }

        // Check for CDM apps with either REQUEST_COMPANION_RUN_IN_BACKGROUND or
        // REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND.
        // Note: When a CDM app has REQUEST_COMPANION_RUN_IN_BACKGROUND, the app is also put
        // in the user-allowlist. However, in this case, we want to use the reason code
        // REASON_COMPANION_DEVICE_MANAGER, so this check needs to be before the
        // isAllowlistedForFgsStartLOSP check.
        if (ret == REASON_DENIED) {
            final boolean isCompanionApp = mAm.mInternal.isAssociatedCompanionApp(
                    UserHandle.getUserId(callingUid), callingUid);
            if (isCompanionApp) {
                if (isPermissionGranted(
                        REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND,
                        callingPid, callingUid)
                        || isPermissionGranted(REQUEST_COMPANION_RUN_IN_BACKGROUND,
                        callingPid, callingUid)) {
                    ret = REASON_COMPANION_DEVICE_MANAGER;
                }
            }
        }

        if (ret == REASON_DENIED) {
            ActivityManagerService.FgsTempAllowListItem item =
                    mAm.isAllowlistedForFgsStartLOSP(callingUid);
            if (item != null) {
                if (item == ActivityManagerService.FAKE_TEMP_ALLOW_LIST_ITEM) {
                    ret = REASON_SYSTEM_ALLOW_LISTED;
                } else {
                    ret = item.mReasonCode;
                }
            }
        }

        if (ret == REASON_DENIED) {
            if (UserManager.isDeviceInDemoMode(mAm.mContext)) {
                ret = REASON_DEVICE_DEMO_MODE;
            }
        }

        if (ret == REASON_DENIED) {
            // Is the calling UID a profile owner app?
            final boolean isProfileOwner = mAm.mInternal.isProfileOwner(callingUid);
            if (isProfileOwner) {
                ret = REASON_USER_DPC;
            }
        }

        if (ret == REASON_DENIED) {
            final AppOpsManager appOpsManager = mAm.getAppOpsManager();
            if (mAm.mConstants.mFlagSystemExemptPowerRestrictionsEnabled
                    && appOpsManager.checkOpNoThrow(
                    AppOpsManager.OP_SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS, callingUid,
                    callingPackage) == AppOpsManager.MODE_ALLOWED) {
                ret = REASON_SYSTEM_EXEMPT_APP_OP;
            }
        }

        if (ret == REASON_DENIED) {
            final AppOpsManager appOpsManager = mAm.getAppOpsManager();
            if (appOpsManager.checkOpNoThrow(AppOpsManager.OP_ACTIVATE_VPN, callingUid,
                    callingPackage) == AppOpsManager.MODE_ALLOWED) {
                ret = REASON_OP_ACTIVATE_VPN;
            } else if (appOpsManager.checkOpNoThrow(AppOpsManager.OP_ACTIVATE_PLATFORM_VPN,
                    callingUid, callingPackage) == AppOpsManager.MODE_ALLOWED) {
                ret = REASON_OP_ACTIVATE_PLATFORM_VPN;
            }
        }

        if (ret == REASON_DENIED) {
            final String inputMethod =
                    Settings.Secure.getStringForUser(mAm.mContext.getContentResolver(),
                            Settings.Secure.DEFAULT_INPUT_METHOD,
                            UserHandle.getUserId(callingUid));
            if (inputMethod != null) {
                final ComponentName cn = ComponentName.unflattenFromString(inputMethod);
                if (cn != null && cn.getPackageName().equals(callingPackage)) {
                    ret = REASON_CURRENT_INPUT_METHOD;
                }
            }
        }

        if (ret == REASON_DENIED) {
            if (mAm.mConstants.mFgsAllowOptOut
                    && targetService != null
                    && targetService.appInfo.hasRequestForegroundServiceExemption()) {
                ret = REASON_OPT_OUT_REQUESTED;
            }
        }

        return ret;
    }

    private boolean isPermissionGranted(String permission, int callingPid, int callingUid) {
        return mAm.checkPermission(permission, callingPid, callingUid) == PERMISSION_GRANTED;
    }

    private static boolean isFgsBgStart(@ReasonCode int code) {
        return code != REASON_PROC_STATE_PERSISTENT
                && code != REASON_PROC_STATE_PERSISTENT_UI
                && code != REASON_PROC_STATE_TOP
                && code != REASON_UID_VISIBLE;
    }

    @GuardedBy("mAm")
    private void showFgsBgRestrictedNotificationLocked(ServiceRecord r) {
        if (!mAm.mConstants.mFgsStartRestrictionNotificationEnabled /* default is false */) {
            return;
        }
        final Context context = mAm.mContext;
        final String title = "Foreground Service BG-Launch Restricted";
        final String content = "App restricted: " + r.mRecentCallingPackage;
        final long now = System.currentTimeMillis();
        final String bigText = DATE_FORMATTER.format(now) + " " + r.mInfoAllowStartForeground;
        final String groupKey = "com.android.fgs-bg-restricted";
        final Notification.Builder n =
                new Notification.Builder(context,
                        SystemNotificationChannels.ALERTS)
                        .setGroup(groupKey)
                        .setSmallIcon(R.drawable.stat_sys_vitals)
                        .setWhen(0)
                        .setColor(context.getColor(
                                com.android.internal.R.color.system_notification_accent_color))
                        .setTicker(title)
                        .setContentTitle(title)
                        .setContentText(content)
                        .setStyle(new Notification.BigTextStyle().bigText(bigText));
        context.getSystemService(NotificationManager.class).notifyAsUser(Long.toString(now),
                NOTE_FOREGROUND_SERVICE_BG_LAUNCH, n.build(), UserHandle.ALL);
    }

    private boolean isBgFgsRestrictionEnabled(ServiceRecord r, int actualCallingUid) {
        // mFlagFgsStartRestrictionEnabled controls whether to enable the BG FGS restrictions:
        // - If true (default), BG-FGS restrictions are enabled if the service targets >= S.
        // - If false, BG-FGS restrictions are disabled for all apps.
        if (!mAm.mConstants.mFlagFgsStartRestrictionEnabled) {
            return false;
        }

        // If the service target below S, then don't enable the restrictions.
        if (!CompatChanges.isChangeEnabled(FGS_BG_START_RESTRICTION_CHANGE_ID,
                getServiceUid(r))) {
            return false;
        }

        // mFgsStartRestrictionCheckCallerTargetSdk controls whether we take the caller's target
        // SDK level into account or not:
        // - If true (default), BG-FGS restrictions only happens if the caller _also_ targets >= S.
        // - If false, BG-FGS restrictions do _not_ use the caller SDK levels.
        if (!mAm.mConstants.mFgsStartRestrictionCheckCallerTargetSdk) {
            return true; // In this case, we only check the service's target SDK level.
        }
        // We always consider SYSTEM_UID to target S+, so just enable the restrictions.
        if (actualCallingUid == Process.SYSTEM_UID) {
            return true;
        }
        if (!CompatChanges.isChangeEnabled(FGS_BG_START_RESTRICTION_CHANGE_ID,
                actualCallingUid)) {
            return false; // If the caller targets < S, then we still disable the restrictions.
        }

        // Both the service and the caller target S+, so enable the check.
        return true;
    }

    private void logFgsBackgroundStart(ServiceRecord r, boolean isBgFgsRestrictedForService) {
        /*
        // Only log if FGS is started from background.
        if (!isFgsBgStart(r.mAllowStartForeground)) {
            return;
        }
        */
        if (!r.mLoggedInfoAllowStartForeground) {
            final String msg = "Background started FGS: "
                    + (r.isFgsAllowedStart() || !isBgFgsRestrictedForService ? "Allowed "
                    : "Disallowed ")
                    + r.mInfoAllowStartForeground
                    + (r.isShortFgs() ? " (Called on SHORT_SERVICE)" : "");
            if (r.isFgsAllowedStart()) {
                if (ActivityManagerUtils.shouldSamplePackageForAtom(r.packageName,
                        mAm.mConstants.mFgsStartAllowedLogSampleRate)) {
                    Slog.wtfQuiet(TAG, msg);
                }
                Slog.i(TAG, msg);
            } else {
                Slog.wtf(TAG, msg);
            }
            r.mLoggedInfoAllowStartForeground = true;
        }
    }

    /**
     * Listens for package changes to invalidate the notification permission cache as permission
     * state may change on package updates or removals.
     */
    @VisibleForTesting
    final PackageMonitor mPackageMonitor = new PackageMonitor() {
        @Override
        public void onPackageUpdateFinished(String packageName, int uid) {
            synchronized (mNotificationPermCache) {
                mNotificationPermCache.delete(uid);
            }
        }

        @Override
        public void onPackageRemoved(String packageName, int uid) {
            synchronized (mNotificationPermCache) {
                mNotificationPermCache.delete(uid);
            }
        }
    };

    /**
     * Log the statsd event for FGS.
     * @param r ServiceRecord
     * @param state one of ENTER/EXIT/DENIED event.
     * @param durationMs Only meaningful for EXIT event, the duration from ENTER and EXIT state.
     * @param fgsStopReason why was this FGS stopped.
     * @param fgsTypeCheckCode The FGS type policy check result.
     */
    @GuardedBy("mAm")
    private void logFGSStateChangeLocked(ServiceRecord r, int state, int durationMs,
            @FgsStopReason int fgsStopReason,
            @ForegroundServicePolicyCheckCode int fgsTypeCheckCode,
            int fgsStartApi, // from ForegroundServiceStateChanged.FgsStartApi
            boolean fgsRestrictionRecalculated
    ) {
        if (!ActivityManagerUtils.shouldSamplePackageForAtom(
                r.packageName, mAm.mConstants.mFgsAtomSampleRate)) {
            return;
        }
        boolean allowWhileInUsePermissionInFgs;
        @PowerExemptionManager.ReasonCode int fgsStartReasonCode;
        if (state == FOREGROUND_SERVICE_STATE_CHANGED__STATE__ENTER
                || state == FOREGROUND_SERVICE_STATE_CHANGED__STATE__EXIT
                || state == FOREGROUND_SERVICE_STATE_CHANGED__STATE__TIMED_OUT) {
            allowWhileInUsePermissionInFgs = r.mAllowWhileInUsePermissionInFgsAtEntering;
            fgsStartReasonCode = r.mAllowStartForegroundAtEntering;
        } else {
            // TODO: Also log "forStart"
            allowWhileInUsePermissionInFgs = r.isFgsAllowedWiu_forCapabilities();
            fgsStartReasonCode = r.getFgsAllowStart();
        }
        final int callerTargetSdkVersion = r.mRecentCallerApplicationInfo != null
                ? r.mRecentCallerApplicationInfo.targetSdkVersion : 0;

        int notificationPermissionState =
                FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_UNKNOWN;
        if (state == FOREGROUND_SERVICE_STATE_CHANGED__STATE__ENTER) {
            notificationPermissionState = getNotificationPermissionState(r);
        }

        // TODO(short-service): Log the UID capabilities (for BFSL) too, and also the procstate?
        FrameworkStatsLog.write(FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED,
                getServiceUid(r),
                r.shortInstanceName,
                state,
                allowWhileInUsePermissionInFgs,
                fgsStartReasonCode,
                r.appInfo.targetSdkVersion,
                r.mRecentCallingUid,
                callerTargetSdkVersion,
                r.mInfoTempFgsAllowListReason != null
                        ? r.mInfoTempFgsAllowListReason.mCallingUid : INVALID_UID,
                r.mFgsNotificationWasDeferred,
                r.mFgsNotificationShown,
                durationMs,
                r.mStartForegroundCount,
                0, // Short instance name -- no longer logging it.
                r.mFgsHasNotificationPermission,
                r.getForegroundServiceType(),
                fgsTypeCheckCode,
                r.mIsFgsDelegate,
                r.mFgsDelegation != null ? r.mFgsDelegation.mOptions.mClientUid : INVALID_UID,
                r.mFgsDelegation != null ? r.mFgsDelegation.mOptions.mDelegationService
                        : ForegroundServiceDelegationOptions.DELEGATION_SERVICE_DEFAULT,
                0 /* api_sate */,
                null /* api_type */,
                null /* api_timestamp */,
                mAm.getUidStateLocked(getServiceUid(r)),
                mAm.getUidProcessCapabilityLocked(getServiceUid(r)),
                mAm.getUidStateLocked(r.mRecentCallingUid),
                mAm.getUidProcessCapabilityLocked(r.mRecentCallingUid),
                0,
                0,
                r.mAllowWiu_noBinding,
                r.mAllowWiu_inBindService,
                r.mAllowWiu_byBindings,
                r.mAllowStart_noBinding,
                r.mAllowStart_inBindService,
                r.mAllowStart_byBindings,
                fgsStartApi,
                fgsRestrictionRecalculated,
                notificationPermissionState);

        int event = 0;
        if (state == FOREGROUND_SERVICE_STATE_CHANGED__STATE__ENTER) {
            event = EventLogTags.AM_FOREGROUND_SERVICE_START;
        } else if (state == FOREGROUND_SERVICE_STATE_CHANGED__STATE__EXIT) {
            event = EventLogTags.AM_FOREGROUND_SERVICE_STOP;
        } else if (state == FOREGROUND_SERVICE_STATE_CHANGED__STATE__DENIED) {
            event = EventLogTags.AM_FOREGROUND_SERVICE_DENIED;
        } else if (state == FOREGROUND_SERVICE_STATE_CHANGED__STATE__TIMED_OUT) {
            event = EventLogTags.AM_FOREGROUND_SERVICE_TIMED_OUT;
        } else {
            // Unknown event.
            return;
        }
        EventLog.writeEvent(event,
                r.userId,
                r.shortInstanceName,
                allowWhileInUsePermissionInFgs ? 1 : 0,
                reasonCodeToString(fgsStartReasonCode),
                r.appInfo.targetSdkVersion,
                callerTargetSdkVersion,
                r.mFgsNotificationWasDeferred ? 1 : 0,
                r.mFgsNotificationShown ? 1 : 0,
                durationMs,
                r.mStartForegroundCount,
                fgsStopReasonToString(fgsStopReason),
                r.getForegroundServiceType());
    }

    /**
     * Returns the state of the {@link android.Manifest.permission#POST_NOTIFICATIONS} permission
     * for the application associated with
     * the given ServiceRecord.
     *
     * @param r The ServiceRecord to check the notification permission state for.
     * @return An integer representing the notification permission state, one of
     * {@link
     * FrameworkStatsLog#FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_NOT_DECLARED},
     * {@link
     * FrameworkStatsLog#FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_AND_GRANTED},
     * or
     * {@link
     * FrameworkStatsLog#FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_BUT_DENIED}.
     */
    @VisibleForTesting
    @GuardedBy("mAm")
    int getNotificationPermissionState(ServiceRecord r) {
        final boolean hasDeclared = hasDeclaredNotificationPermission(r);

        if (!hasDeclared) {
            return FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_NOT_DECLARED;
        }
        final boolean isNotificationPermissionGranted = mAm.mContext.checkPermission(
                Manifest.permission.POST_NOTIFICATIONS, r.getHostProcess().getPid(), r.appInfo.uid)
                == PERMISSION_GRANTED;
        if (isNotificationPermissionGranted) {
            return FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_AND_GRANTED;
        } else {
            return FOREGROUND_SERVICE_STATE_CHANGED__FGS_NOTIFICATION_PERMISSION_STATE__FGS_NOTIFICATION_PERMISSION_DECLARED_BUT_DENIED;
        }
    }

    /**
     * Checks if the application associated with the given ServiceRecord has declared the
     * {@link android.Manifest.permission#POST_NOTIFICATIONS} permission in its manifest and the
     * result is cached.
     *
     * @param r The ServiceRecord of the service.
     * @return true if the application has declared the
     * {@link android.Manifest.permission#POST_NOTIFICATIONS} permission, false otherwise.
     */
    @GuardedBy("mAm")
    private boolean hasDeclaredNotificationPermission(ServiceRecord r) {
        synchronized (mNotificationPermCache) {
            final int index = mNotificationPermCache.indexOfKey(r.appInfo.uid);
            if (index >= 0) {
                return mNotificationPermCache.valueAt(index);
            }
        }

        boolean hasDeclaredNotificationPermission = false;
        final PackageInfo packageInfo = mAm.getPackageManagerInternal().getPackageInfo(
                r.packageName, GET_PERMISSIONS, r.appInfo.uid, r.userId);
        if (packageInfo != null && packageInfo.requestedPermissions != null) {
            String[] requestedPermissions = packageInfo.requestedPermissions;
            for (String permission : requestedPermissions) {
                if (Manifest.permission.POST_NOTIFICATIONS.equals(permission)) {
                    hasDeclaredNotificationPermission = true;
                    break;
                }
            }
        }
        synchronized (mNotificationPermCache) {
            mNotificationPermCache.put(r.appInfo.uid, hasDeclaredNotificationPermission);
        }
        return hasDeclaredNotificationPermission;
    }

    @GuardedBy("mAm")
    private void updateNumForegroundServicesLocked() {
        sNumForegroundServices.set(mAm.mProcessList.getNumForegroundServices());
    }

    @GuardedBy("mAm")
    boolean canAllowWhileInUsePermissionInFgsLocked(int callingPid, int callingUid,
            String callingPackage) {
        return shouldAllowFgsWhileInUsePermissionLocked(callingPackage, callingPid, callingUid,
                /* targetProcess */ null,
                BackgroundStartPrivileges.NONE)
                != REASON_DENIED;
    }

    @GuardedBy("mAm")
    boolean canAllowWhileInUsePermissionInFgsLocked(int callingPid, int callingUid,
            String callingPackage, @Nullable ProcessRecord targetProcess,
            @NonNull BackgroundStartPrivileges backgroundStartPrivileges) {
        return shouldAllowFgsWhileInUsePermissionLocked(callingPackage, callingPid, callingUid,
                targetProcess, backgroundStartPrivileges) != REASON_DENIED;
    }

    private static String fgsStopReasonToString(@FgsStopReason int stopReason) {
        switch (stopReason) {
            case FGS_STOP_REASON_STOP_SERVICE:
                return "STOP_SERVICE";
            case FGS_STOP_REASON_STOP_FOREGROUND:
                return "STOP_FOREGROUND";
            default:
                return "UNKNOWN";
        }
    }

    /**
     * Start a foreground service delegate. The delegate is not an actual service component, it is
     * merely a delegate that promotes the client process into foreground service process state.
     *
     * @param options an ForegroundServiceDelegationOptions object.
     * @param connection callback if the delegate is started successfully.
     * @return true if delegate is started, false otherwise.
     * @throw SecurityException if PackageManaager can not resolve
     *        {@link ForegroundServiceDelegationOptions#mClientPackageName} or the resolved
     *        package's UID is not same as {@link ForegroundServiceDelegationOptions#mClientUid}
     */
    @GuardedBy("mAm")
    boolean startForegroundServiceDelegateLocked(
            @NonNull ForegroundServiceDelegationOptions options,
            @Nullable ServiceConnection connection) {
        Slog.v(TAG, "startForegroundServiceDelegateLocked " + options.getDescription());
        final ComponentName cn = options.getComponentName();
        for (int i = mFgsDelegations.size() - 1; i >= 0; i--) {
            ForegroundServiceDelegation delegation = mFgsDelegations.keyAt(i);
            if (delegation.mOptions.isSameDelegate(options)) {
                Slog.e(TAG, "startForegroundServiceDelegate " + options.getDescription()
                        + " already exists, multiple connections are not allowed");
                return false;
            }
        }
        final int callingPid = options.mClientPid;
        final int callingUid = options.mClientUid;
        final int userId = UserHandle.getUserId(callingUid);
        final String callingPackage = options.mClientPackageName;

        if (!canStartForegroundServiceLocked(callingPid, callingUid, callingPackage)) {
            Slog.d(TAG, "startForegroundServiceDelegateLocked aborted,"
                    + " app is in the background");
            return false;
        }

        IApplicationThread caller = options.mClientAppThread;
        ProcessRecord callerApp;
        if (caller != null) {
            callerApp = mAm.getRecordForAppLOSP(caller);
        } else {
            synchronized (mAm.mPidsSelfLocked) {
                callerApp = mAm.mPidsSelfLocked.get(callingPid);
                if (callerApp != null) {
                    caller = callerApp.getThread();
                }
            }
        }
        if (callerApp == null) {
            throw new SecurityException(
                    "Unable to find app for caller " + caller
                            + " (pid=" + callingPid
                            + ") when startForegroundServiceDelegateLocked " + cn);
        }

        Intent intent = new Intent();
        intent.setComponent(cn);
        ServiceLookupResult res = retrieveServiceLocked(intent, null /*instanceName */,
                false /* isSdkSandboxService */, INVALID_UID /* sdkSandboxClientAppUid */,
                null /* sdkSandboxClientAppPackage */, null /* resolvedType */, callingPackage,
                callingPid, callingUid, userId, true /* createIfNeeded */,
                false /* callingFromFg */, false /* isBindExternal */, false /* allowInstant */ ,
                options, false /* inSharedIsolatedProcess */,
                false /*inPrivateSharedIsolatedProcess*/);
        if (res == null || res.record == null) {
            Slog.d(TAG,
                    "startForegroundServiceDelegateLocked retrieveServiceLocked returns null");
            return false;
        }

        final ServiceRecord r = res.record;
        r.setProcess(callerApp, caller, callingPid, null);
        r.mIsFgsDelegate = true;
        final ForegroundServiceDelegation delegation =
                new ForegroundServiceDelegation(options, connection);
        r.mFgsDelegation = delegation;
        mFgsDelegations.put(delegation, r);
        mAm.mProcessStateController.setIsForegroundService(r, true);
        r.mFgsEnterTime = SystemClock.uptimeMillis();
        mAm.mProcessStateController.setForegroundServiceType(r, options.mForegroundServiceTypes);
        r.updateOomAdjSeq();
        setFgsRestrictionLocked(callingPackage, callingPid, callingUid, intent, r,
                BackgroundStartPrivileges.NONE,  false /* isBindService */);
        final ProcessServiceRecord psr = callerApp.mServices;
        final boolean newService = psr.startService(r);
        // updateOomAdj.
        updateServiceForegroundLocked(psr, /* oomAdj= */ true);

        synchronized (mAm.mProcessStats.mLock) {
            final ServiceState stracker = r.getTracker();
            if (stracker != null) {
                stracker.setForeground(true,
                        mAm.mProcessStats.getMemFactorLocked(),
                        SystemClock.uptimeMillis());
            }
        }

        mAm.mBatteryStatsService.noteServiceStartRunning(callingUid, callingPackage,
                cn.getClassName());
        mAm.mAppOpsService.startOperation(AppOpsManager.getToken(mAm.mAppOpsService),
                AppOpsManager.OP_START_FOREGROUND, getServiceUid(r), r.packageName, null,
                true, false, null, false,
                AppOpsManager.ATTRIBUTION_FLAGS_NONE, AppOpsManager.ATTRIBUTION_CHAIN_ID_NONE);
        registerAppOpCallbackLocked(r);
        synchronized (mFGSLogger) {
            mFGSLogger.logForegroundServiceStart(getServiceUid(r), 0, r);
        }
        logFGSStateChangeLocked(r,
                FrameworkStatsLog.FOREGROUND_SERVICE_STATE_CHANGED__STATE__ENTER,
                0, FGS_STOP_REASON_UNKNOWN, FGS_TYPE_POLICY_CHECK_UNKNOWN,
                FOREGROUND_SERVICE_STATE_CHANGED__FGS_START_API__FGSSTARTAPI_DELEGATE,
                false /* fgsRestrictionRecalculated */
        );
        // Notify the caller.
        if (connection != null) {
            mAm.mHandler.post(() -> {
                connection.onServiceConnected(cn, delegation.mBinder);
            });
        }
        signalForegroundServiceObserversLocked(r);
        if (r.foregroundId != 0 && r.foregroundNoti != null) {
            r.foregroundNoti.flags |= Notification.FLAG_FOREGROUND_SERVICE;
            r.postNotification(true);
        }
        return true;
    }

    /**
     * Stop the foreground service delegate. This removes the process out of foreground service
     * process state.
     *
     * @param options an ForegroundServiceDelegationOptions object.
     */
    @GuardedBy("mAm")
    void stopForegroundServiceDelegateLocked(@NonNull ForegroundServiceDelegationOptions options) {
        final int callingUid = mAm.mInjector.getCallingUid();
        final int callingPid = mAm.mInjector.getCallingPid();
        ServiceRecord r = null;
        for (int i = mFgsDelegations.size() - 1; i >= 0; i--) {
            if (mFgsDelegations.keyAt(i).mOptions.isSameDelegate(options)) {
                Slog.d(TAG, "stopForegroundServiceDelegateLocked " + options.getDescription());
                r = mFgsDelegations.valueAt(i);
                break;
            }
        }
        if (r != null) {
            r.updateOomAdjSeq();
            bringDownServiceLocked(r, false, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                    callingUid, callingPid);
        } else {
            Slog.e(TAG, "stopForegroundServiceDelegateLocked delegate does not exist "
                    + options.getDescription());
        }
    }

    /**
     * Stop the foreground service delegate by its ServiceConnection.
     * This removes the process out of foreground service process state.
     *
     * @param connection an ServiceConnection object.
     */
    @GuardedBy("mAm")
    void stopForegroundServiceDelegateLocked(@NonNull ServiceConnection connection) {
        final int callingUid = mAm.mInjector.getCallingUid();
        final int callingPid = mAm.mInjector.getCallingPid();
        ServiceRecord r = null;
        for (int i = mFgsDelegations.size() - 1; i >= 0; i--) {
            final ForegroundServiceDelegation d = mFgsDelegations.keyAt(i);
            if (d.mConnection == connection) {
                Slog.d(TAG, "stopForegroundServiceDelegateLocked "
                        + d.mOptions.getDescription());
                r = mFgsDelegations.valueAt(i);
                break;
            }
        }
        if (r != null) {
            r.updateOomAdjSeq();
            bringDownServiceLocked(r, false, SERVICE_BIND_OOMADJ_POLICY_LEGACY,
                    callingUid, callingPid);
        } else {
            Slog.e(TAG, "stopForegroundServiceDelegateLocked delegate does not exist");
        }
    }
    /**
     * Handles notifications from MediaSessionService about active media service.
     * This method evaluates the provided information and transitions corresponding service to
     * foreground state.
     *
     * @param packageName The package name of the app running the service.
     * @param userId The user ID associated with the service.
     * @param notificationId The ID of the media notification associated with the service.
     */
    @GuardedBy("mAm")
    void notifyActiveMediaForegroundServiceLocked(@NonNull String packageName,
            @UserIdInt int userId, int notificationId) {
        final ServiceMap smap = mServiceMap.get(userId);
        if (smap == null) {
            return;
        }
        final int serviceSize = smap.mServicesByInstanceName.size();
        for (int i = 0; i < serviceSize; i++) {
            final ServiceRecord sr = smap.mServicesByInstanceName.valueAt(i);
            if (sr.appInfo.packageName.equals(packageName) && !sr.isForeground()) {
                // foregroundServiceType is cleared when media session is user-disengaged
                // and calls notifyInactiveMediaForegroundService->setServiceForegroundInnerLocked.
                if (sr.getForegroundServiceType()
                        == ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE
                        && sr.foregroundId == notificationId) {
                    // check if service is explicitly requested by app to not be in foreground.
                    if (sr.systemRequestedFgToBg && CompatChanges.isChangeEnabled(
                            MEDIA_FGS_STATE_TRANSITION, getServiceUid(sr))) {
                        if (DEBUG_FOREGROUND_SERVICE) {
                            Slog.d(TAG,
                                    "System initiated service transition to foreground "
                                            + "for package "
                                            + packageName);
                        }
                        try {
                            setServiceForegroundInnerLocked(sr, sr.foregroundId,
                                    sr.foregroundNoti, /* flags */ 0,
                                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                                    /* callingUidStart */ 0, /* callingPidStart */ 0,
                                    /* systemRequestedTransition */ true);
                        } catch (Exception e) {
                            Slog.w(TAG,
                                    "Exception in system initiated foreground service transition "
                                            + "for package " + packageName
                                            + ":" + e.toString());
                        }
                    } else {
                        if (DEBUG_FOREGROUND_SERVICE) {
                            Slog.d(TAG,
                                    "Ignoring system initiated foreground service transition for "
                                            + "package "
                                            + packageName);
                        }
                    }
                }
            }
        }
    }

    /**
     * Handles notifications from MediaSessionService about inactive media foreground services.
     * This method evaluates the provided information and determines whether to stop the
     * corresponding foreground service.
     *
     * @param packageName The package name of the app running the foreground service.
     * @param userId The user ID associated with the foreground service.
     * @param notificationId The ID of the media notification associated with the foreground
     *                      service.
     */
    @GuardedBy("mAm")
    void notifyInactiveMediaForegroundServiceLocked(@NonNull String packageName,
            @UserIdInt int userId, int notificationId) {
        final ServiceMap smap = mServiceMap.get(userId);
        if (smap == null) {
            return;
        }
        final int serviceSize = smap.mServicesByInstanceName.size();
        for (int i = 0; i < serviceSize; i++) {
            final ServiceRecord sr = smap.mServicesByInstanceName.valueAt(i);
            if (sr.appInfo.packageName.equals(packageName) && sr.isForeground()) {
                if (sr.getForegroundServiceType()
                        == ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                        && sr.foregroundId == notificationId) {
                    if (CompatChanges.isChangeEnabled(MEDIA_FGS_STATE_TRANSITION,
                            getServiceUid(sr))) {
                        if (DEBUG_FOREGROUND_SERVICE) {
                            Slog.d(TAG,
                                    "System initiated transition of foreground service"
                                            + "(type:media) to"
                                            + " bg "
                                            + "for package "
                                            + packageName);
                        }
                        try {
                            setServiceForegroundInnerLocked(sr, /* id */ 0,
                                    /* notification */ null, /* flags */ 0,
                                    /* foregroundServiceType */ 0, /* callingUidStart */ 0,
                                    /* callingPidStart */ 0, /* systemRequestedTransition */ true);
                        } catch (Exception e) {
                            Slog.wtf(TAG,
                                    "Exception in system initiated background service transition "
                                            + "for package " + packageName
                                            + ":" + e.toString());
                        }
                    } else {
                        if (DEBUG_FOREGROUND_SERVICE) {
                            Slog.d(TAG, "Ignoring system initiated transition of foreground"
                                    + " service(type:media)to bg for package " + packageName);
                        }
                    }
                }
            }
        }
    }


    private static void getClientPackages(ServiceRecord sr, ArraySet<String> output) {
        var connections = sr.getConnections();
        for (int conni = connections.size() - 1; conni >= 0; conni--) {
            var connl = connections.valueAt(conni);
            for (int i = 0, size = connl.size(); i < size; i++) {
                var conn = connl.get(i);
                if (conn.binding.client != null) {
                    output.add(conn.binding.client.info.packageName);
                }
            }
        }
    }

    /**
     * Return all client package names of a service.
     */
    @GuardedBy("mAm")
    ArraySet<String> getClientPackagesLocked(@NonNull String servicePackageName) {
        var results = new ArraySet<String>();
        int[] users = mAm.mUserController.getUsers();
        for (int ui = 0; ui < users.length; ui++) {
            ArrayMap<ComponentName, ServiceRecord> alls = getServicesLocked(users[ui]);
            for (int i = 0, size = alls.size(); i < size; i++) {
                ServiceRecord sr = alls.valueAt(i);
                if (sr.name.getPackageName().equals(servicePackageName)) {
                    getClientPackages(sr, results);
                }
            }
        }
        return results;
    }

    @GuardedBy("mAm")
    private boolean isDeviceProvisioningPackageLocked(String packageName) {
        if (mCachedDeviceProvisioningPackage == null) {
            mCachedDeviceProvisioningPackage = mAm.mContext.getResources().getString(
                    com.android.internal.R.string.config_deviceProvisioningPackage);
        }
        return mCachedDeviceProvisioningPackage != null
                && mCachedDeviceProvisioningPackage.equals(packageName);
    }

    private static int getBindFlags32(@Context.BindServiceFlagsLongBits long flags) {
        return (int) flags;
    }

    private static int getBindFlags32To64(@Context.BindServiceFlagsLongBits long flags) {
        return (int) (flags >>> 32);
    }
}
