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

package com.android.server.wm;

import static android.app.ActivityTaskManager.INVALID_TASK_ID;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_DREAM;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_HOME;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_RECENTS;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.ROTATION_UNDEFINED;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.app.WindowConfiguration.WINDOWING_MODE_UNDEFINED;
import static android.companion.virtualdevice.flags.Flags.supportSingleAppMirroring;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSET;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;
import static android.content.res.Configuration.ORIENTATION_PORTRAIT;
import static android.content.res.Configuration.ORIENTATION_UNDEFINED;
import static android.os.Build.VERSION_CODES.N;
import static android.os.InputConstants.DEFAULT_DISPATCHING_TIMEOUT_MILLIS;
import static android.os.Trace.TRACE_TAG_WINDOW_MANAGER;
import static android.os.UserHandle.USER_NULL;
import static android.util.DisplayMetrics.DENSITY_DEFAULT;
import static android.util.RotationUtils.deltaRotation;
import static android.util.TypedValue.COMPLEX_UNIT_DIP;
import static android.util.TypedValue.COMPLEX_UNIT_MASK;
import static android.util.TypedValue.COMPLEX_UNIT_SHIFT;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.Display.FLAG_ALLOWS_CONTENT_MODE_SWITCH;
import static android.view.Display.FLAG_CAN_SHOW_WITH_INSECURE_KEYGUARD;
import static android.view.Display.FLAG_PRIVATE;
import static android.view.Display.FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS;
import static android.view.Display.INVALID_DISPLAY;
import static android.view.Display.STATE_UNKNOWN;
import static android.view.Display.isSuspendedState;
import static android.view.InsetsSource.ID_IME;
import static android.view.Surface.ROTATION_0;
import static android.view.Surface.ROTATION_270;
import static android.view.Surface.ROTATION_90;
import static android.view.View.GONE;
import static android.view.WindowInsets.Type.displayCutout;
import static android.view.WindowInsets.Type.ime;
import static android.view.WindowInsets.Type.navigationBars;
import static android.view.WindowInsets.Type.systemBars;
import static android.view.WindowInsets.Type.systemGestures;
import static android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE;
import static android.view.WindowManager.DISPLAY_IME_POLICY_FALLBACK_DISPLAY;
import static android.view.WindowManager.DISPLAY_IME_POLICY_LOCAL;
import static android.view.WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW;
import static android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
import static android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
import static android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
import static android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
import static android.view.WindowManager.LayoutParams.INVALID_WINDOW_TYPE;
import static android.view.WindowManager.LayoutParams.LAST_APPLICATION_WINDOW;
import static android.view.WindowManager.LayoutParams.PRIVATE_FLAG_UNRESTRICTED_GESTURE_EXCLUSION;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_STARTING;
import static android.view.WindowManager.LayoutParams.TYPE_BASE_APPLICATION;
import static android.view.WindowManager.LayoutParams.TYPE_BOOT_PROGRESS;
import static android.view.WindowManager.LayoutParams.TYPE_INPUT_METHOD;
import static android.view.WindowManager.LayoutParams.TYPE_INPUT_METHOD_DIALOG;
import static android.view.WindowManager.LayoutParams.TYPE_NAVIGATION_BAR;
import static android.view.WindowManager.LayoutParams.TYPE_NOTIFICATION_SHADE;
import static android.view.WindowManager.LayoutParams.TYPE_POINTER;
import static android.view.WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG;
import static android.view.WindowManager.LayoutParams.TYPE_SYSTEM_ERROR;
import static android.view.WindowManager.LayoutParams.TYPE_TOAST;
import static android.view.WindowManager.LayoutParams.TYPE_WALLPAPER;
import static android.view.WindowManager.REMOVE_CONTENT_MODE_DESTROY;
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_FLAG_KEYGUARD_OCCLUDING;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.view.WindowManager.TRANSIT_TO_FRONT;
import static android.view.WindowManager.TRANSIT_WAKE;
import static android.view.WindowManagerPolicyConstants.TYPE_LAYER_MULTIPLIER;
import static android.view.WindowManagerPolicyConstants.TYPE_LAYER_OFFSET;
import static android.view.inputmethod.ImeTracker.DEBUG_IME_VISIBILITY;
import static android.window.DisplayAreaOrganizer.FEATURE_ROOT;

import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_BOOT;
import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_CONTENT_RECORDING;
import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_FOCUS;
import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_FOCUS_LIGHT;
import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_IME;
import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_KEEP_SCREEN_ON;
import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_ORIENTATION;
import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_SCREEN_ON;
import static com.android.internal.protolog.WmProtoLogGroups.WM_DEBUG_SLEEP_TOKEN;
import static com.android.internal.protolog.WmProtoLogGroups.WM_SHOW_TRANSACTIONS;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.APP_TRANSITION;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.CURRENT_FOCUS_IDENTIFIER;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.DISPLAY_FRAMES;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.DISPLAY_INFO;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.DISPLAY_POLICY;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.DISPLAY_READY;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.DISPLAY_ROTATION;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.DPI;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.ENGAGEMENT_MODE;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.FOCUSED_APP;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.FOCUSED_ROOT_TASK_ID;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.ID;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.IME_POLICY;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.INPUT_METHOD_CONTROL_TARGET_IDENTIFIER;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.INPUT_METHOD_INPUT_TARGET_IDENTIFIER;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.INPUT_METHOD_LAYERING_TARGET_IDENTIFIER;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.INSETS_STATE_CONTROLLER;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.IS_SLEEPING;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.KEEP_CLEAR_AREAS;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.MIN_SIZE_OF_RESIZEABLE_TASK_DP;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.REMOTE_INSETS_CONTROL_TARGET;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.RESUMED_ACTIVITY;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.ROOT_DISPLAY_AREA;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.DisplayContentProto.SLEEP_TOKENS;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.IdentifierProto.HASH_CODE;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.IdentifierProto.TITLE;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.IdentifierProto.USER_ID;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.RemoteInsetsControlTargetProto.ANIMATING_TYPES;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.RemoteInsetsControlTargetProto.IDENTIFIER;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.RemoteInsetsControlTargetProto.REQUESTED_VISIBLE_TYPES;
import static com.android.internal.tracing.winscope.protos.Windowmanagerservice.WindowContainerChildProto.DISPLAY_CONTENT;
import static com.android.internal.util.LatencyTracker.ACTION_ROTATE_SCREEN;
import static com.android.server.policy.WindowManagerPolicy.FINISH_LAYOUT_REDO_ANIM;
import static com.android.server.policy.WindowManagerPolicy.FINISH_LAYOUT_REDO_LAYOUT;
import static com.android.server.policy.WindowManagerPolicy.FINISH_LAYOUT_REDO_WALLPAPER;
import static com.android.server.wm.ActivityRecord.State.RESUMED;
import static com.android.server.wm.ActivityTaskManagerService.POWER_MODE_REASON_CHANGE_DISPLAY;
import static com.android.server.wm.EventLogTags.IMF_REMOVE_IME_SCREENSHOT;
import static com.android.server.wm.EventLogTags.IMF_SHOW_IME_SCREENSHOT;
import static com.android.server.wm.EventLogTags.IMF_UPDATE_IME_PARENT;
import static com.android.server.wm.SurfaceAnimator.ANIMATION_TYPE_WINDOW_ANIMATION;
import static com.android.server.wm.WindowManagerDebugConfig.DEBUG_DISPLAY;
import static com.android.server.wm.WindowManagerDebugConfig.DEBUG_INPUT_METHOD;
import static com.android.server.wm.WindowManagerDebugConfig.DEBUG_LAYOUT;
import static com.android.server.wm.WindowManagerDebugConfig.DEBUG_LAYOUT_REPEATS;
import static com.android.server.wm.WindowManagerDebugConfig.DEBUG_SCREENSHOT;
import static com.android.server.wm.WindowManagerDebugConfig.SHOW_STACK_CRAWLS;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WITH_CLASS_NAME;
import static com.android.server.wm.WindowManagerDebugConfig.TAG_WM;
import static com.android.server.wm.WindowManagerService.H.REPORT_HARD_KEYBOARD_STATUS_CHANGE;
import static com.android.server.wm.WindowManagerService.H.WINDOW_HIDE_TIMEOUT;
import static com.android.server.wm.WindowManagerService.UPDATE_FOCUS_PLACING_SURFACES;
import static com.android.server.wm.WindowManagerService.UPDATE_FOCUS_WILL_ASSIGN_LAYERS;
import static com.android.server.wm.WindowManagerService.UPDATE_FOCUS_WILL_PLACE_SURFACES;
import static com.android.server.wm.WindowState.EXCLUSION_LEFT;
import static com.android.server.wm.WindowState.EXCLUSION_RIGHT;
import static com.android.server.wm.WindowStateAnimator.READY_TO_SHOW;
import static com.android.server.wm.utils.DisplayInfoOverrides.WM_OVERRIDE_FIELDS;
import static com.android.server.wm.utils.DisplayInfoOverrides.copyDisplayInfoFields;
import static com.android.server.wm.utils.RegionUtils.forEachRectReverse;
import static com.android.server.wm.utils.RegionUtils.rectListToRegion;

import android.annotation.CallSuper;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.WindowConfiguration;
import android.content.ComponentCallbacks;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ActivityInfo.ScreenOrientation;
import android.content.res.CompatibilityInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.ColorSpace;
import android.graphics.Insets;
import android.graphics.Matrix;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Region;
import android.graphics.Region.Op;
import android.hardware.HardwareBuffer;
import android.hardware.devicestate.DeviceState;
import android.hardware.display.DisplayManagerInternal;
import android.hardware.display.VirtualDisplayConfig;
import android.hardware.input.InputManager;
import android.metrics.LogMaker;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.HandlerExecutor;
import android.os.IBinder;
import android.os.InputConfig;
import android.os.Message;
import android.os.PowerManager;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.Trace;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.WorkSource;
import android.provider.Settings;
import android.tracing.changelogging.TrackedField;
import android.tracing.changelogging.TrackedType;
import android.util.ArraySet;
import android.util.DisplayMetrics;
import android.util.DisplayUtils;
import android.util.EventLog;
import android.util.IntArray;
import android.util.Pair;
import android.util.RotationUtils;
import android.util.Size;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.util.TypedValue;
import android.util.proto.ProtoOutputStream;
import android.view.ContentRecordingSession;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.DisplayInfo;
import android.view.DisplayShape;
import android.view.Gravity;
import android.view.IDecorViewGestureListener;
import android.view.IDisplayWindowInsetsController;
import android.view.ISystemGestureExclusionListener;
import android.view.IWindow;
import android.view.IWindowId;
import android.view.InputApplicationHandle;
import android.view.InputChannel;
import android.view.InputDevice;
import android.view.InputWindowHandle;
import android.view.InsetsSource;
import android.view.InsetsState;
import android.view.MagnificationSpec;
import android.view.PrivacyIndicatorBounds;
import android.view.RoundedCorners;
import android.view.Surface;
import android.view.Surface.Rotation;
import android.view.SurfaceControl;
import android.view.SurfaceControl.Transaction;
import android.view.WindowInsets;
import android.view.WindowInsets.Type.InsetsType;
import android.view.WindowManager;
import android.view.WindowManager.DisplayImePolicy;
import android.view.WindowManager.EngagementModeFlags;
import android.view.WindowManagerPolicyConstants;
import android.view.WindowManagerPolicyConstants.PointerEventListener;
import android.view.inputmethod.ImeTracker;
import android.window.DesktopExperienceFlags;
import android.window.DisplayAreaInfo;
import android.window.DisplayWindowPolicyController;
import android.window.IDisplayAreaOrganizer;
import android.window.ScreenCaptureInternal;
import android.window.ScreenCaptureInternal.LayerCaptureArgs;
import android.window.SystemPerformanceHinter;
import android.window.TransitionRequestInfo;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.logging.MetricsLogger;
import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.internal.os.IResultReceiver;
import com.android.internal.policy.TransitionAnimation;
import com.android.internal.protolog.ProtoLog;
import com.android.internal.util.ToBooleanFunction;
import com.android.internal.util.function.pooled.PooledLambda;
import com.android.internal.util.function.pooled.PooledPredicate;
import com.android.server.inputmethod.InputMethodManagerInternal;
import com.android.server.policy.WindowManagerPolicy;
import com.android.server.wm.utils.RegionUtils;
import com.android.server.wm.utils.RotationCache;
import com.android.server.wm.utils.WmDisplayCutout;
import com.android.window.flags.Flags;

import java.io.PrintWriter;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Utility class for keeping track of the WindowStates and other pertinent contents of a
 * particular Display.
 */
@TrackedType(entryPointProto = DISPLAY_CONTENT, parentProto = ROOT_DISPLAY_AREA)
class DisplayContent extends RootDisplayArea implements WindowManagerPolicy.DisplayContentInfo {
    private static final String TAG = TAG_WITH_CLASS_NAME ? "DisplayContent" : TAG_WM;

    /** The default scaling mode that scales content automatically. */
    static final int FORCE_SCALING_MODE_AUTO = 0;
    /** For {@link #setForcedScalingMode} to apply flag {@link Display#FLAG_SCALING_DISABLED}. */
    static final int FORCE_SCALING_MODE_DISABLED = 1;

    static final float INVALID_DPI = 0.0f;

    /** Override frame rate to use for the display when client rendering limitations are enabled. */
    private static final float CLIENT_RENDERING_LIMITATION_FRAME_RATE_OVERRIDE = 10;

    private final boolean mVisibleBackgroundUserEnabled =
            UserManager.isVisibleBackgroundFullUsersEnabled();

    /**
     * Default engagement mode: visuals and audio are on.
     */
    @VisibleForTesting
    @EngagementModeFlags
    static final int DEFAULT_ENGAGEMENT_MODE = WindowManager.ENGAGEMENT_MODE_FLAG_VISUALS_ON
            | WindowManager.ENGAGEMENT_MODE_FLAG_AUDIO_ON;

    /**
     * Current user engagement mode state for this display.
     * Bitmask of flags (e.g. VISUALS_ON, AUDIO_ON).
     */
    @EngagementModeFlags
    @TrackedField(proto = ENGAGEMENT_MODE)
    private int mEngagementMode = DEFAULT_ENGAGEMENT_MODE;

    @IntDef(prefix = { "FORCE_SCALING_MODE_" }, value = {
            FORCE_SCALING_MODE_AUTO,
            FORCE_SCALING_MODE_DISABLED
    })
    @Retention(RetentionPolicy.SOURCE)
    @interface ForceScalingMode {}

    private static final InsetsState.OnTraverseCallbacks COPY_SOURCE_VISIBILITY =
            new InsetsState.OnTraverseCallbacks() {
                public void onIdMatch(InsetsSource source1, InsetsSource source2) {
                    source1.setVisible(source2.isVisible());
                }
            };

    // The tag for the token to put root tasks on the displays to sleep.
    static final String DISPLAY_OFF_SLEEP_TOKEN_TAG = "Display-off";

    final ActivityTaskManagerService mAtmService;

    /**
     * Whether system decorations have been started for this display.
     * For the default display, decorations and home are started directly via
     * systemReady() during boot.
     */
    boolean mSystemDecorationsStarted = false;

    /**
     * Unique logical identifier of this display.
     *
     * @see DisplayInfo#displayId
     */
    @TrackedField(proto = ID)
    final int mDisplayId;

    /**
     * Unique physical identifier of this display. Unlike {@link #mDisplayId} this value can change
     * at runtime if the underlying physical display changes.
     *
     * @see DisplayInfo#uniqueId
     */
    @Nullable
    String mCurrentUniqueDisplayId;

    /**
     * We organize all top-level Surfaces into the following layer.
     * It contains a few Surfaces which are always on top of others, and omitted from
     * Screen-Magnification, for example the strict mode flash or the fullscreen magnification
     * overlay.
     */
    private SurfaceControl mOverlayLayer;

    /**
     * A SurfaceControl that contains pointer-specific visuals, including the cursor icon and
     *  interactive effects. This is managed as a child of {@link #mOverlayLayer}.
     */
    private SurfaceControl mPointerOverlayLayer;

    /**
     * A SurfaceControl that contains input overlays used for cases where we need to receive input
     * over the entire display.
     */
    private SurfaceControl mInputOverlayLayer;

    /**
     * A special input overlay layer that is always created for each display that receives all
     * pointer input on the display.
     */
    private SurfaceControl mPointerEventDispatcherOverlayLayer;

    /** A surfaceControl specifically for accessibility overlays. */
    private SurfaceControl mA11yOverlayLayer;

    /**
     * Delegate for handling all logic around content recording; decides if this DisplayContent is
     * recording, and if so, applies necessary updates to SurfaceFlinger.
     */
    @Nullable
    private ContentRecorder mContentRecorder;

    /**
     * The default per Display minimal size of tasks. Calculated at construction.
     */
    @TrackedField(proto = MIN_SIZE_OF_RESIZEABLE_TASK_DP)
    int mMinSizeOfResizeableTaskDp = -1;

    @VisibleForTesting
    final DisplayAreaPolicy mDisplayAreaPolicy;

    private WindowState mTmpWindow;
    private boolean mTmpInitial;
    private int mMaxUiWidth = 0;

    // TODO(b/400335290): extract the needed methods and remove this field.
    final TransitionAnimation mTransitionAnimation;

    final UnknownAppVisibilityController mUnknownAppVisibilityController;

    private MetricsLogger mMetricsLogger;

    // Mapping from a token IBinder to a WindowToken object on this display.
    private final HashMap<IBinder, WindowToken> mTokenMap = new HashMap();

    // Initial display metrics.
    int mInitialDisplayWidth = 0;
    int mInitialDisplayHeight = 0;
    float mInitialPhysicalXDpi = 0.0f;
    float mInitialPhysicalYDpi = 0.0f;
    // The physical density of the display
    int mInitialDisplayDensity = 0;

    private Point mPhysicalDisplaySize;

    DisplayCutout mInitialDisplayCutout;
    private final RotationCache<DisplayCutout, WmDisplayCutout> mDisplayCutoutCache
            = new RotationCache<>(this::calculateDisplayCutoutForRotationUncached);
    boolean mIgnoreDisplayCutout;

    RoundedCorners mInitialRoundedCorners;
    private final RotationCache<RoundedCorners, RoundedCorners> mRoundedCornerCache =
            new RotationCache<>(this::calculateRoundedCornersForRotationUncached);

    PrivacyIndicatorBounds mCurrentPrivacyIndicatorBounds = new PrivacyIndicatorBounds();
    private final RotationCache<PrivacyIndicatorBounds, PrivacyIndicatorBounds>
            mPrivacyIndicatorBoundsCache = new
            RotationCache<>(this::calculatePrivacyIndicatorBoundsForRotationUncached);

    DisplayShape mInitialDisplayShape;
    private final RotationCache<DisplayShape, DisplayShape> mDisplayShapeCache =
            new RotationCache<>(this::calculateDisplayShapeForRotationUncached);

    /**
     * Overridden display size. Initialized with {@link #mInitialDisplayWidth}
     * and {@link #mInitialDisplayHeight}, but can be set via shell command "adb shell wm size".
     * @see WindowManagerService#setForcedDisplaySize(int, int, int)
     */
    int mBaseDisplayWidth = 0;
    int mBaseDisplayHeight = 0;
    DisplayCutout mBaseDisplayCutout;
    RoundedCorners mBaseRoundedCorners;
    boolean mIsSizeForced = false;

    /**
     * Overridden display size and metrics to activity window bounds. Set via
     * "adb shell wm set-sandbox-display-apis". Default to true, since only disable for debugging.
     * @see WindowManagerService#setSandboxDisplayApis(int, boolean)
     */
    private boolean mSandboxDisplayApis = true;

    /** Whether {@link #setIgnoreOrientationRequest} is called to override the default policy. */
    boolean mHasSetIgnoreOrientationRequest;

    /**
     * Overridden display density for current user. Initialized with {@link #mInitialDisplayDensity}
     * but can be set from Settings or via shell command "adb shell wm density".
     * @see WindowManagerService#setForcedDisplayDensityForUser(int, int, int)
     */
    @TrackedField(proto = DPI)
    int mBaseDisplayDensity = 0;

    /**
     * Ratio between overridden display density for current user and the initial display density,
     * used for updating the base density when resolution change happens to preserve display size.
     */
    float mForcedDisplayDensityRatio = 0.0f;
    boolean mIsDensityForced = false;

    /**
     * Overridden display physical dpi.
     */
    float mBaseDisplayPhysicalXDpi = 0.0f;
    float mBaseDisplayPhysicalYDpi = 0.0f;

    /**
     * Whether to disable display scaling. This can be set via shell command "adb shell wm scaling".
     * @see WindowManagerService#setForcedDisplayScalingMode(int, int)
     */
    boolean mDisplayScalingDisabled;
    final Display mDisplay;
    @TrackedField(proto = DISPLAY_INFO)
    private final DisplayInfo mDisplayInfo = new DisplayInfo();

    /**
     * Contains the last DisplayInfo override that was sent to DisplayManager or null if we haven't
     * set an override yet
     */
    @Nullable
    private DisplayInfo mLastDisplayInfoOverride;

    private final DisplayMetrics mDisplayMetrics = new DisplayMetrics();
    @NonNull
    @TrackedField(proto = DISPLAY_POLICY)
    private final DisplayPolicy mDisplayPolicy;
    @TrackedField(proto = DISPLAY_ROTATION)
    private final DisplayRotation mDisplayRotation;

    @TrackedField(proto = DISPLAY_FRAMES)
    DisplayFrames mDisplayFrames;
    final DeferredDisplayUpdater mDisplayUpdater;

    private boolean mInTouchMode;

    private final RemoteCallbackList<ISystemGestureExclusionListener>
            mSystemGestureExclusionListeners = new RemoteCallbackList<>();
    private final RemoteCallbackList<IDecorViewGestureListener> mDecorViewGestureListener =
            new RemoteCallbackList<>();
    private final Region mSystemGestureExclusion = new Region();
    private boolean mSystemGestureExclusionWasRestricted = false;
    private final Region mSystemGestureExclusionUnrestricted = new Region();
    private int mSystemGestureExclusionLimit;
    private final Rect mSystemGestureFrameLeft = new Rect();
    private final Rect mSystemGestureFrameRight = new Rect();

    @VisibleForTesting
    Set<Rect> mRestrictedKeepClearAreas = new ArraySet<>();
    @VisibleForTesting
    Set<Rect> mUnrestrictedKeepClearAreas = new ArraySet<>();

    /**
     * For default display it contains real metrics, empty for others.
     * @see WindowManagerService#createWatermark()
     */
    final DisplayMetrics mRealDisplayMetrics = new DisplayMetrics();

    /** @see #computeCompatSmallestWidth(boolean, int, int) */
    private final DisplayMetrics mTmpDisplayMetrics = new DisplayMetrics();

    /**
     * Compat metrics computed based on {@link #mDisplayMetrics}.
     * @see #updateDisplayAndOrientation(Configuration)
     */
    private final DisplayMetrics mCompatDisplayMetrics = new DisplayMetrics();

    /**
     * The desired scaling factor for compatible apps. It limits the size of the window to be
     * original size ([320x480] x density). Used to scale window for applications running under
     * legacy compatibility mode.
     */
    float mCompatibleScreenScale;

    /** @see #getCurrentOverrideConfigurationChanges */
    private int mCurrentOverrideConfigurationChanges;

    /**
     * The maximum aspect ratio (longerSide/shorterSide) that is treated as close-to-square. The
     * orientation requests from apps would be ignored if the display is close-to-square.
     */
    @VisibleForTesting
    final float mCloseToSquareMaxAspectRatio;

    /**
     * Keep track of wallpaper visibility to notify changes.
     */
    private boolean mLastWallpaperVisible = false;

    // Accessed directly by all users.
    private boolean mLayoutNeeded;
    int pendingLayoutChanges;

    /**
     * Used to gate application window layout until we have sent the complete configuration.
     * TODO: There are still scenarios where we may be out of sync with the client. Ideally
     *       we want to replace this flag with a mechanism that will confirm the configuration
     *       applied by the client is the one expected by the system server.
     */
    boolean mWaitingForConfig;

    // TODO(multi-display): remove some of the usages.
    boolean isDefaultDisplay;

    /** Save allocating when calculating rects */
    private final Rect mTmpRect = new Rect();
    private final Region mTmpRegion = new Region();

    private final Configuration mTmpConfiguration = new Configuration();

    @NonNull
    final PinnedTaskController mPinnedTaskController;

    private final LinkedList<ActivityRecord> mTmpUpdateAllDrawn = new LinkedList();

    private final ApplySurfaceChangesTransactionState mTmpApplySurfaceChangesTransactionState =
            new ApplySurfaceChangesTransactionState();

    // {@code false} if this display is in the processing of being created.
    private boolean mDisplayReady = false;

    WallpaperController mWallpaperController;

    /**
     * A perf hint session which will boost the refresh rate for the display and change sf duration
     * to handle larger workloads.
     */
    private SystemPerformanceHinter.HighPerfSession mTransitionPrefSession;

    /** A perf hint session which will boost the refresh rate. */
    private SystemPerformanceHinter.HighPerfSession mHighFrameRateSession;

    /**
     * Window that is currently interacting with the user. This window is responsible for receiving
     * key events and pointer events from the user.
     */
    @TrackedField(transform = TrackedField.Transform.IDENTITY_HASH,
            proto = {CURRENT_FOCUS_IDENTIFIER, HASH_CODE})
    WindowState mCurrentFocus = null;

    /**
     * The foreground app of this display. Windows below this app cannot be the focused window. If
     * the user taps on the area outside of the task of the focused app, we will notify AM about the
     * new task the user wants to interact with.
     */
    ActivityRecord mFocusedApp = null;

    /**
     * We only respect the orientation request from apps below this {@link TaskDisplayArea}.
     * It is the last focused {@link TaskDisplayArea} on this display that handles orientation
     * request.
     */
    @Nullable
    private TaskDisplayArea mOrientationRequestingTaskDisplayArea = null;

    /**
     * The launching activity which is using fixed rotation transformation.
     *
     * @see #handleTopActivityLaunchingInDifferentOrientation
     * @see #setFixedRotationLaunchingApp(ActivityRecord, int)
     * @see DisplayRotation#shouldRotateSeamlessly
     */
    private ActivityRecord mFixedRotationLaunchingApp;

    /** The delay to avoid toggling the animation quickly. */
    private static final long FIXED_ROTATION_HIDE_ANIMATION_DEBOUNCE_DELAY_MS = 250;
    private AsyncRotationController mAsyncRotationController;

    final FixedRotationTransitionListener mFixedRotationTransitionListener;

    @VisibleForTesting
    final DeviceStateController mDeviceStateController;
    final DeviceStateController.DeviceStateListener mDeviceStateListener;
    final RemoteDisplayChangeController mRemoteDisplayChangeController;

    /** Windows added since {@link #mCurrentFocus} was set to null. Used for ANR blaming. */
    final ArrayList<WindowState> mWinAddedSinceNullFocus = new ArrayList<>();

    /** Windows removed since {@link #mCurrentFocus} was set to null. Used for ANR blaming. */
    final ArrayList<WindowState> mWinRemovedSinceNullFocus = new ArrayList<>();

    /**
     * Sequence number for the current layout pass.
     */
    int mLayoutSeq = 0;

    private MagnificationSpec mMagnificationSpec;

    private InputMonitor mInputMonitor;

    /** Caches the value whether told display manager that we have content. */
    private boolean mLastHasContent;

    /**
     * Indicates if animations should be disabled on this {@link DisplayContent} ({@code false}
     * by default).
     */
    @GuardedBy("mWmService.mGlobalLock")
    private boolean mAnimationsDisabled = false;

    /** The window of the IME. */
    @Nullable
    private WindowState mImeWindow;

    /**
     * The window the IME is on top of, used to adjust the relative Z-ordering of the IME surface.
     * If {@code null}, the IME will be placed on top of its parent's surface. In the general case
     * this is the same as the {@link #mImeInputTarget}. Otherwise, it may be a window on top of
     * the {@link #mImeInputTarget} that {@link WindowState#canBeImeLayeringTarget}.
     *
     * @see #computeImeLayeringTarget
     * @see WindowState#canBeImeLayeringTarget
     */
    @Nullable
    @TrackedField(transform = TrackedField.Transform.IDENTITY_HASH,
            proto = {INPUT_METHOD_LAYERING_TARGET_IDENTIFIER, HASH_CODE})
    private WindowState mImeLayeringTarget;

    /**
     * The target which receives input from the IME via an
     * {@link android.view.inputmethod.InputConnection}.
     *
     * @see #updateImeInputAndControlTarget
     * @see WindowManagerInternal#updateImeTargetWindow
     * @see #findFocusedWindow()
     */
    @Nullable
    private InputTarget mImeInputTarget;

    /**
     * The target which controls the visibility and animation of the IME window. In the general case
     * this is the window of the {@link #mImeInputTarget}. Otherwise, it may be the
     * {@link #mRemoteInsetsControlTarget} (for split screen mode, multi window mode, bubbles,
     * EmbeddedWindow, or displays with {@link WindowManager#DISPLAY_IME_POLICY_FALLBACK_DISPLAY}).
     *
     * @see #computeImeControlTarget
     */
    @Nullable
    private InsetsControlTarget mImeControlTarget;

    /**
     * The last {@link #mImeInputTarget} processed from {@link #setImeLayeringTarget}. This enables
     * updating the {@link #mImeControlTarget} when the {@link #mImeLayeringTarget} remains the
     * same, and only the {@link #mImeInputTarget} changes. For example, this can happen when the
     * IME is moving to a SurfaceControlViewHost backed EmbeddedWindow.
     */
    @Nullable
    private InputTarget mLastImeInputTarget;

    /**
     * Tracks the windowToken of the IME input target and the corresponding
     * {@link WindowContainerListener} for monitoring changes (e.g. the requested visibility
     * change).
     */
    private @Nullable Pair<IBinder, WindowContainerListener> mImeInputTargetTokenListenerPair;

    /**
     * Container for IME windows, used to keep track of all IME windows and move them in-sync
     * if/when needed.
     */
    @NonNull
    private final ImeContainer mImeContainer = new ImeContainer(mWmService);

    /**
     * The display ID that should be used as a fallback for IME if this display doesn't show it
     * locally.
     */
    private int mImeFallbackDisplayId = INVALID_DISPLAY;

    /**
     * The {@link WindowContainer} whose surface is used to reparent the {@link #mImeContainer}'s
     * surface.
     *
     * <p>Note that only the <b>surface</b> is reparented, the parent <b>window</b> remains
     * unchanged (as placed by the {@link DisplayAreaPolicy}). This allows visually attaching the
     * IME to an activity (i.e. the {@link #mImeLayeringTarget}'s) while maintaining its position
     * in the window hierarchy (above all apps) as required for insets computation (see
     * {@link InsetsStateController#updateAboveInsetsState}).
     *
     * <p>This could be the {@link #mImeLayeringTarget}'s Activity if
     * {@link #shouldImeAttachedToApp} returns {@code true}, or the parent window of the
     * {@link #mImeContainer} otherwise (for split screen mode, multi window mode, bubbles,
      EmbeddedWindow, etc).
     *
     * <p>This will be {@code null} while the {@link #mImeContainer} {@link #isOrganized}, in which
     * case the organizer should handle the surface placement, or transiently while
     * {@link #canComputeImeParent} returns {@code false}, in which case it won't be updated until
     * the next value is computed.
     *
     * @see #updateImeParent
     */
    @Nullable
    private WindowContainer<?> mImeParent;

    private final PointerEventDispatcher mPointerEventDispatcher;

    @TrackedField(proto = INSETS_STATE_CONTROLLER)
    private final InsetsStateController mInsetsStateController;
    @TrackedField(proto = DisplayContentProto.INSETS_POLICY)
    private final InsetsPolicy mInsetsPolicy;

    final SparseArray<ShellRoot> mShellRoots = new SparseArray<>();
    @TrackedField(proto = REMOTE_INSETS_CONTROL_TARGET)
    RemoteInsetsControlTarget mRemoteInsetsControlTarget = null;
    private final IBinder.DeathRecipient mRemoteInsetsDeath =
            () -> {
                synchronized (mWmService.mGlobalLock) {
                    mRemoteInsetsControlTarget = null;
                }
            };

    private RootWindowContainer mRootWindowContainer;

    /** Array of all UIDs that are present on the display. */
    private IntArray mDisplayAccessUIDs = new IntArray();

    /** All tokens used to put activities on this display to sleep (including mOffToken) */
    final ArrayList<RootWindowContainer.SleepToken> mAllSleepTokens = new ArrayList<>();

    @TrackedField(proto = IS_SLEEPING)
    private boolean mSleeping;

    /** We started the process of removing the display from the system. */
    private boolean mRemoving;

    /**
     * The display is removed from the system and we are just waiting for all activities on it to be
     * finished before removing this object.
     */
    private boolean mRemoved;

    /** Set of activities in foreground size compat mode. */
    private Set<ActivityRecord> mActiveSizeCompatActivities = new ArraySet<>();

    // Used in updating override configurations
    private final Configuration mTempConfig = new Configuration();

    /**
     * Used to prevent recursions when calling
     * {@link #ensureActivitiesVisible(ActivityRecord, boolean)}
     */
    private boolean mInEnsureActivitiesVisible = false;

    /**
     * Used to indicate that the movement of child tasks to top will not move the display to top as
     * well and thus won't change the top resumed / focused record
     */
    boolean mDontMoveToTop;

    /** Whether this display contains a WindowContainer with running SurfaceAnimator. */
    boolean mLastContainsRunningSurfaceAnimator;

    /** Used for windows that want to keep the screen awake. */
    private PowerManager.WakeLock mHoldScreenWakeLock;

    /** The current window causing mHoldScreenWakeLock to be held. */
    private WindowState mHoldScreenWindow;

    /**
     * Used during updates to temporarily store what will become the next value for
     * mHoldScreenWindow.
     */
    private WindowState mTmpHoldScreenWindow;

    /** Last window that obscures all windows below. */
    private WindowState mObscuringWindow;

    /** Last window which obscured a window holding the screen locked. */
    private WindowState mLastWakeLockObscuringWindow;

    /** Last window to hold the screen locked. */
    private WindowState mLastWakeLockHoldingWindow;

    /**
     * Whether display is allowed to ignore all activity size restrictions.
     * @see #isDisplayIgnoreActivitySizeRestrictions
     */
    private final boolean mIgnoreActivitySizeRestrictions;

    /**
     * The helper of policy controller.
     *
     * @see DisplayWindowPolicyControllerHelper
     */
    DisplayWindowPolicyControllerHelper mDwpcHelper;

    private final DisplayRotationReversionController mRotationReversionController;

    /**
     * Track the mirrors of this display so that we can continue mirroring successfully even if this
     * display is migrated to a new surface control.
     */
    private final List<DisplayMirrorImpl> mDisplayMirrors = new ArrayList<>();

    /**
     * Whether to request HardwareRenderer output to be disabled for all window clients on this
     * display.
     */
    private boolean mIsHardwareRendererOutputDisabled = false;

    /** Whether this display should be optimizing for power. */
    private boolean mIsOptimizedForPower = false;

    /** Whether client rendering limitations are enabled for this display. **/
    private boolean mAreClientRenderingLimitationsEnabled = false;

    /** The result receiver for getting a11y embedded connection updates of the focused window. */
    @Nullable
    private IResultReceiver mA11yEmbeddedConnectionReceiver = null;

    private final Consumer<WindowState> mUpdateWindowsForAnimator = w -> {
        WindowStateAnimator winAnimator = w.mWinAnimator;
        final ActivityRecord activity = w.mActivityRecord;
        if (winAnimator.mDrawState == READY_TO_SHOW) {
            if (activity == null || activity.canShowWindows()) {
                if (w.performShowLocked()) {
                    pendingLayoutChanges |= FINISH_LAYOUT_REDO_ANIM;
                    if (DEBUG_LAYOUT_REPEATS) {
                        mWmService.mWindowPlacerLocked.debugLayoutRepeats(
                                "updateWindowsAndWallpaperLocked 5", pendingLayoutChanges);
                    }
                }
            }
        }
    };

    private final Consumer<WindowState> mScheduleToastTimeout = w -> {
        final int lostFocusUid = mTmpWindow.getUid();
        final Handler handler = mWmService.mH;
        if (w.mAttrs.type == TYPE_TOAST && w.getUid() == lostFocusUid) {
            if (!handler.hasMessages(WINDOW_HIDE_TIMEOUT, w)) {
                handler.sendMessageDelayed(handler.obtainMessage(WINDOW_HIDE_TIMEOUT, w),
                        w.mAttrs.hideTimeoutMilliseconds);
            }
        }
    };

    /**
     * A lambda function to find the focused window of the given window.
     *
     * <p>The lambda returns true if a focused window was found and does not need to search further,
     * false otherwise. If a focused window is found it will be stored in <code>mTmpWindow</code>,
     * which can happen even if the lambda returns false.
     */
    private final ToBooleanFunction<WindowState> mFindFocusedWindow = w -> {
        final ActivityRecord focusedApp = mFocusedApp;
        final boolean canReceiveKeys = w.canReceiveKeys();
        ProtoLog.v(WM_DEBUG_FOCUS, "Looking for focus: %s, flags=%d, canReceive=%b, reason=%s",
                w, w.mAttrs.flags, canReceiveKeys,
                w.canReceiveKeysReason(false /* fromUserTouch */));

        if (!canReceiveKeys) {
            return false;
        }

        if (android.view.flags.Flags.enableGlobalKeyboardWindowNavigation()) {
            if ((w.mAttrs.inputFeatures
                    & WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_DURING_SEARCH) != 0) {
                final boolean isCurrentFocus = w.isFocused();
                final boolean focusedAppTransitioning = mFocusedApp != null
                        && mFocusedApp.inTransition();
                final boolean isAppWindow = w.mActivityRecord != null;
                // Under global keyboard navigation, focusable system bars (e.g. Taskbar,
                // StatusBar) have the SKIP_FOCUS flag set to prevent touch focus theft.
                // However, if the system bar is already focused, we want to keep focus
                // on it (bypass the skip) during reactive layout updates (such as when
                // a PiP menu closes), UNLESS the focused app is transitioning (e.g.
                // a new app is launching), in which case we must skip the system bar
                // to allow focus to move to the new app.
                // We only bypass the skip for non-app windows (system bars).
                if (!isCurrentFocus || focusedAppTransitioning || isAppWindow) {
                    return false;
                }
            }
        }

        // IME windows remain visibleRequested while switching apps to maintain a smooth animation.
        // This persists until the new app is focused, so they can be visibleRequested despite not
        // being visible to the user (i.e. occluded). These rank higher in the window hierarchy than
        // app windows, so they will always be considered first. To avoid having the focus stuck,
        // an IME window (child or not) cannot be focused if the IME parent is not visible. However,
        // child windows also require the IME to be visible in the current app.
        if (w.mIsImWindow) {
            if (mImeParent == null || !mImeParent.isVisibleRequested()) {
                ProtoLog.v(WM_DEBUG_FOCUS, "findFocusedWindow: IME window not focusable as"
                        + " IME parent is not visible");
                return false;
            }

            if (w.isChildWindow()
                    && !getInsetsStateController().getImeSourceProvider().isImeShowing()) {
                ProtoLog.v(WM_DEBUG_FOCUS, "findFocusedWindow: IME child window not focusable as"
                        + " IME is not visible");
                return false;
            }
        }

        final ActivityRecord activity = w.mActivityRecord;

        if (focusedApp == null) {
            ProtoLog.v(WM_DEBUG_FOCUS_LIGHT,
                    "findFocusedWindow: focusedApp=null using new focus @ %s", w);
            mTmpWindow = w;
            return true;
        }

        if (!focusedApp.windowsAreFocusable()) {
            // Current focused app windows aren't focusable...
            ProtoLog.v(WM_DEBUG_FOCUS_LIGHT, "findFocusedWindow: focusedApp windows not"
                    + " focusable using new focus @ %s", w);
            mTmpWindow = w;
            return true;
        }

        // Descend through all of the app tokens and find the first that either matches
        // win.mActivityRecord (return win) or mFocusedApp (return null).
        if (activity != null && w.mAttrs.type != TYPE_APPLICATION_STARTING) {
            final boolean reachedEnd;
            if (focusedApp.getTask() != null && activity.getTask() != null) {
                // If the current window is below the Task of the focused app, it will never get
                // the focus. Activities in the same task but below the focused app are still
                // considered because of adjacent TaskFragments: if the focused app doesn't have
                // any focusable window, the focus may go to the activity in the adjacent
                // TaskFragment below.
                reachedEnd = focusedApp.getTask().compareTo(activity.getTask()) > 0;
            } else {
                reachedEnd = focusedApp.compareTo(activity) > 0;
            }
            if (reachedEnd) {
                // App root task below focused app root task. No focus for you!!!
                ProtoLog.v(WM_DEBUG_FOCUS_LIGHT,
                        "findFocusedWindow: Reached focused app=%s", focusedApp);
                return true;
            }

            final TaskFragment parent = activity.getTaskFragment();
            if (parent != null && parent.isEmbedded()
                    && activity.getTask() == focusedApp.getTask()) {
                // If a TaskFragment is dimming on the parent Task, it should be preferred for
                // focus (e.g. a dialog window).
                if (parent.isDimmingOnParentTask() && parent.hasVisibleDimmingWindow()) {
                    mTmpWindow = w;
                    ProtoLog.v(WM_DEBUG_FOCUS_LIGHT, "findFocusedWindow: Found window (%s)"
                            + " in dimming TaskFragment", w);
                    return true;
                }

                // If an adjacent TaskFragment is dimming on the parent Task, it should be preferred
                // for focus, so we skip the current TaskFragment (even if it contains the focused
                // activity) if the dimming TaskFragment is below.
                if (parent.forOtherAdjacentTaskFragments(tf ->
                        tf.isDimmingOnParentTask() && tf.hasVisibleDimmingWindow()
                                && parent.compareTo(tf) > 0)) {
                    return false;
                }

                // If the candidate activity is being embedded in the focused task but in a
                // different TaskFragment from the focusedApp, we tentatively set the window to
                // mTmpWindow and continue the search. If there is a focusable window in the
                // focusedApp TaskFragment, then that window becomes focused; if we reach the end
                // without finding another window, then this window becomes focused.
                if (activity.getTaskFragment() != focusedApp.getTaskFragment()) {
                    if (focusedApp.isInAdjacentTaskFragment(activity) && mTmpWindow == null) {
                        mTmpWindow = w;
                        ProtoLog.v(WM_DEBUG_FOCUS_LIGHT, "findFocusedWindow: Found window (%s)"
                                + " in adjacent TaskFragment and continue searching", w);
                    }
                    return false;
                }
            }
        }

        if (DesktopExperienceFlags.ENABLE_INTERACTIVE_PICTURE_IN_PICTURE.isTrue()) {
            if (focusedApp == activity) {
                ProtoLog.v(WM_DEBUG_FOCUS_LIGHT,
                        "findFocusedWindow: Found new focus (matches focusedApp) @ %s", w);
                mTmpWindow = w;
                return true;
            }
            if (mTmpWindow == null) {
                // store current window as candidate to be focused, however keep searching for a
                // window that matches the focused app. If no match is found, the current window
                // will be focused.
                mTmpWindow = w;
                if (Flags.focusLauncherBehind()
                        && w.getActivityRecord() != null
                        && !mTransitionController.inTransition(w)) {
                    ProtoLog.v(WM_DEBUG_FOCUS_LIGHT,
                            "findFocusedWindow: Found candidate for new focus @ %s", w);
                    return false;
                } else {
                    final boolean isAlwaysOnTop = activity != null && activity.getRootTask() != null
                            && activity.getRootTask().isAlwaysOnTop();
                    if (focusedApp != null && isAlwaysOnTop) {
                        // Only always-on-top windows can be skipped to search for the focused app.
                        ProtoLog.v(WM_DEBUG_FOCUS_LIGHT,
                                "findFocusedWindow: Found candidate for new focus @ %s", w);
                        return false;
                    }
                    ProtoLog.v(WM_DEBUG_FOCUS_LIGHT,
                            "findFocusedWindow: Found new focus (top non-AoT & "
                                    + "canReceiveKeys) @ %s", w);
                    return true;
                }
            }
            // otherwise, there is a candidate but haven't found a correct window for focused app
            // yet, therefore continue.
            return false;
        } else {
            ProtoLog.v(WM_DEBUG_FOCUS_LIGHT, "findFocusedWindow: Found new focus @ %s", w);
            mTmpWindow = w;
            return true;
        }
    };

    private final Consumer<WindowState> mPerformLayout = w -> {
        if (w.mLayoutAttached) {
            return;
        }

        // Don't do layout of a window if it is not visible, or soon won't be visible, to avoid
        // wasting time and funky changes while a window is animating away.
        final boolean gone = w.isGoneForLayout();

        if (DEBUG_LAYOUT) {
            Slog.v(TAG, "1ST PASS " + w + ": gone=" + gone + " mHaveFrame=" + w.mHaveFrame
                    + " config reported=" + w.isLastConfigReportedToClient());
            final ActivityRecord activity = w.mActivityRecord;
            if (gone) Slog.v(TAG, "  GONE: mViewVisibility=" + w.mViewVisibility
                    + " mRelayoutCalled=" + w.mRelayoutCalled + " visible=" + w.mToken.isVisible()
                    + " visibleRequested=" + (activity != null && activity.isVisibleRequested())
                    + " parentHidden=" + w.isParentWindowHidden());
            else Slog.v(TAG, "  VIS: mViewVisibility=" + w.mViewVisibility
                    + " mRelayoutCalled=" + w.mRelayoutCalled + " visible=" + w.mToken.isVisible()
                    + " visibleRequested=" + (activity != null && activity.isVisibleRequested())
                    + " parentHidden=" + w.isParentWindowHidden());
        }

        // If this view is GONE, then skip it -- keep the current frame, and let the caller know
        // so they can ignore it if they want.  (We do the normal layout for INVISIBLE windows,
        // since that means "perform layout as normal, just don't display").
        if (!gone || !w.mHaveFrame || w.mLayoutNeeded) {
            if (mTmpInitial) {
                w.resetContentChanged();
            }
            w.mSurfacePlacementNeeded = true;
            w.mLayoutNeeded = false;
            final boolean firstLayout = !w.isLaidOut();
            getDisplayPolicy().layoutWindowLw(w, null, mDisplayFrames);
            w.mLayoutSeq = mLayoutSeq;

            // If this is the first layout, we need to initialize the last frames and inset values,
            // as otherwise we'd immediately cause an unnecessary resize.
            if (firstLayout) {
                // The client may compute its actual requested size according to the first layout,
                // so we still request the window to resize if the current frame is empty.
                if (!w.getFrame().isEmpty()) {
                    w.updateLastFrames();
                    mWmService.mFrameChangingWindows.remove(w);
                }
                w.updateSurfacePositionNonOrganized();
                w.onResizeHandled();
            }

            if (DEBUG_LAYOUT) Slog.v(TAG, "  LAYOUT: mFrame=" + w.getFrame()
                    + " mParentFrame=" + w.getParentFrame()
                    + " mDisplayFrame=" + w.getDisplayFrame());
        }
    };

    private final Consumer<WindowState> mPerformLayoutAttached = w -> {
        if (!w.mLayoutAttached) {
            return;
        }
        if (DEBUG_LAYOUT) Slog.v(TAG, "2ND PASS " + w + " mHaveFrame=" + w.mHaveFrame
                + " mViewVisibility=" + w.mViewVisibility
                + " mRelayoutCalled=" + w.mRelayoutCalled);
        // If this view is GONE, then skip it -- keep the current frame, and let the caller
        // know so they can ignore it if they want.  (We do the normal layout for INVISIBLE
        // windows, since that means "perform layout as normal, just don't display").
        if ((w.mViewVisibility != GONE && w.mRelayoutCalled) || !w.mHaveFrame
                || w.mLayoutNeeded) {
            if (mTmpInitial) {
                w.resetContentChanged();
            }
            w.mSurfacePlacementNeeded = true;
            w.mLayoutNeeded = false;
            getDisplayPolicy().layoutWindowLw(w, w.getParentWindow(), mDisplayFrames);
            w.mLayoutSeq = mLayoutSeq;
            if (DEBUG_LAYOUT) Slog.v(TAG, " LAYOUT: mFrame=" + w.getFrame()
                    + " mParentFrame=" + w.getParentFrame()
                    + " mDisplayFrame=" + w.getDisplayFrame());
        }
    };

    /** Predicate to check if the window can be the IME layering target */
    @NonNull
    private final Predicate<WindowState> mComputeImeLayeringTargetPredicate = w -> {
        if (DEBUG_INPUT_METHOD) {
            Slog.i(TAG_WM, "Checking window @" + w + " fl=0x"
                    + Integer.toHexString(w.mAttrs.flags));
        }
        return w.canBeImeLayeringTarget();
    };

    private final Consumer<WindowState> mApplyPostLayoutPolicy =
            w -> getDisplayPolicy().applyPostLayoutPolicyLw(w, w.mAttrs, w.getParentWindow(),
                    mImeLayeringTarget);

    private final Consumer<WindowState> mApplySurfaceChangesTransaction = w -> {
        if (w.mHasSurface) {
            // Take care of the window being ready to display.
            w.mWinAnimator.commitFinishDrawingLocked();
        }

        // Update effect.
        w.mObscured = mTmpApplySurfaceChangesTransactionState.obscured;

        if (!mTmpApplySurfaceChangesTransactionState.obscured) {
            final boolean isDisplayed = w.isDisplayed();

            if (isDisplayed && w.isObscuringDisplay()) {
                // This window completely covers everything behind it, so we want to leave all
                // of them as undimmed (for performance reasons).
                mObscuringWindow = w;
                mTmpApplySurfaceChangesTransactionState.obscured = true;
            }

            final boolean displayHasContent = mRootWindowContainer.handleNotObscuredLocked(w,
                    mTmpApplySurfaceChangesTransactionState.obscured,
                    mTmpApplySurfaceChangesTransactionState.syswin);

            if (!mTmpApplySurfaceChangesTransactionState.displayHasContent
                    && !getDisplayPolicy().isWindowExcludedFromContent(w)) {
                mTmpApplySurfaceChangesTransactionState.displayHasContent |= displayHasContent;
            }

            if (w.mHasSurface && isDisplayed) {
                if ((w.mAttrs.flags & FLAG_KEEP_SCREEN_ON) != 0) {
                    mTmpHoldScreenWindow = w;
                } else if (w == mLastWakeLockHoldingWindow) {
                    ProtoLog.d(WM_DEBUG_KEEP_SCREEN_ON,
                            "handleNotObscuredLocked: %s was holding screen wakelock but no longer "
                                    + "has FLAG_KEEP_SCREEN_ON!!! called by%s",
                            w, Debug.getCallers(10));
                }

                final int type = w.mAttrs.type;
                if (type == TYPE_SYSTEM_DIALOG
                        || type == TYPE_SYSTEM_ERROR
                        || (type == TYPE_NOTIFICATION_SHADE
                            &&  mWmService.mPolicy.isKeyguardShowing())) {
                    mTmpApplySurfaceChangesTransactionState.syswin = true;
                }
                if (mTmpApplySurfaceChangesTransactionState.preferredRefreshRate == 0
                        && w.mAttrs.preferredRefreshRate != 0) {
                    mTmpApplySurfaceChangesTransactionState.preferredRefreshRate
                            = w.mAttrs.preferredRefreshRate;
                }

                mTmpApplySurfaceChangesTransactionState.preferMinimalPostProcessing
                        |= w.mAttrs.preferMinimalPostProcessing;

                mTmpApplySurfaceChangesTransactionState.disableHdrConversion
                        |= !(w.mAttrs.isHdrConversionEnabled());

                final var refreshRatePolicy = getDisplayPolicy().getRefreshRatePolicy();
                final int preferredModeId = refreshRatePolicy.getPreferredModeId(w);

                if (preferredModeId != 0
                        && mTmpApplySurfaceChangesTransactionState.preferredModeId == 0
                        && !w.inPinnedWindowingMode()) {
                    mTmpApplySurfaceChangesTransactionState.preferredModeId = preferredModeId;
                }

                final float preferredMinRefreshRate = refreshRatePolicy
                        .getPreferredMinRefreshRate(w);
                if (mTmpApplySurfaceChangesTransactionState.preferredMinRefreshRate == 0
                        && preferredMinRefreshRate != 0) {
                    mTmpApplySurfaceChangesTransactionState.preferredMinRefreshRate =
                            preferredMinRefreshRate;
                }

                final float preferredMaxRefreshRate = refreshRatePolicy
                        .getPreferredMaxRefreshRate(w);
                if (mTmpApplySurfaceChangesTransactionState.preferredMaxRefreshRate == 0
                        && preferredMaxRefreshRate != 0) {
                    mTmpApplySurfaceChangesTransactionState.preferredMaxRefreshRate =
                            preferredMaxRefreshRate;
                }
            }
        }

        if (com.android.window.flags.Flags.simplifyWindowMovement()) {
            w.performMoveAnimationIfNeeded();
        } else {
            // TODO(b/493116196): Remove handleWindowMovedIfNeeded, hasMoved, IWindow#moved,
            //  mMovedByResize, canPlayMoveAnimation, hasMovementAnimations.
            w.handleWindowMovedIfNeeded();
        }

        //Slog.i(TAG, "Window " + this + " clearing mContentChanged - done placing");
        w.resetContentChanged();

        final ActivityRecord activity = w.mActivityRecord;
        if (activity != null && activity.isVisibleRequested()) {
            activity.updateLetterboxSurfaceIfNeeded(w);
            final boolean updateAllDrawn = activity.updateDrawnWindowStates(w);
            if (updateAllDrawn && !mTmpUpdateAllDrawn.contains(activity)) {
                mTmpUpdateAllDrawn.add(activity);
            }
        }

        w.updateResizingWindowIfNeeded();
    };

    /**
     * Called to update fields retrieve from {@link #getDisplayUiContext()} resources when
     * there's a configuration update on {@link #getDisplayUiContext()}.
     */
    @NonNull
    private final ComponentCallbacks mSysUiContextConfigCallback = new ComponentCallbacks() {

        @Override
        public void onConfigurationChanged(@NonNull Configuration newConfig) {
            synchronized (mWmService.mGlobalLock) {
                if (mDisplayReady) {
                    mDisplayPolicy.onConfigurationChanged();
                    mMinSizeOfResizeableTaskDp = getMinimalTaskSizeDp();
                }
            }
        }

        @Override
        public void onLowMemory() {
            // Do nothing.
        }
    };

    /**
     * Create new {@link DisplayContent} instance, add itself to the root window container and
     * initialize direct children.
     * @param display May not be null.
     * @param root {@link RootWindowContainer}
     */
    DisplayContent(Display display, RootWindowContainer root,
            @NonNull DeviceStateController deviceStateController) {
        super(root.mWindowManager, "DisplayContent", FEATURE_ROOT);
        if (mWmService.mRoot.getDisplayContent(display.getDisplayId()) != null) {
            throw new IllegalArgumentException("Display with ID=" + display.getDisplayId()
                    + " already exists="
                    + mWmService.mRoot.getDisplayContent(display.getDisplayId())
                    + " new=" + display);
        }

        mRootWindowContainer = root;
        mAtmService = mWmService.mAtmService;
        mDisplay = display;
        mDisplayId = display.getDisplayId();
        mCurrentUniqueDisplayId = display.getUniqueId();
        mWallpaperController = new WallpaperController(mWmService, this);
        display.getDisplayInfo(mDisplayInfo);
        display.getMetrics(mDisplayMetrics);
        mDisplayUpdater = new DeferredDisplayUpdater(this);
        mSystemGestureExclusionLimit = mWmService.mConstants.mSystemGestureExclusionLimitDp
                * mDisplayMetrics.densityDpi / DENSITY_DEFAULT;
        isDefaultDisplay = mDisplayId == DEFAULT_DISPLAY;
        mSystemDecorationsStarted = isDefaultDisplay;
        mInsetsStateController = new InsetsStateController(this);
        initializeDisplayBaseInfo();
        mDisplayFrames = new DisplayFrames(mInsetsStateController.getRawInsetsState(),
                mDisplayInfo, calculateDisplayCutoutForRotation(mDisplayInfo.rotation),
                calculateRoundedCornersForRotation(mDisplayInfo.rotation),
                calculatePrivacyIndicatorBoundsForRotation(mDisplayInfo.rotation),
                calculateDisplayShapeForRotation(mDisplayInfo.rotation));

        mHoldScreenWakeLock = mWmService.mPowerManager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ON_AFTER_RELEASE,
                TAG_WM + "/displayId:" + mDisplayId, mDisplayId);
        mHoldScreenWakeLock.setReferenceCounted(false);

        mFixedRotationTransitionListener = new FixedRotationTransitionListener(mDisplayId);
        mTransitionAnimation = new TransitionAnimation(mWmService.mContext, false /* debug */, TAG);
        mTransitionController.registerLegacyListener(mFixedRotationTransitionListener);
        mUnknownAppVisibilityController = new UnknownAppVisibilityController(mWmService, this);
        mRemoteDisplayChangeController = new RemoteDisplayChangeController(this);

        final InputChannel pointerSpyInputChannel =
                mWmService.mInputManager.createInputChannel("PointerEventDispatcher" + mDisplayId);
        mPointerEventDispatcher = new PointerEventDispatcher(pointerSpyInputChannel);

        if (mWmService.mAtmService.getRecentTasks() != null) {
            registerPointerEventListener(
                    mWmService.mAtmService.getRecentTasks().getInputListener());
        }

        mDeviceStateController = deviceStateController;

        // If the display cannot host task, make sure there is no system decoration initially.
        // This needs to be applied before the DisplayPolicy is created, as this is where it is
        // first used.
        if (!canHostTasks()) {
            // Using the internal version as the DisplayPolicy hasn't been created yet.
            mWmService.mDisplayWindowSettings.setShouldShowSystemDecorsInternalLocked(this, false);
        }

        mDisplayPolicy = new DisplayPolicy(mWmService, this);
        mDisplayRotation = new DisplayRotation(mWmService, this, mDisplayInfo.address,
                mDeviceStateController, root.getDisplayRotationCoordinator());

        mDeviceStateListener =
                (@NonNull DeviceStateController.DeviceStateEnum deviceStateEnum,
                        @NonNull DeviceState deviceState) -> mDisplayRotation.foldStateChanged(
                        deviceStateEnum);
        mDeviceStateController.registerDeviceStateCallback(mDeviceStateListener,
                new HandlerExecutor(mWmService.mH));

        mCloseToSquareMaxAspectRatio = mWmService.mContext.getResources().getFloat(
                R.dimen.config_closeToSquareDisplayMaxAspectRatio);
        if (isDefaultDisplay) {
            // The policy may be invoked right after here, so it requires the necessary default
            // fields of this display content.
            mWmService.mPolicy.setDefaultDisplay(this);
        }
        if (mWmService.mDisplayReady) {
            mDisplayPolicy.onConfigurationChanged();
        }
        if (mWmService.mSystemReady) {
            mDisplayPolicy.systemReady();
        }
        mPinnedTaskController = new PinnedTaskController(mWmService, this);

        // Set up the policy and build the display area hierarchy.
        // Build the hierarchy only after creating the surface, so it is reparented correctly
        mDisplayAreaPolicy = mWmService.getDisplayAreaPolicyProvider().instantiate(
                mWmService, this /* content */, this /* root */, mImeContainer);
        final Transaction pendingTransaction = getPendingTransaction();
        configureSurfaces(pendingTransaction);
        pendingTransaction.apply();

        // Sets the display content for the children.
        onDisplayChanged(this);
        updateDisplayAreaOrganizers();

        mRotationReversionController = new DisplayRotationReversionController(this);

        mInputMonitor = new InputMonitor(mWmService, this);
        mInsetsPolicy = new InsetsPolicy(mInsetsStateController, this);
        mMinSizeOfResizeableTaskDp = getMinimalTaskSizeDp();
        if (DEBUG_DISPLAY) Slog.v(TAG_WM, "Creating display=" + display);

        setWindowingMode(WINDOWING_MODE_FULLSCREEN);
        mWmService.mDisplayWindowSettings.applySettingsToDisplayLocked(this);
        mIgnoreActivitySizeRestrictions =
                mWmService.mDisplayWindowSettings.isIgnoreActivitySizeRestrictionsLocked(this);

        // Sets the initial touch mode state.
        mInTouchMode = mWmService.mContext.getResources().getBoolean(
                R.bool.config_defaultInTouchMode);
        mWmService.mInputManager.setInTouchMode(mInTouchMode, mWmService.MY_PID, mWmService.MY_UID,
                /* hasPermission= */ true, mDisplayId);
    }

    private void beginHoldScreenUpdate() {
        mTmpHoldScreenWindow = null;
        mObscuringWindow = null;
    }

    private void finishHoldScreenUpdate() {
        final boolean hold = mTmpHoldScreenWindow != null;
        if (hold && mTmpHoldScreenWindow != mHoldScreenWindow) {
            mHoldScreenWakeLock.setWorkSource(new WorkSource(mTmpHoldScreenWindow.mSession.mUid,
                    mTmpHoldScreenWindow.mSession.mPackageName));
        }
        mHoldScreenWindow = mTmpHoldScreenWindow;
        mTmpHoldScreenWindow = null;

        final boolean state = mHoldScreenWakeLock.isHeld();
        if (hold != state) {
            if (hold) {
                ProtoLog.d(WM_DEBUG_KEEP_SCREEN_ON, "Acquiring screen wakelock due to %s",
                        mHoldScreenWindow);
                mLastWakeLockHoldingWindow = mHoldScreenWindow;
                mLastWakeLockObscuringWindow = null;
                mHoldScreenWakeLock.acquire();
            } else {
                ProtoLog.d(WM_DEBUG_KEEP_SCREEN_ON, "Releasing screen wakelock, obscured by %s",
                        mObscuringWindow);
                mLastWakeLockHoldingWindow = null;
                mLastWakeLockObscuringWindow = mObscuringWindow;
                mHoldScreenWakeLock.release();
            }
        }
    }

    @Override
    void migrateToNewSurfaceControl(Transaction t) {
        t.remove(mSurfaceControl);
        // Reset the recording displays which were mirroring this display.
        for (int i = mRootWindowContainer.getChildCount() - 1; i >= 0; i--) {
            final ContentRecorder recorder = mRootWindowContainer.getChildAt(i).mContentRecorder;
            if (recorder != null) {
                recorder.resetRecordingDisplay(mDisplayId);
            }
        }
        mLastSurfacePosition.set(0, 0);
        mLastDeltaRotation = Surface.ROTATION_0;

        configureSurfaces(t);
        scheduleAnimation();
    }

    /**
     * Wraps a SurfaceControl mirror of this display so that mirroring can continue in an
     * uninterrupted manner even when this display's SurfaceControl is recreated.
     */
    private class DisplayMirrorImpl implements WindowManagerInternal.DisplayMirror {

        private final SurfaceControl mMirrorParent;
        private SurfaceControl mMirrorSurfaceControl;

        DisplayMirrorImpl(SurfaceControl source) {
            mMirrorParent = mWmService.makeSurfaceBuilder()
                    .setName("DisplayMirrorParent")
                    .setCallsite("DisplayContent#createMirrorForDisplay")
                    .setContainerLayer()
                    .setHidden(true)
                    .build();
            mMirrorSurfaceControl = SurfaceControl.mirrorSurface(source);
            try (var t = mWmService.mTransactionFactory.get()) {
                t.reparent(mMirrorSurfaceControl, mMirrorParent)
                        .show(mMirrorSurfaceControl)
                        .apply();
            }
        }

        void recreateMirror(SurfaceControl source, Transaction t) {
            t.remove(mMirrorSurfaceControl);
            mMirrorSurfaceControl = SurfaceControl.mirrorSurface(source);
            t.reparent(mMirrorSurfaceControl, mMirrorParent)
                    .show(mMirrorSurfaceControl);
        }

        @Override
        public SurfaceControl getMirrorSurfaceControl() {
            return mMirrorParent;
        }

        @Override
        public void close() throws Exception {
            removeDisplayMirror(this);
        }

        void closeWithTransaction(Transaction t) {
            t.remove(mMirrorSurfaceControl)
                    .remove(mMirrorParent);
        }
    }

    /**
     * Creates a mirror SurfaceControl for this display that successfully continues mirroring
     * even after display surface migrations. The mirror must be closed with the WM lock when it
     * is no longer being used.
     */
    @Nullable
    WindowManagerInternal.DisplayMirror createMirrorForDisplay() {
        final var sc = getSurfaceControl();
        if (sc == null) {
            return null;
        }
        final var mirror = new DisplayMirrorImpl(sc);
        mDisplayMirrors.add(mirror);
        return mirror;
    }

    private void removeDisplayMirror(DisplayMirrorImpl mirror) {
        if (!mDisplayMirrors.remove(mirror)) {
            return;
        }
        try (var t = mWmService.mTransactionFactory.get()) {
            mirror.closeWithTransaction(t);
            t.apply();
        }
    }

    private void removeAllDisplayMirrors(Transaction t) {
        final var displayMirrors = new ArrayList<>(mDisplayMirrors);
        mDisplayMirrors.clear();
        for (int i = 0; i < displayMirrors.size(); i++) {
            displayMirrors.get(i).closeWithTransaction(t);
        }
    }

    void requestHardwareRendererOutputDisabled(boolean disabled) {
        if (disabled && mIsHardwareRendererOutputDisabled) {
            return;
        }
        mIsHardwareRendererOutputDisabled = disabled;
        forAllWindows(w -> {
            try {
                w.mClient.requestHardwareRendererOutputDisabled(disabled);
            } catch (RemoteException e) {
            }
        }, true /* traverseTopToBottom */);
    }

    boolean isHardwareRendererOutputDisabled() {
        return mIsHardwareRendererOutputDisabled;
    }

    void enablePowerOptimizations(boolean enable) {
        if (mIsOptimizedForPower != enable) {
            mIsOptimizedForPower = enable;
            mWmService.mDisplayManagerInternal.setPowerOptimization(mDisplayId, enable);
        }
    }

    boolean isOptimizedForPower() {
        return mIsOptimizedForPower;
    }

    void setAnimationsDisabledLocked(boolean disabled) {
        if (mAnimationsDisabled != disabled) {
            mAnimationsDisabled = disabled;
            mWmService.mDisplayNotificationController
                    .dispatchDisplayAnimationsDisabledChanged(mDisplayId, mAnimationsDisabled);
        }
    }

    void enableClientRenderingLimitations(boolean enable) {
        if (mAreClientRenderingLimitationsEnabled == enable) {
            return;
        }

        mAreClientRenderingLimitationsEnabled = enable;

        forAllWindows(w -> {
            try {
                w.mClient.requestViewAnimationsDisabled(enable);
            } catch (RemoteException e) {
            }
        }, true /* traverseTopToBottom */);

        final var transaction = mWmService.mTransactionFactory.get();
        if (enable) {
            enableClientRenderingLimitations(transaction);
        } else if (mSurfaceControl != null) {
            // Remove the frame rate override.
            transaction
                    .clearFrameRate(mSurfaceControl)
                    .setFrameRateSelectionStrategy(mSurfaceControl,
                            SurfaceControl.FRAME_RATE_SELECTION_STRATEGY_PROPAGATE);
        }
        transaction.apply();
    }

    boolean areClientRenderingLimitationsEnabled() {
        return mAreClientRenderingLimitationsEnabled;
    }

    private void enableClientRenderingLimitations(Transaction transaction) {
        if (mSurfaceControl == null) {
            return;
        }
        transaction
                .setFrameRate(mSurfaceControl, CLIENT_RENDERING_LIMITATION_FRAME_RATE_OVERRIDE,
                        Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                .setFrameRateSelectionStrategy(mSurfaceControl,
                        SurfaceControl.FRAME_RATE_SELECTION_STRATEGY_OVERRIDE_CHILDREN);
    }

    void setFocusedA11yEmbeddedConnectionReceiver(@Nullable IResultReceiver receiver) {
        if (mA11yEmbeddedConnectionReceiver == receiver) {
            return;
        }
        if (mA11yEmbeddedConnectionReceiver != null) {
            // Send a "null" connection back to the client to tell it to close
            // the existing connection.
            try {
                mA11yEmbeddedConnectionReceiver.send(0, new Bundle());
            } catch (RemoteException e) {
            }
        }
        mA11yEmbeddedConnectionReceiver = receiver;
        handleA11yEmbeddedConnectionUpdatesForFocusedWindow();
    }

    private void handleA11yEmbeddedConnectionUpdatesForFocusedWindow() {
        if (mA11yEmbeddedConnectionReceiver == null || mCurrentFocus == null) {
            return;
        }
        try {
            mCurrentFocus.mClient.requestAccessibilityEmbeddedConnection(
                    mA11yEmbeddedConnectionReceiver);
        } catch (RemoteException e) {
        }
    }

    /**
     * @return the window animation scale for this {@link DisplayContent}.
     */
    float getWindowAnimationScaleLocked() {
        if (mWmService.isAnimationsDisabledLocked() || mAnimationsDisabled) {
            return 0;
        }

        return mWmService.getAnimationScaleLocked(WindowManagerService.WINDOW_ANIMATION_SCALE);
    }

    /**
     * @return the transition animation scale for this {@link DisplayContent}.
     */
    float getTransitionAnimationScaleLocked() {
        if (mWmService.isAnimationsDisabledLocked() || mAnimationsDisabled) {
            return 0;
        }

        return mWmService.getAnimationScaleLocked(WindowManagerService.TRANSITION_ANIMATION_SCALE);
    }

    /**
     * Configures the surfaces hierarchy for DisplayContent
     * This method always recreates the main surface control but reparents the children
     * if they are already created.
     * @param transaction as part of which to perform the configuration
     */
    private void configureSurfaces(Transaction transaction) {
        final SurfaceControl.Builder b = mWmService.makeSurfaceBuilder()
                .setOpaque(true)
                .setContainerLayer()
                .setCallsite("DisplayContent");
        mSurfaceControl = b.setName(getName()).build();
        migrateChildrenToNewSurfaceControl(transaction);

        if (mOverlayLayer == null) {
            mOverlayLayer = b.setName("Display Overlays").setParent(mSurfaceControl).build();
        } else {
            transaction.reparent(mOverlayLayer, mSurfaceControl);
        }

        if (mPointerOverlayLayer == null) {
            mPointerOverlayLayer = b.setName("Pointer Overlays").setParent(
                    mOverlayLayer).build();
        } else {
            transaction.reparent(mPointerOverlayLayer, mOverlayLayer);
        }

        if (mInputOverlayLayer == null) {
            mInputOverlayLayer = b.setName("Input Overlays").setParent(mSurfaceControl).build();
        } else {
            transaction.reparent(mInputOverlayLayer, mSurfaceControl);
        }

        if (mPointerEventDispatcherOverlayLayer == null) {
            final var name = "PointerEventDispatcherOverlay" + mDisplayId;
            mPointerEventDispatcherOverlayLayer =
                    b.setName(name).setParent(mInputOverlayLayer).build();
            configurePointerEventDispatcherOverlayLayer(transaction, name);
        }

        if (mA11yOverlayLayer == null) {
            mA11yOverlayLayer =
                    b.setName("Accessibility Overlays").setParent(mSurfaceControl).build();
        } else {
            transaction.reparent(mA11yOverlayLayer, mSurfaceControl);
        }

        for (int i = 0; i < mDisplayMirrors.size(); i++) {
            mDisplayMirrors.get(i).recreateMirror(mSurfaceControl, transaction);
        }

        if (mAreClientRenderingLimitationsEnabled) {
            enableClientRenderingLimitations(transaction);
        }

        transaction
                .setLayerStack(mSurfaceControl, mDisplayId)
                .show(mSurfaceControl)
                .setLayer(mOverlayLayer, Integer.MAX_VALUE)
                .show(mOverlayLayer)
                .setLayer(mPointerOverlayLayer, getPointerOverlayLayerZOrder())
                .show(mPointerOverlayLayer)
                .setLayer(mInputOverlayLayer, Integer.MAX_VALUE - 1)
                .show(mInputOverlayLayer)
                .show(mPointerEventDispatcherOverlayLayer)
                .setLayer(mA11yOverlayLayer, Integer.MAX_VALUE - 2)
                .show(mA11yOverlayLayer);
    }

    private int getPointerOverlayLayerZOrder() {
        return mWmService.mPolicy.getWindowLayerFromTypeLw(TYPE_POINTER) * TYPE_LAYER_MULTIPLIER
                + TYPE_LAYER_OFFSET;
    }

    private void configurePointerEventDispatcherOverlayLayer(SurfaceControl.Transaction transaction,
            String name) {
        final var handle = new InputWindowHandle(
                new InputApplicationHandle(null, name, DEFAULT_DISPATCHING_TIMEOUT_MILLIS),
                mDisplayId);
        handle.name = name;
        handle.token = mPointerEventDispatcher.getToken();
        handle.layoutParamsType = WindowManager.LayoutParams.TYPE_SECURE_SYSTEM_OVERLAY;
        handle.dispatchingTimeoutMillis = DEFAULT_DISPATCHING_TIMEOUT_MILLIS;
        handle.ownerPid = WindowManagerService.MY_PID;
        handle.ownerUid = WindowManagerService.MY_UID;
        handle.scaleFactor = 1.0f;
        handle.replaceTouchableRegionWithCrop(null /* use this surface's bounds */);
        handle.inputConfig =
                InputConfig.NOT_FOCUSABLE | InputConfig.SPY | InputConfig.DO_NOT_PILFER;
        handle.setTrustedOverlay(transaction, mPointerEventDispatcherOverlayLayer, true);
        transaction
                .setInputWindowInfo(mPointerEventDispatcherOverlayLayer, handle)
                .setLayer(mPointerEventDispatcherOverlayLayer,
                        InputManager.INPUT_OVERLAY_POINTER_EVENT_DISPATCHER)
                .setCrop(mPointerEventDispatcherOverlayLayer, null /* crop to parent surface */);
    }

    DisplayRotationReversionController getRotationReversionController() {
        return mRotationReversionController;
    }

    boolean isReady() {
        // The display is ready when the system and the individual display are both ready.
        return mWmService.mDisplayReady && mDisplayReady;
    }

    boolean setInTouchMode(boolean inTouchMode) {
        if (mInTouchMode == inTouchMode) {
            return false;
        }
        mInTouchMode = inTouchMode;
        return true;
    }

    boolean isInTouchMode() {
        return mInTouchMode;
    }

    int getDisplayId() {
        return mDisplayId;
    }

    WindowToken getWindowToken(IBinder binder) {
        return mTokenMap.get(binder);
    }

    void addWindowToken(WindowToken token) {
        final DisplayContent dc = mWmService.mRoot.getWindowTokenDisplay(token);
        if (dc != null) {
            // We currently don't support adding a window token to the display if the display
            // already has the binder mapped to another token. If there is a use case for supporting
            // this moving forward we will either need to merge the WindowTokens some how or have
            // the binder map to a list of window tokens.
            throw new IllegalArgumentException("Can't map token=" + token + " to display="
                    + getName() + " already mapped to display=" + dc + " tokens=" + dc.mTokenMap);
        }
        if (token == null) {
            throw new IllegalArgumentException("Can't map null token to display=" + getName());
        }
        if (token.token == null) {
            throw new IllegalArgumentException("Can't map token=" + token + " to display="
                    + getName() + " binder is null");
        }

        mTokenMap.put(token.token, token);

        final var wallpaperToken = token.asWallpaperToken();
        if (wallpaperToken != null) {
            mWallpaperController.addWallpaperToken(wallpaperToken);
        }
        if (token.asActivityRecord() == null) {
            // Setting the mDisplayContent to the token is not needed: it is done by da.addChild
            // Add non-app token to container hierarchy on the display. App tokens are added through
            // the parent container managing them (e.g. Tasks).
            final DisplayArea.Tokens da = findAreaForToken(token).asTokens();
            da.addChild(token);
            setLayoutNeeded();
            mWmService.requestTraversal();
        }
    }

    WindowToken removeWindowToken(IBinder binder, boolean animateExit) {
        final WindowToken token = mTokenMap.remove(binder);
        if (token != null && token.asActivityRecord() == null) {
            token.setExiting(animateExit);
        }
        return token;
    }

    SurfaceControl addShellRoot(@NonNull IWindow client,
            @WindowManager.ShellRootLayer int shellRootLayer) {
        ShellRoot root = mShellRoots.get(shellRootLayer);
        if (root != null) {
            if (root.getClient() == client) {
                return root.getSurfaceControl();
            }
            root.clear();
            mShellRoots.remove(shellRootLayer);
        }
        root = new ShellRoot(client, this, shellRootLayer);
        SurfaceControl rootLeash = root.getSurfaceControl();
        if (rootLeash == null) {
            // Root didn't finish initializing, so don't add it.
            root.clear();
            return null;
        }
        mShellRoots.put(shellRootLayer, root);
        SurfaceControl out = new SurfaceControl(rootLeash, "DisplayContent.addShellRoot");
        return out;
    }

    void removeShellRoot(int windowType) {
        synchronized(mWmService.mGlobalLock) {
            ShellRoot root = mShellRoots.get(windowType);
            if (root == null) {
                return;
            }
            root.clear();
            mShellRoots.remove(windowType);
        }
    }

    void setRemoteInsetsController(IDisplayWindowInsetsController controller) {
        if (mRemoteInsetsControlTarget != null) {
            mRemoteInsetsControlTarget.mRemoteInsetsController.asBinder().unlinkToDeath(
                    mRemoteInsetsDeath, 0);
            mRemoteInsetsControlTarget = null;
        }
        if (controller != null) {
            try {
                controller.asBinder().linkToDeath(mRemoteInsetsDeath, 0);
                mRemoteInsetsControlTarget = new RemoteInsetsControlTarget(controller);
            } catch (RemoteException e) {
                return;
            }
        }
    }

    /** Changes the display the input window token is housed on to this one. */
    void reParentWindowToken(WindowToken token) {
        final DisplayContent prevDc = token.getDisplayContent();
        if (prevDc == this) {
            return;
        }
        if (prevDc != null) {
            if (prevDc.mTokenMap.remove(token.token) != null && token.asActivityRecord() == null) {
                // Removed the token from the map, but made sure it's not an app token before
                // removing from parent.
                token.getParent().removeChild(token);
            }
        }

        addWindowToken(token);

        if (mWmService.mAccessibilityController.hasCallbacks()) {
            final int prevDisplayId = prevDc != null ? prevDc.getDisplayId() : INVALID_DISPLAY;
            mWmService.mAccessibilityController.onSomeWindowResizedOrMoved(prevDisplayId,
                    getDisplayId());
        }
    }

    void removeAppToken(IBinder binder) {
        final WindowToken token = removeWindowToken(binder, true /* animateExit */);
        if (token == null) {
            Slog.w(TAG_WM, "removeAppToken: Attempted to remove non-existing token: " + binder);
            return;
        }

        final ActivityRecord activity = token.asActivityRecord();

        if (activity == null) {
            Slog.w(TAG_WM, "Attempted to remove non-App token: " + binder + " token=" + token);
            return;
        }

        activity.onRemovedFromDisplay();
        if (activity == mFixedRotationLaunchingApp) {
            // Make sure the states of associated tokens are also cleared.
            activity.finishFixedRotationTransform();
            setFixedRotationLaunchingAppUnchecked(null);
        }
    }

    @Override
    public Display getDisplay() {
        return mDisplay;
    }

    DisplayInfo getDisplayInfo() {
        return mDisplayInfo;
    }

    DisplayMetrics getDisplayMetrics() {
        return mDisplayMetrics;
    }

    DisplayPolicy getDisplayPolicy() {
        return mDisplayPolicy;
    }

    @Override
    public DisplayRotation getDisplayRotation() {
        return mDisplayRotation;
    }

    InsetsStateController getInsetsStateController() {
        return mInsetsStateController;
    }

    InsetsPolicy getInsetsPolicy() {
        return mInsetsPolicy;
    }

    @Rotation
    int getRotation() {
        return mDisplayRotation.getRotation();
    }

    @ScreenOrientation
    int getLastOrientation() {
        return mDisplayRotation.getLastOrientation();
    }

    void reconfigureDisplayLocked() {
        if (!isReady()) {
            return;
        }
        configureDisplayPolicy();
        setLayoutNeeded();

        boolean configChanged = updateOrientation();
        final Configuration currentDisplayConfig = getConfiguration();
        mTmpConfiguration.setTo(currentDisplayConfig);
        computeScreenConfiguration(mTmpConfiguration);
        final int changes = currentDisplayConfig.diff(mTmpConfiguration);
        configChanged |= changes != 0;

        if (configChanged) {
            mWaitingForConfig = true;
            if (mLastHasContent && !mTransitionController.isFlushing()) {
                final Rect startBounds = currentDisplayConfig.windowConfiguration.getBounds();
                final Rect endBounds = mTmpConfiguration.windowConfiguration.getBounds();
                final ActionChain chain = mAtmService.mChainTracker.startTransit("recfgDisp");
                if (!chain.isCollecting()) {
                    final TransitionRequestInfo.DisplayChange change;
                    if (com.android.graphics.surfaceflinger.flags.Flags.modesetMultiDisplay()) {
                        final DisplayAreaInfo displayAreaInfo = mDisplayContent
                                        .getDisplayAreaInfo();
                        displayAreaInfo.configuration.setTo(mTmpConfiguration);
                        change = new TransitionRequestInfo.DisplayChange(displayAreaInfo);
                    } else {
                        change = new TransitionRequestInfo.DisplayChange(mDisplayId);
                        change.setEndAbsBounds(endBounds);
                    }
                    change.setStartAbsBounds(startBounds);
                    requestChangeTransition(changes, change, chain);
                } else {
                    final Transition transition = chain.getTransition();
                    transition.setKnownConfigChanges(this, changes);
                    // A collecting transition is existed. The sync method must be set before
                    // collecting this display, so WindowState#prepareSync can use the sync method.
                    mTransitionController.setDisplaySyncMethod(startBounds, endBounds, this);
                    collectDisplayChange(transition);
                }
                mAtmService.mChainTracker.endPartial();
            }
            if (!mSetIgnoreOrientationRequest
                    && (changes & ActivityInfo.CONFIG_WINDOW_CONFIGURATION) != 0) {
                // Update new size for the rotated activities, if any.
                applyFixedRotationForNonTopVisibleActivityIfNeeded();
            }
            if (!sendNewConfiguration()) {
                // If config resolution didn't take place and the new config wasn't sent, at least,
                // make sure that full config is resolved; this is important cause display change
                // signals sent to Shell could rely on the new config for the latest updates.
                updateDisplayOverrideConfigurationLocked(mTmpConfiguration,
                        null /* starting */, true /* deferResume */);
            }
        }

        mWmService.mWindowPlacerLocked.performSurfacePlacement();
    }

    /** Returns {@code true} if the display configuration is changed. */
    boolean sendNewConfiguration() {
        if (!isReady()) {
            return false;
        }
        if (mRemoteDisplayChangeController.isWaitingForRemoteDisplayChange()) {
            return false;
        }

        final Transition.ReadyCondition displayConfig = mTransitionController.isCollecting()
                ? new Transition.ReadyCondition("displayConfig", this, true /* newTrockerOnly */)
                : null;
        if (displayConfig != null) {
            mTransitionController.waitFor(displayConfig);
        } else if (mLastHasContent) {
            Slog.d(TAG, "Direct invocation of sendNewConfiguration: " + this);
        }
        final boolean configUpdated = updateDisplayOverrideConfigurationLocked();
        if (displayConfig != null) {
            displayConfig.meet();
        }
        if (configUpdated) {
            return true;
        }

        // The display configuration doesn't change. If there is a launching transformed app, that
        // means its request to change display configuration has been discarded, then it should
        // respect to the current configuration of display.
        clearFixedRotationLaunchingApp();

        // Something changed (E.g. device rotation), but no configuration update is needed.
        // E.g. changing device rotation by 180 degrees. Go ahead and perform surface placement to
        // unfreeze the display since we froze it when the rotation was updated in
        // DisplayContent#updateRotationUnchecked.
        if (mWaitingForConfig) {
            mWaitingForConfig = false;
            setLayoutNeeded();
            mWmService.mWindowPlacerLocked.performSurfacePlacement();
        }
        return false;
    }

    @Override
    boolean onDescendantOrientationChanged(@Nullable WindowContainer requestingContainer) {
        final Configuration config = updateOrientationAndComputeConfig(false /* forceUpdate */);
        // If display rotation class tells us that it doesn't consider app requested orientation,
        // this display won't rotate just because of an app changes its requested orientation. Thus
        // it indicates that this display chooses not to handle this request.
        final int orientation = requestingContainer != null
                ? requestingContainer.getOverrideOrientation()
                : SCREEN_ORIENTATION_UNSET;
        final boolean handled = handlesOrientationChangeFromDescendant(orientation);
        if (config == null) {
            return handled;
        }

        if (handled && requestingContainer instanceof ActivityRecord) {
            final ActivityRecord activityRecord = (ActivityRecord) requestingContainer;
            final boolean kept = updateDisplayOverrideConfigurationLocked(config, activityRecord,
                    false /* deferResume */);
            if (!kept) {
                mRootWindowContainer.resumeFocusedTasksTopActivities();
            }
        } else {
            // We have a new configuration to push so we need to update ATMS for now.
            // TODO: Clean up display configuration push between ATMS and WMS after unification.
            updateDisplayOverrideConfigurationLocked(config, null /* starting */,
                    false /* deferResume */);
        }
        return handled;
    }

    @Override
    boolean handlesOrientationChangeFromDescendant(@ScreenOrientation int orientation) {
        return !shouldIgnoreOrientationRequest(orientation)
                && !getDisplayRotation().isFixedToUserRotation();
    }

    /**
     * Determine the new desired orientation of this display.
     *
     * @see #getOrientation()
     * @return {@code true} if the orientation is changed and the caller should call
     *         {@link #sendNewConfiguration} if the method returns {@code true}.
     */
    boolean updateOrientation() {
        return updateOrientation(false /* forceUpdate */);
    }

    /**
     * Update orientation of the display, returning a non-null new Configuration if it has
     * changed from the current orientation. If a non-null configuration is returned, someone must
     * request a change transition or call {@link #sendNewConfiguration}.
     *
     * @param forceUpdate See {@link DisplayRotation#updateRotationUnchecked(boolean)}
     */
    Configuration updateOrientationAndComputeConfig(boolean forceUpdate) {
        if (!mDisplayReady) {
            return null;
        }

        Configuration config = null;
        if (updateOrientation(forceUpdate)) {
            config = new Configuration();
            computeScreenConfiguration(config);
        }

        return config;
    }

    private int getMinimalTaskSizeDp() {
        final Resources res = getDisplayUiContext().getResources();
        final TypedValue value = new TypedValue();
        res.getValue(R.dimen.default_minimal_size_resizable_task, value, true /* resolveRefs */);
        final int valueUnit = ((value.data >> COMPLEX_UNIT_SHIFT) & COMPLEX_UNIT_MASK);
        if (value.type != TypedValue.TYPE_DIMENSION || valueUnit != COMPLEX_UNIT_DIP) {
            throw new IllegalArgumentException(
                "Resource ID #0x" + Integer.toHexString(R.dimen.default_minimal_size_resizable_task)
                    + " is not in valid type or unit");
        }
        return (int) TypedValue.complexToFloat(value.data);
    }

    @Nullable
    private ActivityRecord getTopActivityFollowingBehindOrientation() {
        final ActivityRecord top = topRunningActivity();
        if (top != null) {
            final int orientation = top.getRequestedOrientation();
            if ((orientation == SCREEN_ORIENTATION_UNSPECIFIED && !top.providesOrientation())
                    || (orientation == ActivityInfo.SCREEN_ORIENTATION_BEHIND)) {
                return top;
            }
        }
        return null;
    }

    private boolean updateOrientation(boolean forceUpdate) {
        final WindowContainer prevOrientationSource = mLastOrientationSource;
        final int orientation = getOrientation();
        // The last orientation source is valid only after getOrientation.
        final WindowContainer orientationSource = getLastOrientationSource();
        if (orientationSource != prevOrientationSource
                && mRotationReversionController.isRotationReversionEnabled()) {
            mRotationReversionController.updateForNoSensorOverride();
        }
        final ActivityRecord r =
                orientationSource != null ? orientationSource.asActivityRecord() : null;
        if (r != null) {
            // The orientation source may not be the top if it uses SCREEN_ORIENTATION_BEHIND,
            // or it is a translucent SCREEN_ORIENTATION_UNSPECIFIED activity.
            ActivityRecord topCandidate = r;
            if (r != mFocusedApp && !r.isOnTop()) {
                final ActivityRecord topFollowBehind = getTopActivityFollowingBehindOrientation();
                if (topFollowBehind != null) {
                    topCandidate = topFollowBehind;
                }
            }
            if (handleTopActivityLaunchingInDifferentOrientation(
                    topCandidate, r, true /* checkOpening */, ROTATION_UNDEFINED)) {
                // Display orientation should be deferred until the top fixed rotation is finished.
                return false;
            }
        }
        return mDisplayRotation.updateOrientation(orientation, forceUpdate);
    }

    @Nullable
    private ActivityRecord getLastOrientationSourceApp() {
        final WindowContainer<?> orientationSrc = getLastOrientationSource();
        return orientationSrc != null ? orientationSrc.asActivityRecord() : null;
    }

    /**
     * This is called when the display rotation is changed. If the current top activity which
     * decides the display orientation is not opaque, all non-top visible activities with
     * different fixed orientations will still keep their original appearances.
     */
    void applyFixedRotationForNonTopVisibleActivityIfNeeded() {
        if (getIgnoreOrientationRequest()) {
            return;
        }
        final ActivityRecord orientationSrcApp = getLastOrientationSourceApp();
        if (orientationSrcApp == null || orientationSrcApp.fillsParent()) {
            return;
        }
        final int topOrientation = orientationSrcApp.getRequestedOrientation();
        if (topOrientation == SCREEN_ORIENTATION_UNSPECIFIED
                || topOrientation == SCREEN_ORIENTATION_LOCKED) {
            return;
        }
        forAllActivities(ar -> {
            if (!ar.isVisibleRequested()) {
                return true;
            }
            if (!Flags.animateNonTopRotationChange() || ar != orientationSrcApp) {
                applyFixedRotationForNonTopVisibleActivityIfNeeded(ar, topOrientation);
            }
            return false;
        }, true /* traverseTopToBottom */);
    }

    /**
     * This is called when a non-top activity becomes visible. Such when moving a task which
     * contains 2 activities with different fixed orientations, and if the top one is translucent,
     * then the bottom one will apply the fixed rotation transform for its orientation.
     */
    void applyFixedRotationForNonTopVisibleActivityIfNeeded(@NonNull ActivityRecord ar) {
        if (getIgnoreOrientationRequest()) {
            return;
        }
        final ActivityRecord orientationSrcApp = getLastOrientationSourceApp();
        if (orientationSrcApp == null) {
            return;
        }
        if (Flags.animateNonTopRotationChange()
                && mTransitionController.isTransientLaunch(orientationSrcApp)) {
            // Transient launch won't affect display orientation.
            return;
        }
        final int topOrientation = orientationSrcApp.getRequestedOrientation();
        if (topOrientation != SCREEN_ORIENTATION_LOCKED) {
            applyFixedRotationForNonTopVisibleActivityIfNeeded(ar, topOrientation);
        }
    }

    /**
     * If the given visible activity uses a different fixed orientation than the current top, the
     * fixed rotation transform will be applied to respect its requested appearance.
     */
    private void applyFixedRotationForNonTopVisibleActivityIfNeeded(@NonNull ActivityRecord ar,
            @ActivityInfo.ScreenOrientation int topOrientation) {
        if (ar.inMultiWindowMode() || ar.getTask().inMultiWindowMode()) {
            return;
        }
        int orientation = ar.getRequestedOrientation();
        if (orientation == ActivityInfo.SCREEN_ORIENTATION_BEHIND) {
            final ActivityRecord nextCandidate = getActivityBelowForDefiningOrientation(ar);
            if (nextCandidate != null) {
                orientation = nextCandidate.getRequestedOrientation();
            }
        }
        if (Flags.animateNonTopRotationChange()) {
            if (orientation == topOrientation || !ActivityInfo.isFixedOrientation(orientation)) {
                if (mFixedRotationLaunchingApp != null) {
                    // Reuse the transform if the non-top activity has the same orientation as
                    // the rotated launching top.
                    if (!ar.isVisible()) {
                        ar.linkFixedRotationTransform(mFixedRotationLaunchingApp);
                    } else if (mFixedRotationLaunchingApp.getWindowConfiguration().getRotation()
                            != ar.getWindowConfiguration().getRotation()) {
                        mTransitionController.collect(ar);
                        mTransitionController.collectVisibleChange(ar);
                        ar.linkFixedRotationTransform(mFixedRotationLaunchingApp);
                    }
                }
                return;
            }
        } else if (orientation == topOrientation || orientation == SCREEN_ORIENTATION_UNSPECIFIED) {
            if (mFixedRotationLaunchingApp != null) {
                // Reuse the transform if the non-top-visible activity has the same orientation as
                // the rotated launching top.
                ar.linkFixedRotationTransform(mFixedRotationLaunchingApp);
            }
            return;
        }
        if (ar.getRequestedConfigurationOrientation() == ORIENTATION_UNDEFINED) {
            return;
        }
        final int displayRotation = getRotation();
        final int rotation = mDisplayRotation.rotationForOrientation(orientation, displayRotation);
        final DisplayFrames rotatedFrames = ar.getFixedRotationTransformDisplayFrames();
        if (rotation == displayRotation && (rotatedFrames == null || (rotatedFrames.mWidth
                == mDisplayFrames.mWidth && rotatedFrames.mHeight == mDisplayFrames.mHeight))) {
            return;
        }
        startFixedRotationTransform(ar, rotation);
        final WindowState wallpaperTarget = mWallpaperController.getWallpaperTarget();
        if (wallpaperTarget != null && wallpaperTarget.mActivityRecord == ar) {
            final WindowState wp = mWallpaperController.getTopVisibleWallpaper();
            if (wp != null) {
                wp.mToken.linkFixedRotationTransform(ar);
            }
        }
    }

    @Override
    boolean isSyncFinished(BLASTSyncEngine.SyncGroup group) {
        // Do not consider children because if they are requested to be synced, they should be
        // added to sync group explicitly.
        return !mRemoteDisplayChangeController.isWaitingForRemoteDisplayChange();
    }

    /**
     * Returns a valid rotation if the activity can use different orientation than the display.
     * Otherwise {@link android.app.WindowConfiguration#ROTATION_UNDEFINED}.
     */
    @Rotation
    int rotationForActivityInDifferentOrientation(@NonNull ActivityRecord r) {
        if (mTransitionController.useShellTransitionsRotation()) {
            return ROTATION_UNDEFINED;
        }
        int activityOrientation = r.getOverrideOrientation();
        if (!WindowManagerService.ENABLE_FIXED_ROTATION_TRANSFORM
                || shouldIgnoreOrientationRequest(activityOrientation)) {
            return ROTATION_UNDEFINED;
        }
        if (activityOrientation == ActivityInfo.SCREEN_ORIENTATION_BEHIND) {
            final ActivityRecord nextCandidate = getActivityBelowForDefiningOrientation(r);
            if (nextCandidate != null) {
                r = nextCandidate;
                activityOrientation = r.getOverrideOrientation();
            }
        }
        if (activityOrientation == SCREEN_ORIENTATION_UNSPECIFIED && !r.providesOrientation()) {
            return ROTATION_UNDEFINED;
        }
        if (r.inMultiWindowMode() || r.getRequestedConfigurationOrientation(true /* forDisplay */,
                activityOrientation) == getConfiguration().orientation) {
            return ROTATION_UNDEFINED;
        }
        final int currentRotation = getRotation();
        final int rotation = mDisplayRotation.rotationForOrientation(activityOrientation,
                currentRotation);
        if (rotation == currentRotation) {
            return ROTATION_UNDEFINED;
        }
        return rotation;
    }

    boolean handleTopActivityLaunchingInDifferentOrientation(@NonNull ActivityRecord r,
            boolean checkOpening, int knownRotation) {
        return handleTopActivityLaunchingInDifferentOrientation(r, r, checkOpening, knownRotation);
    }

    /**
     * We need to keep display rotation fixed for a while when the activity in different orientation
     * is launching until the launch animation is done to avoid showing the previous activity
     * inadvertently in a wrong orientation.
     *
     * @param r The launching activity which may change display orientation.
     * @param orientationSrc It may be different from {@code r} if the launching activity uses
     *                       "behind" orientation.
     * @param checkOpening Whether to check if the activity is animating by transition. Set to
     *                     {@code true} if the caller is not sure whether the activity is launching.
     * @param knownRotation The rotation to apply. Usually ROTATION_UNDEFINED to calculate it from
     *                      {@code orientationSrc}, unless a specific rotation (e.g. from a task
     *                      snapshot) is already known.
     * @return {@code true} if the fixed rotation is started.
     */
    private boolean handleTopActivityLaunchingInDifferentOrientation(@NonNull ActivityRecord r,
            @NonNull ActivityRecord orientationSrc, boolean checkOpening, int knownRotation) {
        if (!WindowManagerService.ENABLE_FIXED_ROTATION_TRANSFORM) {
            return false;
        }
        if (r.isFinishingFixedRotationTransform()) {
            return false;
        }
        if (r.hasFixedRotationTransform()) {
            if (mFixedRotationLaunchingApp == null) {
                // It could be finishing the previous top translucent activity, and the next fixed
                // orientation activity becomes the current top.
                setFixedRotationLaunchingAppUnchecked(r,
                        r.getWindowConfiguration().getDisplayRotation());
                // If there is no collecting transition, return false to let updateOrientation
                // check if there should be a display orientation change transition to consume the
                // fixed rotation launching app.
                return mTransitionController.isCollecting();
            }
            // It has been set and not yet finished.
            return true;
        }
        if (r.isReportedDrawn()) {
            // It is late for a drawn app. Either this is already a stable state or it needs
            // a rotation animation to handle the change.
            return false;
        }
        if (checkOpening) {
            if (!mTransitionController.isCollecting(r)) {
                // Apply normal rotation animation in case the activity changes requested
                // orientation without activity switch.
                return false;
            }
            if (r.isState(RESUMED) && !r.getTask().mInResumeTopActivity) {
                // If the activity is executing or has done the lifecycle callback, use normal
                // rotation animation so the display info can be updated immediately (see
                // updateDisplayAndOrientation). This prevents a compatibility issue such as
                // calling setRequestedOrientation in Activity#onCreate and then get display info.
                // If fixed rotation is applied, the display rotation will still be the old one,
                // unless the client side gets the rotation again after the adjustments arrive.
                return false;
            }
        } else if (r != topRunningActivity()) {
            // If the transition has not started yet, the activity must be the top.
            return false;
        }
        if (mLastWallpaperVisible && r.windowsCanBeWallpaperTarget()
                && !mTransitionController.isTransientLaunch(r)) {
            // Use normal rotation animation for orientation change of visible wallpaper if recents
            // animation is not running (it may be swiping to home).
            return false;
        }
        final int rotation = knownRotation == ROTATION_UNDEFINED
                ? rotationForActivityInDifferentOrientation(orientationSrc)
                : knownRotation;
        if (rotation == ROTATION_UNDEFINED) {
            // The display rotation won't be changed by current top activity. The client side
            // adjustments of previous rotated activity should be cleared earlier. Otherwise if
            // the current top is in the same process, it may get the rotated state. The transform
            // will be cleared later with transition callback to ensure smooth animation.
            return false;
        }
        if (!r.getDisplayArea().matchParentBounds()) {
            // Because the fixed rotated configuration applies to activity directly, if its parent
            // has it own policy for bounds, the activity bounds based on parent is unknown.
            return false;
        }

        setFixedRotationLaunchingApp(r, rotation);
        return true;
    }

    /** Returns {@code true} if the top activity is transformed with the new rotation of display. */
    boolean hasTopFixedRotationLaunchingApp() {
        return mFixedRotationLaunchingApp != null;
    }

    /** It usually means whether the recents activity is launching with a different rotation. */
    boolean hasFixedRotationTransientLaunch() {
        return mFixedRotationLaunchingApp != null
                && mTransitionController.isTransientLaunch(mFixedRotationLaunchingApp);
    }

    boolean isFixedRotationLaunchingApp(ActivityRecord r) {
        return mFixedRotationLaunchingApp == r;
    }

    @VisibleForTesting
    @Nullable AsyncRotationController getAsyncRotationController() {
        return mAsyncRotationController;
    }

    void setFixedRotationLaunchingAppUnchecked(@Nullable ActivityRecord r) {
        setFixedRotationLaunchingAppUnchecked(r, ROTATION_UNDEFINED);
    }

    void setFixedRotationLaunchingAppUnchecked(@Nullable ActivityRecord r, int rotation) {
        if (mFixedRotationLaunchingApp == null && r != null) {
            mWmService.mDisplayNotificationController.dispatchFixedRotationStarted(this, rotation);
            // Delay the hide animation to avoid blinking by clicking navigation bar that may
            // toggle fixed rotation in a short time.
            final boolean shouldDebounce = mTransitionController.isTransientLaunch(r);
            startAsyncRotation(shouldDebounce);
        } else if (mFixedRotationLaunchingApp != null && r == null) {
            mWmService.mDisplayNotificationController.dispatchFixedRotationFinished(this);
            // Keep async rotation controller if the next transition of display is requested.
            if (!mTransitionController.hasCollectingRotationChange(this, getRotation())) {
                finishAsyncRotationIfPossible();
            }
        }
        mFixedRotationLaunchingApp = r;
    }

    /**
     * Sets the provided record to {@link #mFixedRotationLaunchingApp} if possible to apply fixed
     * rotation transform to it and indicate that the display may be rotated after it is launched.
     */
    void setFixedRotationLaunchingApp(@NonNull ActivityRecord r, @Rotation int rotation) {
        final ActivityRecord prevRotatedLaunchingApp = mFixedRotationLaunchingApp;
        if (prevRotatedLaunchingApp == r
                && r.getWindowConfiguration().getRotation() == rotation) {
            // The given launching app and target rotation are the same as the existing ones.
            return;
        }
        if (prevRotatedLaunchingApp != null
                && prevRotatedLaunchingApp.getWindowConfiguration().getRotation() == rotation
                // It is animating so we can expect there will have a transition callback.
                && prevRotatedLaunchingApp.inTransition()) {
            // It may be the case that multiple activities launch consecutively. Because their
            // rotation are the same, the transformed state can be shared to avoid duplicating
            // the heavy operations. This also benefits that the states of multiple activities
            // are handled together.
            r.linkFixedRotationTransform(prevRotatedLaunchingApp);
            // Only update the record for normal activity so the display orientation can be
            // updated when the transition is done if it becomes the top.
            setFixedRotationLaunchingAppUnchecked(r, rotation);
            return;
        }

        if (!r.hasFixedRotationTransform()) {
            startFixedRotationTransform(r, rotation);
        }
        setFixedRotationLaunchingAppUnchecked(r, rotation);
        if (prevRotatedLaunchingApp != null) {
            prevRotatedLaunchingApp.finishFixedRotationTransform();
        }
    }

    /**
     * Continue updating the orientation change of display if it was deferred by a top activity
     * launched in a different orientation.
     */
    void continueUpdateOrientationForDiffOrienLaunchingApp() {
        if (mFixedRotationLaunchingApp == null) {
            return;
        }
        // Update directly because the app which will change the orientation of display is ready.
        if (mDisplayRotation.updateOrientation(getOrientation(), false /* forceUpdate */)) {
            // If a transition is collecting, let the transition apply the rotation change on
            // display thread. See Transition#shouldApplyOnDisplayThread().
            if (!mTransitionController.isCollecting(this)) {
                sendNewConfiguration();
            }
            return;
        }
        if (mRemoteDisplayChangeController.isWaitingForRemoteDisplayChange()) {
            // There is pending display change to apply.
            return;
        }
        // The orientation of display is not changed.
        clearFixedRotationLaunchingApp();
    }

    /**
     * Clears the {@link #mFixedRotationLaunchingApp} without applying rotation to display. It is
     * used when the display won't rotate (e.g. the orientation from sensor has updated again before
     * applying rotation to display) but the launching app has been transformed. So the record need
     * to be cleared and restored to stop using seamless rotation and rotated configuration.
     */
    private void clearFixedRotationLaunchingApp() {
        if (mFixedRotationLaunchingApp == null) {
            return;
        }
        mFixedRotationLaunchingApp.finishFixedRotationTransform();
        setFixedRotationLaunchingAppUnchecked(null);
    }

    private void startFixedRotationTransform(WindowToken token, int rotation) {
        mTmpConfiguration.unset();
        final DisplayInfo info = computeScreenConfiguration(mTmpConfiguration, rotation);
        final DisplayCutout cutout = calculateDisplayCutoutForRotation(rotation);
        final RoundedCorners roundedCorners = calculateRoundedCornersForRotation(rotation);
        final PrivacyIndicatorBounds indicatorBounds =
                calculatePrivacyIndicatorBoundsForRotation(rotation);
        final DisplayShape displayShape = calculateDisplayShapeForRotation(rotation);
        final DisplayFrames displayFrames = new DisplayFrames(new InsetsState(), info,
                cutout, roundedCorners, indicatorBounds, displayShape);
        token.applyFixedRotationTransform(info, displayFrames, mTmpConfiguration);
    }

    /**
     * If the provided {@link ActivityRecord} can be displayed in an orientation different from the
     * display's, it will be rotated to match its requested orientation.
     *
     * @see #rotationForActivityInDifferentOrientation(ActivityRecord).
     * @see WindowToken#applyFixedRotationTransform(DisplayInfo, DisplayFrames, Configuration)
     */
    void rotateInDifferentOrientationIfNeeded(ActivityRecord activityRecord) {
        int rotation = rotationForActivityInDifferentOrientation(activityRecord);
        if (rotation != ROTATION_UNDEFINED) {
            startFixedRotationTransform(activityRecord, rotation);
        }
    }

    /** Returns {@code true} if the decided new rotation has not applied to configuration yet. */
    boolean isRotationChanging() {
        return mDisplayRotation.getRotation() != getWindowConfiguration().getRotation();
    }

    private void startAsyncRotationIfNeeded() {
        if (isRotationChanging()) {
            startAsyncRotation(false /* shouldDebounce */);
        }
    }

    /**
     * Starts the hide animation for the windows which will be rotated seamlessly.
     *
     * @return {@code true} if the animation is executed right now.
     */
    private boolean startAsyncRotation(boolean shouldDebounce) {
        if (shouldDebounce) {
            mWmService.mH.postDelayed(() -> {
                synchronized (mWmService.mGlobalLock) {
                    if (mFixedRotationLaunchingApp != null
                            && startAsyncRotation(false /* shouldDebounce */)) {
                        // Apply the transaction so the animation leash can take effect immediately.
                        getPendingTransaction().apply();
                    }
                }
            }, FIXED_ROTATION_HIDE_ANIMATION_DEBOUNCE_DELAY_MS);
            return false;
        }
        if (mAsyncRotationController == null) {
            mAsyncRotationController = new AsyncRotationController(this);
            mAsyncRotationController.start();
            return true;
        }
        return false;
    }

    /** Re-show the previously hidden windows if all seamless rotated windows are done. */
    void finishAsyncRotationIfPossible() {
        final AsyncRotationController controller = mAsyncRotationController;
        if (controller != null) {
            controller.completeAll();
            mAsyncRotationController = null;
        }
    }

    /** Shows the given window which may be hidden for screen rotation. */
    void finishAsyncRotation(WindowToken windowToken) {
        final AsyncRotationController controller = mAsyncRotationController;
        if (controller != null && controller.completeRotation(windowToken)) {
            mAsyncRotationController = null;
        }
    }

    void notifyInsetsChanged(Consumer<WindowState> dispatchInsetsChanged) {
        if (mFixedRotationLaunchingApp != null) {
            // The insets state of fixed rotation app is a rotated copy. Make sure the visibilities
            // of insets sources are consistent with the latest state.
            final InsetsState rotatedState =
                    mFixedRotationLaunchingApp.getFixedRotationTransformInsetsState();
            if (rotatedState != null) {
                final InsetsState state = mInsetsStateController.getRawInsetsState();
                InsetsState.traverse(rotatedState, state, COPY_SOURCE_VISIBILITY);
            }
        }
        forAllWindows(dispatchInsetsChanged, true /* traverseTopToBottom */);
        if (mRemoteInsetsControlTarget != null) {
            mRemoteInsetsControlTarget.notifyInsetsChanged();
        }
        // In Accessibility side, we need to know what magnification mode is activated while IME
        // is opened for logging metrics.
        if (mWmService.mAccessibilityController.hasCallbacks()) {
            final boolean isImeShow = mImeControlTarget != null
                    && mImeControlTarget.isRequestedVisible(ime());
            mWmService.mAccessibilityController.updateImeVisibilityIfNeeded(mDisplayId, isImeShow);
        }
    }

    /**
     * Update rotation of the display.
     *
     * @return {@code true} if the rotation has been changed.  In this case YOU MUST CALL
     *         {@link #sendNewConfiguration} TO UNFREEZE THE SCREEN unless using Shell transitions.
     */
    boolean updateRotationUnchecked() {
        return mDisplayRotation.updateRotationUnchecked(false /* forceUpdate */);
    }

    /**
     * @see DisplayWindowPolicyController#canShowTasksInHostDeviceRecents()
     */
    boolean canShowTasksInHostDeviceRecents() {
        if (mDwpcHelper == null) {
            return true;
        }
        return mDwpcHelper.canShowTasksInHostDeviceRecents();
    }

    /**
     * @see DisplayWindowPolicyController#getCustomHomeComponent() ()
     */
    @Nullable ComponentName getCustomHomeComponent() {
        if (!isHomeSupported() || mDwpcHelper == null) {
            return null;
        }
        return mDwpcHelper.getCustomHomeComponent();
    }

    /**
     * Applies the rotation transaction. This must be called after {@link #updateRotationUnchecked}
     * (if it returned {@code true}) to actually finish the rotation.
     *
     * @param oldRotation the rotation we are coming from.
     * @param rotation the rotation to apply.
     */
    private void applyRotation(final int oldRotation, final int rotation) {
        mDisplayRotation.applyCurrentRotation(rotation);

        // We need to update our screen size information to match the new rotation. If the rotation
        // has actually changed then this method will return true and, according to the comment at
        // the top of the method, the caller is obligated to call computeNewConfigurationLocked().
        // By updating the Display info here it will be available to
        // #computeScreenConfiguration() later.
        updateDisplayAndOrientation(null /* outConfig */);

        // Before setDisplayProjection is applied by the start transaction of transition,
        // set the transform hint to avoid using surface in old rotation.
        setFixedTransformHint(getPendingTransaction(), mSurfaceControl, rotation);
        // The sync transaction should already contains setDisplayProjection, so unset the
        // hint to restore the natural state when the transaction is applied.
        getSyncTransaction().unsetFixedTransformHint(mSurfaceControl);

        scheduleAnimation();

        mWmService.mRotationWatcherController.dispatchDisplayRotationChange(mDisplayId, rotation);
    }

    void setFixedTransformHint(Transaction t, SurfaceControl sc, int rotation) {
        t.setFixedTransformHint(sc, (rotation + mDisplayInfo.installOrientation) % 4);
    }

    void configureDisplayPolicy() {
        mRootWindowContainer.updateDisplayImePolicyCache();
        mDisplayPolicy.updateConfigurationAndScreenSizeDependentBehaviors();
        mDisplayRotation.configure(mBaseDisplayWidth, mBaseDisplayHeight);
    }

    /**
     * Update {@link #mDisplayInfo} and other internal variables when display is rotated or config
     * changed.
     * Do not call if {@link WindowManagerService#mDisplayReady} == false.
     */
    private DisplayInfo updateDisplayAndOrientation(Configuration outConfig) {
        // Use the effective "visual" dimensions based on current rotation
        final int rotation = getRotation();
        final boolean rotated = (rotation == ROTATION_90 || rotation == ROTATION_270);
        final int dw = rotated ? mBaseDisplayHeight : mBaseDisplayWidth;
        final int dh = rotated ? mBaseDisplayWidth : mBaseDisplayHeight;

        // Update application display metrics.
        final DisplayCutout displayCutout = calculateDisplayCutoutForRotation(rotation);
        final RoundedCorners roundedCorners = calculateRoundedCornersForRotation(rotation);
        final DisplayShape displayShape = calculateDisplayShapeForRotation(rotation);

        mDisplayInfo.rotation = rotation;
        mDisplayInfo.logicalWidth = dw;
        mDisplayInfo.logicalHeight = dh;
        mDisplayInfo.logicalDensityDpi = mBaseDisplayDensity;
        mDisplayInfo.physicalXDpi = mBaseDisplayPhysicalXDpi;
        mDisplayInfo.physicalYDpi = mBaseDisplayPhysicalYDpi;
        mDisplayInfo.appWidth = dw;
        mDisplayInfo.appHeight = dh;
        if (isDefaultDisplay) {
            mDisplayInfo.getLogicalMetrics(mRealDisplayMetrics,
                    CompatibilityInfo.DEFAULT_COMPATIBILITY_INFO, null);
        }
        mDisplayInfo.displayCutout = displayCutout.isEmpty() ? null : displayCutout;
        mDisplayInfo.roundedCorners = roundedCorners;
        mDisplayInfo.displayShape = displayShape;
        mDisplayInfo.getAppMetrics(mDisplayMetrics);
        if (mDisplayScalingDisabled) {
            mDisplayInfo.flags |= Display.FLAG_SCALING_DISABLED;
        } else {
            mDisplayInfo.flags &= ~Display.FLAG_SCALING_DISABLED;
        }

        computeSizeRanges(mDisplayInfo, rotated, dw, dh, mDisplayMetrics.density, outConfig,
                false /* overrideConfig */);

        setDisplayInfoOverride();

        if (isDefaultDisplay) {
            mCompatibleScreenScale = CompatibilityInfo.computeCompatibleScaling(mDisplayMetrics,
                    mCompatDisplayMetrics);
        }

        onDisplayInfoChanged();

        return mDisplayInfo;
    }

    /**
     * Sets the current DisplayInfo in DisplayContent as an override to DisplayManager
     */
    private void setDisplayInfoOverride() {
        mWmService.mDisplayManagerInternal.setDisplayInfoOverrideFromWindowManager(mDisplayId,
                mDisplayInfo);

        if (mLastDisplayInfoOverride == null) {
            mLastDisplayInfoOverride = new DisplayInfo();
        }

        mLastDisplayInfoOverride.copyFrom(mDisplayInfo);
    }

    DisplayCutout calculateDisplayCutoutForRotation(int rotation) {
        return mDisplayCutoutCache.getOrCompute(
                mIsSizeForced ? mBaseDisplayCutout : mInitialDisplayCutout, rotation)
                        .getDisplayCutout();
    }

    InsetsState getInsetsStateForRotation(int rotation) {
        final DisplayInfo displayInfo = computeScreenConfiguration(mTmpConfiguration, rotation);
        final DisplayCutout cutout = displayInfo.displayCutout != null
                ? displayInfo.displayCutout : DisplayCutout.NO_CUTOUT;
        final DisplayFrames rotatedDisplayFrames = new DisplayFrames(new InsetsState(),
                displayInfo, cutout,
                calculateRoundedCornersForRotation(rotation),
                calculatePrivacyIndicatorBoundsForRotation(rotation),
                calculateDisplayShapeForRotation(rotation));
        mDisplayPolicy.simulateLayoutDisplay(rotatedDisplayFrames);
        return rotatedDisplayFrames.mInsetsState;
    }

    static WmDisplayCutout calculateDisplayCutoutForRotationAndDisplaySizeUncached(
            DisplayCutout cutout, int rotation, int displayWidth, int displayHeight) {
        if (cutout == null || cutout == DisplayCutout.NO_CUTOUT) {
            return WmDisplayCutout.NO_CUTOUT;
        }
        if (displayWidth == displayHeight) {
            Slog.w(TAG, "Ignore cutout because display size is square: " + displayWidth);
            // Avoid UnsupportedOperationException because DisplayCutout#computeSafeInsets doesn't
            // support square size.
            return WmDisplayCutout.NO_CUTOUT;
        }
        if (rotation == ROTATION_0) {
            return WmDisplayCutout.computeSafeInsets(
                    cutout, displayWidth, displayHeight);
        }
        final DisplayCutout rotatedCutout =
                cutout.getRotated(displayWidth, displayHeight, ROTATION_0, rotation);
        final boolean rotated = (rotation == ROTATION_90 || rotation == ROTATION_270);
        return new WmDisplayCutout(rotatedCutout, new Size(
                rotated ? displayHeight : displayWidth,
                rotated ? displayWidth : displayHeight));
    }

    private WmDisplayCutout calculateDisplayCutoutForRotationUncached(
            DisplayCutout cutout, int rotation) {
        return calculateDisplayCutoutForRotationAndDisplaySizeUncached(cutout, rotation,
                mIsSizeForced ? mBaseDisplayWidth : mInitialDisplayWidth,
                mIsSizeForced ? mBaseDisplayHeight : mInitialDisplayHeight);
    }

    RoundedCorners calculateRoundedCornersForRotation(int rotation) {
        return mRoundedCornerCache.getOrCompute(
                mIsSizeForced ? mBaseRoundedCorners : mInitialRoundedCorners, rotation);
    }

    private RoundedCorners calculateRoundedCornersForRotationUncached(
            RoundedCorners roundedCorners, int rotation) {
        if (roundedCorners == null || roundedCorners == RoundedCorners.NO_ROUNDED_CORNERS) {
            return RoundedCorners.NO_ROUNDED_CORNERS;
        }

        if (rotation == ROTATION_0) {
            return roundedCorners;
        }

        return roundedCorners.rotate(
                rotation,
                mIsSizeForced ? mBaseDisplayWidth : mInitialDisplayWidth,
                mIsSizeForced ? mBaseDisplayHeight : mInitialDisplayHeight);
    }

    PrivacyIndicatorBounds calculatePrivacyIndicatorBoundsForRotation(int rotation) {
        return mPrivacyIndicatorBoundsCache.getOrCompute(mCurrentPrivacyIndicatorBounds, rotation);
    }

    private PrivacyIndicatorBounds calculatePrivacyIndicatorBoundsForRotationUncached(
            PrivacyIndicatorBounds bounds, int rotation) {
        if (bounds == null) {
            return new PrivacyIndicatorBounds(new Rect[4], rotation);
        }

        return bounds.rotate(rotation);
    }

    DisplayShape calculateDisplayShapeForRotation(int rotation) {
        return mDisplayShapeCache.getOrCompute(mInitialDisplayShape, rotation);
    }

    private DisplayShape calculateDisplayShapeForRotationUncached(
            DisplayShape displayShape, int rotation) {
        if (displayShape == null) {
            return DisplayShape.NONE;
        }

        if (rotation == ROTATION_0) {
            return displayShape;
        }

        return displayShape.setRotation(rotation);
    }

    /**
     * Compute display info and configuration according to the given rotation without changing
     * current display.
     */
    DisplayInfo computeScreenConfiguration(Configuration outConfig, int rotation) {
        final boolean rotated = (rotation == ROTATION_90 || rotation == ROTATION_270);
        final int dw = rotated ? mBaseDisplayHeight : mBaseDisplayWidth;
        final int dh = rotated ? mBaseDisplayWidth : mBaseDisplayHeight;
        outConfig.windowConfiguration.setMaxBounds(0, 0, dw, dh);
        outConfig.windowConfiguration.setBounds(outConfig.windowConfiguration.getMaxBounds());
        computeScreenAppConfiguration(outConfig, dw, dh, rotation);

        final DisplayInfo displayInfo = new DisplayInfo(mDisplayInfo);
        displayInfo.rotation = rotation;
        displayInfo.logicalWidth = dw;
        displayInfo.logicalHeight = dh;
        final Rect appBounds = outConfig.windowConfiguration.getAppBounds();
        displayInfo.appWidth = appBounds.width();
        displayInfo.appHeight = appBounds.height();
        final DisplayCutout displayCutout = calculateDisplayCutoutForRotation(rotation);
        displayInfo.displayCutout = displayCutout.isEmpty() ? null : displayCutout;
        computeSizeRanges(displayInfo, rotated, dw, dh, mDisplayMetrics.density, outConfig,
                false /* overrideConfig */);
        return displayInfo;
    }

    /** Compute configuration related to application without changing current display. */
    private void computeScreenAppConfiguration(Configuration outConfig, int dw, int dh,
            int rotation) {
        // AppBounds at the root level should mirror the app screen size.
        outConfig.windowConfiguration.setAppBounds(0, 0, dw, dh);
        outConfig.windowConfiguration.setRotation(rotation);

        final float density = mDisplayMetrics.density;
        outConfig.screenWidthDp = (int) (dw / density + 0.5f);
        outConfig.screenHeightDp = (int) (dh / density + 0.5f);
        outConfig.compatScreenWidthDp = (int) (outConfig.screenWidthDp / mCompatibleScreenScale);
        outConfig.compatScreenHeightDp = (int) (outConfig.screenHeightDp / mCompatibleScreenScale);
        outConfig.orientation = (outConfig.screenWidthDp <= outConfig.screenHeightDp)
                ? ORIENTATION_PORTRAIT : ORIENTATION_LANDSCAPE;
        outConfig.screenLayout = computeScreenLayout(
                Configuration.resetScreenLayout(outConfig.screenLayout),
                outConfig.screenWidthDp, outConfig.screenHeightDp);

        final boolean rotated = (rotation == ROTATION_90 || rotation == ROTATION_270);
        outConfig.compatSmallestScreenWidthDp = computeCompatSmallestWidth(rotated, dw, dh);
        outConfig.windowConfiguration.setDisplayRotation(rotation);
    }

    /**
     * Compute display configuration based on display properties and policy settings.
     * Do not call if mDisplayReady == false.
     */
    void computeScreenConfiguration(Configuration config) {
        final DisplayInfo displayInfo = updateDisplayAndOrientation(config);
        final int dw = displayInfo.logicalWidth;
        final int dh = displayInfo.logicalHeight;
        mTmpRect.set(0, 0, dw, dh);
        config.windowConfiguration.setBounds(mTmpRect);
        config.windowConfiguration.setMaxBounds(mTmpRect);
        config.windowConfiguration.setWindowingMode(getWindowingMode());

        computeScreenAppConfiguration(config, dw, dh, displayInfo.rotation);

        config.screenLayout = (config.screenLayout & ~Configuration.SCREENLAYOUT_ROUND_MASK)
                | ((displayInfo.flags & Display.FLAG_ROUND) != 0
                ? Configuration.SCREENLAYOUT_ROUND_YES
                : Configuration.SCREENLAYOUT_ROUND_NO);

        config.densityDpi = displayInfo.logicalDensityDpi;

        config.uiMode = mDisplayPolicy.getDisplayUiMode();

        config.colorMode =
                ((displayInfo.isHdr() && mWmService.hasHdrSupport())
                        ? Configuration.COLOR_MODE_HDR_YES
                        : Configuration.COLOR_MODE_HDR_NO)
                        | (displayInfo.isWideColorGamut() && mWmService.hasWideColorGamutSupport()
                        ? Configuration.COLOR_MODE_WIDE_COLOR_GAMUT_YES
                        : Configuration.COLOR_MODE_WIDE_COLOR_GAMUT_NO);

        // Update the configuration based on available input devices, lid switch,
        // and platform configuration.
        config.touchscreen = Configuration.TOUCHSCREEN_NOTOUCH;
        config.keyboard = Configuration.KEYBOARD_NOKEYS;
        config.navigation = Configuration.NAVIGATION_NONAV;

        int keyboardPresence = 0;
        int navigationPresence = 0;
        final InputDevice[] devices = mWmService.mInputManager.getInputDevices();
        final int len = devices != null ? devices.length : 0;
        for (int i = 0; i < len; i++) {
            InputDevice device = devices[i];
            // Ignore virtual input device.
            if (device.isVirtual()) {
                continue;
            }

            // Check if input device can dispatch events to current display.
            if (!mWmService.mInputManager.canDispatchToDisplay(device.getId(), mDisplayId)) {
                continue;
            }

            final int sources = device.getSources();
            final int presenceFlag = device.isExternal()
                    ? WindowManagerPolicyConstants.PRESENCE_EXTERNAL
                    : WindowManagerPolicyConstants.PRESENCE_INTERNAL;

            if (mWmService.mIsTouchDevice) {
                if ((sources & InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN) {
                    config.touchscreen = Configuration.TOUCHSCREEN_FINGER;
                }
            } else {
                config.touchscreen = Configuration.TOUCHSCREEN_NOTOUCH;
            }

            if ((sources & InputDevice.SOURCE_TRACKBALL) == InputDevice.SOURCE_TRACKBALL) {
                config.navigation = Configuration.NAVIGATION_TRACKBALL;
                navigationPresence |= presenceFlag;
            } else if ((sources & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
                    && config.navigation == Configuration.NAVIGATION_NONAV) {
                config.navigation = Configuration.NAVIGATION_DPAD;
                navigationPresence |= presenceFlag;
            }

            if (device.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC) {
                config.keyboard = Configuration.KEYBOARD_QWERTY;
                keyboardPresence |= presenceFlag;
            }
        }

        if (config.navigation == Configuration.NAVIGATION_NONAV && mWmService.mHasPermanentDpad) {
            config.navigation = Configuration.NAVIGATION_DPAD;
            navigationPresence |= WindowManagerPolicyConstants.PRESENCE_INTERNAL;
        }

        // Determine whether a hard keyboard is available and enabled.
        // TODO(multi-display): Should the hardware keyboard be tied to a display or to a device?
        boolean hardKeyboardAvailable = config.keyboard != Configuration.KEYBOARD_NOKEYS;
        if (hardKeyboardAvailable != mWmService.mHardKeyboardAvailable) {
            mWmService.mHardKeyboardAvailable = hardKeyboardAvailable;
            mWmService.mH.removeMessages(REPORT_HARD_KEYBOARD_STATUS_CHANGE);
            mWmService.mH.sendEmptyMessage(REPORT_HARD_KEYBOARD_STATUS_CHANGE);
        }

        mDisplayPolicy.updateConfigurationAndScreenSizeDependentBehaviors();

        // Let the policy update hidden states.
        config.keyboardHidden = Configuration.KEYBOARDHIDDEN_NO;
        config.hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_NO;
        config.navigationHidden = Configuration.NAVIGATIONHIDDEN_NO;
        mWmService.mPolicy.adjustConfigurationLw(config, keyboardPresence, navigationPresence);
    }

    private int computeCompatSmallestWidth(boolean rotated, int dw, int dh) {
        mTmpDisplayMetrics.setTo(mDisplayMetrics);
        final DisplayMetrics tmpDm = mTmpDisplayMetrics;
        final int unrotDw, unrotDh;
        if (rotated) {
            unrotDw = dh;
            unrotDh = dw;
        } else {
            unrotDw = dw;
            unrotDh = dh;
        }
        int sw = reduceCompatConfigWidthSize(0, tmpDm, unrotDw, unrotDh);
        sw = reduceCompatConfigWidthSize(sw, tmpDm, unrotDh, unrotDw);
        return sw;
    }

    private int reduceCompatConfigWidthSize(int curSize, DisplayMetrics dm, int dw, int dh) {
        dm.noncompatWidthPixels = dw;
        dm.noncompatHeightPixels = dh;
        float scale = CompatibilityInfo.computeCompatibleScaling(dm, null);
        int size = (int)(((dm.noncompatWidthPixels / scale) / dm.density) + .5f);
        if (curSize == 0 || size < curSize) {
            curSize = size;
        }
        return curSize;
    }

    /**
     * Compute size range related fields of DisplayInfo and Configuration based on provided info.
     * The fields usually contain word such as smallest or largest.
     *
     * @param displayInfo In-out display info to compute the result.
     * @param rotated Whether the display is rotated.
     * @param dw Display Width in current rotation.
     * @param dh Display Height in current rotation.
     * @param density Display density.
     * @param outConfig The output configuration to
     * @param overrideConfig Whether we need to report the override config result
     */
    void computeSizeRanges(DisplayInfo displayInfo, boolean rotated,
            int dw, int dh, float density, Configuration outConfig, boolean overrideConfig) {

        // We need to determine the smallest width that will occur under normal
        // operation.  To this, start with the base screen size and compute the
        // width under the different possible rotations.  We need to un-rotate
        // the current screen dimensions before doing this.
        int unrotDw, unrotDh;
        if (rotated) {
            unrotDw = dh;
            unrotDh = dw;
        } else {
            unrotDw = dw;
            unrotDh = dh;
        }
        displayInfo.smallestNominalAppWidth = 1<<30;
        displayInfo.smallestNominalAppHeight = 1<<30;
        displayInfo.largestNominalAppWidth = 0;
        displayInfo.largestNominalAppHeight = 0;
        adjustDisplaySizeRanges(displayInfo, Surface.ROTATION_0, unrotDw, unrotDh, overrideConfig);
        adjustDisplaySizeRanges(displayInfo, Surface.ROTATION_90, unrotDh, unrotDw, overrideConfig);
        // Override configuration excludes decor insets, so it needs to compute all rotations.
        // Otherwise, only computes for portrait and landscape based on display size.
        if (overrideConfig) {
            adjustDisplaySizeRanges(displayInfo, Surface.ROTATION_180, unrotDw, unrotDh,
                    true /* overrideConfig */);
            adjustDisplaySizeRanges(displayInfo, Surface.ROTATION_270, unrotDh, unrotDw,
                    true /* overrideConfig */);
        }

        if (outConfig == null) {
            return;
        }
        outConfig.smallestScreenWidthDp =
                (int) (displayInfo.smallestNominalAppWidth / density + 0.5f);
    }

    private void adjustDisplaySizeRanges(DisplayInfo displayInfo, int rotation, int dw, int dh,
            boolean overrideConfig) {
        final DisplayPolicy.DecorInsets.Info info = mDisplayPolicy.getDecorInsetsInfo(
                rotation, dw, dh);
        final int w;
        final int h;
        if (!overrideConfig) {
            w = dw;
            h = dh;
        } else {
            w = info.mOverrideConfigFrame.width();
            h = info.mOverrideConfigFrame.height();
        }
        if (w < displayInfo.smallestNominalAppWidth) {
            displayInfo.smallestNominalAppWidth = w;
        }
        if (w > displayInfo.largestNominalAppWidth) {
            displayInfo.largestNominalAppWidth = w;
        }
        if (h < displayInfo.smallestNominalAppHeight) {
            displayInfo.smallestNominalAppHeight = h;
        }
        if (h > displayInfo.largestNominalAppHeight) {
            displayInfo.largestNominalAppHeight = h;
        }
    }

    /**
     * Apps that use the compact menu panel (as controlled by the panelMenuIsCompact
     * theme attribute) on devices that feature a physical options menu key attempt to position
     * their menu panel window along the edge of the screen nearest the physical menu key.
     * This lowers the travel distance between invoking the menu panel and selecting
     * a menu option.
     *
     * This method helps control where that menu is placed. Its current implementation makes
     * assumptions about the menu key and its relationship to the screen based on whether
     * the device's natural orientation is portrait (width < height) or landscape.
     *
     * The menu key is assumed to be located along the bottom edge of natural-portrait
     * devices and along the right edge of natural-landscape devices. If these assumptions
     * do not hold for the target device, this method should be changed to reflect that.
     *
     * @return A {@link Gravity} value for placing the options menu window.
     */
    int getPreferredOptionsPanelGravity() {
        final int rotation = getRotation();
        if (mInitialDisplayWidth < mInitialDisplayHeight) {
            // On devices with a natural orientation of portrait.
            switch (rotation) {
                default:
                case Surface.ROTATION_0:
                    return Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
                case Surface.ROTATION_90:
                    return Gravity.RIGHT | Gravity.BOTTOM;
                case Surface.ROTATION_180:
                    return Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
                case Surface.ROTATION_270:
                    return Gravity.START | Gravity.BOTTOM;
            }
        }

        // On devices with a natural orientation of landscape.
        switch (rotation) {
            default:
            case Surface.ROTATION_0:
                return Gravity.RIGHT | Gravity.BOTTOM;
            case Surface.ROTATION_90:
                return Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
            case Surface.ROTATION_180:
                return Gravity.START | Gravity.BOTTOM;
            case Surface.ROTATION_270:
                return Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
        }
    }

    PinnedTaskController getPinnedTaskController() {
        return mPinnedTaskController;
    }

    /**
     * Returns true if the specified UID has access to this display.
     */
    boolean hasAccess(int uid) {
        if (!mDisplay.hasAccess(uid)) {
            return false;
        }
        if (!mVisibleBackgroundUserEnabled) {
            return true;
        }
        if (isPrivate()) {
            // UserManager doesn't track the user visibility for private displays.
            return true;
        }
        final int userId = UserHandle.getUserId(uid);

        // - The system user has access to all displays.
        // - The current user has access to its assigned displays and all unassigned displays.
        // - A non-current non-system user has access to its assigned displays.
        if (userId == UserHandle.USER_SYSTEM) {
          return true;
        }
        // Note that getUserAssignedToDisplay returns the current user for unassigned displays.
        return userId == mWmService.mUmInternal.getUserAssignedToDisplay(mDisplayId);
    }

    boolean isPrivate() {
        return (mDisplay.getFlags() & FLAG_PRIVATE) != 0;
    }

    boolean isTrusted() {
        return mDisplay.isTrusted();
    }

    /**
     * Returns the topmost root task on the display that is compatible with the input windowing
     * mode and activity type. Null is no compatible root task on the display.
     */
    @Nullable
    Task getRootTask(int windowingMode, int activityType) {
        return getItemFromTaskDisplayAreas(taskDisplayArea ->
                taskDisplayArea.getRootTask(windowingMode, activityType));
    }

    @Nullable
    Task getRootTask(int rootTaskId) {
        return getRootTask(rootTask -> rootTask.getRootTaskId() == rootTaskId);
    }

    int getRootTaskCount() {
        final int[] count = new int[1];
        forAllRootTasks(task -> {
            count[0]++;
        });
        return count[0];
    }

    @Nullable
    Task getTopRootTask() {
        return getRootTask(alwaysTruePredicate());
    }

    /**
     * The value is only valid in the scope {@link #onRequestedOverrideConfigurationChanged} of the
     * changing hierarchy and the {@link #onConfigurationChanged} of its children.
     *
     * @return The current changes ({@link android.content.pm.ActivityInfo.Config}) of requested
     *         override configuration.
     */
    int getCurrentOverrideConfigurationChanges() {
        return mCurrentOverrideConfigurationChanges;
    }

    /**
     * @return The initial display density. This is constrained by config_maxUIWidth.
     */
    int getInitialDisplayDensity() {
        int density = mInitialDisplayDensity;
        if (mMaxUiWidth > 0 && mInitialDisplayWidth > mMaxUiWidth) {
            density = (int) ((density * mMaxUiWidth) / (float) mInitialDisplayWidth);
        }
        return density;
    }

    @Override
    public void onConfigurationChanged(Configuration newParentConfig) {
        final int lastOrientation = getConfiguration().orientation;
        final int lastWindowingMode = getWindowingMode();
        super.onConfigurationChanged(newParentConfig);
        mPinnedTaskController.onPostDisplayConfigurationChanged();
        // Update IME parent if needed.
        updateImeParent();

        // Update surface for MediaProjection, if this DisplayContent is being used for recording.
        if (mContentRecorder != null) {
            mContentRecorder.onConfigurationChanged(lastOrientation, lastWindowingMode);
        }

        if (lastOrientation != getConfiguration().orientation) {
            getMetricsLogger().write(
                    new LogMaker(MetricsEvent.ACTION_PHONE_ORIENTATION_CHANGED)
                            .setSubtype(getConfiguration().orientation)
                            .addTaggedData(MetricsEvent.FIELD_DISPLAY_ID, getDisplayId()));
        }
    }

    @Override
    boolean fillsParent() {
        return true;
    }

    @Override
    boolean isVisible() {
        return true;
    }

    @Override
    boolean isVisibleRequested() {
        return isVisible() && !mRemoved && !mRemoving;
    }

    void onTransitionFinished() {
        // If the transition finished callback cannot match the token for some reason, make sure the
        // rotated state is cleared if it is already invisible.
        if (mFixedRotationLaunchingApp != null && !mFixedRotationLaunchingApp.isVisibleRequested()
                && !mFixedRotationLaunchingApp.isVisible()
                // In case the next transition still needs the existing transform.
                && !mTransitionController.isCollecting()) {
            clearFixedRotationLaunchingApp();
        }
        // If there won't be a transition to notify the launch is done, then it should be ready to
        // update with display orientation. E.g. a translucent activity enters pip from a task which
        // contains another opaque activity.
        if (mFixedRotationLaunchingApp != null && mFixedRotationLaunchingApp.isVisible()
                && !mTransitionController.isCollecting()
                && !mTransitionController.inPlayingTransition(mFixedRotationLaunchingApp)
                && !mAtmService.mBackNavigationController.isMonitoringFinishTransition()) {
            final Transition finishTransition = mTransitionController.mFinishingTransition;
            if (finishTransition == null || !finishTransition.mParticipants.contains(
                    mFixedRotationLaunchingApp)) {
                continueUpdateOrientationForDiffOrienLaunchingApp();
            }
        }
    }

    /**
     * In the general case, the orientation is computed from the above app windows first. If none of
     * the above app windows specify orientation, the orientation is computed from the child window
     * container, e.g. {@link ActivityRecord#getOrientation(int)}.
     */
    @ScreenOrientation
    @Override
    int getOrientation() {
        final int compatOrientation = mWmService.mAppCompatCameraPolicy
                .getOrientation(this);
        if (compatOrientation != SCREEN_ORIENTATION_UNSPECIFIED) {
            mLastOrientationSource = null;
            return compatOrientation;
        }

        final int orientation = super.getOrientation();

        if (!handlesOrientationChangeFromDescendant(orientation)) {
            ActivityRecord topActivity = topRunningActivity(/* considerKeyguardState= */ true);
            if (topActivity != null && topActivity.mAppCompatController
                    .getOrientationOverrides()
                        .shouldUseDisplayLandscapeNaturalOrientation()) {
                ProtoLog.v(WM_DEBUG_ORIENTATION,
                        "Display id=%d is ignoring orientation request for %d, return %d"
                        + " following a per-app override for %s",
                        mDisplayId, orientation, SCREEN_ORIENTATION_LANDSCAPE, topActivity);
                return SCREEN_ORIENTATION_LANDSCAPE;
            }
            mLastOrientationSource = null;
            // Return SCREEN_ORIENTATION_UNSPECIFIED so that Display respect sensor rotation
            ProtoLog.v(WM_DEBUG_ORIENTATION,
                    "Display id=%d is ignoring orientation request for %d, return %d",
                    mDisplayId, orientation, SCREEN_ORIENTATION_UNSPECIFIED);
            return SCREEN_ORIENTATION_UNSPECIFIED;
        }

        if (orientation == SCREEN_ORIENTATION_UNSET) {
            // Return SCREEN_ORIENTATION_UNSPECIFIED so that Display respect sensor rotation
            ProtoLog.v(WM_DEBUG_ORIENTATION,
                    "No app or window is requesting an orientation, return %d for display id=%d",
                    SCREEN_ORIENTATION_UNSPECIFIED, mDisplayId);
            return SCREEN_ORIENTATION_UNSPECIFIED;
        }

        return orientation;
    }

    void updateDisplayInfo(@NonNull DisplayInfo newDisplayInfo) {
        // Check if display metrics changed and update base values if needed.
        updateBaseDisplayMetricsIfNeeded(newDisplayInfo);

        // Update mDisplayInfo with (newDisplayInfo + mLastDisplayInfoOverride) as
        // updateBaseDisplayMetricsIfNeeded could have updated mLastDisplayInfoOverride
        copyDisplayInfoFields(/* out= */ mDisplayInfo, /* base= */ newDisplayInfo,
                /* override= */ mLastDisplayInfoOverride, /* fields= */ WM_OVERRIDE_FIELDS);
        mDisplayInfo.getAppMetrics(mDisplayMetrics, mDisplay.getDisplayAdjustments());

        onDisplayInfoChanged();
        onDisplayChanged(this);
    }

    void updatePrivacyIndicatorBounds(Rect[] staticBounds) {
        PrivacyIndicatorBounds oldBounds = mCurrentPrivacyIndicatorBounds;
        mCurrentPrivacyIndicatorBounds =
                mCurrentPrivacyIndicatorBounds.updateStaticBounds(staticBounds);
        if (!Objects.equals(oldBounds, mCurrentPrivacyIndicatorBounds)) {
            updateDisplayFrames(true /* notifyInsetsChange */);
        }
    }

    void onDisplayInfoChanged() {
        updateDisplayFrames(false /* notifyInsetsChange */);
        mInputMonitor.layoutInputConsumers(mDisplayInfo.logicalWidth, mDisplayInfo.logicalHeight);
        mDisplayPolicy.onDisplayInfoChanged(mDisplayInfo);
    }

    private void updateDisplayFrames(boolean notifyInsetsChange) {
        if (updateDisplayFrames(mDisplayFrames, mDisplayInfo.rotation,
                mDisplayInfo.logicalWidth, mDisplayInfo.logicalHeight)) {
            mInsetsStateController.onDisplayFramesUpdated(notifyInsetsChange);
        }
    }

    boolean updateDisplayFrames(DisplayFrames displayFrames, int rotation, int w, int h) {
        return displayFrames.update(rotation, w, h,
                calculateDisplayCutoutForRotation(rotation),
                calculateRoundedCornersForRotation(rotation),
                calculatePrivacyIndicatorBoundsForRotation(rotation),
                calculateDisplayShapeForRotation(rotation));
    }

    @Override
    void onDisplayChanged(@NonNull DisplayContent dc) {
        super.onDisplayChanged(dc);
        updateSystemGestureExclusionLimit();
    }

    void updateSystemGestureExclusionLimit() {
        mSystemGestureExclusionLimit = mWmService.mConstants.mSystemGestureExclusionLimitDp
                * mDisplayMetrics.densityDpi / DENSITY_DEFAULT;
        updateSystemGestureExclusion();
    }

    void initializeDisplayBaseInfo() {
        final DisplayManagerInternal displayManagerInternal = mWmService.mDisplayManagerInternal;
        if (displayManagerInternal != null) {
            // Bootstrap the default logical display from the display manager.
            final DisplayInfo newDisplayInfo = displayManagerInternal.getDisplayInfo(mDisplayId);
            if (newDisplayInfo != null) {
                mDisplayInfo.copyFrom(newDisplayInfo);
            }

            mDwpcHelper = new DisplayWindowPolicyControllerHelper(this);
        }

        updateBaseDisplayMetrics(mDisplayInfo.logicalWidth, mDisplayInfo.logicalHeight,
                mDisplayInfo.logicalDensityDpi, mDisplayInfo.physicalXDpi,
                mDisplayInfo.physicalYDpi);
        mInitialDisplayWidth = mDisplayInfo.logicalWidth;
        mInitialDisplayHeight = mDisplayInfo.logicalHeight;
        mInitialDisplayDensity = mDisplayInfo.logicalDensityDpi;
        mInitialPhysicalXDpi = mDisplayInfo.physicalXDpi;
        mInitialPhysicalYDpi = mDisplayInfo.physicalYDpi;
        mInitialDisplayCutout = mDisplayInfo.displayCutout;
        mInitialRoundedCorners = mDisplayInfo.roundedCorners;
        mCurrentPrivacyIndicatorBounds = new PrivacyIndicatorBounds(new Rect[4],
                mDisplayInfo.rotation);
        mInitialDisplayShape = mDisplayInfo.displayShape;
        final Display.Mode maxDisplayMode =
                DisplayUtils.getMaximumResolutionDisplayMode(mDisplayInfo.supportedModes);
        mPhysicalDisplaySize = new Point(
                maxDisplayMode == null ? mInitialDisplayWidth : maxDisplayMode.getPhysicalWidth(),
                maxDisplayMode == null ? mInitialDisplayHeight : maxDisplayMode.getPhysicalHeight()
        );
    }

    /**
     * If display metrics changed, overrides are not set and it's not just a rotation - update base
     * values.
     */
    private void updateBaseDisplayMetricsIfNeeded(DisplayInfo newDisplayInfo) {
        // Get real display metrics without overrides from WM.
        mDisplayInfo.copyFrom(newDisplayInfo);
        final int orientation = mDisplayInfo.rotation;
        final boolean rotated = (orientation == ROTATION_90 || orientation == ROTATION_270);
        final int newWidth = rotated ? mDisplayInfo.logicalHeight : mDisplayInfo.logicalWidth;
        final int newHeight = rotated ? mDisplayInfo.logicalWidth : mDisplayInfo.logicalHeight;
        final int newDensity = mDisplayInfo.logicalDensityDpi;
        final float newXDpi = mDisplayInfo.physicalXDpi;
        final float newYDpi = mDisplayInfo.physicalYDpi;
        final DisplayCutout newCutout = mIgnoreDisplayCutout
                ? DisplayCutout.NO_CUTOUT : mDisplayInfo.displayCutout;
        final String newUniqueId = mDisplayInfo.uniqueId;
        final RoundedCorners newRoundedCorners = mDisplayInfo.roundedCorners;
        final DisplayShape newDisplayShape = mDisplayInfo.displayShape;

        final boolean displayMetricsChanged = mInitialDisplayWidth != newWidth
                || mInitialDisplayHeight != newHeight
                || mInitialDisplayDensity != newDensity
                || mInitialPhysicalXDpi != newXDpi
                || mInitialPhysicalYDpi != newYDpi
                || !Objects.equals(mInitialDisplayCutout, newCutout)
                || !Objects.equals(mInitialRoundedCorners, newRoundedCorners)
                || !Objects.equals(mInitialDisplayShape, newDisplayShape);
        final boolean physicalDisplayChanged = !newUniqueId.equals(mCurrentUniqueDisplayId);

        if (displayMetricsChanged || physicalDisplayChanged) {
            if (physicalDisplayChanged) {
                // Reapply the window settings as the underlying physical display has changed.
                // Do not include rotation settings here, postpone them until the display
                // metrics are updated as rotation settings might depend on them
                mWmService.mDisplayWindowSettings.applySettingsToDisplayLocked(this,
                        /* includeRotationSettings */ false);
                mDisplayRotation.physicalDisplayChanged();
                mDisplayPolicy.physicalDisplayChanged();
            }

            // Real display metrics changed, so we should also update initial values.
            mInitialDisplayWidth = newWidth;
            mInitialDisplayHeight = newHeight;
            mInitialDisplayDensity = newDensity;
            mInitialPhysicalXDpi = newXDpi;
            mInitialPhysicalYDpi = newYDpi;
            mInitialDisplayCutout = newCutout;
            mInitialRoundedCorners = newRoundedCorners;
            mInitialDisplayShape = newDisplayShape;
            mCurrentUniqueDisplayId = newUniqueId;

            // If there is an override set for base values - use it, otherwise use new values.
            updateBaseDisplayMetrics(mIsSizeForced ? mBaseDisplayWidth : newWidth,
                    mIsSizeForced ? mBaseDisplayHeight : newHeight,
                    mIsDensityForced ? mBaseDisplayDensity : newDensity,
                    mIsSizeForced ? mBaseDisplayPhysicalXDpi : newXDpi,
                    mIsSizeForced ? mBaseDisplayPhysicalYDpi : newYDpi);

            configureDisplayPolicy();

            if (physicalDisplayChanged) {
                // Reapply the rotation window settings, we are doing this after updating
                // the screen size and configuring display policy as the rotation depends
                // on the display size
                mWmService.mDisplayWindowSettings.applyRotationSettingsToDisplayLocked(this);
            }

            reconfigureDisplayLocked();

            if (physicalDisplayChanged) {
                mDisplayPolicy.physicalDisplayUpdated();
                if (com.android.graphics.surfaceflinger.flags.Flags.modesetMultiDisplay()) {
                    if (mDisplayContent.isDefaultDisplay) {
                        mWmService.mRoot.mDisplayUnblocker
                                .onDefaultDisplayContentDisplayPropertiesPostChanged();
                    }
                } else {
                    mDisplayUpdater.onDisplayContentDisplayPropertiesPostChanged();
                }
            }
        }
    }

    /** Sets the maximum width the screen resolution can be */
    void setMaxUiWidth(int width) {
        if (DEBUG_DISPLAY) {
            Slog.v(TAG_WM, "Setting max ui width:" + width + " on display:" + getDisplayId());
        }

        mMaxUiWidth = width;

        // Update existing metrics.
        updateBaseDisplayMetrics(mBaseDisplayWidth, mBaseDisplayHeight, mBaseDisplayDensity,
                mBaseDisplayPhysicalXDpi, mBaseDisplayPhysicalYDpi);
    }

    /** Update base (override) display metrics. */
    void updateBaseDisplayMetrics(int baseWidth, int baseHeight, int baseDensity, float baseXDpi,
            float baseYDpi) {
        mBaseDisplayWidth = baseWidth;
        mBaseDisplayHeight = baseHeight;
        mBaseDisplayDensity = baseDensity;
        mBaseDisplayPhysicalXDpi = baseXDpi;
        mBaseDisplayPhysicalYDpi = baseYDpi;
        if (mIsSizeForced) {
            mBaseDisplayCutout = loadDisplayCutout(baseWidth, baseHeight);
            mBaseRoundedCorners = loadRoundedCorners(baseWidth, baseHeight);
        }

        // Update the base density if there is a forced density ratio.
        if (mForcedDisplayDensityRatio != 0.0f) {
            mBaseDisplayDensity = getBaseDensityFromRatio();
        }

        if (mMaxUiWidth > 0 && mBaseDisplayWidth > mMaxUiWidth) {
            final float ratio = mMaxUiWidth / (float) mBaseDisplayWidth;
            mBaseDisplayHeight = (int) (mBaseDisplayHeight * ratio);
            mBaseDisplayWidth = mMaxUiWidth;
            mBaseDisplayPhysicalXDpi = mBaseDisplayPhysicalXDpi * ratio;
            mBaseDisplayPhysicalYDpi = mBaseDisplayPhysicalYDpi * ratio;
            if (!mIsDensityForced) {
                // Update the density proportionally so the size of the UI elements won't change
                // from the user's perspective.
                mBaseDisplayDensity = (int) (mBaseDisplayDensity * ratio);
            }

            if (DEBUG_DISPLAY) {
                Slog.v(TAG_WM, "Applying config restraints:" + mBaseDisplayWidth + "x"
                        + mBaseDisplayHeight + " on display:" + getDisplayId());
            }
        }
        if (mDisplayReady && !mDisplayPolicy.shouldKeepCurrentDecorInsets()) {
            mDisplayPolicy.mDecorInsets.invalidate();
        }
    }

    /**
     * Returns the forced density from forcedDensityRatio if the ratio is valid by rounding the
     * density down to an even number. Returns the initial density if the ratio is 0.
     */
    private int getBaseDensityFromRatio() {
        return (mForcedDisplayDensityRatio != 0.0f)
                ? ((int) (mInitialDisplayDensity * mForcedDisplayDensityRatio)) & ~1
                : mInitialDisplayDensity;
    }

    /**
     * Forces this display to use the specified density.
     *
     * @param density The density in DPI to use. If the value equals to initial density, the setting
     *                will be cleared.
     * @param userId The target user to apply. Only meaningful when this is default display. If the
     *               user id is {@link UserHandle#USER_CURRENT}, it means to apply current settings
     *               so only need to configure display.
     */
    void setForcedDensity(int density, int userId) {
        mIsDensityForced = density != getInitialDisplayDensity();
        final boolean updateCurrent = userId == UserHandle.USER_CURRENT;
        if (mWmService.mCurrentUserId == userId || updateCurrent) {
            mBaseDisplayDensity = density;
            reconfigureDisplayLocked();
        }
        if (updateCurrent) {
            // We are applying existing settings so no need to save it again.
            return;
        }

        if (density == getInitialDisplayDensity()) {
            density = 0;
        }
        mWmService.mDisplayWindowSettings.setForcedDensity(getDisplayInfo(), density, userId);
    }

    void setForcedDensityRatio(float ratio, int userId) {
        // Save the new density ratio to settings and update forced density with the ratio.
        mForcedDisplayDensityRatio = ratio;
        mWmService.mDisplayWindowSettings.setForcedDensityRatio(getDisplayInfo(),
                mForcedDisplayDensityRatio);

        // Set forced density from ratio.
        setForcedDensity(getBaseDensityFromRatio(), userId);
    }

    void clearForcedDensityRatio() {
        mForcedDisplayDensityRatio = 0.0f;
    }

    /** @param mode {@link #FORCE_SCALING_MODE_AUTO} or {@link #FORCE_SCALING_MODE_DISABLED}. */
    void setForcedScalingMode(@ForceScalingMode int mode) {
        if (mode != FORCE_SCALING_MODE_DISABLED) {
            mode = FORCE_SCALING_MODE_AUTO;
        }

        mDisplayScalingDisabled = (mode != FORCE_SCALING_MODE_AUTO);
        Slog.i(TAG_WM, "Using display scaling mode: " + (mDisplayScalingDisabled ? "off" : "auto"));
        reconfigureDisplayLocked();

        mWmService.mDisplayWindowSettings.setForcedScalingMode(this, mode);
    }

    /** If the given width and height equal to initial size, the setting will be cleared. */
    void setForcedSize(int width, int height) {
        setForcedSize(width, height, INVALID_DPI, INVALID_DPI);
    }

    /**
     * If the given width and height equal to initial size, the setting will be cleared.
     * If xPpi or yDpi is equal to {@link #INVALID_DPI}, the values are ignored.
     */
    void setForcedSize(int width, int height, float xDPI, float yDPI) {
        mIsSizeForced = mInitialDisplayWidth != width || mInitialDisplayHeight != height;
        if (mIsSizeForced) {
            if (mMaxUiWidth > 0 && width > mMaxUiWidth) {
                final float ratio = mMaxUiWidth / (float) width;
                height = (int) (height * ratio);
                width = mMaxUiWidth;
            }
            final Point size = getValidForcedSize(width, height);
            width = size.x;
            height = size.y;
        }

        Slog.i(TAG_WM, "Using new display size: " + width + "x" + height);
        updateBaseDisplayMetrics(width, height,
                mIsDensityForced ? mBaseDisplayDensity : mInitialDisplayDensity,
                xDPI != INVALID_DPI ? xDPI : mBaseDisplayPhysicalXDpi,
                yDPI != INVALID_DPI ? yDPI : mBaseDisplayPhysicalYDpi);
        reconfigureDisplayLocked();

        if (!mIsSizeForced) {
            width = height = 0;
        }
        mWmService.mDisplayWindowSettings.setForcedSize(this, width, height);
    }

    /** Returns a reasonable size for setting forced display size. */
    Point getValidForcedSize(int w, int h) {
        final int minSize = 200;
        final int maxScale = 3;
        final int maxSize = Math.max(mInitialDisplayWidth, mInitialDisplayHeight) * maxScale;
        w = Math.min(Math.max(w, minSize), maxSize);
        h = Math.min(Math.max(h, minSize), maxSize);
        return new Point(w, h);
    }

    void updateContentMode() {
        if (!DesktopExperienceFlags.ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT.isTrue()) {
            Slog.e(TAG, "ShouldShowSystemDecors shouldn't be updated when the flag is off.");
        }
        if (Trace.isTagEnabled(TRACE_TAG_WINDOW_MANAGER)) {
            Trace.traceBegin(TRACE_TAG_WINDOW_MANAGER,
                    "updateContentMode, displayId=" + getDisplayId());
        }
        try {
            if (!allowContentModeSwitch()) {
                return;
            }

            final boolean shouldShowContent = canHostTasks();
            if (shouldShowContent == mWmService.mDisplayWindowSettings
                .shouldShowSystemDecorsLocked(this)) {
                return;
            }
            mWmService.mDisplayWindowSettings.setShouldShowSystemDecorsLocked(this,
                    shouldShowContent);

            if (!shouldShowContent) {
                clearAllTasksOnDisplay(null /* clearTasksCallback */,
                        false /* isRemovingDisplay */);

                // Move the app error dialogs (such as app crash dialog, anr dialog, etc) to the
                // default display.
                mWmService.mAmInternal.moveErrorDialogsToDefaultDisplay(mDisplayId);
            }

            // If the display is allowed to show content, then it belongs to the display topology;
            // vice versa.
            mWmService.mDisplayManagerInternal.onDisplayBelongToTopologyChanged(mDisplayId,
                /* inTopology= */ shouldShowContent);
        } finally {
            Trace.traceEnd(TRACE_TAG_WINDOW_MANAGER);
        }
    }

    /**
     * Whether the display is allowed to switch the content mode between extended and mirroring.
     * If the content mode is extended, the display will start home activity and show system
     * decorations, such as wallpapaer, status bar and navigation bar.
     * If the content mode is mirroring, the display will not show home activity or system
     * decorations.
     * The content mode is switched when {@link #canHostTasks()} changes.
     *
     * Note that we only allow displays that are able to show system decorations to use the content
     * mode switch; however, not all displays that are able to show system decorations are allowed
     * to use the content mode switch.
     */
    boolean allowContentModeSwitch() {
        if ((mDisplay.getFlags() & FLAG_ALLOWS_CONTENT_MODE_SWITCH) == 0) {
            return false;
        }

        // The default display should always show system decorations.
        if (isDefaultDisplay) {
            return false;
        }

        // Private or untrusted display should never show system decorations.
        if (isPrivate() || !isTrusted()) {
            return false;
        }

        if (shouldNeverShowSystemDecorations()) {
            return false;
        }

        // Display with FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS enabled should always show system
        // decorations, and should not switch the content mode.
        if ((mDisplay.getFlags() & FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS) != 0) {
            return false;
        }

        return true;
    }

    void updateShouldShowSystemDecorations() {
        final boolean shouldShow = canHostTasks();
        if (allowContentModeSwitch() &&
                (shouldShow != mWmService.mDisplayWindowSettings
                        .shouldShowSystemDecorsLocked(this))) {
            mWmService.mDisplayWindowSettings
                    .setShouldShowSystemDecorsInternalLocked(this, shouldShow);
        }
    }

    /**
     * Uses {@code mDisplayInfo.canHostTasks} instead of {@link Display#canHostTasks()} because
     * the former one represents the actual display state in WM, while the later one relies on
     * the cached state in DisplayManagerGlobal, which could be out-of-sync.
     */
    private boolean canHostTasks() {
        return mDisplayInfo.canHostTasks;
    }

    DisplayCutout loadDisplayCutout(int displayWidth, int displayHeight) {
        if (mDisplayPolicy == null || mInitialDisplayCutout == null) {
            return null;
        }
        return DisplayCutout.fromResourcesRectApproximation(
                mDisplayPolicy.getSystemUiContext().getResources(), mDisplayInfo.uniqueId,
                mPhysicalDisplaySize.x, mPhysicalDisplaySize.y, displayWidth, displayHeight);
    }

    RoundedCorners loadRoundedCorners(int displayWidth, int displayHeight) {
        if (mDisplayPolicy == null || mInitialRoundedCorners == null) {
            return null;
        }
        return RoundedCorners.fromResources(
                mDisplayPolicy.getSystemUiContext().getResources(),  mDisplayInfo.uniqueId,
                mPhysicalDisplaySize.x, mPhysicalDisplaySize.y, displayWidth, displayHeight);
    }

    @Override
    void getStableRect(Rect out) {
        final InsetsState state = mDisplayContent.getInsetsStateController().getRawInsetsState();
        out.set(state.getDisplayFrame());
        out.inset(state.calculateInsets(out, out, systemBars(), true /* ignoreVisibility */));
    }

    /**
     * Get the default display area on the display dedicated to app windows. This one should be used
     * only as a fallback location for activity launches when no target display area is specified,
     * or for cases when multi-instance is not supported yet (like Split-screen, PiP or Recents).
     */
    TaskDisplayArea getDefaultTaskDisplayArea() {
        return mDisplayAreaPolicy.getDefaultTaskDisplayArea();
    }

    /**
     * Checks for all non-organized {@link DisplayArea}s for if there is any existing organizer for
     * their features. If so, registers them with the matched organizer.
     */
    @VisibleForTesting
    void updateDisplayAreaOrganizers() {
        if (!isTrusted()) {
            // No need to update for untrusted display.
            return;
        }
        forAllDisplayAreas(displayArea -> {
            if (displayArea.isOrganized()) {
                return;
            }
            // Check if we have a registered organizer for the DA feature.
            final IDisplayAreaOrganizer organizer =
                    mAtmService.mWindowOrganizerController.mDisplayAreaOrganizerController
                            .getOrganizerByFeature(displayArea.mFeatureId);
            if (organizer != null) {
                displayArea.setOrganizer(organizer);
            }
        });
    }

    @Override
    void switchUser(int userId) {
        super.switchUser(userId);
        mWmService.mWindowsChanged = true;
        mDisplayPolicy.switchUser();
    }

    private boolean shouldDeferRemoval() {
        return mTransitionController.isTransitionOnDisplay(this);
    }

    @Override
    void removeIfPossible() {
        if (shouldDeferRemoval()) {
            setRemovalRequested(true);
            return;
        }
        removeImmediately();
    }

    @Override
    void removeImmediately() {
        if (!com.android.window.flags.Flags.transitInvisibleExistenceChangeV2()) {
            // skip removal request reset on actual removal
            setRemovalRequested(false);
        }
        try {
            if (DesktopExperienceFlags.ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT.isTrue()
                    && mWmService.mDisplayWindowSettings.shouldShowSystemDecorsLocked(this)) {
                mDisplayPolicy.notifyDisplayRemoveSystemDecorations();
            }
            mUnknownAppVisibilityController.clear();
            mTransitionController.unregisterLegacyListener(mFixedRotationTransitionListener);
            enableHighPerfTransition(false);
            mDeviceStateController.unregisterDeviceStateCallback(mDeviceStateListener);
            super.removeImmediately();
            if (DEBUG_DISPLAY) Slog.v(TAG_WM, "Removing display=" + this);
            mPointerEventDispatcher.dispose();
            mSystemGestureExclusionListeners.kill();
            // Unlink death from remote to clear the reference from binder -> mRemoteInsetsDeath
            // -> this DisplayContent.
            setRemoteInsetsController(null);
            mOverlayLayer.release();
            mPointerOverlayLayer.release();
            mInputOverlayLayer.release();
            mA11yOverlayLayer.release();
            mPointerEventDispatcherOverlayLayer.release();
            mInputMonitor.onDisplayRemoved();
            mWmService.mDisplayNotificationController.dispatchDisplayRemoved(this);
            mDisplayRotation.onDisplayRemoved();
            mWmService.mAccessibilityController.onDisplayRemoved(mDisplayId);
            mWmService.mFocusNotificationController.onDisplayRemoved(mDisplayId);
            mRootWindowContainer.mTaskSupervisor
                    .getKeyguardController().onDisplayRemoved(this);
            mWmService.mDisplayWindowSettings.onDisplayRemoved(this);
            getDisplayUiContext().unregisterComponentCallbacks(mSysUiContextConfigCallback);
            removeAllDisplayMirrors(getPendingTransaction());
        } finally {
            mDisplayReady = false;
        }

        // Apply the pending transaction here since we may not be able to reach the DisplayContent
        // on the next traversal if it's removed from RootWindowContainer child list.
        getPendingTransaction().apply();
        mWmService.mWindowPlacerLocked.requestTraversal();
    }

    /** Returns true if a removal action is still being deferred. */
    @Override
    boolean handleCompleteDeferredRemoval() {
        final boolean stillDeferringRemoval =
                super.handleCompleteDeferredRemoval() || shouldDeferRemoval();

        if (!stillDeferringRemoval && isRemovalRequested()) {
            removeImmediately();
            return false;
        }
        return stillDeferringRemoval;
    }

    void adjustForImeIfNeeded() {
        final boolean imeVisible = mImeWindow != null && mImeWindow.isVisible()
                && mImeWindow.isDisplayed();
        final int imeHeight = getInputMethodWindowVisibleHeight();
        mPinnedTaskController.setAdjustedForIme(imeVisible, imeHeight);
    }

    int getInputMethodWindowVisibleHeight() {
        final InsetsState state = getInsetsStateController().getRawInsetsState();
        final InsetsSource imeSource = state.peekSource(ID_IME);
        if (imeSource == null || !imeSource.isVisible()) {
            return 0;
        }
        final Rect imeFrame = imeSource.getVisibleFrame() != null
                ? imeSource.getVisibleFrame() : imeSource.getFrame();
        final Rect dockFrame = mTmpRect;
        dockFrame.set(state.getDisplayFrame());
        dockFrame.inset(state.calculateInsets(dockFrame, dockFrame, systemBars() | displayCutout(),
                false /* ignoreVisibility */));
        return dockFrame.bottom - imeFrame.top;
    }

    void enableHighPerfTransition(boolean enable) {
        if (!mWmService.mSupportsHighPerfTransitions) {
            return;
        }
        if (enable) {
            if (mTransitionPrefSession == null) {
                mTransitionPrefSession = mWmService.mSystemPerformanceHinter.createSession(
                        SystemPerformanceHinter.HINT_SF, mDisplayId, "Transition");
            }
            mTransitionPrefSession.start();
        } else if (mTransitionPrefSession != null) {
            mTransitionPrefSession.close();
        }
    }

    void enableHighFrameRate(boolean enable) {
        if (enable) {
            if (mHighFrameRateSession == null) {
                mHighFrameRateSession = mWmService.mSystemPerformanceHinter.createSession(
                        SystemPerformanceHinter.HINT_SF_FRAME_RATE, mDisplayId, "WindowAnimation");
            }
            mHighFrameRateSession.start();
        } else if (mHighFrameRateSession != null) {
            mHighFrameRateSession.close();
        }
    }

    void rotateBounds(@Rotation int oldRotation, @Rotation int newRotation, Rect inOutBounds) {
        // Get display bounds on oldRotation as parent bounds for the rotation.
        getBounds(mTmpRect, oldRotation);
        RotationUtils.rotateBounds(inOutBounds, mTmpRect, oldRotation, newRotation);
    }

    /**
     * Collects this display into an already-collecting transition.
     */
    void collectDisplayChange(@NonNull Transition transition) {
        if (!mLastHasContent) return;
        if (!transition.isCollecting()) return;
        if (!transition.mParticipants.contains(this)) {
            transition.collect(this);
            startAsyncRotationIfNeeded();
            if (mFixedRotationLaunchingApp != null) {
                setSeamlessTransitionForFixedRotation(transition);
            }
        } else if (mAsyncRotationController != null && !isRotationChanging()) {
            Slog.i(TAG, "Finish AsyncRotation for previous intermediate change");
            finishAsyncRotationIfPossible();
        }
    }

    /**
     * Requests to start a transition for a display change. {@code changes} must be non-zero.
     */
    void requestChangeTransition(@ActivityInfo.Config int changes,
            @Nullable TransitionRequestInfo.DisplayChange displayChange,
            @NonNull ActionChain chain) {
        final TransitionController controller = mTransitionController;
        final Transition t = controller.requestStartDisplayTransition(TRANSIT_CHANGE, 0 /* flags */,
                this, null /* remoteTransition */, displayChange);
        chain.attachTransition(t);
        t.collect(this);
        mAtmService.startPowerMode(POWER_MODE_REASON_CHANGE_DISPLAY);
        if (mAsyncRotationController != null) {
            // Give a chance to update the transform if the current rotation is changed when
            // some windows haven't finished previous rotation.
            mAsyncRotationController.updateRotation();
        }
        if (mFixedRotationLaunchingApp != null) {
            startAsyncRotationIfNeeded();
            // A fixed-rotation transition is done, then continue to start a seamless display
            // transition.
            setSeamlessTransitionForFixedRotation(t);
        } else if (isRotationChanging()) {
            if (displayChange != null) {
                final boolean seamless = mDisplayRotation.shouldRotateSeamlessly(
                        displayChange.getStartRotation(), displayChange.getEndRotation(),
                        false /* forceUpdate */);
                if (seamless) {
                    t.onSeamlessRotating(this);
                }
            }
            mWmService.mLatencyTracker.onActionStart(ACTION_ROTATE_SCREEN);
            controller.mTransitionMetricsReporter.associate(t.getToken(),
                    startTime -> mWmService.mLatencyTracker.onActionEnd(ACTION_ROTATE_SCREEN));
            startAsyncRotation(false /* shouldDebounce */);
        }
        t.setKnownConfigChanges(this, changes);
    }

    private void setSeamlessTransitionForFixedRotation(Transition t) {
        t.setSeamlessRotation(this);
        // Before the start transaction is applied, the non-app windows need to keep in previous
        // rotation to avoid showing inconsistent content.
        if (mAsyncRotationController != null) {
            mAsyncRotationController.keepAppearanceInPreviousRotation();
        }
    }

    @CallSuper
    @Override
    public void dumpDebug(ProtoOutputStream proto, long fieldId,
            @WindowTracingLogLevel int logLevel) {
        // Critical log level logs only visible elements to mitigate performance overheard
        if (logLevel == WindowTracingLogLevel.CRITICAL && !isVisible()) {
            return;
        }

        final long token = proto.start(fieldId);
        super.dumpDebug(proto, ROOT_DISPLAY_AREA, logLevel);

        proto.write(ID, mDisplayId);
        proto.write(DPI, mBaseDisplayDensity);
        mDisplayInfo.dumpDebug(proto, DISPLAY_INFO);
        mDisplayRotation.dumpDebug(proto, DISPLAY_ROTATION);
        mDisplayFrames.dumpDebug(proto, DISPLAY_FRAMES);
        proto.write(MIN_SIZE_OF_RESIZEABLE_TASK_DP, mMinSizeOfResizeableTaskDp);
        mTransitionController.dumpDebugLegacy(proto, APP_TRANSITION);
        if (mFocusedApp != null) {
            mFocusedApp.writeNameToProto(proto, FOCUSED_APP);
        }

        final Task focusedRootTask = getFocusedRootTask();
        if (focusedRootTask != null) {
            proto.write(FOCUSED_ROOT_TASK_ID, focusedRootTask.getRootTaskId());
            final ActivityRecord focusedActivity = focusedRootTask.getDisplayArea()
                    .getFocusedActivity();
            if (focusedActivity != null) {
                focusedActivity.writeIdentifierToProto(proto, RESUMED_ACTIVITY);
            }
        } else {
            proto.write(FOCUSED_ROOT_TASK_ID, INVALID_TASK_ID);
        }
        proto.write(DISPLAY_READY, isReady());
        proto.write(IS_SLEEPING, isSleeping());
        for (int i = 0; i < mAllSleepTokens.size(); ++i) {
            mAllSleepTokens.get(i).writeTagToProto(proto, SLEEP_TOKENS);
        }

        if (mImeLayeringTarget != null) {
            mImeLayeringTarget.writeIdentifierToProto(
                    proto, INPUT_METHOD_LAYERING_TARGET_IDENTIFIER);
        }
        if (mImeInputTarget != null && mImeInputTarget.getWindowState() != null) {
            mImeInputTarget.getWindowState().writeIdentifierToProto(
                    proto, INPUT_METHOD_INPUT_TARGET_IDENTIFIER);
        }
        if (mImeControlTarget != null) {
            if (mImeControlTarget.getWindow() != null) {
                mImeControlTarget.getWindow().writeIdentifierToProto(
                        proto, INPUT_METHOD_CONTROL_TARGET_IDENTIFIER);
            } else if (mImeControlTarget instanceof RemoteInsetsControlTarget rict) {
                rict.writeIdentifierToProto(proto,
                        INPUT_METHOD_CONTROL_TARGET_IDENTIFIER);
            }
        }
        if (mRemoteInsetsControlTarget != null) {
            mRemoteInsetsControlTarget.dumpDebug(proto,
                    REMOTE_INSETS_CONTROL_TARGET, logLevel);
        }
        if (mCurrentFocus != null) {
            mCurrentFocus.writeIdentifierToProto(proto, CURRENT_FOCUS_IDENTIFIER);
        }
        if (mInsetsStateController != null) {
            mInsetsStateController.dumpDebug(proto, INSETS_STATE_CONTROLLER);
        }
        proto.write(IME_POLICY, getImePolicy());
        for (Rect r : mRestrictedKeepClearAreas) {
            r.dumpDebug(proto, KEEP_CLEAR_AREAS);
        }
        for (Rect r : mUnrestrictedKeepClearAreas) {
            r.dumpDebug(proto, KEEP_CLEAR_AREAS);
        }
        proto.write(ENGAGEMENT_MODE, mEngagementMode);
        mDisplayPolicy.dumpDebug(proto, DISPLAY_POLICY);
        mInsetsPolicy.dumpDebug(proto, DisplayContentProto.INSETS_POLICY);
        proto.end(token);
    }

    @Override
    long getProtoFieldId() {
        return DISPLAY_CONTENT;
    }

    @Override
    public void dump(PrintWriter pw, String prefix, boolean dumpAll) {
        pw.print(prefix);
        pw.println("Display: mDisplayId=" + mDisplayId + (isOrganized() ? " (organized)" : ""));
        final String subPrefix = "  " + prefix;
        pw.print(subPrefix); pw.print("init="); pw.print(mInitialDisplayWidth); pw.print("x");
        pw.print(mInitialDisplayHeight); pw.print(" "); pw.print(mInitialDisplayDensity);
        pw.print("dpi");
        pw.print(" mMinSizeOfResizeableTaskDp="); pw.print(mMinSizeOfResizeableTaskDp);
        if (mInitialDisplayWidth != mBaseDisplayWidth
                || mInitialDisplayHeight != mBaseDisplayHeight
                || mInitialDisplayDensity != mBaseDisplayDensity) {
            pw.print(" base=");
            pw.print(mBaseDisplayWidth); pw.print("x"); pw.print(mBaseDisplayHeight);
            pw.print(" "); pw.print(mBaseDisplayDensity); pw.print("dpi");
        }
        if (mDisplayScalingDisabled) {
            pw.println(" noscale");
        }
        pw.print(" cur=");
        pw.print(mDisplayInfo.logicalWidth);
        pw.print("x"); pw.print(mDisplayInfo.logicalHeight);
        pw.print(" app=");
        pw.print(mDisplayInfo.appWidth);
        pw.print("x"); pw.print(mDisplayInfo.appHeight);
        pw.print(" rng="); pw.print(mDisplayInfo.smallestNominalAppWidth);
        pw.print("x"); pw.print(mDisplayInfo.smallestNominalAppHeight);
        pw.print("-"); pw.print(mDisplayInfo.largestNominalAppWidth);
        pw.print("x"); pw.println(mDisplayInfo.largestNominalAppHeight);
        pw.print(subPrefix + "isRemovalRequested=" + isRemovalRequested()
                + " mLayoutNeeded=" + mLayoutNeeded);

        pw.println();
        super.dump(pw, prefix, dumpAll);
        pw.print(prefix); pw.print("mHasSetIgnoreOrientationRequest=");
        pw.print(mHasSetIgnoreOrientationRequest);
        pw.print(" ignoreOrientationRequest="); pw.println(getIgnoreOrientationRequest());
        pw.print(prefix); pw.print("mSleeping="); pw.print(mSleeping);
        pw.print(" mAllSleepTokens="); pw.println(mAllSleepTokens);
        pw.print(prefix); pw.print("mLayoutSeq="); pw.println(mLayoutSeq);

        pw.print(prefix); pw.print("mImeWindow="); pw.println(mImeWindow);
        pw.print(prefix); pw.print("mImeLayeringTarget="); pw.println(mImeLayeringTarget);
        pw.print(prefix); pw.print("mImeInputTarget="); pw.println(mImeInputTarget);
        pw.print(prefix); pw.print("mImeControlTarget="); pw.println(mImeControlTarget);
        mImeContainer.dump(pw, prefix);
        pw.print(prefix); pw.print("mImeParent="); pw.println(mImeParent);
        pw.print(prefix); pw.print("mRemoteInsetsControlTarget=");
        pw.println(mRemoteInsetsControlTarget);
        pw.print(prefix); pw.print("mCurrentFocus="); pw.println(mCurrentFocus);
        pw.print(prefix); pw.print("mFocusedApp="); pw.println(mFocusedApp);
        pw.print(prefix); pw.print("mFixedRotationLaunchingApp=");
        pw.println(mFixedRotationLaunchingApp);
        if (mAsyncRotationController != null) {
            mAsyncRotationController.dump(pw, prefix);
        }

        pw.println();
        pw.print(prefix + "mHoldScreenWindow="); pw.print(mHoldScreenWindow);
        pw.println();
        pw.print(prefix + "mObscuringWindow="); pw.print(mObscuringWindow);
        pw.println();
        pw.print(prefix + "mLastWakeLockHoldingWindow="); pw.print(mLastWakeLockHoldingWindow);
        pw.println();
        pw.print(prefix + "mLastWakeLockObscuringWindow=");
        pw.println(mLastWakeLockObscuringWindow);

        pw.println();
        pw.print(prefix);
        pw.print("mIsHardwareRendererOutputDisabled=");
        pw.println(mIsHardwareRendererOutputDisabled);
        pw.print(prefix);
        pw.print("mAreClientRenderingLimitationsEnabled=");
        pw.println(mAreClientRenderingLimitationsEnabled);

        pw.println();
        mWallpaperController.dump(pw, "  ");

        if (mSystemGestureExclusionListeners.getRegisteredCallbackCount() > 0) {
            pw.println();
            pw.print("  mSystemGestureExclusion=");
            pw.println(mSystemGestureExclusion);
        }

        if (!mRestrictedKeepClearAreas.isEmpty()) {
            pw.println();
            pw.print("  restrictedKeepClearAreas=");
            pw.println(mRestrictedKeepClearAreas);
        }
        if (!mUnrestrictedKeepClearAreas.isEmpty()) {
            pw.println();
            pw.print("  unrestrictedKeepClearAreas=");
            pw.println(mUnrestrictedKeepClearAreas);
        }

        pw.println();
        pw.println(prefix + "Display areas in top down Z order:");
        dumpChildDisplayArea(pw, subPrefix, dumpAll);

        pw.println();
        pw.println(prefix + "Task display areas in top down Z order:");
        forAllTaskDisplayAreas(taskDisplayArea -> {
            taskDisplayArea.dump(pw, prefix + "  ", dumpAll);
        });

        pw.println();

        // Dump root task references
        final Task rootHomeTask = getDefaultTaskDisplayArea().getRootHomeTask();
        if (rootHomeTask != null) {
            pw.println(prefix + "rootHomeTask=" + rootHomeTask.getName());
        }
        final Task rootPinnedTask = getDefaultTaskDisplayArea().getRootPinnedTask();
        if (rootPinnedTask != null) {
            pw.println(prefix + "rootPinnedTask=" + rootPinnedTask.getName());
        }
        // TODO: Support recents on non-default task containers
        final Task rootRecentsTask = getDefaultTaskDisplayArea().getRootTask(
                WINDOWING_MODE_UNDEFINED, ACTIVITY_TYPE_RECENTS);
        if (rootRecentsTask != null) {
            pw.println(prefix + "rootRecentsTask=" + rootRecentsTask.getName());
        }
        final Task rootDreamTask =
                getRootTask(WINDOWING_MODE_UNDEFINED, ACTIVITY_TYPE_DREAM);
        if (rootDreamTask != null) {
            pw.println(prefix + "rootDreamTask=" + rootDreamTask.getName());
        }

        pw.println();
        mPinnedTaskController.dump(prefix, pw);

        pw.println();
        mDisplayFrames.dump(prefix, pw);
        pw.println();
        mDisplayPolicy.dump(prefix, pw);
        pw.println();
        mDisplayRotation.dump(prefix, pw);
        pw.println();
        mInputMonitor.dump(pw, "  ");
        pw.println();
        mInsetsStateController.dump(prefix, pw);
        mInsetsPolicy.dump(prefix, pw);
        mDwpcHelper.dump(prefix, pw);
        pw.println();
        mWmService.mDisplayWindowSettings.dump(this, prefix, pw);
        pw.println();
    }

    @Override
    public String toString() {
        return "Display{#" + mDisplayId + " state=" + Display.stateToString(mDisplayInfo.state)
                + " size=" + mDisplayInfo.logicalWidth + "x" + mDisplayInfo.logicalHeight
                + " " + Surface.rotationToString(mDisplayInfo.rotation) + "}";
    }

    String getName() {
        return "Display " + mDisplayId + " name=\"" + mDisplayInfo.name + "\"";
    }

    /** Find the visible, touch-deliverable window under the given point */
    WindowState getTouchableWinAtPointLocked(float xf, float yf) {
        final int x = (int) xf;
        final int y = (int) yf;
        final WindowState touchedWin = getWindow(w -> {
            final int flags = w.mAttrs.flags;
            if (!w.isVisible()) {
                return false;
            }
            if ((flags & FLAG_NOT_TOUCHABLE) != 0) {
                return false;
            }

            w.getVisibleBounds(mTmpRect);
            if (!mTmpRect.contains(x, y)) {
                return false;
            }

            w.getTouchableRegion(mTmpRegion);

            final int touchFlags = flags & (FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL);
            return mTmpRegion.contains(x, y) || touchFlags == 0;
        });

        return touchedWin;
    }

    boolean canAddToastWindowForUid(int uid) {
        // We allow one toast window per UID being shown at a time.
        // Also if the app is focused adding more than one toast at
        // a time for better backwards compatibility.
        final WindowState focusedWindowForUid = getWindow(w ->
                w.getUid() == uid && w.isFocused());
        if (focusedWindowForUid != null) {
            return true;
        }
        final WindowState win = getWindow(w ->
                w.mAttrs.type == TYPE_TOAST && w.getUid() == uid && !w.mPermanentlyHidden
                        && !w.mWindowRemovalAllowed);
        return win == null;
    }

    void scheduleToastWindowsTimeoutIfNeededLocked(WindowState oldFocus, WindowState newFocus) {
        if (oldFocus == null || (newFocus != null && newFocus.getUid() == oldFocus.getUid())) {
            return;
        }

        // Used to communicate the old focus to the callback method.
        mTmpWindow = oldFocus;

        forAllWindows(mScheduleToastTimeout, false /* traverseTopToBottom */);
    }

    /**
     * @see Display#FLAG_STEAL_TOP_FOCUS_DISABLED
     * @return True if this display can become the top focused display, false otherwise.
     */
    boolean canStealTopFocus() {
        if ((mDisplayInfo.flags & Display.FLAG_STEAL_TOP_FOCUS_DISABLED) != 0) {
            return false;
        }
        return mWmService.mDisplayWindowSettings.canStealTopFocus(this);
    }

    /**
     * Looking for the focused window on this display if the top focused display hasn't been
     * found yet (topFocusedDisplayId is INVALID_DISPLAY), per-display focused was allowed, or
     * the display is presenting. The last one is needed to update system bar visibility in response
     * to presentation visibility because per-display focus is needed to change system bar
     * visibility, but the display shouldn't get global focus when a presentation gets shown.
     *
     * @param topFocusedDisplayId Id of the top focused display.
     * @return The focused window or null if there isn't any or no need to seek.
     */
    WindowState findFocusedWindowIfNeeded(int topFocusedDisplayId) {
        return (hasOwnFocus() || topFocusedDisplayId == INVALID_DISPLAY
                || mWmService.mPresentationController.isPresentationVisible(mDisplayId))
                    ? findFocusedWindow() : null;
    }

    /**
     * Find the focused window of this DisplayContent. The search takes the state of the display
     * content into account
     * @return The focused window, null if none was found.
     */
    WindowState findFocusedWindow() {
        mTmpWindow = null;

        // mFindFocusedWindow will populate mTmpWindow with the new focused window when found.
        forAllWindows(mFindFocusedWindow, true /* traverseTopToBottom */);

        if (mTmpWindow == null) {
            ProtoLog.v(WM_DEBUG_FOCUS_LIGHT, "findFocusedWindow: No focusable windows, display=%d",
                    getDisplayId());
        }
        return mTmpWindow;
    }

    /**
     * Returns the focused window of the given Activity if the Activity is focused.
     */
    WindowState findFocusedWindow(ActivityRecord activityRecord) {
        final ActivityRecord tmpApp = mFocusedApp;
        mTmpWindow = null;
        try {
            mFocusedApp = activityRecord;
            // mFindFocusedWindow will populate mTmpWindow with the new focused window when found.
            activityRecord.forAllWindows(mFindFocusedWindow, true /* traverseTopToBottom */);
        } finally {
            mFocusedApp = tmpApp;
        }
        return mTmpWindow;
    }

    /**
     * Update the focused window and make some adjustments if the focus has changed.
     *
     * @param mode Indicates the situation we are in. Possible modes are:
     *             {@link WindowManagerService#UPDATE_FOCUS_NORMAL},
     *             {@link WindowManagerService#UPDATE_FOCUS_PLACING_SURFACES},
     *             {@link WindowManagerService#UPDATE_FOCUS_WILL_PLACE_SURFACES},
     *             {@link WindowManagerService#UPDATE_FOCUS_REMOVING_FOCUS}
     * @param updateInputWindows Whether to sync the window information to the input module.
     * @param topFocusedDisplayId Display id of current top focused display.
     * @return {@code true} if the focused window has changed.
     */
    boolean updateFocusedWindowLocked(int mode, boolean updateInputWindows,
            int topFocusedDisplayId) {
        // Don't re-assign focus automatically away from a should-keep-focus app window.
        // `findFocusedWindow` will always grab the transient-launch app since it is "on top" which
        // would create a mismatch, so just early-out here.
        if (mCurrentFocus != null && mTransitionController.shouldKeepFocus(mCurrentFocus)
                // This is only keeping focus, so don't early-out if the focused-app has been
                // explicitly changed (eg. via setFocusedTask).
                && mFocusedApp != null && mCurrentFocus.isDescendantOf(mFocusedApp)
                && mCurrentFocus.isVisible() && mCurrentFocus.isFocusable()) {
            ProtoLog.v(WM_DEBUG_FOCUS, "Current transition prevents automatic focus change");
            return false;
        }
        WindowState newFocus = findFocusedWindowIfNeeded(topFocusedDisplayId);
        if (mCurrentFocus == newFocus) {
            return false;
        }
        boolean imeLayeringTargetChanged = false;
        if (mImeWindow != null) {
            final WindowState prevTarget = mImeLayeringTarget;
            final WindowState newTarget = computeImeLayeringTarget(true /* update*/);
            imeLayeringTargetChanged = prevTarget != newTarget;

            if (mode != UPDATE_FOCUS_WILL_ASSIGN_LAYERS
                    && mode != UPDATE_FOCUS_WILL_PLACE_SURFACES) {
                assignWindowLayers(false /* setLayoutNeeded */);
            }

            if (imeLayeringTargetChanged) {
                mWmService.mWindowsChanged = true;
                setLayoutNeeded();
                newFocus = findFocusedWindowIfNeeded(topFocusedDisplayId);
            }
        }

        return setFocusedWindowLocked(newFocus, mode, updateInputWindows, imeLayeringTargetChanged);
    }

    boolean setFocusedWindowLocked(WindowState newFocus, int mode, boolean updateInputWindows,
            Boolean imeLayeringTargetChanged) {
        if (mCurrentFocus == newFocus) {
            return false;
        }
        boolean resolvedImeTargetChanged = false;
        if (imeLayeringTargetChanged == null) {
            if (mImeWindow != null) {
                final WindowState prevTarget = mImeLayeringTarget;
                final WindowState newTarget = computeImeLayeringTarget(true /* update*/);
                resolvedImeTargetChanged = prevTarget != newTarget;

                if (mode != UPDATE_FOCUS_WILL_ASSIGN_LAYERS
                        && mode != UPDATE_FOCUS_WILL_PLACE_SURFACES) {
                    assignWindowLayers(false /* setLayoutNeeded */);
                }

                if (resolvedImeTargetChanged) {
                    mWmService.mWindowsChanged = true;
                    setLayoutNeeded();
                }
            }
        } else {
            resolvedImeTargetChanged = imeLayeringTargetChanged;
        }

        ProtoLog.d(WM_DEBUG_FOCUS_LIGHT, "Changing focus from %s to %s displayId=%d Callers=%s",
                mCurrentFocus, newFocus, getDisplayId(), Debug.getCallers(4));
        final WindowState oldFocus = mCurrentFocus;
        mCurrentFocus = newFocus;

        if (newFocus != null) {
            mWinAddedSinceNullFocus.clear();
            mWinRemovedSinceNullFocus.clear();

            if (newFocus.canReceiveKeys()) {
                // Displaying a window implicitly causes dispatching to be unpaused.
                // This is to protect against bugs if someone pauses dispatching but
                // forgets to resume.
                newFocus.mToken.paused = false;
            }
        }

        getDisplayPolicy().focusChangedLw(oldFocus, newFocus);
        mAtmService.mBackNavigationController.onFocusChanged(newFocus);

        if (resolvedImeTargetChanged && oldFocus != mImeWindow) {
            // Focus of the input method window changed. Perform layout if needed.
            if (mode == UPDATE_FOCUS_PLACING_SURFACES) {
                performLayout(true /*initial*/,  updateInputWindows);
            } else if (mode == UPDATE_FOCUS_WILL_PLACE_SURFACES) {
                // Client will do the layout, but we need to assign layers
                // for handleNewWindowLocked() below.
                assignWindowLayers(false /* setLayoutNeeded */);
            }
        }

        if (mode != UPDATE_FOCUS_WILL_ASSIGN_LAYERS) {
            // If we defer assigning layers, then the caller is responsible for doing this part.
            getInputMonitor().setInputFocusLw(newFocus, updateInputWindows);
        }

        adjustForImeIfNeeded();

        // We may need to schedule some toast windows to be removed. The toasts for an app that
        // does not have input focus are removed within a timeout to prevent apps to redress
        // other apps' UI.
        scheduleToastWindowsTimeoutIfNeededLocked(oldFocus, newFocus);

        if (mode == UPDATE_FOCUS_PLACING_SURFACES) {
            pendingLayoutChanges |= FINISH_LAYOUT_REDO_ANIM;
        }

        // Notify the accessibility manager for the change so it has the windows before the newly
        // focused one starts firing events.
        // TODO(b/151179149) investigate what info accessibility service needs before input can
        // dispatch focus to clients.
        if (mWmService.mAccessibilityController.hasCallbacks()) {
            mWmService.mH.sendMessage(PooledLambda.obtainMessage(
                    this::updateAccessibilityOnWindowFocusChanged,
                    mWmService.mAccessibilityController));
        }

        handleA11yEmbeddedConnectionUpdatesForFocusedWindow();

        return true;
    }

    void updateAccessibilityOnWindowFocusChanged(AccessibilityController accessibilityController) {
        accessibilityController.onWindowFocusChangedNot(getDisplayId());
    }

    /**
     * Set the new focused app to this display.
     *
     * @param newFocus the new focused {@link ActivityRecord}.
     * @return true if the focused app is changed.
     */
    boolean setFocusedApp(ActivityRecord newFocus) {
        if (newFocus != null) {
            final DisplayContent appDisplay = newFocus.getDisplayContent();
            if (appDisplay != this) {
                throw new IllegalStateException(newFocus + " is not on " + getName()
                        + " but " + ((appDisplay != null) ? appDisplay.getName() : "none"));
            }

            // Called even if the focused app is not changed in case the app is moved to a different
            // TaskDisplayArea.
            onLastFocusedTaskDisplayAreaChanged(newFocus.getDisplayArea());
        }
        if (mFocusedApp == newFocus) {
            ProtoLog.i(WM_DEBUG_FOCUS_LIGHT, "Same focused app=%s", mFocusedApp);
            return false;
        }
        ProtoLog.i(WM_DEBUG_FOCUS_LIGHT, "setFocusedApp %s displayId=%d Callers=%s",
                newFocus, getDisplayId(), Debug.getCallers(4));
        final Task oldTask = mFocusedApp != null ? mFocusedApp.getTask() : null;
        final Task newTask = newFocus != null ? newFocus.getTask() : null;
        mFocusedApp = newFocus;
        if (oldTask != newTask) {
            if (oldTask != null) oldTask.onAppFocusChanged(false);
            if (newTask != null) newTask.onAppFocusChanged(true);
        }

        getInputMonitor().setFocusedAppLw(newFocus);
        return true;
    }

    /** Update the top activity and the uids of non-finishing activity */
    void onRunningActivityChanged() {
        mDwpcHelper.onRunningActivityChanged();
    }

    /** Called when the focused {@link TaskDisplayArea} on this display may have changed. */
    void onLastFocusedTaskDisplayAreaChanged(@Nullable TaskDisplayArea taskDisplayArea) {
        mOrientationRequestingTaskDisplayArea = taskDisplayArea;
    }

    /**
     * Gets the {@link TaskDisplayArea} that we respect orientation requests from apps below it.
     */
    @Nullable
    TaskDisplayArea getOrientationRequestingTaskDisplayArea() {
        return mOrientationRequestingTaskDisplayArea;
    }

    /** Updates the layer assignment of windows on this display. */
    void assignWindowLayers(boolean setLayoutNeeded) {
        Trace.traceBegin(TRACE_TAG_WINDOW_MANAGER, "assignWindowLayers");
        assignChildLayers(getSyncTransaction());
        if (setLayoutNeeded) {
            setLayoutNeeded();
        }

        // We accumlate the layer changes in-to "getPendingTransaction()" but we defer
        // the application of this transaction until the animation pass triggers
        // prepareSurfaces. This allows us to synchronize Z-ordering changes with
        // the hiding and showing of surfaces.
        scheduleAnimation();
        Trace.traceEnd(TRACE_TAG_WINDOW_MANAGER);
    }

    /** Returns true if a leaked surface was destroyed */
    boolean destroyLeakedSurfaces() {
        // Used to indicate that a surface was leaked.
        mTmpWindow = null;
        final Transaction t = mWmService.mTransactionFactory.get();
        forAllWindows(w -> {
            final WindowStateAnimator wsa = w.mWinAnimator;
            if (wsa.mSurfaceControl == null) {
                return;
            }
            if (!mWmService.mSessions.contains(wsa.mSession)) {
                Slog.w(TAG_WM, "LEAKED SURFACE (session doesn't exist): "
                        + w + " surface=" + wsa.mSurfaceControl
                        + " token=" + w.mToken
                        + " pid=" + w.mSession.mPid
                        + " uid=" + w.mSession.mUid);
                wsa.destroySurface(t);
                mWmService.mForceRemoves.add(w);
                mTmpWindow = w;
            } else if (w.mActivityRecord != null && !w.mActivityRecord.isClientVisible()) {
                Slog.w(TAG_WM, "LEAKED SURFACE (app token hidden): "
                        + w + " surface=" + wsa.mSurfaceControl
                        + " token=" + w.mActivityRecord);
                ProtoLog.i(WM_SHOW_TRANSACTIONS, "SURFACE LEAK DESTROY: %s", w);
                wsa.destroySurface(t);
                mTmpWindow = w;
            }
        }, false /* traverseTopToBottom */);
        t.apply();

        return mTmpWindow != null;
    }

    boolean hasAlertWindowSurfaces() {
        for (int i = mWmService.mSessions.size() - 1; i >= 0; --i) {
            if (mWmService.mSessions.valueAt(i).hasAlertWindowSurfaces(this)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Sets the window of the IME for the display. Also updates the {@link #mImeLayeringTarget} and
     * {@link #mImeControlTarget}.
     *
     * @param win the window of the IME to set, or {@code null} to remove it.
     */
    final void setImeWindow(@Nullable WindowState win) {
        ProtoLog.i(WM_DEBUG_IME, "setImeWindow %s", win);
        mImeWindow = win;
        mInsetsStateController.getImeSourceProvider().setWindow(win,
                mDisplayPolicy.getImeSourceFrameProvider(), null /* overrideFrameProviders */);
        computeImeLayeringTarget(true /* update */);
        updateImeControlTarget(false /* forceUpdateImeParent */);
    }

    /**
     * Directly sets the IME window, for testing purposes only. Real usages should call
     * {@link #setImeWindow}.
     *
     * @param win the window of the IME to set, or {@code null} to remove it.
     */
    @VisibleForTesting
    final void setImeWindowForTesting(@Nullable WindowState win) {
        mImeWindow = win;
    }

    /**
     * Computes and returns the new window that can be the IME layering target. Optionally updates
     * the IME layering target to this new value, and reports the update.
     *
     * @param update whether the IME layering target should be updated to the new value.
     *
     * @return the new IME layering target, or {@code null} if no suitable window was found.
     */
    @Nullable
    WindowState computeImeLayeringTarget(boolean update) {
        final WindowState target;
        if (mImeWindow == null) {
            // There isn't an IME so there shouldn't be a target...That was easy!
            target = null;
        } else {
            target = getWindow(mComputeImeLayeringTargetPredicate);
        }

        if (DEBUG_INPUT_METHOD) {
            Slog.v(TAG_WM, "computeImeLayeringTarget found: " + target + ", update: " + update
                    + ", was: " + mImeLayeringTarget + ", IME window: " + mImeWindow
                    + ", displayId: " + getDisplayId()
                    + (SHOW_STACK_CRAWLS ? " Callers=" + Debug.getCallers(4) : ""));
        }

        if (update) {
            setImeLayeringTarget(target);
        }

        return target;
    }

    private boolean isImeControlledByApp() {
        return mImeInputTarget != null && mImeInputTarget.shouldControlIme();
    }

    /**
     * Checks whether the IME should be attached to the app, that is whether the surface of the
     * {@link #mImeContainer} should be reparented to the surface of the
     * {@link #mImeLayeringTarget}'s Activity.
     */
    final boolean shouldImeAttachedToApp() {
        if (mImeContainer.isOrganized()) {
            return false;
        }

        // Force attaching IME to the display when magnifying, or it would be magnified with
        // target app together.
        final boolean allowAttachToApp = (mMagnificationSpec == null);

        return allowAttachToApp && isImeControlledByApp()
                && mImeLayeringTarget != null
                && mImeLayeringTarget.mActivityRecord != null
                && mImeLayeringTarget.getWindowingMode() == WINDOWING_MODE_FULLSCREEN
                // IME is attached to app windows that fill display area. This excludes
                // letterboxed windows.
                && mImeLayeringTarget.matchesDisplayAreaBounds();
    }

    /**
     * Checks whether the IME is attached to the app, that is whether
     * {@link #shouldImeAttachedToApp} returns {@code true}, and the {@link #mImeParent} is already
     * set as the {@link #mImeLayeringTarget}'s Activity.
     */
    final boolean isImeAttachedToApp() {
        return shouldImeAttachedToApp() && mImeParent != null
                && mImeParent.getSurfaceControl() != null
                && mImeParent.getSurfaceControl().isSameSurface(
                        mImeLayeringTarget.mActivityRecord.getSurfaceControl());
    }

    /**
     * Finds the window which can host IME if IME target cannot host it.
     * e.g. IME target cannot host IME  when display doesn't support IME/system decorations.
     *
     * @param target current IME target.
     * @return {@link InsetsControlTarget} that can host IME.
     */
    InsetsControlTarget getImeHost(@Nullable WindowState target) {
        if (target != null
                && target.getDisplayContent().getImePolicy() == DISPLAY_IME_POLICY_LOCAL) {
            return target;
        }
        final DisplayContent fallbackDc = getImeFallbackDisplayContent();
        return fallbackDc.mRemoteInsetsControlTarget;
    }

    private DisplayContent getImeFallbackDisplayContent() {
        if (mImeFallbackDisplayId != INVALID_DISPLAY) {
            final DisplayContent fallbackDc = mWmService.mRoot
                    .getDisplayContent(mImeFallbackDisplayId);
            if (fallbackDc != null) {
                return fallbackDc;
            }
        }
        // Visible background users may have other than DEFAULT_DISPLAY marked as their main display
        return getUserMainDisplayContent();
    }

    private DisplayContent getUserMainDisplayContent() {
        final int userId = mWmService.mUmInternal.getUserAssignedToDisplay(mDisplayId);
        final DisplayContent defaultDc = mWmService.getUserMainDisplayContentLocked(userId);
        if (defaultDc == null) {
            throw new IllegalStateException(
                    "No default display was assigned to user " + userId);
        }
        return defaultDc;
    }

    /** Returns the window of the IME. */
    @Nullable
    final WindowState getImeWindow() {
        return mImeWindow;
    }

    /** Returns the window the IME is on top of. */
    @Nullable
    final WindowState getImeLayeringTarget() {
        return mImeLayeringTarget;
    }

    /** Returns the target which receives input from the IME. */
    @Nullable
    final InputTarget getImeInputTarget() {
        return mImeInputTarget;
    }

    /** Returns the target which controls the visibility and animation of the IME window. */
    @Nullable
    final InsetsControlTarget getImeControlTarget() {
        return mImeControlTarget;
    }

    /** Returns the container of IME windows. */
    @NonNull
    final ImeContainer getImeContainer() {
        return mImeContainer;
    }

    /**
     * Returns the {@link WindowContainer} whose surface is used to reparent the
     * {@link #mImeContainer}'s surface.
     */
    @Nullable
    final WindowContainer<?> getImeParent() {
        return mImeParent;
    }

    // IMPORTANT: When introducing new dependencies in this method or getImeFallbackDisplayId(),
    // make sure that changes to those result in RootWindowContainer.updateDisplayImePolicyCache()
    // being called.
    @DisplayImePolicy int getImePolicy() {
        if (!isTrusted()) {
            return DISPLAY_IME_POLICY_FALLBACK_DISPLAY;
        }
        return mWmService.mDisplayWindowSettings.getImePolicyLocked(this);
    }

    int getImeFallbackDisplayId() {
        if (mImeFallbackDisplayId != INVALID_DISPLAY) {
            return mImeFallbackDisplayId;
        }
        return getUserMainDisplayContent().getDisplayId();
    }

    void setImeFallbackDisplayId(int fallbackDisplayId) {
        if (mImeFallbackDisplayId != fallbackDisplayId) {
            mImeFallbackDisplayId = fallbackDisplayId;
            mWmService.mRoot.updateDisplayImePolicyCache();
        }
    }

    /** @see WindowManagerInternal#onToggleImeRequested */
    void onShowImeRequested() {
        if (mImeWindow == null) {
            return;
        }
        // If IME window will be shown on the rotated activity, share the transformed state to
        // IME window so it can compute rotated frame with rotated configuration.
        if (mFixedRotationLaunchingApp != null) {
            mImeWindow.mToken.linkFixedRotationTransform(mFixedRotationLaunchingApp);
            // Hide the window until the rotation is done to avoid intermediate artifacts if the
            // parent surface of ImeContainer is changed.
            if (mAsyncRotationController != null) {
                mAsyncRotationController.hideImeImmediately();
            }
        }
    }

    /**
     * Sets the IME layering target, and updates the IME control target. Also updates the IME parent
     * if necessary.
     *
     * @param target the window to place the IME on top of. If {@code null}, the IME will be placed
     *               on top of its parent's surface.
     */
    @VisibleForTesting
    void setImeLayeringTarget(@Nullable WindowState target) {
        // This function is also responsible for updating the IME control target and so in the case
        // where the IME layering target does not change but the IME input target does (for example,
        // IME moving to a SurfaceControlViewHost) we have to continue executing this function,
        // otherwise there is no work to do.
        if (target == mImeLayeringTarget && mLastImeInputTarget == mImeInputTarget) {
            return;
        }
        mLastImeInputTarget = mImeInputTarget;

        // If the IME layering target is the IME input target, before it changes, prepare the IME
        // screenshot for the last IME layering target when its task is applying app transition.
        // This is for the better IME transition to keep IME visibility when transitioning to the
        // next task.
        if (mImeLayeringTarget != null && mImeLayeringTarget == mImeInputTarget) {
            final boolean nonAppImeLayeringTargetAnimatingExit = mImeLayeringTarget.mAnimatingExit
                    && mImeLayeringTarget.mAttrs.type != TYPE_BASE_APPLICATION
                    && mImeLayeringTarget.isSelfAnimating(0, ANIMATION_TYPE_WINDOW_ANIMATION);
            if (mImeLayeringTarget.inTransition()
                    || nonAppImeLayeringTargetAnimatingExit) {
                showImeScreenshot();
            }
        }

        ProtoLog.i(WM_DEBUG_IME, "setImeLayeringTarget %s", target);
        boolean forceUpdateImeParent = target != mImeLayeringTarget;
        mImeLayeringTarget = target;

        if (target != null && target.isImeOverlayLayeringTarget()) {
            mWmService.dispatchImeOverlayLayeringTargetVisibilityChanged(target.mClient.asBinder(),
                    target.mAttrs.type, target.isVisibleRequestedOrAdding() /* visible */,
                    false /* removed */, mDisplayId);
        } else {
            final int windowType = target != null ? target.mAttrs.type : INVALID_WINDOW_TYPE;
            mWmService.dispatchImeOverlayLayeringTargetVisibilityChanged(null /* token */,
                    windowType, false /* visible */, true /* removed */, mDisplayId);
        }

        // 1. Reparent the ImeContainer window to the new target's RootDisplayArea to get the
        // correct bounds and config. Only happens when the new target is in a different
        // RootDisplayArea and the ImeContainer is not organized (see FEATURE_IME and
        // updateImeParent).
        if (target != null && !mImeContainer.isOrganized()) {
            final RootDisplayArea targetRoot = target.getRootDisplayArea();
            if (targetRoot != null && targetRoot != mImeContainer.getRootDisplayArea()
                    // Try to reparent the ImeContainer window to the new target's RootDisplayArea
                    // to get the bounds and config that match the new target window.
                    && targetRoot.placeImeContainer(mImeContainer)) {
                // Update the IME parent since the ImeContainer window has been reparented.
                forceUpdateImeParent = true;
                // Directly hide the IME window so it doesn't flash immediately after reparenting.
                // InsetsController will make IME visible again before animating it.
                if (mImeWindow != null) {
                    mImeWindow.hide(false /* doAnimation */, false /* requestAnim */);
                }
            }
        }
        // 2. Assign window layers based on the IME parent to make sure it is on top of the app.
        assignWindowLayers(true /* setLayoutNeeded */);
        // 3. The z-order of IME might have been changed. Update the above insets state.
        mInsetsStateController.updateAboveInsetsState(
                mInsetsStateController.getRawInsetsState().isSourceOrDefaultVisible(ID_IME, ime()));
        // 4. Update the IME control target to apply any inset change and animation.
        // 5. Update the IME parent and the ImeContainer surface reparent if it changed.
        updateImeControlTarget(forceUpdateImeParent);
    }

    /**
     * Sets the IME input target.
     *
     * @param target the target to set.
     */
    @VisibleForTesting
    void setImeInputTarget(@Nullable InputTarget target) {
        if (mImeInputTargetTokenListenerPair != null) {
            // Unregister the listener before changing to the new IME input target.
            final WindowToken oldToken = mTokenMap.get(mImeInputTargetTokenListenerPair.first);
            if (oldToken != null) {
                oldToken.unregisterWindowContainerListener(mImeInputTargetTokenListenerPair.second);
            }
            mImeInputTargetTokenListenerPair = null;
        }
        ProtoLog.i(WM_DEBUG_IME, "setImeInputTarget %s", target);
        mImeInputTarget = target;
        // Notify listeners about IME input target window visibility by the target change.
        if (target != null) {
            // TODO(b/276743705): Let InputTarget register the visibility change of the hierarchy.
            final WindowState targetWin = target.getWindowState();
            if (targetWin != null) {
                mImeInputTargetTokenListenerPair = new Pair<>(targetWin.mToken.token,
                        new WindowContainerListener() {
                            @Override
                            public void onVisibleRequestedChanged(boolean isVisibleRequested) {
                                // Notify listeners for IME input target window visibility change
                                // requested by the parent container.
                                mWmService.dispatchImeInputTargetVisibilityChanged(
                                        targetWin.mClient.asBinder(), isVisibleRequested,
                                        targetWin.mActivityRecord != null
                                                && targetWin.mActivityRecord.finishing,
                                        mDisplayId);
                            }
                        });
                targetWin.mToken.registerWindowContainerListener(
                        mImeInputTargetTokenListenerPair.second);
                mWmService.dispatchImeInputTargetVisibilityChanged(targetWin.mClient.asBinder(),
                        targetWin.isVisible() /* visible */, false /* removed */, mDisplayId);
            }
        } else if (mImeControlTarget != null && mImeControlTarget == mRemoteInsetsControlTarget) {
            // TODO(b/421886264) Verify the case when the current display policy doesn't allow
            //  showing the IME and use default display remoteInsetsControlTarget instead.
            // The IME is not visible by definition of WindowInsets.Type.defaultVisible()

            // Race condition when switching focused displays but the RICT has to stay active
            // because the secondary display uses fallback IME policy
            // If the focused display is using THIS RICT as its fallback, we must not override
            // its visibility state.
            if (!isUsedAsFallbackDisplayForIme()) {
                mImeControlTarget.setImeInputTargetRequestedVisibility(false /* visible */,
                        null /* statsToken */);
            }
        }
        if (refreshImeSecureFlag(getPendingTransaction())) {
            mWmService.requestTraversal();
        }
    }

    /**
     * Returns {@code true} if this display is used as fallback to show IME by any active display.
     *
     * @see DISPLAY_IME_POLICY_FALLBACK_DISPLAY
     */
    boolean isUsedAsFallbackDisplayForIme() {
        if (mVisibleBackgroundUserEnabled) {
            // For MUMD case, we don't have a top focused display so, we need to go through all
            // displays and check for displays that have fallback ime policy that rely on current
            // display content to show IME using RICT.
            final int userId = mWmService.mUmInternal.getUserAssignedToDisplay(mDisplayId);
            final int[] displays = mWmService.mUmInternal.getDisplaysAssignedToUser(userId);
            if (displays != null) {
                for (int displayId : displays) {
                    final DisplayContent dc = mWmService.mRoot.getDisplayContent(displayId);
                    if (isUsedAsFallbackDisplayForIme(dc)) {
                        return true;
                    }
                }
            }
            return false;
        } else {
            final DisplayContent topFocusedDc = mWmService.mRoot.getTopFocusedDisplayContent();
            return isUsedAsFallbackDisplayForIme(topFocusedDc);
        }
    }

    /**
     * Returns {@code true} if this display is used as fallback to show IME by the provided display
     * content.
     *
     * @see DISPLAY_IME_POLICY_FALLBACK_DISPLAY
     */
    boolean isUsedAsFallbackDisplayForIme(@Nullable DisplayContent dc) {
        return dc != null && dc != this
                && dc.getImePolicy() == DISPLAY_IME_POLICY_FALLBACK_DISPLAY
                && dc.getImeInputTarget() != null
                && dc.getImeFallbackDisplayContent() == this;
    }

    /**
     * Re-check the IME input target's SECURE flag since it's possible to have changed after the
     * target was set.
     */
    boolean refreshImeSecureFlag(Transaction t) {
        boolean canScreenshot = mImeInputTarget == null || mImeInputTarget.canScreenshotIme();
        return mImeContainer.setCanScreenshot(t, canScreenshot);
    }

    /**
     * Directly sets the IME control target, for testing purposes only. Real usages should call
     * {@link #updateImeControlTarget}.
     *
     * @param target the target to set.
     */
    @VisibleForTesting
    void setImeControlTargetForTesting(@Nullable InsetsControlTarget target) {
        mImeControlTarget = target;
    }

    // ========== Begin of ImeScreenshot stuff ==========
    /** The IME screenshot surface to place on the task while transitioning to the next task. */
    @VisibleForTesting
    @Nullable
    ImeScreenshot mImeScreenshot;

    static final class ImeScreenshot {

        /** The name of the IME screenshot surface. */
        private static final String SURFACE_NAME = "IME-screenshot-surface";

        @NonNull
        private final WindowState mImeTarget;

        /** Builder for the surface. */
        @NonNull
        private final SurfaceControl.Builder mSurfaceBuilder;

        /**
         * The surface of the IME screenshot. This is only created while the screenshot is
         * requested.
         */
        @Nullable
        private SurfaceControl mSurface;
        /**
         * Position of the {@link #mSurface} relative to its parent, or {@code null} if no surface
         * exists.
         */
        @Nullable
        private Point mSurfacePosition;

        ImeScreenshot(@NonNull WindowState imeTarget,
                @NonNull SurfaceControl.Builder surfaceBuilder) {
            mImeTarget = imeTarget;
            mSurfaceBuilder = surfaceBuilder;
        }

        @NonNull
        WindowState getImeTarget() {
            return mImeTarget;
        }

        @Nullable
        @VisibleForTesting
        SurfaceControl getSurface() {
            return mSurface;
        }

        @NonNull
        private SurfaceControl createSurface(
                @NonNull ScreenCaptureInternal.ScreenshotHardwareBuffer b, @NonNull Transaction t) {
            final HardwareBuffer buffer = b.getHardwareBuffer();
            ProtoLog.i(WM_DEBUG_IME, "create IME screenshot for %s, buff width=%s, height=%s",
                    mImeTarget, buffer.getWidth(), buffer.getHeight());
            final ActivityRecord activity = mImeTarget.mActivityRecord;
            final SurfaceControl parent = mImeTarget.mAttrs.type == TYPE_BASE_APPLICATION
                    ? activity.getSurfaceControl()
                    : mImeTarget.getSurfaceControl();
            final SurfaceControl surface = mSurfaceBuilder
                    .setName(SURFACE_NAME)
                    .setBLASTLayer()
                    .setFormat(buffer.getFormat())
                    // Attaching IME screenshot to the associated IME layering target on the
                    // activity when:
                    // - The target is activity main window: attaching on top of the activity.
                    // - The target is non-activity main window (e.g. activity overlay or
                    // dialog-themed activity): attaching on top of the target since the layer has
                    // already above the activity.
                    .setParent(parent)
                    .setCallsite("DisplayContent.attachAndShowImeScreenshotOnTarget")
                    .build();
            final WindowState imeWindow = mImeTarget.getDisplayContent().getImeWindow();
            // Make IME screenshot as trusted overlay
            InputMonitor.setTrustedOverlayInputInfo(surface, t, imeWindow.getDisplayId(),
                    SURFACE_NAME);
            t.setBuffer(surface, buffer);
            t.setColorSpace(activity.getSurfaceControl(), ColorSpace.get(ColorSpace.Named.SRGB));
            t.setLayer(surface, 1);

            final var surfacePosition = new Point(imeWindow.getFrame().left,
                    imeWindow.getFrame().top);
            if (parent != activity.getSurfaceControl()) {
                surfacePosition.offset(-mImeTarget.getFrame().left, -mImeTarget.getFrame().top);
                surfacePosition.offset(mImeTarget.mAttrs.surfaceInsets.left,
                        mImeTarget.mAttrs.surfaceInsets.top);
            }
            t.setPosition(surface, surfacePosition.x, surfacePosition.y);
            mSurfacePosition = surfacePosition;
            ProtoLog.i(WM_DEBUG_IME, "Set IME screenshot surface position: (%d, %d)",
                    surfacePosition.x, surfacePosition.y);
            return surface;
        }

        void removeSurface(@NonNull Transaction t) {
            if (mSurface != null) {
                ProtoLog.i(WM_DEBUG_IME, "remove IME screenshot surface, caller=%s",
                        Debug.getCallers(6));
                t.remove(mSurface);
                mSurface = null;
                mSurfacePosition = null;
            }
            if (DEBUG_IME_VISIBILITY) {
                EventLog.writeEvent(IMF_REMOVE_IME_SCREENSHOT, mImeTarget.toString());
            }
        }

        /**
         * Attaches the screenshot of IME (a screenshot will be taken if there wasn't one) to the
         * IME target task and shows it. The screenshot will be skipped for activities of type home
         * or recents.
         */
        void attachAndShow(@NonNull Transaction t) {
            final DisplayContent dc = mImeTarget.getDisplayContent();
            // Prepare IME screenshot for the target if it allows to attach into.
            final Task task = mImeTarget.getTask();
            // Re-new the IME screenshot when it does not exist or the size changed.
            final boolean renewSurface = mSurface == null
                    || mSurface.getWidth() != dc.getImeWindow().getFrame().width()
                    || mSurface.getHeight() != dc.getImeWindow().getFrame().height();
            // The exclusion of home/recents is an optimization for regular task switch because
            // home/recents won't appear in recents task.
            if (task != null && !task.isActivityTypeHomeOrRecents()) {
                final ScreenCaptureInternal.ScreenshotHardwareBuffer buffer =
                        renewSurface
                                ? dc.mWmService.mTaskSnapshotController
                                        .screenshotImeFromAttachedTask(task)
                                : null;
                if (buffer != null) {
                    // Remove the last surface when the surface needs to renew.
                    removeSurface(t);
                    mSurface = createSurface(buffer, t);
                }
            }
            final boolean isValid = mSurface != null && mSurface.isValid();
            // Showing the IME screenshot if the target has already in app transition stage.
            // Note that if the current IME insets is not showing, no need to show IME screenshot
            // to reflect the true IME insets visibility and the app task layout as possible.
            if (isValid && dc.getInsetsStateController().getImeSourceProvider().isImeShowing()) {
                ProtoLog.i(WM_DEBUG_IME, "show IME screenshot, ime target=%s, callers=%s",
                        mImeTarget, Debug.getCallers(6));
                t.show(mSurface);
                if (DEBUG_IME_VISIBILITY) {
                    EventLog.writeEvent(IMF_SHOW_IME_SCREENSHOT, mImeTarget.toString(),
                            0 /* unused transition flags */, mSurfacePosition.toString());
                }
            } else if (!isValid) {
                removeSurface(t);
            }
        }

        @Override
        public String toString() {
            return "ImeScreenshot{" + Integer.toHexString(System.identityHashCode(this))
                    + " imeTarget: " + mImeTarget
                    + " surface: " + mSurface
                    + " surfacePosition: " + mSurfacePosition
                    + '}';
        }
    }

    private void attachImeScreenshotOnTargetIfNeeded() {
        // No need to attach screenshot if the IME layering target does not exist or screen is off.
        if (!shouldImeAttachedToApp() || !mWmService.mPolicy.isScreenOn()) {
            return;
        }

        // Prepare IME screenshot for the target if it allows to attach into.
        if (mImeWindow != null && mImeWindow.isVisible()) {
            attachImeScreenshotOnTarget(mImeLayeringTarget);
        }
    }

    private void attachImeScreenshotOnTarget(@NonNull WindowState imeTarget) {
        final SurfaceControl.Transaction t = getPendingTransaction();
        // Remove the old IME screenshot first in case the new screenshot happens to
        // override the current one before the transition finish and the surface never be
        // removed on the task.
        removeImeScreenshotImmediately();
        mImeScreenshot = new ImeScreenshot(imeTarget, mWmService.mSurfaceControlFactory.get());
        mImeScreenshot.attachAndShow(t);
    }

    /**
     * Shows the IME screenshot and attaches it to the IME layering target window.
     *
     * Used when the IME target window with IME visible is transitioning to the next target.
     * e.g. App transitioning or swiping this the task of the IME target window to recents app.
     */
    void showImeScreenshot() {
        attachImeScreenshotOnTargetIfNeeded();
    }

    /**
     * Shows the IME screenshot and attach it to the given IME target window.
     */
    @VisibleForTesting
    void showImeScreenshot(@NonNull WindowState imeTarget) {
        attachImeScreenshotOnTarget(imeTarget);
    }

    /**
     * Removes the IME screenshot if the given target matches, or contains the IME screenshot
     * target.
     */
    void removeImeScreenshotByTarget(@NonNull WindowContainer win) {
        if (mImeScreenshot == null) {
            return;
        }
        // The starting window shouldn't be the input target to attach the IME screenshot during
        // transitioning.
        if (win.asWindowState() != null
                && win.asWindowState().mAttrs.type == TYPE_APPLICATION_STARTING) {
            return;
        }

        final WindowState screenshotTarget = mImeScreenshot.getImeTarget();
        final boolean winIsOrContainsScreenshotTarget = (win == screenshotTarget
                || win.getWindow(w -> w == screenshotTarget) != null);
        if (winIsOrContainsScreenshotTarget) {
            removeImeScreenshotImmediately();
        }
    }

    /** Removes the IME screenshot immediately. */
    void removeImeScreenshotImmediately() {
        if (mImeScreenshot != null) {
            mImeScreenshot.removeSurface(getSyncTransaction());
            mImeScreenshot = null;
        }
    }
 // ========== End of ImeScreenshot stuff ==========

    /**
     * Update the IME input target and the IME control target. These are updated together as the
     * IME control target may be computed from the IME input target.
     */
    void updateImeInputAndControlTarget(@Nullable InputTarget target) {
        if (mImeInputTarget != target) {
            ProtoLog.i(WM_DEBUG_IME, "updateImeInputAndControlTarget %s", target);
            setImeInputTarget(target);
            mInsetsStateController.updateAboveInsetsState(mInsetsStateController
                    .getRawInsetsState().isSourceOrDefaultVisible(ID_IME, ime()));
            // Force updating the IME parent when the IME control target has been updated to the
            // remote target but updateImeParent not happen because ImeLayeringTarget and
            // ImeInputTarget are different. Then later updateImeParent would be ignored when there
            // is no new IME control target to change the IME parent.
            final boolean forceUpdateImeParent = mImeControlTarget == mRemoteInsetsControlTarget
                    && (mImeParent != null && mImeParent.getSurfaceControl() != null
                        && !mImeParent.getSurfaceControl().isSameSurface(
                                mImeContainer.getParent().mSurfaceControl));
            updateImeControlTarget(forceUpdateImeParent);

            mInsetsStateController.getImeSourceProvider().onImeInputTargetChanged(target);
        }
    }

    /**
     * Update the IME control target and report the new value. Optionally updates the IME parent if
     * the IME control target changed, or if {@code forceUpdateImeParent} is set.
     *
     * @param forceUpdateImeParent whether to force update the IME parent, regardless of the
     *                             IME control target changing.
     */
    void updateImeControlTarget(boolean forceUpdateImeParent) {
        final InsetsControlTarget prevImeControlTarget = mImeControlTarget;
        mImeControlTarget = computeImeControlTarget();
        ProtoLog.i(WM_DEBUG_IME, "updateImeControlTarget %s", mImeControlTarget);
        mInsetsStateController.onImeControlTargetChanged(mImeControlTarget);
        // Update IME parent when IME insets leash created or the new IME layering target might
        // updated from setImeLayeringTarget, which is the best time that default IME visibility
        // has been settled down after IME control target changed.
        final boolean imeControlChanged = prevImeControlTarget != mImeControlTarget;
        if (imeControlChanged || forceUpdateImeParent) {
            updateImeParent();
        }

        final WindowState win = InsetsControlTarget.asWindowOrNull(mImeControlTarget);
        final IBinder token = win != null ? win.mClient.asBinder() : null;
        // Note: not allowed to call into IMMS with the WM lock held, hence the post.
        mWmService.mH.post(() -> InputMethodManagerInternal.get().reportImeControl(token));

        // It is possible that the IME control target for fallback display is null, so we should
        // recompute it if the current DC uses a fallback display to show IME.
        if (getImePolicy() == DISPLAY_IME_POLICY_FALLBACK_DISPLAY) {
            final DisplayContent fallbackDc = getImeFallbackDisplayContent();
            if (fallbackDc != this) {
                fallbackDc.updateImeControlTarget(false /* forceUpdateImeParent */);
            }
        }
    }

    /**
     * Updates the IME parent. If this value changes, the surface of the {@link #mImeContainer} is
     * reparented to the surface of this newly computed IME parent. Also assigns the relative layer
     * for the IME based on the IME Layering Target.
     *
     * <p>Note that only the <b>surface</b> is reparented, the parent <b>window</b> remains
     * unchanged.
     *
     * @see #mImeParent
     */
    final void updateImeParent() {
        if (mImeContainer.isOrganized()) {
            if (DEBUG_INPUT_METHOD) {
                Slog.i(TAG_WM, "ImeContainer is organized. Skip updateImeParent.");
            }
            // Leave the ImeContainer where the DisplayAreaPolicy placed it.
            // FEATURE_IME is organized by vendor so they are responsible for placing the surface.
            mImeParent = null;
            return;
        }
        final var newParent = computeImeParent();
        final var newParentSurface =
                newParent != null ? newParent.getSurfaceControl() : null;
        final var parentSurface =
                mImeParent != null ? mImeParent.getSurfaceControl() : null;
        ProtoLog.i(WM_DEBUG_IME, "updateImeParent %s", newParent);
        if (newParentSurface != null && newParentSurface != parentSurface) {
            final WindowContainer originalParent = mImeParent;
            mImeParent = newParent;
            final var t = getSyncTransaction();
            t.reparent(mImeContainer.mSurfaceControl, newParentSurface);
            if (DEBUG_IME_VISIBILITY) {
                EventLog.writeEvent(IMF_UPDATE_IME_PARENT, newParentSurface.toString());
            }
            // When surface parent is removed, the relative layer will also be removed. We need to
            // do a force update to make sure there is a layer set for the new parent.
            assignRelativeLayerForIme(t, true /* forceUpdate */);
            scheduleAnimation();

            // Report ImeDrawn to Shell when the visible IME is reparented, allowing Shell to
            // proceed with starting window removal after a task or activity switch.
            if (mImeControlTarget != null && originalParent != newParent
                    && mInsetsStateController.getImeSourceProvider().isImeShowing()) {
                mInsetsStateController.getImeSourceProvider()
                        .reportImeDrawnForOrganizerIfNeeded(mImeControlTarget);
            }
            final int displayId = getDisplayId();
            mWmService.mH.post(
                    () -> InputMethodManagerInternal.get().onImeParentChanged(displayId));
        } else if (mImeControlTarget != null && mImeControlTarget == mImeLayeringTarget) {
            // Even if the IME parent is not changed, the IME layering target belonging to
            // the parent may have changes. Then attempt to reassign if the IME control target is
            // possible to be the relative layer.
            final SurfaceControl lastRelativeLayer = mImeContainer.getLastRelativeLayer();
            if (lastRelativeLayer != mImeLayeringTarget.mSurfaceControl) {
                assignRelativeLayerForIme(getSyncTransaction(), false /* forceUpdate */);
                if (lastRelativeLayer != mImeContainer.getLastRelativeLayer()) {
                    scheduleAnimation();
                }
            }
        }
    }

    /**
     * Computes the new IME control target based on the IME input target and the remote insets
     * control target.
     */
    @VisibleForTesting
    @Nullable
    InsetsControlTarget computeImeControlTarget() {
        if (mImeInputTarget == null) {
            // A special case that if there is no IME input target while the IME is being killed,
            // in case seeing unexpected IME surface visibility change when delivering the IME leash
            // to the remote insets target during the IME restarting, but the focus window is not in
            // multi-windowing mode, return null target until the next input target updated.
            // The control target could be the RemoteInsetsControlTarget if the focussed
            // view is on a virtual display that can not show the IME (and therefore it will
            // be shown on the fallback display which is generally default display)
            if (isUsedAsFallbackDisplayForIme() && mRemoteInsetsControlTarget != null) {
                return mRemoteInsetsControlTarget;
            }
            return null;
        }

        final WindowState imeInputTargetWindow = mImeInputTarget.getWindowState();
        if (!isImeControlledByApp() && mRemoteInsetsControlTarget != null
                || getImeHost(imeInputTargetWindow) == mRemoteInsetsControlTarget) {
            return mRemoteInsetsControlTarget;
        } else {
            return imeInputTargetWindow;
        }
    }

    /**
     * Computes the IME parent based on the current display state. If no suitable parent
     * can be found, returns {@code null}.
     */
    @VisibleForTesting
    @Nullable
    final WindowContainer<?> computeImeParent() {
        if (!canComputeImeParent(mImeWindow, mImeLayeringTarget, mImeInputTarget)) {
            return null;
        }
        // Return the IME Layering Target's Activity if it is covering the entire screen. If this
        // Activity is not covering the entire screen, the IME might extend beyond its bounds.
        if (shouldImeAttachedToApp()) {
            return mImeLayeringTarget.mActivityRecord;
        }
        // Otherwise, fallback to the parent window of the ImeContainer, as placed by the
        // DisplayAreaPolicy.
        return mImeContainer.getParent();
    }

    /**
     * Check whether the IME parent can be computed based on the given state.
     *
     * @param imeWindow         The window of the IME.
     * @param imeLayeringTarget The window the IME is on top of.
     * @param imeInputTarget    The target which receives input from the IME.
     * @return {@code} true if the IME parent can be computed, {@code false} otherwise.
     */
    private static boolean canComputeImeParent(@Nullable WindowState imeWindow,
            @Nullable WindowState imeLayeringTarget, @Nullable InputTarget imeInputTarget) {
        if (android.view.inputmethod.Flags.computeImeParentNullImeWindow() && imeWindow == null) {
            // If we have no IME window, allow reparenting the surface of the ImeContainer to its
            // parent window. Otherwise, it may remain parented to a destroyed surface.
            return true;
        }
        if (imeLayeringTarget == null) {
            return false;
        }
        if (shouldComputeImeParentForEmbeddedActivity(imeLayeringTarget, imeInputTarget)) {
            return true;
        }
        // Ensure changing the IME parent when the layering target that may use IME has
        // became to the input target for preventing IME flickers.
        // Note that:
        // 1) For the imeLayeringTarget that may not use IME but requires IME on top
        // of it (e.g. an overlay window with NOT_FOCUSABLE|ALT_FOCUSABLE_IM flags), we allow
        // it to re-parent the IME on top the display to keep the legacy behavior.
        // 2) Even though the starting window won't use IME, the associated activity
        // behind the starting window may request the input. If so, then we should still hold
        // the IME parent change until the activity started the input.
        boolean imeLayeringTargetMayUseIme =
                WindowManager.LayoutParams.mayUseInputMethod(imeLayeringTarget.mAttrs.flags)
                        || imeLayeringTarget.mAttrs.type == TYPE_APPLICATION_STARTING;
        // Do not change parent if the window hasn't requested IME.
        boolean inputAndLayeringTargetsDisagree = (imeInputTarget == null
                || imeLayeringTarget.mActivityRecord != imeInputTarget.getActivityRecord());
        boolean inputTargetStale = imeLayeringTargetMayUseIme && inputAndLayeringTargetsDisagree;

        return !inputTargetStale;
    }

    /**
     * Called from {@link #computeImeParent()} to check if the IME parent should be updated in
     * ActivityEmbeddings, based on the given IME layering and IME input target.
     *
     * <p>As the IME layering target is calculated according to the window hierarchy by
     * {@link #computeImeLayeringTarget}, the layering target and input target may be different
     * when the window hasn't started input connection, WindowManagerService hasn't yet received
     * the input target which reported from InputMethodManagerService. To make sure the IME
     * surface will be shown on the best fit IME layering target, we basically won't update IME
     * parent until both IME layering and input target are updated, for better IME transition.
     *
     * <p>However, in activity embedding, tapping a window won't update it to the top window so the
     * IME layering target may be higher than input target. Update IME parent in this case.
     *
     * @param imeLayeringTarget The window the IME is on top of.
     * @param imeInputTarget    The target which receives input from the IME.
     *
     * @return {@code true} means the layer of IME layering target is higher than the input target
     * and {@link #computeImeParent()} should keep progressing to update the IME parent on the
     * display in case the IME surface was left behind.
     */
    private static boolean shouldComputeImeParentForEmbeddedActivity(
            @Nullable WindowState imeLayeringTarget, @Nullable InputTarget imeInputTarget) {
        if (imeInputTarget == null || imeLayeringTarget == null) {
            return false;
        }
        final WindowState inputTargetWindow = imeInputTarget.getWindowState();
        if (inputTargetWindow == null || !imeLayeringTarget.isAttached()
                || !inputTargetWindow.isAttached()) {
            return false;
        }

        final ActivityRecord inputTargetRecord = imeInputTarget.getActivityRecord();
        final ActivityRecord layeringTargetRecord = imeLayeringTarget.getActivityRecord();
        if (inputTargetRecord == null || layeringTargetRecord == null
                || inputTargetRecord == layeringTargetRecord
                || (inputTargetRecord.getTask() != layeringTargetRecord.getTask())
                || !inputTargetRecord.isEmbedded() || !layeringTargetRecord.isEmbedded()) {
            // Check whether the input target and layering target are embedded in the same Task.
            return false;
        }
        return imeLayeringTarget.compareTo(inputTargetWindow) > 0;
    }

    void setLayoutNeeded() {
        if (DEBUG_LAYOUT) Slog.w(TAG_WM, "setLayoutNeeded: callers=" + Debug.getCallers(3));
        mLayoutNeeded = true;
    }

    private void clearLayoutNeeded() {
        if (DEBUG_LAYOUT) Slog.w(TAG_WM, "clearLayoutNeeded: callers=" + Debug.getCallers(3));
        mLayoutNeeded = false;
    }

    boolean isLayoutNeeded() {
        return mLayoutNeeded;
    }

    void dumpTokens(PrintWriter pw, boolean dumpAll) {
        if (mTokenMap.isEmpty()) {
            return;
        }
        pw.println("  Display #" + mDisplayId);
        pw.println("    mInTouchMode=" + mInTouchMode);
        final Iterator<WindowToken> it = mTokenMap.values().iterator();
        while (it.hasNext()) {
            final WindowToken token = it.next();
            pw.print("  ");
            pw.print(token);
            if (dumpAll) {
                pw.println(':');
                token.dump(pw, "    ", dumpAll);
            } else {
                pw.println();
            }
        }

        mUnknownAppVisibilityController.dump(pw, "  ");
    }

    void dumpWindowAnimators(PrintWriter pw, String subPrefix) {
        final int[] index = new int[1];
        forAllWindows(w -> {
            final WindowStateAnimator wAnim = w.mWinAnimator;
            pw.println(subPrefix + "Window #" + index[0] + ": " + wAnim);
            index[0] = index[0] + 1;
        }, false /* traverseTopToBottom */);
    }

    /** @return {@code true} if there is window to wait before enabling the screen. */
    boolean shouldWaitForSystemDecorWindowsOnBoot() {
        if (!isDefaultDisplay && !isSystemDecorationsSupported()) {
            // Nothing to wait because the secondary display doesn't support system decorations,
            // there is no wallpaper, keyguard (status bar) or application (home) window to show
            // during booting.
            return false;
        }

        final SparseBooleanArray drawnWindowTypes = new SparseBooleanArray();
        // Presuppose keyguard is drawn because if its window isn't attached, we don't know if it
        // wants to be shown or hidden, then it should not delay enabling the screen.
        drawnWindowTypes.put(TYPE_NOTIFICATION_SHADE, true);

        final WindowState visibleNotDrawnWindow = getWindow(w -> {
            final boolean isVisible = w.isVisible() && !w.mObscured;
            final boolean isDrawn = w.isDrawn();
            if (isVisible && !isDrawn) {
                ProtoLog.d(WM_DEBUG_BOOT,
                        "DisplayContent: boot is waiting for window of type %d to be drawn",
                        w.mAttrs.type);
                return true;
            }
            if (isDrawn) {
                switch (w.mAttrs.type) {
                    case TYPE_BOOT_PROGRESS:
                    case TYPE_BASE_APPLICATION:
                    case TYPE_WALLPAPER:
                        drawnWindowTypes.put(w.mAttrs.type, true);
                        break;
                    case TYPE_NOTIFICATION_SHADE:
                        drawnWindowTypes.put(TYPE_NOTIFICATION_SHADE,
                                mWmService.mPolicy.isKeyguardDrawnLw());
                        break;
                }
            }
            return false;
        });

        if (visibleNotDrawnWindow != null) {
            // Wait for the visible window to be drawn.
            return true;
        }

        // if the wallpaper service is disabled on the device, we're never going to have
        // wallpaper, don't bother waiting for it
        boolean wallpaperEnabled = mWmService.mContext.getResources().getBoolean(
                R.bool.config_enableWallpaperService)
                && mWmService.mContext.getResources().getBoolean(
                R.bool.config_checkWallpaperAtBoot);

        final boolean haveBootMsg = drawnWindowTypes.get(TYPE_BOOT_PROGRESS);
        final boolean haveApp = drawnWindowTypes.get(TYPE_BASE_APPLICATION);
        final boolean haveWallpaper = drawnWindowTypes.get(TYPE_WALLPAPER);
        final boolean haveKeyguard = drawnWindowTypes.get(TYPE_NOTIFICATION_SHADE);

        ProtoLog.i(WM_DEBUG_SCREEN_ON,
                "******** booted=%b msg=%b haveBoot=%b haveApp=%b haveWall=%b "
                        + "wallEnabled=%b haveKeyguard=%b",
                mWmService.mSystemBooted, mWmService.mShowingBootMessages, haveBootMsg,
                haveApp, haveWallpaper, wallpaperEnabled, haveKeyguard);

        // If we are turning on the screen to show the boot message, don't do it until the boot
        // message is actually displayed.
        if (!mWmService.mSystemBooted && !haveBootMsg) {
            return true;
        }

        // If we are turning on the screen after the boot is completed normally, don't do so until
        // we have the application and wallpaper.
        if (mWmService.mSystemBooted) {
            if (!haveApp && !haveKeyguard) {
                return true;
            }

            if (wallpaperEnabled && !haveWallpaper) {
                return true;
            }

            if (!mWmService.mThemeReady) {
                return true;
            }
        }

        return false;
    }

    void updateWindowsForAnimator() {
        forAllWindows(mUpdateWindowsForAnimator, true /* traverseTopToBottom */);
        if (mAsyncRotationController != null) {
            mAsyncRotationController.updateTargetWindows();
        }
    }

    boolean isInputMethodClientFocus(int uid, int pid) {
        final WindowState imeLayeringTarget = computeImeLayeringTarget(false /* update */);
        if (imeLayeringTarget == null) {
            return false;
        }

        if (DEBUG_INPUT_METHOD) {
            Slog.i(TAG_WM, "Desired IME layering target: " + imeLayeringTarget);
            Slog.i(TAG_WM, "Current focus: " + mCurrentFocus + " displayId=" + mDisplayId);
        }

        if (DEBUG_INPUT_METHOD) {
            Slog.i(TAG_WM, "IME layering target uid/pid: " + imeLayeringTarget.mSession.mUid
                    + "/" + imeLayeringTarget.mSession.mPid);
            Slog.i(TAG_WM, "Requesting client uid/pid: " + uid + "/" + pid);
        }

        return imeLayeringTarget.mSession.mUid == uid && imeLayeringTarget.mSession.mPid == pid;
    }

    // TODO: Super unexpected long method that should be broken down...
    void applySurfaceChangesTransaction() {
        final WindowSurfacePlacer surfacePlacer = mWmService.mWindowPlacerLocked;

        beginHoldScreenUpdate();

        mTmpUpdateAllDrawn.clear();

        if (DEBUG_LAYOUT_REPEATS) surfacePlacer.debugLayoutRepeats("On entry to LockedInner",
                pendingLayoutChanges);

        if ((pendingLayoutChanges & FINISH_LAYOUT_REDO_WALLPAPER) != 0) {
            mWallpaperController.adjustWallpaperWindows();
        }

        if ((pendingLayoutChanges & FINISH_LAYOUT_REDO_LAYOUT) != 0) {
            setLayoutNeeded();
        }

        if (android.view.inputmethod.Flags.setServerVisibilityOnprelayout()) {
            mInsetsStateController.onPreLayout();
        }

        // Perform a layout, if needed.
        performLayout(true /* initial */, false /* updateInputWindows */);
        pendingLayoutChanges = 0;

        Trace.traceBegin(TRACE_TAG_WINDOW_MANAGER, "applyPostLayoutPolicy");
        try {
            mDisplayPolicy.beginPostLayoutPolicyLw();
            forAllWindows(mApplyPostLayoutPolicy, true /* traverseTopToBottom */);
            mDisplayPolicy.finishPostLayoutPolicyLw();
        } finally {
            Trace.traceEnd(TRACE_TAG_WINDOW_MANAGER);
        }
        mInsetsStateController.onPostLayout();

        mTmpApplySurfaceChangesTransactionState.reset();

        Trace.traceBegin(TRACE_TAG_WINDOW_MANAGER, "applyWindowSurfaceChanges");
        try {
            forAllWindows(mApplySurfaceChangesTransaction, true /* traverseTopToBottom */);
        } finally {
            Trace.traceEnd(TRACE_TAG_WINDOW_MANAGER);
        }

        mLastHasContent = mTmpApplySurfaceChangesTransactionState.displayHasContent;
        if (!inTransition()) {
            mWmService.mDisplayManagerInternal.setDisplayProperties(mDisplayId,
                    mLastHasContent,
                    mTmpApplySurfaceChangesTransactionState.preferredRefreshRate,
                    mTmpApplySurfaceChangesTransactionState.preferredModeId,
                    mTmpApplySurfaceChangesTransactionState.preferredMinRefreshRate,
                    mTmpApplySurfaceChangesTransactionState.preferredMaxRefreshRate,
                    mTmpApplySurfaceChangesTransactionState.preferMinimalPostProcessing,
                    mTmpApplySurfaceChangesTransactionState.disableHdrConversion,
                    true /* inTraversal, must call performTraversalInTrans... below */);
        }
        // If the display now has content, or no longer has content, update recording.
        updateRecording();

        final boolean wallpaperVisible = mWallpaperController.isWallpaperVisible();
        if (wallpaperVisible != mLastWallpaperVisible) {
            mLastWallpaperVisible = wallpaperVisible;
            mWmService.mWallpaperVisibilityListeners.notifyWallpaperVisibilityChanged(this);
        }

        while (!mTmpUpdateAllDrawn.isEmpty()) {
            final ActivityRecord activity = mTmpUpdateAllDrawn.removeLast();
            // See if any windows have been drawn, so they (and others associated with them)
            // can now be shown.
            activity.updateAllDrawn();
        }

        finishHoldScreenUpdate();
    }

    private void getBounds(Rect out, @Rotation int rotation) {
        getBounds(out);

        // Rotate the Rect if needed.
        final int currentRotation = mDisplayInfo.rotation;
        final int rotationDelta = deltaRotation(currentRotation, rotation);
        if (rotationDelta == ROTATION_90 || rotationDelta == ROTATION_270) {
            out.set(0, 0, out.height(), out.width());
        }
    }

    /** @return the orientation of the display when it's rotation is ROTATION_0. */
    int getNaturalOrientation() {
        return mBaseDisplayWidth <= mBaseDisplayHeight
                ? ORIENTATION_PORTRAIT : ORIENTATION_LANDSCAPE;
    }

    void performLayout(boolean initial, boolean updateInputWindows) {
        Trace.traceBegin(TRACE_TAG_WINDOW_MANAGER, "performLayout");
        try {
            performLayoutNoTrace(initial, updateInputWindows);
        } finally {
            Trace.traceEnd(TRACE_TAG_WINDOW_MANAGER);
        }
    }

    private void performLayoutNoTrace(boolean initial, boolean updateInputWindows) {
        if (!isLayoutNeeded()) {
            return;
        }
        clearLayoutNeeded();

        if (DEBUG_LAYOUT) {
            Slog.v(TAG, "-------------------------------------");
            Slog.v(TAG, "performLayout: dw=" + mDisplayInfo.logicalWidth
                    + " dh=" + mDisplayInfo.logicalHeight);
        }

        int seq = mLayoutSeq + 1;
        if (seq < 0) seq = 0;
        mLayoutSeq = seq;

        mTmpInitial = initial;


        // First perform layout of any root windows (not attached to another window).
        forAllWindows(mPerformLayout, true /* traverseTopToBottom */);

        // Now perform layout of attached windows, which usually depend on the position of the
        // window they are attached to. XXX does not deal with windows that are attached to windows
        // that are themselves attached.
        forAllWindows(mPerformLayoutAttached, true /* traverseTopToBottom */);

        // Window frames may have changed. Tell the input dispatcher about it.
        mInputMonitor.setUpdateInputWindowsNeededLw();
        if (updateInputWindows) {
            mInputMonitor.updateInputWindowsLw(false /*force*/);
        }
    }

    /**
     * Creates a {@link LayerCaptureArgs} object with windowing layer as screenshot root.
     *
     * @param predicate An optional filter function to determine which windows are captured. If
     * null, all windows are included.
     *
     * @return A {@code LayerCaptureArgs} object representing the entire surface area of the
     * windowing layer.
     */
    LayerCaptureArgs getWindowingLayerCaptureArgs(
            @Nullable ToBooleanFunction<WindowState> predicate) {
        if (!mWmService.mPolicy.isScreenOn(mDisplayId)) {
            if (DEBUG_SCREENSHOT) {
                Slog.i(TAG_WM, "Attempted to take screenshot while display " + mDisplayId
                        + " was off.");
            }
            return null;
        }

        getBounds(mTmpRect);
        mTmpRect.offsetTo(0, 0);

        // Using windowing layer as screenshot root causes windows of TYPE_SECURE_SYSTEM_OVERLAY or
        // higher to be excluded from the screenshot. If TYPE_SECURE_SYSTEM_OVERLAY (and higher)
        // windows need to be included in a screenshot, please consider using getSurfaceControl().
        LayerCaptureArgs.Builder builder = new LayerCaptureArgs.Builder(getWindowingLayer())
                .setSourceCrop(mTmpRect);

        if (predicate != null) {
            ArrayList<SurfaceControl> excludeLayers = new ArrayList<>();
            forAllWindows(
                    window -> {
                        if (!predicate.apply(window)) {
                            excludeLayers.add(window.mSurfaceControl);
                        }
                    }, true);
            if (!excludeLayers.isEmpty()) {
                builder.setExcludeLayers(excludeLayers.toArray(new SurfaceControl[0]));
            }
        }
        return builder.build();
    }

    @Override
    void onDescendantOverrideConfigurationChanged() {
        setLayoutNeeded();
        mWmService.requestTraversal();
    }

    @Override
    boolean okToDisplay() {
        if (mDisplayId == DEFAULT_DISPLAY) {
            return mWmService.mDisplayEnabled && mWmService.mPolicy.isScreenOn();
        }
        return mDisplayInfo.state == Display.STATE_ON;
    }

    @Override
    boolean okToAnimate() {
        return okToDisplay()
                && (mDisplayId != DEFAULT_DISPLAY
                        || mWmService.mPolicy.okToAnimate(false /* ignoreScreenOn */))
                && mDisplayPolicy.isScreenOnFully();
    }

    private static final class ApplySurfaceChangesTransactionState {
        public boolean displayHasContent;
        public boolean obscured;
        public boolean syswin;
        public boolean preferMinimalPostProcessing;
        public float preferredRefreshRate;
        public int preferredModeId;
        public float preferredMinRefreshRate;
        public float preferredMaxRefreshRate;
        public boolean disableHdrConversion;

        void reset() {
            displayHasContent = false;
            obscured = false;
            syswin = false;
            preferMinimalPostProcessing = false;
            preferredRefreshRate = 0;
            preferredModeId = 0;
            preferredMinRefreshRate = 0;
            preferredMaxRefreshRate = 0;
            disableHdrConversion = false;
        }
    }

    @Override
    SurfaceControl.Builder makeChildSurface(WindowContainer child) {
        final SurfaceControl.Builder b = mWmService.makeSurfaceBuilder().setContainerLayer();
        if (child == null) {
            return b;
        }

        return b.setName(child.getName())
                .setParent(mSurfaceControl);
    }

    /**
     * The makeSurface variants are for use by the window-container
     * hierarchy. makeOverlay here is a function for various non windowing
     * overlays like the ScreenRotation screenshot, the Strict Mode Flash
     * and other potpourii.
     */
    SurfaceControl.Builder makeOverlay() {
        return mWmService.makeSurfaceBuilder().setParent(getOverlayLayer());
    }

    @Override
    public SurfaceControl.Builder makeAnimationLeash() {
        return mWmService.makeSurfaceBuilder().setParent(mSurfaceControl)
                .setContainerLayer();
    }

    /**
     * Reparents the given surface to {@link #mOverlayLayer} SurfaceControl.
     */
    void reparentToOverlay(Transaction transaction, SurfaceControl surface) {
        transaction.reparent(surface, getOverlayLayer());
    }

    void applyMagnificationSpec(MagnificationSpec spec) {
        if (spec.scale != 1.0) {
            mMagnificationSpec = spec;
        } else {
            mMagnificationSpec = null;
        }
        // Re-parent IME's SurfaceControl when MagnificationSpec changed.
        updateImeParent();

        if (spec.scale != 1.0) {
            applyMagnificationSpec(getPendingTransaction(), spec);
        } else {
            clearMagnificationSpec(getPendingTransaction());
        }
        getPendingTransaction().apply();
    }

    void reapplyMagnificationSpec() {
        reapplyMagnificationSpec(getPendingTransaction());
    }

    void reapplyMagnificationSpec(Transaction t) {
        if (mMagnificationSpec != null) {
            applyMagnificationSpec(t, mMagnificationSpec);
        }
    }

    @Override
    void onParentChanged(ConfigurationContainer newParent, ConfigurationContainer oldParent) {
        // Since we are the top of the SurfaceControl hierarchy here
        // we create the root surfaces explicitly rather than chaining
        // up as the default implementation in onParentChanged does. So we
        // explicitly do NOT call super here.

        if (!isReady()) {
            // TODO(b/62541591): evaluate whether this is the best spot to declare the
            // {@link DisplayContent} ready for use.
            mDisplayReady = true;

            if (mWmService.mDisplayManagerInternal != null) {
                setDisplayInfoOverride();
                configureDisplayPolicy();
            }

            if (!isDefaultDisplay) {
                // Non-default display is default sleeping because it can be empty.
                mSleeping = true;
                mDisplayRotation.updateRotationUnchecked(true);
            }

            reconfigureDisplayLocked();
            onRequestedOverrideConfigurationChanged(getRequestedOverrideConfiguration());
            mWmService.mDisplayNotificationController.dispatchDisplayAdded(this);
            mWmService.mDisplayNotificationController
                    .dispatchDisplayAnimationsDisabledChanged(mDisplayId, mAnimationsDisabled);
            // Attach the SystemUiContext to this DisplayContent to get latest configuration.
            // Note that the SystemUiContext will be removed automatically if this DisplayContent
            // is detached.
            registerSystemUiContext();
        }
    }

    private void registerSystemUiContext() {
        final Context systemUiContext = getDisplayUiContext();
        final WindowProcessController wpc = mAtmService.getProcessController(
                systemUiContext.getIApplicationThread());
        mWmService.mWindowContextListenerController.registerWindowContainerListener(
                wpc, systemUiContext.getWindowContextToken(), this,
                INVALID_WINDOW_TYPE, true /* callerCanManageAppTokens */, null /* options */);
        systemUiContext.registerComponentCallbacks(mSysUiContextConfigCallback);
    }

    @Override
    void assignChildLayers(SurfaceControl.Transaction t) {
        assignRelativeLayerForIme(t, false /* forceUpdate */);
        super.assignChildLayers(t);
    }

    /**
     * Assigns the {@link #mImeContainer}'s surface to be relatively layered to either the
     * {@link #mImeLayeringTarget} or the {@link #mImeParent}, based on the current state.
     *
     * @param t           the transaction used for assigning the relative layer.
     * @param forceUpdate whether to update the relative layer even if it did not change.
     */
    private void assignRelativeLayerForIme(SurfaceControl.Transaction t, boolean forceUpdate) {
        if (mImeContainer.isOrganized()) {
            if (DEBUG_INPUT_METHOD) {
                Slog.i(TAG_WM, "ImeContainer is organized. Skip assignRelativeLayerForIme.");
            }
            // Leave the ImeContainer where the DisplayAreaPolicy placed it.
            // When using FEATURE_IME, Organizer assumes the responsibility for placing the surface.
            return;
        }
        if (mTransitionController.mBuildingFinishLayers) {
            // IME layer can be updated during transition, e.g. an activity can request to show
            // IME when it is opening. So it doesn't need to enforce the end state with finish
            // transaction of transition. This also avoids replacing new state with old state due
            // to transaction order issues (e.g. finish transaction contains old state).
            return;
        }

        mImeContainer.setNeedsLayer();
        final WindowState imeLayeringTarget = mImeLayeringTarget;
        // In the case where we have an IME layering target that is not in split-screen mode IME
        // assignment is easy. We just need the IME to go directly above the target. This way
        // children of the target will naturally go above the IME and everyone is happy.
        //
        // In the case of split-screen windowing mode, we need to elevate the IME above the
        // docked divider while keeping the app itself below the docked divider, so instead
        // we will put the docked divider below the IME.
        // @see #assignRelativeLayerForImeLayeringTargetChild
        //
        // In the case where we have no IME layering target we let its window parent to place it.
        //
        // Keep IME window in surface parent as long as app's starting window
        // exists so it gets layered above the starting window.
        if (imeLayeringTarget != null && !(imeLayeringTarget.mActivityRecord != null
                && imeLayeringTarget.mActivityRecord.hasStartingWindow())) {
            final WindowToken imeControlTargetToken =
                    mImeControlTarget != null && mImeControlTarget.getWindow() != null
                            ? mImeControlTarget.getWindow().mToken : null;
            final boolean canImeTargetSetRelativeLayer =
                    imeLayeringTarget.getSurfaceControl() != null
                            && imeLayeringTarget.mToken == imeControlTargetToken
                            && !imeLayeringTarget.inMultiWindowMode();
            if (canImeTargetSetRelativeLayer) {
                ProtoLog.i(WM_DEBUG_IME, "assignRelativeLayerForIme to IME layering target %s",
                        imeLayeringTarget);
                mImeContainer.assignRelativeLayer(t, imeLayeringTarget.getSurfaceControl(),
                        // TODO: We need to use an extra level on the app surface to ensure
                        // this is always above SurfaceView but always below attached window.
                        1, forceUpdate);
                return;
            }
        }
        final var parentSurface = mImeParent != null ? mImeParent.getSurfaceControl() : null;
        if (parentSurface != null) {
            // The IME parent may not be its window parent's surface (@see #computeImeParent), so
            // set relative layer here instead of letting the window parent to assign layer.
            ProtoLog.i(WM_DEBUG_IME, "assignRelativeLayerForIme to IME parent %s", parentSurface);
            mImeContainer.assignRelativeLayer(t, parentSurface, 1, forceUpdate);
        }
    }

    /**
     * Here we satisfy an unfortunate special case of the IME in split-screen mode. Imagine
     * that the IME layering target is one of the docked applications. We'd like the docked divider
     * to be above both of the applications, and we'd like the IME to be above the docked divider.
     * However we need child windows of the applications to be above the IME (Text drag handles).
     * This is a non-strictly hierarchical layering and we need to break out of the Z ordering
     * somehow. We do this by relatively ordering children of the target to the IME in cooperation
     * with {@link WindowState#assignLayer}
     */
    void assignRelativeLayerForImeLayeringTargetChild(SurfaceControl.Transaction t,
            @NonNull WindowContainer child) {
        final var imeWindowToken = mImeContainer.getImeWindowToken();
        final int imeZOrder = imeWindowToken != null ? imeWindowToken.getLastLayer() : 0;
        child.assignRelativeLayer(t, mImeContainer.getSurfaceControl(), imeZOrder + 1);
    }

    @Override
    void prepareSurfaces() {
        Trace.traceBegin(TRACE_TAG_WINDOW_MANAGER, "prepareSurfaces");
        try {
            super.prepareSurfaces();
        } finally {
            Trace.traceEnd(TRACE_TAG_WINDOW_MANAGER);
        }
    }

    InputMonitor getInputMonitor() {
        return mInputMonitor;
    }

    /**
     * @return Cached value whether we told display manager that we have content.
     */
    boolean getLastHasContent() {
        return mLastHasContent;
    }

    @VisibleForTesting
    void setLastHasContent() {
        mLastHasContent = true;
    }

    void registerPointerEventListener(@NonNull PointerEventListener listener) {
        mPointerEventDispatcher.registerInputEventListener(listener);
    }

    void unregisterPointerEventListener(@NonNull PointerEventListener listener) {
        mPointerEventDispatcher.unregisterInputEventListener(listener);
    }

    /**
     * Helper that both requests a transition (using the new transition system) and prepares
     * the legacy transition system. Use this when both systems have the same start-point.
     *
     * @see TransitionController#requestTransitionIfNeeded(int, int, WindowContainer,
     *      WindowContainer)
     */
    void requestTransitionAndLegacyPrepare(@WindowManager.TransitionType int transit,
            @WindowManager.TransitionFlags int flags, @Nullable WindowContainer trigger,
            @NonNull ActionChain chain) {
        mTransitionController.requestTransitionIfNeeded(transit, flags, trigger, this, chain);
    }

    void executeAppTransition() {
        mTransitionController.setReady(this);
    }

    /** Check if pending app transition is for activity / task launch. */
    boolean isNextTransitionForward() {
        // TODO(b/191375840): decouple "forwardness" from transition system.
        final @WindowManager.TransitionType int type =
                mTransitionController.getCollectingTransitionType();
        return type == TRANSIT_OPEN || type == TRANSIT_TO_FRONT;
    }

    private boolean shouldNeverShowSystemDecorations() {
        if (mDisplayId == mWmService.mVr2dDisplayId) {
            // VR virtual display will be used to run and render 2D app within a VR experience.
            return true;
        }
        if (!isTrusted()) {
            // Do not show system decorations on untrusted virtual display.
            return true;
        }
        return false;
    }

    /**
     * @see Display#FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS
     */
    boolean isSystemDecorationsSupported() {
        if (shouldNeverShowSystemDecorations()) {
            return false;
        }
        if (mWmService.mDisplayWindowSettings.shouldShowSystemDecorsLocked(this)
                || (mDisplay.getFlags() & FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS) != 0) {
            // This display is configured to show system decorations.
            return true;
        }
        if (!DesktopExperienceFlags.ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT.isTrue()
                && isPublicSecondaryDisplayWithDesktopModeForceEnabled()) {
            // System decorations should not be forced on a rear display due to security
            // policies.
            return (mDisplay.getFlags() & Display.FLAG_REAR) == 0;
        }
        return false;
    }

    /**
     * This is the development option to force enable desktop mode on all secondary public displays.
     * When this is enabled, it also force enable system decorations on those displays.
     *
     * If we need a per-display config to enable desktop mode for production, that config should
     * also check {@link #isSystemDecorationsSupported()} to avoid breaking any security policy.
     */
    boolean isPublicSecondaryDisplayWithDesktopModeForceEnabled() {
        if (DesktopExperienceFlags.ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT.isTrue()) {
            return false;
        }
        if (!mWmService.mForceDesktopModeOnExternalDisplays || isDefaultDisplay || isPrivate()) {
            return false;
        }
        if (!isWindowingModeSupported(WINDOWING_MODE_FREEFORM)) {
            return false;
        }
        // Virtual displays need to explicitly opt in via the system decorations.
        if (mDisplay.getType() == Display.TYPE_VIRTUAL
                && !mWmService.mDisplayWindowSettings.shouldShowSystemDecorsLocked(this)
                && (mDisplay.getFlags() & FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS) == 0) {
            return false;
        }
        return true;
    }

    public boolean isEligibleForDesktopMode() {
        if (!isSystemDecorationsSupported()) {
            return false;
        }
        if (!isWindowingModeSupported(WINDOWING_MODE_FREEFORM)) {
            return false;
        }
        return isDefaultDisplay || allowContentModeSwitch();
    }

    /**
     * Returns whether the {@code windowingMode} is supported on this display.
     * @param windowingMode The windowing mode to check for.
     * @return Whether this windowing mode is supported.
     */
    boolean isWindowingModeSupported(@WindowConfiguration.WindowingMode int windowingMode) {
        if (mDwpcHelper != null && !mDwpcHelper.isWindowingModeSupported(windowingMode)) {
            return false;
        }
        return switch (windowingMode) {
            case WINDOWING_MODE_FREEFORM -> mAtmService.mSupportsFreeformWindowManagement;
            case WINDOWING_MODE_PINNED -> mAtmService.mSupportsPictureInPicture;
            case WINDOWING_MODE_MULTI_WINDOW -> mAtmService.mSupportsMultiWindow;
            default -> true;
        };
    }

    /**
     * Checks if this display is configured and allowed to show home activity and wallpaper.
     *
     * <p>This is implied for displays that have {@link Display#FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS}
     * and can also be set via {@link VirtualDisplayConfig.Builder#setHomeSupported}.</p>
     */
    boolean isHomeSupported() {
        return (mWmService.mDisplayWindowSettings.isHomeSupportedLocked(this) && isTrusted())
                || isSystemDecorationsSupported();
    }

    /**
     * Checks if this display is allowed to ignore fixed orientation, aspect ratio,
     * and resizability of apps.
     *
     * <p>This can be set via
     * {@link VirtualDisplayConfig.Builder#setIgnoreActivitySizeRestrictions}.</p>
     */
    boolean isDisplayIgnoreActivitySizeRestrictions() {
        return mIgnoreActivitySizeRestrictions;
    }

    /**
     * The direct child layer of the display to put all non-overlay windows. This is also used for
     * screen rotation animation so that there is a parent layer to put the animation leash.
     */
    SurfaceControl getWindowingLayer() {
        return mDisplayAreaPolicy.getWindowingArea().mSurfaceControl;
    }

    SurfaceControl getOverlayLayer() {
        return mOverlayLayer;
    }

    SurfaceControl getPointerOverlayLayer() {
        return mPointerOverlayLayer;
    }

    SurfaceControl getInputOverlayLayer() {
        return mInputOverlayLayer;
    }

    SurfaceControl getA11yOverlayLayer() {
        return mA11yOverlayLayer;
    }

    /**
     * Updates the display's system gesture exclusion.
     *
     * @return true, if the exclusion changed.
     */
    boolean updateSystemGestureExclusion() {
        if (mSystemGestureExclusionListeners.getRegisteredCallbackCount() == 0) {
            // No one's interested anyways.
            return false;
        }

        final Region systemGestureExclusion = Region.obtain();
        mSystemGestureExclusionWasRestricted = calculateSystemGestureExclusion(
                systemGestureExclusion, mSystemGestureExclusionUnrestricted);
        try {
            if (mSystemGestureExclusion.equals(systemGestureExclusion)) {
                return false;
            }
            mSystemGestureExclusion.set(systemGestureExclusion);
            final Region unrestrictedOrNull = mSystemGestureExclusionWasRestricted
                    ? mSystemGestureExclusionUnrestricted : null;
            for (int i = mSystemGestureExclusionListeners.beginBroadcast() - 1; i >= 0; --i) {
                try {
                    mSystemGestureExclusionListeners.getBroadcastItem(i)
                            .onSystemGestureExclusionChanged(mDisplayId, systemGestureExclusion,
                                    unrestrictedOrNull);
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to notify SystemGestureExclusionListener", e);
                }
            }
            mSystemGestureExclusionListeners.finishBroadcast();
            return true;
        } finally {
            systemGestureExclusion.recycle();
        }
    }

    /**
     * Calculates the system gesture exclusion.
     *
     * @param outExclusion will be set to the gesture exclusion region
     * @param outExclusionUnrestricted will be set to the gesture exclusion region without
     *                                 any restrictions applied.
     * @return whether any restrictions were applied, i.e. outExclusion and outExclusionUnrestricted
     *         differ.
     */
    @VisibleForTesting
    boolean calculateSystemGestureExclusion(Region outExclusion, @Nullable
            Region outExclusionUnrestricted) {
        outExclusion.setEmpty();
        if (outExclusionUnrestricted != null) {
            outExclusionUnrestricted.setEmpty();
        }
        final Region unhandled = Region.obtain();
        unhandled.set(0, 0, mDisplayFrames.mWidth, mDisplayFrames.mHeight);

        final InsetsState state = mInsetsStateController.getRawInsetsState();
        final Rect df = state.getDisplayFrame();
        final Insets gestureInsets = state.calculateInsets(df, df, systemGestures(),
                false /* ignoreVisibility */);
        mSystemGestureFrameLeft.set(df.left, df.top, df.left + gestureInsets.left, df.bottom);
        mSystemGestureFrameRight.set(df.right - gestureInsets.right, df.top, df.right, df.bottom);

        final Region touchableRegion = Region.obtain();
        final Region local = Region.obtain();
        final int[] remainingLeftRight =
                {mSystemGestureExclusionLimit, mSystemGestureExclusionLimit};

        // Traverse all windows top down to assemble the gesture exclusion rects.
        // For each window, we only take the rects that fall within its touchable region.
        forAllWindows(w -> {
            if (!w.canReceiveTouchInput() || !w.isVisible()
                    || (w.mAttrs.flags & FLAG_NOT_TOUCHABLE) != 0
                    || unhandled.isEmpty()) {
                return;
            }

            // Get the touchable region of the window, and intersect with where the screen is still
            // touchable, i.e. touchable regions on top are not covering it yet.
            w.getEffectiveTouchableRegion(touchableRegion);
            touchableRegion.op(unhandled, Op.INTERSECT);

            if (w.isImplicitlyExcludingAllSystemGestures()) {
                local.set(touchableRegion);
            } else {
                rectListToRegion(w.getSystemGestureExclusion(), local);

                // Transform to display coordinates
                local.scale(w.mGlobalScale);
                final Rect frame = w.getWindowFrames().mFrame;
                local.translate(frame.left, frame.top);

                // A window can only exclude system gestures where it is actually touchable
                local.op(touchableRegion, Op.INTERSECT);
            }

            // Apply restriction if necessary.
            if (needsGestureExclusionRestrictions(w, false /* ignoreRequest */)) {

                // Processes the region along the left edge.
                remainingLeftRight[0] = addToGlobalAndConsumeLimit(local, outExclusion,
                        mSystemGestureFrameLeft, remainingLeftRight[0], w, EXCLUSION_LEFT);

                // Processes the region along the right edge.
                remainingLeftRight[1] = addToGlobalAndConsumeLimit(local, outExclusion,
                        mSystemGestureFrameRight, remainingLeftRight[1], w, EXCLUSION_RIGHT);

                // Adds the middle (unrestricted area)
                final Region middle = Region.obtain(local);
                middle.op(mSystemGestureFrameLeft, Op.DIFFERENCE);
                middle.op(mSystemGestureFrameRight, Op.DIFFERENCE);
                outExclusion.op(middle, Op.UNION);
                middle.recycle();
            } else {
                boolean loggable = needsGestureExclusionRestrictions(w, true /* ignoreRequest */);
                if (loggable) {
                    addToGlobalAndConsumeLimit(local, outExclusion, mSystemGestureFrameLeft,
                            Integer.MAX_VALUE, w, EXCLUSION_LEFT);
                    addToGlobalAndConsumeLimit(local, outExclusion, mSystemGestureFrameRight,
                            Integer.MAX_VALUE, w, EXCLUSION_RIGHT);
                }
                outExclusion.op(local, Op.UNION);
            }
            if (outExclusionUnrestricted != null) {
                outExclusionUnrestricted.op(local, Op.UNION);
            }
            unhandled.op(touchableRegion, Op.DIFFERENCE);
        }, true /* topToBottom */);
        local.recycle();
        touchableRegion.recycle();
        unhandled.recycle();
        return remainingLeftRight[0] < mSystemGestureExclusionLimit
                || remainingLeftRight[1] < mSystemGestureExclusionLimit;
    }

    /**
     * Returns whether gesture exclusion area should be restricted from the window depending on the
     * window/activity types and the requested navigation bar visibility and the behavior.
     *
     * @param win The target window.
     * @param ignoreRequest If this is {@code true}, only the window/activity types are considered.
     * @return {@code true} if the gesture exclusion restrictions are needed.
     */
    private static boolean needsGestureExclusionRestrictions(WindowState win,
            boolean ignoreRequest) {
        final int type = win.mAttrs.type;
        final int privateFlags = win.mAttrs.privateFlags;
        final boolean stickyHideNav =
                !win.isRequestedVisible(navigationBars())
                        && win.mAttrs.insetsFlags.behavior == BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE;
        return (!stickyHideNav || ignoreRequest) && type != TYPE_INPUT_METHOD
                && type != TYPE_NOTIFICATION_SHADE && win.getActivityType() != ACTIVITY_TYPE_HOME
                && (privateFlags & PRIVATE_FLAG_UNRESTRICTED_GESTURE_EXCLUSION) == 0;
    }

    /**
     * @return Whether gesture exclusion area should be logged for the given window
     */
    static boolean logsGestureExclusionRestrictions(WindowState win) {
        if (win.mWmService.mConstants.mSystemGestureExclusionLogDebounceTimeoutMillis <= 0) {
            return false;
        }
        final WindowManager.LayoutParams attrs = win.mAttrs;
        final int type = attrs.type;
        return type != TYPE_WALLPAPER
                && type != TYPE_APPLICATION_STARTING
                && type != TYPE_NAVIGATION_BAR
                && (attrs.flags & FLAG_NOT_TOUCHABLE) == 0
                && needsGestureExclusionRestrictions(win, true /* ignoreRequest */)
                && win.getDisplayContent().mDisplayPolicy.hasSideGestures();
    }

    /**
     * Adds a local gesture exclusion area to the global area while applying a limit per edge.
     *
     * @param local The gesture exclusion area to add.
     * @param global The destination.
     * @param edge Only processes the part in that region.
     * @param limit How much limit in pixels we have.
     * @param win The WindowState that is being processed
     * @param side The side that is being processed, either {@link WindowState#EXCLUSION_LEFT} or
     *             {@link WindowState#EXCLUSION_RIGHT}
     * @return How much of the limit is remaining.
     */
    private static int addToGlobalAndConsumeLimit(Region local, Region global, Rect edge,
            int limit, WindowState win, int side) {
        final Region r = Region.obtain(local);
        r.op(edge, Op.INTERSECT);

        final int[] remaining = {limit};
        final int[] requestedExclusion = {0};
        forEachRectReverse(r, rect -> {
            if (remaining[0] <= 0) {
                return;
            }
            final int height = rect.height();
            requestedExclusion[0] += height;
            if (height > remaining[0]) {
                rect.top = rect.bottom - remaining[0];
            }
            remaining[0] -= height;
            global.op(rect, Op.UNION);
        });

        final int grantedExclusion = limit - remaining[0];
        win.setLastExclusionHeights(side, requestedExclusion[0], grantedExclusion);

        r.recycle();
        return remaining[0];
    }

    void registerSystemGestureExclusionListener(ISystemGestureExclusionListener listener) {
        mSystemGestureExclusionListeners.register(listener);
        final boolean changed;
        if (mSystemGestureExclusionListeners.getRegisteredCallbackCount() == 1) {
            changed = updateSystemGestureExclusion();
        } else {
            changed = false;
        }

        if (!changed) {
            final Region unrestrictedOrNull = mSystemGestureExclusionWasRestricted
                    ? mSystemGestureExclusionUnrestricted : null;
            // If updateSystemGestureExclusion changed the exclusion, it will already have
            // notified the listener. Otherwise, we'll do it here.
            try {
                listener.onSystemGestureExclusionChanged(mDisplayId, mSystemGestureExclusion,
                        unrestrictedOrNull);
            } catch (RemoteException e) {
                Slog.e(TAG, "Failed to notify SystemGestureExclusionListener during register", e);
            }
        }
    }

    void unregisterSystemGestureExclusionListener(ISystemGestureExclusionListener listener) {
        mSystemGestureExclusionListeners.unregister(listener);
    }

    void registerDecorViewGestureListener(IDecorViewGestureListener listener) {
        mDecorViewGestureListener.register(listener);
    }

    void unregisterDecorViewGestureListener(IDecorViewGestureListener listener) {
        mDecorViewGestureListener.unregister(listener);
    }

    void updateDecorViewGestureIntercepted(IBinder token, boolean intercepted) {
        for (int i = mDecorViewGestureListener.beginBroadcast() - 1; i >= 0; --i) {
            try {
                mDecorViewGestureListener
                        .getBroadcastItem(i)
                        .onInterceptionChanged(token, intercepted);
            } catch (RemoteException e) {
                Slog.e(TAG, "Failed to notify DecorViewGestureListener", e);
            }
        }
        mDecorViewGestureListener.finishBroadcast();
    }

    void updateKeepClearAreas() {
        final Set<Rect> restrictedKeepClearAreas = new ArraySet<>();
        final Set<Rect> unrestrictedKeepClearAreas = new ArraySet<>();
        getKeepClearAreas(restrictedKeepClearAreas, unrestrictedKeepClearAreas);

        if (!mRestrictedKeepClearAreas.equals(restrictedKeepClearAreas)
                || !mUnrestrictedKeepClearAreas.equals(unrestrictedKeepClearAreas)) {
            mRestrictedKeepClearAreas = restrictedKeepClearAreas;
            mUnrestrictedKeepClearAreas = unrestrictedKeepClearAreas;
            mWmService.mDisplayNotificationController.dispatchKeepClearAreasChanged(
                    this, restrictedKeepClearAreas, unrestrictedKeepClearAreas);
        }
    }

    /**
     * Fills {@code outRestricted} with all keep-clear areas from visible, relevant windows
     * on this display, which set restricted keep-clear areas.
     * Fills {@code outUnrestricted} with keep-clear areas from visible, relevant windows on this
     * display, which set unrestricted keep-clear areas.
     *
     * For context on restricted vs unrestricted keep-clear areas, see
     * {@link android.Manifest.permission.SET_UNRESTRICTED_KEEP_CLEAR_AREAS}.
     */
    void getKeepClearAreas(Set<Rect> outRestricted, Set<Rect> outUnrestricted) {
        final Matrix tmpMatrix = new Matrix();
        final float[] tmpFloat9 = new float[9];
        forAllWindows(w -> {
            if (w.isVisible() && !w.inPinnedWindowingMode()) {
                w.getKeepClearAreas(outRestricted, outUnrestricted, tmpMatrix, tmpFloat9);

                if (w.mIsImWindow) {
                    Region touchableRegion = Region.obtain();
                    w.getEffectiveTouchableRegion(touchableRegion);
                    RegionUtils.forEachRect(touchableRegion, rect -> outUnrestricted.add(rect));
                    touchableRegion.recycle();
                }
            }

            // We stop traversing when we reach the base of a fullscreen app.
            return w.getWindowType() == TYPE_BASE_APPLICATION
                    && w.getWindowingMode() == WINDOWING_MODE_FULLSCREEN;
        }, true);
    }

    protected MetricsLogger getMetricsLogger() {
        if (mMetricsLogger == null) {
            mMetricsLogger = new MetricsLogger();
        }
        return mMetricsLogger;
    }

    /**
     * Triggers an update of DisplayInfo from DisplayManager
     * @param onDisplayChangeApplied callback that is called when the changes are applied
     */
    void requestDisplayUpdate(@NonNull Runnable onDisplayChangeApplied) {
        mAtmService.deferWindowLayout();
        try {
            mDisplayUpdater.updateDisplayInfo(onDisplayChangeApplied);
        } finally {
            mAtmService.continueWindowLayout();
        }
    }

    void onDisplayInfoUpdated(@NonNull DisplayInfo newDisplayInfo) {
        final int lastDisplayState = mDisplayInfo.state;
        updateDisplayInfo(newDisplayInfo);

        // The window policy is responsible for stopping activities on the default display.
        final int displayId = mDisplay.getDisplayId();
        final int displayState = mDisplayInfo.state;
        if (displayId != DEFAULT_DISPLAY) {
            if (displayState == Display.STATE_OFF) {
                addSleepToken(DISPLAY_OFF_SLEEP_TOKEN_TAG);
            } else if (displayState == Display.STATE_ON) {
                removeSleepToken(DISPLAY_OFF_SLEEP_TOKEN_TAG);
            }
            ProtoLog.v(WM_DEBUG_CONTENT_RECORDING,
                    "Content Recording: Display %d state was (%d), is now (%d), so update "
                            + "recording?",
                    mDisplayId, lastDisplayState, displayState);
            if (lastDisplayState != displayState) {
                // If state is on due to surface being added, then start recording.
                // If state is off due to surface being removed, then stop recording.
                updateRecording();
            }
        }
        // Dispatch pending Configuration to WindowContext if the associated display changes to
        // un-suspended state from suspended.
        if (isSuspendedState(lastDisplayState)
                && !isSuspendedState(displayState) && displayState != STATE_UNKNOWN) {
            mWmService.mWindowContextListenerController
                    .dispatchPendingConfigurationIfNeeded(mDisplayId);
        }
        mWmService.requestTraversal();
    }

    static boolean alwaysCreateRootTask(int windowingMode, int activityType) {
        // Always create a root task for fullscreen, freeform, and multi windowing
        // modes so that we can manage visual ordering and return types correctly.
        return (activityType == ACTIVITY_TYPE_STANDARD
                || activityType == ACTIVITY_TYPE_RECENTS
                || (activityType == ACTIVITY_TYPE_DREAM
                        && Flags.alwaysCreateRootTaskForDream()))
                && (windowingMode == WINDOWING_MODE_FULLSCREEN
                || windowingMode == WINDOWING_MODE_FREEFORM
                || windowingMode == WINDOWING_MODE_PINNED
                || windowingMode == WINDOWING_MODE_MULTI_WINDOW);
    }

    @Nullable
    Task getFocusedRootTask() {
        return getItemFromTaskDisplayAreas(TaskDisplayArea::getFocusedRootTask);
    }

    /**
     * Removes root tasks in the input windowing modes from the system if they are of activity type
     * ACTIVITY_TYPE_STANDARD or ACTIVITY_TYPE_UNDEFINED
     */
    void removeRootTasksInWindowingModes(int... windowingModes) {
        if (windowingModes == null || windowingModes.length == 0) {
            return;
        }

        // Collect the root tasks that are necessary to be removed instead of performing the removal
        // by looping the children, so that we don't miss any root tasks after the children size
        // changed or reordered.
        final ArrayList<Task> rootTasks = new ArrayList<>();
        forAllRootTasks(rootTask -> {
            for (int windowingMode : windowingModes) {
                if (rootTask.mCreatedByOrganizer
                        || rootTask.getWindowingMode() != windowingMode
                        || !rootTask.isActivityTypeStandardOrUndefined()) {
                    continue;
                }
                rootTasks.add(rootTask);
            }
        });
        for (int i = rootTasks.size() - 1; i >= 0; --i) {
            mRootWindowContainer.mTaskSupervisor.removeRootTask(rootTasks.get(i));
        }
    }

    void removeRootTasksWithActivityTypes(int... activityTypes) {
        if (activityTypes == null || activityTypes.length == 0) {
            return;
        }

        // Collect the root tasks that are necessary to be removed instead of performing the removal
        // by looping the children, so that we don't miss any root tasks after the children size
        // changed or reordered.
        final ArrayList<Task> rootTasks = new ArrayList<>();
        getDefaultTaskDisplayArea().forAllRootTasks(rootTask -> {
            for (int activityType : activityTypes) {
                // Collect the root tasks that are currently being organized.
                if (rootTask.mCreatedByOrganizer) {
                    for (int k = rootTask.getChildCount() - 1; k >= 0; --k) {
                        final Task task = (Task) rootTask.getChildAt(k);
                        if (task.getActivityType() == activityType) {
                            rootTasks.add(task);
                        }
                    }
                } else if (rootTask.getActivityType() == activityType) {
                    rootTasks.add(rootTask);
                }
            }
        });
        for (int i = rootTasks.size() - 1; i >= 0; --i) {
            mRootWindowContainer.mTaskSupervisor.removeRootTask(rootTasks.get(i));
        }
    }

    @Nullable
    ActivityRecord topRunningActivity() {
        return topRunningActivity(false /* considerKeyguardState */);
    }

    /**
     * Returns the top running activity in the focused root task. In the case the focused root
     * task has no such activity, the next focusable root task on this display is returned.
     *
     * @param considerKeyguardState Indicates whether the locked state should be considered. if
     *                              {@code true} and the keyguard is locked, only activities that
     *                              can be shown on top of the keyguard will be considered.
     * @return The top running activity. {@code null} if none is available.
     */
    @Nullable
    ActivityRecord topRunningActivity(boolean considerKeyguardState) {
        return getItemFromTaskDisplayAreas(taskDisplayArea ->
                taskDisplayArea.topRunningActivity(considerKeyguardState));
    }

    boolean updateDisplayOverrideConfigurationLocked() {
        Configuration values = new Configuration();
        computeScreenConfiguration(values);

        mAtmService.mH.sendMessage(PooledLambda.obtainMessage(
                ActivityManagerInternal::updateOomLevelsForDisplay, mAtmService.mAmInternal,
                mDisplayId));

        Settings.System.clearConfiguration(values);
        return updateDisplayOverrideConfigurationLocked(values, null /* starting */,
                false /* deferResume */);
    }

    /**
     * Updates override configuration specific for the selected display. If no config is provided,
     * new one will be computed in WM based on current display info.
     */
    boolean updateDisplayOverrideConfigurationLocked(Configuration values,
            ActivityRecord starting, boolean deferResume) {

        int changes = 0;

        mAtmService.deferWindowLayout();
        try {
            if (values != null) {
                if (mDisplayId == DEFAULT_DISPLAY) {
                    // Override configuration of the default display duplicates global config, so
                    // we're calling global config update instead for default display. It will also
                    // apply the correct override config.
                    changes = mAtmService.updateGlobalConfigurationLocked(values,
                            false /* initLocale */, false /* persistent */,
                            UserHandle.USER_NULL /* userId */);
                } else {
                    changes = performDisplayOverrideConfigUpdate(values);
                }
            }

            if (!deferResume) {
                mAtmService.ensureConfigAndVisibilityAfterUpdate(starting, changes);
            }
        } finally {
            mAtmService.continueWindowLayout();
        }

        return changes != 0;
    }

    int performDisplayOverrideConfigUpdate(Configuration values) {
        mTempConfig.setTo(getRequestedOverrideConfiguration());
        final int changes = mTempConfig.updateFrom(values);
        if (changes != 0) {
            Slog.i(TAG, "Override config changes=" + Integer.toHexString(changes) + " "
                    + mTempConfig + " for displayId=" + mDisplayId);
            final ActionChain chain = mAtmService.mChainTracker.startTransit("dispOverCfg");
            if (isReady() && mLastHasContent) {
                if (chain.isCollecting()) {
                    collectDisplayChange(chain.getTransition());
                } else {
                    requestChangeTransition(changes, null /* displayChange */, chain);
                }
            }
            onRequestedOverrideConfigurationChanged(mTempConfig);
            mAtmService.mChainTracker.endPartial();

            final boolean isDensityChange = (changes & ActivityInfo.CONFIG_DENSITY) != 0;
            if (isDensityChange && mDisplayId == DEFAULT_DISPLAY) {
                mAtmService.mAppWarnings.onDensityChanged();

                // Post message to start process to avoid possible deadlock of calling into AMS with
                // the ATMS lock held.
                final Message msg = PooledLambda.obtainMessage(
                        ActivityManagerInternal::killAllBackgroundProcessesExcept,
                        mAtmService.mAmInternal, N,
                        ActivityManager.PROCESS_STATE_IMPORTANT_FOREGROUND);
                mAtmService.mH.sendMessage(msg);
            }
            mWmService.mDisplayNotificationController.dispatchDisplayChanged(
                    this, getConfiguration());
        }
        return changes;
    }

    @Override
    public void onRequestedOverrideConfigurationChanged(Configuration overrideConfiguration) {
        final Configuration currOverrideConfig = getRequestedOverrideConfiguration();
        final int currRotation = currOverrideConfig.windowConfiguration.getRotation();
        final int overrideRotation = overrideConfiguration.windowConfiguration.getRotation();
        if (currRotation != ROTATION_UNDEFINED && overrideRotation != ROTATION_UNDEFINED
                && currRotation != overrideRotation) {
            applyRotationAndFinishFixedRotation(currRotation, overrideRotation);
        }
        mCurrentOverrideConfigurationChanges = currOverrideConfig.diff(overrideConfiguration);
        super.onRequestedOverrideConfigurationChanged(overrideConfiguration);
        mCurrentOverrideConfigurationChanges = 0;
        if (mWaitingForConfig) {
            mWaitingForConfig = false;
        }
        mAtmService.addWindowLayoutReasons(
                ActivityTaskManagerService.LAYOUT_REASON_CONFIG_CHANGED);
    }

    @Override
    void onResize() {
        super.onResize();
        if (mWmService.mAccessibilityController.hasCallbacks()) {
            mWmService.mAccessibilityController.onDisplaySizeChanged(this);
        }
    }

    /**
     * If the launching rotated activity ({@link #mFixedRotationLaunchingApp}) is null, it simply
     * applies the rotation to display. Otherwise because the activity has shown as rotated, the
     * fixed rotation transform also needs to be cleared to make sure the rotated activity fits
     * the display naturally.
     */
    private void applyRotationAndFinishFixedRotation(int oldRotation, int newRotation) {
        final WindowToken rotatedLaunchingApp = mFixedRotationLaunchingApp;
        if (rotatedLaunchingApp == null) {
            applyRotation(oldRotation, newRotation);
            return;
        }

        rotatedLaunchingApp.finishFixedRotationTransform(
                () -> applyRotation(oldRotation, newRotation));
        setFixedRotationLaunchingAppUnchecked(null);
    }

    /** Checks whether the given activity is in size compatibility mode and notifies the change. */
    void handleActivitySizeCompatModeIfNeeded(ActivityRecord r) {
        final Task organizedTask = r.getOrganizedTask();
        if (organizedTask == null) {
            mActiveSizeCompatActivities.remove(r);
            return;
        }

        if (r.isState(RESUMED) && r.inSizeCompatMode()) {
            if (mActiveSizeCompatActivities.add(r)) {
                // Trigger task event for new size compat activity.
                organizedTask.onSizeCompatActivityChanged();
            }
            return;
        }

        if (mActiveSizeCompatActivities.remove(r)) {
            // Trigger task event for activity no longer in foreground size compat.
            organizedTask.onSizeCompatActivityChanged();
        }
    }

    boolean isUidPresent(int uid) {
        final PooledPredicate p = PooledLambda.obtainPredicate(
                ActivityRecord::isUid, PooledLambda.__(ActivityRecord.class), uid);
        final boolean isUidPresent = mDisplayContent.getActivity(p) != null;
        p.recycle();
        return isUidPresent;
    }

    /**
     * To be used when determining if DisplayContent should be removed or has a pending
     * removal due to the Display object no longer being valid.
     * @see #mRemoved
     */
    boolean isRemovedOrInvalid() {
        // After DisplayManager removes the LogicalDisplay object but before WindowManager begins
        // removing the corresponding DisplayContent, we should check Display.isValid(), which
        // returns false in this specific scenario.
        if (mDisplayId != DEFAULT_DISPLAY && !mDisplay.isValid()) {
            return true;
        }
        return mRemoved;
    }

    /**
     * To be used when determining if DisplayContent should be removed; the validity
     * of the display is irrelevant.
     * @see #mRemoved
     */
    boolean isRemoved() {
        return mRemoved;
    }

    /**
     * @see #mRemoving
     */
    boolean isRemoving() {
        return mRemoving;
    }

    private void clearAllTasksOnDisplay(@Nullable Runnable clearTasksCallback,
            boolean isRemovingDisplay) {
        final boolean wasFocused = this == mRootWindowContainer.getTopFocusedDisplayContent();
        Task lastReparentedRootTask;
        mRootWindowContainer.mTaskSupervisor.beginDeferResume();
        try {
            lastReparentedRootTask = reduceOnAllTaskDisplayAreas((taskDisplayArea, rootTask) -> {
                final Task lastReparentedRootTaskFromArea = isRemovingDisplay
                        ? taskDisplayArea.prepareForRemoval()
                        : taskDisplayArea.setShouldKeepNoTask(true);
                if (lastReparentedRootTaskFromArea != null) {
                    return lastReparentedRootTaskFromArea;
                }
                return rootTask;
            }, null /* initValue */, false /* traverseTopToBottom */);
        } finally {
            mRootWindowContainer.mTaskSupervisor.endDeferResume();
        }

        if (clearTasksCallback != null) {
            clearTasksCallback.run();
        }

        // Only update focus/visibility for the last one because there may be many root tasks are
        // reparented and the intermediate states are unnecessary.
        if (lastReparentedRootTask != null) {
            lastReparentedRootTask.resumeNextFocusAfterReparent(wasFocused);
        }
    }

    void remove() {
        mRemoving = true;

        clearAllTasksOnDisplay(() -> {
            mRemoved = true;

            if (mContentRecorder != null) {
                mContentRecorder.stopRecording();
            }
        }, true /* isRemovingDisplay */);
        mWmService.mWindowContextListenerController.dispatchDisplayRemoval(mDisplayId);

        releaseSelfIfNeeded();
        mDisplayPolicy.release();

        if (!mAllSleepTokens.isEmpty()) {
            mAllSleepTokens.clear();
            // If the removed display was awake, then we may need to sleep if no other display is.
            mAtmService.mRootWindowContainer.forAllDisplays(DisplayContent::sleepIfNeeded);
        }
    }

    void releaseSelfIfNeeded() {
        if (!mRemoved) {
            return;
        }

        // Check if all task display areas have only the empty home root tasks left.
        boolean hasNonEmptyHomeRootTask = forAllRootTasks(rootTask ->
                !rootTask.isActivityTypeHome() || rootTask.hasChild());
        if (!hasNonEmptyHomeRootTask && getRootTaskCount() > 0) {
            // Release this display if only empty home root task(s) are left. This display will be
            // released along with the root task(s) removal.
            forAllRootTasks(t -> {t.removeIfPossible("releaseSelfIfNeeded");});
        } else if (getTopRootTask() == null) {
            removeIfPossible();
        }
    }

    /** Update and get all UIDs that are present on the display and have access to it. */
    IntArray getPresentUIDs() {
        mDisplayAccessUIDs.clear();
        mDisplayContent.forAllActivities(r -> { mDisplayAccessUIDs.add(r.getUid()); });
        return mDisplayAccessUIDs;
    }

    @VisibleForTesting
    boolean shouldDestroyContentOnRemove() {
        return getRemoveContentMode() == REMOVE_CONTENT_MODE_DESTROY;
    }

    @WindowManager.RemoveContentMode
    int getRemoveContentMode() {
        return mWmService.mDisplayWindowSettings.getRemoveContentModeLocked(this);
    }

    boolean hasSleepToken(String tag) {
        for (int i = mAllSleepTokens.size() - 1; i >= 0; i--) {
            if (tag.equals(mAllSleepTokens.get(i).mTag)) {
                return true;
            }
        }
        return false;
    }

    boolean addSleepTokenOnly(String tag) {
        if (hasSleepToken(tag)) return false;
        mAllSleepTokens.add(new RootWindowContainer.SleepToken(tag));
        ProtoLog.d(WM_DEBUG_SLEEP_TOKEN, "Add SleepToken: tag=%s, displayId=%d", tag, mDisplayId);
        return true;
    }

    void addSleepToken(String tag) {
        if (!addSleepTokenOnly(tag)) return;
        sleepIfNeeded();
    }

    void removeSleepToken(String tag) {
        ProtoLog.d(WM_DEBUG_SLEEP_TOKEN, "Remove SleepToken: tag=%s, displayId=%d",
                tag, mDisplayId);
        int idx = mAllSleepTokens.size() - 1;
        for (; idx >= 0; idx--) {
            if (tag.equals(mAllSleepTokens.get(idx).mTag)) break;
        }
        if (idx < 0) {
            Slog.d(TAG, "Remove non-existent sleep token: " + tag + " from " + Debug.getCallers(6));
            return;
        }
        mAllSleepTokens.remove(idx);
        if (mAllSleepTokens.isEmpty()) {
            wakeIfNeeded();
        }
    }

    void wakeIfNeeded() {
        if (shouldSleep() || !isSleeping()) return;
        mAtmService.wakeIfNeededLocked();
        final ActionChain chain = mAtmService.mChainTracker.startTransit("sleepTokens");
        Transition newWakeTransition = null;
        setIsSleeping(false);

        // Prepare transition before resume top activity, so it can be collected.
        if (!chain.isCollecting()) {
            Task startTask = null;
            int flags = 0;
            if (isKeyguardOccluded()) {
                startTask = getTaskOccludingKeyguard();
                flags = TRANSIT_FLAG_KEYGUARD_OCCLUDING;
            }
            chain.attachTransition(
                    mTransitionController.createTransition(TRANSIT_WAKE, flags));
            newWakeTransition = chain.getTransition();
            mTransitionController.requestStartTransition(chain.getTransition(),
                    startTask, null /* remoteTransition */, null /* displayChange */);
        }
        // Set the sleeping state of the root tasks on the display.
        forAllRootTasks(rootTask -> {
            rootTask.forAllLeafTasksAndLeafTaskFragments(
                    taskFragment -> taskFragment.awakeFromSleeping(),
                    true /* traverseTopToBottom */);
            if (rootTask.isFocusedRootTaskOnDisplay()
                    && !mAtmService.mTaskSupervisor.getKeyguardController()
                    .isKeyguardOrAodShowing(mDisplayId)) {
                // If the keyguard is unlocked - resume immediately.
                // It is possible that the display will not be awake at the time we
                // process the keyguard going away, which can happen before the sleep
                // token is released. As a result, it is important we resume the
                // activity here.
                rootTask.resumeTopActivityUncheckedLocked();
            }
            // The visibility update must not be called before resuming the top, so the
            // display orientation can be updated first if needed. Otherwise there may
            // have redundant configuration changes due to apply outdated display
            // orientation (from keyguard) to activity.
            rootTask.ensureActivitiesVisible(null /* starting */);
        }, false /* traverseTopToBottom */);
        if (newWakeTransition != null) {
            newWakeTransition.setAllReady();
        }
        mAtmService.mChainTracker.endPartial();
    }

    void sleepIfNeeded() {
        if (!shouldSleep() || isSleeping()) return;
        setIsSleeping(true);
        forAllRootTasks(rootTask -> {
            rootTask.goToSleepIfPossible(false /* shuttingDown */);
        });
        if (isScreenSleeping()) {
            mAtmService.mRootWindowContainer.scheduleSleepTransition();
        }
        mAtmService.sleepIfNeededLocked();
    }

    boolean shouldSleep() {
        return (getRootTaskCount() == 0 || !mAllSleepTokens.isEmpty())
                && (mAtmService.mRunningVoice == null);
    }

    /** Returns {@code} if the screen is not in a fully interactive state. */
    boolean isScreenSleeping() {
        if (hasSleepToken(DISPLAY_OFF_SLEEP_TOKEN_TAG)) return true;
        // If AOD is active, there may be only keyguard sleep token but awake state is false.
        // Then still treat the case as sleeping.
        return !mAllSleepTokens.isEmpty() && !mDisplayPolicy.isAwake();
    }

    void ensureActivitiesVisible(ActivityRecord starting, boolean notifyClients) {
        if (mInEnsureActivitiesVisible) {
            // Don't do recursive work.
            return;
        }
        mAtmService.mTaskSupervisor.beginActivityVisibilityUpdate();
        try {
            mInEnsureActivitiesVisible = true;
            forAllRootTasks(rootTask -> {
                rootTask.ensureActivitiesVisible(starting, notifyClients);
            });
            if (mTransitionController.useShellTransitionsRotation()
                    && mTransitionController.isCollecting()
                    && mWallpaperController.getWallpaperTarget() != null) {
                // Also update wallpapers so that their requestedVisibility immediately reflects
                // the changes to activity visibility.
                // TODO(b/206005136): Move visibleRequested logic up to WindowToken.
                mWallpaperController.adjustWallpaperWindows();
            }
        } finally {
            mAtmService.mTaskSupervisor.endActivityVisibilityUpdate();
            mInEnsureActivitiesVisible = false;
        }
    }

    boolean isSleeping() {
        return mSleeping;
    }

    void setIsSleeping(boolean asleep) {
        mSleeping = asleep;
    }

    /**
     * Notifies that some Keyguard flags have changed and the visibilities of the activities may
     * need to be reevaluated.
     */
    void notifyKeyguardFlagsChanged() {
        if (isKeyguardLocked()) {
            mRootWindowContainer.ensureActivitiesVisible();
            // In case there is a visibility change.
            executeAppTransition();
        } else {
            mRootWindowContainer.mTaskSupervisor
                .getKeyguardController()
                .updateVisibility();
        }
    }

    /**
     * Check if the display has {@link Display#FLAG_CAN_SHOW_WITH_INSECURE_KEYGUARD} applied.
     */
    boolean canShowWithInsecureKeyguard() {
        final int flags = mDisplay.getFlags();
        return (flags & FLAG_CAN_SHOW_WITH_INSECURE_KEYGUARD) != 0;
    }

    /**
     * @return whether keyguard is locked for this display
     */
    boolean isKeyguardLocked() {
        return mRootWindowContainer.mTaskSupervisor
                .getKeyguardController().isKeyguardLocked(mDisplayId);
    }

    boolean isKeyguardLockedOrAodShowing() {
        return isKeyguardLocked() || isAodShowing();
    }

    /**
     * @return whether aod is showing for this display
     */
    boolean isAodShowing() {
        final boolean isAodShowing = mRootWindowContainer.mTaskSupervisor
                .getKeyguardController().isAodShowing(mDisplayId);
        if (mDisplayId == DEFAULT_DISPLAY && isAodShowing) {
            return !isKeyguardGoingAway();
        }
        return isAodShowing;
    }

    /**
     * @return whether keyguard is going away on this display
     */
    boolean isKeyguardGoingAway() {
        return mRootWindowContainer.mTaskSupervisor
                .getKeyguardController().isKeyguardGoingAway(mDisplayId);
    }

    /**
     * @return whether keyguard should always be unlocked for this display
     */
    boolean isKeyguardAlwaysUnlocked() {
        return (mDisplayInfo.flags & Display.FLAG_ALWAYS_UNLOCKED) != 0;
    }

    /**
     * @return whether the physical display orientation should change when its content rotates to
     *   match the orientation of the content.
     */
    boolean shouldRotateWithContent() {
        return (mDisplayInfo.flags & Display.FLAG_ROTATES_WITH_CONTENT) != 0;
    }

    /**
     * @return whether this display maintains its own focus and touch mode.
     */
    boolean hasOwnFocus() {
        return mWmService.mPerDisplayFocusEnabled
                || (mDisplayInfo.flags & Display.FLAG_OWN_FOCUS) != 0;
    }

    /**
     * @return whether the keyguard is occluded on this display
     */
    boolean isKeyguardOccluded() {
        return mRootWindowContainer.mTaskSupervisor
                .getKeyguardController().isKeyguardOccluded(mDisplayId);
    }

    /**
     * @return the task that is occluding the keyguard
     */
    @Nullable
    Task getTaskOccludingKeyguard() {
        final KeyguardController keyguardController = mRootWindowContainer.mTaskSupervisor
                .getKeyguardController();
        if (keyguardController.getTopOccludingActivity(mDisplayId) != null) {
            return keyguardController.getTopOccludingActivity(mDisplayId).getTask();
        }
        if (keyguardController.getDismissKeyguardActivity(mDisplayId) != null) {
            return keyguardController.getDismissKeyguardActivity(mDisplayId).getTask();
        }
        return null;
    }

    @VisibleForTesting
    void removeAllTasks() {
        forAllTasks((t) -> { t.getRootTask().removeChild(t, "removeAllTasks"); });
    }

    @VisibleForTesting
    void disposePointerEventDispatcher() {
        mPointerEventDispatcher.dispose();
    }

    @NonNull
    Context getDisplayUiContext() {
        return mDisplayPolicy.getSystemUiContext();
    }

    /** Returns {@code} true if the smallest screen width dp >= 600. */
    boolean isLargeScreen() {
        return getConfiguration().smallestScreenWidthDp
                >= WindowManager.LARGE_SCREEN_SMALLEST_SCREEN_WIDTH_DP;
    }

    @Override
    boolean getIgnoreOrientationRequest() {
        if (mHasSetIgnoreOrientationRequest) {
            return super.getIgnoreOrientationRequest();
        }
        // Large screen (sw >= 600dp) ignores orientation request by default.
        return isLargeScreen() && !mWmService.isIgnoreOrientationRequestDisabled();
    }

    @Override
    boolean setIgnoreOrientationRequest(boolean ignoreOrientationRequest) {
        mHasSetIgnoreOrientationRequest = true;
        if (mSetIgnoreOrientationRequest == ignoreOrientationRequest) return false;
        final boolean rotationChanged = super.setIgnoreOrientationRequest(ignoreOrientationRequest);
        mWmService.mDisplayWindowSettings.setIgnoreOrientationRequest(
                this, mSetIgnoreOrientationRequest);
        if (ignoreOrientationRequest) {
            forAllActivities(r -> {
                r.finishFixedRotationTransform();
            });
        }
        return rotationChanged;
    }

    /**
     * Updates orientation if necessary after ignore orientation request override logic in {@link
     * WindowManagerService#isIgnoreOrientationRequestDisabled} changes at runtime.
     */
    void onIsIgnoreOrientationRequestDisabledChanged() {
        if (mFocusedApp != null) {
            // We record the last focused TDA that respects orientation request, check if this
            // change may affect it.
            onLastFocusedTaskDisplayAreaChanged(mFocusedApp.getDisplayArea());
        }
        if (mSetIgnoreOrientationRequest) {
            updateOrientation();
        }
    }

    /**
     * Locates the appropriate target window for scroll capture. The search progresses top to
     * bottom.
     * If {@code searchBehind} is non-null, the search will only consider windows behind this one.
     * If a valid taskId is specified, the target window must belong to the given task.
     *
     * @param searchBehind a window used to filter the search to windows behind it, or null to begin
     *                     the search at the top window of the display
     * @param taskId       specifies the id of a task the result must belong to or
     *                     {@link android.app.ActivityTaskManager#INVALID_TASK_ID INVALID_TASK_ID}
     *                     to match any window
     * @return the located window or null if none could be found matching criteria
     */
    @Nullable
    WindowState findScrollCaptureTargetWindow(@Nullable WindowState searchBehind, int taskId) {
        return getWindow(new Predicate<WindowState>() {
            boolean behindTopWindow = (searchBehind == null); // optional filter
            @Override
            public boolean test(WindowState nextWindow) {
                // Skip through all windows until we pass topWindow (if specified)
                if (!behindTopWindow) {
                    if (nextWindow == searchBehind) {
                        behindTopWindow = true;
                    }
                    return false; /* continue */
                }
                if (taskId == INVALID_TASK_ID) {
                    if (!nextWindow.canReceiveKeys()) {
                        return false; /* continue */
                    }
                    if (android.view.flags.Flags.enableGlobalKeyboardWindowNavigation()) {
                        if ((nextWindow.mAttrs.inputFeatures
                                & WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_DURING_SEARCH)
                                        != 0) {
                            return false;
                        }
                    }
                } else {
                    Task task = nextWindow.getTask();
                    if (task == null || !task.isTaskId(taskId)) {
                        return false; /* continue */
                    }
                }
                if (nextWindow.isSecureLocked()) {
                    return false; /* continue */
                }
                return true; /* stop, match found */
            }
        });
    }

    @Override
    public boolean providesMaxBounds() {
        return true;
    }

    /**
     * Sets if Display APIs should be sandboxed to the activity window bounds.
     */
    void setSandboxDisplayApis(boolean sandboxDisplayApis) {
        mSandboxDisplayApis = sandboxDisplayApis;
    }

    /**
     * Returns {@code true} is Display APIs should be sandboxed to the activity window bounds,
     * {@code false} otherwise. Default to true, unless set for debugging purposes.
     */
    boolean sandboxDisplayApis() {
        return mSandboxDisplayApis;
    }

    private ContentRecorder getContentRecorder() {
        if (mContentRecorder == null) {
            mContentRecorder = new ContentRecorder(this);
        }
        return mContentRecorder;
    }

    void onMirrorOutputSurfaceOrientationChanged() {
        if (mContentRecorder != null) {
            mContentRecorder.onMirrorOutputSurfaceOrientationChanged();
        }
    }

    /**
     * Pause the recording session.
     */
    @VisibleForTesting void pauseRecording() {
        if (mContentRecorder != null) {
            mContentRecorder.pauseRecording();
        }
    }

    /**
     * Sets the incoming recording session. Should only be used when starting to record on
     * this display; stopping recording is handled separately when the display is destroyed.
     *
     * @param session the new session indicating recording will begin on this display.
     */
    void setContentRecordingSession(@Nullable ContentRecordingSession session) {
        getContentRecorder().setContentRecordingSession(session);
    }

    @VisibleForTesting
    @Nullable
    ContentRecordingSession getContentRecordingSession() {
        return getContentRecorder().getContentRecordingSession();
    }

    /**
     * This is to enable mirroring on virtual displays that specify the
     * {@link android.hardware.display.DisplayManager#VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR} but don't
     * mirror using MediaProjection. When done through MediaProjection API, the
     * ContentRecordingSession will be created automatically.
     *
     * <p>This should only be called when there's no ContentRecordingSession already set for this
     * display. The code will ask DMS if this display should enable display mirroring and which
     * displayId to mirror from.
     *
     * @return true if the {@link ContentRecordingSession} was set for display mirroring using data
     * from DMS, false if there was no ContentRecordingSession created.
     */
    boolean setDisplayMirroring() {
        int mirrorDisplayId = mWmService.mDisplayManagerInternal.getDisplayIdToMirror(mDisplayId);
        if (mirrorDisplayId == INVALID_DISPLAY) {
            return false;
        }

        if (mirrorDisplayId == mDisplayId) {
            if (mDisplayId != DEFAULT_DISPLAY) {
                ProtoLog.w(WM_DEBUG_CONTENT_RECORDING,
                        "Content Recording: Attempting to mirror self on %d", mirrorDisplayId);
            }
            return false;
        }

        // This is very unlikely, and probably impossible, but if the current display is
        // DEFAULT_DISPLAY and the displayId to mirror results in an invalid display, we don't want
        // to mirror the DEFAULT_DISPLAY so instead we just return
        DisplayContent mirrorDc = mRootWindowContainer.getDisplayContentOrCreate(mirrorDisplayId);
        if (mirrorDc == null && mDisplayId == DEFAULT_DISPLAY) {
            ProtoLog.w(WM_DEBUG_CONTENT_RECORDING,
                    "Content Recording: Found no matching mirror display for id=%d for "
                            + "DEFAULT_DISPLAY. Nothing to mirror.",
                    mirrorDisplayId);
            return false;
        }

        if (mirrorDc == null) {
            mirrorDc = mRootWindowContainer.getDefaultDisplay();
            ProtoLog.w(WM_DEBUG_CONTENT_RECORDING,
                    "Content Recording: Attempting to mirror %d from %d but no DisplayContent "
                            + "associated. Changing to mirror default display.",
                    mirrorDisplayId, mDisplayId);
        }

        // Create a session for mirroring the display content to this virtual display.
        ContentRecordingSession session;
        if (supportSingleAppMirroring()) {
            IWindowId lowestExcludedLayer = mWmService.mDisplayWindowSettings
                    .getLowestExcludedLayer(this);
            if (lowestExcludedLayer != null) {
                int ownerUid = mDisplayInfo.ownerUid;
                session = ContentRecordingSession.createOverlaySession(
                        mirrorDc.getDisplayId(), ownerUid, lowestExcludedLayer)
                        .setVirtualDisplayId(mDisplayId);
            } else {
                session = ContentRecordingSession.createDisplaySession(mirrorDc.getDisplayId())
                        .setVirtualDisplayId(mDisplayId);
            }
        } else {
            session = ContentRecordingSession.createDisplaySession(mirrorDc.getDisplayId())
                    .setVirtualDisplayId(mDisplayId);
        }
        setContentRecordingSession(session);
        ProtoLog.v(WM_DEBUG_CONTENT_RECORDING,
                "Content Recording: Successfully created a ContentRecordingSession for "
                        + "displayId=%d to mirror content from displayId=%d",
                mDisplayId, mirrorDisplayId);
        return true;
    }

    /**
     * Start recording if this DisplayContent no longer has content. Stop recording if it now
     * has content or the display is not on. Update recording if the content has changed (for
     * example, the user has granted consent to token re-use, so we can now start mirroring).
     */
    void updateRecording() {
        if (mContentRecorder == null || !mContentRecorder.isContentRecordingSessionSet()) {
            if (!setDisplayMirroring()) {
                return;
            }
        }

        mContentRecorder.updateRecording();
    }

    /**
     * Returns {@code true} if this DisplayContent is currently recording.
     */
    boolean isCurrentlyRecording() {
        return mContentRecorder != null && mContentRecorder.isCurrentlyRecording();
    }

    @Nullable
    Task getCurrentlyRecordedTask() {
        return mContentRecorder != null ? mContentRecorder.getCurrentlyRecordedTask() : null;
    }

    boolean isRecordingContentTask() {
        return mContentRecorder != null && mContentRecorder.isRecordingContentTask();
    }

    /** The entry for proceeding to handle {@link #mFixedRotationLaunchingApp}. */
    class FixedRotationTransitionListener extends WindowManagerInternal.AppTransitionListener {

        FixedRotationTransitionListener(int displayId) {
            super(displayId);
        }

        /**
         * Returns {@code true} if the transient launch (e.g. recents animation) requested a fixed
         * orientation, then the rotation change should be deferred.
         */
        boolean shouldDeferRotation() {
            ActivityRecord source = null;
            if (hasFixedRotationTransientLaunch()) {
                source = mFixedRotationLaunchingApp;
            }
            if (source == null || source.getRequestedConfigurationOrientation(
                    true /* forDisplay */) == ORIENTATION_UNDEFINED) {
                return false;
            }
            // If screen is off or the device is going to sleep, then still allow to update.
            return mWmService.mPolicy.okToAnimate(false /* ignoreScreenOn */);
        }

        @Override
        public void onAppTransitionFinishedLocked(IBinder token) {
            final ActivityRecord r = ActivityRecord.forTokenLocked(token);
            if (r == null) {
                return;
            }
            if (mFixedRotationLaunchingApp == null) {
                // In most cases this is a no-op if the activity doesn't have fixed rotation.
                // Otherwise it could be from finishing recents animation while the display has
                // different orientation.
                if (!r.isVisible()) {
                    r.finishFixedRotationTransform();
                }
                return;
            }
            if (!r.isVisible()) {
                // Let the opening activity update orientation.
                return;
            }
            if (mFixedRotationLaunchingApp.hasFixedRotationTransform(r)) {
                if (mFixedRotationLaunchingApp.hasAnimatingFixedRotationTransition()) {
                    // Waiting until all of the associated activities have done animation, or the
                    // orientation would be updated too early and cause flickering.
                    return;
                }
            } else {
                // Check to skip updating display orientation by a non-top activity.
                if (!mFixedRotationLaunchingApp.fillsParent()) {
                    return;
                }
                if (r.inTransition()) {
                    return;
                    // Continue to update orientation because the transition of the top rotated
                    // launching activity is done.
                }
            }
            continueUpdateOrientationForDiffOrienLaunchingApp();
        }

        @Override
        public void onAppTransitionTimeoutLocked() {
            continueUpdateOrientationForDiffOrienLaunchingApp();
        }
    }

    @TrackedType(identityHashProto = {IDENTIFIER, HASH_CODE})
    class RemoteInsetsControlTarget implements InsetsControlTarget {
        private final IDisplayWindowInsetsController mRemoteInsetsController;
        private final boolean mCanShowTransient;

        /** The actual requested visible inset types for this display */
        @TrackedField(proto = REQUESTED_VISIBLE_TYPES)
        private @InsetsType int mRequestedVisibleTypes = WindowInsets.Type.defaultVisible();

        @TrackedField(proto = ANIMATING_TYPES)
        private @InsetsType int mAnimatingTypes = 0;

        /** The component name of the top focused window on this display */
        private ComponentName mTopFocusedComponentName = null;

        /**
         * The inset types that the top focused window is currently requesting to be visible.
         * This may be different than the actual visible types above depending on the remote
         * insets controller implementation.
         */
        private @InsetsType int mTopFocusedRequestedVisibleTypes =
                WindowInsets.Type.defaultVisible();

        RemoteInsetsControlTarget(IDisplayWindowInsetsController controller) {
            mRemoteInsetsController = controller;
            mCanShowTransient = mWmService.mContext.getResources().getBoolean(
                    R.bool.config_remoteInsetsControllerSystemBarsCanBeShownByUserAction);
        }

        /**
         * Notifies the remote insets controller that the top focused window has changed.
         *
         * @param component The application component that is open in the top focused window.
         * @param requestedVisibleTypes The insets types requested visible by the focused window.
         */
        void topFocusedWindowChanged(ComponentName component,
                @InsetsType int requestedVisibleTypes) {
            if (mTopFocusedComponentName != null && mTopFocusedComponentName.equals(component)
                    && mTopFocusedRequestedVisibleTypes == requestedVisibleTypes) {
                return;
            }
            mTopFocusedComponentName = component;
            mTopFocusedRequestedVisibleTypes = requestedVisibleTypes;
            try {
                mRemoteInsetsController.topFocusedWindowChanged(component, requestedVisibleTypes);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to deliver package in top focused window change", e);
            }
        }

        void notifyInsetsChanged() {
            try {
                mRemoteInsetsController.insetsChanged(
                        getInsetsStateController().getRawInsetsState());
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to deliver inset state change", e);
            }
        }

        @Override
        public void notifyInsetsControlChanged(int displayId) {
            final InsetsStateController stateController = getInsetsStateController();
            try {
                mRemoteInsetsController.insetsControlChanged(stateController.getRawInsetsState(),
                        stateController.getControlsForDispatch(this));
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to deliver inset control state change", e);
            }
        }

        @Override
        public void showInsets(@WindowInsets.Type.InsetsType int types,
                @Nullable ImeTracker.Token statsToken) {
            try {
                ImeTracker.forLogging().onProgress(statsToken,
                        ImeTracker.PHASE_SERVER_REMOTE_INSETS_CONTROL_TARGET_SHOW_INSETS);
                mRemoteInsetsController.showInsets(types, statsToken);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to deliver showInsets", e);
                ImeTracker.forLogging().onFailed(statsToken,
                        ImeTracker.PHASE_SERVER_REMOTE_INSETS_CONTROL_TARGET_SHOW_INSETS);
            }
        }

        @Override
        public void hideInsets(@InsetsType int types, @Nullable ImeTracker.Token statsToken) {
            try {
                ImeTracker.forLogging().onProgress(statsToken,
                        ImeTracker.PHASE_SHELL_REMOTE_INSETS_CONTROL_TARGET_HIDE_INSETS);
                mRemoteInsetsController.hideInsets(types, statsToken);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to deliver hideInsets", e);
                ImeTracker.forLogging().onFailed(statsToken,
                        ImeTracker.PHASE_SHELL_REMOTE_INSETS_CONTROL_TARGET_HIDE_INSETS);
            }
        }

        @Override
        public boolean canShowTransient() {
            return mCanShowTransient;
        }

        @Override
        public boolean isRequestedVisible(@InsetsType int types) {
            return (mRequestedVisibleTypes & types) != 0;
        }

        @Override
        public @InsetsType int getRequestedVisibleTypes() {
            return mRequestedVisibleTypes;
        }

        @Override
        public void setImeInputTargetRequestedVisibility(boolean visible,
                @NonNull ImeTracker.Token statsToken) {
            // TODO(b/353463205) we won't have the statsToken in all cases, but should still log
            try {
                if (android.view.inputmethod.Flags
                        .delayStartInputWhenWindowWithUnfocusedEditorLaunches()) {
                    mWmService.updateDisplayWindowRequestedVisibleTypesInternal(
                            mDisplayId,
                            visible ? WindowInsets.Type.ime() : 0,
                            WindowInsets.Type.ime(),
                            statsToken);
                }
                mRemoteInsetsController.setImeInputTargetRequestedVisibility(visible,
                        statsToken);
            } catch (RemoteException e) {
                // TODO(b/353463205) fail statsToken
                Slog.w(TAG, "Failed to deliver setImeInputTargetRequestedVisibility", e);
            }
        }

        void onSwipeFromTop() {
            if (!com.android.window.flags.Flags.enableSwipeDownToShowFullscreenHeader()) {
                return;
            }
            try {
                mRemoteInsetsController.onSwipeFromTop(mDisplayId);
            } catch (RemoteException e) {
                Slog.w(TAG, "Failed to deliver onSwipeFromTop", e);
            }
        }

        /**
         * @return an integer as the changed requested visible insets types.
         * @see #getRequestedVisibleTypes()
         */
        @InsetsType int updateRequestedVisibleTypes(
                @InsetsType int visibleTypes, @InsetsType int mask) {
            final int newRequestedVisibleTypes =
                    (mRequestedVisibleTypes & ~mask) | (visibleTypes & mask);
            if (mRequestedVisibleTypes != newRequestedVisibleTypes) {
                final int changedTypes = mRequestedVisibleTypes ^ newRequestedVisibleTypes;
                mRequestedVisibleTypes = newRequestedVisibleTypes;
                return changedTypes;
            }
            return 0;
        }

        @Override
        public @InsetsType int getAnimatingTypes() {
            return mAnimatingTypes;
        }

        @Override
        public void setAnimatingTypes(@InsetsType int animatingTypes,
                @Nullable ImeTracker.Token statsToken) {
            if (mAnimatingTypes != animatingTypes) {
                getInsetsPolicy().onAnimatingTypesChanged(this, mAnimatingTypes, animatingTypes);
                mAnimatingTypes = animatingTypes;
                getInsetsStateController().onAnimatingTypesChanged(this, statsToken);
            }
        }

        @Override
        public String toString() {
            return "RemoteInsetsControlTarget{" + Integer.toHexString(System.identityHashCode(this))
                    + " displayId=" + mDisplayId
                    + " requestedVisibleTypes=" + mRequestedVisibleTypes
                    + " animatingTypes=" + mAnimatingTypes
                    + "}";
        }

        @Override
        public void writeIdentifierToProto(ProtoOutputStream proto, long fieldId) {
            final long token = proto.start(fieldId);
            proto.write(HASH_CODE, System.identityHashCode(this));
            proto.write(USER_ID, USER_NULL);
            proto.write(TITLE, "RemoteInsetsControlTarget(displayId=" + mDisplayId + ")");
            proto.end(token);
        }

        public void dumpDebug(ProtoOutputStream proto, long fieldId,
                @WindowTracingLogLevel int logLevel) {
            if (logLevel == WindowTracingLogLevel.CRITICAL && !isVisible()) {
                return;
            }
            final long token = proto.start(fieldId);
            writeIdentifierToProto(proto, IDENTIFIER);

            proto.write(REQUESTED_VISIBLE_TYPES, mRequestedVisibleTypes);
            proto.write(ANIMATING_TYPES, mAnimatingTypes);
            proto.end(token);
        }
    }

    MagnificationSpec getMagnificationSpec() {
        return mMagnificationSpec;
    }

    DisplayArea findAreaForWindowType(int windowType, Bundle options,
            boolean ownerCanManageAppToken, boolean roundedCornerOverlay) {
        if (windowType >= FIRST_APPLICATION_WINDOW && windowType <= LAST_APPLICATION_WINDOW) {
            return mDisplayAreaPolicy.getTaskDisplayArea(options);
        }
        // Return ImeContainer here because it could be in one of sub RootDisplayAreas depending on
        // the focused edit text. Also, the RootDisplayArea choosing strategy is implemented by
        // the server side, but not mSelectRootForWindowFunc customized by OEM.
        if (windowType == TYPE_INPUT_METHOD || windowType == TYPE_INPUT_METHOD_DIALOG) {
            return mImeContainer;
        }
        return mDisplayAreaPolicy.findAreaForWindowType(windowType, options,
                ownerCanManageAppToken, roundedCornerOverlay);
    }

    /**
     * Finds the {@link DisplayArea} for the {@link WindowToken} to attach to.
     * <p>
     * Note that the differences between this API and
     * {@link RootDisplayArea#findAreaForTokenInLayer(WindowToken)} is that this API finds a
     * {@link DisplayArea} in {@link DisplayContent} level, which may find a {@link DisplayArea}
     * from multiple {@link RootDisplayArea RootDisplayAreas} under this {@link DisplayContent}'s
     * hierarchy, while {@link RootDisplayArea#findAreaForTokenInLayer(WindowToken)} finds a
     * {@link DisplayArea.Tokens} from a {@link DisplayArea.Tokens} list mapped to window layers.
     * </p>
     *
     * @see DisplayContent#findAreaForTokenInLayer(WindowToken)
     */
    DisplayArea findAreaForToken(WindowToken windowToken) {
        return findAreaForWindowType(windowToken.getWindowType(), windowToken.mOptions,
                windowToken.mOwnerCanManageAppTokens, windowToken.mRoundedCornerOverlay);
    }

    @Override
    DisplayContent asDisplayContent() {
        return this;
    }

    @Override
    @Surface.Rotation
    int getRelativeDisplayRotation() {
        // Display is the root, so it's not rotated relative to anything.
        return Surface.ROTATION_0;
    }

    public void replaceContent(SurfaceControl sc) {
        new Transaction().reparent(sc, getSurfaceControl())
                .reparent(mOverlayLayer, null)
                .reparent(mInputOverlayLayer, null)
                .reparent(mA11yOverlayLayer, null)
                .apply();
    }

    /**
     * Sets the user engagement mode for this display.
     * @param engagementMode A bitmask of engagement mode flags.
     */
    void setEngagementMode(@EngagementModeFlags int engagementMode) {
        mEngagementMode = engagementMode;
    }

    /**
     * Gets the current user engagement mode for this display.
     * @return A bitmask of engagement mode flags.
     */
    @EngagementModeFlags
    int getEngagementMode() {
        return mEngagementMode;
    }


}
