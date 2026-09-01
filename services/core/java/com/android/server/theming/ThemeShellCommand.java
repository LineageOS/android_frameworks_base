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

package com.android.server.theming;

import android.annotation.Hide;
import android.content.Context;
import android.content.pm.UserInfo;
import android.content.theming.ThemeInfo;
import android.content.theming.ThemeSettings;
import android.content.theming.ThemeSettingsBuilder;
import android.content.theming.ThemeStyle;
import android.graphics.Color;
import android.os.ShellCommand;
import android.os.UserHandle;
import android.os.UserManager;

import com.google.ux.material.libmonet.utils.ColorUtils;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Shell command implementation for the ThemeManagerService.
 */
@Hide
public class ThemeShellCommand extends ShellCommand {

    private final ThemeManagerInternal mService;
    private final Context mContext;

    ThemeShellCommand(Context context, ThemeManagerInternal service) {
        mContext = context;
        mService = service;
    }

    private record ParsedArgs(int userId, Integer style, String source, ThemeSeeds seeds,
                              boolean color) {
    }

    @Override
    public int onCommand(String cmd) {
        if (cmd == null) {
            return handleDefaultCommands(cmd);
        }

        final PrintWriter pw = getOutPrintWriter();
        try {
            ParsedArgs args = parseAllArgs();
            return switch (cmd) {
                case "get-info" -> runGetInfo(pw, mService, mContext, args.userId(), args.color());
                case "get-settings" -> runGetSettings(pw, mService, mContext, args.userId(),
                        args.color());
                case "update-settings" -> runUpdateSettings(pw, mService, args.userId(),
                        args.style(),
                        args.source(), args.seeds());
                case "reset-settings" -> runResetSettings(pw, mService, args.userId());
                case "list-styles" -> runListStyles(pw);
                default -> handleDefaultCommands(cmd);
            };
        } catch (Exception e) {
            pw.println("Error: " + e.getMessage());
            return -1;
        }
    }

    private ParsedArgs parseAllArgs() {
        int userId = UserHandle.USER_NULL;
        Integer style = null;
        String source = null;
        ThemeSeeds seeds = ThemeSeeds.of();
        boolean color = false;

        String opt;
        while ((opt = getNextOption()) != null) {
            switch (opt) {
                case "--user" -> userId = Integer.parseInt(getNextArgRequired());
                case "--style" -> style = ThemeStyle.valueOf(getNextArgRequired().toUpperCase());
                case "--source" -> source = getNextArgRequired().toLowerCase();
                case "--seeds" -> {
                    List<Color> colors = new ArrayList<>();
                    for (String c : getNextArgRequired().split(",")) {
                        String hex = c.startsWith("#") ? c : "#" + c;
                        colors.add(Color.valueOf(Color.parseColor(hex)));
                    }
                    seeds = ThemeSeeds.of(colors);
                }
                case "--color" -> color = true;
                default -> throw new IllegalArgumentException("Unknown option: " + opt);
            }
        }
        return new ParsedArgs(userId, style, source, seeds, color);
    }


    private static int runGetInfo(PrintWriter pw, ThemeManagerInternal service, Context context,
            int userId, boolean useColor) {
        return forEachUser(pw, context, userId, "Theme Info", (targetId) -> {
            ThemeInfo info = service.getUserThemeInfo(targetId);
            if (info == null) {
                pw.println("    Not available");
            } else {
                printData(pw, "    ",
                        "Style", ThemeStyle.name(info.style),
                        "Contrast", info.contrast,
                        "Seeds", "[" + formatColors(info.seedColors, useColor) + "]",
                        "Platform", info.platform,
                        "Spec", info.specVersion);
            }
        });
    }

    private static int runGetSettings(PrintWriter pw, ThemeManagerInternal service, Context context,
            int userId, boolean useColor) {
        return forEachUser(pw, context, userId, "Theme Settings", (targetId) -> {
            ThemeSettings settings = service.getThemeSettings(targetId);
            if (settings == null) {
                pw.println("    Not set (using system defaults)");
            } else {
                printData(pw, "    ",
                        "Style", ThemeStyle.name(settings.themeStyle()),
                        "Source", settings.isWallpaperSeed() ? "Wallpaper" : "Preset",
                        "Seeds", "[" + formatColors(settings.seedColors(), useColor) + "]",
                        "Applied", settings.timeStamp());
            }
        });
    }

