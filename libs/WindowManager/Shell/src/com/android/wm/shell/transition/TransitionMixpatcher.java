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

import static android.view.WindowManager.TRANSIT_SLEEP;
import static android.window.TransitionInfo.FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY;
import static android.window.TransitionInfo.FLAG_IS_BEHIND_STARTING_WINDOW;
import static android.window.TransitionInfo.FLAG_NO_ANIMATION;

import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_MIXPATCHER;
import static com.android.wm.shell.transition.Transitions.transitTypeToString;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Binder;
import android.os.IBinder;
import android.util.ArrayMap;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.window.TransitionInfo;
import android.window.WindowAnimationState;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import com.android.internal.protolog.ProtoLog;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.keyguard.KeyguardTransitionHandler;
import com.android.wm.shell.keyguard.KeyguardTransitionPlanner;
import com.android.wm.shell.shared.TransitionUtil;
import com.android.wm.shell.shared.annotations.ShellMainThread;

import java.io.PrintWriter;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Modular dispatcher/mixer for transition animations.
 *
 * It manages the shell-side lifecycle of a transition and handles mixing and sequencing of their
 * components among multiple shell-defined {@link ITransitionAnimation} implementations.
 *
 * The mixpatching approach is based on the following interfaces:
 *  * {@link ITransitionAnimation} - animates a set of containers from a provided start state. Also
 *                                   handles detaching containers from itself (providing a snapshot
 *                                   of their animating state). An animation is tied to a single
 *                                   Transition.
 *  * {@link ITransitionPlanner} - given a {@link TransitionInfo}, plans out which changes should
 *                                 be animated by which {@link ITransitionAnimation}s.
 *
 * The dispatch/mixing works like this:
 *  1. When a transition is ready, ask a prioritized list of {@link ITransitionPlanner}s how to
 *     assign the transition's containers to a set of *NEW* {@link ITransitionAnimation}s. Each
 *     planner may also add extra instructions to detach a container from its "rest" state.
 *  2. Any containers assigned by one {@link ITransitionPlanner} are removed from the set of
 *     unplanned changes before tapping the next planner. Eventually, there should be no unplanned
 *     changes left (meaning all containers have been assigned to animtaions).
 *  3. All the containers that are already animating are detached from their current animations so
 *     they can be transferred over to their new ones (while recording their animating state).
 *  4. The new animations are all started from the current animation states.
 *
 * The shell-side lifecycle of a transition has the following stages:
 *  1. Pending: Shell asked WM to make changes. Wait for WM to notify that it is ready.
 *  2. Dispatch: The transition is ready. Figure out who is playing what part of the transition.
 *  3. Transfer: If some parts were already animating, transfer those parts to the new animation.
 *  4. Playing: Start all the animations and wait for them to finish.
 *  5. Finished: animations are finished, wait until idle and then report back to WM in order.
 *
 */
public class TransitionMixpatcher {
    static final String TAG = "TransitionMixpatcher";

    static final int DETACH_TIMEOUT_MS = 400;
    static final int ANIM_TIMEOUT_SYNC_MS = 100;

    private static class TransitionState {
        @NonNull final IBinder mTransition;
        int mDebugId = -1;

        /** Toggle to check if LegacyPlanner took the transition. */
        @Nullable ITransitionPlanner mUnDispatchLegacyPlanner = null;

        /** Backup of the startT to prevent it from being cleared during legacy finish.*/
        @Nullable SurfaceControl.Transaction mLegacyStartT = null;

        /** List of planners that are interested in the result of this specific transition. */
        List<ITransitionPlanner> mInterest = null;

        /** Transaction to apply right before starting animation. */
        SurfaceControl.Transaction mStartT;

        /** The full information containing all changes that WM made. */
        TransitionInfo mBaseInfo;

        /**
         * Information needed to start all the animations. Used during dispatch and transfer.
         * Becomes {@code null} once the animations have started.
         */
        @Nullable AnimationPlan mPlan;

        /** List of the animations currently playing for this transition. */
        final ArrayList<ITransitionAnimation> mAnimations = new ArrayList<>();

        /**
         * Transaction to apply after all animations have ended. This restores surface state and
         * hierarchy to their "resting" state.
         */
        SurfaceControl.Transaction mFinishT;

        /** Collects all the surfaces that need to be released when transition is finished. */
        final ArrayList<SurfaceControl> mCleanupSurfaces = new ArrayList<>();

        /** Flag to track if this transition is entirely a Shell-side local animation. */
        boolean mIsLocalAnimOnly = false;

        /** Flag indicating that this transition has been force-ended (eg. by sleep). */
        boolean mForceEnded = false;

        TransitionState(@NonNull IBinder transition) {
            mTransition = transition;
        }
    }

    private static class AnimatingContainer {
        @NonNull final WindowContainerToken mContainer;
        @NonNull
        ITransitionAnimation mAnimation;

        AnimatingContainer(@NonNull WindowContainerToken container,
                @NonNull ITransitionAnimation animation) {
            mContainer = container;
            mAnimation = animation;
        }
    }

    final ShellTaskOrganizer mOrganizer;
    final ShellExecutor mMainExecutor;

