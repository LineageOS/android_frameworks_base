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

package com.android.server.wm;

import static android.view.Display.INVALID_DISPLAY;
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_FLAG_DISPLAY_LEVEL_TRANSITION;
import static android.window.DesktopExperienceFlags.ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT;
import static android.window.DesktopExperienceFlags.ENABLE_DISPLAY_DISCONNECT_INTERACTION;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.Rect;
import android.hardware.display.DisplayManagerInternal.DisplayInfos;
import android.hardware.display.DisplayManagerInternal.MultiDisplayListener;
import android.util.Slog;
import android.util.SparseArray;
import android.view.Display;
import android.view.DisplayInfo;
import android.view.SurfaceControl;
import android.window.DisplayAreaInfo;
import android.window.TransitionRequestInfo;
import android.window.TransitionRequestInfo.DisplayChange;

import java.util.ArrayList;
import java.util.List;

/**
 * Class responsible for receiving updates about changes in displays from DisplayManager
 * and applying these changes to the WindowManager hierarchy.
 *
 * <p><b>High-Level Flow:</b>
 * <ol>
 *   <li><b>Receive Update</b>
 *   <p>
 *       {@link android.hardware.display.DisplayManagerInternal} (DisplayManager) sends a bundled
 *       update of all displays via
 *       {@link #onDisplaysChanged(DisplayInfos, SurfaceControl.Transaction)}. This includes
 *       the latest {@link DisplayInfos} that has a snapshot of properties for all displays (like
 *       display size) and an optional {@link SurfaceControl.Transaction} containing a mode update
 *       token.
 *   <li><b>Queue/Wait</b>
 *   <p>
 *       The update is queued in the Shell transition system via
 *       {@code startCollectOrQueue}. Execution is deferred if there are in-flight transitions.
 *   <li><b>Apply Changes</b>
 *   <p>
 *       Once the transition is ready to collect, {@code applyDisplayInfos}
 *       iterates through the displays and applies the new {@link DisplayInfo} to the respective
 *       {@link DisplayContent} instances. It handles display additions, modifications,
 *       and removals. DisplayContents upon receiving DisplayInfos add themselves as participants
 *       of the transition if there are changes to their properties.
 *   <li><b>Synchronize with SurfaceFlinger</b>
 *   <p>
 *       If DisplayManager provided a transaction with a
 *       mode update token, it is merged into the transition's start transaction. This ensures that
 *       SurfaceFlinger only proceeds with the physical mode switch after WindowManager has
 *       applied the corresponding window resizes, preventing flickers.
 * </ol>
 */
class DisplayUpdater implements MultiDisplayListener {

    // TODO: b/448471638 - disable by default after rolling out to nextfood
    // Verbose logging is currently enabled to debug potential issues during development
    private static final boolean DEBUG = true;

    private static final String TAG = "DisplayUpdater";

    private final RootWindowContainer mRootWindowContainer;
    private final DisplayUnblocker mDisplayUnblocker;

    private DisplayInfos mLastDisplayInfos;
    private SurfaceControl.Transaction mTransaction = null;

    DisplayUpdater(RootWindowContainer rootWindowContainer, DisplayUnblocker displayUnblocker) {
        mRootWindowContainer = rootWindowContainer;
        mDisplayUnblocker = displayUnblocker;
        mRootWindowContainer.mDisplayManagerInternal.registerMultiDisplayListener(this,
                mRootWindowContainer.mService.mUiHandler);
    }

    /**
     * Called by DisplayManager on any display change, executed on the UiThread
     */
    @Override
    public void onDisplaysChanged(
            @NonNull DisplayInfos displayInfos,
            @Nullable SurfaceControl.Transaction transaction) {
        synchronized (mRootWindowContainer.mService.mGlobalLock) {
            onDisplaysChanged(displayInfos, transaction, /* onChangesApplied= */ null);
        }
    }

