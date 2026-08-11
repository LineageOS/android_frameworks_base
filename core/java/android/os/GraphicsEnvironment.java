/*
 * Copyright 2016 The Android Open Source Project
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

package android.os;

import android.annotation.Hide;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.GameManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import com.android.internal.R;
import com.android.internal.annotations.VisibleForTesting;

import dalvik.system.VMRuntime;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * GraphicsEnvironment sets up necessary properties for the graphics environment of the
 * application process.
 * GraphicsEnvironment uses a bunch of settings global variables to determine the setup,
 * the change of settings global variables will only take effect before setup() is called,
 * and any subsequent change will not impact the current running processes.
 */
@Hide
public class GraphicsEnvironment {

    private static final GraphicsEnvironment sInstance = new GraphicsEnvironment();

    /**
     * Returns the shared {@link GraphicsEnvironment} instance.
     */
    public static GraphicsEnvironment getInstance() {
        return sInstance;
    }

    private static final boolean DEBUG = false;
    private static final String TAG = "GraphicsEnvironment";
    private static final String SYSTEM_DRIVER_NAME = "system";
    private static final String SYSTEM_DRIVER_VERSION_NAME = "";
    private static final long SYSTEM_DRIVER_VERSION_CODE = 0;
    private static final String ANGLE_DRIVER_NAME = "angle";
    private static final String ANGLE_DRIVER_VERSION_NAME = "";
    private static final long ANGLE_DRIVER_VERSION_CODE = 0;

    // System properties related to updatable graphics drivers.
    private static final String PROPERTY_GFX_DRIVER_PRODUCTION = "ro.gfx.driver.0";
    private static final String PROPERTY_GFX_DRIVER_PRERELEASE = "ro.gfx.driver.1";
    private static final String PROPERTY_GFX_DRIVER_BUILD_TIME = "ro.gfx.driver_build_time";
    private static final String PROPERTY_SOC_ET = "ro.soc.et";

    /// System properties related to EGL
    private static final String PROPERTY_RO_HARDWARE_EGL = "ro.hardware.egl";

    // Metadata flags within the <application> tag in the AndroidManifest.xml file.
    private static final String METADATA_DRIVER_BUILD_TIME =
            "com.android.graphics.driver.build_time";
    private static final String METADATA_DEVELOPER_DRIVER_ENABLE =
            "com.android.graphics.developerdriver.enable";
    private static final String METADATA_INJECT_LAYERS_ENABLE =
            "com.android.graphics.injectLayers.enable";
    private static final String METADATA_ANGLE_PREFER = "com.android.graphics.driver.prefer_angle";

    private static final String UPDATABLE_DRIVER_ALLOWLIST_ALL = "*";
    private static final String UPDATABLE_DRIVER_SPHAL_LIBRARIES_FILENAME = "sphal_libraries.txt";

    private static final String ACTION_ANGLE_FOR_ANDROID = "android.app.action.ANGLE_FOR_ANDROID";
    private static final String ACTION_ANGLE_FOR_ANDROID_TOAST_MESSAGE =
            "android.app.action.ANGLE_FOR_ANDROID_TOAST_MESSAGE";
    private static final String INTENT_KEY_A4A_TOAST_MESSAGE = "A4A Toast Message";

    private static final int VULKAN_1_0 = 0x00400000;
    private static final int VULKAN_1_1 = 0x00401000;
    private static final int VULKAN_1_2 = 0x00402000;
    private static final int VULKAN_1_3 = 0x00403000;
    private static final int VULKAN_1_4 = 0x00404000;

    // Values for UPDATABLE_DRIVER_ALL_APPS
    // 0: Default (Invalid values fallback to default as well)
    // 1: All apps use updatable production driver
    // 2: All apps use updatable prerelease driver
    // 3: All apps use system graphics driver
    private static final int UPDATABLE_DRIVER_GLOBAL_OPT_IN_DEFAULT = 0;
    private static final int UPDATABLE_DRIVER_GLOBAL_OPT_IN_PRODUCTION_DRIVER = 1;
    private static final int UPDATABLE_DRIVER_GLOBAL_OPT_IN_PRERELEASE_DRIVER = 2;
    private static final int UPDATABLE_DRIVER_GLOBAL_OPT_IN_OFF = 3;

    // Values for ANGLE_GL_DRIVER_ALL_ANGLE
    private static final int ANGLE_GL_DRIVER_ALL_ANGLE_ON = 1;
    private static final int ANGLE_GL_DRIVER_ALL_ANGLE_OFF = 0;

    // Values for ANGLE_GL_DRIVER_SELECTION_VALUES
    private static final String ANGLE_GL_DRIVER_CHOICE_DEFAULT = "default";
    private static final String ANGLE_GL_DRIVER_CHOICE_ANGLE = "angle";
    private static final String ANGLE_GL_DRIVER_CHOICE_NATIVE = "native";
    private static final String SYSTEM_ANGLE_STRING = "system";

    private ClassLoader mClassLoader;
    private String mLibrarySearchPaths;
    private String mLibraryPermittedPaths;

    private int mAngleOptInIndex = -1;
    private boolean mShouldUseAngle = false;
    // b/512126823. Early initialize EGL driver to make sure any driver swap is completed before
    // app issues egl calls.
    // mForceEGLEarlyLoad is set to true when current process requests to load non DEFAULT driver:
    // ANGLE, NATIVE, or updatable driver apk. In these cases, there is a chance we need to unload
    // system default driver and then load requested driver. To prevent the race condition when app
    // still uses functions from the system default driver while the unload is happening, we force
    // the driver unload early before app issues egl calls.
    private boolean mForceEGLEarlyLoad = false;