    /**
     * List of planners. This is checked "backwards" -- planners added later are
     * considered "more-specific" and thus higher priority.
     */
    final ArrayList<ITransitionPlanner> mPlanners = new ArrayList<>();

    /** Token for tracking "sleep" as part of a transition. */
    final WindowContainerToken mSleepProxy = WindowContainerToken.createProxy("SleepProxy");

    /**
     * Currently flushing sync/sleep transition. All transitions prior to this will be ended early
     * and then force-finished if ending takes too long.
     */
    @Nullable private IBinder mActiveSleep = null;

    /**
     * Hard-coded "prefix" planners for special-case handling. These are hard-coded because
     * they have specific interactions with the transition dispatch process.
     */
    private final ITransitionPlanner mInvisiblesPlanner = new InvisiblesPlanner();
    private final KeyguardTransitionPlanner mKeyguardPlanner;
    private ITransitionPlanner mExplicitRemotePrePlanner;
    private ITransitionPlanner mHierarchyObserverPlanner;
    private final SleepPlanner mSleepPlanner = new SleepPlanner();

    /** List of currently-animating containers. */
    private final ArrayList<AnimatingContainer> mContainers = new ArrayList<>();

    /** List of transitions which have been sent to WM and are waiting to become ready. */
    private final ArrayList<TransitionState> mPending = new ArrayList<>();

    /**
     * Ordered list of all transitions which WM has processed and reported as ready. Transitions
     * remain in this list for the duration of their "shell-side lifecycle" -- until they have
     * been reported as finished to WM (via {@link ShellTaskOrganizer#finishTransition}).
     */
    private final ArrayList<TransitionState> mReadyOrder = new ArrayList<>();

    /**
     * Transitions which are ready but are waiting to be dispatched. This happens while an async
     * animation transfer is ongoing.
     */
    private final ArrayList<TransitionState> mDispatchQueue = new ArrayList<>();

    /**
     * The transition that is waiting for all of its containers to be detached from prior
     * animations.
     */
    private TransitionState mTransferring = null;

    /** List of transition animations that are currently animating. */
    private final ArrayList<TransitionState> mPlaying = new ArrayList<>();

    /** List of all transitions which are finished (in order) but have not yet reported to WM. */
    private final ArrayList<TransitionState> mFinished = new ArrayList<>();

    /** List of {@link Runnable} instances to run when the last active transition has finished. */
    private final ArrayList<Runnable> mRunWhenIdleQueue = new ArrayList<>();

    /** Notifier for {@link Transitions.TransitionObserver} on transition lifecycle events. */
    private final TransitionObserverNotifier mObserverNotifier = new TransitionObserverNotifier();

    private float mAnimScaleSetting = 1.0f;

    /**
     * The next ID to use for a local animation. These are negative to distinguish them
     * from Window Manager transition IDs
     */
    private int mNextLocalAnimationDebugId = -1;

    Supplier<SurfaceControl.Transaction> mTransactionSupplier =
            SurfaceControl.Transaction::new;

    /**
     * Set when calling animation impls so that we can detect when callbacks are synchronously
     * re-entrant (used to prevent lifecycle interruptions upon synchronous finish).
     */
    private boolean mReEntrantAnim = false;

    /**
     * Set when calling plan impls so we can detect and then crash if a user accidentally tries to
     * finish an animation during planning.
     */
    private boolean mReEntrantPlan = false;

    void setAnimScaleSetting(float scale) {
        mAnimScaleSetting = scale;
    }

    TransitionMixpatcher(@NonNull ShellTaskOrganizer organizer,
            @NonNull ShellExecutor mainExecutor) {
        mOrganizer = organizer;
        mMainExecutor = mainExecutor;
        mKeyguardPlanner = new KeyguardTransitionPlanner(mainExecutor);
    }

    void setKeyguardTransitionHandler(KeyguardTransitionHandler handler) {
        mKeyguardPlanner.setHandler(handler);
    }

    /**
     * Used for the legacy dispatcher to hook into the pre-distribute stage. Using this means
     * that {@param prePlanner} is expected to handle all the prefix transitions like
     * sleep/keyguard.
     *
     * @deprecated as this is only intended to be used during migration.
     */
    @Deprecated
    void overridePrePlanner(@NonNull ITransitionPlanner prePlanner) {
        mExplicitRemotePrePlanner = prePlanner;
    }

    /**
     * Only to be used by the container hierarchy. This adds the given planner to mixpatcher to
     * allow it to observe all transitions.
     */
    public void setHierarchyObserverPlanner(@NonNull ITransitionPlanner planner) {
        mHierarchyObserverPlanner = planner;
    }

    /**
     * Used for marking that the legacy planner did not find a TransitionHandler
     * to take the transition.
     */
    public void setLegacySkipped(@NonNull IBinder transition,
            @NonNull ITransitionPlanner legacyPlanner,
            @NonNull SurfaceControl.Transaction startTransaction) {
        TransitionState ts = getKnownTransition(transition);
        ts.mUnDispatchLegacyPlanner = legacyPlanner;
        ts.mLegacyStartT = new SurfaceControl.Transaction();
        ts.mLegacyStartT.merge(startTransaction);
    }