    /**
     * Requests an update of all displays, it will schedule retrieval of the latest displays state
     * whenever transition queue is idle, and apply the latest DisplayManager state to WindowManager
     * using a Shell transition
     *
     * @param onChangesApplied a callback that will be invoked after the changes are applied to
     *                         WM Core hierarchy (DisplayContents are updated)
     */
    void updateDisplays(@Nullable Runnable onChangesApplied) {
        final DisplayInfos displays = mRootWindowContainer.mDisplayManagerInternal
                .getNonOverrideDisplayInfos();
        onDisplaysChanged(displays, /* transaction= */ null, onChangesApplied);
    }

    /**
     * Processes an update in displays coming from DisplayManager.
     * <p>
     * When DisplayManager sends a non-null {@link SurfaceControl.Transaction} together with
     * the displays update, WindowManager must merge it into the transition's sync transaction.
     * If the update does not cause WM state changes, the transaction should be applied immediately.
     * <p>
     * Currently, this mechanism is used to synchronize physical display mode switches in
     * SurfaceFlinger with window resizes in WM, preventing flickers by ensuring both
     * apply atomically. DisplayManager passes a special marker in the transaction to signal
     * SurfaceFlinger to continue with the display mode switch.
     *
     * @param displayInfos object that contains the new display parameters for all displays
     * @param transaction optional transaction that must be applied together with the respective
     *                    WindowManager changes if there are any
     * @param onChangesApplied callback to be invoked after the changes are applied to WM hierarchy
     */
    private void onDisplaysChanged(@NonNull DisplayInfos displayInfos,
            @Nullable SurfaceControl.Transaction transaction, @Nullable Runnable onChangesApplied) {
        final Transition transition = new Transition(TRANSIT_CHANGE,
                /* flags= */ TRANSIT_FLAG_DISPLAY_LEVEL_TRANSITION,
                mRootWindowContainer.mTransitionController,
                mRootWindowContainer.mTransitionController.mSyncEngine);

        mLastDisplayInfos = displayInfos;

        // Store the transaction passed from DisplayManager. This transaction may contain a token
        // that unblocks SurfaceFlinger to proceed with the physical mode switch.
        storeDisplayTransaction(transaction);

        mRootWindowContainer.mTransitionController.startCollectOrQueue(transition, deferred -> {
            final DisplayInfos displays = mLastDisplayInfos;

            if (DEBUG) {
                Slog.d(TAG, "updateDisplays: started collecting, received display infos = "
                        + displays.displayInfos());
            }

            mDisplayUnblocker.onCollectionStarted(transition, displays);
            mRootWindowContainer.mWmService.mAtmService.mChainTracker.start("dispChg", transition);
            mRootWindowContainer.mWmService.mAtmService.deferWindowLayout();

            try {
                // Apply the new DisplayInfo to DisplayContents, updating the WindowManager
                // hierarchy.
                final List<DisplayChange> displayChanges = applyDisplayInfos(transition,
                        displays.displayInfos());
                if (onChangesApplied != null) onChangesApplied.run();
                final boolean shouldStartTransition = !transition.mParticipants.isEmpty();
                updateContentModeIfNeeded(shouldStartTransition ? transition : null);

                // Merge the transaction from DMS (containing the mode update token) into the
                // transition's start transaction. This ensures that SurfaceFlinger applies the
                // mode switch synchronously with the window resizes contained in this transition.
                if (mTransaction != null) {
                    transition.addDisplayUpdateTransaction(mTransaction);
                    mTransaction = null;
                }

                if (shouldStartTransition) {
                    mDisplayUnblocker.onDisplayChangesApplied(transition);
                    mRootWindowContainer.mTransitionController.requestStartTransition(transition,
                            /* startTask= */ null, /* remoteTransition= */ null, displayChanges);
                } else {
                    if (DEBUG) {
                        Slog.d(TAG, "Transition aborted: no participants");
                    }
                    transition.abort();
                }
            } finally {
                mRootWindowContainer.mWmService.mAtmService.continueWindowLayout();
                mRootWindowContainer.mWmService.mAtmService.mChainTracker.end();
            }
        });
    }

