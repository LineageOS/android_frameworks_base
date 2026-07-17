/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.collection.coordinator;

import static com.android.systemui.keyguard.WakefulnessLifecycle.WAKEFULNESS_ASLEEP;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.systemui.Dumpable;
import com.android.systemui.communal.domain.interactor.CommunalSceneInteractor;
import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.dagger.qualifiers.Background;
import com.android.systemui.dagger.qualifiers.Main;
import com.android.systemui.dump.DumpManager;
import com.android.systemui.keyguard.WakefulnessLifecycle;
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor;
import com.android.systemui.keyguard.shared.model.Edge;
import com.android.systemui.keyguard.shared.model.KeyguardState;
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRepository;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.scene.shared.flag.SceneContainerFlag;
import com.android.systemui.scene.shared.model.Scenes;
import com.android.systemui.shade.domain.interactor.ShadeAnimationInteractor;
import com.android.systemui.shade.domain.interactor.ShadeInteractor;
import com.android.systemui.statusbar.notification.VisibilityLocationProvider;
import com.android.systemui.statusbar.notification.collection.GroupEntry;
import com.android.systemui.statusbar.notification.collection.ListEntry;
import com.android.systemui.statusbar.notification.collection.NotifPipeline;
import com.android.systemui.statusbar.notification.collection.NotificationEntry;
import com.android.systemui.statusbar.notification.collection.PipelineEntry;
import com.android.systemui.statusbar.notification.collection.listbuilder.OnBeforeRenderListListener;
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.NotifStabilityManager;
import com.android.systemui.statusbar.notification.collection.provider.VisualStabilityProvider;
import com.android.systemui.statusbar.notification.domain.interactor.SeenNotificationsInteractor;
import com.android.systemui.statusbar.notification.shared.SuppressReorderingAllowedDuringInteraction;
import com.android.systemui.statusbar.notification.stack.domain.interactor.NotificationStackVisibilityInteractor;
import com.android.systemui.statusbar.policy.KeyguardStateController;
import com.android.systemui.util.concurrency.DelayableExecutor;
import com.android.systemui.util.kotlin.BooleanFlowOperators;
import com.android.systemui.util.kotlin.JavaAdapter;

import java.io.PrintWriter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;

/**
 * Ensures that notifications are visually stable if the user is looking at the notifications.
 * Group and section changes are re-allowed when the notification entries are no longer being
 * viewed.
 */
// TODO(b/204468557): Move to @CoordinatorScope
@SysUISingleton
public class VisualStabilityCoordinator implements Coordinator, Dumpable {
    private final DelayableExecutor mDelayableExecutor;
    private final DelayableExecutor mMainExecutor;
    private final HeadsUpRepository mHeadsUpRepository;
    private final SeenNotificationsInteractor mSeenNotificationsInteractor;
    private final ShadeAnimationInteractor mShadeAnimationInteractor;
    private final StatusBarStateController mStatusBarStateController;
    private final JavaAdapter mJavaAdapter;
    private final VisibilityLocationProvider mVisibilityLocationProvider;
    private final VisualStabilityProvider mVisualStabilityProvider;
    private final WakefulnessLifecycle mWakefulnessLifecycle;
    private final CommunalSceneInteractor mCommunalSceneInteractor;
    private final ShadeInteractor mShadeInteractor;
    private final KeyguardTransitionInteractor mKeyguardTransitionInteractor;
    private final KeyguardStateController mKeyguardStateController;
    private final NotificationStackVisibilityInteractor mNotificationStackVisibilityInteractor;
    private final VisualStabilityCoordinatorLogger mLogger;

    private boolean mSleepy = true;
    private boolean mFullyDozed;
    private boolean mStackVisible;

    /**
     * TODO (b/517788522): delete when {@link VisualStabilityUseStackExpansionFlow is enabled}
     */
    private boolean mPanelExpanded;
    private boolean mPulsing;
    private boolean mNotifPanelCollapsing;
    private boolean mNotifPanelLaunchingActivity;
    private boolean mCommunalShowing = false;
    /**
     * TODO (b/517788522): delete when {@link VisualStabilityUseStackExpansionFlow is enabled}
     */
    private boolean mLockscreenShowing = false;
    /**
     * TODO (b/517788522): delete when {@link VisualStabilityUseStackExpansionFlow is enabled}
     */
    private String mLockscreenShowingReason = "unset";
    private boolean mLockscreenInGoneTransition = false;
    private Set<String> mHeadsUpGroupKeys = new HashSet<>();