    private static int findTransition(@NonNull IBinder transition,
            @NonNull ArrayList<TransitionState> list) {
        for (int i = 0; i < list.size(); ++i) {
            if (list.get(i).mTransition == transition) {
                return i;
            }
        }
        return -1;
    }

    private static TransitionState takeTransition(@NonNull IBinder transition,
            @NonNull ArrayList<TransitionState> list) {
        int idx = findTransition(transition, list);
        return idx >= 0 ? list.remove(idx) : null;
    }

    private TransitionState getKnownTransition(@NonNull IBinder transition) {
        int idx = findTransition(transition, mReadyOrder);
        if (idx >= 0) {
            return mReadyOrder.get(idx);
        }
        idx = findTransition(transition, mPending);
        if (idx >= 0) {
            return mPending.get(idx);
        }
        throw new IllegalArgumentException("Transition " + transition + " can't be found");
    }

    private int findAnimatingContainer(@NonNull WindowContainerToken token) {
        for (int i = 0; i < mContainers.size(); ++i) {
            if (mContainers.get(i).mContainer.equals(token)) {
                return i;
            }
        }
        return -1;
    }

    private int findTransitionPlaying(@NonNull ITransitionAnimation animation) {
        for (int i = 0; i < mPlaying.size(); ++i) {
            if (mPlaying.get(i).mAnimations.contains(animation)) {
                return i;
            }
        }
        return -1;
    }

    /** Whether {@code transition} was ready at or before {@code by}. */
    private boolean wasReadyBefore(@NonNull IBinder transition, @NonNull IBinder by) {
        for (int i = 0; i < mReadyOrder.size(); ++i) {
            if (mReadyOrder.get(i).mTransition == by) {
                return false;
            } else if (mReadyOrder.get(i).mTransition == transition) {
                return true;
            }
        }
        throw new IllegalArgumentException("Neither " + transition + " or " + by
                + " found in mReadyOrder");
    }

    private boolean shouldFlush(@NonNull IBinder transition) {
        if (mActiveSleep == null) return false;
        return transition == mActiveSleep || wasReadyBefore(transition, mActiveSleep);
    }

    /**
     * Start a new or requested transition.
     *
     * @param transition If non-null, starts a transition requested by WM (via
     *                   @{link ITransitionPlayer#requestStartTransition})
     * @param interest An optional list of planners that should have first dibs (in order) at
     *                 planning the transition's animation
     * @return The started transition's token (same as {@param transition} if it was not-null)
     */
    @NonNull
    IBinder startTransition(@Nullable IBinder transition, @WindowManager.TransitionType int type,
            @Nullable WindowContainerTransaction wct,
            @Nullable List<ITransitionPlanner> interest) {
        ProtoLog.v(WM_SHELL_MIXPATCHER, "startTransition| %s type=%s wct=%s interest=%s",
                transition, transitTypeToString(type), wct, interest);
        final TransitionState pt;
        if (transition == null) {
            final IBinder newTransit = mOrganizer.startNewTransition(type, wct);
            pt = new TransitionState(newTransit);
        } else {
            mOrganizer.startTransition(transition, wct);
            pt = new TransitionState(transition);
        }
        pt.mInterest = interest;
        mPending.add(pt);
        return pt.mTransition;
    }

    /**
     * Starts a local animation entirely within the Shell, bypassing the Window Manager,
     * and using a specific TransitionAnimation through the LocalAnimationPlanner.
     *
     * @param info      The info containing leashes and changes for the transition.
     * @param animation The animation to play for all changes, if null, then the resolution of the
     *                  animation will follow normal transitions (via the registered planners).
     */
    public IBinder startLocalAnimation(@NonNull TransitionInfo info,
            @Nullable ITransitionAnimation animation) {
        mMainExecutor.assertCurrentThread();

        // Synthesize a local token since WM is not involved in this lifecycle.
        final IBinder token = new Binder("LocalAnimation");
        final TransitionState state = new TransitionState(token);
        final String animDebugId = animation != null ? animation.getDebugId() : "Unspecified";
        // Set unique negative ID for local animations
        info.setDebugId(mNextLocalAnimationDebugId);
        mNextLocalAnimationDebugId--;
        ProtoLog.v(WM_SHELL_MIXPATCHER, "startLocalAnimation #%d: Synthesized token=%s, "
                + "direct animation=%s", info.getDebugId(), token, animDebugId);
        if (animation != null) {
            state.mInterest = List.of(new LocalAnimationPlanner(animation));
        }
        state.mIsLocalAnimOnly = true;
        mPending.add(state);
        mMainExecutor.executeDelayed(() -> {
            SurfaceControl.Transaction startT = mTransactionSupplier.get();
            SurfaceControl.Transaction finishT = mTransactionSupplier.get();
            onTransitionReady(token, info, startT, finishT);
        }, 0);
        return token;
    }