    private void storeDisplayTransaction(@Nullable SurfaceControl.Transaction transaction) {
        if (transaction == null) return;
        if (mTransaction == null) {
            mTransaction = mRootWindowContainer.mWmService.mTransactionFactory.get();
        }
        mTransaction.merge(transaction);
    }

    private void updateContentModeIfNeeded(@Nullable Transition transition) {
        if (!ENABLE_DISPLAY_CONTENT_MODE_MANAGEMENT.isTrue()) return;
        mRootWindowContainer.forAllDisplays(displayContent -> {
            final boolean displayContentInReparentTransition = transition != null
                    && ENABLE_DISPLAY_DISCONNECT_INTERACTION.isTrue()
                    && (transition.isDestinationForDisconnectDisplay(displayContent.mDisplayId)
                    || transition.isDisconnectDisplaySource(displayContent.mDisplayId));

            // If the display content is in a transition, make the
            // transition responsible for calling this.
            // Otherwise, do it now.
            if (!displayContentInReparentTransition) {
                displayContent.updateContentMode();
            }
        });
    }

    private List<DisplayChange> applyDisplayInfos(Transition transition,
            SparseArray<DisplayInfo> newDisplayInfos) {
        StringBuilder debugLog;
        if (DEBUG) {
            debugLog = new StringBuilder("applyDisplayInfos: applying changes for transition #"
                    + transition.getSyncId() + ":\n");
        }

        final List<DisplayChange> displayChanges = new ArrayList<>();
        for (int i = 0; i < newDisplayInfos.size(); i++) {
            final int displayId = newDisplayInfos.keyAt(i);
            final DisplayContent displayContent = mRootWindowContainer.getDisplayContent(displayId);
            final DisplayInfo newDisplayInfo = newDisplayInfos.valueAt(i);

            if (displayContent == null) {
                // Display is connected
                final DisplayContent display = mRootWindowContainer.getDisplayContentOrCreate(
                        displayId);
                if (display == null) {
                    continue;
                }

                display.onDisplayInfoUpdated(newDisplayInfo);
                mRootWindowContainer.setShouldShowSystemDecorationsForNewDisplay(display);
                // Even when isSystemDecorationsSupported() is false, a display may support Home
                // (e.g. virtual displays created with setHomeSupported(true)). Calling
                // startSystemDecorations starts Home and notifies DisplayPolicy, which internally
                // checks isHomeSupported to start Wallpaper on secondary displays while checking
                // isSystemDecorationsSupported to start status/navigation bars.
                // TODO(b/540361838): Clean up DisplayPolicy#notifyDisplayAddSystemDecorations and
                // RootWindowContainer#startSystemDecorations so Home and Wallpaper initialization
                // are cleanly decoupled from system decorations support.
                if (display.isSystemDecorationsSupported() || display.isHomeSupported()) {
                    mRootWindowContainer.startSystemDecorations(
                            display, /* reason= */ "displayAdded");
                }

                transition.collectExistenceChange(display);

                if (DEBUG) {
                    debugLog.append("- Added [id=").append(displayId).append("]:\n")
                            .append("    displayInfo=").append(newDisplayInfo)
                            .append("\n");
                }
            } else {
                // Display is changed
                final Rect startBounds = new Rect(displayContent.getBounds());
                final int fromRotation = displayContent.getRotation();
                final String fromUniqueId = displayContent.getDisplayInfo().uniqueId;
                final int disconnectReparentDisplayId = handleReparentOnChangeIfNeeded(transition,
                        displayContent, newDisplayInfo);

                final boolean wasSysDecorsSupported = displayContent.isSystemDecorationsSupported()
                        || displayContent.isHomeSupported();
                displayContent.onDisplayInfoUpdated(newDisplayInfo);
                // Only set the initial shouldShowSystemDecors value for new displays that haven't
                // started system decorations yet. Calling this unconditionally on every display
                // change causes updateContentMode() to early return and skip tearing down tasks and
                // decorations, then breaks the mirroring mode.
                if (!displayContent.mSystemDecorationsStarted) {
                    mRootWindowContainer.setShouldShowSystemDecorationsForNewDisplay(
                            displayContent);
                }
                final boolean isSysDecorsSupported = displayContent.isSystemDecorationsSupported()
                        || displayContent.isHomeSupported();
                // Some other component (e.g. Launcher or SystemUI) may have reactively created the
                // DisplayContent before DisplayUpdater processes the display addition (e.g. via
                // attachWindowContextToDisplayArea). In this case, the display already exists when
                // we get here, so it is processed as a "Changed" event. We must ensure that system
                // decorations are still started for such reactively created displays.
                // TODO(b/531658160): Investigate restricting DisplayContent creation strictly to
                // DisplayUpdater.
                if (!displayContent.mSystemDecorationsStarted && isSysDecorsSupported) {
                    mRootWindowContainer.startSystemDecorations(displayContent,
                            /* reason= */ "displayAdded");
                } else if (!wasSysDecorsSupported && isSysDecorsSupported) {
                    mRootWindowContainer.startSystemDecorations(displayContent,
                            /* reason= */ "displayChanged");
                }

                final DisplayChange displayChange = createDisplayChange(fromRotation, startBounds,
                        fromUniqueId, disconnectReparentDisplayId, displayContent);

                final boolean isInTransition = transition.isInTransition(displayContent);
                if (isInTransition) {
                    displayChanges.add(displayChange);
                }

                if (DEBUG) {
                    debugLog.append("- Changed [id=").append(displayId).append("]:\n")
                            .append("    displayInfo=").append(newDisplayInfo)
                            .append("    inTransition=").append(isInTransition)
                            .append("\n");
                }
            }

            transition.setReady(displayContent, /* ready= */ true);
            mRootWindowContainer.mWmService.mPossibleDisplayInfoMapper.removePossibleDisplayInfos(
                    displayId);
        }

        // Displays are removed
        mRootWindowContainer.forAllDisplays(displayContent -> {
            final int displayId = displayContent.getDisplayId();
            if (!newDisplayInfos.contains(displayId)) {
                if (displayContent.isDefaultDisplay) {
                    throw new IllegalArgumentException("Can't remove the primary display.");
                }

                if (!handleReparentOnRemoveIfNeeded(transition, displayContent, displayChanges)) {
                    transition.collectExistenceChange(displayContent);
                    removeDisplayContent(displayContent);
                    transition.setReady(displayContent, /* ready= */ true);
                }

                if (DEBUG) {
                    debugLog.append("- Removed [id=").append(displayId).append("]\n");
                }
            }
        });

        mRootWindowContainer.updateDisplayImePolicyCache();

        if (DEBUG && debugLog != null) {
            Slog.d(TAG, debugLog.toString());
        }

        return displayChanges;
    }

