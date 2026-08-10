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

package com.android.wm.shell.dagger.desktop;

import android.annotation.NonNull;
import android.content.Context;
import android.os.Handler;
import android.window.TaskSnapshotManager;

import com.android.internal.jank.InteractionJankMonitor;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.TaskStackListenerImpl;
import com.android.wm.shell.common.suppliers.TransactionSupplier;
import com.android.wm.shell.dagger.DynamicOverride;
import com.android.wm.shell.dagger.WMSingleton;
import com.android.wm.shell.desktopmode.DesktopModeShellCommandHandler;
import com.android.wm.shell.desktopmode.DesktopTaskFocusSnapshotHandler;
import com.android.wm.shell.desktopmode.DesktopTasksController;
import com.android.wm.shell.desktopmode.DesktopTransitionPlanner;
import com.android.wm.shell.desktopmode.DesktopUserRepositories;
import com.android.wm.shell.desktopmode.ShellDesktopState;
import com.android.wm.shell.desktopmode.SlideToDeskFromFullscreenTransitionHandler;
import com.android.wm.shell.desktopmode.SnapController;
import com.android.wm.shell.desktopmode.animation.DesktopModeAnimationConfig;
import com.android.wm.shell.desktopmode.desktoptaskshandlers.DesktopTasksTransitionHandler;
import com.android.wm.shell.desktopmode.desktopwallpaperactivity.DesktopWallpaperActivityTokenProvider;
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekController;
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekState;
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekTouchMonitor;
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekTouchMonitorManager;
import com.android.wm.shell.desktopmode.homescreenpeeking.DesktopHomeScreenPeekTransitionHandler;
import com.android.wm.shell.desktopmode.multidesks.DeskExitPolicy;
import com.android.wm.shell.desktopmode.multidesks.DesksController;
import com.android.wm.shell.desktopmode.multidesks.DesksOrganizer;
import com.android.wm.shell.shared.annotations.ShellAnimationThread;
import com.android.wm.shell.shared.annotations.ShellMainThread;
import com.android.wm.shell.shared.desktopmode.DesktopConfig;
import com.android.wm.shell.shared.desktopmode.DesktopState;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.transition.Transitions;

import dagger.Lazy;
import dagger.Module;
import dagger.Provides;

import java.util.Optional;

/**
 * Provides Desktop Shell implementation components to Dagger dependency Graph.
 */
@Module
public class DesktopModule {

    @WMSingleton
    @Provides
    static DesksController provideDesksController(
            @NonNull ShellController shellController,
            @DynamicOverride @NonNull DesktopUserRepositories userRepositories,
            @NonNull DesktopConfig desktopConfig,
            @NonNull DesktopState desktopState,
            @NonNull DisplayController displayController,
            @DynamicOverride @NonNull DesksOrganizer desksOrganizer,
            @NonNull ShellTaskOrganizer shellTaskOrganizer
    ) {
        return new DesksController(shellController, userRepositories,
                desktopConfig, desktopState, displayController, desksOrganizer, shellTaskOrganizer);
    }

    @WMSingleton
    @Provides
    static SnapController provideSnapController() {
        return new SnapController();
    }

    @WMSingleton
    @Provides
    static DesktopTasksTransitionHandler provideDesktopTasksTransitionHandler(
            Transitions transitions,
            ShellInit shellInit,
            ShellDesktopState desktopState,
            Optional<DesktopTasksController> desktopTasksController
    ) {
        return new DesktopTasksTransitionHandler(transitions, shellInit, desktopState,
                desktopTasksController);
    }

    @WMSingleton
    @Provides
    static DesktopHomeScreenPeekController providePeekController(
            Context context,
            DesktopHomeScreenPeekState desktopHomeScreenPeekState,
            DesktopHomeScreenPeekTransitionHandler peekTransitionHandler,
            DisplayController displayController,
            ShellController shellController,
            @DynamicOverride DesktopUserRepositories desktopUserRepositories,
            ShellTaskOrganizer shellTaskOrganizer,
            ShellDesktopState shellDesktopState,
            DesktopWallpaperActivityTokenProvider desktopWallpaperActivityTokenProvider,
            TaskStackListenerImpl taskStackListener,
            @DynamicOverride @NonNull DesksOrganizer desksOrganizer,
            ShellInit shellInit
    ) {
        return new DesktopHomeScreenPeekController(context, desktopHomeScreenPeekState,
                peekTransitionHandler, displayController, shellController, desktopUserRepositories,
                shellTaskOrganizer, shellDesktopState, desktopWallpaperActivityTokenProvider,
                taskStackListener, desksOrganizer, shellInit);
    }

    @WMSingleton
    @Provides
    static DesktopHomeScreenPeekTransitionHandler providePeekTransitionHandler(
            Context context,
            DesktopHomeScreenPeekState desktopHomeScreenPeekState,
            @ShellMainThread ShellExecutor mainExecutor,
            Transitions transitions,
            TransactionSupplier transactionSupplier,
            DesktopWallpaperActivityTokenProvider desktopWallpaperActivityTokenProvider,
            InteractionJankMonitor interactionJankMonitor,
            @DynamicOverride @NonNull DesksOrganizer desksOrganizer,
            @DynamicOverride DesktopUserRepositories desktopUserRepositories,
            ShellController shellController,
            @ShellMainThread Handler mainHandler,
            ShellInit shellInit
    ) {
        return new DesktopHomeScreenPeekTransitionHandler(context, desktopHomeScreenPeekState,
                mainExecutor, transitions, transactionSupplier,
                desktopWallpaperActivityTokenProvider, interactionJankMonitor, desksOrganizer,
                desktopUserRepositories, shellController, mainHandler, shellInit
        );
    }