    void onTransitionReady(@NonNull IBinder transition, @NonNull TransitionInfo info,
            @NonNull SurfaceControl.Transaction startT,
            @NonNull SurfaceControl.Transaction finishT) {
        ProtoLog.v(WM_SHELL_MIXPATCHER, "onTransitionReady| %s info=%s", transition, info);
        mObserverNotifier.onTransitionReady(transition, info, startT, finishT);
        TransitionState state = takeTransition(transition, mPending);
        if (state == null) {
            if (findTransition(transition, mReadyOrder) >= 0) {
                Log.wtf(TAG, "Trying to re-dispatch a transition that is no-longer pending #"
                        + info.getDebugId() + " " + transition);
            } else {
                Log.wtf(TAG, "Trying to dispatch an unknown transition #" + info.getDebugId()
                        + " " + transition);
            }
            return;
        }
        mReadyOrder.add(state);
        state.mBaseInfo = info;
        state.mDebugId = info.getDebugId();
        state.mStartT = startT;
        state.mFinishT = finishT;

        // Record root surfaces that need to be cleaned-up later
        for (int i = 0; i < info.getRootCount(); ++i) {
            state.mCleanupSurfaces.add(info.getRoot(i).getLeash());
        }

        if (isSleep(info)) {
            // Always use the latest sleep so we keep flushing if there are multiple sleeps.
            mActiveSleep = transition;
        }

        if (mDispatchQueue.isEmpty() && mTransferring == null) {
            // nothing preventing dispatch, so dispatch now.
            dispatch(state);
        } else {
            ProtoLog.v(WM_SHELL_MIXPATCHER, "onTransitionReady| queueing dispatch #%d %s",
                    info.getDebugId(), transition);
            mDispatchQueue.add(state);
        }
    }

    /**
     * Asks {@param planner} to plan animations for some of the changes in (and ONLY in)
     * {@code plan.unplannedInfo}. It can attempt to {@link AnimationPlan#detach} any container in
     * {@param fullInfo} though.
     *
     * @param plan contains the plan to populate (using {@link AnimationPlan#setAnimation}
     *             and {@link AnimationPlan#detach}.
     * @param fullInfo is the info for the whole transition including change which have already
     *                 been planned.
     */
    private boolean addToPlan(@NonNull AnimationPlan plan, @NonNull TransitionInfo fullInfo,
            ITransitionPlanner planner, @NonNull IBinder transition,
            @NonNull SurfaceControl.Transaction startT) {
        mReEntrantPlan = true;
        try {
            planner.plan(plan, fullInfo, transition, plan.mUnplannedInfo, startT);
        } finally {
            mReEntrantPlan = false;
        }
        if (plan.mPlannedSoFar.isEmpty()) return false;
        ProtoLog.v(WM_SHELL_MIXPATCHER, "dispatch| planned %d containers from #%d via %s",
                plan.mPlannedSoFar.size(), fullInfo.getDebugId(), planner.getDebugId());
        for (int w = 0; w < plan.mPlannedSoFar.size(); ++w) {
            plan.mUnplannedInfo.removeChangeFor(plan.mPlannedSoFar.get(w));
        }
        plan.mPlannedSoFar.clear();
        return true;
    }

    private void dispatch(@NonNull TransitionState state) {
        ProtoLog.v(WM_SHELL_MIXPATCHER, "dispatch| #%d %s", state.mDebugId, state.mTransition);
        if (mTransferring != null) {
            throw new IllegalStateException("Can't dispatch while a transfer is ongoing");
        }
        final AnimationPlan plan = new AnimationPlan(mMainExecutor,
                token -> findAnimatingContainer(token) >= 0);
        plan.mUnplannedInfo = AnimationPlan.copyInfoWithoutChanges(state.mBaseInfo);
        plan.mUnplannedInfo.getChanges().addAll(state.mBaseInfo.getChanges());

        // Before planners so they can make changes to startT without getting clobbered.
        Transitions.setupStartState(state.mBaseInfo, state.mStartT, state.mFinishT);
        Transitions.setupAnimHierarchy(state.mBaseInfo, state.mStartT);

        // TODO: housekeeping / observer stuff

        // Some hard-coded always-first planners for universal situations.
        if (mHierarchyObserverPlanner != null) {
            addToPlan(plan, state.mBaseInfo, mHierarchyObserverPlanner, state.mTransition,
                    state.mStartT);
        }
        addToPlan(plan, state.mBaseInfo, mKeyguardPlanner, state.mTransition, state.mStartT);
        if (mExplicitRemotePrePlanner != null) {
            addToPlan(plan, state.mBaseInfo, mExplicitRemotePrePlanner, state.mTransition,
                    state.mStartT);
        }
        addToPlan(plan, state.mBaseInfo, mSleepPlanner, state.mTransition, state.mStartT);
        addToPlan(plan, state.mBaseInfo, mInvisiblesPlanner, state.mTransition, state.mStartT);

        // If there's any explicit interest, give those the first shot at planning changes.
        if (state.mInterest != null) {
            for (int i = 0; i < state.mInterest.size(); ++i) {
                addToPlan(plan, state.mBaseInfo, state.mInterest.get(i), state.mTransition,
                        state.mStartT);
            }
        }
        // Next, let everything else make plans for the rest.
        // backwards so that things registered "later" are higher priority
        for (int i = mPlanners.size() - 1; i >= 0; --i) {
            final ITransitionPlanner planner = mPlanners.get(i);
            if (state.mInterest != null && state.mInterest.contains(planner)) {
                continue;
            }
            addToPlan(plan, state.mBaseInfo, planner, state.mTransition, state.mStartT);
        }
        if (!plan.mUnplannedInfo.getChanges().isEmpty()) {
            throw new IllegalStateException("Transition wasn't fully planned. This should"
                    + " be impossible since the default-planner should consume everything: "
                    + plan.mUnplannedInfo);
        }
        state.mPlan = plan;

        // Now, update our records of which animation each container is part-of.
        commitAnimationPlan(plan, state);

        mObserverNotifier.onTransitionStarting(state.mTransition);
        if (plan.hasPendingTransfer()) {
            startTransfer(state);
        } else {
            startAnimations(state);
        }
    }