    /**
     * Updates the transition to reparent the display content to another display, if the current
     * display becomes unable to host tasks. This should be called before the new display info
     * is applied to display content.
     *
     * @return Target display ID where the content should be moved to, or INVALID_DISPLAY
     *         if no changes should be made
     */
    private int handleReparentOnChangeIfNeeded(Transition transition,
            DisplayContent displayContent, DisplayInfo newDisplayInfo) {
        final boolean willStopHostingTasks = ENABLE_DISPLAY_DISCONNECT_INTERACTION.isTrue()
                && !newDisplayInfo.canHostTasks && displayContent.getDisplayInfo().canHostTasks;
        if (!willStopHostingTasks) return INVALID_DISPLAY;

        // Collect the DisplayContent before running
        // onStartCollect so callers
        // can refer against whether or not it is a participant.
        transition.collect(displayContent);

        // If the display has become unable to host tasks,
        // identify a potential reparent display.
        final int reparentContentToDisplay = chooseDisplayToReparentTo();
        transition.addDisconnectReparentDisplay(newDisplayInfo.displayId,
                reparentContentToDisplay);
        return reparentContentToDisplay;
    }

    /**
     * Updates the transition to reparent the display content to another display, if the current
     * display is removed and the content needs to be moved to another display.
     *
     * @return true, if the transition was updated to handle reparenting on remove
     */
    private boolean handleReparentOnRemoveIfNeeded(Transition transition,
            DisplayContent displayContent, List<DisplayChange> outDisplayChanges) {
        if (!ENABLE_DISPLAY_DISCONNECT_INTERACTION.isTrue()
                || displayContent.shouldDestroyContentOnRemove()) return false;

        final int disconnectReparentDisplay = chooseDisplayToReparentTo();
        transition.addDisconnectReparentDisplay(displayContent.getDisplayId(),
                disconnectReparentDisplay);
        transition.collectExistenceChange(displayContent);
        transition.setAllReady();

        DisplayChange displayChange = new DisplayChange(displayContent.getDisplayAreaInfo());
        displayChange.setDisconnectReparentDisplay(disconnectReparentDisplay);
        outDisplayChanges.add(displayChange);

        mRootWindowContainer.mTransitionController.mStateValidators.add(() -> {
            // Ensure the display content is removed even
            // if the transition does not successfully finish.
            removeDisplayContent(displayContent);
        });
        return true;
    }

