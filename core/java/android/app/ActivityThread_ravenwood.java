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

import static org.junit.Assert.assertEquals;

import android.os.Looper;

/**
 * Inject Ravenwood methods to {@link ActivityThread}.
 *
 * TODO: Move the initialization logic from {@link RavenwoodAppDriver} to this class.
 * TODO: Port more initialization logic from {@link ActivityThread}.
 */
public final class ActivityThread_ravenwood {
    private ActivityThread_ravenwood() {
    }

    /**
     * Create a new instance, and also set it to sCurrentActivityThread.
     * @return
     */
    public static ActivityThread createInstance() {
        // This must be called on the main thread.
        assertEquals(Looper.getMainLooper().getThread(), Thread.currentThread());
        final var at = new ActivityThread();

        ActivityThread.staticInitForRavenwood(at);

        return at;
    }

    public static void addActivity(ActivityThread at, android.os.IBinder token,
            ActivityThread.ActivityClientRecord r) {
        at.mActivities.put(token, r);
    }

    public static void removeActivity(ActivityThread at, android.os.IBinder token) {
        at.mActivities.remove(token);
    }

    public static void setActivityState(ActivityThread.ActivityClientRecord r, int state) {
        r.setState(state);
    }
}