    private boolean mPipelineRunAllowed;
    private boolean mReorderingAllowed;
    private boolean mIsUserInteracting;
    private boolean mIsSuppressingPipelineRun = false;
    private boolean mIsSuppressingParentChange = false;
    private final Set<String> mEntriesWithSuppressedSectionChange = new HashSet<>();
    private boolean mIsSuppressingEntryReorder = false;

    // key: notification key that can temporarily change its section
    // value: runnable that when run removes its associated RemoveOverrideSuppressionRunnable
    // from the DelayableExecutor's queue
    private Map<String, Runnable> mEntriesThatCanChangeSection = new HashMap<>();
    private Map<String, Runnable> mEntriesThatCanMoveFreely = new HashMap<>();

    private static final long REGROUPING_TIMEOUT = 3000;

    @VisibleForTesting
    protected static final long ALLOW_SECTION_CHANGE_TIMEOUT = 500 + REGROUPING_TIMEOUT;

    @Inject
    public VisualStabilityCoordinator(
            @Background DelayableExecutor delayableExecutor,
            @Main DelayableExecutor mainExecutor,
            DumpManager dumpManager,
            HeadsUpRepository headsUpRepository,
            ShadeAnimationInteractor shadeAnimationInteractor,
            JavaAdapter javaAdapter,
            SeenNotificationsInteractor seenNotificationsInteractor,
            StatusBarStateController statusBarStateController,
            VisibilityLocationProvider visibilityLocationProvider,
            VisualStabilityProvider visualStabilityProvider,
            WakefulnessLifecycle wakefulnessLifecycle,
            CommunalSceneInteractor communalSceneInteractor,
            ShadeInteractor shadeInteractor,
            KeyguardTransitionInteractor keyguardTransitionInteractor,
            KeyguardStateController keyguardStateController,
            NotificationStackVisibilityInteractor notificationStackVisibilityInteractor,
            VisualStabilityCoordinatorLogger logger) {
        mHeadsUpRepository = headsUpRepository;
        mShadeAnimationInteractor = shadeAnimationInteractor;
        mJavaAdapter = javaAdapter;
        mSeenNotificationsInteractor = seenNotificationsInteractor;
        mVisibilityLocationProvider = visibilityLocationProvider;
        mVisualStabilityProvider = visualStabilityProvider;
        mWakefulnessLifecycle = wakefulnessLifecycle;
        mStatusBarStateController = statusBarStateController;
        mDelayableExecutor = delayableExecutor;
        mMainExecutor = mainExecutor;
        mCommunalSceneInteractor = communalSceneInteractor;
        mShadeInteractor = shadeInteractor;
        mKeyguardTransitionInteractor = keyguardTransitionInteractor;
        mKeyguardStateController = keyguardStateController;
        mNotificationStackVisibilityInteractor = notificationStackVisibilityInteractor;
        mLogger = logger;

        dumpManager.registerDumpable(this);
    }