    private static int runUpdateSettings(PrintWriter pw, ThemeManagerInternal service, int userId,
            Integer style, String source, ThemeSeeds seeds) {
        if (style == null || source == null) {
            pw.println("Error: --style and --source are required.");
            return -1;
        }

        int targetUserId = (userId == UserHandle.USER_NULL) ? service.getCurrentUserId() : userId;

        boolean isWallpaper = "wallpaper".equals(source);
        validateSeedCount(style, isWallpaper, seeds);

        ThemeSettings newSettings = buildThemeSettings(style, isWallpaper, seeds);
        if (service.updateThemeSettings(targetUserId, newSettings)) {
            pw.println("Successfully updated theme for user " + targetUserId);
            return 0;
        } else {
            pw.println("Failed to update theme for user " + targetUserId);
            return -1;
        }
    }

    private static int runResetSettings(PrintWriter pw, ThemeManagerInternal service, int userId) {
        int targetUserId = (userId == UserHandle.USER_NULL) ? service.getCurrentUserId() : userId;

        service.resetThemeSettings(targetUserId);
        pw.println("Reset triggered for user " + targetUserId);
        return 0;
    }

    private static int runListStyles(PrintWriter pw) {
        for (int style : ThemeStyle.values()) {
            pw.println(ThemeStyle.name(style));
        }
        return 0;
    }

    /**
     * Helper to execute a task for a specific user (if userId is provided) or all users.
     */
    private static int forEachUser(PrintWriter pw, Context context, int userId, String header,
            Consumer<Integer> task) {
        if (userId != UserHandle.USER_NULL) {
            pw.println(header + " for User " + userId + ":");
            task.accept(userId);
            return 0;
        }

        pw.println(header + " for all users:");
        for (UserInfo user : context.getSystemService(UserManager.class).getUsers()) {
            pw.println("  User " + user.id + " (" + user.name + "):");
            task.accept(user.id);
        }
        return 0;
    }

    private static void validateSeedCount(int style, boolean isWallpaper, ThemeSeeds seeds) {
        int required = ThemeStyle.getRequiredSeedCount(style);
        if (!isWallpaper && seeds.getAllSeeds().size() < required) {
            throw new IllegalArgumentException(ThemeStyle.name(style) + " requires " + required
                    + " seed color(s) for preset.");
        }
    }

    private static void printData(PrintWriter pw, String indent, Object... pairs) {
        for (int i = 0; i < pairs.length; i += 2) {
            Object key = pairs[i];
            Object value = (i + 1 < pairs.length) ? pairs[i + 1] : "";
            pw.printf("%s%-11s %s\n", indent, key + ":", value);
        }
    }

    private static ThemeSettings buildThemeSettings(@ThemeStyle.Type int style, boolean isWallpaper,
            ThemeSeeds seeds) {
        List<Color> seedList = seeds.getAllSeeds();
        ThemeSettingsBuilder.StyleSelector selector = ThemeSettings.builder();

        if (style == ThemeStyle.CMF) {
            ThemeSettingsBuilder.DualSeedConfiguration dualConfig = selector.cmf();
            if (isWallpaper) {
                return (seedList.size() >= 2) ? dualConfig.buildFromWallpaper(seedList.get(0),
                        seedList.get(1)) : dualConfig.buildFromWallpaper();
            } else {
                return dualConfig.buildPreset(seedList.get(0), seedList.get(1));
            }
        }

        ThemeSettingsBuilder.SeedConfiguration seedConfig = switch (style) {
            case ThemeStyle.SPRITZ -> selector.spritz();
            case ThemeStyle.TONAL_SPOT -> selector.tonalSpot();
            case ThemeStyle.VIBRANT -> selector.vibrant();
            case ThemeStyle.EXPRESSIVE -> selector.expressive();
            case ThemeStyle.RAINBOW -> selector.rainbow();
            case ThemeStyle.FRUIT_SALAD -> selector.fruitSalad();
            case ThemeStyle.MONOCHROMATIC -> selector.monochromatic();
            default -> throw new IllegalArgumentException("Unsupported style: " + style);
        };

        if (isWallpaper) {
            return (!seedList.isEmpty()) ? seedConfig.buildFromWallpaper(seedList.get(0))
                    : seedConfig.buildFromWallpaper();
        } else {
            return seedConfig.buildPreset(seedList.get(0));
        }
    }

