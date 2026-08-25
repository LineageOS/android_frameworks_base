/*
 * Copyright (C) 2024 The Android Open Source Project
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

package android.platform.test.ravenwood;

import static android.platform.test.ravenwood.RavenwoodExperimentalApiChecker.isExperimentalApiEnabled;
import static android.platform.test.ravenwood.RavenwoodProxyHelper.newExperimentalProxy;
import static android.platform.test.ravenwood.RavenwoodProxyHelper.newProxy;
import static android.platform.test.ravenwood.RavenwoodProxyHelper.sDefaultHandler;
import static android.platform.test.ravenwood.RavenwoodProxyHelper.sNotImplementedHandler;

import android.app.ActivityManager;
import android.app.IActivityClientController;
import android.app.IActivityManager;
import android.app.IActivityTaskManager;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.IIntentSender;
import android.graphics.Rect;
import android.hardware.display.IDisplayManager;
import android.hardware.input.IInputManager;
import android.hardware.input.IInputManager_ravenwood;
import android.media.IAudioService;
import android.os.IUserManager;
import android.os.ServiceManager;
import android.os.ServiceManager_ravenwood;
import android.os.SystemClock;
import android.ravenwood.example.BlueManager;
import android.ravenwood.example.RedManager;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.AddWindowResult;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.IWindow;
import android.view.IWindowManager;
import android.view.IWindowSession;
import android.view.InputChannel;
import android.view.Surface;
import android.view.Surface.Rotation;
import android.view.SurfaceControl;
import android.view.SurfaceControl_ravenwood;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.view.WindowRelayoutResult;

import com.android.internal.app.IVoiceInteractionManagerService;
import com.android.internal.view.IInputMethodManager;
import com.android.ravenwood.common.RavenwoodInternalUtils;
import com.android.server.FakeClipboardService;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.SystemServiceManager;
import com.android.server.compat.PlatformCompat;
import com.android.server.compat.PlatformCompatNative;
import com.android.server.example.BlueManagerService;
import com.android.server.example.RedManagerService;
import com.android.server.utils.TimingsTraceAndSlog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Start system services for Ravenwood.
 * (Which is done by SystemServer on a real device.)
 *
 * This class refers to various system service classes, including
 * the real ones and fake ones. These classes are renamed with jarjar/hoststubgen.
 * See ravenwood/texts/ravenwood-services-rename-policies.txt for more details.
 */
public class RavenwoodSystemServer {

    /**
     * Set of services that we know how to provide under Ravenwood. We keep this set distinct
     * from {@code com.android.server.SystemServer} to give us the ability to choose either
     * "real" or "fake" implementations based on the commitments of the service owner.
     *
     * Map from {@code FooManager.class} to the {@code com.android.server.SystemService}
     * lifecycle class name used to instantiate and drive that service.
     */
    private static final ArrayMap<Class<?>, Class<? extends SystemService>> sKnownServices =
            new ArrayMap<>();

    /**
     * This list was dumped from a real device.
     */
    private static final Path RAVENWOOD_BINDER_SERVICES =
            Path.of(RavenwoodInternalUtils.getRavenwoodRuntimePath(),
                    "/ravenwood-data/ravenwood-binder-services.txt");

    static {
        // Services provided by a typical shipping device
        sKnownServices.put(ClipboardManager.class, FakeClipboardService.Lifecycle.class);

        // Additional services we provide for testing purposes
        sKnownServices.put(BlueManager.class, BlueManagerService.Lifecycle.class);
        sKnownServices.put(RedManager.class, RedManagerService.Lifecycle.class);
    }

    private static Set<Class<?>> sStartedServices;
    private static TimingsTraceAndSlog sTimings;
    private static final String TAG = RavenwoodDriver.TAG;

    private static volatile int sRotation = Surface.ROTATION_0;

    @Rotation
    public static int getRotation() {
        return sRotation;
    }

    /**
     * Set screen rotation. Currently, setting it only changes the screen dimensions but it won't
     * trigger activity recreation, etc.
     * @param rotation
     */
    public static void setRotation(@Rotation int rotation) {
        Log.w(TAG, "setRotation() called but it's not fully supported!");
        sRotation = rotation;
    }
    private static SystemServiceManager sServiceManager;

