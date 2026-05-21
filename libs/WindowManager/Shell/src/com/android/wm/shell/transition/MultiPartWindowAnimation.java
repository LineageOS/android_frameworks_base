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

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.annotation.NonNull;
import android.util.ArraySet;

import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.annotations.ShellAnimationThread;
import com.android.wm.shell.shared.annotations.ShellMainThread;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A {@link WindowAnimation} that coordinates multiple animations.
 */
class MultiPartWindowAnimation extends WindowAnimation {
    private final Set<Animator> mFinished = new ArraySet<>();
    private final List<Animator> mAnimators;
    private final List<Consumer<WindowAnimation>> mFinishCallbacks = new ArrayList<>();

    @ShellMainThread
    MultiPartWindowAnimation(@NonNull WindowAnimation main,
            @NonNull List<Animator> siblings, @NonNull ShellExecutor mainExecutor) {
        super(main.mChange, main.getCornerRadius(), main.getAnimation(), main.getAnimator(),
                main.mAnimatingSurfaceControl, main.mAdapter);
        var allAnimators = new ArrayList<Animator>();
        allAnimators.add(main.getAnimator());
        allAnimators.addAll(siblings);
        mAnimators = List.copyOf(allAnimators);
        registerAnimatorListenerAdapter(mainExecutor);
    }

    @ShellAnimationThread
    @Override
    public void cancelRemoveListeners() {
        for (int k = 0; k < mAnimators.size(); ++k) {
            mAnimators.get(k).removeAllListeners();
            mAnimators.get(k).cancel();
        }
    }

    @ShellMainThread
    @Override
    public void addFinishCallback(@NonNull Consumer<WindowAnimation> finishCallback,
            @NonNull ShellExecutor mainExecutor) {
        if (mAnimators.isEmpty()) {
            mainExecutor.executeDelayed(() -> finishCallback.accept(this), 0);
            return;
        }
        mFinishCallbacks.add(finishCallback);
    }

    private void registerAnimatorListenerAdapter(@NonNull ShellExecutor mainExecutor) {
        final AnimatorListenerAdapter listener = new AnimatorListenerAdapter() {
            @ShellMainThread
            @Override
            public void onAnimationEnd(Animator animation) {
                if (mFinished.add(animation) && mFinished.size() == mAnimators.size()) {
                    mainExecutor.execute(() -> {
                        for (int i = 0; i < mFinishCallbacks.size(); ++i) {
                            mFinishCallbacks.get(i).accept(MultiPartWindowAnimation.this);
                        }
                    });
                }
            }

            @ShellMainThread
            @Override
            public void onAnimationCancel(Animator animation) {
                onAnimationEnd(animation);
            }
        };

        for (int i = 0; i < mAnimators.size(); i++) {
            final Animator anim = mAnimators.get(i);
            anim.addListener(listener);
        }
    }

    @ShellAnimationThread
    @Override
    public void start() {
        mAnimators.forEach(Animator::start);
    }

    @ShellAnimationThread
    @Override
    public void end() {
        for (int k = 0; k < mAnimators.size(); k++) {
            var anim = mAnimators.get(k);
            if (!mFinished.contains(anim)) {
                anim.end();
            }
        }
    }
}