    /**
     * Set up GraphicsEnvironment
     */
    public void setup(Context context, Bundle coreSettings) {
        final PackageManager pm = context.getPackageManager();
        final String packageName = context.getPackageName();
        final ApplicationInfo appInfoWithMetaData =
                getAppInfoWithMetadata(context, pm, packageName);

        Trace.traceBegin(Trace.TRACE_TAG_GRAPHICS, "setupGpuLayers");
        setupGpuLayers(context, coreSettings, pm, packageName, appInfoWithMetaData);
        Trace.traceEnd(Trace.TRACE_TAG_GRAPHICS);

        // Setup ANGLE and pass down ANGLE details to the C++ code
        Trace.traceBegin(Trace.TRACE_TAG_GRAPHICS, "setupAngle");
        if (setupAngle(context, coreSettings, pm, packageName, appInfoWithMetaData)) {
            mShouldUseAngle = true;
            setGpuStats(ANGLE_DRIVER_NAME, ANGLE_DRIVER_VERSION_NAME, ANGLE_DRIVER_VERSION_CODE,
                    0, packageName, getVulkanVersion(pm));
        }
        Trace.traceEnd(Trace.TRACE_TAG_GRAPHICS);

        Trace.traceBegin(Trace.TRACE_TAG_GRAPHICS, "chooseDriver");
        if (!chooseDriver(context, coreSettings, pm, packageName, appInfoWithMetaData)) {
            if (!mShouldUseAngle) {
                setGpuStats(SYSTEM_DRIVER_NAME, SYSTEM_DRIVER_VERSION_NAME,
                        SYSTEM_DRIVER_VERSION_CODE,
                        SystemProperties.getLong(PROPERTY_GFX_DRIVER_BUILD_TIME, 0),
                        packageName, getVulkanVersion(pm));
            }
        }
        Trace.traceEnd(Trace.TRACE_TAG_GRAPHICS);

        Trace.traceBegin(Trace.TRACE_TAG_GRAPHICS, "notifyGraphicsEnvironmentSetup");
        if (appInfoWithMetaData.category == ApplicationInfo.CATEGORY_GAME) {
            final GameManager gameManager = context.getSystemService(GameManager.class);
            if (gameManager != null) {
                gameManager.notifyGraphicsEnvironmentSetup();
            }
        }
        Trace.traceEnd(Trace.TRACE_TAG_GRAPHICS);

        if (android.os.Flags.earlyInitEglDriver() && mForceEGLEarlyLoad) {
            Log.v(TAG, "Early Initialize EGL");
            nativeEarlyInitEgl();
        }
    }

    /**
     * Switch the system to use ANGLE as the default GLES driver.
     */
    public void toggleAngleAsSystemDriver(boolean enabled) {
        nativeToggleAngleAsSystemDriver(enabled);
    }

    private int getVulkanVersion(PackageManager pm) {
        // PackageManager doesn't have an API to retrieve the version of a specific feature, and we
        // need to avoid retrieving all system features here and looping through them.
        if (pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_1_4)) {
            return VULKAN_1_4;
        }