    private void removeDisplayContent(DisplayContent displayContent) {
        if (displayContent.isRemoving() || displayContent.isRemoved()) {
            Slog.e(TAG, "DisplayContent already removed or removing.");
            return;
        }
        displayContent.remove();
        mRootWindowContainer.mWmService.mPossibleDisplayInfoMapper.removePossibleDisplayInfos(
                displayContent.mDisplayId);
    }

    @NonNull
    private TransitionRequestInfo.DisplayChange createDisplayChange(int fromRotation,
            @NonNull Rect startBounds, @Nullable String fromUniqueId, int disconnectReparentDisplay,
            @NonNull DisplayContent displayContent) {
        final int toRotation = displayContent.getRotation();
        final boolean physicalDisplayChanged = fromUniqueId != null
                && !fromUniqueId.equals(displayContent.getDisplayInfo().uniqueId);
        final DisplayAreaInfo displayAreaInfo = displayContent.getDisplayAreaInfo();
        if (com.android.graphics.surfaceflinger.flags.Flags.modesetMultiDisplay()) {
            // Pre-populate target rotation config because layout deferral
            // during transition collection might cause getDisplayAreaInfo()
            // to return stale config.
            displayContent.computeScreenConfiguration(displayAreaInfo.configuration, toRotation);
        }
        final TransitionRequestInfo.DisplayChange displayChange =
                new TransitionRequestInfo.DisplayChange(displayAreaInfo);
        displayChange.setStartAbsBounds(startBounds);
        displayChange.setStartRotation(fromRotation);
        displayChange.setDisconnectReparentDisplay(disconnectReparentDisplay);
        displayChange.setPhysicalDisplayChanged(physicalDisplayChanged);
        displayChange.setEndInsetsState(displayContent.getInsetsStateForRotation(toRotation));
        return displayChange;
    }

    private int chooseDisplayToReparentTo() {
        final ActivityTaskManagerService atmService = mRootWindowContainer.mWmService.mAtmService;
        final int disconnectReparentDisplay =
                atmService.getUserManagerInternal().getMainDisplayAssignedToUser(
                        atmService.getCurrentUserId());
        return disconnectReparentDisplay == INVALID_DISPLAY ? Display.DEFAULT_DISPLAY
                : disconnectReparentDisplay;
    }
}
