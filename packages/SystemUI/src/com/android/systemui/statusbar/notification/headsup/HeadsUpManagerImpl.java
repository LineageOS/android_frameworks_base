/*
 * Copyright (C) 2015 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.headsup;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.graphics.Region;
import android.os.Handler;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.view.accessibility.AccessibilityManager;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.logging.InstanceId;
import com.android.internal.logging.MetricsLogger;
import com.android.internal.logging.UiEvent;
import com.android.internal.logging.UiEventLogger;
import com.android.internal.policy.SystemBarUtils;
import com.android.systemui.EventLogTags;
import com.android.systemui.animation.Expandable;
import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.dagger.qualifiers.Main;
import com.android.systemui.headline.shared.StatusBarHeadline;
import com.android.systemui.notifications.visualalerts.briefs.shared.NotificationBriefs;
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRepository;
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRowRepository;
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus;
import com.android.systemui.plugins.statusbar.StatusBarStateController;
import com.android.systemui.res.R;
import com.android.systemui.scene.shared.flag.SceneContainerFlag;
import com.android.systemui.shade.ShadeDisplayAware;
import com.android.systemui.shade.domain.interactor.ShadeInteractor;
import com.android.systemui.statusbar.StatusBarState;
import com.android.systemui.statusbar.notification.collection.NotificationEntry;
import com.android.systemui.statusbar.notification.collection.provider.OnReorderingAllowedListener;
import com.android.systemui.statusbar.notification.collection.provider.OnReorderingBannedListener;
import com.android.systemui.statusbar.notification.collection.provider.ResetHeadsUpSuppressCommandProvider;
import com.android.systemui.statusbar.notification.collection.provider.VisualStabilityProvider;
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow;
import com.android.systemui.statusbar.notification.shared.SuppressReorderingAllowedDuringInteraction;
import com.android.systemui.statusbar.phone.KeyguardBypassController;
import com.android.systemui.statusbar.policy.AccessibilityManagerWrapper;
import com.android.systemui.statusbar.policy.ConfigurationController;
import com.android.systemui.util.ListenerSet;
import com.android.systemui.util.concurrency.DelayableExecutor;
import com.android.systemui.util.kotlin.JavaAdapter;
import com.android.systemui.util.settings.GlobalSettings;
import com.android.systemui.util.time.SystemClock;

import kotlinx.coroutines.flow.Flow;
import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.coroutines.flow.StateFlow;
import kotlinx.coroutines.flow.StateFlowKt;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import javax.inject.Inject;

/**
 * A manager which handles heads up notifications which is a special mode where
 * they simply peek from the top of the screen.
 */