    @Override
    public void attach(NotifPipeline pipeline) {
        mWakefulnessLifecycle.addObserver(mWakefulnessObserver);
        mSleepy = mWakefulnessLifecycle.getWakefulness() == WAKEFULNESS_ASLEEP;
        mFullyDozed = mStatusBarStateController.getDozeAmount() == 1f;
        mPanelExpanded = mStatusBarStateController.isExpanded();

        mStatusBarStateController.addCallback(mStatusBarStateControllerListener);
        mPulsing = mStatusBarStateController.isPulsing();
        if (SuppressReorderingAllowedDuringInteraction.isEnabled()) {
            mJavaAdapter.alwaysCollectFlow(mShadeInteractor.isUserInteracting(),
                    this::onUserInteractingChanged);
        }
        mJavaAdapter.alwaysCollectFlow(mShadeAnimationInteractor.isAnyCloseAnimationRunning(),
                this::onShadeOrQsClosingChanged);
        mJavaAdapter.alwaysCollectFlow(mShadeAnimationInteractor.isLaunchingActivity(),
                this::onLaunchingActivityChanged);
        mJavaAdapter.alwaysCollectFlow(
                BooleanFlowOperators.allOf(
                        mCommunalSceneInteractor.isIdleOnCommunal(),
                        BooleanFlowOperators.not(mShadeInteractor.isAnyFullyExpanded())
                ),
                this::onCommunalShowingChanged);


        pipeline.addOnBeforeRenderListListener(mOnBeforeRenderListListener);

        if (SceneContainerFlag.isEnabled()) {
            if (VisualStabilityUseStackExpansionFlow.isEnabled()) {
                mJavaAdapter.alwaysCollectFlow(
                        mNotificationStackVisibilityInteractor.isStackAtAllVisible(),
                        this::onStackVisibilityChanged);
            } else {
                mJavaAdapter.alwaysCollectFlow(mKeyguardTransitionInteractor.transitionValue(
                                KeyguardState.LOCKSCREEN),
                        this::onLockscreenKeyguardStateTransitionValueChanged);

                mJavaAdapter.alwaysCollectFlow(mKeyguardTransitionInteractor.isFinishedIn(
                                Scenes.Gone, KeyguardState.GONE),
                        this::onFinishedInGone);
            }

            mJavaAdapter.alwaysCollectFlow(mKeyguardTransitionInteractor.isInTransition(
                            Edge.create(KeyguardState.LOCKSCREEN, Scenes.Gone), null),
                    this::onLockscreenInGoneTransitionChanged);
        } else {
            setLockscreenShowing(mKeyguardStateController.isShowing(), "attach with flexi off");
            mKeyguardStateController.addCallback(mKeyguardFadeAwayAnimationCallback);
        }
        pipeline.setVisualStabilityManager(mNotifStabilityManager);
    }

    private void setLockscreenShowing(boolean isShowing, String reason) {
        VisualStabilityUseStackExpansionFlow.assertInLegacyMode();

        mLockscreenShowing = isShowing;
        mLockscreenShowingReason = reason;
    }

    /**
     * Setter of heads up group keys.
     */
    @VisibleForTesting
    public void setHeadsUpGroupKeys(Set<String> currentHeadsUpGroupKeys) {

        if (currentHeadsUpGroupKeys == null) {
            currentHeadsUpGroupKeys = new HashSet<>();
        }

        boolean isAnyHeadsUpGroupRemoved = false;
        for (String headsUpKey: mHeadsUpGroupKeys) {
            if (!currentHeadsUpGroupKeys.contains(headsUpKey)) {
                isAnyHeadsUpGroupRemoved = true;
                break;
            }
        }
        mHeadsUpGroupKeys = currentHeadsUpGroupKeys;

        if (isAnyHeadsUpGroupRemoved) {
            updateAllowedStates("headsUpGroupEntryChange",
                    mHeadsUpGroupKeys.isEmpty(), /* async= */ true);
        }
    }

    final KeyguardStateController.Callback mKeyguardFadeAwayAnimationCallback =
            new KeyguardStateController.Callback() {
                @Override
                public void onKeyguardFadingAwayChanged() {
                    onLockscreenInGoneTransitionChanged(
                            mKeyguardStateController.isKeyguardFadingAway());
                }
            };

