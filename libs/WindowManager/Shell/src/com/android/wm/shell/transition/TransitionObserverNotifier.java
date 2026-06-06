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

import static android.os.Trace.TRACE_TAG_WINDOW_MANAGER;

import android.annotation.NonNull;
import android.os.IBinder;
import android.os.Trace;
import android.view.SurfaceControl;
import android.window.TransitionInfo;

import com.android.wm.shell.shared.annotations.ShellMainThread;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * Manages notifying {@link Transitions.TransitionObserver} instances of transition events.
 */
@ShellMainThread
public class TransitionObserverNotifier {
    private final List<Transitions.TransitionObserver> mObservers = new ArrayList<>();

    /** Registers an observer on the lifecycle of transitions. */
    public void addObserver(@NonNull Transitions.TransitionObserver observer) {
        mObservers.add(observer);
    }

    /** Unregisters the observer. */
    public void removeObserver(@NonNull Transitions.TransitionObserver observer) {
        mObservers.remove(observer);
    }

    /** Dumps the registered observers. */
    public void dump(@NonNull PrintWriter pw, @NonNull String prefix) {
        final String innerPrefix = prefix + "  ";
        pw.println(prefix + "Observers:");
        for (Transitions.TransitionObserver observer : mObservers) {
            pw.print(innerPrefix);
            pw.println(observer.getClass().getSimpleName());
        }
    }

    /** Notifies observers that a transition is ready. */
    public void onTransitionReady(@NonNull IBinder transition, @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startTransaction,
            @NonNull SurfaceControl.Transaction finishTransaction) {
        for (int i = 0; i < mObservers.size(); ++i) {
            final boolean useTrace = Trace.isTagEnabled(TRACE_TAG_WINDOW_MANAGER);
            if (useTrace) {
                Trace.traceBegin(TRACE_TAG_WINDOW_MANAGER,
                        mObservers.get(i).getClass().getSimpleName()
                                + "#onTransitionReady: "
                                + Transitions.transitTypeToString(info.getType()));
            }
            try {
                mObservers.get(i).onTransitionReady(
                        transition, info, startTransaction, finishTransaction);
            } finally {
                if (useTrace) {
                    Trace.traceEnd(TRACE_TAG_WINDOW_MANAGER);
                }
            }
        }
    }

    /** Notifies observers that a transition is starting. */
    public void onTransitionStarting(@NonNull IBinder transition) {
        for (int i = 0; i < mObservers.size(); ++i) {
            mObservers.get(i).onTransitionStarting(transition);
        }
    }

    /** Notifies observers that a transition was merged. */
    public void onTransitionMerged(@NonNull IBinder merged, @NonNull IBinder playing) {
        for (int i = 0; i < mObservers.size(); ++i) {
            mObservers.get(i).onTransitionMerged(merged, playing);
        }
    }

    /** Notifies observers that a transition finished. */
    public void onTransitionFinished(@NonNull IBinder transition, boolean aborted) {
        for (int i = 0; i < mObservers.size(); ++i) {
            mObservers.get(i).onTransitionFinished(transition, aborted);
        }
    }
}
