/*
 * Copyright (C) 2025 The Android Open Source Project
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
package android.app;

import android.annotation.NonNull;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.os.Binder;
import android.os.Bundle;
import android.os.Looper;
import android.platform.test.ravenwood.RavenwoodDriver;
import android.platform.test.ravenwood.RavenwoodEnvironment;
import android.platform.test.ravenwood.RavenwoodExperimentalApiChecker;
import android.platform.test.ravenwood.RavenwoodImplUtils;
import android.platform.test.ravenwood.RavenwoodUtils;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;

import com.android.ravenwood.common.RavenwoodInternalUtils;

import java.io.PrintStream;
import java.io.PrintWriter;
import java.util.Comparator;
import java.util.Map.Entry;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Experimental implementation of launching activities.
 */
@SuppressWarnings("unchecked")
public class RavenwoodActivityDriver {
    private static final String TAG = RavenwoodDriver.TAG;

    private static final RavenwoodActivityDriver sInstance = new RavenwoodActivityDriver();

    private RavenwoodActivityDriver() {
    }

    public static RavenwoodActivityDriver getInstance() {
        return sInstance;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Activity> Class<T> resolveActivityClass(Intent intent) {
        try {
            // TODO: Handle the case where the component name is null.
            return (Class<T>) Class.forName(intent.getComponent().getClassName());
        } catch (Exception e) {
            throw new RuntimeException("Failed to start an activity", e);
        }
    }

    private static ActivityInfo makeActivityInfo(
            @NonNull ApplicationInfo appInfo, @NonNull Intent intent) {
        var clazz = resolveActivityClass(intent);

        // Here's an example ActivityInfo from the launcher:
        // http://screen/Beq9oSdYSntJr5k
        ActivityInfo acti = new ActivityInfo();
        acti.applicationInfo = appInfo;
        acti.enabled = true;
        acti.exported = true;
        acti.packageName = appInfo.packageName;

        acti.labelRes = 0; // TODO
        acti.launchMode = 2; // from the example
        acti.resizeMode = 2; // from the example
        acti.flags = 0; // TODO
        acti.name = clazz.getName();

        acti.processName = appInfo.packageName;

        return acti;
    }

    private final AtomicLong mNextActivityId = RavenwoodInternalUtils.getNextIdGenerator();

    /** Activity -> Activity ID. */
    private final WeakHashMap<Activity, Long> mLiveActivities = new WeakHashMap<>();

    private Activity mFocusedActivity;

    /**
     * Instantiate an activity and driver it to the "RESUMED" state.
     */
    public <T extends Activity> T createResumedActivity(
            Intent intent,
            Bundle activityOptions // ignored for now.
    ) throws Exception {
        // We are checking the exp-api at the entry of higher level methods (like startActivity()),
        // but let's check again here just in case...
        RavenwoodExperimentalApiChecker.onExperimentalApiCalledRawMethod();

        Application app = RavenwoodAppDriver.getInstance().getApplication();
        ContextImpl appImpl = ContextImpl.getImpl(app);
        ApplicationInfo appInfo = appImpl.getApplicationInfo();
        ActivityInfo activityInfo = makeActivityInfo(appInfo, intent);
        Binder token = new Binder();
        int displayId = Display.DEFAULT_DISPLAY;

        ContextImpl activityContextImpl = ContextImpl.createActivityContext(
                appImpl.mMainThread,
                appImpl.mPackageInfo,
                activityInfo,
                token,
                displayId,
                null // overrideConfiguration
        );

        var id = mNextActivityId.getAndIncrement();
        var clazz = resolveActivityClass(intent);
        Log.i(TAG, "Activity: instantiating: id=#" + id + " class=" + clazz);
        T activity = (T) clazz.getConstructor().newInstance();
        mLiveActivities.put(activity, id);

        // Create the ActivityClientRecord and add it to ActivityThread.
        ActivityThread at = RavenwoodAppDriver.getInstance().getActivityThread();
        ActivityThread.ActivityClientRecord r = new ActivityThread.ActivityClientRecord();
        r.token = token;
        r.activity = activity;
        r.intent = intent;
        r.activityInfo = activityInfo;
        r.packageInfo = appImpl.mPackageInfo;
        ActivityThread_ravenwood.addActivity(at, token, r);

        activity.attach(
                activityContextImpl,
                appImpl.mMainThread,
                appImpl.mMainThread.mInstrumentation,
                token,
                0, // mIdent -- ??
                app,
                intent,
                activityInfo,
                "Activity title",
                null, // parent
                "embeddedID", // mEmbeddedID -- ??
                null, // lastNonConfigurationInstances
                null, // config
                "referrer",
                null, // IVoiceInteractor,
                null, // window
                null, // activityConfigCallback
                null, // assistToken
                null, // shareableActivityToken
                null // initialCallerInfoAccessToken
        );

        // ActivityController has this.
        // return create().start().postCreate(null).resume().visible().topActivityResumed(true);

        Instrumentation instrumentation = appImpl.mMainThread.mInstrumentation;

        Bundle savedInstanceState = null;
        instrumentation.callActivityOnCreate(activity, savedInstanceState);
        ActivityThread_ravenwood.setActivityState(r,
                android.app.servertransaction.ActivityLifecycleItem.ON_CREATE);

        instrumentation.callActivityOnStart(activity);
        ActivityThread_ravenwood.setActivityState(r,
                android.app.servertransaction.ActivityLifecycleItem.ON_START);

        instrumentation.callActivityOnPostCreate(activity, savedInstanceState);

        instrumentation.callActivityOnResume(activity);
        ActivityThread_ravenwood.setActivityState(r,
                android.app.servertransaction.ActivityLifecycleItem.ON_RESUME);
        // ActivityController has
        // "emulate logic of ActivityThread#handleResumeActivity"

        // Make visible -- this requires some setup, which is copied from ActivityController.
        activity.getWindow().getAttributes().type =
                WindowManager.LayoutParams.TYPE_BASE_APPLICATION;

        // b/447182552: Ravenwood can't initialize InputChannel yet.
        activity.getWindow().getAttributes().inputFeatures
                |= LayoutParams.INPUT_FEATURE_NO_INPUT_CHANNEL;
        activity.mDecor = activity.getWindow().getDecorView();
        activity.mVisibleFromServer = true;
        activity.makeVisible();

        activity.performTopResumedActivityChanged(
                true, // isTop
                "Called by Ravenwood");

        if (mFocusedActivity != null) {
            final var oldActivity = mFocusedActivity;
            RavenwoodUtils.getMainHandler().post(() -> {
                var decor = oldActivity.getWindow().peekDecorView();
                if (decor != null && decor.getViewRootImpl() != null) {
                    decor.getViewRootImpl().windowFocusChanged(false);
                }
            });
        }
        mFocusedActivity = activity;
        RavenwoodUtils.getMainHandler().post(() -> {
            var decor = activity.getWindow().getDecorView();
            if (decor != null && decor.getViewRootImpl() != null) {
                decor.getViewRootImpl().windowFocusChanged(true, View.FOCUS_UNDEFINED);
            }
            activity.dispatchEnterAnimationComplete();
        });

        Log.i(TAG, "Activity: resumed: id=#" + id + " class=" + clazz);

        if (RavenwoodEnvironment.getInstance().getBoolEnvVar("RAVENWOOD_DUMP_ACTIVITY_ON_RESUME")) {
            Log.v(TAG, dumpActivityOnMainThread("  ", activity));
        }

        return activity;
    }

    /**
     * Finish an activity.
     */
    public void finishActivity(android.os.IBinder token) {
        Log.i(TAG, "finishActivity: token=" + token);
        Runnable runnable = () -> {
            ActivityThread at = ActivityThread.currentActivityThread();
            if (at == null) {
                Log.w(TAG, "finishActivity: ActivityThread.currentActivityThread() is null");
                return;
            }
            ActivityThread.ActivityClientRecord r = at.getActivityClient(token);
            if (r != null) {
                if (mFocusedActivity == r.activity) {
                    mFocusedActivity = null;
                }
                Log.i(TAG, "finishActivity: destroying " + r.activity);
                at.handleDestroyActivity(r, true, false, "Ravenwood:finishActivity");
            } else {
                Log.w(TAG, "finishActivity: ActivityClientRecord not found for token: " + token);
            }
        };
        if (Looper.getMainLooper() == Looper.myLooper()) {
            runnable.run();
        } else {
            RavenwoodUtils.runOnMainThreadAsAsyncAndWait(runnable::run);
        }
    }


    /**
     * Dump all live activities.
     */
    public void dumpAllActivities(String prefix, PrintStream out) {
        var set = mLiveActivities.entrySet();
        if (set.isEmpty()) {
            out.println("No activities to dump.");
            return;
        }
        for (var e : set.stream()
                .sorted(Comparator.comparingLong(Entry::getValue))
                .toList()) {
            var activity = e.getKey();
            var id = e.getValue();

            out.println("Dumping activity: id=#" + id + " class=" + activity.getClass());
            out.println(dumpActivityOnMainThread(prefix, activity));
            out.println("Dumped activity: id=#" + (long) id);
        }
    }

    private static String dumpActivityOnMainThread(String prefix, Activity activity) {
        return RavenwoodImplUtils.callDumpOnMainThreadWithTimeout((pst) -> {
            var pwt = new PrintWriter(pst, true);
            activity.dump(prefix, null, pwt, null);
        }, RavenwoodEnvironment.getInstance().getDumpTimeoutSeconds() * 1000);
    }
}