@SysUISingleton
public class HeadsUpManagerImpl
        implements HeadsUpManager, HeadsUpRepository, OnHeadsUpChangedListener {
    private static final String TAG = "BaseHeadsUpManager";
    private static final boolean DEBUG = false;
    private static final String SETTING_HEADS_UP_SNOOZE_LENGTH_MS = "heads_up_snooze_length_ms";
    @VisibleForTesting
    static final String REASON_REORDER_ALLOWED = "mOnReorderingAllowedListener";
    @VisibleForTesting
    static final String REASON_ON_EXPANDING_FINISHED = "onExpandingFinished";
    @VisibleForTesting
    static final String REASON_SNOOZE = "snooze";
    private final ListenerSet<OnHeadsUpChangedListener> mListeners = new ListenerSet<>();

    private final Context mContext;

    private final int mTouchAcceptanceDelay;
    private int mSnoozeLengthMs;
    private boolean mHasPinnedNotification;
    private PinnedStatus mPinnedNotificationStatus = PinnedStatus.NotPinned;
    private int mUser;

    private final ArrayMap<String, Long> mSnoozedPackages;
    private final AccessibilityManagerWrapper mAccessibilityMgr;

    private final UiEventLogger mUiEventLogger;
    private AvalancheController mAvalancheController;
    private final KeyguardBypassController mBypassController;
    private final List<OnHeadsUpPhoneListenerChange> mHeadsUpPhoneListeners = new ArrayList<>();
    private final VisualStabilityProvider mVisualStabilityProvider;
    private final ShadeInteractor mShadeInteractor;

    private final SystemClock mSystemClock;
    @VisibleForTesting
    final ArrayMap<String, HeadsUpEntry> mHeadsUpEntryMap = new ArrayMap<>();
    private final HeadsUpManagerLogger mLogger;
    private final int mMinimumDisplayTimeDefault;
    private final int mMinimumDisplayTimeForUserInitiated;
    private final int mStickyForSomeTimeAutoDismissTime;
    private final int mAutoDismissTime;
    private final DelayableExecutor mExecutor;

    private final int mExtensionTime;

    // TODO(b/328393698) move the topHeadsUpRow logic to an interactor
    private final MutableStateFlow<HeadsUpRowRepository> mTopHeadsUpRow =
            StateFlowKt.MutableStateFlow(null);
    private final MutableStateFlow<Set<HeadsUpRowRepository>> mHeadsUpNotificationRows =
            StateFlowKt.MutableStateFlow(new HashSet<>());
    private final MutableStateFlow<Boolean> mHeadsUpAnimatingAway =
            StateFlowKt.MutableStateFlow(false);
    private final MutableStateFlow<Boolean> mTrackingHeadsUp =
            StateFlowKt.MutableStateFlow(false);
    private final MutableStateFlow<Map<String, Expandable>> mHunExpandables =
            StateFlowKt.MutableStateFlow(new HashMap<>());
    private final MutableStateFlow<Set<String>> mVisibleHuns =
            StateFlowKt.MutableStateFlow(new HashSet<>());
    private boolean mWasTrackingHeadsUp = false;
    private final HashSet<String> mSwipedOutKeys = new HashSet<>();
    @VisibleForTesting
    final HashSet<String> mEntriesToRemoveAfterExpand = new HashSet<>();

    private boolean mIsShadeOrQsExpanded;
    private boolean mIsQsFullscreen;
    private int mStatusBarState;
    private AnimationStateHandler mAnimationStateHandler;
    private int mHeadsUpInset;

    // Used for determining the region for touch interaction
    private final Region mTouchableRegion = new Region();

    private static void debugLog(String s) {
        if (DEBUG) {
            android.util.Log.i(TAG, s);
        }
    }

    /**
     * Enum entry for notification peek logged from this class.
     */
    enum NotificationPeekEvent implements UiEventLogger.UiEventEnum {
        @UiEvent(doc = "Heads-up notification peeked on screen.")
        NOTIFICATION_PEEK(801);

        private final int mId;
        NotificationPeekEvent(int id) {
            mId = id;
        }
        @Override public int getId() {
            return mId;
        }
    }

    @Inject
    public HeadsUpManagerImpl(
            @NonNull @ShadeDisplayAware final Context context,
            HeadsUpManagerLogger logger,
            StatusBarStateController statusBarStateController,
            KeyguardBypassController bypassController,
            VisualStabilityProvider visualStabilityProvider,
            @ShadeDisplayAware ConfigurationController configurationController,
            @Main Handler handler,
            GlobalSettings globalSettings,
            SystemClock systemClock,
            @Main DelayableExecutor executor,
            AccessibilityManagerWrapper accessibilityManagerWrapper,
            UiEventLogger uiEventLogger,
            JavaAdapter javaAdapter,
            ShadeInteractor shadeInteractor,
            AvalancheController avalancheController,
            ResetHeadsUpSuppressCommandProvider resetHeadsUpSuppressCommandProvider) {
        mLogger = logger;
        mExecutor = executor;
        mSystemClock = systemClock;
        mContext = context;
        mAccessibilityMgr = accessibilityManagerWrapper;
        mUiEventLogger = uiEventLogger;
        mAvalancheController = avalancheController;
        mAvalancheController.setBaseEntryMapStr(this::getEntryMapStr);
        mBypassController = bypassController;
        mVisualStabilityProvider = visualStabilityProvider;
        mShadeInteractor = shadeInteractor;
        Resources resources = context.getResources();
        mMinimumDisplayTimeDefault =
                resources.getInteger(R.integer.heads_up_notification_minimum_time_with_throttling);
        mMinimumDisplayTimeForUserInitiated = resources.getInteger(
                R.integer.heads_up_notification_minimum_time_for_user_initiated);
        mStickyForSomeTimeAutoDismissTime = resources.getInteger(
                R.integer.sticky_heads_up_notification_time);
        mAutoDismissTime = resources.getInteger(R.integer.heads_up_notification_decay);
        mExtensionTime = resources.getInteger(R.integer.ambient_notification_extension_time);
        mTouchAcceptanceDelay = resources.getInteger(R.integer.touch_acceptance_delay);
        mSnoozedPackages = new ArrayMap<>();
        int defaultSnoozeLengthMs =
                resources.getInteger(R.integer.heads_up_default_snooze_length_ms);

        mSnoozeLengthMs = globalSettings.getInt(SETTING_HEADS_UP_SNOOZE_LENGTH_MS,
                defaultSnoozeLengthMs);
        ContentObserver settingsObserver = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange) {
                final int packageSnoozeLengthMs = globalSettings.getInt(
                        SETTING_HEADS_UP_SNOOZE_LENGTH_MS, -1);
                if (packageSnoozeLengthMs > -1 && packageSnoozeLengthMs != mSnoozeLengthMs) {
                    mSnoozeLengthMs = packageSnoozeLengthMs;
                    mLogger.logSnoozeLengthChange(packageSnoozeLengthMs);
                }
            }
        };
        globalSettings.registerContentObserverAsync(
                globalSettings.getUriFor(SETTING_HEADS_UP_SNOOZE_LENGTH_MS),
                /* notifyForDescendants= */ false,
                settingsObserver);

        statusBarStateController.addCallback(mStatusBarStateListener);
        updateResources();
        configurationController.addCallback(new ConfigurationController.ConfigurationListener() {
            @Override
            public void onDensityOrFontScaleChanged() {
                updateResources();
            }

            @Override
            public void onThemeChanged() {
                updateResources();
            }
        });
        javaAdapter.alwaysCollectFlow(shadeInteractor.isAnyExpanded(),
                this::onShadeOrQsExpanded);
        if (SceneContainerFlag.isEnabled()) {
            javaAdapter.alwaysCollectFlow(shadeInteractor.isQsFullscreen(),
                    this::onQsFullscreen);
        }
        if (SuppressReorderingAllowedDuringInteraction.isEnabled()) {
            javaAdapter.alwaysCollectFlow(shadeInteractor.isUserInteracting(),
                    this::onUserInteractingChanged);
        }
        mVisualStabilityProvider.addPersistentReorderingBannedListener(
                mOnReorderingBannedListener);
        mVisualStabilityProvider.addPersistentReorderingAllowedListener(
                mOnReorderingAllowedListener);

        resetHeadsUpSuppressCommandProvider.setListener(() -> {
            mExecutor.execute(()-> {
                debugLog("onResetHeadsUpSuppress() is called.");
                mSnoozedPackages.clear();
            });
        });
    }

    /**
     * Adds an OnHeadUpChangedListener to observe events.
     */
    @Override
    public void addListener(@NonNull OnHeadsUpChangedListener listener) {
        mListeners.addIfAbsent(listener);
    }

    /**
     * Removes the OnHeadUpChangedListener from the observer list.
     */
    @Override
    public void removeListener(@NonNull OnHeadsUpChangedListener listener) {
        mListeners.remove(listener);
    }

    /**
     * Add a listener to receive callbacks {@link #setHeadsUpAnimatingAway(boolean)}
     */
    @Override
    public void addHeadsUpPhoneListener(@NonNull OnHeadsUpPhoneListenerChange listener) {
        mHeadsUpPhoneListeners.add(listener);
    }

    @Override
    public void setAnimationStateHandler(@NonNull AnimationStateHandler handler) {
        mAnimationStateHandler = handler;
    }

    private void updateResources() {
        Resources resources = mContext.getResources();
        mHeadsUpInset = SystemBarUtils.getStatusBarHeight(mContext)
                + resources.getDimensionPixelSize(R.dimen.heads_up_status_bar_padding);
    }

    @Override
    public boolean hasMismatchedEntry(NotificationEntry entry) {
        final AlertingAdapter existing = getAlert(entry.getKey());
        // NotificationEntry does not override equals() or hashCode()
        // so this check defaults to memory address comparison
        return existing != null && existing.hasMismatchedEntry(entry);
    }

    private boolean hasMismatchedEntry(AlertingAdapter adapter) {
        final AlertingAdapter existing = getAlert(adapter.getKey());
        // NotificationEntry does not override equals() or hashCode()
        // so this check defaults to memory address comparison
        return existing != null && existing.hasMismatchedEntry(adapter);
    }

    @Override
    public void showNotification(
            @NonNull NotificationEntry entry, boolean isFromUserOpenAction) {
        final AlertingAdapter adapter = new AlertingNotificationEntryImpl(entry);
        addAlert(adapter, isFromUserOpenAction);
    }

    @Override
    @NonNull
    public HeadsUpRowRepository showMediaAlert(@NonNull InstanceId sessionId) {
        final AlertingMediaEntryImpl adapter = new AlertingMediaEntryImpl(sessionId);
        if (StatusBarHeadline.isEnabled()) {
            adapter.getExpandable().markWaitingToAnimateIn();
        }
        return addAlert(adapter, /* isFromUserOpenAction= */ true);
    }

    private HeadsUpEntry addAlert(AlertingAdapter adapter, boolean isFromUserOpenAction) {
        if (hasMismatchedEntry(adapter)) {
            mLogger.logNotifEntryMismatch("showNotification", adapter);
        }

        // TODO(449675584): we should re-use an existing entry here, if there is one
        HeadsUpEntry headsUpEntry = createHeadsUpEntry(adapter);
        if (isFromUserOpenAction) {
            headsUpEntry.setImmediatelyTouchable();
        }

        mLogger.logShowNotificationRequest(adapter, isFromUserOpenAction);

        PinnedStatus requestedPinnedStatus =
                isFromUserOpenAction
                        ? PinnedStatus.PinnedByUser
                        : PinnedStatus.PinnedBySystem;
        headsUpEntry.setRequestedPinnedStatus(requestedPinnedStatus);

        Runnable runnable = () -> {
            mLogger.logShowNotification(adapter, isFromUserOpenAction);

            // Add new entry and begin managing it
            adapter.setSeenInShade(!mVisualStabilityProvider.isReorderingAllowed());
            mHeadsUpEntryMap.put(adapter.getKey(), headsUpEntry);
            onEntryAdded(headsUpEntry, requestedPinnedStatus);

            updateNotificationInternal(adapter.getKey(), requestedPinnedStatus);
            adapter.setInterruption();
        };
        mAvalancheController.update(headsUpEntry, runnable, "showNotification");
        return headsUpEntry;
    }

    @Override
    public boolean removeNotification(
            @NonNull String key,
            boolean releaseImmediately,
            boolean animate,
            @NonNull String reason) {
        if (animate) {
            return removeNotification(key, releaseImmediately,
                    "removeNotification(animate: true), reason: " + reason);
        } else {
            mAnimationStateHandler.setHeadsUpGoingAwayAnimationsAllowed(false);
            final boolean removed = removeNotification(key, releaseImmediately,
                    "removeNotification(animate: false), reason: " + reason);
            mAnimationStateHandler.setHeadsUpGoingAwayAnimationsAllowed(true);
            return removed;
        }
    }

    @Override
    public boolean removeNotification(@NonNull String key, boolean releaseImmediately,
            @NonNull String reason) {
        final boolean isWaiting = mAvalancheController.isWaiting(key);
        mLogger.logRemoveNotification(key, releaseImmediately, isWaiting, reason);

        if (mAvalancheController.isWaiting(key)) {
            removeEntry(key, "removeNotification (isWaiting)");
            return true;
        }
        HeadsUpEntry headsUpEntry = mHeadsUpEntryMap.get(key);
        if (headsUpEntry == null) {
            mLogger.logNullEntry(key, reason);
            return true;
        }
        if (releaseImmediately) {
            removeEntry(key, "removeNotification (releaseImmediately)");
            return true;
        }
        if (canRemoveImmediately(key)) {
            removeEntry(key, "removeNotification (canRemoveImmediately)");
            return true;
        }
        headsUpEntry.removeAsSoonAsPossible();
        return false;
    }

    @Override
    public void updateNotification(
            @NonNull String key, @NonNull PinnedStatus requestedPinnedStatus) {
        HeadsUpEntry headsUpEntry = mHeadsUpEntryMap.get(key);
        mLogger.logUpdateNotificationRequest(key, requestedPinnedStatus, headsUpEntry != null);

        Runnable runnable = () -> updateNotificationInternal(key, requestedPinnedStatus);
        mAvalancheController.update(headsUpEntry, runnable, "updateNotification");
    }

    private void updateNotificationInternal(
            @NonNull String key, PinnedStatus requestedPinnedStatus) {
        HeadsUpEntry headsUpEntry = mHeadsUpEntryMap.get(key);
        mLogger.logUpdateNotification(key, requestedPinnedStatus, headsUpEntry != null);
        if (headsUpEntry == null) {
            // the entry was released before this update (i.e by a listener) This can happen
            // with the groupmanager
            return;
        }
        if (requestedPinnedStatus != PinnedStatus.NotPinned) {
            if (mVisualStabilityProvider.isReorderingAllowed()) {
                headsUpEntry.mEntry.setSeenInShade(false);
            }
            headsUpEntry.updateEntry(true /* updatePostTime */, "updateNotification");
            PinnedStatus pinnedStatus =
                    getNewPinnedStatusForEntry(headsUpEntry, requestedPinnedStatus);
            setEntryPinned(headsUpEntry, pinnedStatus, "updateNotificationInternal");
        }
    }

    @Override
    public void setTrackingHeadsUp(boolean isTrackingHeadsUp) {
        if (!SuppressReorderingAllowedDuringInteraction.isEnabled()) {
            // We only track this state when the flag is disabled. When the flag is enabled,
            // ShadeInteractor.isUserInteracting covers all shade expansion gestures globally
            // (including HUN drag downs and aborted pulls), making the localized tracking
            // state unnecessary.
            mWasTrackingHeadsUp = mTrackingHeadsUp.getValue() && !isTrackingHeadsUp;
        }
        mTrackingHeadsUp.setValue(isTrackingHeadsUp);
    }

    @Override
    public boolean shouldSwallowClick(@NonNull String key) {
        HeadsUpManagerImpl.HeadsUpEntry entry = getHeadsUpEntry(key);
        // Swallow clicks during the initial grace period to avoid accidental clicks when
        // a heads-up notification first appears.
        return entry != null && mSystemClock.elapsedRealtime() < entry.mEarliestTouchTime;
    }

    @Override
    public void releaseAfterExpansion() {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) return;
        onExpandingFinished();
    }

    @Override
    public void onExpandingFinished() {
        for (AlertingAdapter entry : getAllAlerts().toList()) {
            entry.setSeenInShade(true);
        }
        List<String> entriesToRemove = new ArrayList<>(mEntriesToRemoveAfterExpand);
        mEntriesToRemoveAfterExpand.clear();
        for (String key : entriesToRemove) {
            if (isHeadsUpEntry(key)) {
                // Maybe the heads-up was removed already
                removeEntry(key, REASON_ON_EXPANDING_FINISHED);
            }
        }
        if (!SuppressReorderingAllowedDuringInteraction.isEnabled()) {
            mWasTrackingHeadsUp = false;
        }
    }

    /**
     * Clears all managed notifications.
     */
    @Override
    public void releaseAllImmediately(@NonNull String reason) {
        // A copy is necessary here as we are changing the underlying map.  This would cause
        // undefined behavior if we iterated over the key set directly.
        ArraySet<String> keysToRemove = new ArraySet<>(mHeadsUpEntryMap.keySet());

        // Must get waiting keys before calling removeEntry, which clears waiting entries in
        // AvalancheController
        List<String> waitingKeysToRemove = mAvalancheController.getWaitingKeys();

        for (String key : keysToRemove) {
            removeEntry(key, reason + " (keysToRemove)");
        }
        for (String key : waitingKeysToRemove) {
            removeEntry(key, reason + " (waitingKeysToRemove)");
        }

        if (!SuppressReorderingAllowedDuringInteraction.isEnabled()) {
            mWasTrackingHeadsUp = false;
        }
    }

    /**
     * Returns the entry if it is managed by this manager.
     *
     * @param key key of notification
     * @return the entry
     */
    @VisibleForTesting
    @Nullable
    AlertingAdapter getAlert(@NonNull String key) {
        HeadsUpEntry headsUpEntry = mHeadsUpEntryMap.get(key);
        return headsUpEntry != null ? headsUpEntry.mEntry : null;
    }

    /**
     * Returns the stream of all current notifications managed by this manager.
     *
     * @return all entries
     */
    @NonNull
    @Override
    public Stream<AlertModel> getAllEntries() {
        return getAllAlerts().map(Function.identity());
    }

    private Stream<AlertingAdapter> getAllAlerts() {
        return getHeadsUpEntryList().stream().map(entry -> entry.mEntry);
    }

    public List<HeadsUpEntry> getHeadsUpEntryList() {
        List<HeadsUpEntry> entryList = new ArrayList<>(mHeadsUpEntryMap.values());
        entryList.addAll(mAvalancheController.getWaitingEntryList());
        return entryList;
    }

    /**
     * Whether or not there are any active notifications.
     *
     * @return true if there is an entry, false otherwise
     */
    @Override
    public boolean hasNotifications() {
        return !mHeadsUpEntryMap.isEmpty()
                || !mAvalancheController.getWaitingEntryList().isEmpty();
    }

    @Override
    public boolean isHeadsUpEntry(@NonNull String key) {
        return mHeadsUpEntryMap.containsKey(key) || mAvalancheController.isWaiting(key);
    }

    @Override
    public boolean isPinnedByUser(@NonNull String key) {
        HeadsUpEntry headsUpEntry = mHeadsUpEntryMap.get(key);
        if (headsUpEntry == null) {
            return false;
        }
        return headsUpEntry.getPinnedStatus().getValue() == PinnedStatus.PinnedByUser;
    }

    /**
     * @return When a HUN entry with the given key should be removed in milliseconds from now
     */
    @Override
    public long getEarliestRemovalTime(String key) {
        HeadsUpEntry entry = mHeadsUpEntryMap.get(key);
        if (entry != null) {
            return Math.max(0, entry.mEarliestRemovalTime - mSystemClock.elapsedRealtime());
        }
        return 0;
    }

    @VisibleForTesting
    boolean shouldHeadsUpBecomePinned(@NonNull NotificationEntry entry) {
        return shouldHeadsUpBecomePinned(new AlertingNotificationEntryImpl(entry));
    }

    private boolean shouldHeadsUpBecomePinned(@Nullable AlertingAdapter adapter) {
        if (adapter == null) {
            return false;
        }
        boolean pin = mStatusBarState == StatusBarState.SHADE && !mIsShadeOrQsExpanded;
        if (SceneContainerFlag.isEnabled()) {
            // If Quick Settings is fullscreen (in other words, fully expanded in single "accordion"
            // shade), then the HUN should always be pinned.
            pin |= mIsQsFullscreen;
        }
        if (mBypassController.getBypassEnabled()) {
            pin |= mStatusBarState == StatusBarState.KEYGUARD;
        }
        if (pin) {
            return true;
        }

        final HeadsUpEntry headsUpEntry = getHeadsUpEntry(adapter.getKey());
        if (headsUpEntry == null) {
            // This should not happen since shouldHeadsUpBecomePinned is always called after adding
            // the NotificationEntry into mHeadsUpEntryMap.
            return adapter.getHasFullScreenIntent();
        }
        return adapter.getHasFullScreenIntent() && !headsUpEntry.mWasUnpinned;
    }

    private void setEntryPinned(
            @NonNull HeadsUpManagerImpl.HeadsUpEntry headsUpEntry, PinnedStatus pinnedStatus,
            String reason) {
        AlertingAdapter entry = headsUpEntry.mEntry;
        mLogger.logSetEntryPinned(entry, pinnedStatus, reason);
        boolean isPinned = pinnedStatus.isPinned();
        if (!isPinned) {
            headsUpEntry.mWasUnpinned = true;
        }
        if (headsUpEntry.getPinnedStatus().getValue() != pinnedStatus) {
            headsUpEntry.setRowPinnedStatus(pinnedStatus);
            updatePinnedMode();
            if (isPinned) {
                entry.logPeekEvent(mUiEventLogger);
            }
            // TODO(b/325936094) use the isPinned Flow instead
            for (OnHeadsUpChangedListener listener : mListeners) {
                if (isPinned) {
                    listener.onHeadsUpPinned(entry);
                } else {
                    listener.onHeadsUpUnPinned(entry);
                }
            }
        }
    }

    /**
     * Manager-specific logic that should occur when an entry is added.
     *
     * @param headsUpEntry entry added
     */
    @VisibleForTesting
    void onEntryAdded(HeadsUpEntry headsUpEntry, PinnedStatus requestedPinnedStatus) {
        AlertingAdapter entry = headsUpEntry.mEntry;
        entry.setHeadsUp(true);
        PinnedStatus pinnedStatus = getNewPinnedStatusForEntry(headsUpEntry, requestedPinnedStatus);
        setEntryPinned(headsUpEntry, pinnedStatus, "onEntryAdded");
        EventLogTags.writeSysuiHeadsUpStatus(entry.getKey(), 1 /* visible */);
        for (OnHeadsUpChangedListener listener : mListeners) {
            // TODO(b/382509804): It's odd that if pinnedStatus == PinnedStatus.NotPinned, then we
            //  still send isHeadsUp=true to listeners. Is this causing bugs?
            listener.onHeadsUpStateChanged(entry, true);
        }
        updateTopHeadsUpFlow();
        updateHeadsUpFlow();

        if (StatusBarHeadline.isEnabled()) {
            Set<String> visible = new HashSet<>(mVisibleHuns.getValue());
            visible.add(entry.getKey());
            mVisibleHuns.setValue(visible);
        }
    }

    private PinnedStatus getNewPinnedStatusForEntry(
            HeadsUpEntry headsUpEntry, PinnedStatus requestedPinnedStatus) {
        AlertingAdapter entry = headsUpEntry.mEntry;
        if (NotificationBriefs.isEnabled()) {
            if (SceneContainerFlag.isEnabled() && mIsQsFullscreen) {
                return requestedPinnedStatus;
            } else if (mBypassController.getBypassEnabled()
                    && mStatusBarState == StatusBarState.KEYGUARD) {
                return requestedPinnedStatus;
            } else if (entry.getHasFullScreenIntent() && !headsUpEntry.mWasUnpinned) {
                return requestedPinnedStatus;
            } else if (mStatusBarState == StatusBarState.SHADE && !mIsShadeOrQsExpanded) {
                if (requestedPinnedStatus == PinnedStatus.PinnedBySystem) {
                    // downgrade to brief
                    return PinnedStatus.Briefing;
                } else {
                    return requestedPinnedStatus;
                }
            } else {
                // downgrade to unpinned
                return PinnedStatus.NotPinned;
            }
        } else {
            if (entry == null) {
                return PinnedStatus.NotPinned;
            }
            boolean shouldBecomePinned = shouldHeadsUpBecomePinned(entry);
            if (!shouldBecomePinned) {
                return PinnedStatus.NotPinned;
            }

            return requestedPinnedStatus;
        }
    }

    @Override
    public void removeAlertImmediately(@NonNull String key) {
        removeEntry(key, "HeadsUpRepository#removeAlertImmediately");
    }

    /**
     * Remove a notification from the alerting entries.
     *
     * @param key key of notification to remove
     */
    private void removeEntry(@NonNull String key, String reason) {
        HeadsUpEntry headsUpEntry = mHeadsUpEntryMap.get(key);
        boolean isWaiting;
        if (headsUpEntry == null) {
            headsUpEntry = mAvalancheController.getWaitingEntry(key);
            isWaiting = true;
        } else {
            isWaiting = false;
        }
        HeadsUpEntry finalHeadsUpEntry = headsUpEntry;
        Runnable runnable = () -> {
            mLogger.logRemoveEntry(key, reason, isWaiting);

            if (finalHeadsUpEntry == null) {
                return;
            }
            AlertingAdapter entry = finalHeadsUpEntry.mEntry;

            // If the notification is animating, we will remove it at the end of the animation.
            if (entry.isExpandAnimationRunning()) {
                return;
            }
            entry.demoteStickyHun();
            mHeadsUpEntryMap.remove(key);
            onEntryRemoved(finalHeadsUpEntry, reason);
            finalHeadsUpEntry.cancelAutoRemovalCallbacks(reason + " => removeEntry");
        };
        mAvalancheController.delete(headsUpEntry, runnable, reason + " => removeEntry");
    }

    /**
     * Manager-specific logic that should occur when an entry is removed.
     *
     * @param headsUpEntry entry removed
     * @param reason       why onEntryRemoved was called
     */
    @VisibleForTesting
    void onEntryRemoved(@NonNull HeadsUpEntry headsUpEntry, String reason) {
        AlertingAdapter entry = headsUpEntry.mEntry;
        entry.setHeadsUp(false);
        setEntryPinned(headsUpEntry, PinnedStatus.NotPinned, "onEntryRemoved");
        EventLogTags.writeSysuiHeadsUpStatus(entry.getKey(), 0 /* visible */);
        mLogger.logNotificationActuallyRemoved(entry);
        for (OnHeadsUpChangedListener listener : mListeners) {
            listener.onHeadsUpStateChanged(entry, false);
        }
        updateTopHeadsUpFlow();
        updateHeadsUpFlow();
        mEntriesToRemoveAfterExpand.remove(entry.getKey());
        if (!SuppressReorderingAllowedDuringInteraction.isEnabled()
                &&  mHeadsUpEntryMap.isEmpty()) {
            mWasTrackingHeadsUp = false;
        }

        if (StatusBarHeadline.isEnabled()) {
            Set<String> visible = new HashSet<>(mVisibleHuns.getValue());
            visible.remove(entry.getKey());
            mVisibleHuns.setValue(visible);
        }
    }

    private void updateTopHeadsUpFlow() {
        mTopHeadsUpRow.setValue(getTopHeadsUpEntry());
    }

    private void updateHeadsUpFlow() {
        mHeadsUpNotificationRows.setValue(new HashSet<>(mHeadsUpEntryMap.values()));
    }

    @Override
    @NonNull
    public Flow<HeadsUpRowRepository> getTopHeadsUpRow() {
        return mTopHeadsUpRow;
    }

    @Override
    @NonNull
    public Flow<Set<HeadsUpRowRepository>> getActiveHeadsUpRows() {
        return mHeadsUpNotificationRows;
    }

    @Override
    @NonNull
    public StateFlow<Boolean> isHeadsUpAnimatingAway() {
        return mHeadsUpAnimatingAway;
    }

    @Override
    public boolean isHeadsUpAnimatingAwayValue() {
        return mHeadsUpAnimatingAway.getValue();
    }

    /**
     * Called to notify the listeners that a HUN's animating away animation state has changed.
     */
    @Override
    public void onAlertAnimatingAwayChanged(@NonNull ExpandableNotificationRow row) {
        final AlertingAdapter adapter = getAlert(row.getEntryAdapter().getKey());
        if (adapter == null) return;
        for (OnHeadsUpChangedListener listener : mListeners) {
            listener.onHeadsUpAnimatingAwayChanged(adapter);
        }
    }

    /**
     * Called to notify the listeners that the HUN animating away animation has ended.
     */
    @Override
    public void onAlertAnimatingAwayEnded(@NonNull NotificationEntry entry) {
        final AlertingAdapter adapter = getAlert(entry.getKey());
        if (adapter == null) return;
        for (OnHeadsUpChangedListener listener : mListeners) {
            listener.onHeadsUpAnimatingAwayEnded(adapter);
        }
    }

    private void updatePinnedMode() {
        boolean hasPinnedNotification = hasPinnedNotificationInternal();
        mPinnedNotificationStatus = pinnedNotificationStatusInternal();
        if (hasPinnedNotification == mHasPinnedNotification) {
            return;
        }
        mLogger.logUpdatePinnedMode(hasPinnedNotification, mPinnedNotificationStatus);
        mHasPinnedNotification = hasPinnedNotification;
        if (mHasPinnedNotification) {
            MetricsLogger.count(mContext, "note_peek", 1);
        }
        for (OnHeadsUpChangedListener listener : mListeners) {
            listener.onHeadsUpPinnedModeChanged(mPinnedNotificationStatus);
        }
    }

    /**
     * Returns if the given notification is snoozed or not.
     */
    public boolean isSnoozed(@NonNull String packageName) {
        final String key = snoozeKey(packageName, mUser);
        Long snoozedUntil = mSnoozedPackages.get(key);
        if (snoozedUntil != null) {
            if (snoozedUntil > mSystemClock.elapsedRealtime()) {
                mLogger.logIsSnoozedReturned(key);
                return true;
            }
            mLogger.logPackageUnsnoozed(key);
            mSnoozedPackages.remove(key);
        }
        return false;
    }

    /**
     * Snoozes all current Heads Up Notifications.
     */
    @Override
    public void snooze() {
        debugLog("snooze() called");
        List<String> keySet = new ArrayList<>(mHeadsUpEntryMap.keySet());
        keySet.addAll(mAvalancheController.getWaitingKeys());
        for (String key : keySet) {
            HeadsUpEntry entry = getHeadsUpEntry(key);
            if (entry == null) {
                continue;
            }
            String snoozeKey = entry.mEntry.getSnoozeKey(mUser);
            if (snoozeKey == null) {
                continue;
            }
            mLogger.logPackageSnoozed(snoozeKey);
            mSnoozedPackages.put(snoozeKey, mSystemClock.elapsedRealtime() + mSnoozeLengthMs);
            debugLog("Snoozing: " + snoozeKey);
        }

        // TODO(b/525422895): move this to HeadsUpNotificationInteractor.
        if (StatusBarHeadline.isEnabled()) {
            mHunExpandables.setValue(Collections.emptyMap());
            mVisibleHuns.setValue(new HashSet<>());
        }
        releaseAllImmediately(REASON_SNOOZE);
    }

    @NonNull
    private static String snoozeKey(@NonNull String packageName, int user) {
        return user + "," + packageName;
    }

    @Override
    public void addSwipedOutNotification(@NonNull String key) {
        mSwipedOutKeys.add(key);
    }

    @Nullable
    @VisibleForTesting
    HeadsUpEntry getHeadsUpEntry(@NonNull String key) {
        HeadsUpEntry headsUpEntry = mHeadsUpEntryMap.get(key);
        if (headsUpEntry != null) {
            return headsUpEntry;
        }
        return mAvalancheController.getWaitingEntry(key);
    }

    /**
     * Returns the top Heads Up Notification, which appears to show at first.
     */
    @Nullable
    public AlertModel getTopEntry() {
        return getTopAdapter();
    }

    private AlertingAdapter getTopAdapter() {
        final HeadsUpEntry topEntry = getTopHeadsUpEntry();
        return (topEntry != null) ? topEntry.mEntry : null;
    }

    @Nullable
    private HeadsUpEntry getTopHeadsUpEntry() {
        if (mHeadsUpEntryMap.isEmpty()) {
            return null;
        }
        HeadsUpEntry topEntry = null;
        for (HeadsUpEntry entry : mHeadsUpEntryMap.values()) {
            if (topEntry == null || entry.compareTo(topEntry) < 0) {
                topEntry = entry;
            }
        }
        return topEntry;
    }

    /**
     * Sets the current user.
     */
    public void setUser(int user) {
        mUser = user;
    }

    /** Returns the ID of the current user. */
    public int getUser() {
        return mUser;
    }

    private String getEntryMapStr() {
        StringBuilder sb = new StringBuilder();

        sb.append("\n mHeadsUpEntryMap: ");
        if (mHeadsUpEntryMap.isEmpty()) {
            sb.append("(empty)");
        } else {
            List<HeadsUpEntry> entries = new ArrayList<>(mHeadsUpEntryMap.values());
            for (HeadsUpEntry entry : entries) {
                sb.append("\n  ").append(entry.mEntry.getKey());
            }
        }

        return sb.toString();
    }

    @Override
    public @Nullable Region getTouchableRegion() {
        final AlertingAdapter topEntry = getTopAdapter();
        // This call could be made in an inconsistent state while the pinnedMode hasn't been
        // updated yet, but callbacks leading out of the headsUp manager, querying it. Let's
        // therefore also check if the topEntry is null.
        if (!hasPinnedHeadsUp() || topEntry == null) {
            return null;
        } else {
            topEntry.writeTouchableRegion(mTouchableRegion, mHeadsUpInset);
            return mTouchableRegion;
        }
    }

    @Override
    public void setHeadsUpAnimatingAway(boolean headsUpAnimatingAway) {
        if (headsUpAnimatingAway != mHeadsUpAnimatingAway.getValue()) {
            for (OnHeadsUpPhoneListenerChange listener : mHeadsUpPhoneListeners) {
                listener.onHeadsUpAnimatingAwayStateChanged(headsUpAnimatingAway);
            }
            mHeadsUpAnimatingAway.setValue(headsUpAnimatingAway);
        }
    }

    private void onShadeOrQsExpanded(Boolean isExpanded) {
        if (isExpanded != mIsShadeOrQsExpanded) {
            mIsShadeOrQsExpanded = isExpanded;
            if (!SceneContainerFlag.isEnabled() && isExpanded) {
                mHeadsUpAnimatingAway.setValue(false);
            }
        }
    }

    private void onQsFullscreen(Boolean isQsFullscreen) {
        if (SceneContainerFlag.isUnexpectedlyInLegacyMode()) return;
        if (isQsFullscreen != mIsQsFullscreen) mIsQsFullscreen = isQsFullscreen;
    }

    private void onUserInteractingChanged(boolean isInteracting) {
        if (!SuppressReorderingAllowedDuringInteraction.isEnabled()) {
            return;
        }
        for (HeadsUpEntry entry : mHeadsUpEntryMap.values()) {
            entry.updateEntry(/* updatePostTime= */ false, "userInteractingChanged");
        }
    }


    @Override
    public void dump(@NonNull PrintWriter pw, @NonNull String[] args) {
        pw.println("HeadsUpManager state:");
        dumpInternal(pw, args);
    }

    private void dumpInternal(@NonNull PrintWriter pw, @NonNull String[] args) {
        pw.print("  mTouchAcceptanceDelay="); pw.println(mTouchAcceptanceDelay);
        pw.print("  mSnoozeLengthMs="); pw.println(mSnoozeLengthMs);
        pw.print("  now="); pw.println(mSystemClock.elapsedRealtime());
        pw.print("  mUser="); pw.println(mUser);
        List<HeadsUpEntry> entries = new ArrayList<>(mHeadsUpEntryMap.values());
        for (HeadsUpEntry entry : entries) {
            pw.println(entry.mEntry);
        }
        int n = mSnoozedPackages.size();
        pw.println("  snoozed packages: " + n);
        for (int i = 0; i < n; i++) {
            pw.print("    "); pw.print(mSnoozedPackages.valueAt(i));
            pw.print(", "); pw.println(mSnoozedPackages.keyAt(i));
        }
        pw.print("  mBarState=");
        pw.println(mStatusBarState);
        pw.print("  mTouchableRegion=");
        pw.println(mTouchableRegion);
        pw.print("  mWasTrackingHeadsUp=");
        pw.println(mWasTrackingHeadsUp);
    }

    @Override
    public boolean hasPinnedHeadsUp() {
        return mHasPinnedNotification;
    }

    @Override
    @NonNull
    public PinnedStatus pinnedHeadsUpStatus() {
        return mPinnedNotificationStatus;
    }

    private boolean hasPinnedNotificationInternal() {
        for (String key : mHeadsUpEntryMap.keySet()) {
            HeadsUpEntry entry = getHeadsUpEntry(key);
            if (entry != null && entry.mEntry.getPinnedStatus().isPinned()) {
                return true;
            }
        }
        return false;
    }

    private PinnedStatus pinnedNotificationStatusInternal() {
        for (String key : mHeadsUpEntryMap.keySet()) {
            HeadsUpEntry entry = getHeadsUpEntry(key);
            if (entry.mEntry.getPinnedStatus().isPinned()) {
                return entry.mEntry.getPinnedStatus();
            }
        }
        return PinnedStatus.NotPinned;
    }

    /**
     * Unpins all pinned Heads Up Notifications.
     *
     * @param userUnPinned The unpinned action is trigger by user real operation.
     */
    @Override
    public void unpinAll(boolean userUnPinned, @NonNull String reason) {
        for (String key : mHeadsUpEntryMap.keySet()) {
            HeadsUpEntry headsUpEntry = getHeadsUpEntry(key);
            if (headsUpEntry == null) {
                Log.wtf(TAG, "Couldn't find entry " + key + " in unpinAll");
                continue;
            }
            mLogger.logUnpinEntryRequest(key);
            Runnable runnable = () -> {
                mLogger.logUnpinEntry(key);

                setEntryPinned(headsUpEntry, PinnedStatus.NotPinned, reason + " => unpinAll");
                // maybe it got un sticky
                headsUpEntry.updateEntry(false /* updatePostTime */, "unpinAll");

                // when the user unpinned all of HUNs by moving one HUN, all of HUNs should not stay
                // on the screen.
                if (userUnPinned && headsUpEntry.mEntry.getMustStayOnScreen()) {
                    headsUpEntry.mEntry.setHeadsUpIsVisible();
                }
            };
            mAvalancheController.delete(headsUpEntry, runnable, "unpinAll");
        }
    }

    @Override
    public void setRemoteInputActive(@NonNull String key, boolean remoteInputActive) {
        HeadsUpEntry headsUpEntry = mHeadsUpEntryMap.get(key);
        if (headsUpEntry != null && headsUpEntry.mRemoteInputActive != remoteInputActive) {
            headsUpEntry.mRemoteInputActive = remoteInputActive;
            if (remoteInputActive) {
                headsUpEntry.mRemoteInputActivatedAtLeastOnce = true;
            }
            if (remoteInputActive) {
                headsUpEntry.cancelAutoRemovalCallbacks("setRemoteInputActive(true)");
            } else {
                headsUpEntry.updateEntry(false /* updatePostTime */, "setRemoteInputActive(false)");
            }
            updateTopHeadsUpFlow();
        }
    }

    @Override
    public void setGutsShown(@NonNull String key, boolean gutsShown) {
        HeadsUpEntry headsUpEntry = getHeadsUpEntry(key);
        if (headsUpEntry == null) return;
        if (headsUpEntry.mEntry.getPinnedStatus().isPinned() || !gutsShown) {
            headsUpEntry.setGutsShownPinned(gutsShown);
        }
    }

    /**
     * Pauses or resumes the auto-dismiss timer for a heads-up notification.
     *
     * @param entryKey the key of the notification entry
     * @param paused   true to pause the timer, false to resume
     */
    @Override
    public void setHeadsUpDismissTimerPaused(@NonNull String entryKey, boolean paused) {
        HeadsUpEntry headsUpEntry = getHeadsUpEntry(entryKey);
        if (headsUpEntry != null) {
            headsUpEntry.setPaused(paused);
        }
    }

    /**
     * Resets the timeout for heads up back to full duration.
     *
     * @param entryKey the key of the HeadsUpEntry
     */
    @Override
    public void resetTimeout(@NonNull String entryKey) {
        HeadsUpEntry headsUpEntry = getHeadsUpEntry(entryKey);
        if (headsUpEntry != null) {
            headsUpEntry.updateEntry(true /* updatePostTime */, "resetTimeout");
        }
    }

    @Override
    public void extendHeadsUp() {
        HeadsUpEntry topEntry = getTopHeadsUpEntryPhone();
        if (topEntry == null) {
            return;
        }
        topEntry.extendPulse();
    }

    @Nullable
    private HeadsUpEntry getTopHeadsUpEntryPhone() {
        if (SceneContainerFlag.isEnabled()) {
            return (HeadsUpEntry) mTopHeadsUpRow.getValue();
        } else {
            return getTopHeadsUpEntry();
        }
    }

    @NonNull
    @Override
    public StateFlow<Boolean> isTrackingHeadsUp() {
        return mTrackingHeadsUp;
    }

    @NonNull
    @Override
    public MutableStateFlow<Map<String, Expandable>> getHunExpandables() {
        return mHunExpandables;
    }

    @NonNull
    @Override
    public MutableStateFlow<Set<String>> getVisibleHuns() {
        return mVisibleHuns;
    }

    /**
     * Compare two entries and decide how they should be ranked.
     *
     * @return -1 if the first argument should be ranked higher than the second, 1 if the second
     * one should be ranked higher and 0 if they are equal.
     */
    @Override
    public int compare(@Nullable NotificationEntry a, @Nullable NotificationEntry b) {
        if (a == null || b == null) {
            return Boolean.compare(a == null, b == null);
        }
        HeadsUpEntry aEntry = getHeadsUpEntry(a.getKey());
        HeadsUpEntry bEntry = getHeadsUpEntry(b.getKey());
        if (aEntry == null || bEntry == null) {
            return Boolean.compare(aEntry == null, bEntry == null);
        }
        return aEntry.compareTo(bEntry);
    }

    /**
     * Set an entry to be expanded and therefore stick in the heads up area if it's pinned
     * until it's collapsed again.
     */
    @Override
    public void setExpanded(@NonNull String entryKey, @NonNull ExpandableNotificationRow row,
                            boolean expanded) {
        HeadsUpEntry headsUpEntry = getHeadsUpEntry(entryKey);
        if (headsUpEntry != null && row.getPinnedStatus().isPinned()) {
            headsUpEntry.setExpanded(expanded);
        }
    }

    /**
     * Notes that the user took an action on an entry that might indirectly cause the system or the
     * app to remove the notification.
     *
     * @param entryKey the key of the entry that might be indirectly removed by the user's action
     * @see #canRemoveImmediately(String)
     */
    public void setUserActionMayIndirectlyRemove(@NonNull String entryKey) {
        HeadsUpEntry headsUpEntry = getHeadsUpEntry(entryKey);
        if (headsUpEntry != null) {
            headsUpEntry.mUserActionMayIndirectlyRemove = true;
        }
    }

    /**
     * Whether or not the entry can be removed currently.  If it hasn't been on screen long enough
     * it should not be removed unless forced
     *
     * @param key the key to check if removable
     * @return true if the entry can be removed
     */
    @Override
    public boolean canRemoveImmediately(@NonNull String key) {
        if (mSwipedOutKeys.contains(key)) {
            // We always instantly dismiss views being manually swiped out.
            mSwipedOutKeys.remove(key);
            return true;
        }

        HeadsUpEntry headsUpEntry = mHeadsUpEntryMap.get(key);
        HeadsUpEntry topEntry = getTopHeadsUpEntryPhone();

        if (headsUpEntry == null || headsUpEntry != topEntry) {
            return true;
        }

        if (headsUpEntry.mUserActionMayIndirectlyRemove) {
            return true;
        }
        return headsUpEntry.wasShownLongEnough() || headsUpEntry.mEntry.isRowDismissed();
    }

    /**
     * @return true if the entry with the given key is (pinned and expanded) or (has an active
     * remote input)
     */
    @Override
    public boolean isSticky(String key) {
        HeadsUpEntry headsUpEntry = getHeadsUpEntry(key);
        if (headsUpEntry != null) {
            return headsUpEntry.isSticky();
        }
        return false;
    }

    @NonNull
    @VisibleForTesting
    HeadsUpEntry createHeadsUpEntry(NotificationEntry entry) {
        return createHeadsUpEntry(new AlertingNotificationEntryImpl(entry));
    }

    private HeadsUpEntry createHeadsUpEntry(AlertingAdapter adapter) {
        return new HeadsUpEntry(adapter);
    }

    @VisibleForTesting
    final OnReorderingAllowedListener mOnReorderingAllowedListener = () -> {
        mAvalancheController.setEnableAtRuntime(true);
        if (mHeadsUpEntryMap.isEmpty() && mAvalancheController.getWaitingKeys().isEmpty()) {
            if (!SuppressReorderingAllowedDuringInteraction.isEnabled()) {
                mWasTrackingHeadsUp = false;
            }
            return;
        }

        final AlertModel topEntry = getTopEntry();

        // Remove the top entry with hun disappear animation.
        final boolean removeTopEntryWithAnimation =
                SuppressReorderingAllowedDuringInteraction.isEnabled() || mWasTrackingHeadsUp;
        if (SceneContainerFlag.isEnabled() && removeTopEntryWithAnimation && topEntry != null) {
            removeEntry(topEntry.getKey(), "remove top entry on reordering");
        }

        mAnimationStateHandler.setHeadsUpGoingAwayAnimationsAllowed(false);
        releaseAllImmediately(REASON_REORDER_ALLOWED);
        mAnimationStateHandler.setHeadsUpGoingAwayAnimationsAllowed(true);
    };

    private final OnReorderingBannedListener mOnReorderingBannedListener = () -> {
        if (mAvalancheController != null) {
            // In open shade the first HUN is pinned, and visual stability logic prevents us from
            // unpinning this first HUN as long as the shade remains open. AvalancheController only
            // shows the next HUN when the currently showing HUN is unpinned, so we must disable
            // throttling here so that the incoming HUN stream is not forever paused. This is reset
            // when reorder becomes allowed.
            mAvalancheController.setEnableAtRuntime(false);

            // Note that we cannot do the above when
            // 1) The remove runnable runs because its delay means it may not run before shade close
            // 2) Reordering is allowed again (when shade closes) because the HUN appear animation
            // will have started by then
        }
    };

    private final StatusBarStateController.StateListener
            mStatusBarStateListener = new StatusBarStateController.StateListener() {
        @Override
        public void onStateChanged(int newState) {
            boolean wasKeyguard = mStatusBarState == StatusBarState.KEYGUARD;
            boolean isKeyguard = newState == StatusBarState.KEYGUARD;
            mStatusBarState = newState;

            if (wasKeyguard && !isKeyguard && mBypassController.getBypassEnabled()) {
                ArrayList<String> keysToRemove = new ArrayList<>();
                for (HeadsUpEntry entry : getHeadsUpEntryList()) {
                    if (entry.mEntry.isBubble() && !entry.isSticky()) {
                        keysToRemove.add(entry.mEntry.getKey());
                    }
                }
                for (String key : keysToRemove) {
                    removeEntry(key, "mStatusBarStateListener");
                }
            }
        }

        @Override
        public void onDozingChanged(boolean isDozing) {
            if (!isDozing) {
                // Let's make sure all huns we got while dozing time out within the normal timeout
                // duration. Otherwise they could get stuck for a very long time
                for (HeadsUpEntry entry : getHeadsUpEntryList()) {
                    entry.updateEntry(true /* updatePostTime */, "onDozingChanged(false)");
                }
            }
        }
    };

    /**
     * This represents a notification and how long it is in a heads up mode. It also manages its
     * lifecycle automatically when created. This class is public because it is exposed by methods
     * of AvalancheController that take it as param.
     */
    public class HeadsUpEntry implements Comparable<HeadsUpEntry>, HeadsUpRowRepository {
        /**
         * The timestamp when this entry becomes clickable. Set once on creation to enforce
         * an initial grace period without being extended by subsequent updates.
         */
        public long mEarliestTouchTime;

        /** The notification entry that this HUN represents. */
        @NonNull public final AlertingAdapter mEntry;
        /** The runnable to be called which will remove this HUN from the alerting state. */
        @NonNull private final Runnable mRemoveRunnable;

        public boolean mRemoteInputActivatedAtLeastOnce;
        public boolean mRemoteInputActive;
        public boolean mUserActionMayIndirectlyRemove;

        private boolean mExpanded;
        @VisibleForTesting
        boolean mWasUnpinned;

        private boolean mPaused;
        private long mPauseTime;

        public long mPostTime;
        public long mEarliestRemovalTime;

        /**
         * The Runnable to be called which will cancel {@link #mRemoveRunnable}.  This field holds
         * the return value of {@link DelayableExecutor#executeDelayed}, and running it will
         * unschedule the "timeout" operation for this alert (effectively extending the HUN).
         */
        @Nullable private Runnable mCancelRemoveRunnable;

        private boolean mGutsShownPinned;
        /** The *current* pinned status of this HUN. */
        private final MutableStateFlow<PinnedStatus> mPinnedStatus =
                StateFlowKt.MutableStateFlow(PinnedStatus.NotPinned);

        /**
         * The *requested* pinned status of this HUN. {@link AvalancheController} uses this value to
         * know if the current HUN needs to be removed so that a pinned-by-user HUN can show.
         */
        private PinnedStatus mRequestedPinnedStatus = PinnedStatus.NotPinned;

        /**
         * If the time this entry has been on was extended
         */
        private boolean extended;

        public HeadsUpEntry(@NonNull AlertingAdapter entry) {
            // Attach NotificationEntry for AvalancheController to log key and
            // record mPostTime for AvalancheController sorting
            mEntry = Objects.requireNonNull(entry);
            mRemoveRunnable = createRemoveRunnable(entry);

            mPostTime = mSystemClock.elapsedRealtime();
            mEarliestTouchTime = mPostTime + mTouchAcceptanceDelay;
            updateEntry(true /* updatePostTime */, "init");
        }

        @Override
        @NonNull
        public String getKey() {
            return mEntry.getKey();
        }

        @Override
        @NonNull
        public Object getElementKey() {
            return mEntry.getElementKey();
        }

        @Override
        @NonNull
        public StateFlow<PinnedStatus> getPinnedStatus() {
            return mPinnedStatus;
        }

        /** Sets what pinned status this HUN is requesting. */
        void setRequestedPinnedStatus(PinnedStatus pinnedStatus) {
            mRequestedPinnedStatus = pinnedStatus;
        }

        PinnedStatus getRequestedPinnedStatus() {
            return mRequestedPinnedStatus;
        }

        @VisibleForTesting
        void setRowPinnedStatus(PinnedStatus pinnedStatus) {
            mEntry.setPinnedStatus(pinnedStatus);
            mPinnedStatus.setValue(pinnedStatus);
        }

        /**
         * An interface that returns the amount of time left this HUN should show.
         */
        private interface FinishTimeUpdater {
            long updateAndGetTimeRemaining();
        }

        /**
         * Updates an entry's removal time.
         *
         * @param updatePostTime whether or not to refresh the post time
         */
        public void updateEntry(boolean updatePostTime, @Nullable String reason) {
            updateEntry(
                    updatePostTime,
                    /* updateEarliestRemovalTime= */ true,
                    /* ignoreSticky= */ false,
                    reason
            );
        }

        /**
         * Updates an entry's removal time.
         *
         * @param updatePostTime            whether or not to refresh the post time
         * @param updateEarliestRemovalTime whether this update should further delay removal
         * @param ignoreSticky              whether or not to ignore sticky and avoid canceling the
         *                                  removal callback for an entry
         * @param reason                    reason for the update
         */
        public void updateEntry(
                boolean updatePostTime,
                boolean updateEarliestRemovalTime,
                boolean ignoreSticky,
                @Nullable String reason) {
            Runnable runnable = () -> {
                mLogger.logUpdateEntry(mEntry, updatePostTime, reason);

                final long now = mSystemClock.elapsedRealtime();
                if (updateEarliestRemovalTime) {
                    if (mPinnedStatus.getValue() == PinnedStatus.PinnedByUser) {
                        mEarliestRemovalTime = now + mMinimumDisplayTimeForUserInitiated;
                    } else {
                        mEarliestRemovalTime = now + mMinimumDisplayTimeDefault;
                    }
                }

                if (updatePostTime) {
                    long newPostTime = Math.max(mPostTime, now);
                    if (mPaused && newPostTime > mPostTime) {
                        // When paused (e.g. hovered), advance pause time to prevent live updates
                        // from inflating the auto-dismiss timer when unpaused.
                        mPauseTime = newPostTime;
                    }
                    mPostTime = newPostTime;
                }
            };
            mAvalancheController.update(this, runnable, "updateEntry reason:"
                    + reason + " updatePostTime:" + updatePostTime);

            if (mPaused) {
                return;
            }

            if (!ignoreSticky && isSticky()) {
                cancelAutoRemovalCallbacks("updateEntry (sticky)");
                return;
            }

            FinishTimeUpdater finishTimeCalculator = () -> {
                RemainingDuration remainingDuration =
                        mAvalancheController.getDuration(this, mAutoDismissTime);

                if (remainingDuration instanceof RemainingDuration.HideImmediately) {
                    return 0;
                }

                int remainingTimeoutMs;
                if (isStickyForSomeTime()) {
                    remainingTimeoutMs = mStickyForSomeTimeAutoDismissTime;
                } else {
                    remainingTimeoutMs =
                            ((RemainingDuration.UpdatedDuration) remainingDuration).getDuration();
                }
                final long duration = getRecommendedHeadsUpTimeoutMs(remainingTimeoutMs);
                final long timeoutTimestamp =
                        mPostTime + duration + (extended ? mExtensionTime : 0);

                final long now = mSystemClock.elapsedRealtime();
                return Math.max(timeoutTimestamp, mEarliestRemovalTime) - now;
            };
            scheduleAutoRemovalCallback(finishTimeCalculator, "updateEntry (not sticky)");

            // Notify the manager, that the posted time has changed.
            updateTopHeadsUpFlow();

            mEntriesToRemoveAfterExpand.remove(mEntry.getKey());
        }

        private void extendPulse() {
            if (!extended) {
                extended = true;
                updateEntry(false, "extendPulse()");
            }
        }

        /**
         * Disables the initial touch acceptance delay. This should be used for HUNs
         * that the user explicitly opened (e.g., from a chip).
         */
        public void setImmediatelyTouchable() {
            mEarliestTouchTime = mPostTime;
        }

        /**
         * Whether or not the notification is "sticky" i.e. should stay on screen regardless
         * of the timer (forever) and should be removed externally.
         *
         * @return true if the notification is sticky
         */
        public boolean isSticky() {
            if (mGutsShownPinned) return true;

            // we don't consider pinned and expanded huns as sticky after the remote input
            // has been activated for them
            if (!mRemoteInputActive && mRemoteInputActivatedAtLeastOnce) {
                return false;
            }

            if (SuppressReorderingAllowedDuringInteraction.isEnabled()
                    && mShadeInteractor.isUserInteracting().getValue()) {
                return true;
            }

            // Promoted notifications are always shown as expanded, and we don't want them to ever
            // be sticky.
            boolean isStickyDueToExpansion =
                    mEntry.getPinnedStatus().isPinned() && mExpanded && !mEntry.isPromotedOngoing();

            return isStickyDueToExpansion
                    || mRemoteInputActive || mEntry.getHasFullScreenIntent();
        }

        public boolean isStickyForSomeTime() {
            return mEntry.isStickyAndNotDemoted();
        }

        /**
         * Whether the notification has been on screen long enough and can be removed.
         *
         * @return true if the notification has been on screen long enough
         */
        public boolean wasShownLongEnough() {
            return mEarliestRemovalTime < mSystemClock.elapsedRealtime();
        }

        public int compareNonTimeFields(HeadsUpEntry headsUpEntry) {
            boolean selfFullscreen = mEntry.getHasFullScreenIntent();
            boolean otherFullscreen = headsUpEntry.mEntry.getHasFullScreenIntent();
            if (selfFullscreen && !otherFullscreen) {
                return -1;
            } else if (!selfFullscreen && otherFullscreen) {
                return 1;
            }

            boolean selfCall = mEntry.isCriticalCallNotif();
            boolean otherCall = headsUpEntry.mEntry.isCriticalCallNotif();

            if (selfCall && !otherCall) {
                return -1;
            } else if (!selfCall && otherCall) {
                return 1;
            }

            if (mRemoteInputActive && !headsUpEntry.mRemoteInputActive) {
                return -1;
            } else if (!mRemoteInputActive && headsUpEntry.mRemoteInputActive) {
                return 1;
            }
            return 0;
        }

        /**
         * Determines the priority of the next HUN, comparing to the current HUN
         */
        @NonNull
        public NextHunPriority getNextHunPriority(HeadsUpEntry nextHeadsUpEntry) {
            AlertingAdapter nextEntry = nextHeadsUpEntry.mEntry;

            boolean currentCritical =
                    mEntry.getHasFullScreenIntent() || mEntry.isCriticalCallNotif();
            boolean nextHasFsi = nextEntry.getHasFullScreenIntent();
            boolean nextIsCriticalCall = nextEntry.isCriticalCallNotif();

            if (nextHasFsi || nextIsCriticalCall) {
                // If next is critical, replace immediately regardless of current
                StringBuilder messageBuilder = new StringBuilder("Next is critical for:");
                if (nextIsCriticalCall) messageBuilder.append(" critical call");
                if (nextHasFsi) messageBuilder.append(" has FSI");
                return new NextHunPriority.ReplaceImmediately(messageBuilder.toString());
            }

            if (currentCritical) {
                return NextHunPriority.LowerPriority.INSTANCE;
            }

            if (mRemoteInputActive && !nextHeadsUpEntry.mRemoteInputActive) {
                return NextHunPriority.LowerPriority.INSTANCE;
            } else if (!mRemoteInputActive && nextHeadsUpEntry.mRemoteInputActive) {
                return NextHunPriority.HigherPriority.INSTANCE;
            }
            return NextHunPriority.SamePriority.INSTANCE;
        }

        public int compareTo(@NonNull HeadsUpEntry headsUpEntry) {
            boolean isPinned = mEntry.getPinnedStatus().isPinned();
            boolean otherPinned = headsUpEntry.mEntry.getPinnedStatus().isPinned();
            if (isPinned && !otherPinned) {
                return -1;
            } else if (!isPinned && otherPinned) {
                return 1;
            }
            int nonTimeCompareResult = compareNonTimeFields(headsUpEntry);
            if (nonTimeCompareResult != 0) {
                return nonTimeCompareResult;
            }
            if (mPostTime > headsUpEntry.mPostTime) {
                return -1;
            } else if (mPostTime == headsUpEntry.mPostTime) {
                return mEntry.getKey().compareTo(headsUpEntry.mEntry.getKey());
            } else {
                return 1;
            }
        }

        @Override
        public int hashCode() {
            int result = mEntry.getKey().hashCode();
            result = 31 * result;
            return result;
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) return true;
            if (!(o instanceof HeadsUpEntry otherHeadsUpEntry)) return false;
            return mEntry.getKey().equals(otherHeadsUpEntry.mEntry.getKey());
        }

        public void setExpanded(boolean expanded) {
            if (this.mExpanded == expanded) {
                return;
            }

            this.mExpanded = expanded;
            if (expanded) {
                cancelAutoRemovalCallbacks("setExpanded(true)");
            } else {
                updateEntry(false /* updatePostTime */, "setExpanded(false)");
            }
        }

        /**
         * Pauses or resumes the auto-dismiss timer for this heads-up entry.
         *
         * <p>When paused, the notification will not be automatically dismissed. When resumed, the
         * auto-dismiss timer continues from where it left off.
         *
         * @param paused {@code true} to pause the auto-dismiss timer, {@code false} to resume.
         */
        public void setPaused(boolean paused) {
            if (mPaused == paused) {
                return;
            }
            mPaused = paused;
            if (paused) {
                cancelAutoRemovalCallbacks("paused");
                mPauseTime = mSystemClock.elapsedRealtime();
            } else {
                final long pausedDuration = mSystemClock.elapsedRealtime() - mPauseTime;
                mPostTime += pausedDuration;
                updateEntry(/* updatePostTime= */ false, "resumed");
            }
        }

        public void setGutsShownPinned(boolean gutsShownPinned) {
            if (mGutsShownPinned == gutsShownPinned) {
                return;
            }

            mGutsShownPinned = gutsShownPinned;
            if (gutsShownPinned) {
                cancelAutoRemovalCallbacks("setGutsShownPinned(true)");
            } else {
                updateEntry(false /* updatePostTime */, "setGutsShownPinned(false)");
            }
        }

        /**
         * Clear any pending removal runnables.
         */
        public void cancelAutoRemovalCallbacks(@Nullable String reason) {
            Runnable cancellationRunnable = () -> {
                final boolean removed = cancelAutoRemovalCallbackInternal();

                if (removed) {
                    mLogger.logAutoRemoveCanceled(mEntry, reason);
                }
            };
            if (isHeadsUpEntry(mEntry.getKey())) {
                mAvalancheController.update(this, cancellationRunnable,
                        reason + " cancelAutoRemovalCallbacks");
            } else {
                // Just removed
                cancellationRunnable.run();
            }
        }

        private void scheduleAutoRemovalCallback(FinishTimeUpdater finishTimeCalculator,
                                                 @NonNull String reason) {
            Runnable runnable = () -> {
                long delayMs = finishTimeCalculator.updateAndGetTimeRemaining();

                final boolean deletedExistingRemovalRunnable = cancelAutoRemovalCallbackInternal();
                mCancelRemoveRunnable = mExecutor.executeDelayed(mRemoveRunnable, delayMs);

                if (deletedExistingRemovalRunnable) {
                    mLogger.logAutoRemoveRescheduled(mEntry, delayMs, reason);
                } else {
                    mLogger.logAutoRemoveScheduled(mEntry, delayMs, reason);
                }
            };
            mAvalancheController.update(this, runnable,
                    reason + " scheduleAutoRemovalCallback");
        }

        public boolean cancelAutoRemovalCallbackInternal() {
            final boolean scheduled = (mCancelRemoveRunnable != null);

            if (scheduled) {
                mCancelRemoveRunnable.run();  // Delete removal runnable from Executor queue
                mCancelRemoveRunnable = null;
            }

            return scheduled;
        }

        /**
         * Remove the entry at the earliest allowed removal time.
         */
        public void removeAsSoonAsPossible() {
            FinishTimeUpdater finishTimeCalculator = () ->
                    mEarliestRemovalTime - mSystemClock.elapsedRealtime();
            scheduleAutoRemovalCallback(finishTimeCalculator, "removeAsSoonAsPossible");
        }

        /** Creates a runnable to remove this notification from the alerting entries. */
        @NonNull
        private Runnable createRemoveRunnable(AlertingAdapter entry) {
            return () -> {
                if (mTrackingHeadsUp.getValue()) {
                    mEntriesToRemoveAfterExpand.add(entry.getKey());
                    mLogger.logRemoveEntryAfterExpand(entry);
                } else if (mVisualStabilityProvider.isReorderingAllowed()
                        || entry.isShowingPulsing()) {
                    removeEntry(entry.getKey(), "createRemoveRunnable");
                }
            };
        }


        /**
         * Get user-preferred or default timeout duration. The larger one will be returned.
         *
         * @return milliseconds before auto-dismiss
         */
        private int getRecommendedHeadsUpTimeoutMs(int requestedTimeout) {
            return mAccessibilityMgr.getRecommendedTimeoutMillis(
                    requestedTimeout,
                    AccessibilityManager.FLAG_CONTENT_CONTROLS
                            | AccessibilityManager.FLAG_CONTENT_ICONS
                            | AccessibilityManager.FLAG_CONTENT_TEXT);
        }
    }
}