    private void commitAnimationPlan(AnimationPlan plan, TransitionState transitionState) {
        for (int i = 0; i < plan.mAnims.size(); ++i) {
            final ITransitionAnimation nextAnim = plan.mAnims.keyAt(i);
            if (transitionState.mAnimations.contains(nextAnim)) {
                continue;
            }
            transitionState.mAnimations.add(nextAnim);
            for (int c = 0; c < plan.mAnims.valueAt(i).getChanges().size(); ++c) {
                final WindowContainerToken container =
                        plan.mAnims.valueAt(i).getChanges().get(c).getContainer();
                int existing = findAnimatingContainer(container);
                if (existing < 0) {
                    mContainers.add(new AnimatingContainer(container, nextAnim));
                    continue;
                }
                final ITransitionAnimation priorAnim = mContainers.get(existing).mAnimation;
                plan.mToDetach.computeIfAbsent(priorAnim, k -> new ArrayList<>()).add(container);
                mContainers.get(existing).mAnimation = nextAnim;
            }
        }
    }

    /**
     * Starts detaching any currently-animating containers from their animations so that they can
     * be transferred to the new animation.
     *
     * Ideally, this is a synchronous operation; however, in some cases it may take time (eg.
     * taking surfaces out of a view-hierarchy). If all detaches are synchronous, then this will
     * start animating immediately. Otherwise, the transition will be moved to the
     * {@link #mTransferring} state until all the detachments finish.
     */
    private void startTransfer(@NonNull TransitionState state) {
        if (state.mPlan == null) {
            throw new IllegalStateException("Can't start transfer on a transition without a plan");
        }
        if (!state.mPlan.hasPendingTransfer()) {
            throw new IllegalStateException("Can't start non-existent transfer");
        }
        if (!state.mPlan.mPendingDetachments.isEmpty()) {
            ProtoLog.v(WM_SHELL_MIXPATCHER, "transferring| already %d ongoing from planning #%d",
                    state.mPlan.mPendingDetachments.size(), state.mDebugId);
        }
        ArrayMap<ITransitionAnimation, ArrayList<WindowContainerToken>> detaches =
                state.mPlan.mToDetach;
        if (!detaches.isEmpty()) {
            for (int i = 0; i < detaches.size(); ++i) {
                final ArrayList<WindowContainerToken> containers = detaches.valueAt(i);
                final ITransitionAnimation priorAnim = detaches.keyAt(i);
                // Skip if the animation was (prematurely) finished during detach.
                if (findTransitionPlaying(priorAnim) < 0) {
                    ProtoLog.w(WM_SHELL_MIXPATCHER, "transferring| skip %s since %s finished "
                            + "mid-detach", containers, priorAnim.getDebugId());
                    continue;
                }
                ProtoLog.v(WM_SHELL_MIXPATCHER, "transferring| %s from %s to #%d", containers,
                        priorAnim.getDebugId(), state.mDebugId);
                if (mReEntrantAnim) {
                    throw new IllegalStateException("Nested re-entry!");
                }
                mReEntrantAnim = true;
                final DetachResult result;
                try {
                    result = detaches.keyAt(i).detach(containers, state.mStartT);
                } finally {
                    mReEntrantAnim = false;
                }
                if (result.isDone()) {
                    state.mPlan.detachContainers(containers, result.resultNow());
                } else {
                    state.mPlan.addDetachPromise(result, containers);
                }
            }
            detaches.clear();
        }
        if (state.mPlan.hasPendingTransfer()) {
            mTransferring = state;
            state.mPlan.whenAllDetached(() -> {
                mTransferring = null;
                ProtoLog.v(WM_SHELL_MIXPATCHER, "transferring| finished async #%d", state.mDebugId);
                startAnimations(state);
            });
            return;
        }
        ProtoLog.v(WM_SHELL_MIXPATCHER, "transferring| finished, sync! #%d", state.mDebugId);
        startAnimations(state);
    }