    // TODO(b/203826051): Ensure stability manager can allow reordering off-screen
    //  HUNs to the top of the shade
    private final NotifStabilityManager mNotifStabilityManager =
            new NotifStabilityManager("VisualStabilityCoordinator") {
                private boolean canMoveForHeadsUp(NotificationEntry entry) {
                    if (entry == null) {
                        return false;
                    }
                    boolean isTopUnseen = mSeenNotificationsInteractor.isTopUnseenNotification(entry)
                                || mSeenNotificationsInteractor.isTopOngoingNotification(entry);
                    if (isTopUnseen || mHeadsUpRepository.isHeadsUpEntry(entry.getKey())) {
                        return !mVisibilityLocationProvider.isInVisibleLocation(entry);
                    }
                    return false;
                }

                private boolean isParentHeadsUpGroup(NotificationEntry entry) {
                    if (entry == null) {
                        return false;
                    }

                    final PipelineEntry parent = entry.getParent();

                    if (parent == null) {
                        return false;
                    }
                    return isHeadsUpGroup(parent);
                }

                private boolean isHeadsUpGroup(PipelineEntry pipelineEntry) {
                    if (!(pipelineEntry instanceof GroupEntry groupEntry)) {
                        return false;
                    }

                    final NotificationEntry summary = groupEntry.getSummary();
                    if (summary == null) {
                        return false;
                    }

                    return mHeadsUpRepository.isHeadsUpEntry(summary.getKey());
                }
                /**
                 * When reordering is enabled, non-heads-up groups can be pruned.
                 * @return true if the given group entry can be pruned.
                 */
                private boolean canReorderGroupEntry(GroupEntry entry) {
                    return entry != null && mReorderingAllowed && !isHeadsUpGroup(entry);
                }

                /**
                 * When reordering is enabled, notifications in non-heads-up groups notifications
                 * are allowed to change.
                 * @return true if the given notification entry can changed.
                 */
                private boolean canReorderNotificationEntry(NotificationEntry entry) {
                    return entry != null && mReorderingAllowed && !isParentHeadsUpGroup(entry);
                }

                @Override
                public void onBeginRun() {
                    mIsSuppressingPipelineRun = false;
                    mIsSuppressingParentChange = false;
                    mEntriesWithSuppressedSectionChange.clear();
                    mIsSuppressingEntryReorder = false;
                }

                @Override
                public boolean isPipelineRunAllowed() {
                    mIsSuppressingPipelineRun |= !mPipelineRunAllowed;
                    return mPipelineRunAllowed;
                }

                @Override
                public boolean isParentChangeAllowed(@NonNull NotificationEntry entry) {
                    final boolean isGroupChangeAllowedForEntry =
                            isEveryChangeAllowed()
                                    || canReorderNotificationEntry(entry)
                                    || canMoveForHeadsUp(entry)
                                    || canFreelyMoveEntry(entry);
                    mIsSuppressingParentChange |= !isGroupChangeAllowedForEntry;
                    return isGroupChangeAllowedForEntry;
                }

                @Override
                public boolean isParentChangeAllowed(@NonNull GroupEntry entry) {
                    final boolean isBundleChangeAllowedForGroup = isEveryChangeAllowed()
                            || canFreelyMoveEntry(entry);
                    mIsSuppressingParentChange |= !isBundleChangeAllowedForGroup;
                    return isBundleChangeAllowedForGroup;
                }

                @Override
                public boolean isGroupPruneAllowed(@NonNull GroupEntry entry) {
                    final boolean isGroupPruneAllowedForEntry = isEveryChangeAllowed()
                            || canReorderGroupEntry(entry);

                    mIsSuppressingParentChange |= !isGroupPruneAllowedForEntry;
                    return isGroupPruneAllowedForEntry;
                }

                @Override
                public boolean isSectionChangeAllowed(@NonNull NotificationEntry entry) {
                    final boolean isSectionChangeAllowedForEntry =
                            isEveryChangeAllowed()
                                    || canReorderNotificationEntry(entry)
                                    || canMoveForHeadsUp(entry)
                                    || mEntriesThatCanChangeSection.containsKey(entry.getKey())
                                    || canFreelyMoveEntry(entry);

                    if (!isSectionChangeAllowedForEntry) {
                        mEntriesWithSuppressedSectionChange.add(entry.getKey());
                    }
                    return isSectionChangeAllowedForEntry;
                }

                @Override
                public boolean isEntryReorderingAllowed(@NonNull PipelineEntry entry) {
                    final ListEntry listEntry = entry.asListEntry();
                    final NotificationEntry notificationEntry =
                            listEntry == null ? null : listEntry.getRepresentativeEntry();
                    if (isEveryChangeAllowed()) {
                        return true;
                    }

                    return canReorderNotificationEntry(notificationEntry)
                            || canMoveForHeadsUp(notificationEntry)
                            || (notificationEntry != null
                                    && canFreelyMoveEntry(notificationEntry));
                }

                @Override
                public boolean isEveryChangeAllowed() {
                    return mReorderingAllowed && mHeadsUpGroupKeys.isEmpty();
                }

                @Override
                public void onEntryReorderSuppressed() {
                    mIsSuppressingEntryReorder = true;
                }
            };

    private final OnBeforeRenderListListener mOnBeforeRenderListListener =
            new OnBeforeRenderListListener() {
                @Override
                public void onBeforeRenderList(List<PipelineEntry> entries) {

                    final Set<String> currentHeadsUpKeys = new HashSet<>();

                    for (int i = 0; i < entries.size(); i++) {
                        if (entries.get(i) instanceof GroupEntry groupEntry) {
                            final NotificationEntry summary = groupEntry.getSummary();
                            if (summary == null) continue;

                            final String summaryKey = summary.getKey();
                            if (mHeadsUpRepository.isHeadsUpEntry(summaryKey)) {
                                currentHeadsUpKeys.add(summaryKey);
                            }
                        }
                    }

                    setHeadsUpGroupKeys(currentHeadsUpKeys);
                }
            };