    public static void init(Context systemServerContext) {
        var timings = new RavenwoodTimingLogger("RavenwoodSystemServer Init");

        initLazyStubServices();
        timings.mark("initLazyStubServices");

        // Always start PlatformCompat, regardless of the requested services.
        // PlatformCompat is not really a SystemService, so it won't receive boot phases / etc.
        // This initialization code is copied from SystemServer.java.
        PlatformCompat platformCompat = new PlatformCompat(systemServerContext);
        ServiceManager.addService(Context.PLATFORM_COMPAT_SERVICE, platformCompat);
        ServiceManager.addService(Context.PLATFORM_COMPAT_NATIVE_SERVICE,
                new PlatformCompatNative(platformCompat));
        timings.mark("PlatformCompat Init");

        ServiceManager.addService(Context.INPUT_SERVICE,
                newProxy(IInputManager.class, new IInputManager_ravenwood()).asBinder());
        timings.mark("InputManager Init");

        maybeRegisterExperimentalServices();
        timings.mark("ExperimentalServices Init");

        sStartedServices = new ArraySet<>();
        sTimings = new TimingsTraceAndSlog();
        sServiceManager = new SystemServiceManager(systemServerContext);
        sServiceManager.setStartInfo(false,
                SystemClock.elapsedRealtime(),
                SystemClock.uptimeMillis());
        LocalServices.addService(SystemServiceManager.class, sServiceManager);
        timings.mark("SystemServiceManager Init");

        startServices(sKnownServices.keySet());
        timings.mark("startServices (Known)");
        sServiceManager.sealStartedServices();

        // TODO: expand to include additional boot phases when relevant
        sServiceManager.startBootPhase(sTimings, SystemService.PHASE_SYSTEM_SERVICES_READY);
        timings.mark("BootPhase SERVICES_READY");

        sServiceManager.startBootPhase(sTimings, SystemService.PHASE_BOOT_COMPLETED);
        timings.mark("BootPhase BOOT_COMPLETED");

        // Print all timings using Log.e to ensure they are visible in logcat format
        timings.dump("Ravenwood");
    }

    private static void initLazyStubServices() {
        try (var lines = Files.lines(RAVENWOOD_BINDER_SERVICES)) {
            ServiceManager_ravenwood.setDescriptorMap(lines
                    .filter(line -> !line.startsWith("#"))
                    .map(line -> line.trim().split(","))
                    .filter(s -> s.length >= 2)
                    .filter(s -> shouldRegisterBinderService(s[0]))
                    .collect(Collectors.toUnmodifiableMap(s -> s[0], s -> s[1])));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static boolean shouldRegisterBinderService(String name) {
        switch (name) {
            // AutofillManager and AccessibilityManager work as "disabled", so we don't need to
            // register the binder services.
            case Context.AUTOFILL_SERVICE:
            case Context.ACCESSIBILITY_SERVICE:
            case Context.INPUT_METHOD_SERVICE:
                return false;
        }
        return true;
    }

    private static void maybeRegisterExperimentalServices() {
        if (!isExperimentalApiEnabled()) {
            return;
        }
        ServiceManager.addService(Context.USER_SERVICE,
                IUserManager_ravenwood.sIBinder.asBinder());

        ServiceManager.addService(Context.ACTIVITY_TASK_SERVICE,
                IActivityTaskManager_ravenwood.sIBinder.asBinder());

        ServiceManager.addService(Context.WINDOW_SERVICE,
                IWindowManager_ravenwood.sIBinder.asBinder());

        ServiceManager.addService(Context.DISPLAY_SERVICE,
                IDisplayManager_ravenwood.sIBinder.asBinder());

        ServiceManager.addService(Context.INPUT_METHOD_SERVICE,
                IInputMethodManager_ravenwood.sIBinder.asBinder());

        ServiceManager.addService(Context.VOICE_INTERACTION_MANAGER_SERVICE,
                IVoiceInteractionManagerService_ravenwood.sIBinder.asBinder());

        ServiceManager.addService(Context.ACTIVITY_SERVICE,
                IActivityManager_ravenwood.sIBinder.asBinder());

        ServiceManager.addService(Context.AUDIO_SERVICE,
                IAudioService_ravenwood.sIBinder.asBinder());

        ServiceManager.addService(Context.WINDOW_SERVICE,
                IWindowManager_ravenwood.sIBinder.asBinder());

        WindowManagerGlobal.setWindowManagerServiceForSystemProcess(
                IWindowManager_ravenwood.sIBinder);
    }

    public static void reset() {
        // TODO: consider introducing shutdown boot phases

        LocalServices.removeServiceForTest(SystemServiceManager.class);
        sServiceManager = null;
        sTimings = null;
        sStartedServices = null;
    }

    private static void startServices(Collection<Class<?>> managerClasses) {
        for (Class<?> managerClass : managerClasses) {
            // Quietly ignore duplicate requests if service already started
            if (sStartedServices.contains(managerClass)) continue;
            sStartedServices.add(managerClass);

            final Class<? extends SystemService> serviceClass = sKnownServices.get(managerClass);
            if (serviceClass == null) {
                throw new RavenwoodUnsupportedApiException("The requested service " + managerClass)
                        .setReason(managerClass.getName());
            }

            // Start service and then depth-first traversal of any dependencies
            final SystemService instance = sServiceManager.startService(serviceClass);
            startServices(instance.getDependencies());
        }
    }

    /**
     * Minimal implementation of {@link IUserManager} to allow experimental APIs to work.
     */
    public static class IUserManager_ravenwood {
        private static final String TAG = "IUserManager_ravenwood";

        public static final IUserManager sIBinder =
                newExperimentalProxy(IUserManager.class, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "getUserRestrictionSources" -> Collections.emptyList();
                        case "isHeadlessSystemUserMode" -> false;
                        case "isUserUnlockingOrUnlocked" -> true;
                        default -> sNotImplementedHandler.invoke(proxy, method, args);
                    };
                });
    }