    private void startPlannedAnimation(@NonNull AnimationPlan plan, int idx,
            @NonNull TransitionState transit) {
        final TransitionInfo subInfo = plan.mAnims.valueAt(idx);
        final ArrayList<WindowAnimationState> startStates = new ArrayList<>();
        for (int c = 0; c < subInfo.getChanges().size(); ++c) {
            final TransitionInfo.Change chg = subInfo.getChanges().get(c);
            // Get or initialize start state
            WindowAnimationState state = plan.mTransferStates.get(chg.getContainer());
            if (state == null) {
                // TODO(503397913): adjust start state with information from setupStartState
                state = TransitionUtil.getStartAnimState(chg, System.currentTimeMillis());
            }
            startStates.add(state);
            // TODO: leash management
        }
        // Record surfaces that need to be released later.
        Transitions.recordReleaseSurfaces(transit.mCleanupSurfaces, subInfo.getChanges());

        final ITransitionAnimation anim = plan.mAnims.keyAt(idx);
        ProtoLog.v(WM_SHELL_MIXPATCHER, "animating #%d| start %s", transit.mDebugId,
                anim.getDebugId());

        if (mReEntrantAnim) {
            throw new IllegalStateException("Nested re-entry!");
        }
        mReEntrantAnim = true;
        try {
            anim.setAnimScaleSetting(mAnimScaleSetting);
            anim.start(subInfo, startStates, (finishT) -> onFinish(anim, finishT));
        } finally {
            mReEntrantAnim = false;
        }
    }

    private void startAnimations(@NonNull TransitionState transit) {
        final AnimationPlan start = transit.mPlan;
        if (start == null) {
            throw new IllegalStateException("Can't start animations on a transition "
                    + "without a plan");
        }
        transit.mPlan = null;
        mPlaying.add(transit);
        if (start.mLegacyAnimation != null) {
            // Legacy needs to apply startT on its own, so let it do so (first).
            int i = start.mAnims.indexOfKey(start.mLegacyAnimation);
            startPlannedAnimation(start, i, transit);
            if (transit.mUnDispatchLegacyPlanner != null) {
                revertLegacySetup(start, transit);
                transit.mStartT.apply();
            }
        } else {
            transit.mStartT.apply();
        }

        for (int i = 0; i < start.mAnims.size(); ++i) {
            if (start.mLegacyAnimation != null && start.mAnims.keyAt(i) == start.mLegacyAnimation) {
                continue;
            }
            startPlannedAnimation(start, i, transit);
        }
        if (start.mAnims.isEmpty()) {
            // There weren't any animations, so there will be no onFinish callback. This means
            // we need to explicitly jump to finish here
            mPlaying.removeLast();
            mFinished.add(transit);
            ProtoLog.v(WM_SHELL_MIXPATCHER, "animating #%d| No animations, finish now",
                    transit.mDebugId);
            checkAllFinished();
        }
        if (shouldFlush(transit.mTransition)) {
            // there is an in-progress sleep/flush at this point
            flushAnimations();
        }
        if (!mDispatchQueue.isEmpty()) {
            final TransitionState next = mDispatchQueue.removeFirst();
            dispatch(next);
        }
    }

    private void revertLegacySetup(AnimationPlan plan, TransitionState transitionState) {
        ProtoLog.v(WM_SHELL_MIXPATCHER, "reverting | LegacyDispatch took no "
                + "changes, pass over to next planners.");
        // The Transitions.onFinish() clears the start transaction referenced by the
        // transition state. Restore the backed-up operations so we don't lose the
        // initial layout setup.
        if (transitionState.mLegacyStartT != null) {
            transitionState.mStartT.merge(transitionState.mLegacyStartT);
            transitionState.mLegacyStartT.close();
            transitionState.mLegacyStartT = null;
        }
        // As LegacyDispatch took all the changes in the first planning iteration,
        // we need to make them plannable again.
        plan.mUnplannedInfo = plan.mAnims.remove(plan.mLegacyAnimation);

        int nextPlannerIdx = mPlanners.indexOf(transitionState.mUnDispatchLegacyPlanner) - 1;
        for (int i = nextPlannerIdx; i >= 0; --i) {
            final ITransitionPlanner planner = mPlanners.get(i);
            // We skip interest as they are already planned
            boolean isInterestPlanner = transitionState.mInterest != null
                    && transitionState.mInterest.contains(planner);
            if (isInterestPlanner) {
                continue;
            }
            addToPlan(plan, transitionState.mBaseInfo, planner, transitionState.mTransition,
                    transitionState.mStartT);
        }

        // Update the container tracking records for the newly planned animations
        commitAnimationPlan(plan, transitionState);
    }
    /** end animations which are currently playing (and haven't been ended yet). */
    private void flushAnimations() {
        if (mActiveSleep == null) {
            throw new IllegalStateException("Can't flush without an active sleep.");
        }
        boolean anyEnded = false;
        for (int i = 0; i < mPlaying.size(); ++i) {
            final TransitionState state = mPlaying.get(i);
            if (state.mForceEnded) {
                continue;
            }
            state.mForceEnded = true;
            for (ITransitionAnimation animation : List.copyOf(state.mAnimations)) {
                // one animation ending may also trigger other animations to finish before
                // returning, so re-check every animation for whether it is still playing.
                if (!state.mAnimations.contains(animation)) {
                    continue;
                }
                mReEntrantAnim = true;
                try {
                    animation.end();
                } finally {
                    mReEntrantAnim = false;
                }
                anyEnded = true;
            }
        }
        if (anyEnded) {
            mSleepPlanner.scheduleForceFinish(mActiveSleep);
        }
    }