    private void updateAllowedStates(String field, boolean value) {
        updateAllowedStates(field, value, /* async = */ false);
    }

    private void updateAllowedStates(String field, boolean value, boolean async) {
        boolean wasPipelineRunAllowed = mPipelineRunAllowed;
        boolean wasReorderingAllowed = mReorderingAllowed;
        // No need to run notification pipeline when the lockscreen is in fading animation.
        mPipelineRunAllowed = !(isPanelCollapsingOrLaunchingActivity()
                || mLockscreenInGoneTransition);
        mReorderingAllowed = isReorderingAllowed();
        if (wasPipelineRunAllowed != mPipelineRunAllowed
                || wasReorderingAllowed != mReorderingAllowed) {
            mLogger.logAllowancesChanged(
                    wasPipelineRunAllowed, mPipelineRunAllowed,
                    wasReorderingAllowed, mReorderingAllowed,
                    field, value, async);
            mLogger.logReorderingAllowedValues(
                    mFullyDozed,
                    mSleepy,
                    mPanelExpanded,
                    mLockscreenShowing,
                    mCommunalShowing,
                    mPulsing
            );
        }
        if (async) {
            mMainExecutor.execute(this::maybeInvalidateList);
        } else {
            maybeInvalidateList();
        }
        if (SuppressReorderingAllowedDuringInteraction.isEnabled()) {
            // Suppress updates to the visual stability provider during user interaction. When the
            // interaction ends, the visual stability provider is updated only if the final state
            // differs from the initial state.
            if (!mIsUserInteracting) {
                mVisualStabilityProvider.setReorderingAllowed(mReorderingAllowed);
            }
        } else {
            mVisualStabilityProvider.setReorderingAllowed(mReorderingAllowed);
        }
    }

    private void maybeInvalidateList() {
        if (mPipelineRunAllowed && mIsSuppressingPipelineRun) {
            mNotifStabilityManager.invalidateList("pipeline run suppression ended");
        } else if (mReorderingAllowed && (mIsSuppressingParentChange
                || isSuppressingSectionChange()
                || mIsSuppressingEntryReorder)) {
            final String reason = "reorder suppression ended for"
                    + " group=" + mIsSuppressingParentChange
                    + " section=" + isSuppressingSectionChange()
                    + " sort=" + mIsSuppressingEntryReorder;
            mNotifStabilityManager.invalidateList(reason);
        }
    }

    private boolean isSuppressingSectionChange() {
        return !mEntriesWithSuppressedSectionChange.isEmpty();
    }

    private boolean isPanelCollapsingOrLaunchingActivity() {
        return mNotifPanelCollapsing || mNotifPanelLaunchingActivity;
    }

    private boolean isReorderingAllowed() {
        final boolean isDozing = mStatusBarStateController.isDozing();
        // We must check isDozing && mFullyDozed because mFullyDozed lags behind isDozing.
        // Only checking mFullyDozed causes incorrect reordering bugs (b/530491398).
        //
        // isDozing changes instantly on device wakeup. mFullyDozed (dozeAmount == 1f)
        // lags behind because animating dozeAmount takes time.
        //
        // Scenario: HUN shows on AOD, user taps reply button, we animate to shade:
        // - isDozing becomes false instantly.
        // - mFullyDozed remains true for a few frames.
        // - mSleepy is still true.
        //
        // Comparison of logic outcomes:
        // - Original: mFullyDozed (true) && mSleepy (true) => true (Reorder allowed -> Bug).
        // - Alt: (isDozing (false) || mFullyDozed (true)) && mSleepy (true) => true (Bug).
        // - Current: isDozing (false) && mFullyDozed (true) && mSleepy (true) => false (No Bug).
        final boolean sleepyAndDozed = isDozing && mFullyDozed && mSleepy;
        final boolean stackShowing = isStackShowing();
        return (sleepyAndDozed || !stackShowing || mCommunalShowing) && !mPulsing;
    }

    private boolean isStackShowing() {
        if (VisualStabilityUseStackExpansionFlow.isEnabled()) {
            return mStackVisible;
        } else if (SceneContainerFlag.isEnabled()) {
            return mPanelExpanded || mLockscreenShowing;
        } else {
            return mPanelExpanded;
        }
    }

