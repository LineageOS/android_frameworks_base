/*
 * Copyright (C) 2026 The Android Open Source Project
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

import android.annotation.Hide;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

/**
 * Default implementation of {@link IProcessObserver} for which all methods are
 * no-op. Subclasses can override the selected methods they're interested in
 * handling.
 */
@Hide
@RavenwoodKeepWholeClass
public abstract class ProcessObserver extends IProcessObserver.Stub {
    @Override
    public void onProcessStarted(int pid, int processUid, int packageUid,
            String packageName, String processName) {
    }

    @Override
    public void onForegroundActivitiesChanged(int pid, int uid, boolean foregroundActivities) {
    }

    @Override
    public void onForegroundServicesChanged(int pid, int uid, int serviceTypes) {
    }

    @Override
    public void onProcessDied(int pid, int uid) {
    }
}