    @ShellMainThread
    private void onFinish(@NonNull ITransitionAnimation animation,
            @Nullable SurfaceControl.Transaction finishT) {
        mMainExecutor.assertCurrentThread();
        if (mReEntrantPlan) {
            throw new IllegalStateException("Can't finish during planning");
        }
        final int transitIdx = findTransitionPlaying(animation);
        if (transitIdx < 0) {
            if (mSleepPlanner.isExpired(animation)) {
                Log.wtf(TAG, "Animation was interrupted for SLEEP but didn't finish in time: "
                        + animation.getDebugId());
                if (finishT != null) {
                    finishT.close();
                }
                return;
            }
            throw new IllegalStateException("Trying to finish animation " + animation.getDebugId()
                    + " which isn't associated with a playing transition");
        }
        final TransitionState transit = mPlaying.get(transitIdx);
        transit.mAnimations.remove(animation);
        ProtoLog.v(WM_SHELL_MIXPATCHER, "animating #%d| finished %s", transit.mDebugId,
                animation.getDebugId());
        // stop tracking containers in this animation
        mContainers.removeIf(c -> c.mAnimation == animation);
        if (finishT != null) {
            transit.mFinishT.merge(finishT);
        }
        // Don't finish transition if it still has playing animations
        if (!transit.mAnimations.isEmpty()) return;
        if (mReEntrantAnim) {
            // Avoid disrupting the order of transition state changes mid state-change. Animation
            // states have been updated by this point so nothing should treat the animations as
            // still active.
            mMainExecutor.executeDelayed(() -> {
                // If legacy finished synchronously during start, re-check now that
                // the replanning loop has had a chance to add new animations.
                // Also check mPlaying in case synchronous callbacks queued duplicate finishes.
                if (!transit.mAnimations.isEmpty() || !mPlaying.contains(transit)) return;
                finishTransition(transit);
            }, 0);
        } else {
            finishTransition(transit);
        }
    }

    private void finishTransition(@NonNull TransitionState transit) {
        ProtoLog.v(WM_SHELL_MIXPATCHER, "finished| #%d", transit.mDebugId);
        mPlaying.remove(transit);
        mFinished.add(transit);
        if (mActiveSleep == transit.mTransition) {
            mActiveSleep = null;
        }
        checkAllFinished();
    }

    private void checkAllFinished() {
        if (!mPlaying.isEmpty() || mTransferring != null || !mDispatchQueue.isEmpty()) {
            // Still ongoing animations
            return;
        }
        if (mFinished.isEmpty()) {
            throw new IllegalStateException("Called allFinished with no finished transitions");
        }
        if (mFinished.size() != mReadyOrder.size()) {
            throw new IllegalStateException("A transition got lost somewhere");
        }
        ProtoLog.v(WM_SHELL_MIXPATCHER, "finished| ALL finished");
        // Process finishes in the order of readiness (since this is what WM expects).
        // Merge all associated transactions together.
        SurfaceControl.Transaction fullFinish = mReadyOrder.getFirst().mFinishT;
        for (int i = 1; i < mReadyOrder.size(); ++i) {
            fullFinish.merge(mReadyOrder.get(i).mFinishT);
        }
        fullFinish.apply();
        // Now perform all the finish callbacks (starting with the playing one and then all the
        // transitions merged into it).
        for (int i = 0; i < mReadyOrder.size(); ++i) {
            final TransitionState state = mReadyOrder.get(i);
            mObserverNotifier.onTransitionFinished(state.mTransition, false);
            if (state.mStartT != null) {
                // Clear (just in case) to remove any references.
                state.mStartT.clear();
            }
            if (state.mIsLocalAnimOnly) {
                ProtoLog.v(WM_SHELL_MIXPATCHER, "finished| local anim only #%d, skip notify WM",
                        state.mDebugId);
                continue;
            }
            for (int s = 0; s < state.mCleanupSurfaces.size(); ++s) {
                state.mCleanupSurfaces.get(s).release();
            }
            ProtoLog.v(WM_SHELL_MIXPATCHER, "finished| notify WM #%d %s", state.mDebugId,
                    state.mTransition);
            mOrganizer.finishTransition(state.mTransition, null /* wct */);
        }
        mReadyOrder.clear();
        mFinished.clear();
        executeIdle();
    }

    /**
     * Runs the given {@code runnable} when the last active transition has finished, or immediately
     * if there are currently no active transitions.
     *
     * <p>This method should be called on the Shell main-thread, where the given {@code runnable}
     * will be executed when the last active transition is finished.
     */
    public void runOnIdle(Runnable runnable) {
        mMainExecutor.assertCurrentThread();
        if (mReadyOrder.isEmpty() && mPending.isEmpty()) {
            runnable.run();
        } else {
            mRunWhenIdleQueue.add(runnable);
        }
    }

    private void executeIdle() {
        ProtoLog.v(WM_SHELL_MIXPATCHER, "Transition system is idle now.");
        for (int i = 0; i < mRunWhenIdleQueue.size(); i++) {
            mRunWhenIdleQueue.get(i).run();
        }
        mRunWhenIdleQueue.clear();
    }

    /**
     * Registers an observer on the lifecycle of transitions.
     * Note: This is intended only for bridging legacy observer systems in {@link Transitions}.
     * New features should use {@link ITransitionPlanner} instead of relying on observers.
     */
    void registerObserver(@NonNull Transitions.TransitionObserver observer) {
        mObserverNotifier.addObserver(observer);
    }