    /**
     * Allows this notification entry to be re-ordered and re-parented in the notification list
     * temporarily until the timeout has passed.
     *
     * Typically this is allowed because the user has directly changed something about the
     * notification and we are reordering based on the user's change.
     *
     * @param entry notification entry that can move freely even if it would be otherwise suppressed
     * @param now current time SystemClock.elapsedRealtime
     */
    public void temporarilyAllowFreeMovement(@NonNull NotificationEntry entry, long now) {
        final String entryKey = entry.getKey();
        final Runnable existing = mEntriesThatCanMoveFreely.get(entryKey);
        final boolean wasAllowedToMoveFreely = existing != null;

        // If it exists, cancel previous timeout
        if (wasAllowedToMoveFreely) {
            existing.run();
        }

        // Schedule & store new timeout cancellable
        mEntriesThatCanMoveFreely.put(
                entryKey,
                mDelayableExecutor.executeAtTime(
                        () -> mEntriesThatCanMoveFreely.remove(entryKey),
                        now + ALLOW_SECTION_CHANGE_TIMEOUT));

        if (!wasAllowedToMoveFreely) {
            mNotifStabilityManager.invalidateList("temporarilyAllowFreeMovement");
        }
    }

    /**
     * Allows this notification entry to be re-ordered in the notification list temporarily until
     * the timeout has passed.
     *
     * Typically this is allowed because the user has directly changed something about the
     * notification and we are reordering based on the user's change.
     *
     * @param entry notification entry that can change sections even if isReorderingAllowed is false
     * @param now current time SystemClock.elapsedRealtime
     */
    public void temporarilyAllowSectionChanges(@NonNull NotificationEntry entry, long now) {
        final String entryKey = entry.getKey();
        final boolean wasSectionChangeAllowed =
                mNotifStabilityManager.isSectionChangeAllowed(entry);

        // If it exists, cancel previous timeout
        if (mEntriesThatCanChangeSection.containsKey(entryKey)) {
            mEntriesThatCanChangeSection.get(entryKey).run();
        }

        // Schedule & store new timeout cancellable
        mEntriesThatCanChangeSection.put(
                entryKey,
                mDelayableExecutor.executeAtTime(
                        () -> mEntriesThatCanChangeSection.remove(entryKey),
                        now + ALLOW_SECTION_CHANGE_TIMEOUT));

        if (!wasSectionChangeAllowed) {
            mNotifStabilityManager.invalidateList("temporarilyAllowSectionChanges");
        }
    }

    private boolean canFreelyMoveEntry(@NonNull GroupEntry entry) {
        @Nullable NotificationEntry representativeEntry = entry.getRepresentativeEntry();
        if (representativeEntry == null) {
            return false;
        }
        return canFreelyMoveEntry(representativeEntry);
    }

    private boolean canFreelyMoveEntry(@NonNull NotificationEntry entry) {
        return mEntriesThatCanMoveFreely.containsKey(entry.getKey());
    }

    final StatusBarStateController.StateListener mStatusBarStateControllerListener =
            new StatusBarStateController.StateListener() {
                @Override
                public void onPulsingChanged(boolean pulsing) {
                    mPulsing = pulsing;
                    updateAllowedStates("pulsing", pulsing);
                }

                @Override
                public void onExpandedChanged(boolean expanded) {
                    if (VisualStabilityUseStackExpansionFlow.isEnabled()) {
                        return;
                    }
                    mPanelExpanded = expanded;
                    updateAllowedStates("panelExpanded", expanded);
                }

                @Override
                public void onDozeAmountChanged(float linear, float eased) {
                    final boolean fullyDozed = linear == 1f;
                    mFullyDozed = fullyDozed;
                    updateAllowedStates("fullyDozed", fullyDozed);
                }
            };
    final WakefulnessLifecycle.Observer mWakefulnessObserver = new WakefulnessLifecycle.Observer() {
        @Override
        public void onFinishedGoingToSleep() {
            // NOTE: this method is called much earlier than what we consider "finished" going to
            // sleep (the animation isn't done), so we also need to check the doze amount is not 1
            // and use the combo to determine that the locked shade is not visible.
            mSleepy = true;
            updateAllowedStates("sleepy", true);
        }

        @Override
        public void onStartedWakingUp() {
            mSleepy = false;
            updateAllowedStates("sleepy", false);
        }
    };

