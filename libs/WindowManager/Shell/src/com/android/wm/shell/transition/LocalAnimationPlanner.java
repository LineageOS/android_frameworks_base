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

package com.android.wm.shell.transition;

import android.os.IBinder;
import android.util.Log;
import android.view.SurfaceControl;
import android.window.TransitionInfo;

import androidx.annotation.NonNull;

/**
 * Planner for handling local transitions where animations are managed entirely within the Shell.
 * This planner is used to assess and track the current state of surfaces that are animated
 * without WindowManager's direct knowledge, typically because the final destination is determined
 * dynamically (e.g., during a user drag gesture).
 */
class LocalAnimationPlanner implements ITransitionPlanner {
    private static final String TAG = "LocalAnimationPlanner";

    private final ITransitionAnimation mLocalAnimation;

    LocalAnimationPlanner(ITransitionAnimation localAnimation) {
        mLocalAnimation = localAnimation;
    }

    @Override
    public void plan(@NonNull AnimationPlan plan, @NonNull TransitionInfo fullInfo,
            @NonNull IBinder transition, @NonNull TransitionInfo plannableInfo,
            @NonNull SurfaceControl.Transaction startTransaction) {
        for (TransitionInfo.Change change : plannableInfo.getChanges()) {
            String transitionType = Transitions.transitTypeToString(plannableInfo.getType());
            Log.d(TAG, "plan: type=" + transitionType + " transition=" + transition);
            plan.setAnimation(change.getContainer(), mLocalAnimation);
        }
    }

    @NonNull
    @Override
    public String getDebugName() {
        return TAG;
    }
}