    @WMSingleton
    @Provides
    static DesktopHomeScreenPeekState provideDesktopHomeScreenPeekState() {
        return new DesktopHomeScreenPeekState();
    }

    @WMSingleton
    @Provides
    static DesktopModeShellCommandHandler provideDesktopModeShellCommandHandler(
            Optional<DesktopTasksController> controller,
            FocusTransitionObserver focusTransitionObserver,
            @DynamicOverride DesktopUserRepositories userRepositories,
            ShellDesktopState shellDesktopState,
            ShellCommandHandler shellCommandHandler,
            ShellController shellController,
            ShellInit shellInit,
            DesktopHomeScreenPeekController desktopHomeScreenPeekController
    ) {
        return new DesktopModeShellCommandHandler(controller, focusTransitionObserver,
                userRepositories, shellController, shellDesktopState, shellCommandHandler,
                shellInit, desktopHomeScreenPeekController);
    }

    @WMSingleton
    @Provides
    static Optional<DesktopTaskFocusSnapshotHandler> provideDesktopTaskFocusSnapshotHandler(
            @DynamicOverride DesktopUserRepositories desktopUserRepositories,
            FocusTransitionObserver focusTransitionObserver,
            TaskSnapshotManager taskSnapshotManager,
            @ShellMainThread ShellExecutor mainExecutor,
            ShellInit shellInit,
            DesktopState desktopState) {
        if (!desktopState.canEnterDesktopMode()) {
            return Optional.empty();
        }
        return Optional.of(
                new DesktopTaskFocusSnapshotHandler(
                        desktopUserRepositories,
                        focusTransitionObserver,
                        taskSnapshotManager,
                        mainExecutor,
                        shellInit));
    }

    @WMSingleton
    @Provides
    static DesktopHomeScreenPeekTouchMonitor.PeekTouchMonitorFactory provideTouchMonitorFactory(
            Context context,
            DisplayController displayController,
            @ShellMainThread ShellExecutor mainExecutor,
            Lazy<DesktopHomeScreenPeekController> desktopHomeScreenPeekController,
            DesktopHomeScreenPeekState desktopHomeScreenPeekState,
            TransactionSupplier transactionSupplier,
            @DynamicOverride @NonNull DesksOrganizer desksOrganizer) {
        return (displayId) -> new DesktopHomeScreenPeekTouchMonitor(
                context, displayController, mainExecutor, desktopHomeScreenPeekController.get(),
                desktopHomeScreenPeekState, displayId, transactionSupplier, desksOrganizer);
    }

    @WMSingleton
    @Provides
    static DesktopHomeScreenPeekTouchMonitorManager provideDesktopHomeScreenPeekTouchMonitorManager(
            DisplayController displayController,
            RootTaskDisplayAreaOrganizer rootTaskDisplayAreaOrganizer,
            DesktopHomeScreenPeekTouchMonitor.PeekTouchMonitorFactory touchMonitorFactory,
            @DynamicOverride DesktopUserRepositories desktopUserRepositories,
            @ShellMainThread ShellExecutor mainExecutor,
            ShellDesktopState shellDesktopState,
            ShellInit shellInit,
            ShellController shellController) {
        return new DesktopHomeScreenPeekTouchMonitorManager(displayController,
                rootTaskDisplayAreaOrganizer, touchMonitorFactory, desktopUserRepositories,
                mainExecutor, shellDesktopState, shellInit, shellController);
    }

    @WMSingleton
    @Provides
    static SlideToDeskFromFullscreenTransitionHandler
            provideSlideToDeskFromFullscreenTransitionHandler(
            DisplayController displayController,
            TransactionSupplier transactionSupplier,
            @ShellAnimationThread ShellExecutor animExecutor,
            @ShellMainThread ShellExecutor mainExecutor,
            Context context
    ) {
        return new SlideToDeskFromFullscreenTransitionHandler(displayController,
                transactionSupplier, animExecutor, mainExecutor, context);
    }

    @WMSingleton
    @Provides
    @DynamicOverride
    static DeskExitPolicy provideDeskExitPolicy(
            @NonNull DesktopState desktopState,
            @NonNull RootTaskDisplayAreaOrganizer rootTaskDisplayAreaOrganizer,
            @DynamicOverride @NonNull DesktopUserRepositories desktopUserRepositories) {
        return new DeskExitPolicy(desktopState, rootTaskDisplayAreaOrganizer,
                desktopUserRepositories);
    }

    @WMSingleton
    @Provides
    static DesktopTransitionPlanner provideDesktopTransitionPlanner(
            Context context,
            @DynamicOverride DesksOrganizer desksOrganizer,
            @DynamicOverride DesktopUserRepositories desktopUserRepositories,
            @ShellMainThread Handler shellMainHandler,
            InteractionJankMonitor interactionJankMonitor,
            DesktopConfig desktopConfig,
            Transitions transitions,
            ShellInit shellInit,
            DesktopState desktopState,
            DesktopModeAnimationConfig desktopAnimConfig) {
        return new DesktopTransitionPlanner(
                context, desksOrganizer, desktopUserRepositories, shellMainHandler,
                interactionJankMonitor, transitions, shellInit, desktopState, desktopConfig,
                desktopAnimConfig);
    }
}