    @Override
    public void dump(@NonNull PrintWriter pw, @NonNull String[] args) {
        pw.println("pipelineRunAllowed: " + mPipelineRunAllowed);
        pw.println("  notifPanelCollapsing: " + mNotifPanelCollapsing);
        pw.println("  launchingNotifActivity: " + mNotifPanelLaunchingActivity);
        pw.println("  lockscreenInGoneTransition: " + mLockscreenInGoneTransition);
        pw.println("reorderingAllowed: " + mReorderingAllowed);
        pw.println("  sleepy: " + mSleepy);
        pw.println("  fullyDozed: " + mFullyDozed);
        pw.println("  stackVisible: " + mStackVisible);
        pw.println("  panelExpanded: " + mPanelExpanded);
        pw.println("  lockscreenShowing: " + mLockscreenShowing);
        pw.println("  lockscreenShowingReason: " + mLockscreenShowingReason);
        pw.println("  pulsing: " + mPulsing);
        pw.println("  communalShowing: " + mCommunalShowing);
        if (SuppressReorderingAllowedDuringInteraction.isEnabled()) {
            pw.println("  isUserInteracting: " + mIsUserInteracting);
        }
        pw.println("isSuppressingPipelineRun: " + mIsSuppressingPipelineRun);
        pw.println("isSuppressingGroupChange: " + mIsSuppressingParentChange);
        pw.println("isSuppressingEntryReorder: " + mIsSuppressingEntryReorder);
        pw.println("headsUpGroupKeys: " + mHeadsUpGroupKeys.size());
        pw.println("entriesWithSuppressedSectionChange: "
                + mEntriesWithSuppressedSectionChange.size());
        for (String key : mEntriesWithSuppressedSectionChange) {
            pw.println("  " + key);
        }
        pw.println("entriesThatCanChangeSection: " + mEntriesThatCanChangeSection.size());
        for (String key : mEntriesThatCanChangeSection.keySet()) {
            pw.println("  " + key);
        }
    }

    private void onShadeOrQsClosingChanged(boolean isClosing) {
        mNotifPanelCollapsing = isClosing;
        updateAllowedStates("notifPanelCollapsing", isClosing);
    }

    private void onLaunchingActivityChanged(boolean isLaunchingActivity) {
        mNotifPanelLaunchingActivity = isLaunchingActivity;
        updateAllowedStates("notifPanelLaunchingActivity", isLaunchingActivity);
    }

    private void onCommunalShowingChanged(boolean isShowing) {
        mCommunalShowing = isShowing;
        updateAllowedStates("communalShowing", isShowing);
    }

    private void onLockscreenKeyguardStateTransitionValueChanged(float value) {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) {
            return;
        }

        VisualStabilityUseStackExpansionFlow.assertInLegacyMode();

        final boolean isShowing = value > 0.0f;
        if (isShowing == mLockscreenShowing) {
            return;
        }
        String reason = "transitionValueShowing:" + isShowing;
        setLockscreenShowing(isShowing, reason);
        updateAllowedStates(reason, isShowing);
    }

    private void onFinishedInGone(boolean isFinishedInGone) {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) {
            return;
        }

        VisualStabilityUseStackExpansionFlow.assertInLegacyMode();
        if (isFinishedInGone) {
            if (mLockscreenShowing) {
                setLockscreenShowing(false, "inGone");
            }
            updateAllowedStates("onFinishedInGone", false);
        }
    }

    private void onStackVisibilityChanged(boolean isVisible) {
        if (VisualStabilityUseStackExpansionFlow.isUnexpectedlyInLegacyMode()) {
            return;
        }

        if (mStackVisible == isVisible) {
            return;
        }

        mStackVisible = isVisible;
        updateAllowedStates("stackVisible", isVisible);
    }


    private void onLockscreenInGoneTransitionChanged(boolean inGoneTransition) {
        if (inGoneTransition == mLockscreenInGoneTransition) {
            return;
        }
        mLockscreenInGoneTransition = inGoneTransition;
        updateAllowedStates("lockscreenInGoneTransition", mLockscreenInGoneTransition);
    }

    private void onUserInteractingChanged(boolean isInteracting) {
        if (!SuppressReorderingAllowedDuringInteraction.isEnabled()) {
            return;
        }
        mIsUserInteracting = isInteracting;
        updateAllowedStates("userInteracting", isInteracting);
    }
}