    /**
     * Unregisters the observer.
     * Note: This is intended only for bridging legacy observer systems in {@link Transitions}.
     */
    void unregisterObserver(@NonNull Transitions.TransitionObserver observer) {
        mObserverNotifier.removeObserver(observer);
    }

    /** Dumps the registered observers. */
    void dumpObservers(@NonNull PrintWriter pw, @NonNull String prefix) {
        mObserverNotifier.dump(pw, prefix);
    }

    private static class InvisiblesPlanner implements ITransitionPlanner {
        @Nullable
        @Override
        public void plan(@NonNull AnimationPlan plan, @NonNull TransitionInfo fullInfo,
                @NonNull IBinder transition, @NonNull TransitionInfo info,
                @NonNull SurfaceControl.Transaction startTransaction) {
            ITransitionAnimation nullAnim = null;
            final int changeSize = info.getChanges().size();
            for (int i = changeSize - 1; i >= 0; --i) {
                final TransitionInfo.Change change = info.getChanges().get(i);
                //  Change is hidden behind starting window:
                if ((change.hasAllFlags(FLAG_IS_BEHIND_STARTING_WINDOW | FLAG_NO_ANIMATION)
                        || change.hasAllFlags(
                        FLAG_IS_BEHIND_STARTING_WINDOW | FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY))
                        // Change is occluded with no animation
                        || change.hasAllFlags(TransitionInfo.FLAGS_IS_OCCLUDED_NO_ANIMATION)
                        // Change is for invisible window that remains invisible
                        || change.hasAllFlags(TransitionInfo.FLAG_INVISIBLE)) {
                    // Extract the change because it should be invisible in the animation.
                    if (nullAnim == null) {
                        nullAnim = new NoAnimation();
                    }
                    plan.setAnimation(change.getContainer(), nullAnim);
                }
            }
            if (nullAnim != null) {
                ProtoLog.v(WM_SHELL_MIXPATCHER,
                        "Found non-visible containers in transition #%d", info.getDebugId());
            }
        }

        @NonNull
        @Override
        public String getDebugName() {
            return "Invisibles";
        }
    }

    static boolean isSleep(@NonNull TransitionInfo info) {
        return info.getType() == TRANSIT_SLEEP
                || (info.getFlags() & TransitionInfo.FLAG_SYNC) != 0;
    }

    private class SleepPlanner implements ITransitionPlanner {
        final List<WeakReference<ITransitionAnimation>> mZombieAnimations = new ArrayList<>();
        int mTimeoutTag = 0;

        void scheduleForceFinish(IBinder syncBlocker) {
            mTimeoutTag += 1;
            final int timeoutTag = mTimeoutTag;
            mMainExecutor.executeDelayed(() -> {
                if (timeoutTag < mTimeoutTag) return;
                // cache the current zombies so that any new anims triggered by this process
                // don't get pre-maturely finished.
                List<ITransitionAnimation> zombies = null;
                for (int i = 0; i < mPlaying.size(); ++i) {
                    if (wasReadyBefore(mPlaying.get(i).mTransition, syncBlocker)) {
                        if (zombies == null) {
                            zombies = new ArrayList<>();
                        }
                        zombies.addAll(mPlaying.get(i).mAnimations);
                    }
                }
                if (zombies == null) return;
                for (int i = 0; i < zombies.size(); ++i) {
                    final ITransitionAnimation zombie = zombies.get(i);
                    Log.e(TAG, "Force-finishing animation which didn't end() quick enough: "
                            + zombie.getDebugId());
                    mZombieAnimations.add(new WeakReference<>(zombie));
                    onFinish(zombie, null /* finishT */);
                }
            }, ANIM_TIMEOUT_SYNC_MS);
        }

        /** Whether this animation was force-finished due to not finishing in time for a SLEEP. */
        boolean isExpired(@NonNull ITransitionAnimation animation) {
            for (int i = mZombieAnimations.size() - 1; i >= 0; --i) {
                final ITransitionAnimation zombie = mZombieAnimations.get(i).get();
                if (zombie == null) {
                    mZombieAnimations.remove(i);
                } else if (zombie == animation) {
                    mZombieAnimations.remove(i);
                    return true;
                }
            }
            return false;
        }

        @Override
        public void plan(@NonNull AnimationPlan plan, @NonNull TransitionInfo fullInfo,
                @NonNull IBinder transition, @NonNull TransitionInfo info,
                @NonNull SurfaceControl.Transaction startTransaction) {
            if (!isSleep(info)) return;
            ITransitionAnimation sleepAnim = new NoAnimation();
            final TransitionInfo.Change sleepChg = new TransitionInfo.Change(mSleepProxy,
                    new SurfaceControl.Builder().setName("SleepProxy").build());
            info.addChange(sleepChg);
            plan.setAnimation(sleepChg.getContainer(), sleepAnim);
            ProtoLog.v(WM_SHELL_MIXPATCHER, "Build sleep proxy in transition #%d",
                    info.getDebugId());
        }

        @NonNull
        @Override
        public String getDebugName() {
            return "Sleep";
        }
    }
}