    private static String formatColors(List<Color> colors, boolean useColor) {
        if (colors == null || colors.isEmpty()) return "";
        return colors.stream().map(c -> useColor ? formatColorWithAnsi(c) : formatColorNoAnsi(c))
                .collect(Collectors.joining(" "));
    }

    private static String formatColorNoAnsi(Color color) {
        return String.format("#%06X", (0xFFFFFF & color.toArgb()));
    }

    private static String formatColorWithAnsi(Color color) {
        // ANSI Escape Codes for Terminal Color Output
        final String ansiReset = "\u001b[0m";
        final String ansiFgBlack = "\u001b[38;2;0;0;0m";
        final String ansiFgWhite = "\u001b[38;2;255;255;255m";
        final String ansiBgRgbTemplate = "\u001b[48;2;%d;%d;%dm";

        int argb = color.toArgb();

        // If L* > 60.0, use black text; otherwise use white.
        double lstar = ColorUtils.lstarFromArgb(argb);
        String fg = (lstar > 60.0) ? ansiFgBlack : ansiFgWhite;
        String bg = String.format(ansiBgRgbTemplate, Color.red(argb), Color.green(argb),
                Color.blue(argb));

        return String.format("%s%s #%06X %s", bg, fg, (0xFFFFFF & argb), ansiReset);
    }

    @Override
    public void onHelp() {
        final PrintWriter pw = getOutPrintWriter();
        pw.println("Theme Manager (theme) commands:");
        pw.println("  help");
        pw.println("    Print this help text.");
        pw.println("  get-info [--user <USER_ID>] [--color]");
        pw.println("    Retrieve current ThemeInfo. Defaults to all users.");
        pw.println("    Use --color for ANSI colored output of seeds.");
        pw.println("  get-settings [--user <USER_ID>] [--color]");
        pw.println("    Retrieve current ThemeSettings. Defaults to all users.");
        pw.println("    Use --color for ANSI colored output of seeds.");
        pw.println(
                "  update-settings [--user <USER_ID>] --style <STYLE> --source <wallpaper|preset>"
                        + " [--seeds <COLOR1,COLOR2,...>]");
        pw.println("    Update theme settings. Defaults to current user.");
        pw.println("    Colors should be in hex format (e.g., #FF0000).");
        pw.println("    Note: Use quotes around colors starting with '#' to avoid shell issues.");
        pw.println("  reset-settings [--user <USER_ID>]");
        pw.println("    Reset theme settings to system defaults. Defaults to current user.");
        pw.println("  list-styles");
        pw.println("    List all supported theme styles.");
        pw.println();
        pw.println("Examples:");
        pw.println("  # Get theme info for the current user");
        pw.println("  cmd theme get-info --user 0");
        pw.println();
        pw.println("  # Update current user to VIBRANT style using home wallpaper");
        pw.println("  cmd theme update-settings --style VIBRANT --source wallpaper");
        pw.println();
        pw.println("  # Update current user to TONAL_SPOT using a custom preset color");
        pw.println("  cmd theme update-settings --style TONAL_SPOT --source preset --seeds "
                + "\"#FF5733\"");
        pw.println();
        pw.println("  # Update to CMF style using two custom colors (Seed Hint)");
        pw.println("  cmd theme update-settings --style CMF --source preset --seeds \"#FF0000,"
                + "#00FF00\"");
        pw.println();
        pw.println("  # Reset theme for user 10 to system defaults");
        pw.println("  cmd theme reset-settings --user 10");
    }
}