    /**
     * Minimal implementation of {@link IDisplayManager} to allow experimental APIs to work.
     */
    public static class IDisplayManager_ravenwood {
        private static final String TAG = "IDisplayManager_ravenwood";

        public static final IDisplayManager sIBinder =
                newExperimentalProxy(IDisplayManager.class, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "getDisplayInfo" -> {
                            DisplayInfo di = new DisplayInfo();
                            di.logicalDensityDpi = DisplayMetrics.DENSITY_DEVICE_STABLE;
                            di.physicalXDpi = DisplayMetrics.DENSITY_DEVICE_STABLE;
                            di.physicalYDpi = DisplayMetrics.DENSITY_DEVICE_STABLE;

                            int rotation = RavenwoodSystemServer.getRotation();
                            di.rotation = rotation;

                            var driver = android.app.RavenwoodAppDriver.getInstance();
                            int w = driver.getDisplayLogicalWidth();
                            int h = driver.getDisplayLogicalHeight();

                            boolean isLandscape = (rotation == Surface.ROTATION_90
                                    || rotation == Surface.ROTATION_270);
                            di.logicalWidth = isLandscape ? h : w;
                            di.logicalHeight = isLandscape ? w : h;

                            int aw = driver.getDisplayAppWidth();
                            int ah = driver.getDisplayAppHeight();
                            di.appWidth = isLandscape ? ah : aw;
                            di.appHeight = isLandscape ? aw : ah;

                            yield di;
                        }
                        case "getDisplayIds" -> new int[]{Display.DEFAULT_DISPLAY};
                        case "getOverlaySupport",
                             "getPreferredWideGamutColorSpaceId",
                             "registerCallbackWithEventMask" ->
                                sDefaultHandler.invoke(proxy, method, args);
                        default -> sNotImplementedHandler.invoke(proxy, method, args);
                    };
                });
    }

    /**
     * Minimal implementation of {@link IWindowManager} to allow experimental APIs to work.
     */
    public static class IWindowManager_ravenwood {
        private static final String TAG = "IWindowManager_ravenwood";

        public static final IWindowManager sIBinder =
                newExperimentalProxy(IWindowManager.class, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "openSession" -> IWindowSession_ravenwood.sIBinder;
                        case "getWindowInsets",
                             "hasNavigationBar",
                             "setInTouchMode",
                             "setInTouchModeOnAllDisplays",
                             "syncInputTransactions",
                             "attachWindowContextToDisplayArea" ->
                                sDefaultHandler.invoke(proxy, method, args);
                        default -> sNotImplementedHandler.invoke(proxy, method, args);
                    };
                });
    }

    /**
     * Minimal implementation of {@link IWindowSession} to allow experimental APIs to work.
     */
    public static class IWindowSession_ravenwood {
        private static final String TAG = "IWindowSession_ravenwood";

        private static void fillWindowRelayoutResult(WindowRelayoutResult res, int w, int h) {
            if (res == null) return;
            var driver = android.app.RavenwoodAppDriver.getInstance();
            int width = w > 0 ? w : driver.getDisplayLogicalWidth();
            int height = h > 0 ? h : driver.getDisplayLogicalHeight();
            Log.i(TAG, "fillWindowRelayoutResult: w=" + w + " h=" + h + " -> "
                    + width + "x" + height);
            res.frames.frame.set(0, 0, width, height);
            res.frames.displayFrame.set(0, 0, width, height);
            res.frames.parentFrame.set(0, 0, width, height);
            res.mergedConfiguration.getGlobalConfiguration().windowConfiguration
                    .setBounds(new Rect(0, 0, width, height));
            res.mergedConfiguration.getGlobalConfiguration().windowConfiguration
                    .setAppBounds(new Rect(0, 0, width, height));
            res.mergedConfiguration.setGlobalConfiguration(
                    res.mergedConfiguration.getGlobalConfiguration());
            res.insetsState.setDisplayFrame(new Rect(0, 0, width, height));
        }

        private static void fillAddWindowResult(WindowManager.LayoutParams attrs,
                AddWindowResult addWindowResult) {
            addWindowResult.returnCode = WindowManagerGlobal.ADD_OKAY;
            addWindowResult.appVisible = true;
            addWindowResult.relayoutResult = new WindowRelayoutResult();
            var driver = android.app.RavenwoodAppDriver.getInstance();
            fillWindowRelayoutResult(addWindowResult.relayoutResult,
                    driver.getDisplayLogicalWidth(),
                    driver.getDisplayLogicalHeight());
            if (attrs != null && (attrs.inputFeatures
                    & WindowManager.LayoutParams.INPUT_FEATURE_NO_INPUT_CHANNEL) != 0) {
                addWindowResult.inputChannel = null;
            } else {
                InputChannel[] channels = InputChannel.openInputChannelPair("ravenwood-window");
                addWindowResult.inputChannel = channels[0];
                channels[1].dispose();
            }
        }

        public static final IWindowSession sIBinder =
                newExperimentalProxy(IWindowSession.class, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "getWindowId" -> (Object) null;
                        // In IWindowSession.aidl, addToDisplay and addToDisplayAsUser return
                        // AddWindowResult directly.
                        case "addToDisplay" -> {
                            var addWindowResult = new AddWindowResult();
                            fillAddWindowResult(
                                    (WindowManager.LayoutParams) args[1], addWindowResult);
                            yield addWindowResult;
                        }
                        case "addToDisplayAsUser" -> {
                            var addWindowResult = new AddWindowResult();
                            fillAddWindowResult(
                                    (WindowManager.LayoutParams) args[1], addWindowResult);
                            yield addWindowResult;
                        }
                        case "relayout", "relayout2" -> {
                            // Fixed ClassCastException for RavenwoodUiTest_exp.
                            // WindowRelayoutResult is at index 9, SurfaceControl is at index 8.
                            int resIdx = 9;
                            fillWindowRelayoutResult((WindowRelayoutResult) args[resIdx],
                                    (int) args[2], (int) args[3]);
                            if (args[8] != null) {
                                SurfaceControl_ravenwood.setNativeObject(
                                        (SurfaceControl) args[8], 1);
                            }
                            yield 0;
                        }
                        case "relayoutAsync2" -> {
                            IWindow window = (IWindow) args[0];
                            int w = (int) args[2];
                            int h = (int) args[3];
                            // Only call resized if the view doesn't have a size yet.
                            // This avoids an infinite loop of relayout -> resized -> relayout.
                            if (w <= 0 || h <= 0) {
                                int lastSyncSeqId = (int) args[7];
                                WindowRelayoutResult res = new WindowRelayoutResult();
                                var driver = android.app.RavenwoodAppDriver.getInstance();
                                fillWindowRelayoutResult(res,
                                        driver.getDisplayLogicalWidth(),
                                        driver.getDisplayLogicalHeight());
                                window.resized(res, false, false,
                                        Display.DEFAULT_DISPLAY, false, false);
                            }
                            yield null;
                        }

                        case "remove",
                             "finishDrawing",
                             "onRectangleOnScreenRequested",
                             "reportSystemGestureExclusionChanged",
                             "setOnBackInvokedCallbackInfo",
                             "updateRequestedVisibleTypes" ->
                                sDefaultHandler.invoke(proxy, method, args);
                        default -> sNotImplementedHandler.invoke(proxy, method, args);
                    };
                });
    }

    /**
     * Minimal implementation of {@link IActivityClientController} to allow experimental APIs
     * to work.
     */
    public static class IActivityTaskManager_ravenwood {
        private static final String TAG = "IActivityTaskManager_ravenwood";

        public static final IActivityClientController sACC =
                newExperimentalProxy(IActivityClientController.class, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "finishActivity" -> {
                            android.os.IBinder token = (android.os.IBinder) args[0];
                            android.app.RavenwoodActivityDriver.getInstance().finishActivity(token);
                            yield true;
                        }
                        case "setTaskDescription",
                             "setTaskDescriptionOneWay" -> null;
                        default -> sNotImplementedHandler.invoke(proxy, method, args);
                    };
                });

        public static final IActivityTaskManager sIBinder =
                newExperimentalProxy(IActivityTaskManager.class, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "getActivityClientController" -> sACC;
                        default -> sNotImplementedHandler.invoke(proxy, method, args);
                    };
                });
    }

    /**
     * Minimal implementation of {@link IInputMethodManager} to allow experimental APIs to work.
     */
    public static class IInputMethodManager_ravenwood {
        private static final String TAG = "IInputMethodManager_ravenwood";

        public static final IInputMethodManager sIBinder =
                newExperimentalProxy(IInputMethodManager.class, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "addClient",
                             "getImeTrackerService",
                             "startInputOrWindowGainedFocus" ->
                                sDefaultHandler.invoke(proxy, method, args);
                        default -> sNotImplementedHandler.invoke(proxy, method, args);
                    };
                });
    }

    /**
     * Minimal implementation of {@link IVoiceInteractionManagerService} to allow experimental
     * APIs to work.
     */
    public static class IVoiceInteractionManagerService_ravenwood {
        private static final String TAG = "IVoiceInteractionManagerService_ravenwood";

        public static final IVoiceInteractionManagerService sIBinder =
                newExperimentalProxy(IVoiceInteractionManagerService.class,
                        (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "notifyActivityEventChanged" -> null;
                        default -> sNotImplementedHandler.invoke(proxy, method, args);
                    };
                });
    }

    /**
     * Minimal implementation of {@link IActivityManager} to allow experimental APIs to work.
     */
    public static class IActivityManager_ravenwood {
        private static final String TAG = "IActivityManager_ravenwood";

        public static final IActivityManager sIBinder =
                newExperimentalProxy(IActivityManager.class, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "getIntentSenderWithFeature" ->
                                newExperimentalProxy(IIntentSender.class, sNotImplementedHandler);
                        case "getMemoryInfo" -> {
                            ActivityManager.MemoryInfo outInfo =
                                    (ActivityManager.MemoryInfo) args[0];
                            if (outInfo != null) {
                                long totalMem = 512L * 1024 * 1024;
                                long availMem = 256L * 1024 * 1024;
                                outInfo.availMem = availMem;
                                outInfo.totalMem = totalMem;
                                outInfo.threshold = totalMem / 10;
                                outInfo.lowMemory = false;
                                outInfo.hiddenAppThreshold = totalMem / 5;
                                outInfo.secondaryServerThreshold = totalMem / 5;
                                outInfo.visibleAppThreshold = totalMem / 4;
                                outInfo.foregroundAppThreshold = totalMem / 3;
                            }
                            yield null;
                        }
                        default -> sNotImplementedHandler.invoke(proxy, method, args);
                    };
                });
    }

    /**
     * Minimal implementation of {@link IAudioService} to allow experimental APIs to work.
     */
    public static class IAudioService_ravenwood {
        private static final String TAG = "IAudioService_ravenwood";

        public static final IAudioService sIBinder =
                newExperimentalProxy(IAudioService.class, (proxy, method, args) -> {
                    return switch (method.getName()) {
                        case "areNavigationRepeatSoundEffectsEnabled" -> false;
                        case "playSoundEffect", "playSoundEffectVolume",
                             "adjustSuggestedStreamVolume",
                                "adjustSuggestedStreamVolumeForUid" -> null;
                        default -> sNotImplementedHandler.invoke(proxy, method, args);
                    };
                });
    }
}