        if (pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_1_3)) {
            return VULKAN_1_3;
        }

        if (pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_1_2)) {
            return VULKAN_1_2;
        }

        if (pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_1_1)) {
            return VULKAN_1_1;
        }

        if (pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, VULKAN_1_0)) {
            return VULKAN_1_0;
        }

        return 0;
    }

    /**
     * Check whether application is has set the manifest metadata for layer injection.
     */
    private boolean canInjectLayers(ApplicationInfo ai) {
        return (ai.metaData != null && ai.metaData.getBoolean(METADATA_INJECT_LAYERS_ENABLE)
                && setInjectLayersPrSetDumpable());
    }

    /**
     * Store the class loader for namespace lookup later.
     */
    public void setLayerPaths(ClassLoader classLoader,
                              String searchPaths,
                              String permittedPaths) {
        // We have to store these in the class because they are set up before we
        // have access to the Context to properly set up GraphicsEnvironment
        mClassLoader = classLoader;
	// "searchPaths" contains the normal paths of the APK
	// (i.e. explicit Vulkan layers)
        mLibrarySearchPaths = searchPaths;
	// Other than "/data/user/0/<package-name>", "permittedPaths"
	// contains the "debug paths" (i.e. implicit Vulkan layers)
        mLibraryPermittedPaths = permittedPaths;
    }

    /**
     * Returns the debug layer paths from settings.
     * Returns null if:
     *     1) The application process is not debuggable or layer injection metadata flag is not
     *        true; Or
     *     2) ENABLE_GPU_DEBUG_LAYERS is not true; Or
     *     3) Package name is not equal to GPU_DEBUG_APP.
     */
    public String getDebugLayerPathsFromSettings(
            Bundle coreSettings, IPackageManager pm, String packageName,
            ApplicationInfo ai) {
        if (!debugLayerEnabled(coreSettings, packageName, ai)) {
            return null;
        }
        Log.i(TAG, "GPU debug layers enabled for " + packageName);
        String debugLayerPaths = "";

        // Grab all debug layer apps and add to paths.
        final String gpuDebugLayerApps =
                coreSettings.getString(Settings.Global.GPU_DEBUG_LAYER_APP, "");
        if (!gpuDebugLayerApps.isEmpty()) {
            Log.i(TAG, "GPU debug layer apps: " + gpuDebugLayerApps);
            // If a colon is present, treat this as multiple apps, so Vulkan and GLES
            // layer apps can be provided at the same time.
            final String[] layerApps = gpuDebugLayerApps.split(":");
            for (int i = 0; i < layerApps.length; i++) {
                String paths = getDebugLayerAppPaths(pm, layerApps[i]);
                if (!paths.isEmpty()) {
                    // Append the path so files placed in the app's base directory will
                    // override the external path
                    debugLayerPaths += paths + File.pathSeparator;
                }
            }
        }
        return debugLayerPaths;
    }

    /**
     * Return the debug layer app's on-disk and in-APK lib directories
     */
    private String getDebugLayerAppPaths(IPackageManager pm, String packageName) {
        final ApplicationInfo appInfo;
        try {
            appInfo = pm.getApplicationInfo(packageName, PackageManager.MATCH_ALL,
                    UserHandle.myUserId());
        } catch (RemoteException e) {
            return "";
        }
        if (appInfo == null) {
            Log.w(TAG, "Debug layer app '" + packageName
                    + "' not discovered. If installed, ensure it was installed via 'adb install "
                    + "--force-queryable' or that the target app has package visibility "
                    + "restrictions lifted. See https://developer.android.com/training/package-visibility");
            return "";
        }

        final String abi = chooseAbi(appInfo);
        final StringBuilder sb = new StringBuilder();
        sb.append(appInfo.nativeLibraryDir)
            .append(File.pathSeparator)
            .append(appInfo.sourceDir)
            .append("!/lib/")
            .append(abi);
        final String paths = sb.toString();
        if (DEBUG) Log.v(TAG, "Debug layer app libs: " + paths);

        return paths;
    }

    private boolean debugLayerEnabled(Bundle coreSettings, String packageName, ApplicationInfo ai) {
        // Only enable additional debug functionality if the following conditions are met:
        // 1. App is debuggable or device is rooted or layer injection metadata flag is true
        // 2. ENABLE_GPU_DEBUG_LAYERS is true
        // 3. Package name is equal to GPU_DEBUG_APP
        if (!isDebuggable() && !canInjectLayers(ai)) {
            return false;
        }
        final int enable = coreSettings.getInt(Settings.Global.ENABLE_GPU_DEBUG_LAYERS, 0);
        if (enable == 0) {
            return false;
        }
        final String gpuDebugApp = coreSettings.getString(Settings.Global.GPU_DEBUG_APP, "");
        if (packageName == null
                || (gpuDebugApp.isEmpty() || packageName.isEmpty())
                || !gpuDebugApp.equals(packageName)) {
            return false;
        }
        return true;
    }

    /**
     * Set up layer search paths for all apps
     */
    private void setupGpuLayers(
            Context context, Bundle coreSettings, PackageManager pm, String packageName,
            ApplicationInfo ai) {
        final boolean enabled = debugLayerEnabled(coreSettings, packageName, ai);
        String layerPaths = "";
        if (enabled) {
            layerPaths = mLibraryPermittedPaths;

            final String layers = coreSettings.getString(Settings.Global.GPU_DEBUG_LAYERS);
            Log.i(TAG, "Vulkan debug layer list: " + layers);
            if (layers != null && !layers.isEmpty()) {
                setDebugLayers(layers);
            }

            final String layersGLES =
                    coreSettings.getString(Settings.Global.GPU_DEBUG_LAYERS_GLES);
            Log.i(TAG, "GLES debug layer list: " + layersGLES);
            if (layersGLES != null && !layersGLES.isEmpty()) {
                setDebugLayersGLES(layersGLES);
            }
        }

        // Include the app's lib directory in all cases
        if (layerPaths == null) {
            layerPaths = "";
        }
        if (mLibrarySearchPaths != null) {
            layerPaths += mLibrarySearchPaths;
        } else {
            mLibrarySearchPaths = "";
        }
        setLayerPaths(mClassLoader, layerPaths);
        setExplicitAndImplicitLayerPaths(mClassLoader, mLibrarySearchPaths,
                                         // In the rare event that setLayerPaths() sets
                                         // mLibraryPermittedPaths to null, pass ""
                                         (!enabled || mLibraryPermittedPaths == null)
                                         ? "" : mLibraryPermittedPaths);
    }

    private static List<String> getGlobalSettingsString(ContentResolver contentResolver,
                                                        Bundle bundle,
                                                        String globalSetting) {
        final List<String> valueList;
        final String settingsValue;

        if (bundle != null) {
            settingsValue = bundle.getString(globalSetting);
        } else {
            settingsValue = Settings.Global.getString(contentResolver, globalSetting);
        }

        if (settingsValue != null) {
            valueList = new ArrayList<>(Arrays.asList(settingsValue.split(",")));
        } else {
            valueList = new ArrayList<>();
        }

        return valueList;
    }

    private static int getPackageIndex(String packageName, List<String> packages) {
        for (int idx = 0; idx < packages.size(); idx++) {
            if (packages.get(idx).equals(packageName)) {
                return idx;
            }
        }

        return -1;
    }

    private static ApplicationInfo getAppInfoWithMetadata(Context context,
                                                          PackageManager pm, String packageName) {
        ApplicationInfo ai;
        try {
            // Get the ApplicationInfo from PackageManager so that metadata fields present.
            ai = pm.getApplicationInfo(packageName, PackageManager.GET_META_DATA);
        } catch (PackageManager.NameNotFoundException e) {
            // Unlikely to fail for applications, but in case of failure, fall back to use the
            // ApplicationInfo from context directly.
            ai = context.getApplicationInfo();
        }
        return ai;
    }

    /*
     * Determine which GLES "driver" should be used for the package, taking into account the
     * following factors (in priority order):
     *
     * 1) The semi-global switch (i.e. Settings.Global.ANGLE_GL_DRIVER_ALL_ANGLE; which is set by
     *    the "angle_gl_driver_all_angle" setting; which forces a driver for all processes that
     *    start after the Java run time is up), if it forces a choice;
     * 2) The per-application switch (i.e. Settings.Global.ANGLE_GL_DRIVER_SELECTION_PKGS and
     *    Settings.Global.ANGLE_GL_DRIVER_SELECTION_VALUES; which corresponds to the
     *    “angle_gl_driver_selection_pkgs” and “angle_gl_driver_selection_values” settings); if it
     *    forces a choice.
     * 3) The per-application ANGLE allowlist contained in the platform. This is an array of
     *    strings containing package names that should use ANGLE starting in Android 16.
     * 4) The per-application ANGLE denylist contained in the platform. This is an array of strings
     *    containing package names that should not use ANGLE. And games not in this list will
     *    default to use ANGLE.
     */
    private String queryAngleChoice(
            Context context,
            Bundle bundle,
            String packageName,
            ApplicationInfo applicationInfoWithMetaData) {
        // Make sure we have a good package name
        if (TextUtils.isEmpty(packageName)) {
            Log.v(TAG, "No package name specified; use the system driver");
            return ANGLE_GL_DRIVER_CHOICE_DEFAULT;
        }

        // Check the semi-global switch (i.e. once system has booted enough) for whether ANGLE
        // should be forced on or off for "all appplications"
        final int allUseAngle;
        if (bundle != null) {
            allUseAngle = bundle.getInt(Settings.Global.ANGLE_GL_DRIVER_ALL_ANGLE);
        } else {
            ContentResolver contentResolver = context.getContentResolver();
            allUseAngle = Settings.Global.getInt(contentResolver,
                    Settings.Global.ANGLE_GL_DRIVER_ALL_ANGLE, ANGLE_GL_DRIVER_ALL_ANGLE_OFF);
        }
        if (allUseAngle == ANGLE_GL_DRIVER_ALL_ANGLE_ON) {
            Log.v(TAG, "Turn on ANGLE for all applications.");
            return ANGLE_GL_DRIVER_CHOICE_ANGLE;
        }

        // Get the per-application settings lists
        final ContentResolver contentResolver = context.getContentResolver();
        final List<String> optInPackages = getGlobalSettingsString(
                contentResolver, bundle, Settings.Global.ANGLE_GL_DRIVER_SELECTION_PKGS);
        final List<String> optInValues = getGlobalSettingsString(
                contentResolver, bundle, Settings.Global.ANGLE_GL_DRIVER_SELECTION_VALUES);
        Log.v(TAG, "Currently set values for:");
        Log.v(TAG, "  angle_gl_driver_selection_pkgs=" + optInPackages);
        Log.v(TAG, "  angle_gl_driver_selection_values=" + optInValues);

        // Make sure we have valid settings, if any provided
        if (optInPackages.size() == optInValues.size()) {
            // See if this application is listed in the per-application settings list
            final int pkgIndex = getPackageIndex(packageName, optInPackages);
            if (pkgIndex >= 0) {
                mAngleOptInIndex = pkgIndex;

                // The application IS listed in the per-application settings list; and so use the
                // setting--choosing the current system driver if the setting is "default"
                String optInValue = optInValues.get(pkgIndex);
                Log.v(
                        TAG,
                        "ANGLE Developer option for '"
                                + packageName
                                + "' "
                                + "set to: '"
                                + optInValue
                                + "'");
                if (optInValue.equals(ANGLE_GL_DRIVER_CHOICE_ANGLE)) {
                    return ANGLE_GL_DRIVER_CHOICE_ANGLE;
                } else if (optInValue.equals(ANGLE_GL_DRIVER_CHOICE_NATIVE)) {
                    return ANGLE_GL_DRIVER_CHOICE_NATIVE;
                }
            }
            Log.v(TAG, packageName + " is not listed in per-application setting");
        } else {
            Log.e(TAG, "Global settings angle_gl_driver_selection_pkgs size does not equal to "
                    + "size of angle_gl_driver_selection_values, which will be ignored: "
                    + "number of packages: " + optInPackages.size() + ", "
                    + "number of values: " + optInValues.size());
        }

        // Check the per-device allowlist shipped in the platform
        Resources contextResource = context.getResources();
        if (contextResource == null) {
            Log.e(
                    TAG,
                    "Failed to get resources from application context, config_angleAllowList,"
                        + " config_angleDenyList, config_angleGlobalDenyList,"
                        + " config_angleForGamesEnabled will be ignored, returning DEFAULT driver"
                        + " choice as a fallback");
            return ANGLE_GL_DRIVER_CHOICE_DEFAULT;
        }
        if (SystemProperties.getInt("ro.vendor.api_level", 0) >= 202504) {
            final String[] angleAllowListPackages =
                    contextResource.getStringArray(R.array.config_angleAllowList);
            final String allowListPackageList = String.join(" ", angleAllowListPackages);
            if (DEBUG) {
                Log.v(TAG, "ANGLE allowlist from config: " + allowListPackageList);
            }
            for (String allowedPackage : angleAllowListPackages) {
                if (allowedPackage.equals(packageName)) {
                    Log.v(
                            TAG,
                            "Package name "
                                    + packageName
                                    + " is listed in config_angleAllowList, enabling ANGLE");
                    return ANGLE_GL_DRIVER_CHOICE_ANGLE;
                }
            }
        }

        // check the per-device denylist
        final String[] deviceDenylist =
                contextResource.getStringArray(R.array.config_angleDenyList);
        if (DEBUG) {
            Log.v(TAG, "ANGLE device denylist: " + Arrays.toString(deviceDenylist));
        }
        for (final String deniedPackage : deviceDenylist) {
            if (isDeniedPackageStringMatch(deniedPackage, packageName)) {
                Log.v(TAG,
                        packageName + " is listed in device ANGLE denylist, disabling ANGLE");
                return ANGLE_GL_DRIVER_CHOICE_NATIVE;
            }
        }

        final String[] globalDenylist =
                contextResource.getStringArray(R.array.config_angleGlobalDenyList);
        if (DEBUG) {
            Log.v(TAG, "ANGLE global denylist: " + Arrays.toString(globalDenylist));
        }
        for (final String deniedPackage : globalDenylist) {
            if (isDeniedPackageStringMatch(deniedPackage, packageName)) {
                Log.v(TAG,
                        packageName + " is listed in global ANGLE denylist, disabling ANGLE");
                return ANGLE_GL_DRIVER_CHOICE_NATIVE;
            }
        }

        final List<String> dynamicDenylist = getGlobalSettingsString(
                contentResolver, bundle, Settings.Global.ANGLE_DYNAMIC_DENYLIST);
        if (DEBUG) {
            Log.v(TAG, "ANGLE dynamic denylist: " + dynamicDenylist);
        }
        for (final String deniedPackage : dynamicDenylist) {
            if (isDeniedPackageStringMatch(deniedPackage, packageName)) {
                Log.v(TAG, packageName
                        + " is listed in dynamic ANGLE denylist, disabling ANGLE");
                return ANGLE_GL_DRIVER_CHOICE_NATIVE;
            }
        }
        if (applicationInfoWithMetaData.category == ApplicationInfo.CATEGORY_GAME) {
            if (SystemProperties.getInt("debug.graphics.angle.force_enable_angle_for_games",
                    0)
                    == 1) {
                // Force-enable ANGLE for games through local adb commands
                if (DEBUG) {
                    Log.v(TAG, "Force enabling ANGLE for game " + packageName
                            + " on debug.graphics.angle.force_enable_angle_for_games = 1");
                }
                return ANGLE_GL_DRIVER_CHOICE_ANGLE;
            }
            try {
                if (contextResource.getBoolean(R.bool.config_angleForGamesEnabled)) {
                    if (DEBUG) {
                        Log.v(TAG, "Enable ANGLE for game on config_angleForGamesEnabled=true");
                    }
                    return ANGLE_GL_DRIVER_CHOICE_ANGLE;
                }
            } catch (Resources.NotFoundException e) {
                if (DEBUG) {
                    Log.v(TAG, "config_angleForGamesEnabled not set");
                }
            }
        }

        if (applicationInfoWithMetaData.metaData != null
                && applicationInfoWithMetaData.metaData.getBoolean(
                METADATA_ANGLE_PREFER)) {
            if (SystemProperties.getBoolean(PROPERTY_SOC_ET, false)) {
                if (DEBUG) {
                    Log.v(TAG, "Skip enabling ANGLE for essential tier device");
                }
            } else if (ActivityManager.isLowRamDeviceStatic()) {
                if (DEBUG) {
                    Log.v(TAG, "Skip enabling ANGLE for app " + packageName
                            + " on low ram device");
                }
            } else if (SystemProperties.getInt("ro.vendor.api_level", 0) < 202604) {
                if (DEBUG) {
                    Log.v(TAG,
                            "Skip enabling ANGLE for app " + packageName
                                    + " on device where ro.vendor.api_level < 202604");
                }
            } else {
                if (DEBUG) {
                    Log.v(TAG, "Enable ANGLE for app " + packageName
                            + " on app manifest opt-in");
                }
                return ANGLE_GL_DRIVER_CHOICE_ANGLE;
            }
        }

        Log.v(TAG, "No special selections for ANGLE, returning default driver choice");
        return ANGLE_GL_DRIVER_CHOICE_DEFAULT;
    }

    // For denied package name, we currently only allow a single trailing asterisk such as
    // com.company.prefix* or com.company.pkg.*. Note that the restrictions on how long and how
    // many components the denied package name should have are not enforced here but in GTS.
    @VisibleForTesting
    static boolean isDeniedPackageStringMatch(String deniedPackage, String packageName) {
        if (!android.os.Flags.enableAngleDenylistWildcard()) {
            return deniedPackage != null && deniedPackage.equals(packageName);
        }
        if (deniedPackage == null || deniedPackage.isEmpty()
                || packageName == null || packageName.isEmpty()) {
            return false;
        }
        int len = deniedPackage.length();
        if (deniedPackage.charAt(len - 1) == '*') {
            // package name should be longer than the denied package prefix
            if (packageName.length() < len - 1) return false;
            return packageName.regionMatches(0, deniedPackage, 0, len - 1);
        } else {
            return packageName.equals(deniedPackage);
        }
    }

    /**
     * Get the ANGLE package name.
     */
    private String getAnglePackageName(PackageManager pm) {
        final Intent intent = new Intent(ACTION_ANGLE_FOR_ANDROID);

        final List<ResolveInfo> resolveInfos =
                pm.queryIntentActivities(intent, PackageManager.MATCH_SYSTEM_ONLY);
        if (resolveInfos.isEmpty()) {
            Log.v(TAG, "No ANGLE packages installed.");
            return "";
        } else if (resolveInfos.size() > 1) {
            Log.v(TAG, "Too many ANGLE packages found: " + resolveInfos.size());
            if (DEBUG) {
                for (ResolveInfo resolveInfo : resolveInfos) {
                    Log.d(TAG, "Found ANGLE package: " + resolveInfo.activityInfo.packageName);
                }
            }
            return "";
        }

        // Must be exactly 1 ANGLE PKG found to get here.
        return resolveInfos.getFirst().activityInfo.packageName;
    }

    /**
     * Check for ANGLE debug package, but only for apps that can load them.
     * An application can load ANGLE debug package if it is a debuggable application, or
     * the device is debuggable.
     */
    private String getAngleDebugPackage(Context context, Bundle coreSettings) {
        if (!isDebuggable()) {
            return "";
        }
        final String debugPackage;

        if (coreSettings != null) {
            debugPackage =
                    coreSettings.getString(Settings.Global.ANGLE_DEBUG_PACKAGE);
        } else {
            ContentResolver contentResolver = context.getContentResolver();
            debugPackage = Settings.Global.getString(contentResolver,
                    Settings.Global.ANGLE_DEBUG_PACKAGE);
        }
        if (TextUtils.isEmpty(debugPackage)) {
            return "";
        }
        return debugPackage;
    }

    /**
     * Determine whether ANGLE should be used, and if so, pass
     * down the necessary details to the C++ GraphicsEnv class via GraphicsEnv::setAngleInfo().
     * <p>
     * If ANGLE is the system driver or the various flags indicate it should be used, attempt to
     * set up ANGLE from the APK first, so the updatable libraries are used. If APK setup fails,
     * attempt to set up the system ANGLE. Return false if both fail.
     *
     * @param context - Context of the application.
     * @param bundle - Bundle of the application.
     * @param packageManager - PackageManager of the application process.
     * @param packageName - package name of the application.
     * @return true: can set up to use ANGLE successfully. false: can not set up to use ANGLE (not
     *     on allowlist, ANGLE not present, etc.)
     */
    private boolean setupAngle(
            Context context,
            Bundle bundle,
            PackageManager packageManager,
            String packageName,
            ApplicationInfo applicationInfoWithMetaData) {

        // There are three values involved in deciding whether to load ANGLE.
        // In order of precedence:
        //
        // 1. Settings choice for ANGLE
        // 2. Persist choice for EGL (persist.graphics.egl)
        // 3. Readonly choice for EGL (ro.hardware.egl)
        //
        // One complication here is, the persist choice is *only* respected when DEFAULT is chosen.
        //
        // Settings choice can be three values:
        //
        //   ANGLE_GL_DRIVER_CHOICE_ANGLE
        //   ANGLE_GL_DRIVER_CHOICE_NATIVE
        //   ANGLE_GL_DRIVER_CHOICE_DEFAULT
        //
        // If it is ANGLE
        //   - We don't care what the other choices are, we want to use ANGLE
        // If it is NATIVE
        //   - We don't care about the persist choice
        //   - We need to check readonly choice
        // If it is DEFAULT
        //   - We need to check the persist choice (if it exists)
        //   - We need to check the readonly choice
        //
        // Finally, only call nativeSetAngleInfo if readonly choice is used, and it is *not* ANGLE
        //  - This is to match expectations in Loader::open

        // Perform a number of checks to decide if we should set up ANGLE
        boolean setupANGLE = false;

        if (android.os.Flags.useQueryAngleChoice()) {
            // Check settings choice first, as the highest priority
            final String settingsChoice = queryAngleChoice(
                    context,
                    bundle,
                    packageName,
                    applicationInfoWithMetaData);

            if (settingsChoice.equals(ANGLE_GL_DRIVER_CHOICE_ANGLE)) {
                // If choice was ANGLE, we explicitly want to set it up
                setupANGLE = true;
                if (android.os.Flags.earlyInitEglDriver()) {
                    mForceEGLEarlyLoad = true;
                }

            } else if (settingsChoice.equals(ANGLE_GL_DRIVER_CHOICE_NATIVE)) {
                // If choice was NATIVE, we only check the readonly value
                setupANGLE = SystemProperties.get(PROPERTY_RO_HARDWARE_EGL)
                                    .equals(ANGLE_DRIVER_NAME);
                if (!setupANGLE) {
                    // We are using readonly choice and it is not ANGLE, inform the loader
                    nativeSetAngleInfo("", true, packageName, null);
                }
                if (android.os.Flags.earlyInitEglDriver()) {
                    mForceEGLEarlyLoad = true;
                }

            } else if (settingsChoice.equals(ANGLE_GL_DRIVER_CHOICE_DEFAULT)) {
                // If choice was DEFAULT, we need to check persist, then readonly
                final String persistChoice  = nativeGetPersistGraphicsEgl();
                if (persistChoice != null) {
                    // We have a persist choice, check it for ANGLE
                    setupANGLE = persistChoice.equals(ANGLE_DRIVER_NAME);
                } else {
                    // No persist choice, so check readonly
                    setupANGLE = SystemProperties.get(PROPERTY_RO_HARDWARE_EGL)
                                        .equals(ANGLE_DRIVER_NAME);

                    if (!android.os.Flags.doNotSetNativeDriverOptionForDefaultAngleQueryResult()) {
                        if (!setupANGLE) {
                            // We are using readonly choice and it is not ANGLE, inform the loader
                            nativeSetAngleInfo("", true, packageName, null);
                        }
                    }
                }

            } else {
                Log.v(TAG, "Unrecognized ANGLE choice: " + settingsChoice);
                return false;
            }

        } else {
            // Original code
            // TODO: Remove the else chunk when the flag is enabled
            final String eglDriverName = SystemProperties.get(PROPERTY_RO_HARDWARE_EGL);

            // The ANGLE choice only makes sense if ANGLE is not the system driver.
            if (!eglDriverName.equals(ANGLE_DRIVER_NAME)) {
                final String angleChoice = queryAngleChoice(
                        context,
                        bundle,
                        packageName,
                        applicationInfoWithMetaData);
                if (angleChoice.equals(ANGLE_GL_DRIVER_CHOICE_DEFAULT)) {
                    return false;
                }
                if (angleChoice.equals(ANGLE_GL_DRIVER_CHOICE_NATIVE)) {
                    nativeSetAngleInfo("", true, packageName, null);
                    return false;
                }
            }

            setupANGLE = true;
        }

        if (setupANGLE) {
            // If we reach here, it means either:
            // 1. system driver is not ANGLE, but ANGLE is requested.
            // 2. system driver is ANGLE, and no other driver is requested.
            // In both cases, setup ANGLE info. We attempt to setup the APK first, so
            // updated/development libraries are used if the APK is present, falling back to the
            // system libraries otherwise.
            return setupAngleFromApk(context, bundle, packageManager, packageName)
                    || setupAngleFromSystem(context, bundle, packageName);
        }

        return false;
    }

    /**
     * Attempt to set up ANGLE from the packaged apk, if the apk can be found, pass ANGLE details to
     * the C++ GraphicsEnv class.
     *
     * @param context - Context of the application.
     * @param bundle - Bundle of the application.
     * @param packageManager - PackageManager of the application process.
     * @param packageName - package name of the application.
     * @return true: can set up to use ANGLE apk.
     *         false: can not set up to use ANGLE apk (ANGLE apk not present, etc.)
     */
    private boolean setupAngleFromApk(Context context, Bundle bundle, PackageManager packageManager,
            String packageName) {
        ApplicationInfo angleInfo = null;

        // If the developer has specified a debug package over ADB, attempt to find it
        String anglePkgName = getAngleDebugPackage(context, bundle);
        if (!anglePkgName.isEmpty()) {
            Log.v(TAG, "ANGLE debug package enabled: " + anglePkgName);
            try {
                // Note the debug package does not have to be pre-installed
                angleInfo = packageManager.getApplicationInfo(anglePkgName, 0);
            } catch (PackageManager.NameNotFoundException e) {
                // If the debug package is specified but not found, abort.
                Log.v(TAG, "ANGLE debug package '" + anglePkgName + "' not installed");
                return false;
            }
        }

        if (android.os.Flags.removeSetupAngleFromSettingsApk()) {
            if (angleInfo == null) {
                Log.v(
                        TAG,
                        "No ANGLE debug package found. Loading ANGLE libraries from ANGLE Settings"
                            + " apk is deprecated in Android 17. ANGLE in system will be loaded");
                return false;
            }
        } else {
            // Otherwise, check to see if ANGLE is properly installed
            if (angleInfo == null) {
                anglePkgName = getAnglePackageName(packageManager);
                if (TextUtils.isEmpty(anglePkgName)) {
                    return false;
                }

                Log.v(TAG, "ANGLE package enabled: " + anglePkgName);
                try {
                    // Production ANGLE libraries must be pre-installed as a system app
                    angleInfo =
                            packageManager.getApplicationInfo(
                                    anglePkgName, PackageManager.MATCH_SYSTEM_ONLY);
                } catch (PackageManager.NameNotFoundException e) {
                    Log.v(TAG, "ANGLE package '" + anglePkgName + "' not installed");
                    return false;
                }
            }
        }

        final String abi = chooseAbi(angleInfo);

        // Build a path that includes installed native libs and APK
        // TODO (b/370113081): If the native libraries are not found in this path,
        // the system libraries will be loaded instead.
        // This can happen if the ANGLE APK is present,
        // but accidentally packaged without native libraries.
        // TBD if this should fail instead of falling back to the system version.
        final String paths = angleInfo.nativeLibraryDir
                + File.pathSeparator
                + angleInfo.sourceDir
                + "!/lib/"
                + abi;

        if (DEBUG) {
            Log.d(TAG, "ANGLE package libs: " + paths);
        }

        // If we make it to here, ANGLE apk will be used.  Call nativeSetAngleInfo() with the
        // application package name and ANGLE features to use.
        final String[] features = getAngleEglFeatures(context, bundle);
        nativeSetAngleInfo(paths, false, packageName, features);

        return true;
    }

    /**
     * Set up ANGLE from system.
     *
     * @param context - Context of the application.
     * @param bundle - Bundle of the application.
     * @param packageName - package name of the application.
     * @return true: can set up to use system ANGLE.
     *         false: can not set up to use system ANGLE because it doesn't exist.
     */
    private boolean setupAngleFromSystem(Context context, Bundle bundle, String packageName) {
        // System ANGLE always exists, call nativeSetAngleInfo() with the application package
        // name and ANGLE features to use.
        final String[] features = getAngleEglFeatures(context, bundle);
        nativeSetAngleInfo(SYSTEM_ANGLE_STRING, false, packageName, features);
        return true;
    }

    /**
     * Determine if the "ANGLE In Use" dialog box should be shown.
     */
    private boolean shouldShowAngleInUseDialogBox(Context context) {
        try {
            ContentResolver contentResolver = context.getContentResolver();
            final int showDialogBox = Settings.Global.getInt(contentResolver,
                    Settings.Global.SHOW_ANGLE_IN_USE_DIALOG_BOX);

            return (showDialogBox == 1);
        } catch (Settings.SettingNotFoundException | SecurityException e) {
            // Do nothing and move on
        }

        // No setting, so assume false
        return false;
    }

    /**
     * Show the ANGLE in use dialog box.
     * The ANGLE in use dialog box will show up as long as the application
     * should use ANGLE. It does not mean the application has successfully
     * loaded ANGLE because this check happens before the loading completes.
     * @param context
     */
    public void showAngleInUseDialogBox(Context context) {
        if (!mShouldUseAngle) {
            return;
        }

        if (!shouldShowAngleInUseDialogBox(context)) {
            return;
        }

        final Intent intent = new Intent(ACTION_ANGLE_FOR_ANDROID_TOAST_MESSAGE);
        final String anglePkg = getAnglePackageName(context.getPackageManager());
        if (anglePkg.isEmpty()) {
            return;
        }
        intent.setPackage(anglePkg);

        context.sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                final Bundle results = getResultExtras(true);

                final String toastMsg = results.getString(INTENT_KEY_A4A_TOAST_MESSAGE);
                final Toast toast = Toast.makeText(context, toastMsg, Toast.LENGTH_LONG);
                toast.show();
            }
        }, null, Activity.RESULT_OK, null, null);
    }

    private String[] getAngleEglFeatures(Context context, Bundle coreSettings) {
        if (mAngleOptInIndex < 0) {
            return null;
        }

        final List<String> featuresLists = getGlobalSettingsString(
                context.getContentResolver(), coreSettings, Settings.Global.ANGLE_EGL_FEATURES);
        if (featuresLists.size() <= mAngleOptInIndex) {
            return null;
        }
        return featuresLists.get(mAngleOptInIndex).split(":");
    }

    /**
     * Return the driver package name to use. Return null for system driver.
     */
    private String chooseDriverInternal(Bundle coreSettings, ApplicationInfo ai) {
        final String productionDriver = SystemProperties.get(PROPERTY_GFX_DRIVER_PRODUCTION);
        final boolean hasProductionDriver = productionDriver != null && !productionDriver.isEmpty();

        final String prereleaseDriver = SystemProperties.get(PROPERTY_GFX_DRIVER_PRERELEASE);
        final boolean hasPrereleaseDriver = prereleaseDriver != null && !prereleaseDriver.isEmpty();

        if (!hasProductionDriver && !hasPrereleaseDriver) {
            Log.v(TAG, "Neither updatable production driver nor prerelease driver is supported.");
            return null;
        }

        // To minimize risk of driver updates crippling the device beyond user repair, never use the
        // updatable drivers for privileged or non-updated system apps. Presumably pre-installed
        // apps were tested thoroughly with the system driver.
        if (ai.isPrivilegedApp() || (ai.isSystemApp() && !ai.isUpdatedSystemApp())) {
            if (DEBUG) {
                Log.v(TAG,
                        "Ignore updatable driver package for privileged/non-updated system app.");
            }
            return null;
        }

        final boolean enablePrereleaseDriver =
                (ai.metaData != null && ai.metaData.getBoolean(METADATA_DEVELOPER_DRIVER_ENABLE))
                || isDebuggable();

        // Priority of updatable driver settings on confliction (Higher priority comes first):
        // 1. UPDATABLE_DRIVER_ALL_APPS
        // 2. UPDATABLE_DRIVER_PRODUCTION_OPT_OUT_APPS
        // 3. UPDATABLE_DRIVER_PRERELEASE_OPT_IN_APPS
        // 4. UPDATABLE_DRIVER_PRODUCTION_OPT_IN_APPS
        // 5. UPDATABLE_DRIVER_PRODUCTION_DENYLIST
        // 6. UPDATABLE_DRIVER_PRODUCTION_ALLOWLIST
        switch (coreSettings.getInt(Settings.Global.UPDATABLE_DRIVER_ALL_APPS, 0)) {
            case UPDATABLE_DRIVER_GLOBAL_OPT_IN_OFF:
                Log.v(TAG, "The updatable driver is turned off on this device.");
                return null;
            case UPDATABLE_DRIVER_GLOBAL_OPT_IN_PRODUCTION_DRIVER:
                Log.v(TAG, "All apps opt in to use updatable production driver.");
                return hasProductionDriver ? productionDriver : null;
            case UPDATABLE_DRIVER_GLOBAL_OPT_IN_PRERELEASE_DRIVER:
                Log.v(TAG, "All apps opt in to use updatable prerelease driver.");
                return hasPrereleaseDriver && enablePrereleaseDriver ? prereleaseDriver : null;
            case UPDATABLE_DRIVER_GLOBAL_OPT_IN_DEFAULT:
            default:
                break;
        }

        final String appPackageName = ai.packageName;
        if (getGlobalSettingsString(null, coreSettings,
                                    Settings.Global.UPDATABLE_DRIVER_PRODUCTION_OPT_OUT_APPS)
                        .contains(appPackageName)) {
            Log.v(TAG, "App opts out for updatable production driver.");
            return null;
        }

        if (getGlobalSettingsString(
                    null, coreSettings, Settings.Global.UPDATABLE_DRIVER_PRERELEASE_OPT_IN_APPS)
                        .contains(appPackageName)) {
            Log.v(TAG, "App opts in for updatable prerelease driver.");
            return hasPrereleaseDriver && enablePrereleaseDriver ? prereleaseDriver : null;
        }

        // Early return here since the rest logic is only for updatable production Driver.
        if (!hasProductionDriver) {
            Log.v(TAG, "Updatable production driver is not supported on the device.");
            return null;
        }

        final boolean isOptIn =
                getGlobalSettingsString(null, coreSettings,
                                        Settings.Global.UPDATABLE_DRIVER_PRODUCTION_OPT_IN_APPS)
                        .contains(appPackageName);
        final List<String> allowlist =
                getGlobalSettingsString(null, coreSettings,
                                        Settings.Global.UPDATABLE_DRIVER_PRODUCTION_ALLOWLIST);
        if (!isOptIn && allowlist.indexOf(UPDATABLE_DRIVER_ALLOWLIST_ALL) != 0
                && !allowlist.contains(appPackageName)) {
            Log.v(TAG, "App is not on the allowlist for updatable production driver.");
            return null;
        }

        // If the application is not opted-in, then check whether it's on the denylist,
        // terminate early if it's on the denylist and fallback to system driver.
        if (!isOptIn
                && getGlobalSettingsString(
                        null, coreSettings, Settings.Global.UPDATABLE_DRIVER_PRODUCTION_DENYLIST)
                           .contains(appPackageName)) {
            Log.v(TAG, "App is on the denylist for updatable production driver.");
            return null;
        }

        return productionDriver;
    }

    /**
     * Choose whether the current process should use the builtin or an updated driver.
     */
    private boolean chooseDriver(
            Context context, Bundle coreSettings, PackageManager pm, String packageName,
            ApplicationInfo ai) {
        final String driverPackageName = chooseDriverInternal(coreSettings, ai);
        if (driverPackageName == null) {
            return false;
        }

        final PackageInfo driverPackageInfo;
        try {
            driverPackageInfo = pm.getPackageInfo(driverPackageName,
                    PackageManager.MATCH_SYSTEM_ONLY | PackageManager.GET_META_DATA);
        } catch (PackageManager.NameNotFoundException e) {
            Log.w(TAG, "updatable driver package '" + driverPackageName + "' not installed");
            return false;
        }

        // O drivers are restricted to the sphal linker namespace, so don't try to use
        // packages unless they declare they're compatible with that restriction.
        final ApplicationInfo driverAppInfo = driverPackageInfo.applicationInfo;
        if (driverAppInfo.targetSdkVersion < Build.VERSION_CODES.O) {
            if (DEBUG) {
                Log.w(TAG, "updatable driver package is not compatible with O");
            }
            return false;
        }

        final String abi = chooseAbi(driverAppInfo);
        if (abi == null) {
            if (DEBUG) {
                // This is the normal case for the pre-installed empty driver package, don't spam
                if (driverAppInfo.isUpdatedSystemApp()) {
                    Log.w(TAG, "Updatable driver package has no compatible native libraries");
                }
            }
            return false;
        }

        final StringBuilder sb = new StringBuilder();
        sb.append(driverAppInfo.nativeLibraryDir)
          .append(File.pathSeparator);
        sb.append(driverAppInfo.sourceDir)
          .append("!/lib/")
          .append(abi);
        final String paths = sb.toString();
        final String sphalLibraries = getSphalLibraries(context, driverPackageName);
        Log.v(TAG, "Updatable driver package search path: " + paths
                + ", required sphal libraries: " + sphalLibraries);
        setDriverPathAndSphalLibraries(paths, sphalLibraries);

        if (driverAppInfo.metaData == null) {
            throw new NullPointerException("apk's meta-data cannot be null");
        }

        String driverBuildTime = driverAppInfo.metaData.getString(METADATA_DRIVER_BUILD_TIME);
        if (driverBuildTime == null || driverBuildTime.length() <= 1) {
            Log.w(TAG, "com.android.graphics.driver.build_time is not set");
            driverBuildTime = "L0";
        }
        // driver_build_time in the meta-data is in "L<Unix epoch timestamp>" format. e.g. L123456.
        // Long.parseLong will throw if the meta-data "driver_build_time" is not set properly.
        setGpuStats(driverPackageName, driverPackageInfo.versionName, driverAppInfo.longVersionCode,
                Long.parseLong(driverBuildTime.substring(1)), packageName, 0);

        if (android.os.Flags.earlyInitEglDriver()) {
            mForceEGLEarlyLoad = true;
        }
        return true;
    }

    private static String chooseAbi(ApplicationInfo ai) {
        final String isa = VMRuntime.getCurrentInstructionSet();
        if (ai.primaryCpuAbi != null &&
                isa.equals(VMRuntime.getInstructionSet(ai.primaryCpuAbi))) {
            return ai.primaryCpuAbi;
        }
        if (ai.secondaryCpuAbi != null &&
                isa.equals(VMRuntime.getInstructionSet(ai.secondaryCpuAbi))) {
            return ai.secondaryCpuAbi;
        }
        return null;
    }

    private String getSphalLibraries(Context context, String driverPackageName) {
        try {
            final Context driverContext =
                    context.createPackageContext(driverPackageName, Context.CONTEXT_RESTRICTED);
            final BufferedReader reader = new BufferedReader(new InputStreamReader(
                    driverContext.getAssets().open(UPDATABLE_DRIVER_SPHAL_LIBRARIES_FILENAME)));
            final ArrayList<String> assetStrings = new ArrayList<>();
            for (String assetString; (assetString = reader.readLine()) != null;) {
                assetStrings.add(assetString);
            }
            return String.join(":", assetStrings);
        } catch (PackageManager.NameNotFoundException e) {
            if (DEBUG) {
                Log.w(TAG, "Driver package '" + driverPackageName + "' not installed");
            }
        } catch (IOException e) {
            if (DEBUG) {
                Log.w(TAG, "Failed to load '" + UPDATABLE_DRIVER_SPHAL_LIBRARIES_FILENAME + "'");
            }
        }
        return "";
    }

    private static native boolean isDebuggable();
    private static native void setLayerPaths(ClassLoader classLoader, String layerPaths);
    private static native void setExplicitAndImplicitLayerPaths(ClassLoader classLoader,
            String searchPaths, String permittedPaths);
    private static native void setDebugLayers(String layers);
    private static native void setDebugLayersGLES(String layers);
    private static native void setDriverPathAndSphalLibraries(String path, String sphalLibraries);
    private static native void setGpuStats(String driverPackageName, String driverVersionName,
            long driverVersionCode, long driverBuildTime, String appPackageName, int vulkanVersion);
    private static native void nativeSetAngleInfo(String path, boolean useNativeDriver,
            String packageName, String[] features);
    private static native boolean setInjectLayersPrSetDumpable();
    private static native void nativeToggleAngleAsSystemDriver(boolean enabled);
    private static native String nativeGetPersistGraphicsEgl();

    /**
     * Hint for GraphicsEnvironment that an activity is launching on the process.
     * Then the app process is allowed to send stats to GpuStats module.
     */
    public static native void hintActivityLaunch();
    private static native void nativeEarlyInitEgl();
}
