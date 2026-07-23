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

package com.android.server.accessibility.magnification;

import android.Manifest;
import android.accessibilityservice.MagnificationConfig;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Binder;
import android.os.Build;
import android.os.ShellCommand;
import android.provider.Settings;
import android.view.Display;

import java.io.PrintWriter;

/**
 * Shell command handler for {@code adb shell cmd accessibility mag}.
 *
 * Allows inspecting and controlling magnification scale, offsets, mode, and shortcuts.
 */
public class MagnificationShellCommand {

    private final MagnificationController mController;
    private final Context mContext;

    private static final class MagnificationOptions {
        int mDisplayId = Display.DEFAULT_DISPLAY;
        boolean mIsWindow = false;
        boolean mIsHelp = false;
        Integer mUserId = null;
    }

    public MagnificationShellCommand(@NonNull MagnificationController controller,
            @NonNull Context context) {
        mController = controller;
        mContext = context;
    }

    protected boolean isDebuggableBuild() {
        return Build.IS_DEBUGGABLE;
    }

    /**
     * Executes the magnification shell subcommand.
     *
     * @param shell the {@link ShellCommand} containing command arguments and I/O streams
     * @return the exit code (0 for success, non-zero for error)
     */
    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INTERACT_ACROSS_USERS,
            Manifest.permission.WRITE_SECURE_SETTINGS
    })
    public int onCommand(@NonNull ShellCommand shell) {
        mContext.enforceCallingPermission(Manifest.permission.MANAGE_ACCESSIBILITY,
                "cmd accessibility mag requires MANAGE_ACCESSIBILITY permission");
        if (!isDebuggableBuild()) {
            shell.getErrPrintWriter().println(
                    "cmd accessibility mag is only available on debuggable builds");
            return -1;
        }

        final MagnificationOptions options = parseMagnificationOptions(shell);
        if (options == null) {
            return -1;
        }
        if (options.mIsHelp) {
            onHelp(shell.getOutPrintWriter());
            return 0;
        }

        String subcommand = shell.getNextArg();
        if (subcommand == null || "help".equals(subcommand)
                || "-h".equals(subcommand) || "--help".equals(subcommand)) {
            onHelp(shell.getOutPrintWriter());
            return (subcommand == null) ? -1 : 0;
        }

        return runSubcommand(shell, options, subcommand);
    }

    @Nullable
    @SuppressWarnings("StatementSwitchToExpressionSwitch")
    private MagnificationOptions parseMagnificationOptions(ShellCommand shell) {
        final MagnificationOptions options = new MagnificationOptions();
        for (String arg : shell.getAllArgs()) {
            if ("-h".equals(arg) || "--help".equals(arg)) {
                options.mIsHelp = true;
                return options;
            }
        }
        while (true) {
            String opt = shell.getNextOption();
            if (opt == null) {
                break;
            }
            switch (opt) {
                case "-d":
                case "--display": {
                    Integer d = parseInt(shell.getNextArg());
                    if (d == null || d < 0) {
                        shell.getErrPrintWriter().println(
                                "Error: valid non-negative integer displayId expected");
                        return null;
                    }
                    options.mDisplayId = d;
                    break;
                }
                case "-m":
                case "--mode": {
                    String modeStr = shell.getNextArg();
                    if ("fullscreen".equalsIgnoreCase(modeStr)) {
                        options.mIsWindow = false;
                    } else if ("window".equalsIgnoreCase(modeStr)) {
                        options.mIsWindow = true;
                    } else {
                        shell.getErrPrintWriter().println(
                                "Error: mode must be 'fullscreen' or 'window'");
                        return null;
                    }
                    break;
                }
                case "-u":
                case "--user": {
                    Integer u = parseInt(shell.getNextArg());
                    if (u == null) {
                        shell.getErrPrintWriter().println(
                                "Error: valid numeric integer userId expected");
                        return null;
                    }
                    options.mUserId = u;
                    break;
                }
                default: {
                    shell.getErrPrintWriter().println("Unknown option: " + opt);
                    return null;
                }
            }
        }
        return options;
    }

    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INTERACT_ACROSS_USERS,
            Manifest.permission.WRITE_SECURE_SETTINGS
    })
    @SuppressWarnings({"StatementSwitchToExpressionSwitch", "AndroidFrameworkRequiresPermission"})
    private int runSubcommand(ShellCommand shell, MagnificationOptions options,
            String subcommand) {
        final int displayId = options.mDisplayId;
        final boolean isWindow = options.mIsWindow;
        final int targetMode = getTargetMode(isWindow);
        final String modeName = getModeName(isWindow);

        final MagnificationProcessor processor = new MagnificationProcessor(mController);

        switch (subcommand) {
            case "help": {
                onHelp(shell.getOutPrintWriter());
                return 0;
            }
            case "set-triple-tap-enabled": {
                final int userId = (options.mUserId != null)
                        ? options.mUserId : ActivityManager.getCurrentUser();
                final String enabledStr = shell.getNextArg();
                if (enabledStr == null || shell.getNextArg() != null) {
                    shell.getErrPrintWriter().println(
                            "Error: exactly one true/false argument expected");
                    return -1;
                }
                final Boolean enabled = parseBooleanStrict(enabledStr);
                if (enabled == null) {
                    shell.getErrPrintWriter().println(
                            "Error: expected 'true' or 'false', got '" + enabledStr + "'");
                    return -1;
                }
                final long token = Binder.clearCallingIdentity();
                try {
                    Settings.Secure.putIntForUser(
                            mContext.getContentResolver(),
                            Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_ENABLED,
                            enabled ? 1 : 0,
                            userId
                    );
                    if (enabled) {
                        Settings.Secure.putIntForUser(
                                mContext.getContentResolver(),
                                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY,
                                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL,
                                userId
                        );
                    }
                } finally {
                    Binder.restoreCallingIdentity(token);
                }
                shell.getOutPrintWriter().println(
                        "Triple-tap magnification shortcut "
                                + (enabled ? "enabled" : "disabled") + " for user " + userId);
                return 0;
            }
            case "set-scale": {
                if (!checkSystemUIConnected(shell)) {
                    return -1;
                }
                final String scaleStr = shell.getNextArg();
                final Float scale = parseScaleFloat(scaleStr);
                if (scale == null || shell.getNextArg() != null) {
                    shell.getErrPrintWriter().println(
                            "Error: exactly one valid positive numeric scale expected");
                    return -1;
                }
                final MagnificationConfig config = new MagnificationConfig.Builder()
                        .setMode(targetMode)
                        .setScale(scale)
                        .setActivated(true)
                        .build();
                final boolean success = processor.setMagnificationConfig(
                        displayId, config, false, 0);
                if (success) {
                    shell.getOutPrintWriter().println(
                            modeName + " magnification scale set to " + scale);
                    return 0;
                } else {
                    shell.getErrPrintWriter().println("Failed to set magnification scale");
                    return -1;
                }
            }
            case "get-scale": {
                if (!checkSystemUIConnected(shell)) {
                    return -1;
                }
                if (shell.getNextArg() != null) {
                    shell.getErrPrintWriter().println("Error: get-scale takes no arguments");
                    return -1;
                }
                final MagnificationConfig config = processor.getMagnificationConfig(displayId);
                if (!checkMagnificationActive(config, targetMode, shell)) {
                    return -1;
                }
                shell.getOutPrintWriter().println(config.getScale());
                return 0;
            }
            case "move": {
                if (!checkSystemUIConnected(shell)) {
                    return -1;
                }
                final String offsetXStr = shell.getNextArg();
                final String offsetYStr = shell.getNextArg();
                final Float offsetX = parseFloat(offsetXStr);
                final Float offsetY = parseFloat(offsetYStr);
                if (offsetX == null || offsetY == null
                        || Float.isNaN(offsetX) || Float.isNaN(offsetY)
                        || shell.getNextArg() != null) {
                    shell.getErrPrintWriter().println(
                            "Error: exactly two valid numeric X and Y offsets expected");
                    return -1;
                }
                final MagnificationConfig currentConfig =
                        processor.getMagnificationConfig(displayId);
                if (!checkMagnificationActive(currentConfig, targetMode, shell)) {
                    return -1;
                }
                // Defensive fallback: active magnification should resolve to valid center
                // coordinates, but fall back to 0f if uninitialized to prevent NaN propagation.
                float cx = Float.isNaN(currentConfig.getCenterX())
                        ? 0f : currentConfig.getCenterX();
                float cy = Float.isNaN(currentConfig.getCenterY())
                        ? 0f : currentConfig.getCenterY();
                final MagnificationConfig newConfig = new MagnificationConfig.Builder()
                        .setMode(targetMode)
                        .setCenterX(cx + offsetX)
                        .setCenterY(cy + offsetY)
                        .build();
                final boolean success = processor.setMagnificationConfig(
                        displayId, newConfig, false, 0);
                if (success) {
                    shell.getOutPrintWriter().println(
                            "Moved " + modeName + " magnification center by ("
                                    + offsetX + ", " + offsetY + ")");
                    return 0;
                } else {
                    shell.getErrPrintWriter().println("Failed to move magnification center");
                    return -1;
                }
            }
            case "get-center": {
                if (!checkSystemUIConnected(shell)) {
                    return -1;
                }
                if (shell.getNextArg() != null) {
                    shell.getErrPrintWriter().println("Error: get-center takes no arguments");
                    return -1;
                }
                final MagnificationConfig config = processor.getMagnificationConfig(displayId);
                if (!checkMagnificationActive(config, targetMode, shell)) {
                    return -1;
                }
                shell.getOutPrintWriter().println(
                        config.getCenterX() + ", " + config.getCenterY());
                return 0;
            }
            case "reset": {
                if (!checkSystemUIConnected(shell)) {
                    return -1;
                }
                if (shell.getNextArg() != null) {
                    shell.getErrPrintWriter().println("Error: reset takes no arguments");
                    return -1;
                }
                final MagnificationConfig config = new MagnificationConfig.Builder()
                        .setMode(targetMode)
                        .setActivated(false)
                        .build();
                final boolean success = processor.setMagnificationConfig(
                        displayId, config, false, 0);
                if (success) {
                    shell.getOutPrintWriter().println("Reset " + modeName + " magnification");
                    return 0;
                } else {
                    shell.getErrPrintWriter().println("Failed to reset magnification");
                    return -1;
                }
            }
            default: {
                shell.getErrPrintWriter().println(
                        "Unknown magnification subcommand: " + subcommand);
                return -1;
            }
        }
    }

    private boolean checkSystemUIConnected(@NonNull ShellCommand shell) {
        final MagnificationConnectionManager connectionManager =
                mController.getMagnificationConnectionManager();
        if (connectionManager == null || !connectionManager.isConnected()) {
            shell.getErrPrintWriter().println(
                    "Error: Magnification connection to System UI is not established."
                            + " Enable a magnification shortcut first (e.g. 'cmd accessibility mag"
                            + " set-triple-tap-enabled true').");
            return false;
        }
        return true;
    }

    private boolean checkMagnificationActive(MagnificationConfig config, int targetMode,
            ShellCommand shell) {
        if (config == null) {
            shell.getErrPrintWriter().println("Error: Magnification config is uninitialized");
            return false;
        }
        if (config.isActivated() && config.getMode() == targetMode) {
            return true;
        }
        final String targetModeName = getModeName(
                targetMode == MagnificationConfig.MAGNIFICATION_MODE_WINDOW);
        if (config.isActivated() && config.getMode() != targetMode) {
            final String actualModeName = getModeName(
                    config.getMode() == MagnificationConfig.MAGNIFICATION_MODE_WINDOW);
            shell.getErrPrintWriter().println(targetModeName
                    + " mode is not activated, but " + actualModeName
                    + " mode is active at " + config.getScale() + "x");
        } else {
            shell.getErrPrintWriter().println(
                    targetModeName + " magnification is not activated");
        }
        return false;
    }

    private int getTargetMode(boolean isWindow) {
        return isWindow ? MagnificationConfig.MAGNIFICATION_MODE_WINDOW
                : MagnificationConfig.MAGNIFICATION_MODE_FULLSCREEN;
    }

    private String getModeName(boolean isWindow) {
        return isWindow ? "Window" : "Fullscreen";
    }

    /**
     * Writes the command help text to the provided print writer.
     *
     * @param pw the {@link PrintWriter} to write help output to
     */
    public void onHelp(@NonNull PrintWriter pw) {
        pw.println("  magnification|mag [-m|--mode fullscreen|window] [-d|--display <DISPLAY_ID>]"
                + " [-u|--user <USER_ID> (for set-triple-tap-enabled)] <subcommand>");
        pw.println("    set-triple-tap-enabled true|false");
        pw.println("      Enable or disable the triple-tap magnification shortcut"
                + " (sets capability to all modes).");
        pw.println("    set-scale <SCALE>");
        pw.println("      Set the magnification scale (e.g. 2.5).");
        pw.println("      Example: \"mag -m window set-scale 2.5\"");
        pw.println("    get-scale");
        pw.println("      Get the current magnification scale.");
        pw.println("    move <OFFSET_X> <OFFSET_Y>");
        pw.println("      Offset the magnified region center by the specified amounts.");
        pw.println("      Example: \"mag -m fullscreen move 100 -50\"");
        pw.println("    get-center");
        pw.println("      Get the current center of the magnified region.");
        pw.println("    reset");
        pw.println("      Reset magnification.");
        pw.println("      Example: \"mag -m window reset\"");
    }

    @Nullable
    private static Float parseScaleFloat(String s) {
        Float f = parseFloat(s);
        return (f != null && f >= 1.0f) ? f : null;
    }

    @Nullable
    private static Float parseFloat(String s) {
        if (s == null) return null;
        try {
            float f = Float.parseFloat(s);
            return Float.isFinite(f) ? f : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static Integer parseInt(String s) {
        if (s == null) return null;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static Boolean parseBooleanStrict(String s) {
        if (s == null) return null;
        if ("true".equalsIgnoreCase(s) || "1".equals(s)) return true;
        if ("false".equalsIgnoreCase(s) || "0".equals(s)) return false;
        return null;
    }
}
